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
 * Prints the Node.js version and fails when it cannot run the TypeScript tests.
 *
 * @remarks
 * The pure tests run TypeScript sources directly through Node's type stripping, which is on by default from Node.js
 * 22.18. An older Node would fail every test with a syntax error; this script says why instead.
 *
 * @packageDocumentation
 */

/** The oldest Node.js version that strips types without a flag. */
const MINIMUM = [22, 18];

const [major = 0, minor = 0] = process.versions.node.split(".").map(Number);
console.log(`Node.js ${process.versions.node}`);
if (major < MINIMUM[0] || (major === MINIMUM[0] && minor < MINIMUM[1])) {
  console.error(`The tests need Node.js ${MINIMUM.join(".")} or newer for TypeScript type stripping.`);
  process.exit(1);
}
