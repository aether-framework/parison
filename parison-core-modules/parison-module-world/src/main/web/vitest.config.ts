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

/**
 * The configuration of the component tests (`*.test.tsx`), which run in happy-dom. The pure tests (`*.test.ts`) run
 * under Node and are not picked up here.
 *
 * @packageDocumentation
 */

import { availableParallelism } from "node:os";

import react from "@vitejs/plugin-react";
import { defaultClientConditions } from "vite";
import { defineConfig } from "vitest/config";

import { patience } from "../../../../../parison-web/packages/module-sdk/src/testing/patience.ts";

export default defineConfig({
  cacheDir: "../../../target/vitest",
  plugins: [react()],
  resolve: {
    conditions: ["parison-source", ...defaultClientConditions],
  },
  test: {
    environment: "happy-dom",
    include: ["src/**/*.test.tsx"],
    setupFiles: ["./vitest.setup.ts"],
    passWithNoTests: true,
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
