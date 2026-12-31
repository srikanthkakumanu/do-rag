# PLAN.md: phased milestones

Each phase ends with a working, testable state. Tasks for each phase are in `TASK.md`.

## Phase 0: Project skeleton
- Gradle Groovy DSL project, Java 27 toolchain, Spring Boot 4.1.4, Spring AI 2.0.x.
- Package layout (DDD), `.gitignore`, `.env.example`, `.run/` ignored.
- Exit: `./gradlew build` passes with an empty test suite.

## Phase 1: Ingestion pipeline
- Stages in order: load, scrub, split, chunk, store. Each is a port with an adapter and its own unit test.
- Scrubber: Luhn PAN detection, CVV only near card context, PII redaction.
- Store: pgvector upsert with `doc_id` and `content_hash`; re-ingestion is idempotent.
- Exit: ingesting `data/corpus` logs stage counts, and a second run stores nothing new.

## Phase 2: Query and answer
- Query scrubbing, embedding, top-4 retrieval with score threshold.
- Prompt in `answer_v1.st`, delimited untrusted input, OpenAI chat via `ChatClient`.
- SSE streaming endpoint.
- Citation validation, refusal path, "verify against the source" notice.
- Exit: golden questions answer with correct citations over SSE.

## Phase 3: Safety, audit and observability
- One audit event per answer, with IDs only.
- MDC `query_id`, set in `AnswerQuestion` and cleared in its `finally` block. Structured JSON logs in non-local profiles.
- Actuator health and metrics; Spring AI observation metrics.
- Exit: the PAN-in-logs test passes; `/actuator/health` is UP.

## Phase 4: Testing and eval
- Unit tests for scrubber, splitter, chunker and citation validator.
- Integration tests with `@SpringBootTest`, stubbed `ChatModel` and `VectorStore`.
- Golden eval (`goldenEval` Gradle task) over `eval/golden.jsonl`.
- Exit: `./gradlew build` runs the tests with no failures. `./gradlew goldenEval` runs the eval with live keys, so CI does not run it.

## Phase 5: Run and deploy
- `scripts/start.sh` and `scripts/stop.sh` for local and Docker.
- Dockerfile (non-root, layered jar), `docker-compose.yml`.
- Kubernetes: Deployment, Service, ConfigMap, Secret template, probes.
- Exit: `docker compose up` serves the SSE endpoint; manifests pass `kubectl apply --dry-run=client`.

## Phase 6: Documentation
- `README.md` and `TUTORIAL.md` cover every use case with example inputs.
- Exit: each use case in the tutorial can be run by following the document.

## Risks
- Spring AI and Boot version drift: pin Spring AI 2.0.x patch, check the upgrade notes before bumping.
- The pgvector column dimension must match the embedding model; a mismatch fails at store time.
- Prompt injection inside the corpus: covered by a test case in TASK.md.
