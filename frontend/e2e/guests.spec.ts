import { randomUUID } from "node:crypto";
import { operation } from "./graphql";
import fs from "node:fs";
import jsQR from "jsqr";
import { test, expect } from "@playwright/test";
import { prepareEvent } from "./guest-event";
test("guests save a private return link, book without an account, return in a fresh browser, and cancel after removal", async ({
  page,
  browser,
}, info) => {
  const title = `Guest volunteer event (${info.project.name})`;
  const name = `Guest attendee ${info.project.name}`;
  const eventUrl = await prepareEvent(page, title);
  await page.getByRole("tab", { name: "Individual invites" }).click();
  await page
    .getByRole("checkbox", {
      name: "Allow signup without an account",
      exact: true,
    })
    .check();
  await page.getByRole("button", { name: "Create individual invite", exact: true }).click();
  const invitation = await page.getByLabel("Individual invitation link").inputValue();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);

  const options = {
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  };
  const context = await browser.newContext(options);
  const guest = await context.newPage();
  await guest.goto(invitation);
  await expect(guest.getByRole("heading", { name: "Guest event invitation", exact: true })).toBeVisible();
  await expect(guest.getByRole("heading", { name: title, exact: true })).toBeVisible();
  await guest.getByLabel("Name shown to event managers").fill(name);
  await guest.getByRole("button", { name: "Continue as guest", exact: true }).click();
  const returnLink = await guest.getByLabel("Private return link", { exact: true }).inputValue();
  expect(new URL(returnLink).pathname).toBe("/guest");
  expect(new URL(returnLink).search).toBe("");
  expect(new URL(returnLink).hash.startsWith("#key=")).toBe(true);
  await expect(guest.getByRole("button", { name: "Accept guest invitation", exact: true })).toBeDisabled();
  await guest.getByLabel("I saved my private return link", { exact: true }).check();
  await guest.getByRole("button", { name: "Accept guest invitation", exact: true }).click();
  await expect(guest).toHaveURL(/\/guest$/);
  await expect(guest.getByRole("heading", { name: title, exact: true })).toBeVisible();
  let dropSignupResponse = true;
  let failPortalOnce = false;
  await guest.route("**/graphql", async (route) => {
    const body = operation(route.request());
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
    } else {
      await route.continue();
    }
  });
  await guest.getByRole("button", { name: /^Sign up for Welcome team, / }).click();
  await expect(guest.getByRole("button", { name: "Try again", exact: true })).toBeVisible();
  await guest.getByRole("button", { name: "Try again", exact: true }).click();
  await expect(guest.getByRole("button", { name: "Registered", exact: true })).toBeDisabled();
  guest.once("dialog", (dialog) => dialog.accept());
  await guest.getByText("Add to calendar", { exact: true }).click();
  const google = await guest.getByRole("link", { name: "Google Calendar" }).getAttribute("href");
  expect(google).toContain("calendar.google.com");
  expect(google).not.toContain(new URL(returnLink).hash.slice(5));
  await guest.getByText("Import a calendar").click();
  const downloaded = guest.waitForEvent("download");
  await guest.getByRole("button", { name: /Full event schedule/ }).click();
  expect((await downloaded).suggestedFilename()).toBe("rallyboro-event.ics");
  await guest.getByRole("button", { name: /^Cancel my shift/ }).click();
  await expect(guest.getByRole("status").filter({ hasText: "Cancelled" })).toBeVisible();
  await expect(guest.locator(".registration-card")).toHaveCount(0);
  await guest.getByRole("button", { name: /^Sign up for Welcome team, / }).click();
  await expect(guest.getByRole("status").filter({ hasText: "You’re confirmed" })).toBeVisible();
  await expect(guest.getByRole("button", { name: "Registered", exact: true })).toBeDisabled();
  expect(await guest.evaluate(() => localStorage.length)).toBe(0);
  expect(await guest.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await guest
    .getByRole("button", {
      name: "Clear guest link from this tab",
      exact: true,
    })
    .click();
  await expect(guest.getByLabel("Private return link or key", { exact: true })).toBeVisible();
  await expect(guest.getByRole("heading", { name: title, exact: true })).toHaveCount(0);
  await guest.reload();
  await expect(guest.getByLabel("Private return link or key", { exact: true })).toBeVisible();
  await guest.goto("/login");
  await guest.getByRole("link", { name: "Open guest access", exact: true }).click();
  await expect(guest.getByLabel("Private return link or key", { exact: true })).toBeVisible();
  await context.close();
  const fresh = await browser.newContext(options);
  const returning = await fresh.newPage();
  const requests: string[] = [];
  returning.on("request", (request) => requests.push(request.url()));
  await returning.goto(returnLink);
  await expect(returning).toHaveURL(/\/guest$/);
  await expect(returning.getByRole("heading", { name: title, exact: true })).toBeVisible();
  await expect(returning.locator(".registration-card").filter({ hasText: "Confirmed" })).toHaveCount(1);
  const key = new URL(returnLink).hash.slice(5);
  expect(requests.some((url) => url.includes(key))).toBe(false);
  await page.goto(eventUrl);
  await page.getByRole("button", { name: "Invite volunteers", exact: true }).click();
  await page.getByRole("tab", { name: "Attendees" }).click();
  await expect(page.locator(".event-access-details").getByText(name, { exact: true })).toBeVisible();
  await expect(page.locator('select[name="person"]')).toContainText(name + " (Guest)");
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Remove event access", exact: true }).click();
  await expect(page.getByRole("button", { name: "Invite volunteers", exact: true })).toHaveAttribute(
    "aria-expanded",
    "true",
  );
  await returning.reload();
  await expect(returning.getByText(/You cannot make a new signup/)).toBeVisible();
  returning.once("dialog", (dialog) => dialog.accept());
  await returning.getByRole("button", { name: "Cancel registration", exact: true }).click();
  await expect(returning.locator(".registration-card")).toHaveCount(0);
  await returning
    .getByRole("button", {
      name: "Clear guest link from this tab",
      exact: true,
    })
    .click();
  await returning.getByLabel("Private return link or key", { exact: true }).fill(returnLink);
  await returning.getByRole("button", { name: "Open guest access", exact: true }).click();
  await expect(returning.locator(".registration-card")).toHaveCount(0);
  await fresh.close();
});

test("a group QR serves two guests and replacement stops new joins without cancelling bookings", async ({
  page,
  browser,
}, info) => {
  const title = `Group event (${info.project.name})`;
  await prepareEvent(page, title);
  await expect(page.getByRole("tab", { name: "Group link" })).toHaveAttribute("aria-selected", "true");
  await expect(page.getByRole("checkbox", { name: "Allow signup without an account" })).not.toBeChecked();
  const preview = page.getByRole("region", { name: "Group link preview" });
  await expect(preview).toContainText(title);
  await expect(preview).toContainText("1 shift has openings.");
  await expect(preview).toContainText("Sign-in is required");
  await page.getByLabel("Link expires").selectOption("");
  await page.getByRole("checkbox", { name: "Allow signup without an account" }).check();
  await expect(preview).toContainText("join as a guest");
  await page.getByRole("button", { name: "Create group link" }).click();
  const field = page.getByLabel("Group signup link");
  const url = await field.inputValue();
  await expect(page.getByText(/Guests or accounts · No expiry/)).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.getByRole("tab", { name: "Group link" }).press("ArrowRight");
  await expect(page.getByRole("button", { name: "Create individual invite" })).toBeVisible();
  await expect(field).toBeHidden();
  await page.getByRole("tab", { name: "Group link" }).click();
  await expect(field).toHaveValue(url);
  const downloading = page.waitForEvent("download");
  await page.getByRole("button", { name: "Download QR code" }).click();
  const png = await downloading;
  expect(png.suggestedFilename()).toBe("rallyboro-event.png");
  const bytes = fs.readFileSync(await png.path());
  const pixels = await page.evaluate(async (encoded) => {
    const blob = new Blob([Uint8Array.from(atob(encoded), (c) => c.charCodeAt(0))], { type: "image/png" });
    const image = await createImageBitmap(blob);
    const canvas = document.createElement("canvas");
    canvas.width = canvas.height = 320;
    const context = canvas.getContext("2d")!;
    context.drawImage(image, 0, 0, 320, 320);
    return Array.from(context.getImageData(0, 0, 320, 320).data);
  }, bytes.toString("base64"));
  expect(jsQR(new Uint8ClampedArray(pixels), 320, 320)?.data === url).toBe(true);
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
    await visitor.getByRole("button", { name: "Accept guest invitation" }).click();
    await visitor.getByRole("button", { name: /^Sign up for Welcome team, / }).click();
    await expect(visitor.getByRole("button", { name: "Registered", exact: true })).toBeVisible();
  }
  await page.getByRole("tab", { name: "Attendees" }).click();
  await expect(page.getByRole("tabpanel").getByText("Second volunteer")).toBeVisible();
  await page.getByRole("tab", { name: "Group link" }).click();
  await page.getByRole("button", { name: "Replace group link" }).click();
  await page.getByRole("checkbox", { name: "Allow signup without an account" }).uncheck();
  await expect(preview).toContainText("Replacement link preview");
  await expect(preview).toContainText("Sign-in is required");
  await expect(page.getByText(/Guests or accounts · No expiry/)).toBeVisible();
  await page.reload();
  await page.getByRole("button", { name: "Invite volunteers", exact: true }).click();
  await page.getByRole("button", { name: "Replace group link" }).click();
  await expect(preview).toContainText("All remaining shifts are full.");
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Confirm replacement" }).click();
  await expect.poll(async () => new URL(await field.inputValue()).pathname.startsWith("/event-invite/")).toBe(true);
  const late = await browser.newPage();
  await late.goto(url);
  await expect(late.getByRole("alert")).toContainText("This guest invitation is unavailable");
  await late.close();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Revoke group link" }).click();
  await expect(page.getByRole("button", { name: "Create group link" })).toBeVisible();
  for (const visitor of visitors) {
    await visitor.reload();
    await expect(visitor.locator(".registration-card")).toContainText("Confirmed");
    await visitor.close();
  }
});

test("a guest creates an account and explicitly imports a private booking once", async ({ page, browser }, info) => {
  const title = "Guest import " + info.project.name;
  await prepareEvent(page, title);
  await page.getByRole("tab", { name: "Individual invites" }).click();
  await page.getByRole("checkbox", { name: "Allow signup without an account", exact: true }).check();
  await page.getByRole("button", { name: "Create individual invite", exact: true }).click();
  const visitor = await browser.newPage({
    viewport: info.project.use.viewport,
    isMobile: info.project.use.isMobile,
    hasTouch: info.project.use.hasTouch,
  });
  await visitor.goto(await page.getByLabel("Individual invitation link").inputValue());
  await visitor.getByLabel("Name shown to event managers").fill("Guest volunteer");
  await visitor.getByRole("button", { name: "Continue as guest" }).click();
  const link = await visitor.getByLabel("Private return link", { exact: true }).inputValue();
  await visitor.getByLabel("I saved my private return link").check();
  await visitor.getByRole("button", { name: "Accept guest invitation" }).click();
  await visitor.getByRole("button", { name: /^Sign up for Welcome team, / }).click();
  await expect(visitor.getByRole("button", { name: "Registered", exact: true })).toBeVisible();
  await visitor.getByText("Keep your commitments in an account").click();
  await visitor.getByRole("link", { name: "Create an account" }).click();
  const password = "synthetic-guest-import-password";
  await visitor.getByLabel("Display name").fill("Account volunteer");
  await visitor.getByLabel("Username", { exact: true }).fill("import" + randomUUID().slice(0, 8));
  await visitor.getByLabel("Password", { exact: true }).fill(password);
  await visitor.getByRole("button", { name: "Create account", exact: true }).click();
  await visitor.getByLabel("I saved my recovery key").check();
  await visitor.getByRole("button", { name: "Continue to sign in" }).click();
  await visitor.getByLabel("Password", { exact: true }).fill(password);
  await visitor.getByRole("button", { name: "Sign in", exact: true }).click();
  await visitor.getByRole("button", { name: "Review guest link in this tab" }).click();
  await expect(visitor.getByRole("heading", { name: /Guest volunteer to Account volunteer/ })).toBeVisible();
  await expect(visitor.getByText(/Welcome team ·/)).toBeVisible();
  expect(await visitor.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  const confirm = visitor.getByRole("button", { name: "Confirm import" });
  await expect(confirm).toBeDisabled();
  await visitor.getByLabel(/I understand this import is permanent/).check();
  await confirm.click();
  await expect(visitor.getByRole("heading", { name: "Guest commitments imported" })).toBeVisible();
  await visitor.getByRole("link", { name: "My registrations", exact: true }).last().click();
  await expect(visitor.locator(".registration-card").filter({ hasText: "Welcome team" })).toBeVisible();
  await visitor.goto(link);
  await expect(visitor.getByRole("alert").first()).toContainText("This guest access is unavailable");
  await visitor.close();
});

test("an organizer assigns by name and the guest takes control once", async ({ page, browser }, info) => {
  const title = "Managed guest " + info.project.name;
  const url = await prepareEvent(page, title);
  await page.goto(url);
  const form = page.locator(".assign-form");
  await form.locator("select[name=shift]").selectOption({ index: 1 });
  await form.locator("select[name=person]").selectOption("new");
  await form.getByLabel("Volunteer name").fill("Hayden Lee");
  await form.locator(".assignment-summary select").selectOption("new");
  await form.getByRole("button", { name: "Assign volunteer" }).click();
  await expect(page.locator(".shift-row").filter({ hasText: "Hayden Lee" })).toBeVisible();
  await page.getByRole("button", { name: "Invite volunteers", exact: true }).click();
  await page.getByRole("tab", { name: "Attendees" }).click();
  await page.getByText("Guest claim link", { exact: true }).click();
  await page.getByRole("button", { name: "Create claim link" }).click();
  const link = await page.getByLabel("Private claim link").inputValue();
  expect(new URL(link).hash.startsWith("#claim=")).toBe(true);
  const visitor = await browser.newPage({
    viewport: info.project.use.viewport,
    isMobile: info.project.use.isMobile,
    hasTouch: info.project.use.hasTouch,
  });
  await visitor.goto(link);
  await expect(visitor).toHaveURL(/\/guest$/);
  await expect(visitor.getByRole("heading", { name: /Hayden Lee/ })).toBeVisible();
  const claim = visitor.getByRole("button", { name: "Claim my commitments" });
  await expect(claim).toBeDisabled();
  await visitor.getByLabel("I saved my private return link").check();
  await claim.click();
  await expect(visitor.locator(".registration-card")).toContainText("Confirmed");
  expect(await visitor.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await visitor.goto(link);
  await expect(visitor.getByRole("alert")).toContainText("This claim link is unavailable");
  await visitor.close();
});
