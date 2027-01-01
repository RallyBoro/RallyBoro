#!/bin/sh
# Run only against a disposable SMTP capture service on random loopback ports.
set -eu
mailpit=$(docker run -d --rm -p 127.0.0.1::1025 -p 127.0.0.1::8025 axllent/mailpit:v1.27.8)
trap 'docker stop "$mailpit" >/dev/null' EXIT
export RALLYBORO_TEST_INBOX="$(docker port "$mailpit" 8025/tcp | cut -d: -f2)"
export RALLYBORO_TEST_SMTP="$(docker port "$mailpit" 1025/tcp | cut -d: -f2)"
export RALLYBORO_TEST_PUBLIC_DISCOVERY=false
export RALLYBORO_MEMBER_INVITATIONS_ENABLED=true
scripts/test-ui.sh email.spec.ts "$@"
