#!/usr/bin/env bash
# ============================================================================
# MULTIAGENT (docs/tasks/2.2.0/59): the writer + 2 lock-free inspectors + the
# second-writer refusal scenario — the probe's shapes (2026-12-03) scripted.
#
# The topology under test: ONE writer (the app holding the folder lock, committing
# rounds), N lock-free CLI inspectors (the live-folder honesty: IN USE +
# journalRecords carry the un-checkpointed commits), the second-writer refusal with
# the holder pid, the post-close exactness.
#
# Usage: bash scripts/multi-agent-scenario.sh [holdSeconds]
# Prerequisites: mvn install -DskipTests (the engine in the local repo); the shaded
# tools jar (built here); python3 (the JSON asserts).
# ============================================================================
set -euo pipefail
HOLD="${1:-14}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SCRATCH="$(mktemp -d /tmp/multi-agent-XXXXXX)"
ENGINE_VERSION=$(sed -n 's|.*<version>\(.*\)</version>.*|\1|p' "$ROOT/pom.xml" | head -1)
TOOLS_VERSION=$(sed -n 's|.*<version>\(.*\)</version>.*|\1|p' "$ROOT/tools/xdstorage-tools/pom.xml" | head -1)
JAR="$ROOT/tools/xdstorage-tools/target/xdstorage-tools-$TOOLS_VERSION.jar"

fail() { echo "❌ FAIL: $*" >&2; exit 1; }
pass() { echo "✅ $*"; }
echo "═══ MULTIAGENT: the writer + N inspectors scenario (hold=${HOLD}s) ═══"
echo "scratch: $SCRATCH"

cd "$ROOT"

# ---- build: the engine is already installed; the shaded jar + the scenario classes
mvn -q -f tools/xdstorage-tools/pom.xml clean package -DskipTests || fail "the tools jar failed"
EJAR=$(find ~/.m2/repository/io/github/xdstorage/xdstorage/$ENGINE_VERSION -name "xdstorage-$ENGINE_VERSION.jar" | head -1)
DEPS_FILE="$SCRATCH/deps.txt"
mvn -q dependency:build-classpath -Dmdep.outputFile="$DEPS_FILE" || fail "the classpath failed"
DEPS=$(cat "$DEPS_FILE")
mkdir -p "$SCRATCH/classes"
javac -proc:none -cp "$EJAR" -d "$SCRATCH/classes" \
    scripts/multi-agent/AgentNote.java scripts/multi-agent/AgentWriter.java \
    || fail "the scenario classes failed"
pass "the jar + the scenario classes built"

DB="$SCRATCH/agent-db"

# ---- the writer holds the folder and commits rounds
java -cp "$SCRATCH/classes:$EJAR:$DEPS" AgentWriter "$DB" "$HOLD" > "$SCRATCH/writer.log" 2>&1 &
WRITER=$!
for i in $(seq 1 60); do grep -q "READY" "$SCRATCH/writer.log" 2>/dev/null && break; sleep 1; done
grep -q "READY" "$SCRATCH/writer.log" || { tail -5 "$SCRATCH/writer.log"; fail "the writer never became READY"; }
pass "the writer holds the folder (committed $(grep READY "$SCRATCH/writer.log" | sed 's/.*committed=//'))"

# ---- the two lock-free inspectors in parallel (the live honesty)
java -jar "$JAR" inspect "$DB" --json > "$SCRATCH/inspA.json" 2>/dev/null || true
java -jar "$JAR" inspect "$DB" --json > "$SCRATCH/inspB.json" 2>/dev/null || true
for INS in inspA inspB; do
  python3 - "$SCRATCH/$INS.json" << 'PYEOF' || fail "$INS: the live honesty broken"
import sys, json
d = json.load(open(sys.argv[1]))
findings = " ".join(d.get("findings", []))
assert "IN USE" in findings, "no IN USE finding: " + str(findings)
rows = d.get("classes", [])
assert rows, "no class rows"
jr = sum(r.get("journalRecords", 0) for r in rows)
est = sum(r.get("estimatedRecords", 0) for r in rows)
assert jr > 0, "journalRecords == 0 while the journals hold the commits (THE LIE)"
assert est >= jr, "the estimate < the journal records"
print(f"  {sys.argv[1].split('/')[-1]}: journalRecords={jr} estimated={est} IN USE ✓")
PYEOF
done
pass "both live inspectors: IN USE + the journal-carried records visible (never undercounted)"

# ---- the second writer refuses with the holder pid
java -cp "$SCRATCH/classes:$EJAR:$DEPS" AgentWriter "$DB" 3 > "$SCRATCH/second.log" 2>&1 && \
    fail "the second writer SERVED (the single-writer contract broken)"
grep -qE "locked by another process|pid=" "$SCRATCH/second.log" || { tail -5 "$SCRATCH/second.log"; fail "no holder identity in the refusal"; }
pass "the second writer refused with the holder identity (the coordination signal)"

# ---- the writer closes; the folder becomes the exact closed-folder shape
wait $WRITER
grep -q "WRITER-DONE" "$SCRATCH/writer.log" || fail "the writer did not close cleanly"
java -jar "$JAR" inspect "$DB" --json > "$SCRATCH/after.json" 2>/dev/null || true
python3 - "$SCRATCH/after.json" << PYEOF || fail "the post-close exactness broken"
import sys, json
d = json.load(open(sys.argv[1]))
assert "IN USE" not in " ".join(d.get("findings", [])), "IN USE after the close"
rows = d.get("classes", [])
est = sum(r.get("estimatedRecords", 0) for r in rows)
assert est >= 5, "the closed-folder inspect lost the records: " + str(est)
print(f"  after: verdict={d.get('verdict')} estimated={est} ✓")
PYEOF
pass "the post-close inspect: exact, no IN USE"

echo ""
echo "═══ MULTIAGENT: ALL SHAPES GREEN ═══"
echo "scratch: $SCRATCH (clean up: rm -rf $SCRATCH)"
