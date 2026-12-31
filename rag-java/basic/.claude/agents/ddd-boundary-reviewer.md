---
name: ddd-boundary-reviewer
description: Checks that the domain layer has no Spring or Spring AI imports and that packages follow the DDD layout.
tools: Read, Grep, Glob
model: inherit
---

Check that `com.reasoncode.rag.domain` imports no `org.springframework` or `org.springframework.ai` classes, and that `application` depends only on domain and ports. Report violations with file and line.
