#!/usr/bin/env bash
set -euo pipefail

# Reproducible Fear Nightfall v2 7-player benchmark runner.
# Usage: run-bench.sh <server_dir> <label> [i5|4core] [warmup_ticks] [measure_ticks] [keep|fresh]

SERVER_DIR="${1:?server_dir required}"
LABEL="${2:?label required}"
PROFILE="${3:-4core}"
WARMUP="${4:-400}"
MEASURE="${5:-1000}"
WORLD_MODE="${6:-fresh}"

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
JAVA="${JAVA_BIN:-$ROOT_DIR/.bench/tools/graalvm-21/bin/java}"
ASPROF="$ROOT_DIR/.bench/tools/async-profiler-4.6-linux-x64/bin/asprof"
OUT_DIR="$ROOT_DIR/.bench/results/$LABEL"
mkdir -p "$OUT_DIR"

RESULT_JSON="$OUT_DIR/result.json"
FLAME_TXT="$OUT_DIR/flamegraph.txt"
BOOT_LOG="$OUT_DIR/server.log"

cd "$SERVER_DIR"
if [ "$WORLD_MODE" = "fresh" ]; then
  rm -rf world
fi

CMD=(
  "$JAVA"
  @user_jvm_args.txt
  "-Dturbobench.enabled=true"
  "-Dturbobench.players=7"
  "-Dturbobench.warmupTicks=$WARMUP"
  "-Dturbobench.measureTicks=$MEASURE"
  "-Dturbobench.out=$RESULT_JSON"
  "-Dturbobench.asprof=$ASPROF"
  "-Dturbobench.flamegraph=$FLAME_TXT"
  ${BENCH_EXTRA_ARGS:-}
  @libraries/net/minecraftforge/forge/1.20.1-47.4.20/unix_args.txt
  nogui
)

echo "=== Running benchmark [$LABEL] profile=$PROFILE warmup=$WARMUP measure=$MEASURE ==="
if [ "$PROFILE" = "i5" ]; then
  # Emulate Intel Core i5-6500T (4c/4t, PassMark 4762 MT / 1773 ST vs i9-11900K ~3550 ST):
  # Pin to 4 physical cores (0,2,4,6) and cap total CPU bandwidth to 200% with 10ms CFS period.
  systemd-run --user --scope --unit="turboforge-bench-$LABEL-$$" \
    -p AllowedCPUs=0,2,4,6 \
    -p CPUQuota=200% \
    -p CPUQuotaPeriodSec=10ms \
    "${CMD[@]}" > "$BOOT_LOG" 2>&1
elif [ "$PROFILE" = "4core" ]; then
  # Unthrottled 4 physical cores (zero CFS throttle jitter, clean flamegraph + pure MSPT).
  taskset -c 0,2,4,6 "${CMD[@]}" > "$BOOT_LOG" 2>&1
else
  "${CMD[@]}" > "$BOOT_LOG" 2>&1
fi

echo "=== Benchmark [$LABEL] complete ==="
cat "$RESULT_JSON"
if [ -f "$FLAME_TXT" ]; then
  python3 "$ROOT_DIR/scripts/analyze-flamegraph.py" "$FLAME_TXT" "$OUT_DIR/flamegraph.json"
fi
