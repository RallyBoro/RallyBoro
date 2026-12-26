import { expect, test } from "@playwright/test";

const providers = ["Google", "Microsoft", "Facebook"].map((name) => ({
  id: name.toLowerCase(),
  name,
}));

test("login_ConfiguredProviders_PreservesInvitationAndRequiresExplicitEnrollment", async ({
  page,
}) => {
  await page.route("**/auth/options", (route) =>
    route.fulfill({ json: { local: true, providers } }),
  );
  await page.route("**/auth/social/start/google", (route) => {
    const request = route.request();
    expect(request.method()).toBe("POST");
    expect(request.headers()["x-csrf-token"]).toBeTruthy();
    const values = new URLSearchParams(request.postData() ?? "");
    expect(values.get("path")).toBe("/event-invite/example");
    expect(values.get("link")).toBe("false");
    return route.fulfill({
      json: { url: "/event-invite/example?social=enroll" },
    });
  });
  await page.route("**/auth/social/pending", (route) =>
    route.fulfill({ json: { provider: "Google", nonce: "example" } }),
  );
  await page.goto("/event-invite/example");
  for (const { name } of providers)
    await expect(
      page.getByRole("button", { name: "Continue with " + name }),
    ).toBeVisible();
  await expect(page.getByLabel("Username")).toBeVisible();
  await page.getByRole("button", { name: "Continue with Google" }).click();
  await expect(page.getByLabel("Display name")).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Create account with Google" }),
  ).toBeVisible();
  await page.getByRole("link", { name: "Back to sign in" }).click();
  await expect(page).toHaveURL(/\/event-invite\/example$/);
  await expect(page.getByLabel("Username")).toBeVisible();
  expect(
    await page.evaluate(() => document.body.scrollWidth <= window.innerWidth),
  ).toBe(true);
});

test("login_SocialOnlyDeployment_ShowsOnlyConfiguredProviders", async ({
  page,
}) => {
  await page.route("**/auth/options", (route) =>
    route.fulfill({ json: { local: false, providers: providers.slice(1) } }),
  );
  await page.goto("/login");
  await expect(
    page.getByRole("button", { name: "Continue with Microsoft" }),
  ).toBeVisible();
  await expect(
    page.getByRole("button", { name: "Continue with Facebook" }),
  ).toBeVisible();
  await expect(page.getByText("Continue with Google")).toHaveCount(0);
  await expect(page.getByLabel("Username")).toHaveCount(0);
});
