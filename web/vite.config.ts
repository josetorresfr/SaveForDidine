import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

// `npm run dev` serves the pages; the running Docker stack answers for everything else.
const stack = { target: "http://localhost:8095", changeOrigin: false };

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { proxy: { "/webapi": stack, "/oauth2": stack, "/auth": stack } },
  // the repository is public: readable source maps, no obfuscation
  build: { sourcemap: true },
  test: { environment: "jsdom" },
});
