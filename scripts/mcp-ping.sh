#!/usr/bin/env bash
# =====================================================================
# mcp-ping.sh — health-check ВСЕЙ MCP-цепочки одной командой
#   (47 FTS round, 2026-12-17: ручная проверка через curl = session-
#    dance-комедия; этот скрипт = вердикт по каждому слою)
#
# Использование: mcp-ping.sh [base-folder]
#   base-folder  — база для stdio-проверки (по умолчанию временная копия
#                  не делается: папка должна быть свободна от lock;
#                  с пустым аргументом проверяется только HTTP-цепочка)
#
# Слои:
#   1. сайдкар  :18096  /health
#   2. мост     :9900   MCP initialize (SSE)
#   3. CORS     :9901   MCP initialize (Streamable HTTP + session)
#   4. stdio    java XdToolsCli mcp — initialize + tools/list (нужна база)
# =====================================================================
set -u
BASE="${1:-}"
PORT_SIDECAR="${SIDECAR_PORT:-18096}"
PORT_BRIDGE="${BRIDGE_PORT:-9900}"
PORT_CORS="${CORS_PORT:-9901}"
ok=0

echo "── 1. сайдкар :$PORT_SIDECAR"
H=$(curl -s --max-time 5 "http://127.0.0.1:$PORT_SIDECAR/health" || true)
if echo "$H" | grep -q '"ok"'; then echo "  ✓ /health ok"; else echo "  ✗ нет ответа: ${H:-timeout}"; ok=1; fi

echo "── 2. мост :$PORT_BRIDGE (MCP SSE)"
B=$(curl -s --max-time 8 "http://127.0.0.1:$PORT_BRIDGE/sse" -H "Accept: text/event-stream" | head -c 200 || true)
if echo "$B" | grep -q "endpoint"; then echo "  ✓ SSE endpoint отдаются"; else echo "  ✗ SSE не отвечает: ${B:-timeout}"; ok=1; fi

echo "── 3. CORS :$PORT_CORS (Streamable HTTP initialize)"
INIT='{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"mcp-ping","version":"1"}}}'
C=$(curl -s --max-time 8 -X POST "http://127.0.0.1:$PORT_CORS/mcp" -H "Content-Type: application/json" \
     -H "Accept: application/json, text/event-stream" -d "$INIT" || true)
if echo "$C" | grep -q '"serverInfo"'; then echo "  ✓ initialize ok"; else echo "  ✗ initialize: ${C:-timeout}"; ok=1; fi

if [ -n "$BASE" ]; then
  echo "── 4. stdio на '$BASE' (initialize + tools/list)"
  if printf '%s\n{"jsonrpc":"2.0","id":2,"method":"tools/list"}\n' "$INIT" \
     | timeout 30 java -Dsun.net.httpserver.nodelay=true \
         -cp tools/xdstorage-tools/target/xdstorage-tools-*.jar \
         io.github.xdstorage.tools.XdToolsCli mcp "$BASE" 2>/dev/null \
     | grep -q '"tools"'; then
    echo "  ✓ stdio отвечает (tools/list ok)"
  else
    echo "  ✗ stdio не ответил (база занята другим процессом? jar собран?)"
    ok=1
  fi
else
  echo "── 4. stdio — ПРОПУЩЕНО (укажи base-folder аргументом)"
fi

echo
[ "$ok" = "0" ] && echo "✓ ПИНГ-ВЕРДИКТ: цепочка жива" || echo "✗ ПИНГ-ВЕРДИКТ: есть отказы (см. выше)"
exit $ok
