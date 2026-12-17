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
 * Tests the look the rig editor tries on: it shows as soon as the rig can draw one and follows every change.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { drawList } from "../../appearance/compose/compose.ts";
import type { RigJson } from "../../appearance/compose/compose.ts";
import { RIG_ID, TOWN_RIG } from "../../appearance/studio/model/fixtures.ts";

import { seededRandom, tryOnLook } from "./tryOn.ts";

/**
 * Says which parts a look draws, or that it draws nothing.
 *
 * @param rig - the rig
 * @param seed - the draw
 * @returns the drawn layers' sheets
 */
function drawn(rig: RigJson, seed: number): readonly string[] {
  return drawList(rig, tryOnLook(RIG_ID, rig, seed).appearance.look).map((layer) => JSON.stringify(layer.sheet));
}

test("a rig that gains its first parts shows a look at once", () => {
  const bare: RigJson = { ...TOWN_RIG, parts: [] };
  assert.deepEqual(drawn(bare, 1), []);
  assert.ok(drawn(TOWN_RIG, 1).length > 0);
});

test("the same seed over the same rig gives the same look, and other seeds give others", () => {
  assert.deepEqual(tryOnLook(RIG_ID, TOWN_RIG, 7), tryOnLook(RIG_ID, TOWN_RIG, 7));
  const looks = new Set(Array.from({ length: 24 }, (_, seed) => JSON.stringify(tryOnLook(RIG_ID, TOWN_RIG, seed).appearance.look)));
  assert.ok(looks.size > 1);
});

for (const seed of [1, 2, 3, 4, 5, 6]) {
  test(`seed ${String(seed)}: through random part removals, the look only ever draws parts the rig still has`, () => {
    const random = seededRandom(seed);
    let rig = TOWN_RIG;
    for (let step = 0; step < rig.parts.length + 2 && rig.parts.length > 0; step += 1) {
      const removed = rig.parts[Math.floor(random() * rig.parts.length)];
      rig = { ...rig, parts: rig.parts.filter((part) => part !== removed) };
      const sheets = new Set(rig.parts.map((part) => JSON.stringify(part.sheet)));
      for (const sheet of drawn(rig, seed)) assert.ok(sheets.has(sheet), sheet);
      const look = tryOnLook(RIG_ID, rig, seed).appearance.look;
      if ("layered" in look) {
        for (const [slot, choice] of Object.entries(look.layered.parts)) {
          assert.ok(rig.parts.some((part) => part.id === choice.part.part && part.slot === slot), slot);
        }
      }
    }
  });
}
