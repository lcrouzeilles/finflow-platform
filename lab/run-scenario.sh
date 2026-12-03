#!/usr/bin/env bash
# Runs one guided scenario through the lab console's API and prints its log,
# optionally loading a preset first (or resetting with "reset").
#
#   lab/run-scenario.sh <scenario-id> [preset|reset]
#   LAB_CONSOLE_URL=http://localhost:8190 lab/run-scenario.sh ...   (cluster)
#
# Exits 0 when the system behaved correctly, 1 when the scenario observed
# damage, 2 when it could not run.
set -euo pipefail

console="${LAB_CONSOLE_URL:-http://localhost:${LAB_CONSOLE_PORT:-8090}}"
scenario="${1:?usage: lab/run-scenario.sh <scenario-id> [preset|reset]}"
setup="${2:-}"

if [ "$setup" = reset ]; then
  curl -sf -X POST "$console/api/reset" >/dev/null
elif [ -n "$setup" ]; then
  curl -sf -X POST "$console/api/presets/$setup" >/dev/null
fi

run_id="$(curl -sf -X POST "$console/api/scenarios/$scenario/run" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"
[ -n "$run_id" ] || { echo "could not start $scenario" >&2; exit 2; }

while :; do
  runs="$(curl -sf "$console/api/scenarios/runs")"
  status="$(printf '%s' "$runs" | python -c "import sys,json; r=[x for x in json.load(sys.stdin) if x['id']=='$run_id'][0]; print(r['status'])")"
  [ "$status" != RUNNING ] && break
  sleep 1
done

printf '%s' "$runs" | python -c "
import sys, json
r = [x for x in json.load(sys.stdin) if x['id'] == '$run_id'][0]
print(r['title'], '->', r['status'])
for line in r['lines']:
    print('  ' + line)
"
case "$status" in
  CORRECT) exit 0 ;;
  DAMAGED) exit 1 ;;
  *) exit 2 ;;
esac
