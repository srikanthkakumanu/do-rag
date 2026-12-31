# reasoncode-rag

A RAG service for chargeback dispute analysts. Ask a question about card-network dispute rules and get a streamed answer with citations to the source files. Answers are decision support: always verify against the source.

For step-by-step examples, see [TUTORIAL.md](TUTORIAL.md).

## Stack
- Java 27, Gradle (Groovy DSL), Spring Boot 4.1.4, Spring AI 2.0.x
- OpenAI for chat and embeddings
- PostgreSQL 17 with the pgvector extension as the vector store, browsed with pgAdmin
- JUnit 5 and Spring Boot test support
- Docker and Kubernetes

## Prerequisites
- JDK 27 on `PATH` (`java -version` shows 27)
- Docker with Compose. PostgreSQL and pgAdmin always run in Docker, in both modes.
- An OpenAI API key, and an embedding model whose output dimension is 1536 (for example `text-embedding-3-small`)

## Setup
1. Copy the key names: `cp .env.example .env`
2. Edit `.env` and fill in your keys and database and pgAdmin credentials. Never commit `.env`, and never paste keys into the command line.
3. Make the scripts executable once: `chmod +x scripts/*.sh`

## Run
```bash
scripts/start.sh local     # starts postgres and pgadmin in Docker, then runs the app in the background
scripts/stop.sh local      # stops the app and the database containers (data kept)

scripts/start.sh docker    # starts everything in Docker
scripts/stop.sh docker     # docker compose down (data volumes kept)
```
`start.sh` checks that `.env` exists and that the required names are set, without printing values. It waits for PostgreSQL to be healthy and for `/actuator/health` before reporting success. Run one mode at a time, because both use port 8080.

On first start, the app creates the `rag_chunks` table and the HNSW index, and enables the `vector` extension if the database user is allowed to.

## pgAdmin
Open http://localhost:5050 and log in with `PGADMIN_EMAIL` and `PGADMIN_PASSWORD` from `.env`. Register a server once:
- Host name: `postgres` (the name inside the Docker network; do not use `localhost`)
- Port: `5432`
- Database: `reasoncode_rag` (or your `POSTGRES_DB`)
- Username and password: `POSTGRES_USER` and `POSTGRES_PASSWORD`

Stored chunks are in the `rag_chunks` table: `id`, `content`, `metadata` (JSON with `chunk_id`, `doc_id`, `content_hash`, `heading_path`) and `embedding`.

## Endpoints
| Method | Path | Purpose |
|---|---|---|
| POST | `/api/ingest` | Load, scrub, split, chunk and store the corpus in `data/corpus` |
| GET | `/api/ask?q=...` | Ask a question; streams the answer over SSE |
| GET | `/actuator/health` | Health check |
| GET | `/actuator/metrics` | Metrics |

`/api/ask` sends one `token` event per word, then one `done` event with `refused`, `reason`, `citations`, `notice` and `queryId`. An optional `X-User-Role` header is recorded in the audit event. Only letters, digits, `_` and `-` are kept, up to 32 characters.

Answers are checked in full before the first token is sent. A refused answer says why in `reason`, for example `no_context`, `no_citations` or `unknown_citation`.

## Run on local Kubernetes (Docker Desktop)
`scripts/start.sh k8s` deploys to the local cluster. It refuses to run unless the current kubectl context is `docker-desktop` (override with `K8S_CONTEXT`). It needs `k8s/secret.yaml`, which is git-ignored: create it from `k8s/secret.example.yaml` first. The script builds the image, starts PostgreSQL and pgAdmin in Docker, applies the manifests, waits for the rollout, and port-forwards the Service to `http://localhost:8081`. The pods reach the database on your Mac through `POSTGRES_HOST=host.docker.internal`.

`scripts/stop.sh k8s` removes the Deployment and Service, stops the port-forward, and stops the database containers. It keeps the ConfigMap and Secret.

## Deploy to a remote cluster
```bash
docker build -t reasoncode-rag:0.1.0 .
cp k8s/secret.example.yaml k8s/secret.yaml   # then put real keys and the database password in the copy
# fill in the non-secret values in k8s/configmap.yaml, including POSTGRES_HOST
kubectl apply -f k8s/configmap.yaml -f k8s/secret.yaml -f k8s/deployment.yaml -f k8s/service.yaml
```
The manifests do not create a database. Point `POSTGRES_HOST` at a managed PostgreSQL 15 or later that has the pgvector extension available, and create the user and database first. The app needs permission to run `CREATE EXTENSION vector` once, or the extension must already be enabled. The image needs to be pushed to a registry your cluster can pull from, and the Deployment's `image:` set to that path. The corpus is baked into the image at `/app/data/corpus`. Run `POST /api/ingest` once after each deploy that changes the corpus.

## Known limitations
- Cardholder names are not detected. The scrubber finds card numbers, CVV next to a keyword, labelled account numbers, email addresses and phone numbers.
- Phone detection is pattern-based, so a long reference number can be redacted by mistake. Redaction is one-way.
- Token counts are approximated as 4 characters per token.
- Retrieval uses one embedding per question. The `rag_chunks` embedding column is fixed at 1536 dimensions. If you change `OPENAI_EMBEDDING_MODEL` to a model with another dimension, drop `rag_chunks` in pgAdmin (`DROP TABLE rag_chunks;`), change `dimensions` in `application.yml`, and run ingestion again.
- pgAdmin and PostgreSQL are bound to 127.0.0.1 for local use. They are not secured for network access.
- The eval set has 9 questions. It is a smoke test, not a full quality measure.

## Test
```bash
./gradlew test       # unit and integration tests (no database or OpenAI needed)
./gradlew goldenEval # golden question eval (needs .env with real keys and the database running)
./gradlew build      # everything
```

## Project docs
- `PROJECT.md`: what and why, glossary, architecture
- `PLAN.md`: phases and risks
- `TASK.md`: task checklist
- `CLAUDE.md`: conventions for Claude Code

## Compliance
Card numbers (PAN), CVV, and personal data are scrubbed before storage, retrieval, LLM calls and logging. Logs record IDs and hashes only. See `.claude/rules/security-compliance.md`.

The example card number on line 22 of `data/corpus/sop-evidence-packaging.md` (`4111 1111 1111 1111`, a network test PAN) is deliberate. It is the sample that the ingestion and golden eval tests use to prove the scrubber redacts it end to end. Do not replace it with a real number.
