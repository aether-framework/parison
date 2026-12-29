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

// compose.yaml has to load in tools that still validate against the versioned Compose formats, such as the stacks of
// Portainer: without a version they read the file as format 1.0 and refuse it. Format 2.4 is the last versioned format
// that knows health conditions in depends_on, mem_limit and pids_limit; it knows neither a top-level name nor
// start_interval nor pull_policy, which today's Compose added later.

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

const compose = readFileSync(new URL("../compose.yaml", import.meta.url), "utf8");
const lines = compose.split("\n").filter((line) => line.trim() !== "" && !line.trimStart().startsWith("#"));

test("compose.yaml names Compose format 2.4 as its first entry", () => {
  assert.equal(lines[0], 'version: "2.4"');
});

test("compose.yaml has only the top-level entries format 2.4 knows", () => {
  const topLevel = lines.filter((line) => /^[A-Za-z]/.test(line)).map((line) => line.split(":")[0]);
  for (const key of topLevel) {
    assert.ok(["version", "services", "networks", "volumes"].includes(key) || key.startsWith("x-"), `top-level ${key}`);
  }
});

test("compose.yaml uses no entry newer than format 2.4", () => {
  for (const key of ["start_interval", "pull_policy", "develop", "include", "configs", "secrets"]) {
    assert.ok(!new RegExp(`^\\s+${key}:`, "m").test(compose), key);
  }
});
