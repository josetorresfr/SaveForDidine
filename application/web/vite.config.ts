import { readFileSync } from "node:fs";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

// `npm run dev` serves the pages; the running Docker stack answers for everything else.
const stack = { target: "http://localhost:8095", changeOrigin: false };

// For the About window: the version of the website, and the libraries it ships with, as installed (the lock file)
const read = (file: string) => JSON.parse(readFileSync(new URL(file, import.meta.url), "utf-8"));
const project = read("./package.json") as { version: string; dependencies: Record<string, string> };
const lock = read("./package-lock.json") as { packages: Record<string, { version: string }> };
const libraries = Object.keys(project.dependencies)
  .sort()
  .map((name) => ({ name, version: lock.packages[`node_modules/${name}`]?.version ?? "?" }));

export default defineConfig({
  plugins: [react(), tailwindcss()],
  define: {
    __WEB_VERSION__: JSON.stringify(project.version),
    __WEB_LIBRARIES__: JSON.stringify(libraries),
  },
  server: { proxy: { "/webapi": stack, "/oauth2": stack, "/auth": stack } },
  // the repository is public: readable source maps, no obfuscation
  build: { sourcemap: true },
  test: { environment: "jsdom" },
});
