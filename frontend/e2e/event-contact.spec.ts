import { expect, test } from "@playwright/test";
import { prepareEvent } from "./guest-event";

test("saveContact_ConfirmedShift_SavesAndRevokesEventOnlyPhone", async ({
  page,
}, info) => {
  const title = "Contact sharing " + info.project.name;
  const url = await prepareEvent(page, title);
  await page.goto(url);
  await page
    .getByRole("button", { name: /^Sign me up for / })
    .first()
    .click();
  await expect(
    page.getByRole("status").filter({ hasText: "You’re confirmed" }),
  ).toBeVisible();
  await page.goto("/account");
  const phone = page.getByLabel("Share phone with " + title);
  const organization = page.getByLabel("Share phone with RallyBoro Pilot");
  const save = page.getByRole("button", { name: "Save contact preferences" });
  await expect(phone).not.toBeChecked();
  await page.getByLabel("Phone number", { exact: true }).fill("555-0102");
  await organization.uncheck();
  await phone.check();
  await save.click();
  await expect(page.getByText("Contact preferences saved.")).toBeVisible();
  await page.reload();
  await expect(phone).toBeChecked();
  await expect(organization).not.toBeChecked();
  await page.goto(url);
  await page.locator(".coverage .shared-contact summary").click();
  await expect(page.getByRole("link", { name: "555-0102" })).toBeVisible();
  await page.goto("/account");
  await phone.uncheck();
  await save.click();
  await expect(page.getByText("Contact preferences saved.")).toBeVisible();
  await page.reload();
  await expect(phone).not.toBeChecked();
  await page.goto(url);
  await page.locator(".coverage .shared-contact summary").click();
  await expect(page.getByText("No contact details shared.")).toBeVisible();
  await page.goto("/my-registrations");
  page.once("dialog", (dialog) => dialog.accept());
  await page
    .locator(".registration-card")
    .filter({ hasText: title })
    .getByRole("button", { name: "Cancel registration" })
    .click();
  await expect(
    page.getByRole("status").filter({ hasText: "Cancelled" }),
  ).toBeVisible();
  await page.goto("/account");
  await expect(
    page.getByRole("heading", { name: "Share by event" }),
  ).toBeVisible();
  await expect(phone).toHaveCount(0);
});
