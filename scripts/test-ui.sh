#!/bin/sh
set -eu

# Run the full suite on three fresh hosts. Explicit Playwright arguments
# and custom host settings select just the requested run.
if [ "$#" -eq 0 ] && [ "${RALLYBORO_TEST_PUBLIC_DISCOVERY:-true}" = true ] && [ -z "${RALLYBORO_TEST_SMTP:-}" ]; then
    RALLYBORO_LAYOUT_STRICT=true "$0" --config=layout.config.ts
    RALLYBORO_LAYOUT_STRICT=true RALLYBORO_TEST_BILLING_MODE=EVALUATION RALLYBORO_TEST_PUBLIC_DISCOVERY=false RALLYBORO_TEST_TEMPLATES=false RALLYBORO_GUEST_EMAIL_ENABLED=true RALLYBORO_TEST_SMTP=17999 \
        "$0" --config=layout.config.ts
fi

if curl -sS --connect-timeout 1 --max-time 2 http://127.0.0.1:18080/actuator/health/readiness > /dev/null 2>&1; then
    echo 'Port 18080 is already serving an application; stop it before running isolated browser tests.' >&2
    exit 1
fi
# Reuse the Maven build only when its inputs and browser tooling are current.
frontend_skip=false
if [ -x target/frontend-tools/node/node ] && [ -x target/frontend-tools/node/npm ] &&
   [ -x frontend/node_modules/.bin/playwright ] && [ -f frontend/dist/index.html ]; then
    changed=$(find frontend/src frontend/public frontend/index.html frontend/package*.json frontend/tsconfig.json \
        frontend/vite.config.ts frontend/codegen.ts src/main/resources/graphql \
        -newer frontend/dist/index.html -print -quit)
    if [ -z "$changed" ]; then frontend_skip=true; fi
fi
./mvnw -B -ntp test-compile dependency:build-classpath -Dmdep.outputFile=target/test-classpath -DincludeScope=test -Dfrontend.skip=$frontend_skip
java -cp "target/test-classes:target/classes:$(cat target/test-classpath)" org.rallyboro.PilotUiServer > target/ui-server.log 2>&1 &
server_pid=$!
cleanup() {
    kill "$server_pid" 2>/dev/null || true
    wait "$server_pid" 2>/dev/null || true
}
trap cleanup EXIT HUP INT TERM
ready=false
for attempt in $(seq 1 60); do
    if curl -fsS http://127.0.0.1:18080/actuator/health/readiness > /dev/null 2>&1; then ready=true;break;fi
    kill -0 "$server_pid" 2>/dev/null || { echo 'UI test server failed; inspect target/ui-server.log locally.' >&2;exit 1; }
    sleep 1
done
[ "$ready" = true ] || { echo 'UI test server timed out.' >&2;exit 1; }
export PATH="$(pwd)/target/frontend-tools/node:$PATH"
cd frontend
RALLYBORO_TEST_BASE_URL=http://127.0.0.1:18080 RALLYBORO_TEST_CREDENTIALS_FILE=../target/ui-credentials npm run test:e2e -- "$@"
