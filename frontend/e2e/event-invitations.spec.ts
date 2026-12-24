import { test, expect, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
const file = process.env.RALLYBORO_TEST_CREDENTIALS_FILE;
if (!file)
  throw new Error("A protected synthetic credential file is required.");
const credentials = Object.fromEntries(
  fs
    .readFileSync(file, "utf8")
    .trim()
    .split("\n")
    .map((line) => {
      const i = line.indexOf("=");
      return [line.slice(0, i), line.slice(i + 1)];
    }),
);
const password = "synthetic-event-attendee-password";
async function register(page: Page, username: string, name: string) {
  await page
    .getByRole("button", { name: "Create account", exact: true })
    .click();
  await page.getByLabel("Display name").fill(name);
  await page.getByLabel("Username", { exact: true }).fill(username);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page
    .getByRole("button", { name: "Create account", exact: true })
    .click();
  await expect(
    page.getByRole("heading", { name: "Save your recovery key", exact: true }),
  ).toBeVisible();
  await page.getByLabel("I saved my recovery key").check();
  await page
    .getByRole("button", { name: "Continue to sign in", exact: true })
    .click();
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
}

test("private event invitees accept without membership, return, book, and retain cancellation after removal", async ({
  page,
  browser,
}, info) => {
  const title = `Private volunteer event (${info.project.name})`;
  const date = new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10);
  const name = `Event attendee ${info.project.name}`;
  await page.goto("/login");
  await page.getByLabel("Username").fill("organizer");
  await page
    .getByLabel("Password", { exact: true })
    .fill(credentials.organizer);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill(title);
  await page.getByLabel("Date", { exact: true }).fill(date);
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "Edit event", exact: true }),
  ).toBeVisible();
  await page.getByRole("button", { name: "New job" }).click();
  const add = page.locator("form").filter({
    has: page.getByRole("button", { name: "Add job", exact: true }),
  });
  await add.getByLabel("Job name").fill("Welcome team");
  await add.getByRole("button", { name: "Add job", exact: true }).click();
  await page
    .getByRole("button", { name: "Add shift for Welcome team" })
    .click();
  const shift = page.locator("form").filter({
    has: page.getByRole("button", { name: "Add shift", exact: true }),
  });
  await shift.getByLabel("Start (UTC)").fill(date + "T09:00");
  await shift.getByLabel("End (UTC)").fill(date + "T10:00");
  await shift.getByLabel("Capacity").fill("2");
  await shift.getByRole("button", { name: "Add shift", exact: true }).click();
  await expect(
    page.getByRole("button", { name: /Edit shift for Welcome team/ }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Open volunteer signup").check();
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(
    page.getByRole("status").filter({ hasText: "Event saved." }),
  ).toBeVisible();
  await page.getByRole("link", { name: "View event", exact: false }).click();
  const eventUrl = page.url();
  await page
    .getByRole("button", { name: "Invite volunteers", exact: true })
    .click();
  await page.getByRole("tab", { name: "Individual invites" }).click();
  await page
    .getByRole("button", { name: "Create individual invite", exact: true })
    .click();
  const invitation = await page
    .getByLabel("Individual invitation link")
    .inputValue();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  await page.getByRole("tab", { name: "Group link" }).click();
  await expect(
    page.getByRole("button", { name: "Create group link" }),
  ).toBeVisible();
  await page.getByRole("tab", { name: "Individual invites" }).click();
  await expect(page.getByLabel("Individual invitation link")).toHaveValue(
    invitation,
  );
  page.once("dialog", (dialog) => dialog.dismiss());
  await page
    .getByRole("button", { name: "Invite volunteers", exact: true })
    .click();
  await expect(page.getByLabel("Individual invitation link")).toHaveValue(
    invitation,
  );
  const context = await browser.newContext({
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  });
  const guest = await context.newPage();
  await guest.goto(invitation);
  await expect(
    guest.getByRole("heading", { name: "Sign in", exact: true }),
  ).toBeVisible();
  await expect(guest.getByText(title, { exact: true })).toHaveCount(0);
  await register(
    guest,
    "attendee_" + randomUUID().replaceAll("-", "").slice(0, 16),
    name,
  );
  await expect(
    guest.getByRole("heading", { name: "Event invitation", exact: true }),
  ).toBeVisible();
  await expect(
    guest.getByRole("heading", { name: title, exact: true }),
  ).toBeVisible();
  await guest
    .getByRole("button", { name: "Accept event invitation", exact: true })
    .click();
  await expect(guest).toHaveURL(eventUrl);
  await expect(
    guest.getByRole("heading", { name: title, exact: true }),
  ).toBeVisible();
  await expect(
    guest.getByRole("link", { name: "Edit event", exact: true }),
  ).toHaveCount(0);
  await expect(
    guest.getByRole("button", { name: "Invite volunteers", exact: true }),
  ).toHaveCount(0);
  expect(
    await guest.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  await guest.getByRole("link", { name: "Back to Invited events" }).click();
  await expect(guest.getByRole("heading", { level: 1 })).toHaveText(
    "Invited events",
  );
  await expect(
    guest.locator(".event-card").filter({ hasText: title }),
  ).toBeVisible();
  await guest
    .locator(".event-card")
    .filter({ hasText: title })
    .getByRole("link", { name: "View event", exact: false })
    .click();
  await guest.getByRole("button", { name: /^Sign up for / }).click();
  await expect(
    guest.getByRole("status").filter({ hasText: "You’re confirmed" }),
  ).toBeVisible();
  const viewer = await guest.evaluate(async () => {
    const csrf = await (await fetch("/auth/csrf")).json();
    return (
      await fetch("/graphql", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          [csrf.headerName]: csrf.token,
        },
        body: JSON.stringify({
          query: "{viewer{memberships{organizationId}}}",
        }),
      })
    ).json();
  });
  expect(viewer.data.viewer.memberships).toEqual([]);
  await page.reload();
  await page
    .getByRole("button", { name: "Invite volunteers", exact: true })
    .click();
  await page.getByRole("tab", { name: "Attendees" }).click();
  await expect(
    page.locator(".event-access-details").getByText(name, { exact: true }),
  ).toBeVisible();
  await expect(page.locator('select[name="person"]')).toContainText(name);
  page.once("dialog", (dialog) => dialog.accept());
  await page
    .getByRole("button", { name: "Remove event access", exact: true })
    .click();
  await expect(
    page.getByRole("button", { name: "Invite volunteers", exact: true }),
  ).toHaveAttribute("aria-expanded", "true");
  await expect(page.locator('select[name="person"]')).not.toContainText(name);
  await expect(
    page.getByText("No invited attendees yet.", { exact: true }),
  ).toBeVisible();
  await guest.reload();
  await expect(
    guest.getByText(
      /An active event invitation or organization membership is required/,
    ),
  ).toBeVisible();
  await expect(
    guest.getByRole("button", { name: "Registered", exact: true }),
  ).toBeDisabled();
  await guest
    .getByRole("link", { name: /^My (registrations|shifts)$/ })
    .first()
    .click();
  const card = guest.locator(".registration-card").filter({ hasText: title });
  await expect(card).toContainText("Confirmed");
  guest.once("dialog", (dialog) => dialog.accept());
  await card
    .getByRole("button", { name: "Cancel registration", exact: true })
    .click();
  await expect(
    guest.getByRole("status").filter({ hasText: "Cancelled" }),
  ).toBeVisible();
  await expect(card).toHaveCount(0);
  await expect(guest.getByRole("button", { name: "History" })).toHaveCount(0);
  await guest
    .getByRole("link", { name: "Invited events", exact: true })
    .click();
  await expect(
    guest.locator(".event-card").filter({ hasText: title }),
  ).toHaveCount(0);
  await guest.goto(invitation);
  await expect(guest.getByRole("alert")).toContainText(
    "This event invitation is unavailable.",
  );
  expect(
    await guest.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  await context.close();
});
