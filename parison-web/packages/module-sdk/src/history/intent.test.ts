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
 * Tests of the history part of a view intent.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { historyIntent, historyIntentOf } from "./intent.ts";

describe("historyIntentOf", () => {
  test("reads the person and the time an intent asks for", () => {
    assert.deepEqual(historyIntentOf({ historyBy: "aiko", historySince: "2026-11-26T18:00:00Z", queue: "x" }), {
      by: "aiko",
      since: "2026-11-26T18:00:00Z",
    });
  });

  test("returns null for an intent that asks for no history, and for no intent", () => {
    assert.equal(historyIntentOf({ queue: "to-translate" }), null);
    assert.equal(historyIntentOf(null), null);
  });

  test("leaves out an invalid time and an empty person", () => {
    assert.deepEqual(historyIntentOf({ historyBy: "aiko", historySince: "yesterday" }), { by: "aiko" });
    assert.equal(historyIntentOf({ historyBy: "", historySince: "never" }), null);
  });

  test("writes what it reads", () => {
    const written = historyIntent({ by: "mara", since: "2026-11-26T18:00:00Z" });
    assert.deepEqual(written, { historyBy: "mara", historySince: "2026-11-26T18:00:00Z" });
    assert.deepEqual(historyIntentOf(written), { by: "mara", since: "2026-11-26T18:00:00Z" });
    assert.deepEqual(historyIntent({ since: "2026-11-26T18:00:00Z" }), { historySince: "2026-11-26T18:00:00Z" });
  });
});
