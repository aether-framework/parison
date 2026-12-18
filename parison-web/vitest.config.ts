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

import { availableParallelism } from "node:os";
import { fileURLToPath, URL } from "node:url";

import react from "@vitejs/plugin-react";
import { defaultClientConditions } from "vite";
import { defineConfig } from "vitest/config";

import { patience } from "./packages/module-sdk/src/testing/patience.ts";

/**
 * Runs the component and hook tests of the shell and its packages in happy-dom.
 *
 * @remarks
 * Component tests are the `*.test.tsx` files; the `*.test.ts` files are pure tests that `node --test` runs, so the
 * two runners never pick up the same file. The workspace packages resolve to their sources, as in the shell's build.
 */
export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
    conditions: ["parison-source", ...defaultClientConditions],
  },
  test: {
    environment: "happy-dom",
    include: ["src/**/*.test.tsx", "test/**/*.test.tsx", "build/**/*.test.tsx", "packages/*/src/**/*.test.tsx"],
    setupFiles: ["./vitest.setup.ts", "./test/liveCleanup.ts"],
    passWithNoTests: false,
    testTimeout: patience(10_000),
    hookTimeout: patience(10_000),
    expect: { poll: { timeout: patience(1_000) } },
    // At most six test files run at a time. Every worker starts its own happy-dom and evaluates React and the
    // module graph again, so workers beyond a few add start-up work rather than speed: in the shell, nineteen workers
    // spent about 280 CPU seconds where six spend 190 for the same tests, and the build runs these tests beside the
    // other checks and the Java modules.
    maxWorkers: Math.min(6, Math.max(1, availableParallelism() - 1)),
  },
});
