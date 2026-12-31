---
paths:
  - "src/test/**"
---

# Testing rules
- JUnit 5 only. Use `@Test`, `@Nested` to group behaviours, and `@DisplayName` for readable names.
- Unit tests cover one class with no Spring context. Use plain constructors and hand-written stubs.
- Integration tests use `@SpringBootTest` with a stubbed `ChatModel` and `VectorStore`. Tests that are not tagged `golden` never call OpenAI or PostgreSQL.
- Only golden eval tests (`@Tag("golden")`) may call real OpenAI or PostgreSQL, and only with keys loaded from `.env`.
- Card-number fixtures use only network test PANs (`4111 1111 1111 1111`). Use them in scrubber tests, and in leak tests that prove the number never reaches the model, the logs or storage. Never use a real card number.
- No `Thread.sleep`. Use fixed clocks and fixed IDs so tests are repeatable.
- Fix a bug by writing a failing test first, then the fix.
