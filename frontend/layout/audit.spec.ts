import { operation } from "../e2e/graphql";
import { expect, test, type Page, type Locator } from "@playwright/test";
import { appendFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { credentials, pilotUsername, prepareEvent } from "../e2e/guest-event";
import { measure } from "./measure";

const email = !!process.env.RALLYBORO_TEST_SMTP;
const report = () =>
  resolve("../target/layout-" + (email ? "email" : "default") + "-" + test.info().title.split("_")[1] + ".jsonl");
const widths = [320, 375, 390, 768, 1024, 1280, 1440];
const button = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const heading = (page: Page, name: string) => page.getByRole("heading", { name, exact: true });
const text = (page: Page, name: string) => page.getByText(name, { exact: true });
type Sample = Awaited<ReturnType<typeof measure>> & { scheme: string };

async function audit(page: Page, state: string, ready: Locator, previous?: Sample[]) {
  await expect(ready).toBeVisible();
  await expect(page.locator(".loading:visible")).toHaveCount(0);
  const samples: Sample[] = [];
  for (const scheme of ["light", "dark"] as const) {
    await page.emulateMedia({ colorScheme: scheme });
    await expect(page.locator("html")).toHaveCSS("color-scheme", scheme);
    for (const width of widths) {
      await page.setViewportSize({ width, height: 900 });
      const sample = { scheme, ...(await page.evaluate(measure)) };
      expect(sample.width).toBe(width);
      const before = previous?.find((s) => s.width === width && s.scheme === scheme);
      for (const panel of sample.panels) {
        const old = before?.panels.find((p) => p.target === panel.target);
        if (old && (Math.abs(old.left - panel.left) > 1 || Math.abs(old.right - panel.right) > 1)) {
          sample.findings.push({
            rule: "panel-resize",
            targets: [panel.target],
            pixels: [old.left, old.right, panel.left, panel.right],
          });
        }
      }
      appendFileSync(report(), JSON.stringify({ state, ...sample }) + "\n");
      if (process.env.RALLYBORO_LAYOUT_STRICT === "true") {
        if (sample.findings.length) {
          // Only fixed test labels, structural selectors and pixel measurements leave the runner.
          test.info().annotations.push({
            type: "layout-finding",
            description: JSON.stringify({ state, scheme, width, findings: sample.findings.slice(0, 5) }),
          });
        }
        expect.soft(sample.findings, [state, scheme, width].join(" ")).toEqual([]);
      }
      samples.push(sample);
    }
  }
  return samples;
}

async function login(page: Page, user: "organizer" | "volunteer") {
  await page.goto("/login");
  await page.getByLabel("Username").fill(pilotUsername(user));
  await page.getByLabel("Password", { exact: true }).fill(credentials[user]);
  await button(page, "Sign in").click();
  await expect(page.locator(".account-menu")).toBeVisible();
}

test.beforeEach(() => {
  writeFileSync(report(), "");
});

test("audit_PublicAndAccountPages_RecordsResponsiveGeometry", async ({ page }) => {
  await page.goto("/api/docs");
  await audit(page, "api guide", page.locator("h1"));
  await page.goto("/guest");
  await audit(page, "guest access", button(page, "Open guest access"));
  await page.goto("/login");
  await audit(page, "login", button(page, "Sign in"));
  await button(page, email ? "Forgot password?" : "Recover account").click();
  await audit(page, "recover", button(page, "Back to sign in"));
  await button(page, "Back to sign in").click();
  await button(page, "Create account").click();
  if (email) {
    await audit(page, "optional email", button(page, "Continue without email"));
    await button(page, "Continue without email").click();
  }
  await audit(page, "register", page.getByLabel("Display name"));
  await page.route("**/auth/options", (r) =>
    r.fulfill({
      json: { local: true, providers: [{ id: "google", name: "Google" }] },
    }),
  );
  await page.route("**/auth/social/pending", (r) => r.fulfill({ json: { provider: "Google", nonce: "example" } }));
  await page.goto("/login?social=enroll");
  await audit(page, "social enrollment", page.getByLabel("Display name"));
  await page.goto("/login");
  await audit(page, "mixed sign in", button(page, "Continue with Google"));
  await login(page, "organizer");
  await expect(button(page, "Event templates")).toHaveCount(process.env.RALLYBORO_TEST_TEMPLATES === "false" ? 0 : 1);
  await page.goto("/account");
  await audit(page, "account", button(page, "Connect Google"));
  if (email) {
    await button(page, "Add email").click();
    await audit(page, "add recovery email", button(page, "Send verification code"));
  }
  await page.goto("/settings");
  const settings = await audit(page, "integrations", heading(page, "Your API keys"));
  await text(page, "Calendar export & subscription").click();
  await audit(page, "integrations expanded", button(page, "Create private link"), settings);
  await page.getByLabel("Key name").fill("Layout fixture");
  await button(page, "Create API key").click();
  await audit(page, "key created", button(page, "Dismiss key"));
  await button(page, "Dismiss key").click();
  await audit(page, "key list", page.locator(".registration-card").first());
  await page.goto("/my-registrations");
  const registrations = await audit(page, "empty registrations", heading(page, "No upcoming shifts"));
  await text(page, "Calendar export & subscription").click();
  await audit(page, "registrations expanded", button(page, "Create private link"), registrations);
  await page.goto("/organizations/new");
  await audit(page, "new organization", page.getByLabel("Organization name"));
  await page.goto("/invited-events");
  await audit(page, "invited events", page.locator(".empty"));
  await page.goto("/index.html");
  await audit(page, "unknown route", heading(page, "Page not found"));
});

if (!email) {
  test("audit_OrganizerAndVolunteerPages_RecordsPopulatedAndExpandedStates", async ({ page, browser, baseURL }) => {
    const title = "Neighborhood food drive";
    const event = await prepareEvent(page, title);
    await audit(page, "group invitation", button(page, "Create group link"));
    await button(page, "Create group link").click();
    await audit(page, "group QR code", page.getByLabel("Group signup link"));
    const groupLink = await page.getByLabel("Group signup link").inputValue();
    await page.getByRole("tab", { name: "Attendees" }).click();
    await audit(page, "attendees", page.getByRole("tabpanel"));
    await page.getByRole("tab", { name: "Individual invites" }).click();
    await audit(page, "individual invitation", button(page, "Create individual invite"));
    await page.getByLabel("Allow signup without an account").filter({ visible: true }).check();
    await button(page, "Create individual invite").click();
    const invitation = await page.getByLabel("Individual invitation link").inputValue();
    await audit(page, "invitation ready", page.getByLabel("Individual invitation link"));
    const guest = await browser.newPage({ baseURL });
    await guest.goto(invitation);
    await audit(guest, "guest invitation", button(guest, "Continue as guest"));
    await guest.getByLabel("Name shown to event managers").fill("Sample guest");
    await button(guest, "Continue as guest").click();
    await audit(guest, "guest return link", button(guest, "Accept guest invitation"));
    await guest.getByLabel("I saved my private return link").check();
    await button(guest, "Accept guest invitation").click();
    const signup = (p: Page) => p.getByRole("button", { name: /^Sign up for Welcome team/ });
    await audit(guest, "guest schedule", signup(guest));
    await text(guest, "Import a calendar").click();
    await audit(guest, "guest calendar", guest.locator(".guest-calendar[open]"));
    await guest.close();

    await page.goto(event);
    await audit(page, "organizer coverage", page.locator(".coverage-slot"));
    await button(page, "Add dates").click();
    await button(page, "Add another date").click();
    await audit(page, "add dates", button(page, "Remove date 2"));
    await page.goto(event + "/edit");
    await audit(page, "edit event", button(page, "Edit details"));
    await button(page, "New job").click();
    await audit(page, "add job", page.getByLabel("Job name"));
    await button(page, "Cancel").click();
    await button(page, "Add shift for Welcome team").click();
    await audit(page, "add shift", page.getByLabel("Start (UTC)"));
    await page.goto("/events");
    await audit(page, "organizer events", page.locator(".event-card").first());
    await page.locator(".account-menu summary").click();
    await audit(page, "account menu", button(page, "Sign out"));
    await page.goto("/organizations");
    await audit(page, "members", button(page, "Create invitation"));

    await button(page, "Create invitation").click();
    const orgInvitation = await page.getByLabel("Invitation link").inputValue();
    await audit(page, "organization link", page.getByLabel("Invitation link"));
    await page.goto("/organizations");
    await button(page, "Event access").click();
    await button(page, "Manage access").first().click();
    await audit(page, "event access", button(page, "Grant event access"));
    await button(page, "Access history").click();
    await audit(page, "access history", heading(page, "Access history"));
    // Exercise the 700–800 px transition with a valid long display name.
    const member = await browser.newPage({ baseURL });
    await member.goto(orgInvitation);
    await button(member, "Create account").click();
    const longName = "Neighborhood Volunteer Coordinator for Community Food Distribution";
    const password = "synthetic-layout-password";
    await member.getByLabel("Display name").fill(longName);
    await member.getByLabel("Username", { exact: true }).fill("layout_member");
    await member.getByLabel("Password", { exact: true }).fill(password);
    await button(member, "Create account").click();
    await audit(member, "save recovery key", member.getByLabel("I saved my recovery key"));
    await member.getByLabel("I saved my recovery key").check();
    await button(member, "Continue to sign in").click();
    await member.getByLabel("Username", { exact: true }).fill("layout_member");
    await member.getByLabel("Password", { exact: true }).fill(password);
    await button(member, "Sign in").click();
    await audit(member, "organization invitation", button(member, "Accept invitation"));
    await button(member, "Accept invitation").click();
    await expect(heading(member, "Find your next shift")).toBeVisible();
    await member.close();
    await page.goto("/organizations");
    await audit(page, "long member name", text(page, longName));
    await text(page, "Edit permissions").first().click();
    await audit(page, "permissions", button(page, "Save permissions"));

    const volunteer = await browser.newPage({ baseURL });
    await login(volunteer, "volunteer");
    await audit(volunteer, "volunteer events", volunteer.locator(".event-card").first());
    await volunteer.goto(groupLink);
    await audit(volunteer, "event invitation", button(volunteer, "Accept event invitation"));
    await volunteer.goto(event);
    await audit(volunteer, "volunteer schedule", signup(volunteer));
    await signup(volunteer).click();
    await audit(volunteer, "registered schedule", button(volunteer, "Registered"));
    await volunteer.goto("/my-registrations");
    await audit(volunteer, "my shifts", volunteer.getByRole("button", { name: /^Cancel registration · / }));
    await text(volunteer, "Add to calendar").click();
    await audit(volunteer, "shift calendar", volunteer.getByRole("link", { name: "Google Calendar" }));
    await volunteer.close();
    await page.goto(event);
    await audit(page, "filled coverage", page.locator(".coverage-slot .shift-row").first());
    await button(page, "Add dates").click();
    await button(page, "Add another date").click();
    for (const [i, days] of [21, 28].entries()) {
      await page
        .getByLabel("Date " + (i + 1), { exact: true })
        .fill(new Date(Date.now() + days * 86400000).toISOString().slice(0, 10));
    }
    await button(page, "Add 2 dates").click();
    await expect(page.getByRole("status").filter({ hasText: "Added 2 hidden dates" })).toBeVisible();
    await page.goto("/");
    await page.getByRole("link", { name: "View dates · " + title }).click();
    const dates = page.getByRole("link", { name: "View event · " + title });
    await audit(page, "series dates", dates.last());
    await dates.last().click();
    await audit(page, "draft in series", page.getByRole("link", { name: /Previous day/ }));
  });

  test("audit_PublicDiscovery_RecordsEditorSearchAndDetail", async ({ page, browser, baseURL }) => {
    await login(page, "organizer");
    await page.goto("/events/new");
    await audit(page, "create event", page.getByLabel("Event title"));
    const title = "Community open day";
    await page.getByLabel("Event title").fill(title);
    await page
      .getByLabel("Date", { exact: true })
      .fill(new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10));
    await page.getByLabel("Visibility").selectOption("PUBLIC");
    await page.getByLabel("List this public event in discovery").check();
    await text(page, "Venue coordinates for nearby search").click();
    await audit(page, "coordinates", page.getByLabel("Venue latitude"));
    await page.getByLabel("Venue latitude").fill("33");
    await page.getByLabel("Venue longitude").fill("-96");
    await button(page, "Save event").click();
    await page.getByRole("link", { name: "View event" }).click();
    const publicPath = await page.getByRole("link", { name: "Public event link" }).getAttribute("href");
    const visitor = await browser.newPage({ baseURL });
    await visitor.goto("/");
    await audit(visitor, "public home", visitor.locator(".event-card").first());
    await visitor.goto("/discover");
    await visitor.getByLabel("Search near a location").check();
    await audit(visitor, "nearby search", visitor.getByLabel("Search latitude"));
    await visitor.goto(publicPath!);
    await audit(visitor, "public event", heading(visitor, title));
    await visitor.close();
  });
}

// Only the delivery acknowledgement is simulated. Rendering these forms
// never requires an external mailbox or a usable verification code.
if (email) {
  test("audit_EmailTransitions_ChecksFollowUpActions", async ({ page }) => {
    await page.route("**/graphql", async (route) => {
      const query = operation(route.request()).query;
      if (/mutation (RequestGuestCode|RequestEmailVerification)\b/.test(query)) {
        const key = query.includes("RequestGuestCode") ? "requestGuestCode" : "requestEmailVerification";
        await route.fulfill({ json: { data: { [key]: true } } });
      } else {
        await route.continue();
      }
    });
    async function sendCode(state: string) {
      await page.getByLabel("Email address", { exact: true }).fill("review@example.test");
      await button(page, "Send verification code").click();
      await audit(page, state, page.getByLabel("Verification code", { exact: true }));
    }
    await page.goto("/discover");
    await audit(page, "discovery disabled", heading(page, "Public discovery is disabled"));
    await page.goto("/guest");
    await sendCode("guest verification");
    await page.goto("/login");
    await button(page, "Create account").click();
    await sendCode("registration verification");
    await page.goto("/login#reset=example");
    await audit(page, "password reset", button(page, "Reset password"));
    await login(page, "organizer");
    await page.goto("/account");
    await button(page, "Add email").click();
    await sendCode("recovery verification");
    await page.goto("/login#reset=example");
    await audit(page, "signed-in reset", button(page, "Sign out and continue"));
  });
}

if (process.env.RALLYBORO_TEST_BILLING_MODE === "EVALUATION") {
  test("audit_EvaluationPricing_ExplainsFreePublicationOnlyToOrganizers", async ({ page, browser, baseURL }) => {
    await login(page, "organizer");
    await page.getByRole("link", { name: "Pricing", exact: true }).click();
    await audit(page, "planned prices", text(page, "Quarterly · 92-day pass"));
    for (const amount of ["$1.00", "$4.75", "$9.00", "$20.00", "$4.99", "$13.99", "$39.99"]) {
      await expect(text(page, amount)).toBeVisible();
    }
    for (const extra of ["5.3", "11.1", "25"]) {
      await expect(text(page, extra + "% more credits per dollar")).toBeVisible();
    }
    await expect(page.locator(".billing-options button")).toHaveCount(0);
    await page.goto("/events/new");
    await audit(page, "evaluation notice", text(page, "Free during evaluation"));
    await expect(page.locator(".evaluation-notice")).toContainText("$1.00 for one event");
    await page.getByLabel("Event title").fill("Free publication");
    await page
      .getByLabel("Date", { exact: true })
      .fill(new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10));
    await button(page, "Save event").click();
    await expect(button(page, "Open signups")).toBeVisible();
    await expect(text(page, "Free during evaluation")).toBeVisible();
    page.once("dialog", (dialog) => dialog.accept());
    await button(page, "Open signups").click();
    await expect(button(page, "Open signups")).toHaveCount(0);
    await expect(text(page, "Free during evaluation")).toHaveCount(0);
    const volunteer = await browser.newPage({ baseURL });
    await login(volunteer, "volunteer");
    await expect(volunteer.getByRole("link", { name: "Pricing", exact: true })).toHaveCount(0);
    await volunteer.goto("/organizations/pricing");
    await expect(heading(volunteer, "Page not found")).toBeVisible();
    await volunteer.close();
  });
}

if (process.env.RALLYBORO_PERSONAL_HOSTING_ENABLED === "true") {
  test("audit_PersonalWorkspace_CreatesClosedDraftWithoutOrganizationControls", async ({ page }) => {
    await login(page, "volunteer");
    await page.getByLabel("Switch workspace").selectOption({ label: "Personal" });
    await button(page, "Switch").click();
    await audit(page, "personal events", heading(page, "My events"));
    await expect(page.getByRole("link", { name: "Manage organization" })).toHaveCount(0);
    await page.getByRole("link", { name: "Create event" }).click();
    await expect(page.getByText(/Hosting as/)).toBeVisible();
    await expect(page.getByLabel("Visibility")).toHaveCount(0);
    await page.getByLabel("Event title").fill("Personal potluck");
    await page
      .getByLabel("Date", { exact: true })
      .fill(new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10));
    await button(page, "Save event").click();
    await expect(heading(page, "Edit event")).toBeVisible();
    await expect(button(page, "Open signups")).toBeVisible();
  });
}

if (process.env.RALLYBORO_PERSONAL_HOSTING_ENABLED === "true" && !email) {
  test("audit_PersonalCheckout_ReturnsToPersonalHistory", async ({ page }) => {
    await login(page, "organizer");
    const billing = page.getByRole("link", { name: "Billing", exact: true });
    await billing.click();
    await expect(page.getByRole("heading", { name: /Purchasing for Organization/ })).toBeVisible();
    await page.getByLabel("Switch workspace").selectOption({ label: "Personal" });
    await button(page, "Switch").click();
    await expect(heading(page, "My events")).toBeVisible();
    await billing.click();
    await expect(page.getByRole("heading", { name: /Purchasing for Personal/ })).toBeVisible();
    await page.getByRole("button", { name: /10 event credits/ }).click();
    await audit(page, "personal checkout", text(page, "New credit balance · 10"));
    const origin = new URL(page.url()).origin;
    await page.route("https://checkout.invalid/**", async (route) => {
      const target = new URL(route.request().url());
      await route.fulfill({ status: 302, headers: { location: origin + target.pathname + target.search } });
    });
    await button(page, "Pay with card").click();
    await expect(page.getByRole("status").filter({ hasText: "Payment not confirmed yet" })).toBeVisible();
    await expect(page.getByLabel("Switch workspace")).toHaveValue("personal");
  });
}

if (
  process.env.RALLYBORO_TEST_BILLING_MODE === "EVALUATION" &&
  process.env.RALLYBORO_PERSONAL_HOSTING_ENABLED === "true"
) {
  test("audit_PersonalTransfer_ReviewsAndMovesWholeEvent", async ({ page }) => {
    await login(page, "organizer");
    const switcher = page.getByLabel("Switch workspace");
    const destination = await switcher.inputValue();
    await switcher.selectOption({ label: "Personal" });
    await button(page, "Switch").click();
    await expect(heading(page, "My events")).toBeVisible();
    await page.getByRole("link", { name: "Create event" }).click();
    await page.getByLabel("Event title").fill("Gathering to move");
    await page
      .getByLabel("Date", { exact: true })
      .fill(new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10));
    await button(page, "Save event").click();
    await expect(heading(page, "Edit event")).toBeVisible();
    await page.getByRole("link", { name: "View event", exact: true }).first().click();
    await button(page, "Move to organization").click();
    const path = new URL(page.url()).pathname;
    await page.getByLabel("Destination organization").selectOption(destination);
    await button(page, "Review transfer").click();
    await expect(page.locator("dialog:modal")).toContainText("Confirm transfer");
    await audit(page, "personal transfer", button(page, "Confirm transfer"));
    await button(page, "Confirm transfer").click();
    await expect(switcher).toHaveValue(destination);
    await expect(button(page, "Move to organization")).toHaveCount(0);
    await expect(heading(page, "Gathering to move")).toBeVisible();
    expect(new URL(page.url()).pathname).toBe(path);
  });
}

if (process.env.RALLYBORO_RSVPS_ENABLED === "true") {
  test("audit_RsvpOnlyEvent_RecordsPartyAndShowsOrganizerHeadcount", async ({ page }) => {
    await login(page, "organizer");
    await page.goto("/events/new");
    await page.getByLabel("Event title").fill("Community potluck");
    await page
      .getByLabel("Date", { exact: true })
      .fill(new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10));
    await page.getByLabel("Collect RSVPs").check();
    await page.getByLabel("Allow additional guests").check();
    await page.getByLabel("Attendance limit").fill("8");
    await button(page, "Save event").click();
    await expect(button(page, "Open signups")).toBeVisible();
    page.once("dialog", (dialog) => dialog.accept());
    await button(page, "Open signups").click();
    await expect(button(page, "Open signups")).toHaveCount(0);
    await page.getByRole("link", { name: "View event", exact: true }).first().click();
    await page.getByLabel("Will you attend?").selectOption("ATTENDING");
    await page.getByLabel("Additional guests").fill("2");
    await button(page, "Save RSVP").click();
    await expect(text(page, "3 attending")).toBeVisible();
    await page.getByText("Manage responses (1)").click();
    await audit(page, "attendance roster", text(page, "3 attending"));
    await button(page, "Remove RSVP for this date").click();
    await expect(text(page, "0 attending")).toBeVisible();
  });
}
