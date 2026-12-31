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