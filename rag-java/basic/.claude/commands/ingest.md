---
description: Run corpus ingestion against the local service
allowed-tools: Bash(curl:*), Bash(scripts/start.sh:*)
---

Make sure the service is up (`scripts/start.sh local` if not), then run:

curl -s -X POST http://localhost:8080/api/ingest

Report the counts from the JSON response. Do not print any key.
