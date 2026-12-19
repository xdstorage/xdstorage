#!/usr/bin/env bash
# =====================================================================
# run_all.sh — ПОЛНЫЙ СТАРТ ЭКОСИСТЕМЫ ОБЩЕЙ ПАМЯТИ
# (сайдкар + supervised мост + CORS-обёртка + вебчат + СТРАЖ с
#  автовосстановлением)
#
# Использование:
#   run_all.sh <base-folder> [sidecar-port]
#   BASE_FOLDER — папка базы знаний (обязательный параметр)
#
# Идемпотентен: живое не трогается, поднимается только недостающее.
# В конце запускает stack_watchdog.sh — он дальше сам чинит упавшее
# каждые 60с (лог: /tmp/stack-watchdog.log).
# Останов всей экосистемы: scripts/stop_all.sh
# =====================================================================
set -u
# ECOSTAB 46: --with-backup — квисцентный backupTo ПЕРЕД стартом (база ещё не
# открыта ни одним процессом), ротация = хранить последние 7 бэкапов в
# ~/kb-backups/. Usage: run_all.sh <base-folder> [sidecar-port] [--with-backup]
WITH_BACKUP=0
for arg in "$@"; do
  [ "$arg" = "--with-backup" ] && WITH_BACKUP=1
done

BASE_FOLDER="${1:?usage: run_all.sh <base-folder> [sidecar-port] [--with-backup]}"
SIDECAR_PORT="${2:-18096}"
BRIDGE_PORT="${BRIDGE_PORT:-9900}"
CORS_PORT="${CORS_PORT:-9901}"
WEBUI_PORT="${WEBUI_PORT:-18097}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$HERE"

JAR="tools/xdstorage-tools/target/xdstorage-tools-*.jar"
ls $JAR >/dev/null 2>&1 || { echo "the tools jar missing — build it: mvn -f tools/xdstorage-tools package -DskipTests" >&2; exit 3; }

# ── STALE-SHADE GUARD (47 FTS round, 2026-12-17): the tools jar SHADES the engine
#    classes — an engine rebuild without `clean package` leaves the STALE engine
#    inside (the live finding: the FTS hook silently absent from the service).
#    The zip entry dates lie; the mtime comparison = the honest tripwire.
ENG_JAR=$(ls -t ~/.m2/repository/io/github/xdstorage/xdstorage/*/xdstorage-*.jar 2>/dev/null | grep -v sources | head -1)
TOOL_JAR=$(ls $JAR 2>/dev/null | head -1)
if [ -n "$ENG_JAR" ] && [ -n "$TOOL_JAR" ] && [ "$ENG_JAR" -nt "$TOOL_JAR" ]; then
  echo "⚠ STALE-SHADE: the engine jar ($ENG_JAR) is NEWER than the tools jar ($TOOL_JAR)." >&2
  echo "  The services would run the OLD embedded engine. Rebuild first:" >&2
  echo "    mvn -f tools/xdstorage-tools clean package -DskipTests" >&2
  echo "  Override: STALE_SHADE_ALLOW=1 $0 ..." >&2
  [ "${STALE_SHADE_ALLOW:-0}" = "1" ] || exit 4
fi

# --- ECOSTAB 46: --with-backup (квисцентный снапшот до подъёма) ------------
if [ "$WITH_BACKUP" = "1" ]; then
  BACKUP_ROOT="$HOME/kb-backups"
  mkdir -p "$BACKUP_ROOT"
  STAMP_B=$(date -u +%Y%m%d-%H%M%S)
  DEST="$BACKUP_ROOT/$STAMP_B-$(basename "$BASE_FOLDER")"
  echo "── backup: $BASE_FOLDER → $DEST"
  java -Dsun.net.httpserver.nodelay=true -cp tools/xdstorage-tools/target/xdstorage-tools-*.jar \
    io.github.xdstorage.tools.XdToolsCli backup "$BASE_FOLDER" "$DEST" \
    >> /tmp/stack-watchdog.log 2>&1 || { echo "backup FAILED — старт отменён (данные не рискуем)" >&2; exit 5; }
  echo "  ✓ backup: $DEST"
  # ротация: хранить последние 7
  ls -1dt "$BACKUP_ROOT"/*/ 2>/dev/null | tail -n +8 | while read -r old; do rm -rf "$old"; done
fi

export MCP_WRITE_URL="http://127.0.0.1:${SIDECAR_PORT}/write"
FULL_CP="$(ls $JAR):tools/xdstorage-tools/target/test-classes:examples/task-manager/target/classes:$(cat examples/task-manager/target/cp.txt 2>/dev/null || echo '')"

port_up() { ss -tln 2>/dev/null | grep -q ":$1 "; }

# ── 1. Сайдкар (seat-держатель, запись) ──────────────────────────────
if port_up "$SIDECAR_PORT"; then
  echo "= сайдкар :$SIDECAR_PORT уже работает — пропускаю"
else
  nohup java -Dsun.net.httpserver.nodelay=true -cp "$FULL_CP" io.github.xdstorage.tools.XdToolsCli sidecar \
      "$BASE_FOLDER" --port "$SIDECAR_PORT" --write \
      > /tmp/mem-sc.log 2>&1 &
  echo "+ сайдкар :$SIDECAR_PORT запущен"
fi

# ── 2. MCP-мост (supervised: сам перезапускается после крэшей) ───────
if port_up "$BRIDGE_PORT"; then
  echo "= мост :$BRIDGE_PORT уже работает — пропускаю"
else
  nohup bash scripts/mcp_bridge_supervisor.sh > /tmp/mcp-bridge-supervisor.log 2>&1 &
  echo "+ мост :$BRIDGE_PORT запущен (supervised)"
fi

# ── 3. CORS-обёртка для браузерных клиентов ──────────────────────────
if port_up "$CORS_PORT"; then
  echo "= CORS-обёртка :$CORS_PORT уже работает — пропускаю"
else
  nohup python3 -u scripts/mcp_cors_bridge.py > /tmp/mcp-cors.log 2>&1 &
  echo "+ CORS-обёртка :$CORS_PORT запущена"
fi

# ── 4. Вебчат QWEN + память ──────────────────────────────────────────
if port_up "$WEBUI_PORT"; then
  echo "= вебчат :$WEBUI_PORT уже работает — пропускаю"
else
  nohup python3 -u scripts/qwen_memory_webui.py > /tmp/webui.log 2>&1 &
  echo "+ вебчат :$WEBUI_PORT запущен"
fi

# ── 5. СТРАЖ: петля 60с, поднимает упавшее (восстановление) ─────────
if ps -eo cmd | grep -q '[s]tack_watchdog.sh'; then
  echo "= страж уже на посту — пропускаю"
else
  nohup bash scripts/stack_watchdog.sh > /tmp/stack-watchdog.out 2>&1 &
  echo "+ страж запущен (восстановление каждые 60с, лог /tmp/stack-watchdog.log)"
fi

# ── ожидание и статус ────────────────────────────────────────────────
for _ in $(seq 1 15); do
  port_up "$SIDECAR_PORT" && port_up "$BRIDGE_PORT" && port_up "$CORS_PORT" && port_up "$WEBUI_PORT" && break
  sleep 2
done

echo
echo "=== СТАТУС ==="
port_up "$SIDECAR_PORT" && echo "  ✓ сайдкар       :$SIDECAR_PORT" || echo "  ✗ сайдкар       :$SIDECAR_PORT НЕ ПОДНЯЛСЯ (лог /tmp/mem-sc.log)"
port_up "$BRIDGE_PORT"  && echo "  ✓ мост          :$BRIDGE_PORT"  || echo "  ✗ мост          :$BRIDGE_PORT НЕ ПОДНЯЛСЯ (лог /tmp/mcp-bridge-supervisor.log)"
port_up "$CORS_PORT"    && echo "  ✓ CORS-обёртка  :$CORS_PORT"    || echo "  ✗ CORS-обёртка  :$CORS_PORT НЕ ПОДНЯЛАСЬ (лог /tmp/mcp-cors.log)"
port_up "$WEBUI_PORT"   && echo "  ✓ вебчат        :$WEBUI_PORT"   || echo "  ✗ вебчат        :$WEBUI_PORT НЕ ПОДНЯЛСЯ (лог /tmp/webui.log)"
echo
echo "=== URL ДЛЯ КЛИЕНТОВ ==="
echo "  MCP SSE для браузерных клиентов : http://127.0.0.1:${CORS_PORT}/sse"
echo "  MCP Streamable HTTP (надёжнее)  : http://127.0.0.1:${CORS_PORT}/mcp"
echo "  HTTP сайдкара (curl/скрипты)    : http://127.0.0.1:${SIDECAR_PORT}"
echo "  stdio-клиенты без мостов        : scripts/xdmcp.sh memory <base-folder> --write"
echo
echo "  Останов всей экосистемы: scripts/stop_all.sh"
