---
description: Check that no card-number-like string is stored, logged or sent
allowed-tools: Bash(./gradlew:*), Read, Grep
---

1. Run `./gradlew test --tests "*Scrubber*" --tests "*Log*"`.
2. Grep `src/main` for `System.out` and for string concatenation near `log.`.
3. Report each finding with file and line. Do not print any matched digits.
