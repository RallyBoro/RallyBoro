import { expect, test } from "@playwright/test";
import { measure } from "../layout/measure";

test("measure_WiderMiddlePanel_ReportsRightEdgesWithoutViewportOverflow", async ({
  page,
}) => {
  await page.setContent(`<main style="width:280px">
    <section class="panel" style="width:200px">First</section>
    <section class="panel">Middle</section>
    <form class="panel" style="width:200px">Last</form>
  </main>`);
  const result = await page.evaluate(measure);
  expect(result.findings.filter((f) => f.rule === "panel-right")).toMatchObject(
    [{ pixels: [208, 288, 208] }],
  );
  expect(result.findings.some((f) => f.rule === "viewport-overflow")).toBe(
    false,
  );
});

test("measure_MultiColumnResults_ComparesSearchWithTheWholeGrid", async ({
  page,
}) => {
  await page.setContent(`<main style="width:280px">
    <form class="panel" style="width:240px">Search</form>
    <p>Results</p>
    <div class="event-grid" style="display:grid;grid-template-columns:1fr 1fr">
      <article class="event-card">One</article>
      <article class="event-card">Two</article>
    </div>
  </main>`);
  expect((await page.evaluate(measure)).findings).toMatchObject([
    { rule: "panel-right", pixels: [248, 288] },
  ]);
});

test("measure_HiddenAndAlignedControls_IgnoresClosedContentAndNormalWordWrapping", async ({
  page,
}) => {
  await page.setContent(`<details><summary>Open</summary><button>Hidden</button></details>
    <div class="action-row" style="display:flex;gap:8px;align-items:center">
    <button style="width:70px">Two words</button><button>Next</button></div>`);
  expect((await page.evaluate(measure)).findings).toEqual([]);
});

test("measure_MisalignedActionsAndBrokenWords_FlagsEachProblem", async ({
  page,
}) => {
  await page.setContent(`<div class="action-row" style="display:flex;gap:12px">
    <button style="transform:translateY(8px)">One</button><button>Two</button></div>
    <button style="display:block;width:30px;overflow-wrap:anywhere">Attendees</button>
    <button>Next</button>`);
  const rules = (await page.evaluate(measure)).findings.map((f) => f.rule);
  expect(rules).toEqual(
    expect.arrayContaining(["row-center", "split-word", "vertical-spacing"]),
  );
});

test("measure_HiddenPanelAndOffsetStack_ReportsOnlyVisibleEdgesAndUnevenGaps", async ({
  page,
}) => {
  await page.setContent(`<main>
    <div class="panel">First</div>
    <div class="panel" hidden>Private content</div>
    <div class="panel" style="margin:16px 0 0 10px">Middle</div>
    <div class="panel" style="margin-top:28px">Last</div>
  </main>`);
  const result = await page.evaluate(measure);
  expect(result.panels).toHaveLength(3);
  expect(result.findings.map((f) => f.rule)).toEqual([
    "panel-left",
    "panel-gap",
  ]);
  expect(JSON.stringify(result)).not.toContain("Middle");
});

test("measure_ExpandedCalendar_ComparesOnlyControlsInTheSameRow", async ({
  page,
}) => {
  await page.setContent(`<div class="action-row" style="display:flex;align-items:center;gap:16px">
    <details open><summary>Add to calendar</summary><button style="height:48px">Download</button></details>
    <button style="height:48px">Cancel</button>
  </div>`);
  expect((await page.evaluate(measure)).findings).toEqual([]);
});

test("measure_OverlappingDisclosure_ReportsOnlyVisibleTextCollision", async ({
  page,
}) => {
  await page.setContent(`<div style="position:relative;width:280px">
    <details><summary>Short</summary></details>
    <button style="position:absolute;top:0;right:0">Remove member</button>
  </div>`);
  expect((await page.evaluate(measure)).findings).toEqual([]);
  await page.locator("summary").evaluate((el) => {
    el.textContent = "Volunteer coordinator for the community";
  });
  expect((await page.evaluate(measure)).findings.map((f) => f.rule)).toContain(
    "overlap",
  );
});
