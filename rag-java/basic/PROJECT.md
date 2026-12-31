# ReasonCode RAG: Chargeback Reason-Code Helper

## What
A small retrieval-augmented generation (RAG) service. A dispute analyst asks a question, such as "What evidence do I need for Visa 13.1 merchandise not received?", and gets a streamed answer grounded in the local dispute corpus, with citations to the source files.

## Why
Analysts check card-network dispute rules by hand. This tool shows the relevant rule text and cites it. It is decision support, not policy. Every answer says to verify against the source.

## Scope
- In: ingesting Markdown dispute rules and SOPs; scrubbing card and personal data; retrieving the top 4 chunks; streaming a cited answer; refusing questions the corpus cannot answer; an audit event per answer.
- Out for v1: hybrid search, reranking, knowledge graph, authentication, multi-turn memory, a UI.

## Users
- Dispute analysts (primary): ask questions over SSE or REST.
- Platform engineers: ingest the corpus, run the service in Docker or Kubernetes, read logs and metrics.

## Glossary
- **Chargeback**: a card-network dispute in which the issuer reverses a transaction.
- **Reason code**: the network-specific code that names the dispute type (e.g., Visa 13.1, Mastercard 4853).
- **Representment**: the merchant's response to a chargeback.
- **PAN**: primary account number (the card number). Must never be stored or logged.
- **Chunk**: a size-bounded piece of a document that is embedded and retrieved.
- **Citation**: a reference to a `chunk_id` that the answer uses. Validated against the retrieved set.
- **Golden question**: an eval question with a known correct source file.

## Architecture
- Ingestion: load, scrub, split, chunk, store (PostgreSQL with pgvector). Runs on demand through `POST /api/ingest`.
- Query: scrub the query, embed it, similarity search (top 4, score threshold), build the prompt from delimited chunks, call the OpenAI chat model once, validate citations, then send the validated answer word by word over SSE. No text is sent before validation, so an answer with bad citations never reaches the analyst. Audit.
- Packages follow DDD (see CLAUDE.md).
- Deployment: multi-stage Docker image, `docker-compose.yml` for local, Kubernetes manifests for a cluster.

## Quality bars
- Every golden question cites the correct source file.
- An off-topic question is refused.
- No test PAN appears in the LLM stub input or in logs.
- Build and tests pass in CI.

## Decisions
- Vector store: PostgreSQL with pgvector, run in Docker, with pgAdmin to browse it. The vector column dimension must match the embedding model.
- LLM: OpenAI via Spring AI. Model IDs come from configuration.
- Versions: Java 27, Spring Boot 4.1.4, Spring AI 2.0.x (supports Boot 4.1.x).
