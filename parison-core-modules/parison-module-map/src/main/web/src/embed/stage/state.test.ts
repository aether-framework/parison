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
 * Tests of the rules that turn what an embedder asks of a stage into what it shows: the order of the three things that
 * decide whether a layer shows, what the map does not have, and that nothing here can write.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { describe, test } from "node:test";
import { fileURLToPath } from "node:url";

import { readHead } from "../../model/head.ts";
import type { MapHeadJson } from "../../model/head.ts";
import type { StageState } from "../../stage-api/state.ts";
import { MAP_CONTENT } from "../../view/fixture.test-support.ts";
import { askedOf, lookOf, settingsOf, stateKey } from "./state.ts";
import type { SettingContribution } from "./state.ts";

/**
 * Reads a map with layers of every case: hidden ones, one in a hidden group, and bound ones.
 *
 * @returns the head
 */
function head(): MapHeadJson {
  const read = readHead({
    ...MAP_CONTENT.head,
    layers: [
      { id: "terrain", kind: "GROUP", name: "Terrain", layers: [{ id: "ground", kind: "TILES", name: "Ground", width: 40, height: 40 }] },
      { id: "cellar", kind: "GROUP", name: "Cellar", visible: false, layers: [{ id: "barrels", kind: "TILES", name: "Barrels", width: 40, height: 40 }] },
      { id: "lanterns", kind: "TILES", name: "Lanterns", visible: false, width: 40, height: 40 },
      { id: "snow", kind: "TILES", name: "Snow", visible: false, width: 40, height: 40, variant: { dimension: "season", value: "winter" } },
      { id: "flowers", kind: "TILES", name: "Flowers", width: 40, height: 40, variant: { dimension: "season", value: "summer" } },
    ],
  });
  assert.ok(read !== null);
  return read;
}

/**
 * Names the layers without groups that a stage shows.
 *
 * @param layers - the stage's `layers`
 * @param state - the stage's `state`
 * @returns their ids
 */
function shown(layers: "all" | readonly string[], state?: StageState): string[] {
  return [...lookOf(head(), layers, askedOf(stateKey(state))).shown].filter((id) => id !== "terrain" && id !== "cellar");
}

describe("which layers show", () => {
  test("without a state it is the map as it is, with every base", () => {
    assert.deepEqual(shown("all"), ["ground", "flowers"]);
  });

  test("the list goes first, then what is shown or hidden, then the variant", () => {
    assert.deepEqual(shown(["lanterns"]), ["lanterns"]);
    assert.deepEqual(shown(["lanterns"], { show: { lanterns: false, ground: true } }), ["ground"]);
    assert.deepEqual(shown("all", { show: { lanterns: true, ground: false } }), ["lanterns", "flowers"]);
    assert.deepEqual(shown("all", { show: { snow: true } }), ["ground", "flowers"]);
    assert.deepEqual(shown("all", { variant: { season: "winter" } }), ["ground"]);
    assert.deepEqual(shown("all", { variant: { season: "winter" }, show: { snow: true } }), ["ground", "snow"]);
  });

  test("a layer in a hidden group shows once its group does", () => {
    assert.deepEqual(shown("all", { show: { barrels: true } }), ["ground", "flowers"]);
    assert.deepEqual(shown("all", { show: { cellar: true } }), ["ground", "barrels", "flowers"]);
  });

  test("what the map does not have is named once and the rest is shown", () => {
    const look = lookOf(head(), "all", askedOf(stateKey({ variant: { season: "spring", weather: "rain" }, show: { gone: true, lanterns: true } })));
    assert.deepEqual(look.problems, ['the variant "season" has no value "spring"', 'there is no variant "weather"', 'there is no layer "gone"']);
    assert.equal(look.selection.get("season"), "summer");
    assert.ok(look.shown.has("lanterns"));
    assert.deepEqual([...look.chosen], []);
  });

  test("reading a state leaves the map's head as it was", () => {
    const own = head();
    const before = JSON.stringify(own);
    lookOf(own, ["ground"], askedOf(stateKey({ variant: { season: "winter" }, show: { ground: false, cellar: true } })));
    assert.equal(JSON.stringify(own), before);
  });
});

describe("whether two states say the same", () => {
  test("neither the order nor what is left out counts", () => {
    assert.equal(stateKey({ variant: { a: "1", b: "2" }, show: {} }), stateKey({ variant: { b: "2", a: "1" } }));
    assert.equal(stateKey(undefined), stateKey({ moment: {} }));
    assert.notEqual(stateKey({ moment: { minute: 0 } }), stateKey(undefined));
    assert.notEqual(stateKey({ show: { a: true } }), stateKey({ show: { a: false } }));
  });

  test("a state from a damaged document is read as far as it makes sense", () => {
    const broken = { variant: { season: 3 }, show: [true], settings: { x: {} }, moment: { day: Number.NaN, minute: "late", flags: { won: 1, lost: true } } } as unknown as StageState;
    assert.equal(stateKey(broken), stateKey({ moment: { flags: { lost: true } } }));
    assert.equal(stateKey(null as unknown as StageState), stateKey(undefined));
    assert.equal(stateKey("winter" as unknown as StageState), stateKey(undefined));
  });

  test("names that mean something to JavaScript are names like any other", () => {
    const state = JSON.parse('{"show":{"__proto__":true,"constructor":false}}') as StageState;
    assert.deepEqual([...askedOf(stateKey(state)).show], [["__proto__", true], ["constructor", false]]);
  });
});

describe("the settings overlays read", () => {
  /** The contributed settings of two modules. */
  const contributions = [
    { key: "acme.light:time", id: "time", module: { id: "acme.light" }, value: { kind: "choice", title: "time", initial: "day", choices: [{ value: "day", title: "day" }, { value: "night", title: "night" }] } },
    { key: "acme.light:glow", id: "glow", module: { id: "acme.light" }, value: { kind: "switch", title: "glow", initial: true } },
    { key: "acme.npc:names", id: "names", module: { id: "acme.npc" }, value: { kind: "switch", title: "names", initial: false } },
  ] as unknown as readonly SettingContribution[];

  test("each module has its own, what is left out at its initial value", () => {
    const { byModule, problems } = settingsOf(contributions, askedOf(stateKey({ settings: { "acme.light:time": "night" } })));
    assert.deepEqual(byModule.get("acme.light"), { time: "night", glow: true });
    assert.deepEqual(byModule.get("acme.npc"), { names: false });
    assert.deepEqual(problems, []);
  });

  test("a value that does not fit and a setting nobody contributes are named, and the initial value stays", () => {
    const { byModule, problems } = settingsOf(contributions, askedOf(stateKey({ settings: { "acme.light:time": "dusk", "acme.light:glow": "on", "acme.gone:x": true } })));
    assert.deepEqual(byModule.get("acme.light"), { time: "day", glow: true });
    assert.deepEqual(problems, ['there is no view setting "acme.gone:x"', 'the view setting "acme.light:glow" can\'t be "on"', 'the view setting "acme.light:time" can\'t be "dusk"']);
  });
});

describe("the stage has no way to write", () => {
  test("none of its files imports the person's view state, an editing session or a save", () => {
    const folder = fileURLToPath(new URL(".", import.meta.url));
    const files = ["../MapStageEmbed.tsx", "../partsLoader.ts", ...readdirSync(folder).filter((name) => /\.tsx?$/.test(name) && !name.includes(".test"))];
    assert.ok(files.length > 10);
    for (const file of files) {
      const source = readFileSync(new URL(file, import.meta.url), "utf8");
      const names = [...source.matchAll(/^import [^;]*?;/gms)].map((match) => match[0]).join("\n");
      assert.doesNotMatch(names, /useViewState|\/edit\/|useModuleDocument|[sS]ession|\bsave/, file);
    }
  });
});
