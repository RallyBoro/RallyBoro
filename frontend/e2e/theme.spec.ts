import { expect, test } from "@playwright/test";

test("theme_SystemChanges_UpdatesWithoutLosingFormState", async ({ page }) => {
  await page.emulateMedia({ colorScheme: "light" });
  await page.goto("/login");
  const username = page.getByLabel("Username", { exact: true });
  await username.fill("theme-check");
  const root = page.locator("html");
  for (const scheme of ["light", "dark", "light"] as const) {
    await page.emulateMedia({ colorScheme: scheme });
    await expect(root).toHaveCSS("color-scheme", scheme);
    const dark = scheme === "dark";
    await expect(root).toHaveCSS("background-color", dark ? "rgb(16, 17, 19)" : "rgb(251, 249, 246)");
    await expect(username).toHaveCSS("background-color", dark ? "rgb(30, 32, 35)" : "rgb(255, 255, 255)");
    await expect(page.locator(".login-panel .primary")).toHaveCSS("background-color", "rgb(128, 0, 32)");
    await expect(page.locator(".login-caption .brand")).toHaveCSS(
      "color",
      dark ? "rgb(244, 245, 246)" : "rgb(255, 246, 228)",
    );
    await expect(username).toHaveValue("theme-check");
  }
});

test("theme_DarkMode_PreservesTextContrast", async ({ page }) => {
  await page.emulateMedia({ colorScheme: "dark" });
  await page.goto("/login");
  await expect(page.getByLabel("Username", { exact: true })).toBeVisible();
  const ratios = await page.evaluate(() => {
    const style = getComputedStyle(document.documentElement);
    function luminance(name: string) {
      const value = style.getPropertyValue("--" + name).trim();
      const hex =
        value.length === 4
          ? "#" +
            Array.from(value.slice(1))
              .map((c) => c + c)
              .join("")
          : value;
      const [r, g, b] = [1, 3, 5].map((i) => {
        const c = parseInt(hex.slice(i, i + 2), 16) / 255;
        return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
      });
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }
    const pairs = [
      ["ink", "canvas"],
      ["ink", "paper"],
      ["muted", "paper"],
      ["muted", "tabs"],
      ["accent-text", "tint"],
      ["button-text", "paper"],
      ["brand", "track"],
      ["on-brand", "brand"],
      ["on-brand", "brand-hover"],
      ["error-text", "error-bg"],
      ["success-text", "success-bg"],
      ["open-text", "open-bg"],
      ["closed-text", "closed-bg"],
    ];
    return pairs.map(([fg, bg]) => {
      const a = luminance(fg);
      const b = luminance(bg);
      return { fg, bg, ratio: (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05) };
    });
  });
  for (const { fg, bg, ratio } of ratios) {
    expect(ratio, fg + " on " + bg).toBeGreaterThanOrEqual(4.5);
  }
});
