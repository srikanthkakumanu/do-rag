---
paths:
  - "src/main/java/**"
---

# Logging rules
- Log IDs and hashes only: `query_id`, `doc_id`, `content_hash`, `chunk_id`.
- Never log query text, chunk text, prompts, completions or keys.
- Use SLF4J placeholders, never string concatenation.