#!/usr/bin/env bash
set -euo pipefail
: "${OPENAI_TUNNEL_ID:?Missing tunnel id}" "${CONTROL_PLANE_API_KEY:?Missing runtime key}"
mkdir -p "$HOME"
cd /app
env -u CONTROL_PLANE_API_KEY -u OPENAI_TUNNEL_ID bash /app/bridge.sh &
bridge_pid=$!
tunnel_pid=""
cleanup() {
  if [[ -n "$tunnel_pid" ]]; then kill "$tunnel_pid" 2>/dev/null || true; fi
  kill "$bridge_pid" 2>/dev/null || true
  wait "$bridge_pid" 2>/dev/null || true
  if [[ -n "$tunnel_pid" ]]; then wait "$tunnel_pid" 2>/dev/null || true; fi
}
trap 'exit 0' INT TERM
trap cleanup EXIT
unset VMOS_SSH_PASSWORD VMOS_SSH_HOST
for i in {1..45}; do
  kill -0 "$bridge_pid" 2>/dev/null || exit 1
  if [[ "$(timeout 5 adb -s localhost:54231 get-state 2>/dev/null || true)" == device ]]; then break; fi
  sleep 2
done
test "$(adb -s localhost:54231 get-state)" = device
profile=/tmp/vmos-mcp-profile.yaml
tunnel-client init --sample sample_mcp_stdio_local --profile vmos-adb --tunnel-id "$OPENAI_TUNNEL_ID" --mcp-command "env -u CONTROL_PLANE_API_KEY -u OPENAI_TUNNEL_ID python /app/server.py"
tunnel-client doctor --profile vmos-adb --explain
tunnel-client run --profile vmos-adb &
tunnel_pid=$!
while kill -0 "$bridge_pid" 2>/dev/null && kill -0 "$tunnel_pid" 2>/dev/null; do sleep 3; done
exit 1
