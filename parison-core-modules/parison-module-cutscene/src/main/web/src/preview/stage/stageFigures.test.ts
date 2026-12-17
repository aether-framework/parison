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
 * Turns the people of the stage into the map's figures: the character's picture where there is one, a dot with the name
 * where there is none, and never a person dropped.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { Figure, FigurePose } from "@parison-api/core.npc";

import type { CastMemberJson } from "../../scene/document.ts";
import type { StagePicture } from "./scenePicture.ts";
import { figuresOf } from "./stageFigures.ts";

/** A sheet stands in for the image. */
const SHEET = { width: 64, height: 64 } as unknown as CanvasImageSource;

/** The poses the figure was asked for. */
const asked: { pose: FigurePose; ms: number }[] = [];

/** A figure with a walking animation. */
const MIRA: Figure = {
  outfit: null,
  gap: null,
  animations: [{ key: "idle", name: "Idle" }, { key: "walk-cycle", name: "Walk" }],
  at: (pose, ms) => {
    asked.push({ pose, ms });
    return { image: SHEET, frame: { x: 16, y: 0, width: 16, height: 32 }, style: { width: 16, height: 32, anchor: { x: 0.5, y: 1 } }, animation: pose.animation };
  },
};

/** The cast: a character with a figure, one whose figure is gone, one without a picture, the player and an extra. */
const CAST = [
  { id: "mira", who: { character: { document: "c-mira" } } },
  { id: "gone", who: { character: { document: "c-gone" } } },
  { id: "bare", who: { character: { document: "c-bare" } } },
  { id: "you", who: { player: true } },
  { id: "guard", who: { extra: "A guard" } },
] as unknown as readonly CastMemberJson[];

/**
 * Makes a stage with everybody of the cast on it, and one who is not in the cast.
 *
 * @param walking - since when Mira walks
 * @returns the stage
 */
function stageOf(walking: number | null): StagePicture {
  const person = (id: string, x: number) => ({ id, at: { x, y: 10 }, walking: null, unsure: false });
  return {
    map: "village",
    people: [{ ...person("mira", 1), facing: "WEST", walking }, person("gone", 2), person("bare", 3), person("you", 4), person("guard", 5), { ...person("stray", 6), unsure: true }],
    camera: null,
    cut: null,
    shake: null,
    variant: {},
    memory: null,
  };
}

/**
 * Looks a figure up as the characters module would.
 *
 * @param character - the character
 * @returns its figure, or `null`
 */
function lookup(character: string): Figure | null {
  if (character === "c-mira") return MIRA;
  if (character === "c-bare") return { ...MIRA, gap: "pictures" };
  return null;
}

describe("figures of the stage", () => {
  test("everybody on the stage is drawn: with the character's picture, or as a dot with the name", () => {
    const figures = figuresOf(stageOf(null), CAST, lookup, (id) => `name of ${String(id)}`);
    assert.deepEqual(
      figures.map((figure) => [figure.id, figure.image === null ? "dot" : "picture", figure.name]),
      [
        ["mira", "picture", "name of mira"],
        ["gone", "dot", "name of gone"],
        ["bare", "dot", "name of bare"],
        ["you", "dot", "name of you"],
        ["guard", "dot", "name of guard"],
        ["stray", "dot", "name of stray"],
      ],
    );
    assert.deepEqual(figures[0]?.foot, { x: 1, y: 10 });
    assert.deepEqual(figures[0]?.frame, { x: 16, y: 0, width: 16, height: 32 });
    assert.equal(figures.at(-1)?.style?.opacity, 0.5, "where only the last place is known it is drawn faint");
  });

  test("a walker plays the figure's walk, facing the way she goes; standing she stands still", () => {
    asked.length = 0;
    figuresOf(stageOf(420), CAST, lookup, String);
    figuresOf(stageOf(null), CAST, lookup, String);
    assert.deepEqual(asked, [
      { pose: { animation: "walk-cycle", facing: "WEST" }, ms: 420 },
      { pose: { animation: null, facing: "WEST" }, ms: 0 },
    ]);
  });

  test("a name never comes out empty", () => {
    const figures = figuresOf(stageOf(null), CAST, lookup, () => "");
    assert.ok(figures.every((figure) => figure.name.length > 0));
  });

  test("a figure that throws is drawn as a dot, and the others still are", () => {
    const broken = (): Figure => ({ ...MIRA, at: () => { throw new Error("bad rig"); } });
    const figures = figuresOf(stageOf(null), CAST, broken, String);
    assert.equal(figures.length, 6);
    assert.ok(figures.every((figure) => figure.image === null));
  });
});
