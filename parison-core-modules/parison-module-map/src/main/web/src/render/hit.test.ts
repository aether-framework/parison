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
 * Tests of the object index.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../chaos.test-support.ts";
import type { WorldRect } from "./geometry.ts";
import { ObjectIndex } from "./hit.ts";

const SEEDS = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;

describe("the object index", () => {
  test("finds what overlaps a rectangle and reaches below a line, as looking at every object does (seeded)", () => {
    const pad = 9;
    for (let seed = 1; seed <= SEEDS; seed++) {
      const random = seeded(seed);
      const index = new ObjectIndex();
      const all = new Map<string, WorldRect>();
      const some = (least: number, most: number): number => Math.round((least + random() * (most - least)) * 4) / 4;
      for (let step = 0; step < 120; step++) {
        const id = `o${Math.floor(random() * 40)}`;
        if (random() < 0.25) {
          all.delete(id);
          index.remove(id);
        } else {
          // Now and then one so large that it is listed for every tile.
          const huge = random() < 0.03;
          const own = { x: some(-900, 900), y: some(-900, 900), width: huge ? 900_000 : some(0, 700), height: huge ? 900_000 : some(0, 300) };
          all.set(id, own);
          index.set(id, { x: own.x - pad, y: own.y - pad, width: own.width + 2 * pad, height: own.height + 2 * pad });
        }
        const rect = { x: some(-900, 900), y: some(-900, 900), width: some(1, 600), height: some(1, 600) };
        const line = some(rect.y - 50, rect.y + rect.height + 50);
        const right = [...all].filter(([, own]) => own.x < rect.x + rect.width && own.x + own.width > rect.x && own.y < rect.y + rect.height && own.y + own.height > Math.max(rect.y, line)).map(([name]) => name);
        assert.deepEqual(index.reaching(rect, line, pad).sort(), right.sort(), `seed ${seed}, step ${step}`);
      }
    }
  });
});
