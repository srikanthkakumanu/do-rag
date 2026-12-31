---
name: golden-eval
description: Use when changing prompts, retrieval, chunking or citation validation, to check answer quality against eval/golden.jsonl.
---

# Golden eval

1. Run `./gradlew goldenEval`.
2. For each failing question, report the expected file, the cited file and the score.
3. Do not edit `eval/golden.jsonl` to make a test pass. Ask first.