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
 * Tests that no sentence a person writes down is lost or made twice, whatever happens between the pages and the
 * server.
 *
 * @packageDocumentation
 */

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { expect, test } from "vitest";

import { Writers } from "../testing/writers.tsx";

const SEEDS = seedRange(1, 200, 15);

test(`every sentence is in the story once, still shown as unsent, or thrown away, ${seedsTitle(SEEDS, 200)}`, async () => {
  for (const seed of SEEDS) {
    const writers = new Writers(seed);
    await writers.start();
    for (let step = 0; step < 80; step += 1) {
      await writers.step();
      expect(writers.faults(false), `seed ${String(seed)}, step ${String(step)}`).toEqual([]);
    }
    await writers.rest();
    expect(writers.faults(true), `seed ${String(seed)}, at rest`).toEqual([]);
    await writers.end();
  }
}, 30_000 + SEEDS.length * 4_000);
