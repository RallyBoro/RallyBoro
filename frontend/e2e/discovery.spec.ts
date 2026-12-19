import { test, expect } from "@playwright/test";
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

test("public discovery filters by distance, opens anonymous details, and withdraws private events", async ({
  page,
  browser,
}, info) => {
  if (process.env.RALLYBORO_TEST_PUBLIC_DISCOVERY === "false") {
    await page.goto("/");
    await expect(
      page.getByRole("button", { name: "Sign in", exact: true }),
    ).toBeVisible();
    await expect(
      page.getByRole("link", { name: "Browse public events", exact: true }),
    ).toHaveCount(0);
    await page.goto("/discover");
    await expect(
      page.getByRole("heading", {
        name: "Public discovery is disabled",
        exact: true,
      }),
    ).toBeVisible();
    await expect(
      page.getByRole("button", { name: "Search events", exact: true }),
    ).toHaveCount(0);
    const result = await page.evaluate(async () => {
      const csrf = await (await fetch("/auth/csrf")).json();
      return (
        await fetch("/graphql", {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            [csrf.headerName]: csrf.token,
          },
          body: JSON.stringify({
            query:
              '{publicEvents(input:{fromDate:"2026-12-07",throughDate:"2026-12-08"}){total}}',
          }),
        })
      ).json();
    });
    expect(result.errors[0].extensions.code).toBe("FEATURE_DISABLED");
    await page.goto("/login");
    await page.getByLabel("Username").fill("organizer");
    await page
      .getByLabel("Password", { exact: true })
      .fill(credentials.organizer);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    await expect(
      page.getByRole("heading", { name: "Your events", exact: true }),
    ).toBeVisible();
    await expect(
      page.getByRole("link", { name: "Browse public events", exact: true }),
    ).toHaveCount(0);
    await page.getByRole("link", { name: "Create event" }).click();
    await expect(
      page.getByLabel("List this public event in discovery"),
    ).toHaveCount(0);
    await expect(page.getByLabel("Visibility")).toBeVisible();
    return;
  }
  const title = `Public community event (${info.project.name})`;
  await page.goto("/login");
  await page.getByLabel("Username").fill("organizer");
  await page
    .getByLabel("Password", { exact: true })
    .fill(credentials.organizer);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "Your events", exact: true }),
  ).toBeVisible();
  await page.getByRole("link", { name: "Create event" }).click();
  await page.getByLabel("Event title").fill(title);
  await page
    .getByLabel("Date", { exact: true })
    .fill(new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10));
  await page.getByLabel("Timezone", { exact: true }).fill("UTC");
  await page
    .getByLabel("Location", { exact: true })
    .fill("Public community hall");
  await expect(
    page.getByLabel("List this public event in discovery"),
  ).toBeDisabled();
  await page.getByLabel("Visibility").selectOption("PUBLIC");
  await page.getByLabel("List this public event in discovery").check();
  await page
    .getByText("Venue coordinates for nearby search", { exact: true })
    .click();
  await page.getByLabel("Venue latitude").fill("33");
  await page.getByLabel("Venue longitude").fill("-96");
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "Edit event", exact: true }),
  ).toBeVisible();
  const editUrl = page.url();
  await page.getByRole("button", { name: "Edit details" }).click();
  await expect(
    page.getByLabel("List this public event in discovery"),
  ).toBeChecked();
  await page.getByRole("link", { name: "View event", exact: false }).click();
  await page
    .getByRole("link", { name: "Public event link", exact: true })
    .click();
  const publicUrl = page.url();
  await expect(
    page.getByRole("heading", { name: title, exact: true }),
  ).toBeVisible();
  const context = await browser.newContext({
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  });
  const visitor = await context.newPage();
  await visitor.goto("/discover");
  await expect(
    visitor.getByRole("heading", { name: "Browse public events", exact: true }),
  ).toBeVisible();
  await visitor.getByLabel("Search near a location").check();
  await visitor.getByLabel("Search latitude").fill("33");
  await visitor.getByLabel("Search longitude").fill("-96");
  await visitor.getByLabel("Within miles").fill("1");
  await visitor
    .getByRole("button", { name: "Search events", exact: true })
    .click();
  const card = visitor.locator(".event-card").filter({ hasText: title });
  await expect(card).toContainText("0.0 miles away");
  await visitor.getByLabel("Search near a location").uncheck();
  await expect(visitor.getByRole("status")).toContainText("Earliest first");
  await expect(card).not.toContainText("miles away");
  await card.getByRole("link", { name: "View event", exact: false }).click();
  await expect(
    visitor.getByRole("heading", { name: title, exact: true }),
  ).toBeVisible();
  await expect(
    visitor.getByText("Volunteer signup is closed.", { exact: true }),
  ).toBeVisible();
  await expect(
    visitor.getByRole("link", { name: "Sign in to open signup", exact: true }),
  ).toHaveCount(0);
  expect(
    await visitor.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBe(true);
  await visitor.goto("/discover");
  await visitor.getByLabel("Search near a location").check();
  await visitor.getByLabel("Search latitude").fill("0");
  await visitor.getByLabel("Search longitude").fill("0");
  await visitor
    .getByRole("button", { name: "Search events", exact: true })
    .click();
  await expect(
    visitor.getByRole("heading", {
      name: "No public events found",
      exact: true,
    }),
  ).toBeVisible();
  await page.goto(editUrl);
  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Visibility").selectOption("PRIVATE");
  await expect(
    page.getByLabel("List this public event in discovery"),
  ).not.toBeChecked();
  await page.getByRole("button", { name: "Save event", exact: true }).click();
  await expect(
    page.getByRole("status").filter({ hasText: "Event saved." }),
  ).toBeVisible();
  await visitor.goto(publicUrl);
  await expect(visitor.getByRole("alert")).toHaveText(
    "This event is unavailable.",
  );
  await expect(
    visitor.getByRole("heading", { name: title, exact: true }),
  ).toHaveCount(0);
  await visitor
    .getByRole("link", { name: "← Browse public events", exact: true })
    .click();
  await expect(
    visitor.locator(".event-card").filter({ hasText: title }),
  ).toHaveCount(0);
  await context.close();
});
