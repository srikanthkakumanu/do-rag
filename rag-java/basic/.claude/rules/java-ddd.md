---
paths:
  - "src/main/java/**/domain/**"
---

# Domain layer rules
- No imports from `org.springframework` or `org.springframework.ai`.
- Value objects are records. Use constructor validation.
- Domain exceptions only; no HTTP status codes here.
