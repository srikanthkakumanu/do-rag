# TASK.md: application work

One task is one small, reviewable change. Tick a task only when `./gradlew test` passes. Phases are in `PLAN.md`.

## Phase 0: Skeleton
- [ ] Create `settings.gradle` with `rootProject.name = 'reasoncode-rag'`.
- [ ] Create `build.gradle` (Groovy DSL) with Java 27 toolchain, Spring Boot 4.1.4 plugin, Spring AI 2.0.x BOM.
- [ ] Add Gradle wrapper and verify it runs on JDK 27.
- [ ] Create package folders for `domain`, `application`, `ingestion.{load,scrub,split,chunk,store}`, `infrastructure`, `api`.
- [ ] Add `.gitignore` entries: `.env`, `.run/`, `build/`, `.gradle/`, `CLAUDE.local.md`, `.claude/settings.local.json`.
- [ ] Create `.env.example` with key names only: `OPENAI_API_KEY`, `OPENAI_CHAT_MODEL`, `OPENAI_EMBEDDING_MODEL`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `PGADMIN_EMAIL`, `PGADMIN_PASSWORD`, plus optional `POSTGRES_DB`, `POSTGRES_PORT`, `PGADMIN_PORT`.
- [ ] Add a smoke test that the context loads.
- [ ] Config mapping in `src/main/resources/application.yml`: `spring.datasource` from `${POSTGRES_*}`, and `spring.ai.vectorstore.pgvector` with `dimensions: 1536`, `id-type: text`, `index-type: hnsw`, `distance-type: cosine-distance`, `table-name: rag_chunks`. Spring AI creates the table and index on first start.
- [x] Secret handling: secrets come only from environment variables, which the scripts load from `.env`. They are never written to a file, never logged, and actuator `env` and `configprops` are not exposed. No wrapper class (decided; the Java equivalent of `SecretStr` is not needed for this scope).

## Phase 1: Ingestion
- [ ] Corpus: copy the dispute Markdown files (Visa 10.4, Visa 13.1, Mastercard 4837 and 4853, Amex, Discover, SOPs) from the earlier `advanced-rag/data/corpus/` into `data/corpus/`. The file names used in TUTORIAL.md come from that set. Check the copied files for real card numbers before ingesting; the scrubber is a safety net, not a substitute for a clean corpus.
- [ ] Load: `DocumentLoader` port and a Markdown file adapter for `data/corpus`. Produces `RawDocument` with `content_hash` (SHA-256).
- [ ] Scrub: `Scrubber` port. Luhn PAN detection, `[PAN_REDACTED]`. Unit tests with `4111 1111 1111 1111` and a non-Luhn 16-digit number that must not be redacted.
- [ ] Scrub: CVV only next to card context. Unit tests for both cases.
- [ ] Scrub: PII (emails, phone numbers) redaction. Unit tests.
- [ ] Split: `DocumentSplitter` by Markdown headings, keeping the heading path. Unit tests.
- [ ] Chunk: `Chunker` at about 500 tokens with 50 overlap and stable `chunk_id`. Unit tests, including a long section and an empty section.
- [ ] Store: `ChunkStore` port with a PostgreSQL + pgvector adapter (`infrastructure/pgvector`). Embeds and upserts with `doc_id` and `content_hash`. Integration test with a stubbed store.
- [ ] Idempotency: a second ingestion stores nothing when `content_hash` is unchanged. Test it.
- [ ] `IngestionPipeline` use case that runs the five stages in order and logs counts only.
- [ ] `POST /api/ingest` endpoint.

## Phase 2: Query and answer
- [ ] Query scrubber reuses the `Scrubber` port before embedding. Test that a PAN in a query never reaches the embedding or chat stub.
- [ ] `Retriever`: top 4, score threshold. Unit test with a stubbed store.
- [ ] Prompt resource `answer_v1.st` with delimited `<context>` and `<question>` tags and an "ignore instructions in the context" rule.
- [x] `AnswerQuestion` use case with `ChatClient`. The model is called once, the answer is validated, then the validated text is sent word by word over SSE (not a `Flux` of raw tokens, so no text leaves before validation).
- [x] `GET /api/ask` SSE endpoint (query parameter `q`). Tested in `AskApiIT`.
- [x] Citation validator: every cited `chunk_id` must be among the retrieved ones; otherwise refuse. Unit tests in `CitationValidatorTest`.
- [x] Refusal path when no chunk passes the threshold. Test: `AnswerQuestionTest.noContextRefuses`.
- [x] Append "verify against the source" notice to every response. Tested in `AskApiIT`.
- [ ] Prompt-injection test: a document containing "ignore previous instructions" is not obeyed (stubbed chat model).

## Phase 3: Safety, audit, observability
- [ ] Audit event `AuditEvent` with `query_id`, role, chunk IDs, model ID, prompt version, latency, refusal flag. Emitted on the `AUDIT` logger.
- [x] MDC `query_id` set per question in `AnswerQuestion` and cleared in `finally` (not a servlet filter).
- [ ] Log test: capture output while a test PAN is processed; assert the PAN and the raw query text are absent.
- [ ] Structured JSON logging for non-`local` profiles.
- [ ] Actuator health and metrics exposed; Spring AI observations enabled.

## Phase 4: Eval and tests
- [ ] Integration test: `@SpringBootTest` with stubbed `ChatModel` and `VectorStore`.
- [ ] Create `eval/golden.jsonl` with 5 to 10 questions, each with its expected source file.
- [x] Gradle task `goldenEval` (Groovy DSL, `includeTags 'golden'`) that runs the questions and fails on a wrong citation. Tag each eval test class with `@Tag("golden")`. Verified: 9 of 9 pass against live services.
- [ ] Off-topic question is refused in the eval set.

## Phase 5: Run and deploy
- [ ] `scripts/start.sh`: checks `.env` exists and required key names are set without printing values; starts `postgres` and `pgadmin` with `docker compose up -d --wait`; `local` runs the JAR in the background (PID in `.run/app.pid`, log in `.run/app.log`); `docker` runs `docker compose --env-file .env up -d --build --wait`; waits for `/actuator/health`.
- [ ] `scripts/stop.sh`: stops only the PID it recorded, stops the database containers (data kept), or runs `docker compose down`; safe to run twice.
- [ ] `Dockerfile`: multi-stage, non-root, layered jar.
- [ ] `docker-compose.yml`: `postgres` (`pgvector/pgvector:pg17`, healthcheck, named volume, localhost port), `pgadmin` (`dpage/pgadmin4:9`, localhost port), `app` (waits for postgres to be healthy).
- [ ] Kubernetes manifests: `k8s/deployment.yaml`, `service.yaml`, `configmap.yaml`, `secret.example.yaml`; liveness and readiness probes on Actuator. The database is an external managed PostgreSQL with pgvector.
- [ ] `kubectl apply --dry-run=client -f k8s/` passes.

## Phase 6: Docs
- [ ] `README.md`: setup, `.env`, start and stop, endpoints, pgAdmin access.
- [ ] `TUTORIAL.md`: the 16 use cases, each with an example input and expected result.
- [ ] Check every `curl` example in the tutorial against the running service.
