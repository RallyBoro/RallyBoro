import { defineConfig } from "@playwright/test";
import base from "./playwright.config";

// Keep diagnostic sweeps separate from the normal CI suite. Each state is
// measured at every width against the same data, without repeating mutations.
export default defineConfig({
  ...base,
  testDir: "./layout",
  projects: [{ name: "desktop" }],
  timeout: 120000,
});
