import { fileURLToPath } from "node:url";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

// The Spring Boot API runs on 8080. In development Vite proxies /api there, so the browser sees
// one origin: the session cookie is first-party and no CORS is needed.
const API_TARGET = process.env.API_TARGET ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
  },
  server: {
    port: 3000,
    strictPort: true,
    proxy: { "/api": { target: API_TARGET, changeOrigin: false } },
  },
  build: {
    // The entry chunk is the whole signed-in shell (router, query cache, dialogs, palette, quick
    // entry); pages and the chart library load per route.
    chunkSizeWarningLimit: 800,
  },
  preview: {
    port: 3000,
    strictPort: true,
    proxy: { "/api": { target: API_TARGET, changeOrigin: false } },
  },
  test: {
    include: ["src/**/*.test.ts"],
  },
});
