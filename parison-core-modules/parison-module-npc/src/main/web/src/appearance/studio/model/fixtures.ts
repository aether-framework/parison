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
 * A small town's rig and the ids the studio's tests share: four slots (a body that is required, hair, a hat and a coat),
 * two body types, parts that fit one body only, a rule that hides hair under a hood, a rule that swaps long hair for
 * short hair under a straw hat, and a hair palette with two ramps. Only tests import it.
 *
 * @packageDocumentation
 */

import type { RigJson } from "../../compose/compose.ts";

/** The rig document's id. */
export const RIG_ID = "019a4f6e-0000-7000-8000-000000000001";

/** Another rig document's id, with one slot only. */
export const SMALL_RIG_ID = "019a4f6e-0000-7000-8000-000000000002";

/** The part ids, by what they are. */
export const PART = {
  body: "01900000-0000-7000-8000-000000000001",
  broadBody: "01900000-0000-7000-8000-000000000002",
  longHair: "01900000-0000-7000-8000-000000000003",
  shortHair: "01900000-0000-7000-8000-000000000004",
  strawHat: "01900000-0000-7000-8000-000000000005",
  hood: "01900000-0000-7000-8000-000000000006",
  coat: "01900000-0000-7000-8000-000000000007",
  scarf: "01900000-0000-7000-8000-000000000008",
} as const;

/**
 * Makes an asset reference for a part's sheet.
 *
 * @param n - the number of the sheet
 * @returns the reference
 */
function sheet(n: number): { readonly asset: string } {
  return { asset: `a0000000-0000-4000-8000-00000000000${String(n)}` };
}

/** The town's rig. */
export const TOWN_RIG: RigJson = {
  frameWidth: 4,
  frameHeight: 4,
  columns: 4,
  foot: { x: 2, y: 3, width: 2, height: 1 },
  directions: [
    { key: "down", name: "Down" },
    { key: "left", name: "Left" },
    { key: "right", name: "Right" },
    { key: "up", name: "Up" },
  ],
  animations: [
    { key: "idle", name: "Idle", first: 0, frames: 2, durations: [500, 250], directions: ["down", "left", "right", "up"], loop: true },
    { key: "walk", name: "Walk", first: 8, frames: 3, durations: [100, 120, 140], directions: ["down", "up"], loop: true },
  ],
  bodyTypes: [
    { key: "slim", name: "Slim", drawOrder: [] },
    { key: "broad", name: "Broad", drawOrder: ["body", "coat", "hair", "hat"] },
  ],
  slots: [
    { key: "body", name: "Body", required: true },
    { key: "hair", name: "Hair", required: false },
    { key: "hat", name: "Hat", required: false },
    { key: "coat", name: "Coat", required: false },
  ],
  parts: [
    { id: PART.body, slot: "body", name: "Body", sheet: sheet(1), bodyTypes: ["slim"], palettes: [], license: "CC-BY-SA-4.0", credits: "Example Artist" },
    { id: PART.broadBody, slot: "body", name: "Broad body", sheet: sheet(2), bodyTypes: ["broad"], palettes: [] },
    { id: PART.longHair, slot: "hair", name: "Long hair", sheet: sheet(3), bodyTypes: [], palettes: ["hair"] },
    { id: PART.shortHair, slot: "hair", name: "Short hair", sheet: sheet(4), bodyTypes: [], palettes: ["hair"] },
    { id: PART.strawHat, slot: "hat", name: "Straw hat", sheet: sheet(5), bodyTypes: [], palettes: [] },
    { id: PART.hood, slot: "hat", name: "Hood", sheet: sheet(6), bodyTypes: [], palettes: [] },
    { id: PART.coat, slot: "coat", name: "Winter coat", sheet: sheet(7), bodyTypes: [], palettes: [] },
    { id: PART.scarf, slot: "coat", name: "Scarf", sheet: sheet(8), bodyTypes: ["slim"], palettes: [] },
  ],
  rules: [
    { id: "01900000-0000-7000-8000-00000000000a", name: "A hood covers the hair", slot: "hat", parts: [PART.hood], hides: ["hair"], swaps: {} },
    {
      id: "01900000-0000-7000-8000-00000000000b",
      name: "A straw hat shortens long hair",
      slot: "hat",
      parts: [PART.strawHat],
      hides: [],
      swaps: { [PART.longHair]: PART.shortHair },
    },
  ],
  palettes: [
    {
      key: "hair",
      name: "Hair",
      source: ["#101010", "#202020"],
      ramps: [
        { key: "auburn", name: "Auburn", colors: ["#7a2e12", "#a4471f"] },
        { key: "ash", name: "Ash blond", colors: ["#b8ab8f", "#d9cfb5"] },
      ],
    },
  ],
};

/** A second rig with one slot, to switch to. */
export const SMALL_RIG: RigJson = {
  ...TOWN_RIG,
  bodyTypes: [{ key: "any", name: "Any", drawOrder: [] }],
  slots: [{ key: "body", name: "Body", required: true }],
  parts: [{ id: "01900000-0000-7000-8000-0000000000f1", slot: "body", name: "Blob", sheet: sheet(9), bodyTypes: [], palettes: [] }],
  rules: [],
  palettes: [],
};
