---
name: pan-scrubber-check
description: Use when changing the scrubber, the splitter, the chunker or the logging code, to confirm no card number can reach storage, the LLM or logs.
---

# PAN scrubber check

1. Read the scrubber and every caller.
2. Confirm each caller runs scrub before store, embed, chat or log.
3. Confirm the test fixtures use only `4111 1111 1111 1111` and other network test numbers.
4. Run `./gradlew test --tests "*Scrubber*"`.
5. Report the result with file and line references.