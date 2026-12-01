#!/usr/bin/env bash
# Runs a command and, when it fails, publishes the end of its output as an error annotation:
# annotations are readable through the public API, the raw logs only with admin rights.
# Usage: run-logged.sh <title> <command> [args...]
title=$1; shift
log=$(mktemp)
"$@" 2>&1 | tee "$log"
status=${PIPESTATUS[0]}
[ "$status" -eq 0 ] && exit 0
tail=$(grep -v '^[[:space:]]*$' "$log" | tail -n 50 | sed -e 's/%/%25/g' -e 's/\r//g' | awk '{printf "%s%%0A", $0}')
echo "::error title=${title} failed (exit ${status})::${tail}"
exit "$status"
