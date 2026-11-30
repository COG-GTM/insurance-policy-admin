#!/usr/bin/env bash
# Boot a built facade jar with the local (H2) profile and capture its responses.
# Usage: parity/run.sh <jar> <java-home> <out-dir> [port]
set -euo pipefail
JAR=$1; JH=$2; OUT=$3; PORT=${4:-18090}
HERE="$(cd "$(dirname "$0")" && pwd)"
if curl -s -o /dev/null "http://localhost:$PORT/"; then
  echo "port $PORT is already in use; pick another port" >&2; exit 1
fi
# Loopback only: the Java 8 baseline exposes unauthenticated actuator endpoints.
"$JH/bin/java" -jar "$JAR" --spring.profiles.active=local --server.address=127.0.0.1 --server.port="$PORT" > "$OUT.log" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null || true' EXIT
for _ in $(seq 1 60); do
  curl -s -o /dev/null "http://localhost:$PORT/manage/health" && break
  kill -0 $PID 2>/dev/null || { cat "$OUT.log"; exit 1; }
  sleep 1
done
"$JH/bin/java" -version 2>&1 | head -1
kill -0 $PID 2>/dev/null || { cat "$OUT.log"; exit 1; }
python3 "$HERE/capture.py" --base-url "http://localhost:$PORT" --out "$OUT"
