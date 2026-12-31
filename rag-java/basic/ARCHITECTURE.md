# Architecture: reasoncode-rag

This document explains how the Basic RAG service is built, how it runs, and how it was built with an AI coding agent (Claude Code). It is written from the code and configuration in this repository. Where something is not done yet, the document says so.

## Table of contents
- [1. Overview](#1-overview)
- [2. System context](#2-system-context)
- [3. Layers and packages](#3-layers-and-packages)
- [4. Ingestion pipeline](#4-ingestion-pipeline)
- [5. Question and answer pipeline](#5-question-and-answer-pipeline)
- [6. Data model](#6-data-model)
- [7. Security and compliance](#7-security-and-compliance)
- [8. Configuration and secrets](#8-configuration-and-secrets)
- [9. Deployment and operations](#9-deployment-and-operations)
- [10. Testing and evaluation](#10-testing-and-evaluation)
- [11. Agentic engineering: how the project was built](#11-agentic-engineering-how-the-project-was-built)
- [12. Harness engineering: guardrails around the agent](#12-harness-engineering-guardrails-around-the-agent)
- [13. Limitations and decisions](#13-limitations-and-decisions)
- [14. Quick reference: where to change things](#14-quick-reference-where-to-change-things)

## Diagram index
- [Component architecture](#31-component-architecture)
- [Run modes and deployment](#91a-run-modes-and-deployment)
- [System context](#2-system-context)
- [Layers and dependency rule](#3-layers-and-packages)
- [Ingestion decision flow](#45-ingestion-decision-flow)
- [Question sequence](#5-question-and-answer-pipeline)
- [Answer outcome map](#54-answer-outcome-map)
- [Streaming and error flow](#55-streaming-and-error-flow)
- [Card data flow and scrub points](#75-where-card-data-is-scrubbed)
- [Agentic build workflow](#110-build-workflow)
- [Instruction and hook overview](#121a-instruction-and-hook-overview)
- [Instruction layers](#121-instruction-layers)

---

## 1. Overview

reasoncode-rag is a small retrieval-augmented generation (RAG) service for card-network chargeback rules. A dispute analyst asks a question such as "What evidence do I need for Visa 13.1 merchandise not received?". The service finds the matching rule text in a local corpus of Markdown files and returns a streamed answer. Every factual sentence cites the chunk it came from. Every response carries the notice "Decision support only, not policy. Verify against the source before acting."

**The runtime is RAG, not an agent.** At run time the language model has no tools and no write access. The service makes one model call per question. The model's output is checked (see section 5), and only then is it sent to the analyst. Nothing the model writes can change data or trigger an action.

**An agent built the project.** Claude Code wrote most of the code, tests and configuration, working from task lists and rules. Section 11 describes that process. Section 12 describes the guardrails around it.

| Item | Value |
|---|---|
| Language and runtime | Java 27 (Gradle toolchain) |
| Framework | Spring Boot 4.1.4, Spring MVC, Spring Actuator |
| AI | Spring AI 2.0.4, OpenAI chat and embeddings |
| Vector store | PostgreSQL 17 with pgvector, through Spring AI `PgVectorStore` |
| Build | Gradle, Groovy DSL |
| Packaging | Docker (multi-stage, non-root), Docker Compose, Kubernetes manifests |
| Users | Dispute analysts (ask questions), platform engineers (ingest, deploy, operate) |

Out of scope for version 1: authentication, hybrid search, reranking, a knowledge graph, multi-turn memory, a user interface.

---

## 2. System context

```mermaid
flowchart LR
    analyst[Dispute analyst] -->|GET api ask SSE| api[reasoncode-rag API]
    ops[Platform engineer] -->|POST api ingest| api
    ops -->|browse tables| pgadmin[pgAdmin]
    corpus[Markdown corpus data corpus] -->|read at ingest| api
    api -->|embeddings and chat| openai[OpenAI API]
    api -->|vector store and SQL| pg[(PostgreSQL with pgvector)]
    pgadmin --> pg
```

- **Analysts** use the SSE endpoint. They never see the database or the model.
- **Platform engineers** run ingestion, read health and metrics, and browse stored chunks in pgAdmin.
- **OpenAI** receives scrubbed text only: scrubbed chunks for embedding, and a scrubbed question plus retrieved chunks for the chat call.
- **PostgreSQL** holds the chunk text, metadata and embedding vectors. No card data is stored (section 7).

---

## 3. Layers and packages

The code follows domain-driven design with ports and adapters. The package root is `com.reasoncode.rag`.

```mermaid
flowchart TB
    api[api: REST and SSE controllers] --> app[application: use cases]
    app --> ports[application port: ChunkSearch, AnswerGenerator]
    app --> dom[domain: values and rules]
    app --> ing[ingestion: five stage ports]
    infra[infrastructure: OpenAI and pgvector adapters] -.implements.-> ports
    infra -.implements.-> ing
    cfg[config: RagProperties] --> app
```

| Package | What it holds | Depends on |
|---|---|---|
| `domain` | `RawDocument`, `Section`, `Chunk`, `Answer`, `CitationValidator` | Java only |
| `application` | `AnswerQuestion`, `IngestionPipeline`, `IngestionReport`, `AnswerResult`, `IngestionBusyException` | domain, ports, ingestion ports |
| `application.port` | `ChunkSearch`, `AnswerGenerator` (interfaces the question flow needs) | domain |
| `application.audit` | `AuditEvent` (the record), `AuditLogger` (writes it) | domain values |
| `ingestion.load` | `DocumentLoader` port, `MarkdownDirectoryLoader` adapter | config |
| `ingestion.scrub` | `Scrubber` port, `SensitiveDataScrubber` adapter, `LuhnCheck` | none |
| `ingestion.split` | `DocumentSplitter` port, `MarkdownHeadingSplitter` adapter | domain |
| `ingestion.chunk` | `Chunker` port, `TokenBudgetChunker` adapter | config, domain |
| `ingestion.store` | `ChunkStore` port | domain |
| `infrastructure.openai` | `OpenAiAnswerGenerator` (chat), `ContextPromptBuilder` (escapes and tags the prompt) | Spring AI |
| `infrastructure.pgvector` | `PgVectorChunkStore` (ingestion store), `PgVectorChunkSearch` (retrieval) | Spring AI, JDBC |
| `api` | `AskController` (SSE), `IngestController` (REST) | application |
| `config` | `RagProperties` (typed, validated, non-secret settings) | Spring Boot |

**Dependency rule.** `domain` imports nothing from Spring. `DomainBoundaryTest` checks this at build time. The `ddd-boundary-reviewer` subagent checks it on request. Ports are interfaces in the package that uses them. Each ingestion stage has one port and one adapter, with a banner comment at the top of the class.

### 3.1 Component architecture

The runtime components, grouped by where they run. Arrows show the main calls.

```mermaid
flowchart TB
    subgraph clients[Clients]
        analyst[Analyst using curl or a UI]
        engineer[Platform engineer]
    end
    subgraph app[reasoncode-rag process]
        ask[AskController SSE]
        ingestc[IngestController]
        aq[AnswerQuestion]
        ip[IngestionPipeline]
        scr[SensitiveDataScrubber]
        ldr[MarkdownDirectoryLoader]
        spl[MarkdownHeadingSplitter]
        chk[TokenBudgetChunker]
        cst[PgVectorChunkStore]
        csr[PgVectorChunkSearch]
        gen[OpenAiAnswerGenerator]
        cv[CitationValidator]
        al[AuditLogger]
        act[Actuator health and metrics]
    end
    subgraph ext[External services]
        oai[OpenAI chat and embeddings]
        pg[(PostgreSQL with pgvector)]
        corp[Markdown corpus in data corpus]
    end
    analyst --> ask
    engineer --> ingestc
    engineer --> act
    ask --> aq
    aq --> scr
    aq --> csr
    aq --> gen
    aq --> cv
    aq --> al
    ingestc --> ip
    ip --> ldr
    ip --> scr
    ip --> spl
    ip --> chk
    ip --> cst
    ldr --> corp
    csr --> pg
    cst --> pg
    csr --> oai
    cst --> oai
    gen --> oai
```

---

## 4. Ingestion pipeline

Ingestion runs five stages in a fixed order. `IngestionPipeline.run()` calls them in sequence. No stage is skipped or merged. Scrubbing happens before any later stage sees the text.

```mermaid
sequenceDiagram
    participant C as Corpus files
    participant L as Load
    participant S as Scrub
    participant P as Split
    participant K as Chunk
    participant T as Store
    participant V as pgvector
    C->>L: Markdown files
    L->>S: RawDocument with docId and contentHash
    S->>P: scrubbed RawDocument
    P->>K: Section list with heading path
    K->>T: Chunk list with chunkId
    T->>V: check then replace
```

### 4.1 Stage by stage

| Stage | Class | What it does |
|---|---|---|
| 1. Load | `MarkdownDirectoryLoader` | Reads each `*.md` file in `rag.corpus-path`. `docId` is the file name without `.md`. `contentHash` is the SHA-256 of the original text. |
| 2. Scrub | `SensitiveDataScrubber` | Redacts card numbers, CVV and account numbers next to a keyword, emails and phone numbers. Details in section 7. |
| 3. Split | `MarkdownHeadingSplitter` | Starts a new section at every heading. Keeps the heading path, for example `Visa 13.1 > Evidence`. Text before the first heading gets an empty path. Empty sections are dropped. |
| 4. Chunk | `TokenBudgetChunker` | Cuts each section into windows of at most 500 tokens, with 50 tokens of overlap. Tokens are estimated as 4 characters. Cuts prefer whitespace. A window never crosses a section boundary. `chunkId` is `docId#index`, so IDs are stable while the text is unchanged. |
| 5. Store | `PgVectorChunkStore` | Writes chunks to the `rag_chunks` table through Spring AI. Embeddings come from the configured OpenAI embedding model. |

### 4.2 Idempotent re-ingestion

Running ingestion twice must not store anything new. `PgVectorChunkStore.isCurrent(docId, contentHash)` runs one SQL query on the stored metadata:

```sql
SELECT EXISTS (SELECT 1 FROM rag_chunks
               WHERE metadata->>'doc_id' = ? AND metadata->>'content_hash' = ?)
```

- If the document and hash match, the document is **skipped**. No embedding call is made.
- If the hash differs (the file changed), the old chunks are deleted by a `doc_id` filter, and the new chunks are added. A changed document replaces its old chunks completely.

This check used to run a similarity search, which sent the document ID to OpenAI for embedding on every check. The SQL check replaced it, so a second ingest of the unchanged corpus costs nothing.

### 4.3 Concurrency and logs

- `IngestionPipeline` holds a `ReentrantLock`. A second `POST /api/ingest` while one runs gets `IngestionBusyException`, which the controller turns into HTTP 409.
- The lock lives in one JVM. See section 13 for what this means with several replicas.
- Logs record stage names, document IDs, content hashes and counts. They never record chunk text.

### 4.4 Example result

On the 9-file corpus, the first run reports `split=47`, `chunked=47`, `stored=47`. Later runs report `stored=0` and `skipped=9`.

### 4.5 Ingestion decision flow

The same five stages as a decision flow. The lock, and the skip or replace choice per document, are shown explicitly.

```mermaid
flowchart TD
    start([Start ingest]) --> lock{Lock free?}
    lock -- no --> busy[409 Ingestion is already running]
    lock -- yes --> load[Stage 1 load all md files]
    load --> nextdoc{More documents?}
    nextdoc -- no --> report[Return IngestionReport]
    nextdoc -- yes --> scrub[Stage 2 scrub text]
    scrub --> split[Stage 3 split by heading]
    split --> chunk[Stage 4 chunk into windows]
    chunk --> cur{Stored doc_id and content_hash match?}
    cur -- yes --> skip[Count as skipped no embedding call]
    cur -- no --> del[Delete old chunks by doc_id]
    del --> add[Stage 5 add new chunks with embeddings]
    add --> stored[Count as stored]
    skip --> nextdoc
    stored --> nextdoc
```

---

## 5. Question and answer pipeline

```mermaid
sequenceDiagram
    participant U as Analyst
    participant A as AskController
    participant Q as AnswerQuestion
    participant S as Scrubber
    participant R as ChunkSearch
    participant G as AnswerGenerator
    participant V as CitationValidator
    participant L as AuditLogger
    U->>A: GET api ask with q
    A->>Q: answer question and role
    Q->>S: scrub question
    Q->>R: top 4 above 0.30
    R-->>Q: chunks or none
    alt no chunks
        Q->>L: audit refusal no_context
    else chunks found
        Q->>G: one chat call with tagged context
        G-->>Q: model text
        Q->>V: validate citations
        alt accepted
            Q->>S: scrub output
            Q->>L: audit answered
        else rejected
            Q->>L: audit refusal with reason
        end
    end
    Q-->>A: AnswerResult
    A-->>U: token events then done event
```

### 5.1 Step by step

1. **Input checks.** `AskController` rejects a missing or blank `q` and a question over 1000 characters, with HTTP 400. The `X-User-Role` header is cleaned to letters, digits, `_` and `-`, at most 32 characters. The default role is `anonymous`.
2. **Scrub the question.** The same scrubber as ingestion runs first. A card number in the question never reaches retrieval or the model.
3. **Retrieve.** `PgVectorChunkSearch` asks Spring AI for the top 4 chunks above a similarity threshold of 0.30. Spring AI embeds the question and runs a cosine-distance search with an HNSW index.
4. **No context means refusal.** If nothing passes the threshold, the model is not called. The answer is the fixed text "The corpus does not cover this question…" and the reason is `no_context`.
5. **Build the prompt.** `ContextPromptBuilder` puts each chunk in a `<chunk id="…" heading="…">` element inside `<context>`, and the question in `<question>`. Chunk text, headings and the question are XML-escaped, so they cannot close the tags.
6. **One chat call.** `OpenAiAnswerGenerator` sends the system prompt from `prompts/answer_v1.st` and the tagged user message. The prompt has six rules. The key ones: the tagged text is untrusted data, answer only from chunks, cite every fact as `[cite:CHUNK_ID]`, and reply `NO_ANSWER` if the chunks do not answer the question. The model has no tools.
7. **Validate.** `CitationValidator` checks the output in this order. Each failure gives a reason:

   | Check | Reason on failure |
   |---|---|
   | Output is not empty | `empty_output` |
   | Output does not contain `NO_ANSWER` | `model_declined` |
   | At least one `[cite:ID]` is present | `no_citations` |
   | Every cited ID was among the retrieved chunks | `unknown_citation` |
   | Some text remains after the citations are removed | `no_content` |

8. **Scrub the output.** Only after validation, the text is scrubbed again. A card number the model echoes is redacted.
9. **Audit.** One `AuditEvent` is written for every question, whatever the outcome (section 7.4).
10. **Stream.** `AskController` sends the validated answer as `token` SSE events, one word per event, then one `done` event. The `done` event carries `queryId`, `refused`, `reason`, the cited chunk IDs and the verify notice.

### 5.2 Why validate, then stream

The model's text is complete before the first token is sent. An answer that fails validation is replaced by a refusal, so text with bad citations never reaches the analyst. The cost is that the analyst waits for the full answer before seeing any word. For a 250-word limit, that wait is short. The trade-off was chosen on purpose, because the citation check is the main safety control.

### 5.3 Failures

Any exception during the question flow is caught in `AnswerQuestion`. It writes an audit event with `refused=true` and reason `error`, then the exception is rethrown. `AskController` sends an SSE `error` event with a generic message and the verify notice. Exception messages are not sent, because they can echo the input. Only the exception type is logged.

### 5.4 Answer outcome map

Every question ends in one of these outcomes. Each one writes one audit event.

```mermaid
flowchart TD
    q([Question received]) --> valid{q present and at most 1000 chars?}
    valid -- no --> bad[HTTP 400 no audit event]
    valid -- yes --> scrubq[Scrub question]
    scrubq --> ret[Retrieve top 4 above 0.30]
    ret --> any{Any chunks found?}
    any -- no --> r1[Refuse with no_context and no model call]
    any -- yes --> call[One chat call]
    call -. exception .-> err[Audit reason error then SSE error event]
    call --> v{CitationValidator}
    v -- empty_output --> r2[Refuse with generic text]
    v -- model_declined --> r2
    v -- no_citations --> r2
    v -- unknown_citation --> r2
    v -- no_content --> r2
    v -- ok --> scrubo[Scrub output]
    scrubo --> ok[Answer with citations]
    r1 --> audit[Audit event with IDs only]
    r2 --> audit
    ok --> audit
    audit --> sse[SSE token events then done event]
```

### 5.5 Streaming and error flow

The answer is produced in full before the stream starts. The stream runs on a virtual thread, so the HTTP request is not held by the model call.

```mermaid
sequenceDiagram
    participant C as Client
    participant A as AskController
    participant Q as AnswerQuestion
    C->>A: GET api ask with q
    A-->>C: SSE stream opened
    A->>Q: answer in a virtual thread
    alt success
        Q-->>A: validated answer
        loop each word
            A-->>C: event token
        end
        A-->>C: event done with citations and notice
    else exception
        Q-->>A: RuntimeException after audit event error
        A-->>C: event error with generic message and notice
    end
    A-->>C: stream complete
```

---

## 6. Data model

Spring AI creates the table on first start (`initialize-schema: true`). The table name is `rag_chunks`.

| Column | Type | Content |
|---|---|---|
| `id` | text | Chunk ID such as `visa-13-1-not-received#5` |
| `content` | text | Chunk text, after scrubbing |
| `metadata` | jsonb | `chunk_id`, `doc_id`, `content_hash`, `heading_path` |
| `embedding` | vector(1536) | OpenAI embedding |

- The index is HNSW with cosine distance. Both are set in `application.yml`.
- The vector dimension must match the embedding model. 1536 is correct for `text-embedding-3-small`. A different model needs a different dimension and a new table.
- Chunk IDs are text, not UUIDs, because they are readable (`doc#index`).
- The `metadata` queries used by the idempotency check and by the pgAdmin checks depend on `doc_id` and `content_hash` being stored as keys.

---

## 7. Security and compliance

The corpus and queries come from a regulated payments environment (PCI DSS v4, GDPR/CCPA). The rules are in `.claude/rules/security-compliance.md`. This table shows where each rule is enforced.

| Rule | Where it is enforced | How it is checked |
|---|---|---|
| Card numbers (13 to 19 digits, Luhn-valid) are replaced with `[PAN_REDACTED]` | `SensitiveDataScrubber.redactCardNumbers`, `LuhnCheck` | `SensitiveDataScrubberTest`, `LuhnCheckTest` |
| CVV and CVC only when a card keyword is nearby | `SensitiveDataScrubber` (`CVV` pattern) | `SensitiveDataScrubberTest` |
| Account numbers only when labelled | `SensitiveDataScrubber` (`ACCOUNT` pattern) | `SensitiveDataScrubberTest` |
| Emails and phone numbers are redacted | `SensitiveDataScrubber` | `SensitiveDataScrubberTest` |
| Question is scrubbed before retrieval and the model | `AnswerQuestion.answer` | `AnswerQuestionTest.cardNumberNeverLeaves` |
| Model output is scrubbed | `AnswerQuestion.answer` | `AnswerQuestionTest.validAnswerScrubbedOutput` |
| Retrieved text and the question are untrusted | `ContextPromptBuilder` (escaping and tags), `answer_v1.st` rule 1 | `ContextPromptBuilderTest` |
| Model has no tools and no write access | `OpenAiAnswerGenerator` registers no tools | Code review (`pci-reviewer` subagent) |
| Output is shown only after citation validation | `CitationValidator`, `AskController` | `CitationValidatorTest`, `AskApiIT` |
| Logs carry IDs and hashes only | `AuditLogger`, `IngestionPipeline`, `AnswerQuestion` | `AnswerQuestionTest.auditEventHasIdsOnly`, `cardNumberNeverLeaves` (checks the log text) |
| Keys come from the environment only | `application.yml` placeholders | `pci-reviewer` subagent, `block-env.sh` hook |
| Actuator exposes only `health,info,metrics` | `application.yml` (`management.endpoints`) | Configuration review |
| Errors do not reveal details | `application.yml` (`server.error`), `AskController` | `AskApiIT` error event test |
| Each answer has the verify notice | `Answer.VERIFY_NOTICE`, `AskController` `done` and `error` events | `AskApiIT` |
| Test card numbers only | Test fixtures | `testing.md` rule; `verify-pci` command |

### 7.1 Scrubbing order

The scrubber runs in a fixed order: card numbers first, then CVV next to a keyword, then labelled account numbers, then emails, then phone numbers. Card numbers go first so that a card number is not partly matched as a phone number.

### 7.2 What is not detected

- **Cardholder names** are not detected by pattern. The scrubber cannot recognise a person's name in free text. The README lists this limitation. Name handling depends on the corpus and the analyst's inputs.
- **Unlabelled account numbers** are not redacted. Only numbers after words such as "account number" are redacted.

### 7.3 Example card number in the corpus

`data/corpus/sop-evidence-packaging.md` (line 22) contains the network test number `4111 1111 1111 1111`. It is there on purpose. The ingestion and golden tests use it to prove that the scrubber redacts it end to end. The README explains this. Do not replace it with a real number.

### 7.4 Audit

Each answered question writes one `AuditEvent` on the `AUDIT` logger:

```
query_id=<uuid> role=<role> chunk_ids=<ids> model_id=<model> prompt_version=<version>
latency_ms=<n> refusal=<bool> refusal_reason=<reason>
```

The question text and the answer text are never in the event. A failed question is audited too, with `refusal_reason=error`. `AUDIT` is set to `INFO` in `application.yml`, so it can be routed to its own sink later.

### 7.5 Where card data is scrubbed

Card data is scrubbed at three points, before any store, model call or log. The output is scrubbed after validation, so the analyst never sees a number the model echoed.

```mermaid
flowchart LR
    corpusIn[Corpus text] --> s1[Scrub 1 at ingestion]
    s1 --> emb[OpenAI embedding input]
    s1 --> stores[Stored chunk text]
    qIn[Question text] --> s2[Scrub 2 at question]
    s2 --> retr[Retrieval query]
    s2 --> chat[OpenAI chat input inside tags]
    chat --> out[Model output]
    out --> val[Citation validation]
    val --> s3[Scrub 3 at output]
    s3 --> analyst[Analyst]
    s1 -.-> logs[Logs with IDs and hashes only]
    s2 -.-> logs
    s3 -.-> logs
```

---

## 8. Configuration and secrets

| Setting | Where | Notes |
|---|---|---|
| OpenAI key | `spring.ai.openai.api-key: ${OPENAI_API_KEY}` | From the environment. No default. |
| Chat and embedding models | `${OPENAI_CHAT_MODEL}`, `${OPENAI_EMBEDDING_MODEL}` | From the environment. Never hardcoded in Java. |
| PostgreSQL | `spring.datasource` with `${POSTGRES_HOST:localhost}` and the other `POSTGRES_*` names | User and password have no default. |
| Vector store | `spring.ai.vectorstore.pgvector` | `dimensions: 1536`, HNSW, cosine, table `rag_chunks`. |
| Retrieval and chunking | `rag.*` in `application.yml`, bound to `RagProperties` | Top 4, threshold 0.30, 500 and 50 tokens. Constructor checks reject bad values at start. |
| Corpus location | `rag.corpus-path: data/corpus` | Relative to the working directory. |

**Secrets rule.** Secrets come only from environment variables. `scripts/start.sh` reads `.env` and passes the values into the environment. Nothing reads `.env` from Java. `.env.example` lists the names with no values. The agent is blocked from reading `.env` (section 12), and the file is git-ignored.

**Profiles.** The `container` profile (`application-container.yml`) switches to structured logs for Docker and Kubernetes. The default profile keeps readable logs for local use.

---

## 9. Deployment and operations

### 9.1 Run modes

`scripts/start.sh` and `scripts/stop.sh` take one mode argument.

| Mode | Where the app runs | Port | What the script does |
|---|---|---|---|
| `local` | JVM on the Mac, in the background | 8080 | Starts PostgreSQL and pgAdmin with Compose, builds the JAR, starts the app, waits for health. PID in `.run/app.pid`. |
| `docker` | Container from `docker-compose.yml` | 8080 | `docker compose up -d --build --wait`, waits for health. |
| `k8s` | Local Kubernetes (Docker Desktop) | 8081 (port-forward) | Checks the kubectl context is `docker-desktop` (override with `K8S_CONTEXT`), needs `k8s/secret.yaml`, builds the image, applies the manifests, waits for the rollout, starts a port-forward. |

Stop scripts: `local` stops the JVM and the database containers, `docker` runs `compose down` (volumes kept), `k8s` removes the Deployment and Service and keeps the ConfigMap and Secret.

### 9.1a Run modes and deployment

The same application runs in three ways. The table in 9.1 says what each script does. This diagram shows where each part runs.

```mermaid
flowchart LR
    subgraph localm[local mode]
        jvm[JVM app on the Mac port 8080]
        dbL[(PostgreSQL container port 5432)]
        pgaL[pgAdmin container port 5050]
        jvm --> dbL
        pgaL --> dbL
    end
    subgraph dockerm[docker mode]
        appD[App container port 8080]
        dbD[(PostgreSQL container)]
        pgaD[pgAdmin container]
        appD --> dbD
        pgaD --> dbD
    end
    subgraph k8sm[k8s mode on Docker Desktop]
        pf[Port-forward to 8081]
        svc[Service reasoncode-rag]
        pod[Pod running the app as non-root]
        dbK[(PostgreSQL container on the Mac)]
        pf --> svc --> pod
        pod -->|host.docker.internal 5432| dbK
    end
```

### 9.2 Compose services

| Service | Image | Binding | Notes |
|---|---|---|---|
| `postgres` | `pgvector/pgvector:pg17` | `127.0.0.1:5432` | Health check with `pg_isready`. Data in volume `pgdata`. |
| `pgadmin` | `dpage/pgadmin4:9` | `127.0.0.1:5050` | Waits for PostgreSQL to be healthy. |
| `app` | Built from the `Dockerfile` | `127.0.0.1:8080` | Waits for PostgreSQL. |

Every port is bound to `127.0.0.1`, so nothing is reachable from the network.

### 9.3 Image

The `Dockerfile` has two stages. The build stage (`eclipse-temurin:27-jdk`) builds the JAR and splits it into Spring Boot layers. The runtime stage (`eclipse-temurin:27-jre`) copies the layers into a non-root user (UID 10001). It holds no build tools and no secrets. The corpus is copied to `/app/data/corpus`.

### 9.4 Kubernetes

| Manifest | Contents |
|---|---|
| `k8s/configmap.yaml` | Non-secret settings: profile, models, PostgreSQL host, port, database and user. `POSTGRES_HOST` is `host.docker.internal` for Docker Desktop. |
| `k8s/secret.example.yaml` | Template with `REPLACE_ME` values. The real `k8s/secret.yaml` is git-ignored. |
| `k8s/deployment.yaml` | One replica, non-root, all Linux capabilities dropped, readiness and liveness probes on `/actuator/health/readiness` and `/actuator/health/liveness`, `imagePullPolicy: IfNotPresent`. |
| `k8s/service.yaml` | ClusterIP service on port 80 to the `http` container port. |

The manifests do not create a database. A managed PostgreSQL with pgvector is needed in other clusters (README).

### 9.5 Health and metrics

- `/actuator/health` with liveness and readiness groups. Details are never shown.
- `/actuator/info` and `/actuator/metrics`. Nothing else is exposed.

---

## 10. Testing and evaluation

### 10.1 Layers

| Layer | Count | Tools | What it covers |
|---|---|---|---|
| Unit | Most of the 68 | JUnit 5, AssertJ, hand-written stubs | One class each: scrubber, Luhn, splitter, chunker, loader, validator, prompt builder, pgvector adapters, use cases |
| Pipeline | 4 | `FakeChunkStore`, `FakeLoader` | Stage order, idempotency, the concurrency lock (409) |
| Integration | 7 | `@SpringBootTest` with a random port, `AskApiIT` | HTTP and SSE: answer, refusal, injection-like input, error event, missing parameter. `ChatModel`, `VectorStore` and `JdbcTemplate` are mocks, so no network and no database. |
| Architecture | 1 | `DomainBoundaryTest` | No Spring import in `domain` |
| Golden eval | 9 questions | `GoldenEvalTest`, tag `golden` | Live OpenAI and PostgreSQL. Excluded from `./gradlew test`. |

Rules from `.claude/rules/testing.md`: no `Thread.sleep`, fixed IDs, no real card numbers, the test card number only in scrubber tests and in leak tests.

### 10.2 Leak tests

`AnswerQuestionTest.cardNumberNeverLeaves` puts `4111 1111 1111 1111` in a question and checks that the retrieval call, the model call and the captured log text never contain the digits. Ingestion has a matching test for documents.

### 10.3 Golden eval

`./gradlew goldenEval` runs the 9 questions in `eval/golden.jsonl` against the running stack. Each question names the expected source file, or says that a refusal is expected. The Gradle task reads `.env` and passes the values to the test JVM as environment variables. It never prints them. The task is not part of CI because it needs live keys.

The last run passed 9 of 9.

### 10.4 Continuous integration

`.github/workflows/ci.yml` has two jobs:

1. **build**: `./gradlew build` on Java 27, and a check that no `.env` file is committed.
2. **scripts-and-deploy-files**: `bash -n` on both scripts and both hook scripts, `docker compose --env-file .env.example config`, and kubeconform (strict) on the four manifests.

---

## 11. Agentic engineering: how the project was built

"Agentic engineering" here means the way the project was built: an AI agent (Claude Code) did most of the implementation, and people made the decisions. The agent did not run the service.

### 11.1 Working method

The method comes from `CLAUDE.md`, `PROJECT.md`, `PLAN.md` and `TASK.md`:

1. **Plan before code.** The agent read the project documents, then proposed a plan. Non-trivial changes went through plan mode, where the human approved the plan before any file was edited.
2. **One task at a time.** `TASK.md` lists tasks by phase. The agent picks one, makes the smallest change that completes it, runs `./gradlew test`, and then marks it done.
3. **Ask on data handling.** `CLAUDE.md` says: if a requirement is unclear, or touches data handling, stop and ask. The rule was used for the `.env` file, the test PAN and the secrets wording.
4. **Verify with evidence.** Claims were checked with commands and reported with the output, not from memory.
5. **Audit, then fix.** The agent ran a read-only audit against the original requirements and wrote a numbered gap list. The human approved the fix plan and answered the four open decisions. Then the fixes were applied and re-tested.

### 11.0 Build workflow

How one task moved from `TASK.md` to a finished, reported change. The diamonds are the points where a human decision is needed.

```mermaid
flowchart LR
    t[Pick one task from TASK.md] --> plan{Non-trivial change?}
    plan -- yes --> pm[Plan mode and human approval]
    plan -- no --> edit
    pm --> edit[Smallest change with edit tools]
    edit --> rules[Rules and hooks check each action]
    rules --> test[Run gradle test]
    test -- fail --> fix[Fix, or write a failing test first]
    fix --> edit
    test -- pass --> live{Live check needed?}
    live -- yes --> run[goldenEval or start.sh mode and curl]
    live -- no --> report
    run --> report[Report output as evidence]
    report --> tick[Tick the item in TASK.md]
    tick --> human{Data handling or push?}
    human -- yes --> ask[Stop and ask the human]
    human -- no --> t
```

### 11.2 Subagents

| Subagent | File | Tools | Job |
|---|---|---|---|
| `pci-reviewer` | `.claude/agents/pci-reviewer.md` | Read, Grep, Glob | Reviews for card data stored, logged or sent; raw text in logs; keys in code; untrusted text outside tags. Read-only. |
| `ddd-boundary-reviewer` | `.claude/agents/ddd-boundary-reviewer.md` | Read, Grep, Glob | Checks that `domain` has no Spring import and that `application` depends only on domain and ports. Read-only. |
| `test-writer` | `.claude/agents/test-writer.md` | Read, Write, Edit, Bash | Writes JUnit 5 tests for one class: normal path, empty input, one error case. Uses only the network test PAN. Runs `./gradlew test`. |

Subagents are small and narrow. The two reviewers cannot edit files. The test writer must run the tests.

### 11.3 Skills

Skills are short checklists the agent loads when a task matches the description.

| Skill | When it is used | Main steps |
|---|---|---|
| `add-ingestion-stage` | Adding or changing a stage | Keep the order, add a port, add one adapter with a banner, wire it in the pipeline, add unit and integration tests |
| `golden-eval` | Changing prompts, retrieval, chunking or validation | Run `goldenEval`, report each failing question, do not edit `golden.jsonl` without asking |
| `pan-scrubber-check` | Changing the scrubber, splitter, chunker or logging | Confirm each caller scrubs before store, embed, chat or log; run the scrubber tests |

### 11.4 Slash commands

| Command | Tools allowed | Use |
|---|---|---|
| `/ask <question>` | Write, curl | Writes the question to `.run/ask-question.txt`, then calls the API. The question never goes into a shell string, so quotes and `$(…)` are harmless. |
| `/ingest` | curl, `scripts/start.sh` | Starts the service if needed, runs ingestion, reports the counts without printing keys. |
| `/new-stage <name>` | default | Scaffolds a port, adapter and test for a new stage. |
| `/verify-pci` | `./gradlew`, Read, Grep | Runs the scrubber and log tests, greps for `System.out` and concatenated log calls. Reports locations, never matched digits. |

### 11.5 Human decisions

The agent proposed options. The human chose.

| Decision | Who | Result |
|---|---|---|
| Replace Pinecone with PostgreSQL and pgvector | Human, after the Pinecone index failed on its schema | Accepted. Pinecone removed everywhere. |
| Use Spring AI `PgVectorStore` instead of JPA or Hibernate | Human (option A) | Chosen. Spring AI owns the table and HNSW index. |
| Enter keys only in `.env` and never let the agent read it | Human | Enforced by the hook and the deny list (section 12). |
| Keep the example test PAN in the corpus | Human, from the audit options | Kept and documented in the README. |
| Amend the testing rule to allow the test PAN in leak tests | Human | Amended in `testing.md` and `CLAUDE.md`. |
| Reword the secrets rule to the Java equivalent (no wrapper class) | Human | Done. Environment variables only. |
| Narrow the `.env` hook to real reads | Human | Done. Tested with 27 cases. |
| Use SQL for the idempotency check | Human | Done. No embedding call per check. |
| Push to GitHub | Human | The push is denied by project settings. The human runs `git push` in the prompt. |

### 11.6 Verification loop

Each change followed the same loop: edit, run the tests (`./gradlew test`, 68 tests), run the live check where it applies (golden eval, the three run modes, the curl flow), and report the result. A failure found by the loop was fixed and the loop was run again. Examples from this project: a false positive in the `.env` hook, a Boot 4 test package that had moved, and a Mockito null from a mocked `ChatModel`.

---

## 12. Harness engineering: guardrails around the agent

"Harness engineering" means the files and checks that shape and limit the agent: instructions it reads, rules it follows, hooks that run on each action, permissions, and tests. The goal is that the agent's output is safe and repeatable without relying on the agent to remember every rule.

### 12.1 Instruction layers

```mermaid
flowchart TB
    claudemd[CLAUDE.md project memory] --> proj[PROJECT.md imported]
    claudemd --> plan[PLAN.md imported]
    claudemd --> nested[ingestion CLAUDE.md nested rules]
    claudemd --> rules[.claude rules files]
    local[CLAUDE.local.md private, git-ignored] --> claudemd
    rules --> scoped[paths scoping per rule]
```

| Layer | File | Scope | Notes |
|---|---|---|---|
| Project memory | `CLAUDE.md` | Whole project | Commands, stack, package map, ingestion order, security summary, code conventions, workflow. Imports `PROJECT.md` and `PLAN.md` with `@`. |
| Project context | `PROJECT.md` | Whole project | What, why, scope, users, glossary, architecture, quality bars, decisions. |
| Phases | `PLAN.md` | Whole project | Six phases with exit criteria and risks. |
| Tasks | `TASK.md` | Whole project | Checklist by phase. The agent ticks items only after tests pass. |
| Nested rules | `src/main/java/com/reasoncode/rag/ingestion/CLAUDE.md` | Ingestion package | Five stages in order, one port and one adapter, banner comment, one test per stage, scrub before store. |
| Private notes | `CLAUDE.local.md` | This user only | Git-ignored. Holds personal preferences such as how the app is started. |
| Rules | `.claude/rules/*.md` | Scoped by `paths:` | `java-ddd.md` (domain), `logging.md` (all Java), `testing.md` (tests), `security-compliance.md` (always on). |
| Harness checklist | `HARNESS_TODO.md` | Maintainers | The setup checklist that was used to build the harness. Kept on purpose; it is not part of the runtime. |

### 12.1a Instruction and hook overview

The agent reads instructions before it acts. Hooks and settings check each action.

```mermaid
flowchart TB
    subgraph before[Read before the agent acts]
        memory[CLAUDE.md and imports]
        scopedrules[Rules scoped by paths]
        nestedrules[Nested CLAUDE.md in a package]
    end
    subgraph during[Checked when the agent acts]
        prompt[User prompt] --> ups[UserPromptSubmit hook]
        action[Tool call] --> gate[Settings deny rules and PreToolUse hook]
    end
    memory --> action
    scopedrules --> action
    nestedrules --> action
    ups -- Luhn-valid card number --> blockp[Prompt blocked]
    gate -- touches .env or git push --> blockt[Tool call blocked]
```

The diagram shows the checks in one order for clarity. The exact order inside Claude Code was not verified, so the document does not rely on it. A tool call must pass every check that applies.

### 12.2 Permissions and settings

`.claude/settings.json` holds the project permissions and hooks.

| Setting | Value | Effect |
|---|---|---|
| `permissions.allow` | `./gradlew`, `docker compose`, `scripts/start.sh`, `scripts/stop.sh` | These run without asking. |
| `permissions.deny` | `Read(./.env)`, `Read(./.env.local)`, `Read(./.env.production)`, `Bash(cat .env)`, `Bash(git push:*)` | The agent cannot read the secret files or push. |
| `hooks.PreToolUse` | matcher `Read\|Edit\|Write\|Bash`, runs `block-env.sh` | Blocks any file or command action that touches `.env`. |
| `hooks.UserPromptSubmit` | runs `block-pan-prompt.sh` | Blocks a prompt that contains a Luhn-valid card number. |

### 12.3 Hooks

**`block-env.sh`** (PreToolUse). It reads the tool input as JSON with `jq`.

- For `Read`, `Edit` and `Write`, it blocks any path that is `.env` or `.env.<name>`, except `.env.example`.
- For `Bash`, it splits the command into segments on `;`, `&`, `|` and newlines. It blocks a segment only when the secret file is named and the segment starts with a reader word (`cat`, `head`, `grep`, `sed`, `cp`, `python3`, …), or the name sits inside `$( )` or backticks, or the segment uses `<` or `>`. Echo text, comments, `git` and `ls` pass.
- It exits with code 2 to block, and prints a short reason.

**`block-pan-prompt.sh`** (UserPromptSubmit). It finds 13 to 19 digit runs (with optional spaces or dashes) in the prompt, computes the Luhn check, and exits with code 2 if one is valid. The prompt is then not sent.

Both hooks are tested. The env hook passed a table of 27 cases (allowed and blocked). The PAN hook blocked a Luhn-valid number and let a near-miss through.

### 12.4 What the guards stopped

| Guard | Real example from this project | Outcome |
|---|---|---|
| `block-env.sh` (Bash) | The agent ran a `grep` with the secret file name in the command. | Blocked with exit 2. The agent rewrote the command. The first version was too broad and blocked `echo` text and comments too, so it was narrowed and tested. |
| `block-env.sh` (Bash) | A `git check-ignore` command named the secret file. | Blocked. The agent used a command that did not name it. |
| `block-pan-prompt.sh` | Test: a prompt with a Luhn-valid test number. | Blocked. A Luhn-invalid near-miss passed. |
| `permissions.deny` for `git push` | The agent was asked to push. | Denied. The human ran `! git push origin main` themselves. |

### 12.5 Slash commands, agents and skills as guardrails

- The `/ask` command limits what the agent may do: it can write one file and call `curl`. The question never reaches a shell string.
- The reviewers are read-only. They can find problems but cannot fix them, so a fix always goes through the normal edit and test loop.
- The `golden-eval` skill forbids editing `eval/golden.jsonl` to make a test pass.

### 12.6 Plugin manifest

`.claude-plugin/plugin.json` names the project harness (`reasoncode-harness`, version 0.1.0). It is a stub: it has no components of its own, and the commands, skills, agents and hooks are read from the project `.claude/` folder. It was left as it is on purpose. It is not a second source of truth.

### 12.7 CI as a harness

CI runs the same checks a person would: the build with tests, the `.env` check, the shell syntax, the compose file with example values and the manifest schema. The golden eval is not in CI, because it needs live keys.

---

## 13. Limitations and decisions

### 13.1 Limitations

| Area | Limitation | Why | Next step |
|---|---|---|---|
| Security | No authentication on the API. | Out of scope for version 1. | Add authentication before any shared deployment. |
| Ingestion | The lock is per JVM. Two replicas could ingest at the same time. | `ReentrantLock` is in process. | Use a database lock or run one ingest job. |
| Retrieval | Top 4 chunks, one vector search, no reranking, no hybrid search. | Version 1 scope. | Add a reranker if answers miss relevant rules. |
| Conversation | No memory. Each question is independent. | Version 1 scope. | Add session state if follow-up questions are needed. |
| Chunking | Tokens are estimated as 4 characters. | Avoids a tokenizer dependency. | Use a real tokenizer if chunk sizes matter for cost. |
| Scrubbing | Cardholder names are not detected. Unlabelled account numbers are not redacted. | Pattern matching cannot recognise names reliably. | Add a named-entity check, reviewed by the team. |
| Golden eval | Not in CI. Needs live keys and running services. | Keys must not be in CI. | Run it before a release. |
| Plugin | `plugin.json` is a stub. | Kept for later. | Add components or delete the file. |
| Corpus | The test card number is in `sop-evidence-packaging.md`. | Deliberate, to prove scrubbing end to end. | Keep it. Do not add real numbers. |
| Schema | Vector dimension is fixed at 1536. | Matches `text-embedding-3-small`. | Drop and re-create the table to change the model. |
| Kubernetes | One replica. No managed database in the manifests. | Local Docker Desktop target. | Add a managed PostgreSQL and more replicas for production. |

### 13.2 Decisions

| Decision | Reason |
|---|---|
| RAG at run time, no agent | The analyst needs a cited answer from a fixed corpus. An agent with tools would add risk without adding value here. |
| PostgreSQL with pgvector, through Spring AI `PgVectorStore` | One database for vectors and metadata. Spring AI creates the schema and index. JPA was considered and not needed for vector search. |
| Pinecone removed | The Pinecone index rejected the vector API calls because of its document schema. pgvector runs locally in Docker. |
| Validate, then stream | Text with bad citations must never reach the analyst. |
| Idempotency by SQL, not by similarity search | A similarity search sent the document ID to OpenAI on every check. SQL is free and exact. |
| Delete then add on change | A changed document must not keep stale chunks. |
| Scrub before every store, model call and log | The main compliance control. Done in ingestion, question and output. |
| Secrets from environment only, no wrapper class | Spring reads environment placeholders with no default. A wrapper would add code without adding safety here. |
| Actuator limited to `health,info,metrics` | `env` and `configprops` can show secret values. |
| All ports bound to 127.0.0.1 | Nothing is reachable from the network in local and Docker modes. |
| Non-root container, dropped capabilities | Reduces what a compromised process can do. |
| kubeconform in CI, not `kubectl apply --dry-run` | kubeconform needs no cluster. |
| No MCP server | The app does not need one. The placeholder file was removed. |
| Test card number allowed in leak tests | The proof that the number never leaves needs the number. Real numbers are never used. |

---

## 14. Quick reference: where to change things

| To change | Edit | Then run |
|---|---|---|
| Chunk size or overlap | `rag.chunking` in `application.yml` | Existing documents are not re-chunked, because the skip check uses only `doc_id` and `content_hash`. To apply the change, delete that document's rows from `rag_chunks` (by `doc_id`) or change its file, then `POST /api/ingest`. Then run `./gradlew test`. |
| Number of retrieved chunks or threshold | `rag.retrieval` in `application.yml` | `./gradlew goldenEval` |
| Card number or PII rule | `SensitiveDataScrubber` | `./gradlew test --tests "*Scrubber*"`, then `/verify-pci` |
| Prompt wording | `src/main/resources/prompts/answer_v1.st` and bump the version in `OpenAiAnswerGenerator` | `./gradlew goldenEval` |
| Citation rule | `CitationValidator` | `./gradlew test --tests "*CitationValidatorTest*"` |
| Add an ingestion stage | Follow `add-ingestion-stage` skill | `./gradlew test` |
| Chat or embedding model | `OPENAI_CHAT_MODEL` and `OPENAI_EMBEDDING_MODEL` in `.env` (and `k8s/configmap.yaml`). If the embedding model changes size, change `dimensions` and re-create `rag_chunks`. | `scripts/start.sh local`, then `./gradlew goldenEval` |
| Corpus | Files in `data/corpus/` | `POST /api/ingest` |
| Run locally | Nothing | `scripts/start.sh local` |
| Run in Docker | Nothing | `scripts/start.sh docker` |
| Run on local Kubernetes | `k8s/secret.yaml` (from the example) | `scripts/start.sh k8s` |
| Add an agent or skill | `.claude/agents/` or `.claude/skills/` | Start a new Claude Code session and check that the file loads |

---

Back to [top](#architecture-reasoncode-rag)
