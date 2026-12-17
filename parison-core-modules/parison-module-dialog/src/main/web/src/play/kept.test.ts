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

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { FRESH_PLAY, MOST_KEPT_PICKS, readPlay } from "./kept.ts";

describe("a kept play-through", () => {
  test("is read back as it was kept", () => {
    const kept = { picks: [{ node: "q", outcome: "yes" }], from: "a", world: { minute: 60 } };
    assert.deepEqual(readPlay(JSON.parse(JSON.stringify(kept))), kept);
  });

  test("starts fresh where it cannot be read, and keeps the parts that can", () => {
    for (const broken of [null, undefined, 3, "x", [], { picks: "no" }]) assert.deepEqual(readPlay(broken), FRESH_PLAY);
    assert.deepEqual(readPlay({ picks: [{ node: "q" }, { node: "q", outcome: "yes", extra: 1 }, 7], from: 4, world: [1] }), {
      picks: [{ node: "q", outcome: "yes" }],
      from: null,
      world: null,
    });
  });

  test("keeps at most the first choices", () => {
    const picks = Array.from({ length: MOST_KEPT_PICKS + 5 }, (_, index) => ({ node: `n${index}`, outcome: "on" }));
    assert.deepEqual(readPlay({ picks }).picks, picks.slice(0, MOST_KEPT_PICKS));
  });
});
