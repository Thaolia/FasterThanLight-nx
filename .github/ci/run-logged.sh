#!/usr/bin/env bash
# Runs a command and, when it fails, publishes the end of its output as annotations: they are
# readable through the public API, the raw logs only with admin rights. A step shows at most
# 10 error annotations, so the tail goes out as 9 short lines plus the exit status.
# Usage: run-logged.sh <title> <command> [args...]
title=$1; shift
log=$(mktemp)
"$@" 2>&1 | tee "$log"
status=${PIPESTATUS[0]}
echo "::notice title=${title}::exit ${status}"
[ "$status" -eq 0 ] && exit 0
# Gradle prints the cause between "What went wrong" and "Try"; anything else: the last lines.
# Tools such as ProGuard print the real reason earlier: keep their first error/warning lines too.
if grep -q '^\* What went wrong:' "$log"; then
    excerpt=$(grep -iE '^(warning|error|note)|error:|exception' "$log" | grep -v '^\s*at ' | head -n 6
              sed -n '/^\* What went wrong:/,/^\* Try:/p' "$log" | grep -v '^\* ' | head -n 3)
else
    excerpt=$(cat "$log")
fi
printf '%s\n' "$excerpt" | grep -v '^[[:space:]]*$' | grep -v '^\s*at ' | tail -n 9 | tr -d '\r' | cut -c1-400 \
    | sed -e 's/%/%25/g' -e 's/::/: :/g' | while IFS= read -r line; do
        echo "::error title=${title}::${line}"
    done
exit "$status"
