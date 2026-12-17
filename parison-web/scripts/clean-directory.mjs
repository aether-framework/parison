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
 * Removes one build output directory below the current working directory, so a package build never ships stale files.
 *
 * @remarks
 * The TypeScript compiler writes new files but never deletes old ones; a renamed source would otherwise leave its old
 * output behind in the package. Usage, from a package directory:
 *
 * ```
 * node ../../scripts/clean-directory.mjs target/dist
 * ```
 *
 * The path must be relative and stay inside the working directory; anything else is refused, so a wrong argument can
 * never remove more than the package's own output. A missing directory is not an error.
 *
 * @packageDocumentation
 */

import { rmSync } from "node:fs";
import { isAbsolute, relative, resolve } from "node:path";

const target = process.argv[2];
if (target === undefined || target.length === 0) {
  console.error("Usage: node clean-directory.mjs <relative directory>");
  process.exit(2);
}
const absolute = resolve(process.cwd(), target);
const inside = relative(process.cwd(), absolute);
if (isAbsolute(target) || inside.length === 0 || inside.startsWith("..")) {
  console.error(`Refusing to remove ${target}: only a directory below the working directory may be removed.`);
  process.exit(2);
}
rmSync(absolute, { recursive: true, force: true });
