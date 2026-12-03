#!/usr/bin/env bash
# Starts, resets and stops the failure lab.
#
#   lab/lab.sh up       build and start the lab stack (Docker Compose)
#   lab/lab.sh status   what is running, active breakpoints, where to look
#   lab/lab.sh reset    every breakpoint back to production behaviour and
#                       every Toxiproxy fault removed (data is kept)
#   lab/lab.sh down     stop the stack (data is kept)
#   lab/lab.sh wipe     stop the stack and delete all its data
#
#   TARGET=k8s lab/lab.sh up|status|reset   the same on the local cluster
#                                           (OVERLAY=lab k8s/deploy.sh)
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"

command="${1:?usage: [TARGET=compose|k8s] lab/lab.sh up|status|reset|down|wipe}"
target="${TARGET:-compose}"
context="${KUBE_CONTEXT:-docker-desktop}"

compose() {
  docker compose -f docker-compose.yml -f perf/docker-compose.perf.yml -f docker-compose.lab.yml "$@"
}

# psql inside the PostgreSQL container or pod.
psql_lab() {
  if [ "$target" = k8s ]; then
    kubectl --context "$context" -n finflow exec postgres-0 -- \
      sh -c "psql -U \"\$POSTGRES_USER\" -d finflow -Atc \"$1\""
  else
    docker exec finflow-postgres sh -c "psql -U \"\$POSTGRES_USER\" -d finflow -Atc \"$1\""
  fi
}

# Toxiproxy's API: published on localhost by Compose, reached through
# the deployment in the cluster.
toxiproxy_reset() {
  if [ "$target" = k8s ]; then
    # MSYS_NO_PATHCONV keeps Git Bash on Windows from rewriting the path.
    MSYS_NO_PATHCONV=1 kubectl --context "$context" -n finflow exec deployment/toxiproxy -- \
      /toxiproxy-cli reset >/dev/null
  else
    curl -sf -X POST "http://localhost:${TOXIPROXY_PORT:-8474}/reset" >/dev/null
  fi
}

# The lab's Keycloak role, client and user, for stacks whose realm was
# imported before the lab existed (see lab/keycloak-lab-users.sh).
keycloak_lab_users() {
  if [ "$target" = k8s ]; then
    kubectl --context "$context" -n finflow exec -i deployment/keycloak -- bash -s < lab/keycloak-lab-users.sh
  else
    docker exec -i finflow-keycloak bash -s < lab/keycloak-lab-users.sh
  fi
}

urls() {
  if [ "$target" = k8s ]; then
    cat <<EOF
  Lab console  http://localhost:8190
  API gateway  http://localhost:8180
  Grafana      kubectl --context $context -n finflow port-forward svc/grafana 3000:3000
               then http://localhost:3000/d/finflow-lab-control?var-console_url=http://localhost:8190
EOF
  else
    cat <<EOF
  Lab console  http://localhost:${LAB_CONSOLE_PORT:-8090}
  API gateway  http://localhost:${GATEWAY_PORT:-8080}
  Grafana      http://localhost:${GRAFANA_PORT:-3000}/d/finflow-lab-control
  Prometheus   http://localhost:${PROMETHEUS_PORT:-9090}
  Toxiproxy    http://localhost:${TOXIPROXY_PORT:-8474}/proxies
EOF
  fi
}

case "$command" in
  up)
    if [ "$target" = k8s ]; then
      OVERLAY=lab k8s/deploy.sh
      keycloak_lab_users
    else
      compose up -d --build
      # Toxiproxy reads lab/toxiproxy.json only at startup, and a changed
      # mounted file does not recreate the container.
      compose restart toxiproxy >/dev/null
      keycloak_lab_users
      echo
      echo "FinFlow lab is starting (the transaction service needs ~30s):"
      urls
    fi
    ;;
  status)
    if [ "$target" = compose ]; then
      compose ps --format 'table {{.Service}}\t{{.State}}\t{{.Status}}'
    else
      kubectl --context "$context" -n finflow get pods
    fi
    echo
    echo "Active breakpoints (none means production behaviour):"
    psql_lab "SELECT id || ' = ' || value FROM lab.breakpoints ORDER BY id" | sed 's/^/  /'
    echo
    urls
    ;;
  reset)
    psql_lab "DELETE FROM lab.breakpoints" >/dev/null
    toxiproxy_reset
    echo "Every breakpoint is back to production behaviour and every network fault is removed."
    ;;
  down)
    [ "$target" = compose ] || { echo "down is for Compose; delete the namespace for the cluster" >&2; exit 2; }
    compose down
    ;;
  wipe)
    [ "$target" = compose ] || { echo "wipe is for Compose; delete the namespace for the cluster" >&2; exit 2; }
    compose down -v
    ;;
  *)
    echo "unknown command: $command" >&2
    exit 2
    ;;
esac
