import { appendFileSync } from "node:fs";
import { basename } from "node:path";
import type {
  FullConfig,
  FullResult,
  Reporter,
  Suite,
  TestCase,
  TestResult,
  TestStep,
} from "@playwright/test/reporter";

// Standard reporter for local and CI runs: one line per test, then a final
// summary. Failures reduce to step/error locations so reviewers can
// reconstruct progress from the checked-in test. Never serialize error text,
// step titles, attachments, or page data.
export default class CiReporter implements Reporter {
  private suite!: Suite;

  onBegin(_config: FullConfig, suite: Suite) {
    this.suite = suite;
  }

  onTestEnd(test: TestCase, result: TestResult) {
    const file = basename(test.location.file);
    const location = /^[a-z-]+\.spec\.ts$/.test(file) ? file : "unknown";
    const project = test.parent.project()?.name;
    const device = project === "mobile" || project === "tablet" || project === "desktop" ? project : "unknown";
    console.log(`${device} ${location}:${test.location.line} ${result.status} (${result.duration}ms)`);
    if (result.status === test.expectedStatus || result.status === "skipped") {
      return;
    }

    if (location === "audit.spec.ts") {
      for (const finding of result.annotations.filter((item) => item.type === "layout-finding").slice(0, 10)) {
        console.error(finding.description);
      }
    }

    const steps: { line: number; durationMs: number; failed: boolean }[] = [];
    function collect(step: TestStep) {
      if (step.location?.file === test.location.file) {
        steps.push({
          line: step.location.line,
          durationMs: step.duration,
          failed: !!step.error,
        });
      }
      step.steps.forEach(collect);
    }
    result.steps.forEach(collect);
    const failure = {
      device,
      file: location,
      testLine: test.location.line,
      discovery: process.env.RALLYBORO_TEST_PUBLIC_DISCOVERY !== "false",
      status: result.status,
      durationMs: result.duration,
      errorLine: result.error?.location?.file === test.location.file ? result.error.location.line : null,
      lastSteps: steps.slice(-10),
    };
    const summary = JSON.stringify(failure);
    console.error(summary);
    appendFileSync("../target/browser-failures.jsonl", summary + "\n");
  }

  onError() {
    console.error("Playwright encountered a runner error outside a test.");
  }

  onEnd(result: FullResult) {
    let passed = 0,
      failed = 0,
      skipped = 0;
    for (const test of this.suite.allTests()) {
      const outcome = test.outcome();
      if (outcome === "skipped") {
        skipped++;
      } else if (outcome === "unexpected") {
        failed++;
      } else {
        passed++;
      }
    }
    console.log(`Playwright: ${passed} passed, ${failed} failed, ${skipped} skipped (${result.status})`);
  }
}
