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
 * The build configuration of the "bad-react" fixture: a module that bundles its own React, which the guard rejects.
 *
 * @packageDocumentation
 */

import { createRequire } from "node:module";

import { parisonModule } from "@parison/module-sdk/vite";
import { defineConfig } from "vite";

/** React's entry file, as Node resolves it for this fixture. */
const REACT_FILE = createRequire(import.meta.url).resolve("react");

/**
 * Aliases `react` to its file, the classic mistake that bundles React: an aliased import is no longer the bare
 * specifier the preset keeps external.
 */
export default defineConfig(async () => ({
  cacheDir: "target/vite",
  resolve: { alias: [{ find: /^react$/, replacement: REACT_FILE }] },
  plugins: await parisonModule({ id: "fixture.bad-react", outDir: "target/ui", descriptor: "target/parison-ui/bundle.json" }),
}));
