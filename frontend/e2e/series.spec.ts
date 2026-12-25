import { test, expect } from "@playwright/test";
import { prepareEvent } from "./guest-event";
import { randomUUID } from "node:crypto";

test("addEventDates_Singleton_GroupsIndependentDrafts", async ({
  page,
  browser,
}) => {
  const title = "Concessions " + randomUUID().slice(0, 8);
  const url = await prepareEvent(page, title);
  await page.getByRole("tab", { name: "Individual invites" }).click();
  await page
    .getByRole("checkbox", { name: "Allow signup without an account" })
    .check();
  await page.getByRole("button", { name: "Create individual invite" }).click();
  const invite = await page
    .getByLabel("Individual invitation link")
    .inputValue();
  const guest = await browser.newPage();
  await guest.goto(invite);
  await guest.getByLabel("Name shown to event managers").fill("Series guest");
  await guest.getByRole("button", { name: "Continue as guest" }).click();
  await guest.getByLabel("I saved my private return link").check();
  await guest.getByRole("button", { name: "Accept guest invitation" }).click();
  await expect(guest.getByRole("heading", { name: title })).toBeVisible();
  await page.goto(url);
  await page.getByRole("button", { name: "Add dates" }).click();
  const date = (n: number) =>
    new Date(Date.now() + n * 86400000).toISOString().slice(0, 10);
  await page.getByLabel("Date 1", { exact: true }).fill(date(21));
  await page.getByRole("button", { name: "Add another date" }).click();
  await page.getByLabel("Date 2", { exact: true }).fill(date(28));
  await page.getByRole("button", { name: "Add 2 dates" }).click();
  await expect(
    page.getByRole("status").filter({ hasText: "Added 2 hidden dates" }),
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
  await expect(page.getByRole("heading", { level: 1 })).toContainText(date(28));
  await expect(page.getByRole("link", { name: /Previous day/ })).toBeVisible();
  await expect(
    page.getByText("Welcome team", { exact: true }).first(),
  ).toBeVisible();
  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "Open signups" }).click();
  await page.getByRole("button", { name: /^Sign me up for/ }).click();
  await expect(page.locator(".coverage")).toContainText("1/2 filled");
  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "Cancel my shift" }).click();
  await expect(page.locator(".coverage")).toContainText("0/2 filled");
  await page.getByRole("link", { name: /Previous day/ }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText(date(21));
  await expect(page.getByRole("link", { name: /Next day/ })).toBeVisible();
  await guest.reload();
  await guest.getByRole("link", { name: /Next day/ }).click();
  await expect(guest.getByRole("heading", { level: 1 })).toContainText(
    date(28),
  );
  await guest.getByRole("button", { name: /^Sign up for/ }).click();
  await expect(guest.locator(".registration-card")).toContainText("Confirmed");
  await guest.getByRole("link", { name: /Previous day/ }).click();
  await expect(guest.getByRole("heading", { level: 1 })).toHaveText(title);
  await guest.close();
});
