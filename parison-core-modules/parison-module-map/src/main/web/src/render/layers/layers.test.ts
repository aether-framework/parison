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
 * Tests of layers: flattening groups, tints, variants and the plan of bands.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { MemoryCells } from "../fake.test-support.ts";
import { combineTints, compositeOf, flattenLayers, isNeutralTint, layerShows, parseTint, planBands } from "./layers.ts";
import type { GroupLayer, RenderLayer, TileRenderLayer } from "./layers.ts";

/**
 * Makes a tile layer.
 *
 * @param id - the id
 * @param fields - fields to change
 * @returns the layer
 */
function tiles(id: string, fields: Partial<TileRenderLayer> = {}): TileRenderLayer {
  return {
    kind: "tiles",
    id,
    visible: true,
    opacity: 1,
    tint: null,
    offsetX: 0,
    offsetY: 0,
    parallaxX: 1,
    parallaxY: 1,
    cells: new MemoryCells(),
    ...fields,
  };
}

describe("tints", () => {
  test("are read in Tiled's forms and anything else tints nothing", () => {
    assert.deepEqual(parseTint("#ff8000"), { r: 255, g: 128, b: 0, a: 255 });
    assert.deepEqual(parseTint("80ff8000"), { r: 255, g: 128, b: 0, a: 128 });
    assert.deepEqual(parseTint("red"), { r: 255, g: 255, b: 255, a: 255 });
    assert.equal(isNeutralTint("#ffffff"), true);
    assert.equal(isNeutralTint("#feffff"), false);
    assert.equal(isNeutralTint(null), true);
  });

  test("of nested groups multiply", () => {
    assert.equal(combineTints("#ff8080", "#80ffff"), "#ff808080");
    assert.equal(combineTints(null, "#123456"), "#123456");
    assert.equal(combineTints("#123456", null), "#123456");
  });
});

describe("flattening groups", () => {
  test("multiplies opacity and parallax, adds offsets, hides what a hidden group holds, inherits variants", () => {
    const group: GroupLayer = {
      kind: "group",
      id: "g",
      visible: true,
      opacity: 0.5,
      tint: null,
      offsetX: 10,
      offsetY: 0,
      parallaxX: 0.5,
      parallaxY: 1,
      variant: { dimension: "season", value: "winter" },
      layers: [tiles("a", { opacity: 0.5, offsetX: 1, parallaxX: 0.5 }), { ...group2(), layers: [tiles("b")] }],
    };
    const flat = flattenLayers([tiles("ground"), group]);
    assert.deepEqual(flat.map((layer) => layer.id), ["ground", "a", "b"]);
    const [, a, b] = flat as TileRenderLayer[];
    assert.deepEqual([a?.opacity, a?.offsetX, a?.parallaxX, a?.variant?.value], [0.25, 11, 0.25, "winter"]);
    assert.equal(b?.visible, false);
  });
});

/**
 * Makes a hidden group.
 *
 * @returns the group, without layers
 */
function group2(): GroupLayer {
  return { kind: "group", id: "hidden", visible: false, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, layers: [] };
}

describe("variants", () => {
  test("show a bound layer only while its value is selected, its dimension's base counting when none is", () => {
    const winter = tiles("w", { variant: { dimension: "season", value: "winter" } });
    const summer = tiles("s", { variant: { dimension: "season", value: "summer" } });
    const bases = new Map([["season", "summer"]]);
    assert.equal(layerShows(winter, new Map([["season", "winter"]]), bases), true);
    assert.equal(layerShows(winter, new Map(), bases), false);
    assert.equal(layerShows(summer, new Map(), bases), true);
    assert.equal(layerShows(tiles("plain", { opacity: 0 }), new Map()), false);
  });
});

describe("bands", () => {
  const layers: RenderLayer[] = [
    tiles("a"),
    tiles("b", { opacity: 0.5 }),
    tiles("c", { parallaxX: 0.5 }),
    tiles("d", { visible: false }),
    { kind: "image", id: "sky", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, image: { base: null }, repeatX: false, repeatY: false },
    tiles("e"),
    tiles("f"),
  ];

  test("join consecutive visible layers that move alike, and split at image layers", () => {
    const steps = planBands(layers, new Map(), null);
    assert.deepEqual(
      steps.map((step) => (step.kind === "band" ? step.band.layers.map((layer) => layer.id).join("") : `[${step.kind === "image" ? step.layer.id : "figures"}]`)),
      ["ab", "c", "[sky]", "ef"],
    );
    assert.equal(steps[0]?.kind === "band" ? steps[0].band.key : "", "a@1|b@0.5");
  });

  test("set a blending layer apart and compose it with its mode", () => {
    const steps = planBands([tiles("a"), tiles("b", { blendMode: "multiply" }), tiles("c"), tiles("d", { blendMode: "add" }), tiles("e", { blendMode: "nonsense" }), tiles("f")], new Map(), null);
    assert.deepEqual(
      steps.map((step) => (step.kind === "band" ? `${step.band.layers.map((layer) => layer.id).join("")}:${step.band.composite}` : "")),
      ["a:source-over", "b:multiply", "c:source-over", "d:lighter", "ef:source-over"],
    );
    assert.equal(compositeOf(undefined), "source-over");
  });

  test("set the highlighted layer apart and dim the others", () => {
    const steps = planBands([tiles("a"), tiles("b"), tiles("c"), tiles("d")], new Map(), "b");
    assert.deepEqual(
      steps.map((step) => (step.kind === "band" ? `${step.band.layers.map((layer) => layer.id).join("")}@${step.band.alpha}` : "")),
      ["a@0.35", "b@1", "cd@0.35"],
    );
  });

  test("ignore a highlight on a hidden or unknown layer", () => {
    const steps = planBands([tiles("a"), tiles("b", { visible: false })], new Map(), "b");
    assert.deepEqual(steps.map((step) => (step.kind === "band" ? step.band.alpha : 0)), [1]);
  });
});

describe("the levels figures stand on", () => {
  /**
   * Writes a plan as text.
   *
   * @param layers - the layers
   * @param levels - the levels
   * @param highlight - the highlighted layer
   * @returns a word per step: the ids of a band, `[id]` of an image layer, `<id>` of figures above a layer
   */
  function plan(layers: readonly RenderLayer[], levels: readonly (string | null)[], highlight: string | null = null): string {
    return planBands(layers, new Map(), highlight, new Map(), new Set(levels))
      .map((step) => (step.kind === "band" ? step.band.layers.map((layer) => layer.id).join("") : step.kind === "image" ? `[${step.layer.id}]` : `<${step.level ?? "top"}>`))
      .join(" ");
  }

  const stack = [tiles("a"), tiles("b"), tiles("c"), tiles("d")];

  test("split the layers around them and nothing else", () => {
    assert.equal(plan(stack, []), "abcd");
    assert.equal(plan(stack, ["b"]), "ab <b> cd");
    assert.equal(plan(stack, ["a", "c"]), "a <a> bc <c> d");
    assert.equal(plan(stack, ["d"]), "abcd <d>");
    assert.equal(plan(stack, [null]), "abcd <top>");
    assert.equal(plan(stack, ["d", null]), "abcd <d> <top>");
  });

  test("lie where their layer is, even when it does not show", () => {
    assert.equal(plan([tiles("a"), tiles("b", { visible: false }), tiles("c")], ["b"]), "a <b> c");
    assert.equal(plan([tiles("a", { visible: false })], ["a"]), "<a>");
  });

  test("pass over a layer the map does not have", () => {
    assert.equal(plan(stack, ["gone"]), "abcd");
    assert.equal(plan([], ["gone", null]), "<top>");
  });

  test("lie above a blended or highlighted layer", () => {
    assert.equal(plan([tiles("a"), tiles("b", { blendMode: "multiply" }), tiles("c")], ["b"]), "a b <b> c");
    assert.equal(plan(stack, ["b"], "b"), "a b <b> cd");
  });

  test("leave the images of a band they do not split as they were", () => {
    const keys = (levels: readonly string[]): string[] => planBands(stack, new Map(), null, new Map(), new Set(levels)).flatMap((step) => (step.kind === "band" ? [step.band.key] : []));
    assert.deepEqual(keys(["d"]), keys([]));
    assert.equal(keys(["b", "c"])[0], keys(["b"])[0]);
  });
});
