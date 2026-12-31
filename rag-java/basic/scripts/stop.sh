#!/usr/bin/env bash
# Stops what scripts/start.sh started. Safe to run more than once.
# Database data is kept in Docker volumes (pgdata, pgadmin-data) and survives a stop.
# Usage: scripts/stop.sh [local|docker|k8s]
#   local  - stops the app JVM, then the PostgreSQL and pgAdmin containers
#   docker - runs docker compose down (all Compose services)
#   k8s    - stops the port-forward, deletes the app Deployment and Service from the
#            cluster (ConfigMap and Secret are kept), then stops the PostgreSQL and pgAdmin containers
set -euo pipefail

MODE="${1:-local}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

PID_FILE="$ROOT/.run/app.pid"
PF_PID_FILE="$ROOT/.run/k8s-portforward.pid"
K8S_CONTEXT="${K8S_CONTEXT:-docker-desktop}"

fail() {
  echo "stop: $*" >&2
  exit 1
}

# Stops the containers but keeps them and their volumes, so the next start is quick.
stop_database_containers() {
  if command -v docker >/dev/null 2>&1; then
    docker compose stop postgres pgadmin >/dev/null
    echo "stop: PostgreSQL and pgAdmin containers stopped (data kept)"
  else
    echo "stop: docker not installed, database containers not touched"
  fi
}

# Ends the kubectl port-forward started by start.sh k8s, after checking the pid is really one.
stop_port_forward() {
  if [[ ! -f "$PF_PID_FILE" ]]; then
    echo "stop: no k8s port-forward pid file"
    return 0
  fi
  PF_PID="$(cat "$PF_PID_FILE")"
  if kill -0 "$PF_PID" 2>/dev/null && ps -p "$PF_PID" -o command= | grep -q "port-forward"; then
    kill -TERM "$PF_PID"
    echo "stop: k8s port-forward stopped (pid $PF_PID)"
  else
    echo "stop: k8s port-forward not running"
  fi
  rm -f "$PF_PID_FILE"
}

case "$MODE" in
  local)
    if [[ ! -f "$PID_FILE" ]]; then
      echo "stop: no app pid file"
      stop_database_containers
      exit 0
    fi
    PID="$(cat "$PID_FILE")"
    if ! kill -0 "$PID" 2>/dev/null; then
      rm -f "$PID_FILE"
      echo "stop: app not running (stale pid file removed)"
      stop_database_containers
      exit 0
    fi
    # Refuse to signal a process that is not this application's JVM.
    if ! ps -p "$PID" -o command= | grep -q "reasoncode-rag"; then
      rm -f "$PID_FILE"
      fail "pid $PID is not reasoncode-rag; pid file removed, nothing stopped"
    fi
    kill -TERM "$PID"
    for _ in $(seq 1 30); do
      kill -0 "$PID" 2>/dev/null || break
      sleep 1
    done
    if kill -0 "$PID" 2>/dev/null; then
      kill -KILL "$PID"
      echo "stop: pid $PID did not exit in 30 seconds, killed"
    else
      echo "stop: stopped pid $PID"
    fi
    rm -f "$PID_FILE"
    stop_database_containers
    ;;

  docker)
    command -v docker >/dev/null 2>&1 || fail "docker is not installed"
    docker compose down
    ;;

  k8s)
    command -v kubectl >/dev/null 2>&1 || fail "kubectl is not installed"
    CURRENT_CONTEXT="$(kubectl config current-context 2>/dev/null || true)"
    [[ "$CURRENT_CONTEXT" == "$K8S_CONTEXT" ]] || fail "kubectl context is '${CURRENT_CONTEXT:-none}', expected '$K8S_CONTEXT'. Switch context or set K8S_CONTEXT."
    stop_port_forward
    # Keep the ConfigMap and Secret, so the next start.sh k8s reuses the settings.
    kubectl delete -f k8s/deployment.yaml -f k8s/service.yaml --ignore-not-found
    stop_database_containers
    ;;

  *)
    fail "usage: scripts/stop.sh [local|docker|k8s]"
    ;;
esac
