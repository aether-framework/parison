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
 * Tests of which choice card plays.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { cardToPlay, type CardMoment } from "./playback.ts";

/** A page with three cards, two of which have something to play, and nothing done yet. */
const PAGE: CardMoment = { hovered: null, focused: null, chosen: [], withScene: ["translate", "review"], paused: false, reducedMotion: false };

describe("the card that plays", () => {
  it("is the first card with something to play while nothing is chosen, hovered or focused", () => {
    assert.equal(cardToPlay(PAGE), "translate");
  });

  it("is the card under the pointer before the focused one, and the focused one before the last chosen", () => {
    assert.equal(cardToPlay({ ...PAGE, chosen: ["translate"], focused: "review" }), "review");
    assert.equal(cardToPlay({ ...PAGE, focused: "translate", hovered: "review" }), "review");
    assert.equal(cardToPlay({ ...PAGE, chosen: ["review", "translate"] }), "translate");
  });

  it("never is a card without anything to play", () => {
    assert.equal(cardToPlay({ ...PAGE, hovered: "write" }), "translate");
    assert.equal(cardToPlay({ ...PAGE, withScene: [] }), null);
  });

  it("is none while motion is paused or less motion is asked for", () => {
    assert.equal(cardToPlay({ ...PAGE, hovered: "review", paused: true }), null);
    assert.equal(cardToPlay({ ...PAGE, hovered: "review", reducedMotion: true }), null);
  });
});
