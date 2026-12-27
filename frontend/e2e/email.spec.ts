import { randomUUID } from "node:crypto";
import { prepareEvent } from "./guest-event";
import {
  expect,
  test,
  type Page,
  type APIRequestContext,
} from "@playwright/test";

const guestEmail = process.env.RALLYBORO_GUEST_EMAIL_ENABLED === "true";
const required = process.env.RALLYBORO_REQUIRE_EXTERNAL_MESSAGING === "true";
const port = process.env.RALLYBORO_TEST_INBOX;
if (port && /^\d+$/.test(port)) {
  function mailbox(page: Page, request: APIRequestContext) {
    const used = new Set<string>();
    const inbox = "http://127.0.0.1:" + port + "/api/v1";
    async function read(recipient: string, subject: string) {
      let id = "";
      await expect
        .poll(
          async () => {
            const list = await (await request.get(inbox + "/messages")).json();
            id = list.messages.find(
              (m: { ID: string; To: { Address: string }[]; Subject: string }) =>
                !used.has(m.ID) &&
                m.To[0].Address === recipient &&
                m.Subject === subject,
            )?.ID;
            return !!id;
          },
          { timeout: 10000 },
        )
        .toBe(true);
      used.add(id);
      return String(
        (await (await request.get(inbox + "/message/" + id)).json()).Text,
      );
    }
    const click = (name: string) =>
      page.getByRole("button", { name, exact: true }).click();
    async function code(address: string) {
      await page.getByLabel("Email address", { exact: true }).fill(address);
      await click("Send verification code");
      const body = await read(address, "Verify your RallyBoro email");
      await page
        .getByLabel("Verification code", { exact: true })
        .fill(body.match(/[A-F0-9]{16}/)![0]);
    }

    return { click, read, code };
  }
  const guestTest = guestEmail
    ? "resumeGuest_EmailEnabled_RequiresVerificationAndRestoresBooking"
    : "resumeGuest_AccountEmailOnly_UsesPrivateLinkWithoutVerification";
  test(guestTest, async ({ browser, page, request }, info) => {
    const organizer = await browser.newPage({
      baseURL: "http://127.0.0.1:18080",
    });
    const title = "Email guest " + info.project.name;
    await prepareEvent(organizer, title);
    await organizer.getByRole("tab", { name: "Individual invites" }).click();
    await organizer
      .getByRole("checkbox", { name: "Allow signup without an account" })
      .check();
    await organizer
      .getByRole("button", { name: "Create individual invite", exact: true })
      .click();
    const link = await organizer
      .getByLabel("Individual invitation link")
      .inputValue();
    await organizer.goto("/account");
    await organizer
      .getByLabel("Phone number", { exact: true })
      .fill("555-0101");
    await organizer.getByLabel("Share phone with RallyBoro Pilot").check();
    await organizer
      .getByRole("button", { name: "Save contact preferences" })
      .click();
    await expect(
      organizer.getByText("Contact preferences saved."),
    ).toBeVisible();
    await organizer.goto("/organizations");
    await organizer
      .locator(".member-row")
      .filter({ hasText: "Synthetic organizer" })
      .locator(".shared-contact summary")
      .click();
    await expect(
      organizer.getByRole("link", { name: "555-0101" }),
    ).toBeVisible();
    await organizer.close();
    const { click, code, read } = mailbox(page, request);
    const email = "participant-" + randomUUID() + "@example.test";
    await page.goto(link);
    if (!guestEmail) {
      await expect(page.getByLabel("Email address")).toHaveCount(0);
      await page
        .getByLabel("Name shown to event managers")
        .fill("Guest attendee");
      await click("Continue as guest");
      const saved = await page
        .getByLabel("Private return link", { exact: true })
        .inputValue();
      await page.getByLabel("I saved my private return link").check();
      await click("Accept guest invitation");
      await page
        .getByRole("button", { name: /Sign up/ })
        .first()
        .click();
      await expect(
        page.getByRole("button", { name: "Cancel registration" }),
      ).toBeVisible();
      await click("Clear guest link from this tab");
      await page.goto(saved);
      await expect(
        page.getByRole("button", { name: "Cancel registration" }),
      ).toBeVisible();
      return;
    }
    await code(email);
    await page
      .getByLabel("Name shown to event managers")
      .fill("Guest attendee");
    await click("Verify and join as guest");
    const mail = await read(email, "Your private RallyBoro guest link");
    expect(mail).toMatch(/\/guest#key=[A-Za-z0-9_-]{43}/);
    await page
      .getByRole("button", { name: /Sign up/ })
      .first()
      .click();
    await expect(
      page.getByRole("button", { name: "Cancel registration" }),
    ).toBeVisible();
    await click("Clear guest link from this tab");
    await code(email);
    await click("Find events");
    await page.getByRole("button", { name: new RegExp(title) }).click();
    await expect(
      page.getByRole("button", { name: "Cancel registration" }),
    ).toBeVisible();
  });
  if (!required)
    test("recoverAccount_OptionalEmail_SkipsEmailAndUsesKey", async ({
      page,
      request,
    }) => {
      const { click } = mailbox(page, request);
      const username = "offline_" + randomUUID().slice(0, 12);
      await page.goto("/login");
      await click("Create account");
      await click("Continue without email");
      await page.getByLabel("Display name").fill("Volunteer");
      await page.getByLabel("Username", { exact: true }).fill(username);
      await page.getByLabel("Password", { exact: true }).fill(randomUUID());
      await click("Create account");
      const key = await page
        .getByLabel("Recovery key", { exact: true })
        .inputValue();
      await page.getByLabel("I saved my recovery key").check();
      await click("Continue to sign in");
      await click("Forgot password?");
      await click("Use recovery key");
      await page.getByLabel("Username", { exact: true }).fill(username);
      await page.getByLabel("Recovery key", { exact: true }).fill(key);
      await page.getByLabel("New password", { exact: true }).fill(randomUUID());
      await click("Reset password");
      await expect(
        page.getByText(/Your previous key no longer works/),
      ).toBeVisible();
    });
  test("recoverAccount_VerifiedEmail_ResetsOnceAndRespectsPolicy", async ({
    page,
    request,
  }) => {
    const { click, read, code } = mailbox(page, request);
    const username = "email_" + randomUUID().slice(0, 12);
    const password = randomUUID();
    const email = username + "@example.test";
    async function saved() {
      if (!required) await page.getByLabel("I saved my recovery key").check();
      else
        await expect(
          page.getByText("Save a backup key for future use"),
        ).toBeVisible();
      await click("Continue to sign in");
    }
    async function login(value: string) {
      await page.getByLabel("Username", { exact: true }).fill(username);
      await page.getByLabel("Password", { exact: true }).fill(value);
      await click("Sign in");
      await expect(page.locator(".account-menu summary")).toBeVisible();
    }
    await page.goto("/login");
    await click("Create account");
    await expect(page.getByText("Continue without email")).toHaveCount(
      required ? 0 : 1,
    );
    await code(email);
    await page.getByLabel("Display name").fill("Volunteer");
    await page.getByLabel("Username", { exact: true }).fill(username);
    await page.getByLabel("Password", { exact: true }).fill(password);
    await click("Create account");
    await saved();
    await login(password);
    await page.goto("/account");
    await expect(page.getByText(email, { exact: true })).toBeVisible();
    await expect(
      page.getByRole("button", { name: "Replace recovery key" }),
    ).toHaveCount(required ? 0 : 1);
    await click("Change email");
    const next = "updated-" + email;
    await code(next);
    await page.getByLabel("Current password to verify email").fill(password);
    await click("Verify and save email");
    await expect(
      page.getByRole("status").filter({ hasText: next }),
    ).toBeVisible();
    await page.locator(".account-menu summary").click();
    await click("Sign out");
    await click("Forgot password?");
    await expect(page.getByText("Use recovery key")).toHaveCount(
      required ? 0 : 1,
    );
    await page.getByLabel("Username", { exact: true }).fill(username);
    await click("Send reset link");
    await expect(
      page.getByText(/If that username has a verified email/),
    ).toBeVisible();
    const link = (await read(next, "Reset your RallyBoro password")).match(
      /http:\/\/127\.0\.0\.1:18080\/login#reset=[\w-]+/,
    )![0];
    await page.goto(link);
    const replacement = randomUUID();
    await page.getByLabel("New password", { exact: true }).fill(replacement);
    expect(new URL(page.url()).hash).toBe("");
    await click("Reset password");
    await saved();
    await page.goto("/");
    await page.goto(link);
    await page.getByLabel("New password", { exact: true }).fill(randomUUID());
    await click("Reset password");
    await expect(
      page.getByText(/reset link is invalid or expired/),
    ).toBeVisible();
    await click("Back to sign in");
    await login(replacement);
  });
}
