import { expect, test, type Page } from "@playwright/test";
import fs from "node:fs";
// Each Playwright project owns a separate organization and set of accounts.
export function pilotUsername(role: string) {
  return role + "_" + test.info().project.name;
}

const file = process.env.RALLYBORO_TEST_CREDENTIALS_FILE;
if (!file) {
  throw new Error("A protected synthetic credential file is required.");
}
export const credentials = Object.fromEntries(
  fs
    .readFileSync(file, "utf8")
    .trim()
    .split("\n")
    .map((line) => {
      const i = line.indexOf("=");
      return [line.slice(0, i), line.slice(i + 1)];
    }),
);
export async function verifyOrganizerEmail(page: Page) {
  await page.getByLabel("Current password to verify email").fill(credentials.organizer);
  await page.getByRole("button", { name: "Verify and save email" }).click();
}
export async function prepareEvent(page: Page, title: string) {
  const date = new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10);
  await page.goto("/login");
  await page.getByLabel("Username").fill(pilotUsername("organizer"));
  await page.getByLabel("Password", { exact: true }).fill(credentials.organizer);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill(title);
  await page.getByLabel("Date", { exact: true }).fill(date);
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Edit event", exact: true })).toBeVisible();
  await page.getByRole("button", { name: "New job" }).click();
  const add = page.locator("form").filter({
    has: page.getByRole("button", { name: "Add job", exact: true }),
  });
  await add.getByLabel("Job name").fill("Welcome team");
  await add.getByRole("button", { name: "Add job", exact: true }).click();
  await page.getByRole("button", { name: "Add shift for Welcome team" }).click();
  const shift = page.locator("form").filter({
    has: page.getByRole("button", { name: "Add shift", exact: true }),
  });
  await shift.getByLabel("Start (UTC)").fill(date + "T09:00");
  await shift.getByLabel("End (UTC)").fill(date + "T10:00");
  await shift.getByLabel("Capacity").fill("2");
  await shift.getByRole("button", { name: "Add shift", exact: true }).click();
  await expect(page.getByRole("button", { name: /Edit shift for Welcome team/ })).toBeVisible();
  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Open volunteer signup").check();
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "Event saved." })).toBeVisible();
  await page.getByRole("link", { name: "View event", exact: false }).click();
  const eventUrl = page.url();
  await page.getByRole("button", { name: "Invite volunteers", exact: true }).click();
  return eventUrl;
}
