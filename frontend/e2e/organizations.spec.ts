import { test, expect, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";
const password = "synthetic-browser-password";
async function register(page: Page, username: string, name: string) {
  await page.getByRole("button", { name: "Create account", exact: true }).click();
  await expect(page.getByText("Use at least 10 characters.", { exact: true })).toBeVisible();
  await page.getByLabel("Display name").fill(name);
  await page.getByLabel("Username", { exact: true }).fill(username);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Create account", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Save your recovery key" })).toBeVisible();
  const key = await page.getByLabel("Recovery key", { exact: true }).inputValue();
  await page.getByLabel("I saved my recovery key").check();
  await page.getByRole("button", { name: "Continue to sign in" }).click();
  await page.getByLabel("Username", { exact: true }).fill(username);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  return key;
}
async function accountLink(page: Page, name: string) {
  await page.locator(".account-menu summary").click();
  await page.getByRole("link", { name, exact: true }).click();
}
test("local accounts create organizations, invite with scoped permissions, revoke links, and recover access", async ({
  browser,
}, info) => {
  const options = {
    viewport: info.project.use.viewport,
    isMobile: !!info.project.use.isMobile,
    hasTouch: !!info.project.use.hasTouch,
  };
  const ownerContext = await browser.newContext(options),
    memberContext = await browser.newContext(options);
  const page = await ownerContext.newPage(),
    member = await memberContext.newPage();
  const suffix = randomUUID().replaceAll("-", "").slice(0, 16);
  const ownerUsername = "owner_" + suffix,
    memberUsername = "member_" + suffix;
  const organization = "Neighborhood volunteers (" + info.project.name + ")";
  await page.goto("/login");
  const recoveryKey = await register(page, ownerUsername, "Organization creator");
  await expect(page.getByRole("heading", { name: "Invited events", exact: true })).toBeVisible();
  await page.getByRole("link", { name: /^My (registrations|shifts)$/ }).click();
  await expect(page.getByRole("heading", { name: "My registrations", exact: true })).toBeVisible();
  await page.goto("/");
  await page.getByRole("link", { name: "Create organization", exact: true }).click();
  await page.getByLabel("Organization name").fill(organization);
  await page.getByRole("button", { name: "Create organization", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Your events", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Manage organization", exact: true }).click();
  await page.getByRole("button", { name: "Create invitation", exact: true }).click();
  const invitation = await page.getByLabel("Invitation link").inputValue();
  await member.goto(invitation);
  await expect(member.getByRole("heading", { name: "Sign in", exact: true })).toBeVisible();
  await expect(member.getByText(organization, { exact: true })).toHaveCount(0);
  await register(member, memberUsername, "Invited volunteer");
  await expect(member.getByRole("heading", { name: "Organization invitation" })).toBeVisible();
  await expect(member.getByRole("heading", { name: organization, exact: true })).toBeVisible();
  await member.getByRole("button", { name: "Accept invitation", exact: true }).click();
  await expect(member.getByRole("heading", { name: "Find your next shift", exact: true })).toBeVisible();
  await expect(member.getByRole("link", { name: "Create event" })).toHaveCount(0);
  await expect(member.getByRole("link", { name: "Manage organization", exact: true })).toHaveCount(0);
  // An ordinary member may create their own organization without gaining control of this one.
  await accountLink(member, "Create organization");
  await member.getByLabel("Organization name").fill("My separate organization (" + info.project.name + ")");
  await member.getByRole("button", { name: "Create organization", exact: true }).click();
  await expect(member.getByRole("heading", { name: "Your events", exact: true })).toBeVisible();
  const picker = member.getByRole("combobox", { name: "Switch organization", exact: true });
  const submit = member.getByRole("button", { name: "Switch", exact: true });
  await picker.selectOption({ label: organization });
  await expect(member.getByRole("heading", { name: "Your events", exact: true })).toBeVisible();
  await submit.press("Enter");
  await expect(member.getByRole("heading", { name: "Find your next shift", exact: true })).toBeVisible();
  await member.goBack();
  await expect(member.getByRole("heading", { name: "Your events", exact: true })).toBeVisible();
  await expect(picker.locator("option:checked")).toHaveText("My separate organization (" + info.project.name + ")");
  await member.goForward();
  await expect(picker.locator("option:checked")).toHaveText(organization);
  await expect(member.getByRole("heading", { name: "Find your next shift", exact: true })).toBeVisible();
  await page.reload();
  const memberForm = page.locator("form.member-row").filter({
    has: page.getByRole("heading", {
      name: "Invited volunteer",
      exact: true,
    }),
  });
  await memberForm.getByText("Edit permissions").click();
  await memberForm.getByLabel("Create and manage all events").check();
  await expect(memberForm).toContainText("can manage all events but cannot manage the organization");
  await memberForm.getByRole("button", { name: "Save permissions", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "Permissions saved." })).toBeVisible();
  await member.reload();
  await expect(picker.locator("option:checked")).toHaveText(organization);
  await expect(member.getByRole("heading", { name: "Your events", exact: true })).toBeVisible();
  await expect(member.getByRole("link", { name: "Create event" })).toBeVisible();
  await expect(member.getByRole("link", { name: "Manage organization", exact: true })).toHaveCount(0);
  const ownerForm = page.locator("form.member-row").filter({ hasText: "Organization creator (you)" });
  await expect(ownerForm).toContainText("Sole owner");
  await expect(ownerForm.getByText("Edit permissions")).toHaveCount(0);
  await expect(ownerForm.getByText("Remove member")).toHaveCount(0);
  const manage = memberForm.getByLabel("Manage organization and permissions");
  if (!(await manage.isVisible())) {
    await memberForm.getByText("Edit permissions").click();
  }
  await manage.check();
  await memberForm.getByRole("button", { name: "Save permissions" }).click();
  page.once("dialog", (dialog) => dialog.accept());
  await memberForm.getByRole("button", { name: "Add as owner" }).click();
  await expect(ownerForm.getByText("Step down as owner")).toBeVisible();
  page.once("dialog", (dialog) => dialog.accept());
  await memberForm.getByRole("button", { name: "Remove ownership" }).click();
  await expect(ownerForm).toContainText("Sole owner");
  page.once("dialog", (dialog) => dialog.accept());
  await memberForm.getByRole("button", { name: "Transfer my ownership" }).click();
  await expect(memberForm).toContainText("Organization owner");
  await expect(ownerForm).toContainText("Organization manager");
  await expect(page.getByText("Add as owner")).toHaveCount(0);
  await page.reload();
  await page.getByRole("button", { name: "Create invitation", exact: true }).click();
  const revokedLink = await page.getByLabel("Invitation link").inputValue();
  const available = page.locator(".shift-row").filter({ hasText: "AVAILABLE" });
  await available.getByRole("button", { name: "Revoke invitation", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "Invitation revoked." })).toBeVisible();
  await member.goto(revokedLink);
  await expect(member.getByRole("alert")).toContainText("This invitation is unavailable");
  await accountLink(page, "Account settings");
  await page.getByLabel("Current password", { exact: true }).fill(password);
  await page.getByLabel("New password", { exact: true }).fill("changed-synthetic-browser-password");
  await page.getByRole("button", { name: "Change password and sign out" }).click();
  await expect(page.getByRole("heading", { name: "Sign in", exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Recover account", exact: true }).click();
  await page.getByLabel("Username", { exact: true }).fill(ownerUsername);
  await page.getByLabel("Recovery key", { exact: true }).fill(recoveryKey);
  await page.getByLabel("New password", { exact: true }).fill("recovered-synthetic-browser-password");
  await page.getByRole("button", { name: "Reset password", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Save your recovery key" })).toBeVisible();
  expect(await page.getByLabel("Recovery key", { exact: true }).inputValue()).not.toBe(recoveryKey);
  await page.getByLabel("I saved my recovery key").check();
  await page.getByRole("button", { name: "Continue to sign in" }).click();
  await page.getByLabel("Password", { exact: true }).fill("recovered-synthetic-browser-password");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Account", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Events", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Your events", exact: true })).toBeVisible();
  await expect(page.locator(".organization-name")).toHaveText(organization);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await ownerContext.close();
  await memberContext.close();
});

test("createPersonalToken_NoMembership_IssuesReadOnlyKeyAndRevokesIt", async ({ page, request }) => {
  await page.goto("/login");
  await register(page, "api_" + randomUUID().slice(0, 14), "Calendar volunteer");
  await accountLink(page, "API keys & integrations");
  await page.getByLabel("Key name").fill("Personal assistant");
  const expiration = page.getByLabel("Expires after");
  await expect(expiration).toHaveValue("never");
  await expiration.selectOption("30");
  await expect(page.getByText(/This key stays valid/)).toHaveCount(0);
  await expiration.selectOption("never");
  await expect(page.getByText(/This key stays valid/)).toBeVisible();
  await page.getByRole("button", { name: "Create API key" }).click();
  const key = await page.getByLabel("New API key").inputValue();
  const invoke = () =>
    request.post(new URL("/graphql", page.url()).href, {
      headers: { Authorization: "Bearer " + key },
      data: { query: "{ myRegistrations { id } }" },
    });
  expect(((await (await invoke()).json()) as { data: { myRegistrations: unknown[] } }).data.myRegistrations).toEqual(
    [],
  );
  await page.reload();
  await expect(page.getByText(/Never expires/)).toBeVisible();
  await expect(page.getByText(/Last used/)).toBeVisible();
  await expect(page.getByText(/Read only/)).toBeVisible();
  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "Revoke", exact: true }).click();
  await expect(page.getByText(/Read only.*Revoked/)).toBeVisible();
  expect((await invoke()).status()).toBe(401);
});

test("deleteAccount_SoleOwner_RequiresAnotherOwnerBeforeDeletion", async ({ page }) => {
  await page.goto("/login");
  await register(page, "sole_" + randomUUID().slice(0, 14), "Sole owner");
  await expect(page.getByRole("heading", { name: "Invited events", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Create organization", exact: true }).click();
  await page.getByLabel("Organization name").fill("Board of volunteers");
  await page.getByRole("button", { name: "Create organization", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Your events", exact: true })).toBeVisible();
  await accountLink(page, "Account settings");
  await page.getByRole("button", { name: "Review account deletion" }).click();
  await expect(page.getByText(/only owner/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Permanently delete account" })).toHaveCount(0);
  await page.getByRole("link", { name: "Transfer ownership or add another owner" }).click();
  await expect(page.getByRole("heading", { name: "Members", exact: true })).toBeVisible();
});

test("deleteAccount_Confirmed_SignsOutAndReleasesUsername", async ({ page }) => {
  const username = "leave_" + randomUUID().slice(0, 14);
  await page.goto("/login");
  await register(page, username, "Leaving volunteer");
  await expect(page.getByRole("heading", { name: "Invited events", exact: true })).toBeVisible();
  await accountLink(page, "Account settings");
  await page.getByRole("button", { name: "Review account deletion" }).click();
  const remove = page.getByRole("button", { name: "Permanently delete account" });
  await expect(remove).toBeDisabled();
  await page.getByLabel("Type DELETE to confirm").fill("DELETE");
  await remove.click();
  await expect(page.getByRole("heading", { name: "Sign in", exact: true })).toBeVisible();
  await register(page, username, "New volunteer");
  await expect(page.getByRole("heading", { name: "Invited events", exact: true })).toBeVisible();
});

test("organizationGroupLink_MultipleVolunteers_JoinsWithoutManagementAndSupportsRotation", async ({
  page,
  browser,
}) => {
  const suffix = randomUUID().slice(0, 14);
  await page.goto("/login");
  await register(page, "board_" + suffix, "Membership chair");
  await expect(page.getByRole("heading", { name: "Invited events", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Create organization", exact: true }).click();
  await page.getByLabel("Organization name").fill("Community garden");
  await page.getByRole("button", { name: "Create organization", exact: true }).click();
  await page.getByRole("link", { name: "Manage organization", exact: true }).click();
  const expiry = page.getByLabel("Link expires");
  await expect(expiry).toHaveValue("7");
  await expiry.selectOption("");
  await page.getByRole("button", { name: "Create group link" }).click();
  const field = page.getByLabel("Organization group link");
  const url = await field.inputValue();
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "Download QR code" }).click();
  expect((await download).suggestedFilename()).toBe("rallyboro-organization.png");
  for (const index of [1, 2]) {
    const volunteer = await browser.newPage({ viewport: page.viewportSize() });
    await volunteer.goto(url);
    await expect(volunteer.getByRole("heading", { name: "Sign in", exact: true })).toBeVisible();
    await expect(volunteer.getByText("Community garden")).toHaveCount(0);
    await register(volunteer, "garden_" + index + "_" + suffix, "Garden volunteer " + index);
    await expect(volunteer.getByRole("heading", { name: "Community garden", exact: true })).toBeVisible();
    await expect(volunteer.getByText("Join this organization as a volunteer.")).toBeVisible();
    await expect(volunteer.getByText(/No expiry/)).toBeVisible();
    await volunteer.getByRole("button", { name: "Accept invitation" }).click();
    await expect(volunteer.getByRole("heading", { name: "Find your next shift", exact: true })).toBeVisible();
    await expect(volunteer.getByRole("link", { name: "Manage organization", exact: true })).toHaveCount(0);
    await volunteer.close();
  }
  await page.reload();
  await expect(page.getByText("Current group link")).toBeVisible();
  await expect(field).toHaveCount(0);
  await expiry.selectOption("30");
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Replace group link" }).click();
  const next = await field.inputValue();
  expect(next).not.toBe(url);
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Revoke group link" }).click();
  await expect(page.getByRole("button", { name: "Create group link" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Garden volunteer 2", exact: true })).toBeVisible();
  for (const revoked of [url, next]) {
    await page.goto(revoked);
    await expect(page.getByRole("alert")).toContainText("This invitation is unavailable");
  }
});
