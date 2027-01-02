import { checkAccessibility } from "./accessibility";
import { operation } from "./graphql";
import { test, expect, type Page } from "@playwright/test";
import type {
  AssignMutation,
  SaveShiftMutation,
  EventsQueryVariables,
  OrganizationEventsQueryVariables,
} from "../src/generated";
import { credentials, pilotUsername } from "./guest-event";
async function login(page: Page, user: string) {
  await page.goto("/login");
  await page.getByLabel("Username").fill(pilotUsername(user));
  await page.getByLabel("Password", { exact: true }).fill(credentials[user]);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(
    page.getByRole("heading", {
      name: user === "organizer" ? "Your events" : "Find your next shift",
      exact: true,
    }),
  ).toBeVisible();
}
test("organizer creates staffing; volunteer signs up and cancels; coverage persists", async ({ browser }, info) => {
  const organizer = await browser.newContext({
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  });
  const volunteer = await browser.newContext({
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  });
  const page = await organizer.newPage();
  const second = await volunteer.newPage();
  const date = new Date(Date.now() + (14 + info.repeatEachIndex) * 86400000).toISOString().slice(0, 10);
  const title = `Community supper (${info.project.name} test ${info.repeatEachIndex})`;
  await login(page, "organizer");
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill(title);
  await page.getByLabel("Description", { exact: true }).fill("Synthetic browser-test event.");
  await page.getByLabel("Date", { exact: true }).fill(date);
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await page.getByLabel("Location", { exact: true }).fill("Community hall");
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Edit event", exact: true })).toBeVisible();
  for (const [name, start, end] of [
    ["Welcome team", "09:00", "10:00"],
    ["Food service", "09:30", "10:30"],
  ]) {
    await page.getByRole("button", { name: "New job" }).click();
    const add = page.locator("form").filter({
      has: page.getByRole("button", { name: "Add job", exact: true }),
    });
    await add.getByLabel("Job name").fill(name);
    await add.getByRole("button", { name: "Add job", exact: true }).click();
    const panel = page.getByRole("region", { name, exact: true });
    await panel.getByRole("button", { name: "Add shift for " + name }).click();
    const form = panel.locator("form").filter({
      has: page.getByRole("button", { name: "Add shift", exact: true }),
    });
    await form.getByLabel("Start (UTC)").fill(date + "T" + start);
    await form.getByLabel("End (UTC)").fill(date + "T" + end);
    await form.getByLabel("Capacity").fill("2");
    // A new shift requires a mutation followed by a separate event reload.
    // Observe the write before asserting on the newly rendered edit form.
    const submit = form.getByRole("button", { name: "Add shift", exact: true });
    await submit.scrollIntoViewIfNeeded();
    const [response] = await Promise.all([
      page.waitForResponse(
        (response) =>
          new URL(response.url()).pathname === "/graphql" &&
          response.request().method() === "POST" &&
          /mutation SaveShift\b/.test(operation(response.request()).query),
        { timeout: 15000 },
      ),
      submit.click(),
    ]);
    expect(response.status()).toBe(200);
    const result = (await response.json()) as { data: SaveShiftMutation; errors?: unknown[] };
    expect(result.errors?.length ?? 0).toBe(0);
    expect(result.data.saveShift.id).toBeTruthy();
    await expect(page.getByRole("status")).toHaveText("Shift saved.", {
      timeout: 15000,
    });
    await panel.getByRole("button", { name: "Edit shift for " + name }).click();
    await expect(panel.getByLabel("Start (UTC)")).toHaveValue(date + "T" + start);
    await expect(panel.getByLabel("End (UTC)")).toHaveValue(date + "T" + end);
    await panel.getByRole("button", { name: "Cancel" }).click();
  }
  await page.reload();
  await expect(page.getByRole("heading", { name: "Welcome team", exact: true })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Food service", exact: true })).toBeVisible();

  // Confirm a second shift defaults to the preceding end time. Declining a duplicate leaves the draft open.
  await page.getByRole("button", { name: "Add shift for Welcome team" }).click();
  await expect(page.getByLabel("Start (UTC)")).toHaveValue(date + "T10:00");
  await page.getByLabel("Start (UTC)").fill(date + "T09:00");
  await page.getByLabel("End (UTC)").fill(date + "T10:00");
  page.once("dialog", (dialog) => dialog.dismiss());
  await page.getByRole("button", { name: "Add shift", exact: true }).click();
  await expect(page.getByLabel("Start (UTC)")).toBeEnabled();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Cancel", exact: true }).click();
  await expect(page.getByRole("button", { name: /Edit shift for Welcome team/ })).toHaveCount(1);

  await page.getByRole("button", { name: "New job" }).click();
  await page.getByLabel("Job name").fill("   ");
  await page.getByRole("button", { name: "Add job", exact: true }).click();
  await expect(page.getByRole("alert")).toHaveText("Enter a job name.");
  await expect(page.getByRole("alert")).toBeFocused();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Cancel", exact: true }).click();

  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Event title").fill("Unsaved draft");
  page.once("dialog", (dialog) => dialog.dismiss());
  await page.getByRole("button", { name: "Edit job Welcome team" }).click();
  await expect(page.getByLabel("Event title")).toHaveValue("Unsaved draft");
  page.once("dialog", (dialog) => dialog.dismiss());
  await page.getByRole("link", { name: "View event" }).click();
  await expect(page.getByLabel("Event title")).toHaveValue("Unsaved draft");
  await page.getByLabel("Event title").fill(title);
  await page.getByLabel("Open volunteer signup").check();
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "Event saved." })).toBeVisible();
  await page.getByRole("link", { name: /View event/ }).click();
  await expect(page.getByRole("heading", { name: title, exact: true })).toBeVisible();
  const eventUrl = page.url();
  await login(second, "volunteer");
  const firstCard = second.locator(".event-card").first();
  await expect(firstCard.getByRole("link", { name: /^View (event|dates) ·/ })).toBeInViewport();
  const actionBounds = await firstCard.getByRole("link", { name: /^View (event|dates) ·/ }).boundingBox();
  expect(actionBounds!.y + actionBounds!.height).toBeLessThanOrEqual(info.project.use.viewport!.height);
  await second.locator(".account-menu summary").click();
  await expect(second.getByRole("link", { name: "API keys & integrations" })).toBeVisible();
  await expect(second.getByRole("button", { name: "Sign out" })).toBeVisible();
  await second.locator(".account-menu summary").click();
  await expect(second.getByRole("link", { name: "API keys & integrations" })).toBeHidden();
  await second.goto(eventUrl);
  const attempts: string[] = [];
  await second.route("**/graphql", async (route) => {
    const body = operation<{ requestId: string }>(route.request());
    if (body.query.includes("mutation Signup")) {
      attempts.push(body.variables.requestId);
      if (attempts.length === 1) {
        return route.abort();
      }
    }
    return route.continue();
  });
  await second
    .getByRole("button", { name: /^Sign up for / })
    .first()
    .click();
  await expect(second.getByRole("alert")).toBeVisible();
  await second
    .getByRole("button", { name: /^Sign up for / })
    .first()
    .click();
  await expect(second.getByRole("status").filter({ hasText: "You’re confirmed" })).toBeVisible();
  expect(attempts).toHaveLength(2);
  expect(attempts[1]).toBe(attempts[0]);
  await second.unroute("**/graphql");
  await expect(second.getByRole("button", { name: "Registered", exact: true })).toBeDisabled();
  await expect(second.getByRole("button", { name: "Time conflict", exact: true })).toBeDisabled();
  await expect(second.locator(".signup-guidance").filter({ hasText: "You already have a shift" })).toContainText(
    "View My registrations",
  );
  // Returning to the tab refreshes availability without a manual reload.
  await page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));
  await expect(page.locator(".coverage .shift-row")).toHaveCount(1);
  await page.locator(".coverage .shared-contact summary").click();
  await expect(page.locator(".coverage .contact-details")).toContainText("No contact details shared");

  await expect(second.getByRole("button", { name: "Print event" })).toHaveCount(0);
  await page.getByRole("button", { name: "Print event" }).click();
  const printOptions = page.getByRole("dialog", { name: "Print event" });
  await expect(printOptions.getByLabel("Roster scope")).toHaveValue("all");
  await expect(printOptions.getByLabel("Supply checklist")).toHaveCount(0);
  await expect(page.locator(".event-print")).toContainText(/Welcome team.*Food service/s);
  await printOptions.getByRole("button", { name: "Close" }).click();

  // A held place protects capacity while still allowing a schedule change.
  await page.getByRole("link", { name: "Edit event", exact: true }).click();
  const liveJob = page.locator(".editor-job").filter({ hasText: "1 of 2 filled" });
  await expect(liveJob.getByRole("button", { name: /^Edit job/ })).toHaveCount(0);
  await liveJob.getByRole("button", { name: /^Edit shift for/ }).click();
  const bookedForm = page.locator(".editor-slot form");
  await expect(bookedForm.getByLabel("Start (UTC)")).toBeEditable();
  await expect(bookedForm.getByLabel("Capacity")).toHaveAttribute("min", "1");
  await expect(bookedForm.getByRole("button", { name: "Delete shift" })).toHaveCount(0);
  await bookedForm.getByRole("button", { name: "Cancel" }).click();
  await liveJob.getByRole("button", { name: /^Add shift for/ }).click();
  await liveJob.getByRole("button", { name: "Add shift", exact: true }).click();
  await expect(liveJob.locator(".editor-slot")).toHaveCount(2);
  await liveJob
    .getByRole("button", { name: /^Edit shift for/ })
    .last()
    .click();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Delete shift" }).click();
  await expect(liveJob.locator(".editor-slot")).toHaveCount(1);

  await page.getByRole("button", { name: "New job" }).click();
  await page.getByLabel("Job name").fill("Cleanup");
  await page.getByRole("button", { name: "Add job", exact: true }).click();
  await page.getByRole("button", { name: "Add shift for Cleanup" }).click();
  await page.getByRole("button", { name: "Add shift", exact: true }).click();
  await expect(page.getByRole("button", { name: /Edit shift for Cleanup/ })).toBeVisible();
  await page.getByRole("button", { name: "Edit job Cleanup" }).click();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Delete job" }).click();
  await expect(page.getByRole("heading", { name: "Cleanup" })).toHaveCount(0);
  await page.getByRole("link", { name: "View event" }).click();
  await expect(page.locator(".coverage .shift-row")).toHaveCount(1);
  await second.getByRole("link", { name: /^My (registrations|shifts)$/ }).click();
  const card = second.locator(".registration-card").filter({ hasText: title });
  await expect(card).toContainText("Confirmed");
  const download = second.waitForEvent("download");
  await card.getByText("Add to calendar", { exact: true }).click();
  await card.getByRole("button", { name: "Download shift (.ics)" }).click();
  expect((await download).suggestedFilename()).toBe("rallyboro-shift.ics");
  await second.getByText("Calendar export & subscription").click();
  await second.getByRole("button", { name: "Create private link" }).click();
  const url = await second.getByLabel("Private calendar link").inputValue();
  const feed = await second.request.get(url);
  expect(feed.status()).toBe(200);
  expect((await feed.text()).replaceAll("\r\n ", "")).toContain(title);
  second.once("dialog", (dialog) => dialog.accept());
  await second.getByRole("button", { name: "Revoke link" }).click();
  await expect(second.getByText(/Calendar link revoked/)).toBeVisible();
  expect((await second.request.get(url)).status()).toBe(404);
  second.once("dialog", (dialog) => dialog.accept());
  await card.getByRole("button", { name: "Cancel registration" }).click();
  await expect(second.getByRole("status").filter({ hasText: "Cancelled" })).toBeVisible();
  await expect(card).toHaveCount(0);
  await expect(second.getByRole("button", { name: "History" })).toHaveCount(0);
  await page.getByRole("button", { name: "Refresh availability" }).click();
  await expect(page.locator(".coverage")).toContainText("No confirmed assignments yet.");
  await expect(page.locator(".stats")).toContainText("0/4");
  await expect(page.getByRole("heading", { name: title, exact: true })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await second.goto(eventUrl);
  await expect(second.getByRole("button", { name: /^Sign up for / })).toHaveCount(2);
  // The assignment commits, its response is lost, and the volunteer cancels before retry.
  const assignments: string[] = [];
  await page.route("**/graphql", async (route) => {
    const body = operation<{ requestId: string }>(route.request());
    if (body.query.includes("mutation Assign(")) {
      assignments.push(body.variables.requestId);
      if (assignments.length === 1) {
        const response = await route.fetch();
        expect(((await response.json()) as { data: AssignMutation }).data.assignVolunteer.status).toBe("CONFIRMED");
        return route.abort();
      }
    }
    return route.continue();
  });
  const form = page.locator(".assign-form");
  const volunteerOption = form.locator("select[name=person] option").filter({ hasText: "Synthetic volunteer" });
  await form.locator("select[name=person]").selectOption(await volunteerOption.getAttribute("value"));
  await form.locator("select[name=shift]").selectOption({ index: 1 });
  const assign = form.getByRole("button", { name: "Assign volunteer" });
  await assign.click();
  await expect(page.locator(".coverage").getByRole("alert")).toBeVisible();
  await second.getByRole("link", { name: /^My (registrations|shifts)$/ }).click();
  second.once("dialog", (dialog) => dialog.accept());
  await card.getByRole("button", { name: "Cancel registration" }).click();
  await expect(second.getByRole("status").filter({ hasText: "Cancelled" })).toBeVisible();
  await expect(card).toHaveCount(0);
  await assign.click();
  await expect(page.getByRole("alert")).toContainText("earlier assignment was cancelled");
  expect(assignments).toHaveLength(2);
  expect(assignments[1]).toBe(assignments[0]);
  await expect(page.locator(".stats")).toContainText("0/4");
  await page.unroute("**/graphql");
  let failEventOnce = true;
  await second.route("**/graphql", async (route) => {
    const body = operation<{ requestId: string }>(route.request());
    if (failEventOnce && /query Event\b/.test(body.query ?? "")) {
      failEventOnce = false;
      await route.fulfill({
        status: 503,
        contentType: "application/json",
        body: "{}",
      });
    } else {
      await route.continue();
    }
  });
  await second.goto(eventUrl);
  await expect(second.getByRole("button", { name: "Try again" })).toBeVisible();
  await expect(second.getByRole("link", { name: "Back to Events" })).toBeVisible();
  await second.getByRole("button", { name: "Try again" }).click();
  await expect(second.getByRole("heading", { name: title, exact: true })).toBeVisible();
  // An uninvolved volunteer must get a safe way back from a hidden deep link.
  await page.getByRole("link", { name: "Edit event", exact: true }).click();
  await page.getByRole("button", { name: "Edit details" }).click();
  await expect(page.getByLabel("Visibility").locator('option[value="HIDDEN"]')).toHaveCount(0);
  await page.getByRole("button", { name: "Cancel", exact: true }).click();
  await page.goto("/events/new");
  await page.getByLabel("Event title").fill("Unpublished draft");
  await page.getByLabel("Date", { exact: true }).fill(date);
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Edit event", exact: true })).toBeVisible();
  const draftUrl = page.url().replace(/\/edit$/, "");
  const helperContext = await browser.newContext({
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  });
  const helper = await helperContext.newPage();
  await login(helper, "helper");
  await helper.goto(draftUrl);
  await expect(helper.getByRole("alert")).toHaveText("This event is unavailable to your account.");
  await expect(helper.getByRole("button", { name: "Try again" })).toHaveCount(0);
  await expect(helper.getByRole("heading", { name: "Unpublished draft", exact: true })).toHaveCount(0);
  await helper.getByRole("link", { name: "Back to Events" }).click();
  await expect(helper.getByRole("heading", { name: "Find your next shift" })).toBeVisible();
  await helperContext.close();
  if (process.env.RALLYBORO_QA_SCREENSHOTS) {
    await page.screenshot({
      path: `../tmp/pilot-${info.project.name}.png`,
      fullPage: true,
    });
  }
  await organizer.close();
  await volunteer.close();
});

test("grantEventAccess_ChangedEventPage_ClearsGrantAndInvitationTargets", async ({ page }) => {
  await login(page, "organizer");
  await page.route("**/graphql", async (route) => {
    const { query, variables } = operation<OrganizationEventsQueryVariables>(route.request());
    if (query.includes("OrganizationEvents")) {
      const items = Array.from({ length: variables.offset ? 1 : 25 }, (_, i) => ({
        id: "event" + (i + variables.offset),
        title: "Event " + (i + variables.offset),
        eventDate: "2030-03-01",
        managers: ["Test organizer"],
      }));
      return route.fulfill({
        json: {
          data: { events: { total: 26, items, allEvents: ["Test owner"] } },
        },
      });
    }
    if (query.includes("EventManagers")) {
      return route.fulfill({ json: { data: { eventManagers: [] } } });
    }
    return route.continue();
  });
  await page.getByRole("link", { name: "Manage organization", exact: true }).click();
  await page.getByRole("button", { name: "Event access", exact: true }).click();
  await expect(page.getByText("Individual grants · Test organizer")).toHaveCount(25);
  await page.goBack();
  await expect(page.getByRole("button", { name: "Members & invitations" })).toHaveAttribute("aria-pressed", "true");
  await page.goForward();
  await expect(page.getByRole("button", { name: "Event access", exact: true })).toHaveAttribute("aria-pressed", "true");
  await page.getByRole("button", { name: "Manage access" }).first().click();
  await expect(page.getByRole("button", { name: "Grant event access" })).toBeVisible();
  await page.getByRole("button", { name: "Next events" }).click();
  await expect(page.getByRole("button", { name: "Grant event access" })).toHaveCount(0);
  await page.getByRole("button", { name: "Members & invitations" }).click();
  const picker = page.locator("select").filter({ hasText: "Choose an event" });
  await page.getByLabel("Invitation permissions").selectOption("event");
  await picker.selectOption("event1");
  const invite = page.getByRole("button", {
    name: "Create invitation",
    exact: true,
  });
  await expect(invite).toBeEnabled();
  await page.getByRole("button", { name: "Next events" }).click();
  await expect(picker.locator("option")).toHaveCount(2);
  await expect(picker).toHaveValue("");
  await expect(page.getByRole("button", { name: "Grant event access" })).toHaveCount(0);
  await expect(invite).toBeDisabled();
  await picker.selectOption("event25");
  await expect(invite).toBeEnabled();
  await page.getByRole("button", { name: "Previous events" }).click();
  await expect(invite).toBeDisabled();
});

test("browseEvents_EndedShiftAndLongVenue_PreservesPageAndFitsScreen", async ({ page }, info) => {
  const event = {
    id: "concert",
    title: "Spring concert and community volunteer recognition evening",
    organizationName: "RallyBoro Pilot",
    location: "https://example.org/maps/" + "a".repeat(110),
    eventDate: "2020-03-09",
    startsAt: "2020-03-09T19:00:00Z",
    endsAt: "2020-03-09T20:00:00Z",
    published: true,
    timezone: "America/Chicago",
    visibility: "PRIVATE",
    signupOpen: true,
    canParticipate: true,
    canManage: false,
    description: "Volunteer check-in at the main gate.",
    jobs: [
      {
        id: "gate",
        name: "Welcome table",
        shifts: [
          {
            id: "slot",
            jobId: "gate",
            startsAt: "2020-03-09T19:00:00Z",
            endsAt: "2020-03-09T20:00:00Z",
            capacity: 4,
            filled: 0,
            remaining: 4,
          },
        ],
      },
    ],
  };
  await page.route("**/graphql", async (route) => {
    const { query, variables } = operation<EventsQueryVariables>(route.request());
    if (query.includes("query Events(")) {
      const events = variables.past
        ? {
            total: 13,
            items:
              variables.offset === 12
                ? [event]
                : Array.from({ length: 12 }, (_, i) => ({
                    ...event,
                    id: String(i),
                    title: "Older event " + i,
                  })),
          }
        : { total: 0, items: [] };
      return route.fulfill({ json: { data: { events } } });
    }
    if (query.includes("query Supplies(")) {
      return route.fulfill({ json: { data: { supplies: [] } } });
    }
    if (query.includes("query Event(")) {
      return route.fulfill({
        json: { data: { event, seriesDates: [], signupGuidance: [] } },
      });
    }
    return route.continue();
  });
  await login(page, "volunteer");
  await page.getByRole("button", { name: "Past", exact: true }).click();
  await page.getByRole("button", { name: "Next", exact: true }).click();
  const link = page.getByRole("link", { name: /View event · Spring concert/ });
  await expect(link).toBeVisible();
  const fits = () => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth);
  expect(await fits()).toBe(true);
  await link.click();
  await expect(page.getByRole("button", { name: "Ended" })).toBeDisabled();
  await expect(page.getByRole("button", { name: /Sign up/ })).toHaveCount(0);
  await expect(page.getByText("Signup open")).toHaveCount(0);
  await expect(page.getByRole("heading", { level: 1 })).toBeFocused();
  expect(await fits()).toBe(true);
  await page.getByRole("link", { name: "Back to Events" }).click();
  await expect(link).toBeVisible();
  await expect(page.getByText("Page 2")).toBeVisible();
  await page.goBack();
  await expect(page.getByText("Page 1", { exact: true })).toBeVisible();
  await page.goForward();
  await expect(link).toBeVisible();
  if (info.project.name === "mobile") {
    await page.setViewportSize({ width: 320, height: 640 });
    expect(await fits()).toBe(true);
    await page.setViewportSize({ width: 844, height: 390 });
    await page.locator(".account-menu summary").click();
    const logout = page.getByRole("button", { name: "Sign out" });
    await logout.scrollIntoViewIfNeeded();
    await expect(logout).toBeInViewport({ ratio: 1 });
    await logout.click();
    await expect(page.getByRole("heading", { name: /^(Sign in|Browse public events)$/ })).toBeVisible();
  }
});

test("commitSupply_OvernightEventWithoutShifts_AllowsCommitAndWithdrawal", async ({ page, browser }, info) => {
  await login(page, "organizer");
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill("Night supplies " + info.project.name);
  await page.getByLabel("Date", { exact: true }).fill(new Date(Date.now() + 28 * 86400000).toISOString().slice(0, 10));
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await expect(page.getByLabel("Event start")).toHaveValue("00:00");
  await page.getByLabel("Event start").fill("18:00");
  await page.getByLabel("Event end").fill("03:00");
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await page.getByRole("link", { name: /View event/ }).click();
  await page.getByRole("button", { name: "Request supplies" }).click();
  await page.getByLabel("Item", { exact: true }).fill("Chairs");
  await page.getByLabel("Item type").selectOption("durable");
  await page.getByLabel("Quantity needed").fill("5");
  await page.getByRole("button", { name: "Save request" }).click();
  await expect(page.getByText("0 of 5 committed · 5 needed")).toBeVisible();
  await page.getByRole("button", { name: "Open signups" }).click();
  await expect(page.getByRole("button", { name: "Provide supplies" })).toBeVisible();
  const volunteer = await browser.newPage({
    viewport: info.project.use.viewport,
  });
  try {
    await login(volunteer, "volunteer");
    await volunteer.goto(page.url());
    const provide = volunteer.getByRole("button", { name: "Provide supplies · Chairs" });
    const quantity = volunteer.getByLabel("My total per selected date");
    await provide.press("Enter");
    await expect(quantity).toBeFocused();
    await volunteer.getByRole("button", { name: "Cancel", exact: true }).press("Enter");
    await expect(provide).toBeFocused();
    await provide.press("Enter");
    await expect(quantity).toBeFocused();
    await checkAccessibility(volunteer);
    await volunteer.getByLabel("My total per selected date").fill("3");
    await volunteer.keyboard.press("Tab");
    await expect(volunteer.getByRole("button", { name: "Confirm quantity" })).toBeFocused();
    await volunteer.keyboard.press("Enter");
    await expect(volunteer.getByRole("status").filter({ hasText: "Commitment saved." })).toBeFocused();
    await expect(volunteer.getByText("3 of 5 committed · 2 needed")).toBeVisible();
    await expect(volunteer.getByText(/Contributors \(/)).toHaveCount(0);
    await page.reload();
    await page.getByRole("button", { name: "Print event" }).click();
    const printOptions = page.getByRole("dialog", { name: "Print event" });
    await expect(printOptions.getByLabel("Supply checklist")).toBeChecked();
    await expect(page.locator(".event-print")).toContainText("5 requested · 3 committed · 2 outstanding");
    await expect(page.locator(".event-print")).toContainText("Returned");
    await page.keyboard.press("Escape");
    await expect(page.getByRole("button", { name: "Print event" })).toBeFocused();
    await page.getByRole("button", { name: "Reduce quantity" }).click();
    const reduction = page.getByRole("dialog", { name: "Reduce quantity" });
    await reduction.getByRole("spinbutton").last().fill("2");
    await reduction.getByRole("button", { name: "Review changes" }).click();
    await expect(reduction).toContainText("3 → 2");
    await reduction.getByRole("button", { name: "Confirm changes" }).click();
    await expect(page.getByText("2 of 2 committed · 0 needed")).toBeVisible();
    await volunteer.reload();
    await volunteer.getByRole("button", { name: "Manage commitment" }).click();
    await volunteer.getByRole("combobox", { name: "Action", exact: true }).selectOption("withdraw");
    await volunteer.getByRole("button", { name: "Confirm withdrawal" }).press("Enter");
    await expect(volunteer.getByRole("status").filter({ hasText: "Commitment withdrawn." })).toBeFocused();
    await expect(volunteer.getByText("0 of 2 committed · 2 needed")).toBeVisible();
  } finally {
    await volunteer.close();
  }
});

test("series templates preserve optional job and shift questions without bookings", async ({ page }, info) => {
  await login(page, "organizer");
  const title = "Training " + info.project.name;
  // All viewports share the same organizer and overlap protection.
  const projectIndex = info.config.projects.findIndex((p) => p.name === info.project.name);
  const base = Date.now() + projectIndex * 86400000;
  const day = (n: number) => new Date(base + n * 86400000).toISOString().slice(0, 10);
  const button = (name: string) => page.getByRole("button", { name, exact: true });
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill(title);
  await page.getByLabel("Date", { exact: true }).fill(day(40));
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  await button("Save event").click();
  await button("New job").click();
  await page.getByLabel("Job name").fill("Setup");
  await button("Add a question").click();
  await page.getByLabel("Question text").fill("Trained before?");
  await page.getByLabel("Answer format").selectOption("YES_NO");
  await button("Add job").click();
  await button("Add shift for Setup").click();
  await page.getByLabel("Start (UTC)").fill(day(40) + "T09:00");
  await page.getByLabel("End (UTC)").fill(day(40) + "T10:00");
  await button("Add a question").click();
  await page.getByLabel("Question text").fill("Equipment preference");
  await button("Add shift").click();
  await expect(page.getByText("Shift saved.", { exact: true })).toBeVisible();
  await page.getByRole("link", { name: "View event" }).click();
  await button("Open signups").click();
  await page.getByRole("button", { name: /Sign me up for Setup/ }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Trained before?").selectOption("No");
  await dialog.getByLabel("Equipment preference").fill("Blue cart");
  await button("Confirm signup").click();
  await page.getByText("Signup answers", { exact: true }).click();
  await expect(page.getByText("Blue cart", { exact: false })).toBeVisible();
  await button("Add dates").click();
  await page.getByLabel("Date 1", { exact: true }).fill(day(47));
  await button("Add date").click();
  await expect(page.getByText(/Added 1 hidden date/)).toBeVisible();
  await button("Save as template").click();
  await dialog.getByLabel("Include").selectOption("series");
  await button("Save template").click();
  await expect(dialog.getByRole("status")).toHaveText("Template saved.");
  await button("Close").click();
  await page.goto("/events");
  await button("Event templates").click();
  await dialog.getByRole("combobox").selectOption({ label: title + " (2 dates)" });
  await dialog.getByLabel("First date").fill(day(60));
  await expect(dialog.getByRole("checkbox")).toHaveCount(2);
  await dialog.getByRole("checkbox").first().uncheck();
  await button("Create 1 draft").click();
  await expect(page.getByRole("heading", { name: "Edit event", exact: true })).toBeVisible();
  await button("Edit details").click();
  await expect(page.getByLabel("Date", { exact: true })).toHaveValue(day(67));
  await expect(page.getByLabel("Visibility")).toHaveValue("HIDDEN");
  await button("Cancel").click();
  await button("Edit job Setup").click();
  await expect(page.getByLabel("Question text")).toHaveValue("Trained before?");
});

test("system administration limits organization reviews to configured accounts", async ({ page }) => {
  await login(page, "helper");
  await page.locator(".account-menu summary").click();
  await page.getByRole("link", { name: "System administration" }).click();
  await page.reload();
  await page.getByLabel("Organization name or ID").fill("RallyBoro Pilot " + test.info().project.name);
  await page.getByRole("button", { name: "Search organizations" }).click();
  await page.getByRole("button", { name: /^Review RallyBoro Pilot/ }).click();
  await expect(page.getByRole("heading", { name: "Recent administrator activity" })).toBeVisible();
  await expect(page.getByText("Organization reviewed", { exact: true }).first()).toBeVisible();
  await expect(page.getByText(/^You · /).first()).toBeVisible();
  const credits = page.getByText(/^Event credits · \d+$/);
  const initial = Number((await credits.innerText()).split("·")[1]);
  const history = page
    .locator("section.panel")
    .filter({ has: page.getByRole("heading", { name: "Organization billing" }) })
    .locator(".shift-row");
  const beforeGrants = await history.allTextContents();
  await page.getByText("Grant credits or pass days", { exact: true }).click();
  for (const [kind, unit] of [
    ["EVENT_CREDITS", "event credits"],
    ["PASS", "pass days"],
  ]) {
    await page.getByLabel("Grant type").selectOption(kind);
    await page.getByLabel("Number of " + unit).fill("3");
    const reason = "Community pilot " + unit + " " + test.info().project.name;
    await page.getByLabel("Reason for grant").fill(reason);
    page.once("dialog", (dialog) => dialog.accept());
    await page.getByRole("button", { name: "Grant " + unit, exact: true }).click();
    await expect(page.getByText(reason, { exact: true })).toBeVisible();
    if (kind === "EVENT_CREDITS") {
      await expect(credits).toHaveText("Event credits · " + (initial + 3));
    } else {
      await expect(page.getByText(/Pass expiration ·/)).toBeVisible();
    }
  }
  await expect(history).toHaveText(beforeGrants);
  if (!beforeGrants.length) {
    await expect(page.getByText("No purchases recorded.")).toBeVisible();
  }
  await page.getByRole("button", { name: "Back to results" }).click();
  await page.locator(".account-menu summary").click();
  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByLabel("Username")).toBeVisible();
  await login(page, "organizer");
  await page.locator(".account-menu summary").click();
  await expect(page.getByRole("link", { name: "System administration" })).toHaveCount(0);
  await page.goto("/system-administration");
  await expect(page.getByText("Page not found")).toBeVisible();
});

test("startCheckout_OrganizerReturnsAndChangesMethod_KeepsOnePendingPurchase", async ({ page }) => {
  await login(page, "organizer");
  await page.getByRole("link", { name: "Billing", exact: true }).click();
  await page.getByRole("button", { name: /32-day pass/ }).click();
  await expect(page.getByText(/Estimated pass expiration/)).toBeVisible();
  await page.getByRole("button", { name: "Back", exact: true }).click();
  await page.getByRole("button", { name: /10 event credits/ }).click();
  await expect(page.getByText(/New credit balance/)).toBeVisible();
  await expect(page.getByText(/Total · \$9.00 USD/)).toBeVisible();
  await expect(page.getByText(/Purchases are final/)).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  const origin = new URL(page.url()).origin;
  await page.route("https://checkout.invalid/**", async (route) => {
    const target = new URL(route.request().url());
    await route.fulfill({ status: 302, headers: { location: origin + target.pathname + target.search } });
  });
  await page.getByRole("button", { name: "Pay with card" }).click();
  await expect(page.getByRole("status").filter({ hasText: "Payment not confirmed yet" })).toBeVisible();
  const purchase = new URL(page.url()).searchParams.get("purchase");
  expect(purchase).toBeTruthy();
  await page.getByRole("button", { name: "Review pending purchase" }).first().click();
  const redirect = page.waitForRequest("https://checkout.invalid/**");
  await page.getByRole("button", { name: "Pay with PayPal" }).click();
  expect(new URL((await redirect).url()).searchParams.get("purchase")).toBe(purchase);
  await expect(page.getByRole("heading", { name: "Review purchase" })).toHaveCount(0);
  await expect(page.getByRole("status").filter({ hasText: "Payment not confirmed yet" })).toBeVisible();
  expect(new URL(page.url()).searchParams.get("purchase")).toBe(purchase);
});

test("saveEvent_OutsidePass_OnlyConfirmedPublicationSpendsOneCredit", async ({ page }) => {
  await login(page, "organizer");
  const billing = page.getByRole("link", { name: "Billing", exact: true });
  await billing.click();
  const balance = page.getByText(/^Event credits · \d+$/);
  const before = Number((await balance.innerText()).split("·")[1]);
  await page.getByRole("link", { name: "Events", exact: true }).first().click();
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill("Beyond the current pass");
  await page.getByLabel("Date", { exact: true }).fill(new Date(Date.now() + 730 * 86400000).toISOString().slice(0, 10));
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  const save = page.getByRole("button", { name: "Save event", exact: true });
  for (const accept of [false, true]) {
    const prompt = page.waitForEvent("dialog");
    const click = save.click();
    const dialog = await prompt;
    const question = dialog.message();
    if (accept) {
      await dialog.accept();
    } else {
      await dialog.dismiss();
    }
    await click;
    expect(question).toContain("Use one credit for this event?");
    if (!accept) {
      await expect(page.getByLabel("Event title")).toHaveValue("Beyond the current pass");
    }
  }
  await expect(page.getByRole("heading", { name: "Edit event", exact: true })).toBeVisible();
  await billing.click();
  await expect(balance).toHaveText("Event credits · " + (before - 1));
});

test("approval keeps the place open until a manager confirms the application", async ({ page, browser }, info) => {
  // All viewports share a volunteer whose confirmed shifts persist across runs.
  const projectIndex = info.config.projects.findIndex((project) => project.name === info.project.name);
  const days = 60 + projectIndex + info.repeatEachIndex * info.config.projects.length;
  const date = new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
  const title = "Shift review " + info.project.name;
  await login(page, "organizer");
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill(title);
  await page.getByLabel("Date", { exact: true }).fill(date);
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await page.getByRole("button", { name: "New job" }).click();
  await page.getByLabel("Job name").fill("Gate");
  await page.getByLabel("Require approval").selectOption("true");
  await page.getByLabel("Allow waitlist").selectOption("true");
  await page.getByRole("button", { name: "Add job", exact: true }).click();
  await page.getByRole("button", { name: "Add shift for Gate" }).click();
  await page.getByLabel("Start (UTC)", { exact: true }).fill(date + "T09:00");
  await page.getByLabel("End (UTC)", { exact: true }).fill(date + "T10:00");
  await page.getByLabel("Capacity").fill("1");
  await page.getByRole("button", { name: "Add shift", exact: true }).click();
  await expect(page.getByText("Shift saved.", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Open volunteer signup").check();
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(page.getByText("Event saved.", { exact: true })).toBeVisible();
  await page.getByRole("link", { name: /View event/ }).click();
  await expect(page.getByRole("heading", { name: title, exact: true })).toBeVisible();
  const second = await browser.newPage({ viewport: info.project.use.viewport });
  await login(second, "volunteer");
  await second.goto(page.url());
  await second.getByRole("button", { name: "Apply for shift" }).click();
  await expect(second.getByText(/Pending approval/)).toBeVisible();
  await page.reload();
  const slot = page.locator(".coverage-slot");
  await expect(slot).toContainText("0/1 filled");
  await slot.getByRole("button", { name: "Review requests" }).click();
  await slot.getByRole("button", { name: "Approve", exact: true }).click();
  await expect(slot).toContainText("1/1 filled");
  await second.reload();
  await expect(second.getByRole("button", { name: /Cancel my shift/ })).toBeVisible();
  await page.getByRole("link", { name: "Edit event", exact: true }).click();
  await page.getByRole("button", { name: /Edit shift for Gate/ }).click();
  await page.getByLabel("Start (UTC)", { exact: true }).fill(date + "T09:15");
  page.once("dialog", (dialog) => void dialog.accept());
  await page.getByRole("button", { name: "Save shift", exact: true }).click();
  await expect(page.getByText("Shift saved.", { exact: true })).toBeVisible();
  await page.getByRole("link", { name: /View event/ }).click();
  await expect(slot).toContainText("Awaiting reconfirmation");
  await expect(slot).toContainText("1/1 filled");
  await second.goto("/my-registrations");
  const responses = second.getByRole("region", { name: "Schedule responses" });
  await expect(responses).toContainText("09:15");
  await checkAccessibility(second);
  await responses.getByRole("button", { name: /^Reconfirm · .*Gate/ }).press("Enter");
  await expect(responses.getByRole("status")).toBeFocused();
  await expect(responses).toContainText("Reconfirmed");
  await page.reload();
  await expect(slot).toContainText("1/1 filled");
  await expect(slot).not.toContainText("Awaiting reconfirmation");
  await slot.getByRole("button", { name: "Reassign", exact: true }).click();
  const transfer = page.getByRole("dialog", { name: "Reassign" });
  await expect(transfer.locator("optgroup option").first()).toBeAttached();
  await transfer.getByRole("combobox").selectOption({ index: 1 });
  await transfer.getByRole("button", { name: "Review changes" }).click();
  await expect(transfer.getByRole("button", { name: "Confirm changes" })).toBeDisabled();
  await transfer.getByRole("button", { name: "Back" }).click();
  await transfer.getByRole("button", { name: "Close" }).click();
  await page.getByRole("button", { name: "Cancel event", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "Cancel event" });
  await expect(dialog).toContainText("1 confirmed");
  await dialog.getByLabel(/Reason/).fill("Weather closure");
  await dialog.getByRole("button", { name: "Confirm cancellation" }).click();
  await expect(page.locator(".schedule-path")).toContainText("Cancelled");
  await second.goto("/my-registrations");
  await expect(second.getByText(/Weather closure/).first()).toBeVisible();
  await second.close();
});

test("printEvent_CombinedSheets_FiltersOnlyRosterAndPrintsOnce", async ({ page }, info) => {
  await login(page, "organizer");
  const button = (name: string) => page.getByRole("button", { name, exact: true });
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill("Print check " + info.project.name);
  await page.getByLabel("Date", { exact: true }).fill(new Date(Date.now() + 90 * 86400000).toISOString().slice(0, 10));
  await button("Save event").click();
  await page.getByRole("link", { name: /View event/ }).click();
  const person = { name: "Sam", reference: "abc123", guest: true, awaiting: true };
  const shift = {
    capacity: 3,
    startsAt: "2030-01-02T23:00:00Z",
    endsAt: "2030-01-03T01:00:00Z",
    volunteers: [person, { ...person, name: "Alex", reference: "def456", guest: false, awaiting: false }],
  };
  await page.route("**/graphql", (route) => {
    if (!operation(route.request()).query.includes("query EventPrint")) {
      return route.continue();
    }
    return route.fulfill({
      json: {
        data: {
          eventPrint: {
            title: "Community supper",
            location: "Park",
            eventDate: "2030-01-02",
            timezone: "UTC",
            generatedAt: "2030-01-01T12:00:00Z",
            rsvps: [
              {
                userId: "attendee",
                name: "Taylor",
                reference: "ghi789",
                response: { version: "v1", answer: "ATTENDING", guests: 2, awaiting: true },
              },
            ],
            shifts: [
              { ...shift, id: "a", jobId: "x", job: "Welcome" },
              { ...shift, id: "b", jobId: "y", job: "Cleanup" },
              { ...shift, id: "c", jobId: "x", job: "Welcome", startsAt: "2030-01-02T21:00:00Z" },
            ],
            supplies: [
              {
                id: "d",
                name: "Water",
                durable: false,
                quantity: 10,
                contributions: [{ contributor: person, quantity: 6 }],
              },
            ],
          },
        },
      },
    });
  });
  await button("Print event").click();
  const dialog = page.getByRole("dialog", { name: "Print event" });
  const roster = dialog.getByLabel(/Volunteer roster/);
  const supplies = dialog.getByLabel("Supply checklist");
  const attendance = dialog.getByLabel("Attendance list");
  await expect(roster).toBeChecked();
  await expect(supplies).toBeChecked();
  await expect(attendance).not.toBeChecked();
  const sheets = page.locator(".event-print section");
  await expect(sheets).toHaveCount(2);
  await attendance.check();
  await expect(sheets).toHaveCount(3);
  await expect(sheets.nth(1)).toContainText("Taylor · ghi789");
  await expect(sheets.nth(1)).toContainText("Yes · Reconfirm");
  await expect(sheets.nth(1).locator("tbody td").nth(2)).toHaveText("3");
  await expect(sheets.first().locator("h3")).toHaveCount(2);
  await expect(sheets.first()).toContainText(/Welcome.*Cleanup.*Welcome/s);
  await expect(sheets.first()).toContainText(/Alex.*Sam · Guest.*Awaiting reconfirmation/s);
  await expect(sheets.last()).not.toContainText("Returned");
  await page.evaluate(() => {
    window.print = () => {
      document.body.dataset.calls = String(Number(document.body.dataset.calls ?? 0) + 1);
    };
  });
  await button("Preview and print").click();
  await expect(page.locator("body")).toHaveAttribute("data-calls", "1");
  await page.emulateMedia({ media: "print" });
  await expect(page.locator("#root")).toBeHidden();
  await expect(sheets.first()).toBeVisible();
  await expect(sheets.last()).toHaveCSS("break-before", "page");
  if (info.project.name === "desktop") {
    for (const format of ["A4", "Letter"]) {
      const pdf = await page.pdf({ format });
      expect(pdf.toString("latin1").match(/\/Type\s*\/Page\b/g)?.length).toBeGreaterThanOrEqual(3);
    }
  }
  await page.emulateMedia({ media: "screen" });
  for (const [value, expected] of [
    ["startsAt", 2],
    ["jobId", 2],
    ["id", 1],
  ] as const) {
    await dialog.getByLabel("Roster scope").selectOption(value);
    await expect(button("Preview and print")).toBeDisabled();
    const options = dialog.locator("fieldset input");
    await (value === "startsAt" ? options.last() : options.first()).check();
    await expect(sheets.first().locator("table")).toHaveCount(expected + 1);
    await expect(sheets.nth(1)).toContainText("Taylor · ghi789");
    await expect(sheets.last()).toContainText("Water");
  }
  await attendance.uncheck();
  await roster.uncheck();
  await expect(sheets).toHaveCount(1);
  await expect(sheets.first()).toContainText("Supply checklist");
  await supplies.uncheck();
  await expect(button("Preview and print")).toBeDisabled();
  await roster.check();
  await expect(sheets).toHaveCount(1);
  await expect(sheets.first()).not.toContainText("Water");
  await button("Close").click();
  await expect(sheets).toHaveCount(0);
});

test("pushSettings_ExplicitConsent_RegistersAndRevokesWithoutPromptingOnLoad", async ({ page }) => {
  await login(page, "volunteer");
  await page.goto("/account");
  await expect(page.getByRole("heading", { name: "Account", exact: true })).toBeVisible();
  await expect(page.getByRole("button", { name: "Enable notifications" })).toHaveCount(0);
  const manifest = await page.request.get("/manifest.webmanifest");
  expect(manifest.ok()).toBe(true);
  expect(await manifest.json()).toMatchObject({ display: "standalone", start_url: "/" });
  const script = await page.evaluate(async () => (await navigator.serviceWorker.ready).active?.scriptURL);
  expect(script).toContain("/push-worker.js");
  await page.addInitScript(() => {
    let active = false;
    const subscription = {
      endpoint: "https://fcm.googleapis.com/fcm/send/synthetic",
      unsubscribe: () => {
        active = false;
        return Promise.resolve(true);
      },
    };
    Object.defineProperty(Notification, "permission", { get: () => "default" });
    Object.defineProperty(Notification, "requestPermission", {
      value: () => {
        document.body.dataset.prompt = "requested";
        return Promise.resolve("granted");
      },
    });
    Object.defineProperty(PushManager.prototype, "getSubscription", {
      value: () => Promise.resolve(active ? subscription : null),
    });
    Object.defineProperty(PushManager.prototype, "subscribe", {
      value: () => {
        active = true;
        return Promise.resolve(subscription);
      },
    });
  });
  let subscribed = false;
  await page.route("**/graphql", (route) => {
    const { query } = operation(route.request());
    if (query.includes("query PushSettings")) {
      return route.fulfill({
        json: { data: { pushSettings: { publicKey: "BAAA", subscribed, devices: subscribed ? 1 : 0 } } },
      });
    }
    if (query.includes("mutation SubscribePush")) {
      subscribed = true;
      return route.fulfill({ json: { data: { subscribePush: true } } });
    }
    if (query.includes("mutation UnsubscribePush")) {
      subscribed = false;
      return route.fulfill({ json: { data: { unsubscribePush: true } } });
    }
    return route.continue();
  });
  await page.reload();
  const enable = page.getByRole("button", { name: "Enable notifications" });
  await expect(enable).toBeVisible();
  await expect(page.locator("body")).not.toHaveAttribute("data-prompt", "requested");
  await enable.click();
  await expect(page.locator("body")).toHaveAttribute("data-prompt", "requested");
  await expect(page.getByRole("button", { name: "Disable on this device" })).toBeVisible();
  await page.getByRole("button", { name: /Disable on all devices/ }).click();
  await expect(enable).toBeVisible();
  expect(subscribed).toBe(false);
});
