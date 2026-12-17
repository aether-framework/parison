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
import { describe, it } from "node:test";

import { deriveSetup, hiddenQueues, type SetupModule } from "./setup.ts";

/** A map editor sketch with two activities, a per-language one among them, and a pinned-maps preference. */
const TILEMAP: SetupModule = {
  id: "acme.tilemap",
  activities: [
    { id: "paint-maps", areas: ["map", "tileset"], perLanguage: false },
    { id: "letter-signs", areas: ["map"], perLanguage: true },
  ],
  documents: [
    {
      name: "map",
      queues: [
        { id: "unplaced-spawns", activities: ["place-objects"] },
        { id: "empty-chunks", activities: ["paint-maps"] },
        { id: "notes", activities: [] },
      ],
    },
    { name: "tileset", queues: [{ id: "missing", activities: [] }] },
  ],
  pinned: ["myMaps"],
};

/** A cast sketch with one activity and one queue. */
const CAST: SetupModule = {
  id: "acme.cast",
  activities: [{ id: "manage-cast", areas: ["cast"], perLanguage: false }],
  documents: [{ name: "cast", queues: [{ id: "without-portrait", activities: ["manage-cast"] }] }],
};

describe("deriveSetup", () => {
  it("without a choice opens everything and puts all work first", () => {
    const setup = deriveSetup({ activities: null, preferences: {} }, [TILEMAP, CAST]);

    assert.equal(setup.configured, false);
    assert.equal(setup.openAreas, null);
    assert.ok(setup.queues.every((queue) => queue.chosen));
    assert.equal(setup.queues.length, 5);
    assert.equal(setup.languageFocus, null);
    assert.equal(setup.needsLanguage, false);
    assert.deepEqual(setup.pins, []);
  });

  it("opens the areas of the chosen activities and orders their queues first", () => {
    const setup = deriveSetup({ activities: ["acme.tilemap:paint-maps"], preferences: {} }, [TILEMAP, CAST]);

    assert.deepEqual(setup.openAreas, [
      { module: "acme.tilemap", type: "map" },
      { module: "acme.tilemap", type: "tileset" },
    ]);
    assert.deepEqual(setup.queues.map((queue) => `${queue.queue}:${queue.chosen}`), [
      "empty-chunks:true",
      "notes:true",
      "missing:true",
      "unplaced-spawns:false",
      "without-portrait:false",
    ]);
  });

  it("hides a queue exclusive to its activities from everybody who did not choose one of them", () => {
    const exclusive: SetupModule = {
      ...CAST,
      documents: [{ name: "cast", queues: [{ id: "without-portrait", activities: ["manage-cast"] }, { id: "without-voice", activities: ["manage-cast"], exclusive: true }] }],
    };
    const nobody = deriveSetup({ activities: null, preferences: {} }, [exclusive]);
    const other = deriveSetup({ activities: ["acme.tilemap:paint-maps"], preferences: {} }, [TILEMAP, exclusive]);
    const chosen = deriveSetup({ activities: ["acme.cast:manage-cast"], preferences: {} }, [exclusive]);

    assert.deepEqual(nobody.queues.map((queue) => queue.queue), ["without-portrait"]);
    assert.deepEqual(nobody.hidden, [{ module: "acme.cast", type: "cast", queue: "without-voice", chosen: false }]);
    assert.ok(!other.queues.some((queue) => queue.queue === "without-voice"));
    assert.deepEqual(other.hidden.map((queue) => queue.queue), ["without-voice"]);
    assert.deepEqual(chosen.queues.map((queue) => `${queue.queue}:${queue.chosen}`), ["without-portrait:true", "without-voice:true"]);
    assert.deepEqual(chosen.hidden, []);
    assert.deepEqual([...hiddenQueues(other, "acme.cast", "cast")], ["without-voice"]);
    assert.equal(hiddenQueues(null, "acme.cast", "cast").size, 0);
  });

  it("asks for a language only for a per-language activity without a focus, and reads the focus", () => {
    const asked = deriveSetup({ activities: ["acme.tilemap:letter-signs"], preferences: {} }, [TILEMAP]);
    const focused = deriveSetup({ activities: ["acme.tilemap:letter-signs"], preferences: { shell: { language: "ja" } } }, [TILEMAP]);
    const broken = deriveSetup({ activities: [], preferences: { shell: { language: "<b>" } } }, [TILEMAP]);

    assert.equal(asked.needsLanguage, true);
    assert.equal(focused.needsLanguage, false);
    assert.equal(focused.languageFocus, "ja");
    assert.equal(broken.languageFocus, null);
    assert.deepEqual(broken.openAreas, [], "an empty choice opens nothing first");
  });

  it("collects pins from the modules' pinned preferences, each once, and ignores modules not enabled", () => {
    const setup = deriveSetup(
      { activities: ["acme.cast:manage-cast", "acme.gone:anything"], preferences: { "acme.tilemap": { myMaps: ["m1", "m2", "m1", 3] } } },
      [TILEMAP, CAST],
    );

    assert.deepEqual(setup.pins, ["m1", "m2"]);
    assert.deepEqual(setup.openAreas, [{ module: "acme.cast", type: "cast" }]);
  });
});
