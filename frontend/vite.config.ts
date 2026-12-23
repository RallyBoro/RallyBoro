import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      "/api/": "http://localhost:8080",
      "/.well-known/api-catalog": "http://localhost:8080",
      "/llms.txt": "http://localhost:8080",
      "/calendar/": "http://localhost:8080",
      "/graphql": "http://localhost:8080",
      "/auth": "http://localhost:8080",
      "/oauth2": "http://localhost:8080",
    },
  },
  build: { outDir: "dist", emptyOutDir: true },
});
