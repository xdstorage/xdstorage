#!/usr/bin/env bash
# CONTENTIONPROBE (docs/tasks/2.2.0/26): one matrix cell = one driver JVM + ONE JFR
# recording started on READY (the fill must not pollute the window — the house rule).
# The park-side evidence = jdk.ThreadPark (the monitor events do NOT fire for j.u.c
# locks); the conflict side comes from the driver's RESULT line.
#
# Usage: scripts/contention-probe.sh <threads> <hotPercent> <windowSec> <N> <outDir>
set -uo pipefail
THREADS=${1:?threads}
HOT=${2:?hotPercent}
WINDOW=${3:?windowSec}
N=${4:?N}
OUT=${5:?outDir}
ROOT_DIR=$(cd "$(dirname "$0")/.." && pwd)
mkdir -p "$OUT"
LOG="$OUT/t${THREADS}-hot${HOT}.log"
JFR="$OUT/t${THREADS}-hot${HOT}.jfr"

CP="$ROOT_DIR/target/test-classes:$ROOT_DIR/target/classes:$(mvn -B -q dependency:build-classpath -f "$ROOT_DIR/pom.xml" -Dmdep.outputFile=/dev/stdout -Dmdep.includeScope=test 2>/dev/null)"

java -Dlog4j.configurationFile=file:"$ROOT_DIR/docs/perf/benchmark-log4j2.xml" -Xmx2g \
    -cp "$CP" io.github.xdstorage.performance.XdStorageProfilingDriver \
    concurrent_contention "$N" "$WINDOW" "$THREADS" "$HOT" > "$LOG" 2>&1 &
DRV=$!

# the READY handshake: the profiler attaches AFTER the setup
for i in $(seq 1 600); do
    grep -q "^READY pid=" "$LOG" && break
    if ! kill -0 "$DRV" 2>/dev/null; then
        echo "DRIVER DIED before READY:"; tail -20 "$LOG"; exit 1
    fi
    sleep 0.25
done
PID=$(sed -n 's/^READY pid=//p' "$LOG" | head -1)
echo "[probe] t=$THREADS hot=$HOT pid=$PID — JFR window ${WINDOW}s"

jcmd "$PID" JFR.start name="probe-$THREADS-$HOT" settings=profile duration="${WINDOW}s" \
    filename="$JFR" > /dev/null 2>&1 || echo "[probe] JFR.start failed (the parks evidence is lost)"

wait "$DRV" || true
grep "^\[DRV\] RESULT" "$LOG"

# the park aggregation: the count, the duration histogram, the engine-owned stacks
if [ -f "$JFR" ]; then
    PARKS=$(jfr print --events jdk.ThreadPark "$JFR" 2>/dev/null | grep -c "^jdk.ThreadPark")
    echo "[probe] parks=$PARKS"
    jfr print --events jdk.ThreadPark "$JFR" 2>/dev/null | awk '
        /^jdk.ThreadPark/ { count++; }
        / * duration = / {
            v = $NF + 0
            sum += v; if (v > max) max = v
            if (v >= 1000) over1s++
            if (v >= 100) over100ms++
            if (v >= 10) over10ms++
        }
        /io\.github\.xdstorage/ { eng++ }
        END {
            printf "[probe] park-duration: total=%d sumMs=%.0f maxMs=%.0f over10ms=%d over100ms=%d over1s=%d engineStacks=%d\n",
                   count, sum, max, over10ms, over100ms, over1s, eng
        }'
    # the top park sites: where the engine parks (the stack under the event)
    jfr print --events jdk.ThreadPark --stack-depth 6 "$JFR" 2>/dev/null \
        | grep -A5 "^jdk.ThreadPark" | grep "at io.github.xdstorage" \
        | sed 's/.*at //' | sort | uniq -c | sort -rn | head -5 \
        | sed 's/^/[probe] park-site /'
else
    echo "[probe] NO JFR RECORDING"
fi
