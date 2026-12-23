#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BUILD_DIR="$(mktemp -d)"
trap 'rm -rf "$BUILD_DIR"' EXIT

javac --release 21 -d "$BUILD_DIR" \
  "$ROOT/tenio-transport-spi/src/main/java/com/tenio/core/transport/channel/LegacyWritableRetryScheduler.java" \
  "$ROOT/benchmarks/src/test/java/com/tenio/core/transport/channel/RetrySchedulerShutdownSmoke.java"

runs="${RETRY_SCHEDULER_SMOKE_RUNS:-20}"
if ! [[ "$runs" =~ ^[1-9][0-9]*$ ]]; then
  echo "RETRY_SCHEDULER_SMOKE_RUNS must be a positive integer" >&2
  exit 2
fi
for ((run = 1; run <= runs; run++)); do
  java -cp "$BUILD_DIR" com.tenio.core.transport.channel.RetrySchedulerShutdownSmoke
done
