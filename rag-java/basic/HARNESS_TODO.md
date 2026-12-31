# HARNESS_TODO.md: harness setup checklist

One-time checklist for the Claude Code harness around this project. Work top to bottom: safety first, then convenience. Paths are relative to `rag-java/basic/` unless marked `~/`.

When everything here is done, delete this file. Nothing else in the project depends on it.

Each item has: **Path**, **Purpose**, **Snippet**, **Verify**.

---

## 1. Safety layer

### 1.1 Deny secret reads
**Path**: `.claude/settings.json`
**Purpose**: stop Claude from reading `.env` or printing keys. Deny rules win over allow rules, and an allow rule cannot carve an exception out of a deny. So the deny list names the real secret files explicitly, and does not use `.env.*`, which would also block `.env.example`.
**Snippet**:
```json
{
  "permissions": {
    "allow": [
      "Bash(./gradlew:*)",
      "Bash(docker compose:*)",
      "Bash(scripts/start.sh *)",
      "Bash(scripts/stop.sh *)"
    ],
    "deny": [
      "Read(./.env)",
      "Read(./.env.local)",
      "Read(./.env.production)",
      "Bash(cat .env)",
      "Bash(git push:*)"
    ]
  }
}
```
**Verify**: ask Claude to "show the contents of .env". It must refuse. Then ask it to read `.env.example`. It must be allowed.

### 1.2 Block `.env` access with a hook
**Path**: `.claude/hooks/block-env.sh` and `.claude/settings.json` (`hooks`)
**Purpose**: a second layer under the deny rules. It also catches commands that name `.env` in other ways.
**Script** (`.claude/hooks/block-env.sh`, then `chmod +x`):
```bash
#!/usr/bin/env bash
set -euo pipefail
input=$(cat)
path=$(printf '%s' "$input" | jq -r '.tool_input.file_path // empty')
cmd=$(printf '%s' "$input" | jq -r '.tool_input.command // empty')
if [[ "$path" =~ /\.env($|\.) ]] && [[ "$path" != *.env.example ]]; then
  echo "Blocked: .env holds secrets. Use .env.example for key names." >&2
  exit 2
fi
if [[ "$cmd" =~ (^|[[:space:]/])\.env($|[[:space:]]) ]]; then
  echo "Blocked: do not read or print .env." >&2
  exit 2
fi
exit 0
```
**Hook config** (`.claude/settings.json`, merge into the existing file):
```json
{
  "hooks": {
    "PreToolUse": [
      {
        "matcher": "Read|Edit|Write|Bash",
        "hooks": [
          { "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/.claude/hooks/block-env.sh" }
        ]
      }
    ]
  }
}
```
**Verify**: ask Claude to run `cat .env`. The hook must block it with exit code 2.

### 1.3 Scan prompts for card numbers
**Path**: `.claude/hooks/block-pan-prompt.sh` and `.claude/settings.json` (`hooks.UserPromptSubmit`)
**Purpose**: refuse a prompt that contains a Luhn-valid card number before it reaches the model. Requires `jq` (`brew install jq`).
**Script**:
```bash
#!/usr/bin/env bash
set -euo pipefail
prompt=$(jq -r '.prompt // empty')
# grep exits 1 when there is no match; `|| true` keeps set -e from stopping the script
candidates=$(printf '%s' "$prompt" | grep -oE '[0-9]([ -]?[0-9]){12,18}' || true)
while IFS= read -r raw; do
  [[ -z "$raw" ]] && continue
  digits=$(printf '%s' "$raw" | tr -cd '0-9')
  sum=0; alt=0
  for ((i=${#digits}-1; i>=0; i--)); do
    d=${digits:i:1}
    if (( alt )); then
      d=$(( d * 2 ))
      if (( d > 9 )); then d=$(( d - 9 )); fi
    fi
    sum=$(( sum + d ))
    alt=$(( 1 - alt ))
  done
  if (( sum % 10 == 0 )); then
    echo "Blocked: the prompt looks like it contains a card number. Remove it." >&2
    exit 2
  fi
done <<< "$candidates"
exit 0
```
**Hook config**:
```json
{
  "hooks": {
    "UserPromptSubmit": [
      {
        "hooks": [
          { "type": "command", "command": "\"$CLAUDE_PROJECT_DIR\"/.claude/hooks/block-pan-prompt.sh" }
        ]
      }
    ]
  }
}
```
**Verify**: type `4111 1111 1111 1111` into a prompt. It must be blocked. A non-Luhn number such as `4111 1111 1111 1112` must pass.

### 1.4 Path-scoped rules
**Path**: `.claude/rules/security-compliance.md`, `.claude/rules/java-ddd.md`, `.claude/rules/testing.md`, `.claude/rules/logging.md`
**Purpose**: rules that load only when matching files are touched.
**Source**: copy `do-rag/.claude/rules/security-compliance.md` into `.claude/rules/`. Then add a `paths:` header to the ones that are file-specific.
**Snippet** (`.claude/rules/java-ddd.md`):
```markdown
---
paths:
  - "src/main/java/**/domain/**"
---

# Domain layer rules
- No imports from `org.springframework` or `org.springframework.ai`.
- Value objects are records. Use constructor validation.
- Domain exceptions only; no HTTP status codes here.
```
**Snippet** (`.claude/rules/logging.md`):
```markdown
---
paths:
  - "src/main/java/**"
---

# Logging rules
- Log IDs and hashes only: `query_id`, `doc_id`, `content_hash`, `chunk_id`.
- Never log query text, chunk text, prompts, completions or keys.
- Use SLF4J placeholders, never string concatenation.
```
**Snippet** (`.claude/rules/testing.md`):
```markdown
---
paths:
  - "src/test/**"
---

# Testing rules
- JUnit 5 only. Use `@Test`, `@Nested` to group behaviours, and `@DisplayName` for readable names.
- Unit tests cover one class with no Spring context. Use plain constructors and hand-written stubs.
- Integration tests use `@SpringBootTest` with a stubbed `ChatModel` and `VectorStore`. Tests that are not tagged `golden` never call OpenAI or PostgreSQL.
- Only golden eval tests (`@Tag("golden")`) may call real OpenAI or PostgreSQL, and only with keys loaded from `.env`.
- Card-number fixtures use only network test PANs (`4111 1111 1111 1111`), and only in scrubber tests. Never use a real card number.
- No `Thread.sleep`. Use fixed clocks and fixed IDs so tests are repeatable.
- Fix a bug by writing a failing test first, then the fix.
```
**Verify**: open a file under `src/test/` and ask Claude what rules apply. It should cite the testing rule. Then open a file under `domain/`. It should cite the domain rule, and not the testing rule.

---

## 2. Memory layer

### 2.1 Root memory
**Path**: `CLAUDE.md`. The imports are already in place (`@PROJECT.md` and `@PLAN.md` on their own lines). Nothing to write.
**Verify**: run `/memory` in Claude Code and confirm `CLAUDE.md`, `PROJECT.md` and `PLAN.md` are loaded.

### 2.2 Nested memory
**Path**: `src/main/java/com/reasoncode/rag/ingestion/CLAUDE.md`
**Snippet**:
```markdown
# Ingestion rules
- Five stages in order: load, scrub, split, chunk, store. Do not merge them.
- Each stage is a port (interface) and one adapter, in its own package.
- Each stage has a banner comment and its own unit test.
- Scrub runs before any stage that stores or embeds text.
```
**Verify**: open a file under `ingestion/` and check that Claude mentions these rules.

### 2.3 Personal memory (not committed)
**Path**: `CLAUDE.local.md` (add to `.gitignore`), `~/.claude/CLAUDE.md`
**Snippet** (`CLAUDE.local.md`):
```markdown
# Local preferences
- I run the app with `scripts/start.sh local`.
- Keep answers short.
```
**Verify**: `git status` does not list `CLAUDE.local.md`.

---

## 3. Commands

### 3.1 Ingest command
**Path**: `.claude/commands/ingest.md`
**Snippet**:
```markdown
---
description: Run corpus ingestion against the local service
allowed-tools: Bash(curl:*), Bash(scripts/start.sh:*)
---

Make sure the service is up (`scripts/start.sh local` if not), then run:

curl -s -X POST http://localhost:8080/api/ingest

Report the counts from the JSON response. Do not print any key.
```
**Verify**: type `/ingest` in Claude Code.

### 3.2 Ask command
**Path**: `.claude/commands/ask.md`
**Snippet**:
```markdown
---
description: Ask the RAG service a question and show the cited answer
argument-hint: <question>
allowed-tools: Bash(curl:*)
---

Ask the service: $ARGUMENTS

curl -s -G http://localhost:8080/api/ask --data-urlencode "q=$ARGUMENTS"

Show the answer with its citations and the verify notice.
```
**Verify**: `/ask What evidence do I need for Visa 13.1?`

### 3.3 PCI verification command
**Path**: `.claude/commands/verify-pci.md`
**Snippet**:
```markdown
---
description: Check that no card-number-like string is stored, logged or sent
allowed-tools: Bash(./gradlew:*), Read, Grep
---

1. Run `./gradlew test --tests "*Scrubber*" --tests "*Log*"`.
2. Grep `src/main` for `System.out` and for string concatenation near `log.`.
3. Report each finding with file and line. Do not print any matched digits.
```
**Verify**: run `/verify-pci` and confirm it finds no `System.out`.

### 3.4 New stage command
**Path**: `.claude/commands/new-stage.md`
**Snippet**:
```markdown
---
description: Scaffold a new ingestion stage port and adapter
argument-hint: <stage-name>
---

Create `ingestion/$ARGUMENTS/` with a port interface, one adapter class with a banner comment, and a unit test. Follow the rules in `src/main/java/com/reasoncode/rag/ingestion/CLAUDE.md`.
```
**Verify**: `/new-stage example` creates the folder and the three files.

---

## 4. Skills

### 4.1 PAN scrubber check
**Path**: `.claude/skills/pan-scrubber-check/SKILL.md`
**Snippet**:
```markdown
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
```

### 4.2 Add an ingestion stage
**Path**: `.claude/skills/add-ingestion-stage/SKILL.md`
**Snippet**:
```markdown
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
```

### 4.3 Golden eval
**Path**: `.claude/skills/golden-eval/SKILL.md`
**Snippet**:
```markdown
---
name: golden-eval
description: Use when changing prompts, retrieval, chunking or citation validation, to check answer quality against eval/golden.jsonl.
---

# Golden eval

1. Run `./gradlew goldenEval`.
2. For each failing question, report the expected file, the cited file and the score.
3. Do not edit `eval/golden.jsonl` to make a test pass. Ask first.
```

---

## 5. Subagents

### 5.1 PCI reviewer (read-only)
**Path**: `.claude/agents/pci-reviewer.md`
**Snippet**:
```markdown
---
name: pci-reviewer
description: Reviews changes for card data, PII and secret handling. Use before merging changes to ingestion, retrieval, logging or the API.
tools: Read, Grep, Glob
model: inherit
---

You review code for PCI DSS and privacy issues. You only read.

Check:
- PAN, CVV or track data stored, logged, cached or sent to OpenAI.
- Raw query or chunk text in log statements.
- Keys in code, config files or command lines.
- Prompts that put untrusted text outside delimiting tags.

Report each finding with file and line. Say "no findings" if there are none.
```

### 5.2 DDD boundary reviewer (read-only)
**Path**: `.claude/agents/ddd-boundary-reviewer.md`
**Snippet**:
```markdown
---
name: ddd-boundary-reviewer
description: Checks that the domain layer has no Spring or Spring AI imports and that packages follow the DDD layout.
tools: Read, Grep, Glob
model: inherit
---

Check that `com.reasoncode.rag.domain` imports no `org.springframework` or `org.springframework.ai` classes, and that `application` depends only on domain and ports. Report violations with file and line.
```

### 5.3 Test writer
**Path**: `.claude/agents/test-writer.md`
**Snippet**:
```markdown
---
name: test-writer
description: Writes JUnit 5 tests for a given class, following the testing rules.
tools: Read, Write, Edit, Bash
model: inherit
---

Write JUnit 5 tests for the class you are given. Cover the normal path, empty input and one error case. Use only `4111 1111 1111 1111` for card-number fixtures. Run `./gradlew test` and report the result.
```

---

## 6. MCP servers

### 6.1 Project MCP config (SKIPPED: decided, no shared MCP server)
**Decision**: no project `.mcp.json`. The file had a placeholder package name, which failed to start every session. The app does not need MCP. Re-open this item only if the team chooses a specific server, verified first.
**Path**: `.mcp.json` (project root, shared)
**Purpose**: connect tools the team uses. Keys are read from the environment, never written in the file.
**Snippet** (replace the placeholder with a server you have chosen and verified):
```json
{
  "mcpServers": {
    "example-docs": {
      "command": "npx",
      "args": ["-y", "<verified-mcp-package-name>"],
      "env": {
        "EXAMPLE_API_KEY": "${EXAMPLE_API_KEY}"
      }
    }
  }
}
```
**Verify**: run `/mcp` in Claude Code and check that the server is listed. Keys are not in the file.

### 6.2 Local PostgreSQL MCP (optional, not committed)
**Path**: `~/.claude.json` (user or local scope), added with the CLI
**Purpose**: query the index from Claude. Use a read-only key.
**Command** (run it yourself, not in Claude, so the key is not typed into a session):
```bash
claude mcp add --scope local postgres -- <verified-postgres-mcp-command>
```
**Verify**: `claude mcp list` shows `postgres`.

---

## 7. Plugins (optional, last)

### 7.1 Plugin manifest
**Path**: `.claude-plugin/plugin.json`
**Purpose**: package the commands, skills, agents and hooks so they can be shared across repos.
**Layout note**: a plugin keeps its components at the plugin root, not inside `.claude/`. `.claude-plugin/` holds only the manifest. The copies of commands, skills, agents and hooks must be moved or copied into the plugin root (`commands/`, `skills/`, `agents/`, and hooks as described in the plugins reference). Check the exact hooks file location in the plugin reference before you move them.
**Snippet** (`.claude-plugin/plugin.json`, `name` is the only required key):
```json
{
  "name": "reasoncode-harness",
  "description": "Commands, skills, agents and hooks for the reasoncode-rag project",
  "version": "0.1.0"
}
```
**Verify**: `claude plugin validate .` (run from the plugin root; add `--strict` in CI).

---

## 8. Eval and CI

### 8.1 Golden eval set
**Path**: `eval/golden.jsonl`
**Snippet** (one JSON object per line):
```json
{"id":"g1","question":"What evidence do I need for Visa 13.1 merchandise not received?","expected_source":"visa-13-1-not-received.md"}
{"id":"g2","question":"What is Mastercard reason code 4853?","expected_source":"mastercard-4853-cardholder-dispute.md"}
{"id":"g3","question":"What is the weather in Paris?","expected_refusal":true}
```
**Verify**: `./gradlew goldenEval` reports pass or fail per id.

### 8.2 Gradle eval task
**Path**: `build.gradle`
**Snippet** (Groovy DSL):
```groovy
tasks.register('goldenEval', Test) {
    group = 'verification'
    description = 'Runs golden questions against the RAG pipeline'
    useJUnitPlatform {
        includeTags 'golden'
    }
    testClassesDirs = sourceSets.test.output.classesDirs
    classpath = sourceSets.test.runtimeClasspath
}
```
**Note**: each eval test class must carry the JUnit tag, `@Tag("golden")` (`org.junit.jupiter.api.Tag`). Otherwise the task runs nothing.
**Verify**: `./gradlew goldenEval` runs only tests tagged `golden`.

### 8.3 CI workflow
**Path**: `.github/workflows/ci.yml`
**Snippet**:
```yaml
name: ci
on: [push, pull_request]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '27'
      - run: ./gradlew build
      - name: No .env committed
        run: |
          if git ls-files | grep -E '(^|/)\.env$'; then echo ".env is committed"; exit 1; fi
```
**Verify**: push a branch and check the workflow passes.

---

## 9. User-level (optional)

**Path**: `~/.claude/settings.json`, `~/.claude/agents/`, `~/.claude/skills/`
**Purpose**: only reusable personal tools. Project-specific files stay in the repo.
**Verify**: nothing in this project depends on them.

---

## 10. Final step
1. Tick off each item above.
2. Delete this file only when the user asks: `rm HARNESS_TODO.md`.
3. Check nothing refers to it: `grep -ri "HARNESS_TODO.md" . --exclude-dir=.git` should return nothing.
