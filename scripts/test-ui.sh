#!/bin/sh
set -eu

case "${RALLYBORO_TEST_BROWSER-chromium}" in
    chromium|blood) ;;
    *) echo 'RALLYBORO_TEST_BROWSER must be chromium or blood.' >&2; exit 2 ;;
esac

# CI builds the classes and dependency list before installing the pinned browser.
if [ "${RALLYBORO_TEST_PREBUILT:-false}" != true ]; then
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
fi
export PATH="$(pwd)/target/frontend-tools/node:$PATH"
if [ "${RALLYBORO_TEST_BROWSER-chromium}" = blood ]; then
    # Experimental and isolated from the frontend dependency tree. Playwright needs the native CDP pipe.
    version=0.1.12
    prefix="$PWD/target/blood-browser-$version"
    platform=$(node -p 'process.platform + "-" + process.arch')
    export RALLYBORO_BLOOD_EXECUTABLE="$prefix/node_modules/@context-dot-dev/blood-browser-$platform/bin/blood-browser"
    if [ ! -x "$RALLYBORO_BLOOD_EXECUTABLE" ]; then
        npm install --prefix "$prefix" --ignore-scripts --no-audit --no-fund "@context-dot-dev/blood-browser@$version"
    fi
    if [ ! -x "$RALLYBORO_BLOOD_EXECUTABLE" ]; then
        echo "Blood Browser $version unavailable for $platform." >&2
        exit 1
    fi
    "$RALLYBORO_BLOOD_EXECUTABLE" version
else
    # The headless shell can be installed without the full Chromium executable.
    node -e '
        const { browsers } = require("./frontend/node_modules/playwright-core/browsers.json");
        console.log("Chromium", browsers.find(browser => browser.name === "chromium-headless-shell").browserVersion);
    '
fi

# Each configuration has a fresh application and database, using the same compiled classes.
run_host() (
    if curl -sS --connect-timeout 1 --max-time 2 http://127.0.0.1:18080/actuator/health/readiness > /dev/null 2>&1; then
        echo 'Port 18080 is already serving an application; stop it before running isolated browser tests.' >&2
        exit 1
    fi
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
    cd frontend
    RALLYBORO_TEST_BASE_URL=http://127.0.0.1:18080 RALLYBORO_TEST_CREDENTIALS_FILE=../target/ui-credentials npm run test:e2e -- "$@"
)

if [ "$#" -eq 0 ] && [ "${RALLYBORO_TEST_PUBLIC_DISCOVERY:-true}" = true ] && [ -z "${RALLYBORO_TEST_SMTP:-}" ]; then
    RALLYBORO_LAYOUT_STRICT=true RALLYBORO_PERSONAL_HOSTING_ENABLED=true run_host --config=layout.config.ts
    RALLYBORO_LAYOUT_STRICT=true RALLYBORO_PERSONAL_HOSTING_ENABLED=true RALLYBORO_RSVPS_ENABLED=true RALLYBORO_TEST_BILLING_MODE=EVALUATION RALLYBORO_TEST_PUBLIC_DISCOVERY=false RALLYBORO_TEST_TEMPLATES=false RALLYBORO_GUEST_EMAIL_ENABLED=true RALLYBORO_TEST_SMTP=17999 \
        run_host --config=layout.config.ts
fi
run_host "$@"
