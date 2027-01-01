import { defineConfig } from "@playwright/test";
import base from "./playwright.config";

// Keep diagnostic sweeps separate from the normal CI suite. Each state is
// measured at every width against the same data, without repeating mutations.
export default defineConfig({
  ...base,
  testDir: "./layout",
  workers: 1,
  projects: [{ name: "desktop" }],
  timeout: 240000,
});
