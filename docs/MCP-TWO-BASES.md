# Две базы знаний как MCP для Qwen

Каждая база = своя цепочка: **сайдкар** (держит seat записи) →
**супервизор** (mcp-proxy SSE) → **CORS-мост** (Streamable HTTP для
клиентов). Все три процесса самолечащиеся — падают и поднимаются сами.

## Текущая раскладка портов

| База | Сайдкар (write seat) | SSE мост | HTTP для клиента |
|---|---|---|---|
| **kb** (главная база знаний) | :18096 | :9900 | **:9901/mcp** |
| **apocalipsis** (эзотерика) | :18098 | :9902 | **:9903/mcp** |
| **senior-java** (инженерная база) | :18100 | :9912 | **:9913/mcp** |

## Подъём цепочек (после ребута машины)

```bash
cd /home/evgeny/Java/projects/xdstore

# 1. Сайдкары (write seat каждой базы)
java -Dsun.net.httpserver.nodelay=true -cp "tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar:$HOME/.m2/repository/io/github/xdstorage/xdstorage/2.3.0/xdstorage-2.3.0.jar:$HOME/.m2/repository/org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar:$HOME/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:$HOME/.m2/repository/ch/qos/logback/logback-classic/1.5.8/logback-classic-1.5.8.jar:$HOME/.m2/repository/ch/qos/logback/logback-core/1.5.8/logback-core-1.5.8.jar" \
  io.github.xdstorage.tools.XdToolsCli sidecar $HOME/xdstore-kb --port 18096 --write &
java -Dsun.net.httpserver.nodelay=true -cp "tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar:$HOME/.m2/repository/io/github/xdstorage/xdstorage/2.3.0/xdstorage-2.3.0.jar:$HOME/.m2/repository/org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar:$HOME/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:$HOME/.m2/repository/ch/qos/logback/logback-classic/1.5.8/logback-classic-1.5.8.jar:$HOME/.m2/repository/ch/qos/logback/logback-core/1.5.8/logback-core-1.5.8.jar" \
  io.github.xdstorage.tools.XdToolsCli sidecar $HOME/xdstorage-bases/apocalipsis --port 18098 --write &

# 2. Супервизоры мостов (параметризованный скрипт: база порт write-url)
bash scripts/mcp_bridge_supervisor.sh &                                                    # kb → :9900
bash scripts/mcp_bridge_supervisor.sh $HOME/xdstorage-bases/apocalipsis 9902 \
  http://127.0.0.1:18098/write &                                                           # apo → :9902

# 3. CORS-мосты (env-параметры: MCP_UPSTREAM, MCP_CORS_PORT)
MCP_UPSTREAM=http://127.0.0.1:9912 MCP_CORS_PORT=9913 \
  python3 -u scripts/mcp_cors_bridge.py &                                                  # senior-java → :9913
python3 -u scripts/mcp_cors_bridge.py &                                                    # kb → :9901
MCP_UPSTREAM=http://127.0.0.1:9902 MCP_CORS_PORT=9903 \
  python3 -u scripts/mcp_cors_bridge.py &                                                  # apo → :9903

# 4. Проверка
bash scripts/mcp-ping.sh                       # kb-цепь целиком
curl -s -X POST http://127.0.0.1:9903/mcp -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"probe","version":"1"}}}'
# → {"result":{"serverInfo":{"name":"xdstorage-mcp","version":"2.3.0"},...
```

## Конфиг Qwen (qwen-agent MCP)

```python
cfg_lingfin = {
    "llm": {...},
    "mcpServers": {
        "kb-knowledge": {
            "url": "http://127.0.0.1:9901/mcp",
        },
        "apocalipsis": {
            "url": "http://127.0.0.1:9903/mcp",
        },
    },
}
```

## Важно: одинаковые имена инструментов

Обе базы отдают **одни и те же имена** (`memory_search`, `memory_read`,
`memory_write`, …) — это один и тот же MCP-сервер, просто над разными
папками. Как обойти:

1. **Лучший вариант**: два разных агента/инстанса Qwen — один с kb
   (главные знания), второй с apocalipsis (эзотерика). Интерфейс один,
   базы разные;
2. Если harness умеет namespacing (инструменты `servername__toolname`) —
   просто включи;
3. Если harness склеивает списки и падает на конфликте имён — скажи,
   сделаю префиксы инструментов (`kb_memory_*` / `apo_memory_*`) — это
   маленький инкремент в XdMcp.

## Диагностика

- `bash scripts/mcp-ping.sh` — цепь kb;
- `curl http://127.0.0.1:1809x/health` — жив ли сайдкар базы;
- `tail /tmp/mcp-supervisor*.log` — мост умирал/поднимался;
- инструменты пустые при `tools/list` без хендшейка — норма транспорта:
  полный initialize + tools/list в одной сессии отвечают.
