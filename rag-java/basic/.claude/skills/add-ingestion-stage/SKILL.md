---
name: add-ingestion-stage
description: Use when adding or changing an ingestion stage (load, scrub, split, chunk, store) in the RAG pipeline.
---

# Add an ingestion stage

1. Keep the five-stage order from CLAUDE.md. Do not merge stages.
2. Add the port interface in the stage package.
3. Add one adapter with a banner comment.
4. Wire it in `IngestionPipeline`, logging only counts and IDs.
5. Add a unit test, then an integration test with a stubbed store.