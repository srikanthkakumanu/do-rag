#!/usr/bin/env bash
# Blocks access to the secret file, .env (and .env.<name>, except .env.example).
# - Read, Edit and Write of the file are always blocked.
# - Bash is blocked only when a command reads, prints or writes the file: the reader word
#   (cat, head, grep, sed, ...) starts a command segment, or sits inside $( ) or backticks,
#   or the file is used as a redirect target. Echo text, comments, git and ls pass.
set -euo pipefail

input=$(cat)
path=$(printf '%s' "$input" | jq -r '.tool_input.file_path // empty')
cmd=$(printf '%s' "$input" | jq -r '.tool_input.command // empty')

READERS='^(cat|head|tail|less|more|grep|egrep|fgrep|rg|sed|awk|cut|sort|tee|cp|mv|base64|xxd|od|strings|source|\.|python|python3|perl|ruby|node|sh|bash|zsh|vim|vi|nano|open)$'

# True when the text names the secret file, and not .env.example.
mentions_secret() {
  printf '%s' "$1" \
    | grep -oE '(^|[^A-Za-z0-9_.-])\.env(\.[A-Za-z0-9_-]+)?' \
    | grep -vE '\.env\.example$' \
    | grep -q .
}

# File tools: block by path. The path may be relative (".env") or nested ("config/.env").
if [[ -n "$path" ]]; then
  if [[ "$path" =~ (^|/)\.env($|\.) ]] && [[ "$path" != *.env.example ]]; then
    echo "Blocked: .env holds secrets. Use .env.example for key names." >&2
    exit 2
  fi
fi

# Bash: check each command segment (split on ; & | and newlines).
if [[ -n "$cmd" ]] && mentions_secret "$cmd"; then
  while IFS= read -r seg; do
    seg="${seg#"${seg%%[![:space:]]*}"}"
    [[ -z "$seg" ]] && continue
    first=$(printf '%s' "$seg" | awk '{print $1}')
    first="${first##*/}"
    if mentions_secret "$seg"; then
      if [[ "$first" =~ $READERS ]] \
         || [[ "$seg" =~ (\$\(|\`)[[:space:]]*[A-Za-z./]+ ]] \
         || [[ "$seg" == *"<"* || "$seg" == *">"* ]]; then
        echo "Blocked: do not read, print or write .env." >&2
        exit 2
      fi
    fi
  done < <(printf '%s\n' "$cmd" | sed -e 's/&&/\n/g' -e 's/||/\n/g' -e 's/[;|&]/\n/g')
fi

exit 0
