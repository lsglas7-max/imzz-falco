#!/usr/bin/env bash
# Run a command and retry it ONLY when the failure was caused by a network/repository
# problem (Maven Central 429/5xx, timeouts, DNS, TLS). Real build/compile errors are
# never retried, so they still fail immediately with their original exit status.
#
# Usage: ci_retry_network.sh MAX_ATTEMPTS -- command [args...]
# Env:   AXIS_RETRY_BASE_DELAY      seconds multiplied by the attempt number (default 30)
#        AXIS_RETRY_FINAL_HOOK      shell snippet run once, right before the last attempt
set -uo pipefail

if [[ $# -lt 3 ]]; then
  echo "usage: $0 MAX_ATTEMPTS -- command [args...]" >&2
  exit 64
fi
MAX_ATTEMPTS="$1"
shift
if [[ "$1" == "--" ]]; then
  shift
fi

NETWORK_PATTERN="Can't get|Could not (GET|HEAD|resolve|transfer)|Received status code (429|5[0-9][0-9])|HTTP response code: (429|5[0-9][0-9])|Server returned HTTP response code: (429|5[0-9][0-9])|Too Many Requests|Bad Gateway|Service Unavailable|Gateway Time-?out|Read timed out|Connect timed out|Connection (reset|refused|timed out)|Remote host terminated|Premature EOF|early EOF|UnknownHostException|Temporary failure in name resolution|SSLHandshakeException|Unable to connect|RPC failed|Failed to fetch"

LOG_FILE="$(mktemp)"
trap 'rm -f "$LOG_FILE"' EXIT
ATTEMPT=1
while true; do
  "$@" 2>&1 | tee "$LOG_FILE"
  STATUS="${PIPESTATUS[0]}"
  if [[ "$STATUS" -eq 0 ]]; then
    exit 0
  fi
  if (( ATTEMPT < MAX_ATTEMPTS )) && grep -Eiq "$NETWORK_PATTERN" "$LOG_FILE"; then
    DELAY=$(( ATTEMPT * ${AXIS_RETRY_BASE_DELAY:-30} ))
    echo "Network/repository failure detected (attempt $ATTEMPT/$MAX_ATTEMPTS); retrying in ${DELAY}s." >&2
    if (( ATTEMPT + 1 == MAX_ATTEMPTS )) && [[ -n "${AXIS_RETRY_FINAL_HOOK:-}" ]]; then
      echo "Running final-attempt fallback hook." >&2
      eval "$AXIS_RETRY_FINAL_HOOK" || echo "Fallback hook failed; continuing with the original sources." >&2
    fi
    sleep "$DELAY"
    ATTEMPT=$(( ATTEMPT + 1 ))
    continue
  fi
  exit "$STATUS"
done
