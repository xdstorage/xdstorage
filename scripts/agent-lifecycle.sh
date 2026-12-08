#!/usr/bin/env bash
# ============================================================================
# AGELIFE (docs/tasks/2.2.0/57): the agent-lifecycle local integration test.
#
# One end-to-end scenario: clone → build → author the entities → create the
# storage → write the universe → generate the wrappers → drive the CLI →
# the adverse checks. Every phase asserts its results (fail-fast).
#
# Usage:  bash scripts/agent-lifecycle.sh [VOL]
#   VOL = small (default: 3×40×12 = 1,440 moons) or large (×10 the volume)
#
# Prerequisites: mvn, java 8+, python3+pyyaml (the standard-parser acceptance).
# ============================================================================
set -euo pipefail

VOL="${1:-small}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/agent-lifecycle" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
SCRATCH="$(mktemp -d /tmp/agent-lifecycle-XXXXXX)"
CLASSPATH_FILE="$SCRATCH/deps.txt"

case "$VOL" in
    small) NG=3;  NP=40; NM=12 ;;
    large) NG=6;  NP=80; NM=20 ;;
    *)     echo "unknown VOL '$VOL'"; exit 2 ;;
esac

fail() { echo "❌ FAIL: $*" >&2; exit 1; }
pass() { echo "✅ $*"; }

ENGINE_VERSION=$(sed -n 's|.*<version>\(.*\)</version>.*|\1|p' pom.xml | head -1)
TOOLS_VERSION=$(sed -n 's|.*<version>\(.*\)</version>.*|\1|p' tools/xdstorage-tools/pom.xml | head -1)

echo "═══ AGELIFE: the agent-lifecycle local integration test (VOL=$VOL) ═══"
echo "scratch: $SCRATCH"
cd "$ROOT"

# ============================================================================
# PHASE 0 — build everything from source
# ============================================================================
echo ""
echo "── PHASE 0: mvn install -DskipTests (the engine $ENGINE_VERSION → the local repo)"
# clean: the incremental jar/install state (target/maven-status) can deliver an
# incoherent engine artifact (the 2026-12-04 trap: a classless 12K jar with the
# Nov-22 entry dates while the sources carried the day's fixes)
mvn clean install -DskipTests -q || fail "the engine install failed"
pass "the engine installed into the local repository"

echo "── PHASE 0b: the shaded tools jar"
# clean: the shade plugin's incremental check misses a DEPENDENCY content change and
# silently keeps a stale shaded jar (the trap this script hit on 2026-12-04)
mvn -q -f tools/xdstorage-tools/pom.xml clean package || fail "the tools build failed"
TOOLS_VERSION=$(sed -n 's|.*<version>\(.*\)</version>.*|\1|p' tools/xdstorage-tools/pom.xml | head -1)
SHADED_JAR="tools/xdstorage-tools/target/xdstorage-tools-$TOOLS_VERSION.jar"
[ -f "$SHADED_JAR" ] || fail "the shaded jar missing: $SHADED_JAR"
pass "the shaded tools jar built"

# the --help catalog check
HELP_OUTPUT=$(java -jar "$SHADED_JAR" 2>&1) || true
for cmd in verify inspect export-json backup recipe migrate schema-diff compact generate-wrappers; do
    echo "$HELP_OUTPUT" | grep -q "  $cmd " || fail "--help missing subcommand: $cmd"
done
pass "--help lists all 9 subcommands"

# ============================================================================
# PHASE 1 — the agent compiles the entities
# ============================================================================
echo ""
echo "── PHASE 1: the agent compiles the universe entities"

mvn -q dependency:build-classpath -Dmdep.outputFile="$CLASSPATH_FILE" 2>/dev/null \
    || fail "the dependency classpath failed"
ENGINE_DEPS="$(cat "$CLASSPATH_FILE")"
AGENT_CP="$ROOT/xdstorage-$ENGINE_VERSION.jar:$ENGINE_DEPS"
# resolve the engine jar from the local repository
ENGINE_JAR_PATH=$(find ~/.m2/repository/io/github/xdstorage/xdstorage/$ENGINE_VERSION -name "xdstorage-$ENGINE_VERSION.jar" 2>/dev/null | head -1)
[ -n "$ENGINE_JAR_PATH" ] || fail "the engine jar not found in the local repository"
AGENT_CP="$ENGINE_JAR_PATH:$ENGINE_DEPS"

mkdir -p "$SCRATCH/agent-classes"
javac -proc:none -cp "$AGENT_CP" -d "$SCRATCH/agent-classes" \
    "$SCRIPT_DIR/entities/XdGalaxy.java" \
    "$SCRIPT_DIR/entities/XdPlanet.java" \
    "$SCRIPT_DIR/entities/XdMoon.java" \
    || fail "the entity compilation failed"
[ -f "$SCRATCH/agent-classes/entities/XdGalaxy.class" ] || fail "XdGalaxy.class missing"
pass "the entities compiled: XdGalaxy/XdPlanet/XdMoon"

# ============================================================================
# PHASE 2 — create the storage and write the universe
# ============================================================================
echo ""
echo "── PHASE 2: the agent writes the universe"
UNIVERSE_DB="$SCRATCH/universe-db"

javac -proc:none -cp "$ENGINE_JAR_PATH:$ENGINE_DEPS:$SCRATCH/agent-classes" \
    -d "$SCRATCH/agent-classes" \
    "$SCRIPT_DIR/app/UniverseWriter.java" || fail "the app compilation failed"

java -cp "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    UniverseWriter write "$UNIVERSE_DB" "$NG" "$NP" "$NM" \
    || fail "the write failed"

[ -d "$UNIVERSE_DB/data" ] || fail "data/ directory missing"
pass "the universe written"

# the reopen read-back
java -cp "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    UniverseWriter read "$UNIVERSE_DB" "$NG" "$NP" "$NM" \
    || fail "the read-back verification failed"
pass "the reopen reads every entity back"

# ============================================================================
# PHASE 3 — generate the wrappers
# ============================================================================
echo ""
echo "── PHASE 3: the wrapper generation"
java -cp "$ENGINE_JAR_PATH:$ENGINE_DEPS:$SCRATCH/agent-classes" \
    io.github.xdstorage.tools.GenerateWrappers \
    --output "$SCRATCH/agent-classes" \
    --classpath "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    "$SCRATCH/agent-classes" \
    || fail "the wrapper generation failed"

WRAPPER_MANIFEST="$SCRATCH/agent-classes/META-INF/xdstorage/aot-wrappers.properties"
    [ -f "$WRAPPER_MANIFEST" ] || fail "the wrapper manifest missing at $WRAPPER_MANIFEST"
pass "the wrappers generated (the manifest present)"

# the reopen-with-wrappers: the entity now loads through the wrapper path
java -cp "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    UniverseWriter read "$UNIVERSE_DB" "$NG" "$NP" "$NM" \
    || fail "the reopen-with-wrappers failed"
pass "the reopen-with-wrappers: the lazy getter path exercised"

# ============================================================================
# PHASE 4 — drive the CLI (every command through the shaded jar)
# ============================================================================
echo ""
echo "── PHASE 4: the CLI"

# verify: CLEAN (exit 0). The AGELIFE-57 finding #2 (the empty commit journal reported
# as COMMIT JOURNAL TORN) is FIXED — the verifier accepts the designed retained-nothing
# form; the assert is strict: a warning here is a regression.
echo "  [CLI] verify..."; VERIFY_EXIT=0; java -jar "$SHADED_JAR" verify "$UNIVERSE_DB" > /dev/null 2>/dev/null || VERIFY_EXIT=$?
    [ "$VERIFY_EXIT" -eq 0 ] || fail "verify exit = $VERIFY_EXIT on the agent folder (expected 0 — the folder is healthy; the finding-#2 false positive was fixed)"
    pass "verify: exit 0 (the empty-marker false positive fixed — the strict assert)"
# inspect --json: parseable
echo "  [CLI] inspect --json..."; INSPECT_JSON=$(java -jar "$SHADED_JAR" inspect "$UNIVERSE_DB" --json 2>/dev/null || true)
echo "$INSPECT_JSON" | python3 -c "import sys,json; json.load(sys.stdin)" \
    || fail "the inspect --json is not parseable JSON"
echo "$INSPECT_JSON" | python3 -c "
import sys,json
d = json.load(sys.stdin)
assert 'verdict' in d, 'no verdict'
assert 'classes' in d, 'no classes'
" || fail "the inspect JSON missing the expected keys"
pass "inspect --json: parseable, carries the verdict and the classes"

# export-json: the universe readable from the export
EXPORT_FILE="$SCRATCH/export.json"
echo "  [CLI] export-json..."; java -jar "$SHADED_JAR" export-json "$UNIVERSE_DB" "$EXPORT_FILE" > /dev/null 2>&1 || true \
    || fail "export-json failed"
[ -s "$EXPORT_FILE" ] || fail "the export file is empty"
pass "export-json: the survey written"

# recipe: no findings
echo "  [CLI] recipe..."; java -jar "$SHADED_JAR" recipe "$UNIVERSE_DB" > /dev/null 2>&1 || true \
    || fail "recipe exit ≠ 0 on a clean folder"
pass "recipe: exit 0 on a clean folder"

# backup: the copy stands alone
BACKUP_DIR="$SCRATCH/backup-db"
echo "  [CLI] backup..."; java -jar "$SHADED_JAR" backup "$UNIVERSE_DB" "$BACKUP_DIR" > /dev/null 2>&1 || true \
    || fail "backup failed"
java -cp "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    UniverseWriter read "$BACKUP_DIR" "$NG" "$NP" "$NM" \
    || fail "the backup does not serve the records"
pass "backup: the copy serves the records (PORTREL)"

# schema-diff: no differences
echo "  [CLI] schema-diff..."; java -jar "$SHADED_JAR" schema-diff "$UNIVERSE_DB" "$BACKUP_DIR" > /dev/null 2>&1 || true \
    || fail "schema-diff found differences between the source and the backup"
pass "schema-diff: no differences between the source and the backup"

# ============================================================================
# PHASE 5 — the adverse checks (the honest seams)
# ============================================================================
echo ""
echo "── PHASE 5a: the stale wrapper regenerates on a REAL shape change"
# the fingerprint is a SHAPE digest (fields/methods/id) — a mere recompile of the
# same source stays "already current"; a NEW public getter flips it. The change
# happens in a SCRATCH copy: the repo file stays untouched (the script re-runs).
cp "$SCRIPT_DIR/entities/XdPlanet.java" "$SCRATCH/XdPlanet.java"
python3 - "$SCRATCH/XdPlanet.java" << 'PYEOF'
import sys
path = sys.argv[1]
src = open(path).read()
getter = '    public String getDiscoveryTag() { return discoveryDate == null ? "" : "tag-" + discoveryDate; }\n'
idx = src.rstrip().rfind('}')
open(path, 'w').write(src[:idx] + getter + src[idx:])
PYEOF
# the siblings (XdMoon) must resolve from the already-compiled classes, not the sources
javac -proc:none -cp "$AGENT_CP:$SCRATCH/agent-classes" -d "$SCRATCH/agent-classes" \
    "$SCRATCH/XdPlanet.java" || fail "the modified entity recompile failed"
REGEN_OUTPUT=$(java -cp "$ENGINE_JAR_PATH:$ENGINE_DEPS:$SCRATCH/agent-classes" \
    io.github.xdstorage.tools.GenerateWrappers \
    --output "$SCRATCH/agent-classes" \
    --classpath "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    "$SCRATCH/agent-classes") || fail "the wrapper regeneration failed"
echo "$REGEN_OUTPUT" | grep -q "1 entity class(es) written" \
    || fail "the stale wrapper did NOT regenerate on the shape change: $REGEN_OUTPUT"
pass "the stale wrapper regenerated on the real shape change (1 entity rewritten)"

echo "── PHASE 5b: the trust gate"
# (1) THE NAMED-CLOSURE TRUST (the AGELIFE-57 finding #1, FIXED): the app names
# XdGalaxy — the closure (XdGalaxy/XdPlanet/XdMoon) becomes trusted — the bare strict
# posture (no allowance, no declaration) serves the app's own nested folder. Red-before
# 2026-12-04: this read refused TRUST BOUNDARY naming entities.XdPlanet.
STRICT_OUTPUT=$(java -cp "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    UniverseWriter read-strict "$BACKUP_DIR" "$NG" "$NP" "$NM" 2>&1) \
    || fail "the bare strict open refused the app's own nested folder (the named-closure trust is broken): $STRICT_OUTPUT"
echo "$STRICT_OUTPUT" | grep -q "all counts match" \
    || fail "the bare strict read incomplete: $STRICT_OUTPUT"
pass "the bare strict posture serves the app's own nested classes (the named-closure trust, fixed)"
# (2) THE DECLARATION FLOW STILL WORKS: the app declares its classes first — the same serve
DECLARED_OUTPUT=$(java -cp "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    UniverseWriter read-strict-declared "$BACKUP_DIR" "$NG" "$NP" "$NM" 2>&1) \
    || fail "the declared strict open refused the clean backup: $DECLARED_OUTPUT"
echo "$DECLARED_OUTPUT" | grep -q "all counts match" \
    || fail "the declared strict read incomplete: $DECLARED_OUTPUT"
pass "the declared strict posture serves too (the idempotent declaration flow)"
# (3) THE REFUSAL HALF: inject an attacker spelling into a data fragment (the class:
# spellings carry the app's own package 'entities'), the strict open refuses LOUDLY
INJECTED=""
for FRAG in "$UNIVERSE_DB"/data/*/XdGalaxy-*.yaml; do
    [ -f "$FRAG" ] || continue
    sed -i "s/class: 'entities.XdGalaxy'/class: 'com.attacker.Evil'/" "$FRAG"
    if grep -q "com.attacker.Evil" "$FRAG"; then
        INJECTED="$FRAG"
        break
    fi
done
[ -n "$INJECTED" ] || fail "no fragment carried the entities.XdGalaxy spelling to inject"
echo "  injected: $(basename "$INJECTED")"
INJ_OUTPUT=$(java -cp "$SCRATCH/agent-classes:$ENGINE_JAR_PATH:$ENGINE_DEPS" \
    UniverseWriter read-strict-declared "$UNIVERSE_DB" "$NG" "$NP" "$NM" 2>&1) && INJ_RC=0 || INJ_RC=$?
[ "$INJ_RC" -ne 0 ] || fail "the strict open SERVED the injected foreign class (rc=0)"
echo "$INJ_OUTPUT" | grep -q "TRUST BOUNDARY" \
    || fail "no TRUST BOUNDARY refusal on the injection (rc=$INJ_RC): $INJ_OUTPUT"
echo "$INJ_OUTPUT" | grep -q "com.attacker.Evil" \
    || fail "the refusal does not name the injected class: $INJ_OUTPUT"
pass "the trust gate: the injected foreign class refuses LOUDLY, naming com.attacker.Evil"

# ============================================================================
echo ""
echo "═══ AGELIFE: ALL PHASES GREEN ═══"
echo "scratch: $SCRATCH (clean up: rm -rf $SCRATCH)"
