import { test, expect } from "@playwright/test";
import { prepareEvent } from "./guest-event";
import { randomUUID } from "node:crypto";

test("addEventDates_Singleton_GroupsIndependentDrafts", async ({ page }) => {
  const title = "Concessions " + randomUUID().slice(0, 8);
  const url = await prepareEvent(page, title);
  await page.goto(url);
  await page.getByRole("button", { name: "Add dates" }).click();
  const date = (n: number) =>
    new Date(Date.now() + n * 86400000).toISOString().slice(0, 10);
  await page.getByLabel("Date 1", { exact: true }).fill(date(21));
  await page.getByRole("button", { name: "Add another date" }).click();
  await page.getByLabel("Date 2", { exact: true }).fill(date(28));
  await page.getByRole("button", { name: "Create 2 drafts" }).click();
  await expect(
    page.getByRole("status").filter({ hasText: "Created 2 hidden drafts" }),
  ).toBeVisible();
  await page.goto("/");
  const group = page.getByRole("link", { name: "View dates · " + title });
  await expect(page.locator(".event-list")).toBeVisible();
  const next = page.getByRole("button", { name: "Next", exact: true });
  for (
    let n = 2;
    !(await group.count()) &&
    (await next.isVisible()) &&
    (await next.isEnabled());
    n++
  ) {
    await next.click();
    await expect(page.getByText("Page " + n, { exact: true })).toBeVisible();
  }
  await expect(group).toHaveCount(1);
  await group.click();
  await expect(
    page.getByRole("heading", { name: "Series dates" }),
  ).toBeVisible();
  await expect(
    page.getByRole("link", { name: "View event · " + title }),
  ).toHaveCount(3);
  await expect(page.getByText("Draft", { exact: true })).toHaveCount(2);
  await page
    .getByRole("link", { name: "View event · " + title })
    .last()
    .click();
  await expect(
    page.getByRole("heading", { name: title, level: 1 }),
  ).toBeVisible();
  await expect(
    page.getByText("Welcome team", { exact: true }).first(),
  ).toBeVisible();
});
