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

import { parseHistoryPath } from "@parison/module-sdk";

import { parseScene } from "./document.ts";
import { describeScenePlace, rememberCharacterName } from "./place.ts";

const en = { language: "en" };
const de = { language: "de" };

const scene = parseScene({
  key: "harbor",
  cast: [
    { id: "mira", who: { character: { document: "char-mira" } } },
    { id: "guard", who: { extra: "The guard" } },
    { id: "me", who: { player: true } },
    { id: "tom", who: { character: { document: "char-tom" } } },
  ],
  steps: [
    { id: "a", step: { $payload: "core.cutscene:say", version: 1, data: {} } },
    { id: "b", step: { $payload: "core.cutscene:say", version: 1, data: {} } },
  ],
});

describe("describeScenePlace", () => {
  test("names a cast member by the character's name once the scene has read it, never by the id", () => {
    rememberCharacterName("char-mira", "Mira");
    assert.equal(describeScenePlace(["cast", { id: "mira" }], scene, en), "Mira in the cast");
    assert.equal(describeScenePlace(["cast", 0, "who"], scene, de), "Mira in der Besetzung");
    assert.equal(describeScenePlace(["cast", "guard"], scene, en), "The guard in the cast");
    assert.equal(describeScenePlace(["cast", { id: "me" }], scene, en), "The player in the cast");
  });

  test("a character whose name is not read yet is named as a character, not by its id", () => {
    const place = describeScenePlace(["cast", { id: "tom" }], scene, en);
    assert.doesNotMatch(place, /tom|char-/);
    assert.match(place, /in the cast$/);
  });

  test("names a step by its number and the scene's other parts in words", () => {
    assert.equal(describeScenePlace(["steps", { id: "b" }, "step", "data"], scene, en), "Step 2");
    assert.equal(describeScenePlace(["steps", 0], scene, de), "Schritt 1");
    assert.equal(describeScenePlace(["map"], scene, en), "The scene's map");
    assert.equal(describeScenePlace(["trigger", "when"], scene, en), "What starts the scene");
    assert.equal(describeScenePlace(["world"], scene, en), "What the scene assumes of the world");
    assert.equal(describeScenePlace([], scene, en), "The scene");
  });

  test("a place the server's reference check gives by position is named like any other", () => {
    assert.equal(describeScenePlace(parseHistoryPath("/cast/1/who"), scene, en), "The guard in the cast");
    assert.equal(describeScenePlace(parseHistoryPath("/cast/2/who/character"), scene, en), "The player in the cast");
    assert.equal(describeScenePlace(parseHistoryPath("/steps/1/step/data/text"), scene, de), "Schritt 2");
    assert.equal(describeScenePlace(parseHistoryPath("/cast/9/who"), scene, en), "The scene");
  });

  test("a place it does not know is named as the scene rather than by its path", () => {
    assert.equal(describeScenePlace(["cast", { id: "gone" }], scene, en), "The scene");
    assert.equal(describeScenePlace(["other", "x"], scene, en), "The scene");
  });
});
