---
description: Ask the RAG service a question and show the cited answer
argument-hint: <question>
allowed-tools: Write, Bash(curl:*)
---

The question is in the text after this line. Do not put it inside a shell command.

Question: $ARGUMENTS

1. Write the question exactly as given, with no changes, to `.run/ask-question.txt` using the Write tool.
2. Run this command. It reads the question from the file, so shell characters in the question are not interpreted:

   curl -s -G http://localhost:8080/api/ask --data-urlencode q@.run/ask-question.txt

3. Show the answer with its citations and the verify notice from the `done` event.
