/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import { fileURLToPath, URL } from "node:url";

import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defaultClientConditions, defineConfig } from "vite";

import { parisonDevModules } from "./build/parison-dev-modules.ts";
import { parisonShared } from "./build/parison-shared.ts";

/**
 * Builds the shell into the jar's static resources, where the Parison server serves it from.
 *
 * @remarks
 * In development `npm run dev` serves the shell with hot reload and forwards API, OpenAPI and module asset calls to a
 * server running on port 8080.
 *
 * The workspace packages `@parison/module-sdk` and `@parison/ui` resolve to their TypeScript sources through the
 * `parison-source` export condition, which is put in front of Vite's own conditions rather than replacing them.
 */
export default defineConfig({
  plugins: [react(), tailwindcss(), parisonShared(), parisonDevModules()],
  resolve: {
    alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
    conditions: ["parison-source", ...defaultClientConditions],
  },
  build: {
    outDir: "target/classes/static",
    emptyOutDir: true,
  },
  server: {
    // Listen on every address: in a dev container the IDE forwards the port over IPv4, and Vite would otherwise bind
    // only to the IPv6 loopback and send nothing.
    host: true,
    // Module development servers allow this origin and connect React Refresh to it, so the shell never moves to
    // another port, where it would also collide with a module server's default 5174.
    strictPort: true,
    proxy: {
      "/api/v1/live": { target: "http://localhost:8080", ws: true },
      "/api": "http://localhost:8080",
      "/v3/api-docs": "http://localhost:8080",
      "/swagger-ui": "http://localhost:8080",
      "/modules": "http://localhost:8080",
      "/dev": "http://localhost:8080",
    },
  },
});
