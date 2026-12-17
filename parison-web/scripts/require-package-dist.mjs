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
 * Fails a module's web build early when the Parison packages it builds against have not been built yet.
 *
 * @remarks
 * A module's web sources resolve `@parison/module-sdk` and `@parison/ui` to their built output in
 * `target/dist`, which the `parison-web` Maven module produces. Building one module on its own with `mvn -pl` skips
 * that step, and the module build would then fail with an unhelpful resolution error. Usage, from a workspace member:
 *
 * ```
 * node ../../../../parison-web/scripts/require-package-dist.mjs @parison/module-sdk @parison/ui
 * ```
 *
 * Each name is looked up as a directory of `parison-web/packages`, by the part after the scope.
 *
 * @packageDocumentation
 */

import { existsSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

/** The directory that holds the Parison packages. */
const packagesRoot = join(dirname(fileURLToPath(import.meta.url)), "..", "packages");

const missing = process.argv
  .slice(2)
  .filter((name) => !existsSync(join(packagesRoot, name.replace(/^@parison\//, ""), "target", "dist", "index.js")));

if (missing.length > 0) {
  console.error(`Not built yet: ${missing.join(", ")}.`);
  console.error("Build the module together with the web packages: mvn -pl <module> -am …");
  process.exit(1);
}
