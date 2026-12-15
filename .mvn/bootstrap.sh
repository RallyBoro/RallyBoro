#!/bin/sh
# Retry wrapper startup only. Never repeat a build or a failed test.
set -eu
for delay in 3 10; do
    if ./mvnw -B -ntp --version; then
        exit 0
    fi
    echo "Maven startup failed. Retrying in ${delay}s." >&2
    sleep "$delay"
done
exec ./mvnw -B -ntp --version
