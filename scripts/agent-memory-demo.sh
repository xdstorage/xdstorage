#!/usr/bin/env bash
#
# agent-memory-demo — the END-TO-END showcase of the agent-access complex on ONE base:
#
#   1. a fresh agent-memory base (the task-manager app owns the schema);
#   2. the sidecar with --write (the seat holder — the agents' write door);
#   3. an «agent» writes its session notes through POST /write (the gated CRUD);
#   4. an «agent» (another process) READS the memory through the MCP tools;
#   5. the owner's CLI lists the same base simultaneously (MULTIREAD — no seat fight);
#   6. everything shuts down cleanly.
#
# Usage: scripts/agent-memory-demo.sh [workdir]   (default: /tmp/agent-memory-demo)

set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
work="${1:-/tmp/agent-memory-demo}"
app="examples/task-manager"
tm_jar="$here/$app/target/task-manager.jar"
tools_jar="$here/tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar"
app_classes="$here/$app/target/classes"

[ -f "$tm_jar" ] || { echo "the task-manager jar missing — building"; (cd "$here/$app" && mvn -q package -DskipTests); }
[ -f "$tools_jar" ] || { echo "the tools jar missing — building"; (cd "$here" && mvn -q -f tools/xdstorage-tools package -DskipTests); }

rm -rf "$work"; mkdir -p "$work"
cp_txt="$here/$app/target/cp.txt"
[ -f "$cp_txt" ] || mvn -q -f "$here/$app" dependency:build-classpath -Dmdep.outputFile=target/cp.txt

say() { echo; echo "── $* ─────────────────────────────────────────────"; }

say "1. the owner declares the schema: the project + the first task seed (the MODEL gains Task)"
java -jar "$tm_jar" --data "$work/memory" project add agent-memory >/dev/null
java -jar "$tm_jar" --data "$work/memory" add "[seed] the schema declaration task" -p agent-memory -s done >/dev/null

say "2. the sidecar with --write — the agents' write door (the seat holder)"
java -Dsun.net.httpserver.nodelay=true -cp "$tools_jar:$app_classes:$(cat "$cp_txt")" io.github.xdstorage.tools.XdToolsCli sidecar "$work/memory" --port 18090 --write > "$work/sidecar.log" 2>&1 &
sidecar_pid=$!
for _ in $(seq 1 20); do grep -q 'serving' "$work/sidecar.log" 2>/dev/null && break; sleep 0.5; done
grep -q 'WRITE UNLOCKED' "$work/sidecar.log" || { echo "the sidecar failed:"; cat "$work/sidecar.log"; exit 1; }
echo "the sidecar is up: WRITE UNLOCKED (the seat holder)"

note() { # an «agent» writes one memory note through the gated POST /write — the answer checked
    local answer
    answer=$(curl -s -X POST localhost:18090/write -H 'Content-Type: application/json' -d "$1")
    echo "$answer" | grep -q '"ok":true' || { echo "the WRITE refused: $answer"; exit 1; }
}

say "3. the agent writes its session notes (the gated CRUD: save ×3)"
note '{"op":"save","class":"Task","fields":{"title":"[memory] The sidecar write path works","status":"DONE","priority":2}}'
note '{"op":"save","class":"Task","fields":{"title":"[memory] The trust gate: only the declared classes open","status":"DONE","priority":2}}'
note '{"op":"save","class":"Task","fields":{"title":"[memory] TODO: decide the publication of the how-to","status":"OPEN","priority":3}}'
echo "three notes written"

say "4. the LOCK-FREE readers beside the seat holder (the one-writer rule)"
java -jar "$tm_jar" --data "$work/memory" inspect --json 2>/dev/null | python3 -c 'import json,sys; d=json.load(sys.stdin); print("inspect (no lock):", json.dumps({c["class"].split(".")[-1]: c.get("records") for c in d.get("classes",[])}, ensure_ascii=False))' 2>/dev/null || true
echo "and the read-only MOUNT sidecar opens beside the seat holder:"
java -jar "$tools_jar" sidecar "$work/memory" --port 18091 > "$work/mount.log" 2>&1 &
mount_pid=$!
sleep 3
curl -s localhost:18091/health | head -c 120; echo "   <- the mount beside the seat holder"

say "5. a NEW agent reads the memory through the MCP tools (the stdio pipe, storage_export:"
say "   the mount-safe read — the indexed queries on a live-writer base stay the XPROC kernel)"
printf '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"storage_export","arguments":{"class":"Task"}}}\n' \
  | java -cp "$tools_jar:$app_classes:$(cat "$cp_txt")" io.github.xdstorage.tools.XdToolsCli mcp "$work/memory" 2>/dev/null \
  | grep '^{' \
  | python3 -c 'import json,sys
for line in sys.stdin:
    m=json.loads(line)
    text=m["result"]["content"][0]["text"]
    d=json.loads(text)
    notes=[r["title"] for r in d.get("records",[]) if str(r.get("title","")).startswith("[memory]")]
    print("the agent memory via MCP:", notes)'

say "6. the cleanup"
kill "$mount_pid" 2>/dev/null || true
kill "$sidecar_pid" 2>/dev/null || true
sleep 1
echo "the demo base kept at: $work/memory  (poke it: ./scripts/xdshell.sh $app $work/memory)"
