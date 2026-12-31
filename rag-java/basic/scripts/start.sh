#!/usr/bin/env bash
# Starts reasoncode-rag in one of three modes:
#   local  - PostgreSQL and pgAdmin in Docker, the app as a background JVM on port 8080
#   docker - PostgreSQL, pgAdmin and the app all in Docker Compose on port 8080
#   k8s    - PostgreSQL and pgAdmin in Docker, the app in the local Kubernetes cluster,
#            reached through a port-forward on port 8081
# Usage: scripts/start.sh [local|docker|k8s]
# Values from .env are loaded into the process environment. They are never printed.
# The k8s mode reads k8s/secret.yaml, which must exist and is never printed.
set -euo pipefail

MODE="${1:-local}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

ENV_FILE="$ROOT/.env"
RUN_DIR="$ROOT/.run"
PID_FILE="$RUN_DIR/app.pid"
LOG_FILE="$RUN_DIR/app.log"
PF_PID_FILE="$RUN_DIR/k8s-portforward.pid"
PF_LOG_FILE="$RUN_DIR/k8s-portforward.log"
JAR="$ROOT/build/libs/reasoncode-rag-0.1.0.jar"
IMAGE="reasoncode-rag:0.1.0"
K8S_CONTEXT="${K8S_CONTEXT:-docker-desktop}"
K8S_PORT="${K8S_PORT:-8081}"
PORT="${PORT:-8080}"
REQUIRED_KEYS=(
  OPENAI_API_KEY
  OPENAI_CHAT_MODEL
  OPENAI_EMBEDDING_MODEL
  POSTGRES_USER
  POSTGRES_PASSWORD
  PGADMIN_EMAIL
  PGADMIN_PASSWORD
)

fail() {
  echo "start: $*" >&2
  exit 1
}

case "$MODE" in
  local|docker|k8s) ;;
  *) fail "usage: scripts/start.sh [local|docker|k8s]" ;;
esac

[[ -f "$ENV_FILE" ]] || fail "missing .env. Copy .env.example to .env and fill in the values."

# Check that each required key has a value. Only the key name is reported, never the value.
for key in "${REQUIRED_KEYS[@]}"; do
  if ! grep -Eq "^${key}=.+" "$ENV_FILE"; then
    fail "${key} has no value in .env"
  fi
done

command -v docker >/dev/null 2>&1 || fail "docker is not installed (PostgreSQL and pgAdmin run in Docker)"

# Waits until the health endpoint at $1 reports UP.
wait_for_health() {
  local url="$1" where="$2"
  for _ in $(seq 1 60); do
    if curl -fsS "$url" 2>/dev/null | grep -q '"status":"UP"'; then
      echo "start: UP at $where"
      return 0
    fi
    sleep 2
  done
  fail "service did not report UP within 120 seconds ($where). Check the logs for this mode."
}

mkdir -p "$RUN_DIR"

case "$MODE" in
  local)
    if [[ -f "$PID_FILE" ]] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
      echo "start: already running (pid $(cat "$PID_FILE"))"
      exit 0
    fi

    # Start PostgreSQL and pgAdmin, and wait until PostgreSQL passes its health check.
    docker compose --env-file "$ENV_FILE" up -d --wait postgres pgadmin
    # Read the port from .env (no value is printed, only the port number this script shows).
    PGADMIN_SHOWN_PORT="$(grep -E '^PGADMIN_PORT=.+' "$ENV_FILE" | head -n 1 | cut -d= -f2- || true)"
    echo "start: PostgreSQL and pgAdmin are up (pgAdmin at http://localhost:${PGADMIN_SHOWN_PORT:-5050})"

    ./gradlew --quiet bootJar
    [[ -f "$JAR" ]] || fail "build did not produce $JAR"

    # The subshell loads .env, then exec replaces itself with java, so $! is the JVM's pid.
    (
      set -a
      # shellcheck disable=SC1090
      source "$ENV_FILE"
      set +a
      exec java -jar "$JAR" >> "$LOG_FILE" 2>&1
    ) &
    echo $! > "$PID_FILE"
    echo "start: local JVM started (pid $(cat "$PID_FILE")), logs in $LOG_FILE"
    wait_for_health "http://localhost:${PORT}/actuator/health" "http://localhost:${PORT}"
    ;;

  docker)
    docker compose --env-file "$ENV_FILE" up -d --build --wait
    wait_for_health "http://localhost:${PORT}/actuator/health" "http://localhost:${PORT}"
    ;;

  k8s)
    command -v kubectl >/dev/null 2>&1 || fail "kubectl is not installed"
    # Refuse to apply manifests to any cluster other than the expected local one.
    CURRENT_CONTEXT="$(kubectl config current-context 2>/dev/null || true)"
    [[ "$CURRENT_CONTEXT" == "$K8S_CONTEXT" ]] || fail "kubectl context is '${CURRENT_CONTEXT:-none}', expected '$K8S_CONTEXT'. Switch context or set K8S_CONTEXT."
    [[ -f "$ROOT/k8s/secret.yaml" ]] || fail "missing k8s/secret.yaml. Copy k8s/secret.example.yaml and fill in the values."
    if [[ -f "$PF_PID_FILE" ]] && kill -0 "$(cat "$PF_PID_FILE")" 2>/dev/null; then
      echo "start: k8s port-forward already running (pid $(cat "$PF_PID_FILE"))"
      exit 0
    fi

    # The app image is built locally. Docker Desktop Kubernetes uses it directly (imagePullPolicy: IfNotPresent).
    docker build -t "$IMAGE" .
    docker compose --env-file "$ENV_FILE" up -d --wait postgres pgadmin
    echo "start: PostgreSQL and pgAdmin are up"

    kubectl apply -f k8s/configmap.yaml -f k8s/secret.yaml -f k8s/deployment.yaml -f k8s/service.yaml
    kubectl rollout status deployment/reasoncode-rag --timeout=180s

    # Forward the Service to localhost in the background. The pid is kept so stop.sh can end it.
    kubectl port-forward svc/reasoncode-rag "${K8S_PORT}:80" >> "$PF_LOG_FILE" 2>&1 &
    echo $! > "$PF_PID_FILE"
    echo "start: k8s app deployed; port-forward pid $(cat "$PF_PID_FILE"), logs in $PF_LOG_FILE"
    wait_for_health "http://localhost:${K8S_PORT}/actuator/health" "http://localhost:${K8S_PORT} (Kubernetes)"
    ;;
esac
