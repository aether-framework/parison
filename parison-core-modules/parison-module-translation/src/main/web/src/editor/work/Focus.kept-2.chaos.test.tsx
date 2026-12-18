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
 * Random sequences in the Work view's text field without an input method while nobody removes a string: the second half
 * of their seeds.
 *
 * @remarks
 * The steps, the invariants checked after each of them and the shrinking of a failure are described with the runner in
 * `Focus.chaos.test-support.tsx`; the seeds of each sequence run in files of their own, so the test workers run them
 * side by side.
 *
 * @packageDocumentation
 */

import { afterEach, describe, test } from "vitest";
import { cleanup } from "@testing-library/react";

import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { chaos } from "../../chaos.test-support.ts";
import { generate, run } from "./Focus.chaos.test-support.tsx";

/** The seeds of the sequences: 3031 to 3060 in the long run, the first 3 of them in the gate. */
const SEEDS = seedRange(3031, 30, 3);

afterEach(() => {
  cleanup();
});

describe("a text written in the Work view", () => {
  test(`survives the same interleavings without an input method while nobody removes a string: ${seedsTitle(SEEDS, 30)}`, { timeout: patience(90_000) }, async () => {
    await chaos(SEEDS, (rng) => generate(rng, ["composeStart", "composeEnd", "theirsDelete"]), run);
  });
});
