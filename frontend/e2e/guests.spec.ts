import jsQR from "jsqr";
import { test, expect, type Page } from "@playwright/test";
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
async function prepareEvent(page: Page, title: string) {
  const date = new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10);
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
  return eventUrl;
}

test("guests save a private return link, book without an account, return in a fresh browser, and cancel after removal", async ({
  page,
  browser,
}, info) => {
  const title = `Guest volunteer event (${info.project.name})`;
  const name = `Guest attendee ${info.project.name}`;
  const eventUrl = await prepareEvent(page, title);
  await page
    .getByLabel("Allow signup without an account", { exact: true })
    .check();
  await page
    .getByRole("button", { name: "Create event invitation", exact: true })
    .click();
  const invitation = await page
    .getByLabel("Event invitation link")
    .inputValue();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);

  const options = {
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  };
  const context = await browser.newContext(options);
  const guest = await context.newPage();
  await guest.goto(invitation);
  await expect(
    guest.getByRole("heading", { name: "Guest event invitation", exact: true }),
  ).toBeVisible();
  await expect(
    guest.getByRole("heading", { name: title, exact: true }),
  ).toBeVisible();
  await guest.getByLabel("Name shown to event managers").fill(name);
  await guest
    .getByRole("button", { name: "Continue as guest", exact: true })
    .click();
  const returnLink = await guest
    .getByLabel("Private return link", { exact: true })
    .inputValue();
  expect(new URL(returnLink).pathname).toBe("/guest");
  expect(new URL(returnLink).search).toBe("");
  expect(new URL(returnLink).hash.startsWith("#key=")).toBe(true);
  await expect(
    guest.getByRole("button", { name: "Accept guest invitation", exact: true }),
  ).toBeDisabled();
  await guest
    .getByLabel("I saved my private return link", { exact: true })
    .check();
  await guest
    .getByRole("button", { name: "Accept guest invitation", exact: true })
    .click();
  await expect(guest).toHaveURL(/\/guest$/);
  await expect(
    guest.getByRole("heading", { name: title, exact: true }),
  ).toBeVisible();
  let dropSignupResponse = true;
  let failPortalOnce = false;
  await guest.route("**/graphql", async (route) => {
    const body = route.request().postDataJSON();
    if (dropSignupResponse && /mutation GuestSignup\b/.test(body.query ?? "")) {
      dropSignupResponse = false;
      await route.fetch();
      failPortalOnce = true;
      await route.abort("connectionfailed");
    } else if (failPortalOnce && /query GuestPortal\b/.test(body.query ?? "")) {
      failPortalOnce = false;
      await route.fulfill({
        status: 503,
        contentType: "application/json",
        body: "{}",
      });
    } else await route.continue();
  });
  await guest
    .getByRole("button", { name: /^Sign up for Welcome team, / })
    .click();
  await expect(
    guest.getByRole("button", { name: "Try again", exact: true }),
  ).toBeVisible();
  await guest.getByRole("button", { name: "Try again", exact: true }).click();
  await expect(
    guest.getByRole("button", { name: "Registered", exact: true }),
  ).toBeDisabled();
  guest.once("dialog", (dialog) => dialog.accept());
  await guest
    .getByRole("button", { name: "Cancel registration", exact: true })
    .click();
  await expect(guest.locator(".registration-card")).toContainText("Cancelled");
  await guest
    .getByRole("button", { name: /^Sign up for Welcome team, / })
    .click();
  await expect(
    guest.getByRole("status").filter({ hasText: "You’re confirmed" }),
  ).toBeVisible();
  await expect(
    guest.getByRole("button", { name: "Registered", exact: true }),
  ).toBeDisabled();
  expect(await guest.evaluate(() => localStorage.length)).toBe(0);
  expect(
    await guest.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  await guest
    .getByRole("button", { name: "Forget guest access", exact: true })
    .click();
  await expect(
    guest.getByLabel("Private return link or key", { exact: true }),
  ).toBeVisible();
  await expect(
    guest.getByRole("heading", { name: title, exact: true }),
  ).toHaveCount(0);
  await guest.reload();
  await expect(
    guest.getByLabel("Private return link or key", { exact: true }),
  ).toBeVisible();
  await guest.goto("/login");
  await guest
    .getByRole("link", { name: "Open guest access", exact: true })
    .click();
  await expect(
    guest.getByLabel("Private return link or key", { exact: true }),
  ).toBeVisible();
  await context.close();
  const fresh = await browser.newContext(options);
  const returning = await fresh.newPage();
  const requests: string[] = [];
  returning.on("request", (request) => requests.push(request.url()));
  await returning.goto(returnLink);
  await expect(returning).toHaveURL(/\/guest$/);
  await expect(
    returning.getByRole("heading", { name: title, exact: true }),
  ).toBeVisible();
  await expect(
    returning.locator(".registration-card").filter({ hasText: "Confirmed" }),
  ).toHaveCount(1);
  const key = new URL(returnLink).hash.slice(5);
  expect(requests.some((url) => url.includes(key))).toBe(false);
  await page.goto(eventUrl);
  await page
    .getByRole("button", { name: "Invite volunteers", exact: true })
    .click();
  await expect(
    page.locator(".event-access-details").getByText(name, { exact: true }),
  ).toBeVisible();
  await expect(page.locator('select[name="person"]')).toContainText(
    name + " (Guest)",
  );
  page.once("dialog", (dialog) => dialog.accept());
  await page
    .getByRole("button", { name: "Remove event access", exact: true })
    .click();
  await expect(
    page.getByRole("button", { name: "Invite volunteers", exact: true }),
  ).toHaveAttribute("aria-expanded", "true");
  await returning.reload();
  await expect(
    returning.getByText(/You cannot make a new signup/),
  ).toBeVisible();
  returning.once("dialog", (dialog) => dialog.accept());
  await returning
    .getByRole("button", { name: "Cancel registration", exact: true })
    .click();
  await expect(
    returning.locator(".registration-card").filter({ hasText: "Cancelled" }),
  ).toHaveCount(2);
  await returning
    .getByRole("button", { name: "Forget guest access", exact: true })
    .click();
  await returning
    .getByLabel("Private return link or key", { exact: true })
    .fill(returnLink);
  await returning
    .getByRole("button", { name: "Open guest access", exact: true })
    .click();
  await expect(
    returning.locator(".registration-card").filter({ hasText: "Cancelled" }),
  ).toHaveCount(2);
  await fresh.close();
});

test("a group QR serves two guests and replacement stops new joins without cancelling bookings", async ({
  page,
  browser,
}, info) => {
  const title = `Group event (${info.project.name})`;
  await prepareEvent(page, title);
  await page.getByLabel("Invitation type").selectOption("group");
  await expect(
    page.getByLabel("Allow signup without an account"),
  ).not.toBeChecked();
  const preview = page.getByRole("region", { name: "Group link preview" });
  await expect(preview).toContainText(title);
  await expect(preview).toContainText("1 shift has openings.");
  await expect(preview).toContainText("Sign-in is required");
  await page.getByLabel("Link expires").selectOption("");
  await page.getByLabel("Allow signup without an account").check();
  await expect(preview).toContainText("join as a guest");
  await page.getByRole("button", { name: "Create group link" }).click();
  const field = page.getByLabel("Group signup link");
  const url = await field.inputValue();
  await expect(page.getByText(/Guests or accounts · No expiry/)).toBeVisible();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
  const downloading = page.waitForEvent("download");
  await page.getByRole("button", { name: "Download QR code" }).click();
  const png = await downloading;
  expect(png.suggestedFilename()).toBe("rallyboro-event.png");
  const bytes = fs.readFileSync(await png.path());
  const pixels = await page.evaluate(async (encoded) => {
    const blob = new Blob(
      [Uint8Array.from(atob(encoded), (c) => c.charCodeAt(0))],
      { type: "image/png" },
    );
    const image = await createImageBitmap(blob);
    const canvas = document.createElement("canvas");
    canvas.width = canvas.height = 320;
    const context = canvas.getContext("2d")!;
    context.drawImage(image, 0, 0, 320, 320);
    return Array.from(context.getImageData(0, 0, 320, 320).data);
  }, bytes.toString("base64"));
  expect(jsQR(new Uint8ClampedArray(pixels), 320, 320)?.data === url).toBe(
    true,
  );
  const visitors = [];
  for (const name of ["First volunteer", "Second volunteer"]) {
    const visitor = await browser.newPage({
      viewport: info.project.use.viewport,
      isMobile: info.project.use.isMobile,
      hasTouch: info.project.use.hasTouch,
    });
    visitors.push(visitor);
    await visitor.goto(url);
    await visitor.getByLabel("Name shown to event managers").fill(name);
    await visitor.getByRole("button", { name: "Continue as guest" }).click();
    await visitor.getByLabel("I saved my private return link").check();
    await visitor
      .getByRole("button", { name: "Accept guest invitation" })
      .click();
    await visitor
      .getByRole("button", { name: /^Sign up for Welcome team, / })
      .click();
    await expect(
      visitor.getByRole("button", { name: "Registered", exact: true }),
    ).toBeVisible();
  }
  await page.getByLabel("Allow signup without an account").uncheck();
  await expect(preview).toContainText("Replacement link preview");
  await expect(preview).toContainText("Sign-in is required");
  await expect(page.getByText(/Guests or accounts · No expiry/)).toBeVisible();
  await page.reload();
  await page
    .getByRole("button", { name: "Invite volunteers", exact: true })
    .click();
  await page.getByLabel("Invitation type").selectOption("group");
  await expect(preview).toContainText("All remaining shifts are full.");
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Replace group link" }).click();
  await expect
    .poll(async () =>
      new URL(await field.inputValue()).pathname.startsWith("/event-invite/"),
    )
    .toBe(true);
  const late = await browser.newPage();
  await late.goto(url);
  await expect(late.getByRole("alert")).toContainText(
    "This guest invitation is unavailable",
  );
  await late.close();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Revoke group link" }).click();
  await expect(
    page.getByRole("button", { name: "Create group link" }),
  ).toBeVisible();
  for (const visitor of visitors) {
    await visitor.reload();
    await expect(visitor.locator(".registration-card")).toContainText(
      "Confirmed",
    );
    await visitor.close();
  }
});
