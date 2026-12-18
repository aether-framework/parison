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
 * Random sequences of typing and other people's saves for an animation frame and a tile's probability in the tileset editor. The rules they check are
 * described with the scenarios in `drafts.chaos.test-support.tsx`; each group of scenarios runs in a file of its own so
 * the test workers run them side by side.
 *
 * @packageDocumentation
 */

import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { cleanup } from "@testing-library/react";
import { afterEach, describe, test } from "vitest";

import { ANIMATION, hunt, PROBABILITY } from "./drafts.chaos.test-support.tsx";

/** The seeds of the sequences with every step: 1 to 20 in the long run, the first 3 of them in the gate. */
const SEEDS = seedRange(1, 20, 3);

/** The seeds of the sequences without removals: 101 to 112 in the long run, the first 2 of them in the gate. */
const KEPT_SEEDS = seedRange(101, 12, 2);

/** The seeds of the sequences without removals and arrow keys: 201 to 216 in the long run, the first 2 of them in the gate. */
const STILL_SEEDS = seedRange(201, 16, 2);

describe("random sequences of typing and other people's saves", () => {
  afterEach(cleanup);

  for (const scenario of [ANIMATION, PROBABILITY]) {
    test(`${scenario.name}: ${seedsTitle(SEEDS, 20)} break no rule`, { timeout: patience(60_000) }, async () => {
      await hunt(scenario, SEEDS, 24);
    });
    test(`${scenario.name}: no rule breaks while nobody removes an element, ${seedsTitle(KEPT_SEEDS, 12)}`, { timeout: patience(60_000) }, async () => {
      await hunt(scenario, KEPT_SEEDS, 24, ["theyRemove", "theyRemoveEarlier"]);
    });
    test(`${scenario.name}: no rule breaks while nobody removes an element and no arrow key is pressed, ${seedsTitle(STILL_SEEDS, 16)}`, { timeout: patience(60_000) }, async () => {
      await hunt(scenario, STILL_SEEDS, 24, ["theyRemove", "theyRemoveEarlier", "up", "down"]);
    });
  }
});
