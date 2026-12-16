import { appendFileSync } from "node:fs";
import { basename } from "node:path";
import type {
  Reporter,
  TestCase,
  TestResult,
  TestStep,
} from "@playwright/test/reporter";

// Public CI: never serialize error text, step titles, attachments, or page data.
// Step locations let reviewers reconstruct progress from the checked-in test.
export default class CiReporter implements Reporter {
  onTestEnd(test: TestCase, result: TestResult) {
    const file = basename(test.location.file);
    const location = /^[a-z-]+\.spec\.ts$/.test(file) ? file : "unknown";
    const project = test.parent.project()?.name;
    const device =
      project === "mobile" || project === "desktop" ? project : "unknown";
    console.log(
      `${device} ${location}:${test.location.line} ${result.status} (${result.duration}ms)`,
    );
    if (result.status === test.expectedStatus || result.status === "skipped")
      return;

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
      errorLine:
        result.error?.location?.file === test.location.file
          ? result.error.location.line
          : null,
      lastSteps: steps.slice(-10),
    };
    const summary = JSON.stringify(failure);
    console.error(summary);
    appendFileSync("../target/browser-failures.jsonl", summary + "\n");
  }

  onError() {
    console.error("Playwright encountered a runner error outside a test.");
  }
}
