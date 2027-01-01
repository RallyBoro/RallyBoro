import axe from "axe-core";
import { expect, type Page } from "@playwright/test";

export async function checkAccessibility(page: Page) {
  // Evaluate in the test context without changing the application's content security policy.
  await page.evaluate(axe.source);
  const findings = await page.evaluate(async () => {
    await document.fonts.ready;
    await Promise.allSettled(
      document
        .getAnimations()
        .filter((a) => a instanceof CSSTransition)
        .map((a) => a.finished),
    );
    const engine = (window as unknown as { axe: typeof axe }).axe;
    const report = await engine.run(document, {
      runOnly: { type: "tag", values: ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"] },
      resultTypes: ["violations"],
    });
    // Never send private links, account names or field contents to test logs.
    return report.violations.map((rule) => ({ rule: rule.id, count: rule.nodes.length }));
  });
  expect(findings).toEqual([]);
}
