#!/usr/bin/env bash
# Supervise one authorized SSH forward; never expose ADB on a public interface.
set -euo pipefail
: "${VMOS_SSH_HOST:?Missing host}" "${VMOS_SSH_PASSWORD:?Missing password}"
[[ "$VMOS_SSH_HOST" =~ ^[A-Za-z0-9.-]+$ ]] || exit 2
serial=localhost:54231
child=""
cleanup() {
  if [[ -n "$child" ]]; then kill "$child" 2>/dev/null || true; wait "$child" 2>/dev/null || true; fi
  adb disconnect "$serial" >/dev/null 2>&1 || true
}
trap 'cleanup; exit 0' INT TERM
trap cleanup EXIT
adb start-server >/dev/null
delay=2
while true; do
  SSHPASS="$VMOS_SSH_PASSWORD" sshpass -e ssh \
    -o StrictHostKeyChecking=accept-new -o ExitOnForwardFailure=yes \
    -o ConnectTimeout=15 -o ServerAliveInterval=15 -o ServerAliveCountMax=3 \
    -o NumberOfPasswordPrompts=1 -p 1824 \
    -L 127.0.0.1:54231:localhost:1 -N "s@$VMOS_SSH_HOST" &
  child=$!
  failures=0
  while kill -0 "$child" 2>/dev/null; do
    if [[ "$(timeout 5 adb -s "$serial" get-state 2>/dev/null || true)" != device ]]; then
      timeout 5 adb disconnect "$serial" >/dev/null 2>&1 || true
      timeout 10 adb connect "$serial" >/dev/null 2>&1 || true
    fi
    if [[ "$(timeout 5 adb -s "$serial" get-state 2>/dev/null || true)" == device ]]; then
      failures=0
      delay=2
    else
      failures=$((failures+1))
      if ((failures >= 4)); then break; fi
    fi
    sleep 5
  done
  kill "$child" 2>/dev/null || true
  wait "$child" 2>/dev/null || true
  child=""
  adb disconnect "$serial" >/dev/null 2>&1 || true
  echo "VMOS bridge disconnected; retry in ${delay}s" >&2
  sleep "$delay"
  delay=$((delay*2))
  if ((delay > 60)); then delay=60; fi
done
