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
 * Tests what every scene of a project shares: the size of the game's picture and who stands in for the player,
 * including what holds while nobody chose either and what is kept that this version does not know.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { ASSUMED_PICTURE, offersFrom, pictureFor, pictureIn, playerIn, sizeFrom, withPicture, withPlayer } from "./project.ts";

/** An engine that shows 320 × 180. */
const ACME = { contributor: "acme.engine", data: { format: "acme", title: { en: "Acme", de: "Acme" }, picture: { width: 320, height: 180 } } };

test("with nothing chosen and no engine, scenes assume 16:9 and say so", () => {
  assert.deepEqual(pictureFor({}, []), { size: ASSUMED_PICTURE, from: "assumed", offers: [] });
  assert.equal(ASSUMED_PICTURE.width * 9, ASSUMED_PICTURE.height * 16);
  assert.equal(playerIn({}), undefined);
});

test("an engine's size is taken while the person chose none, and the person's always wins", () => {
  const offers = offersFrom([ACME]);
  assert.deepEqual(pictureFor({}, offers), { size: { width: 320, height: 180 }, from: "engine", offer: offers[0] });
  assert.deepEqual(pictureFor({ picture: { width: 640, height: 480 } }, offers), { size: { width: 640, height: 480 }, from: "person" });
});

test("engines that disagree decide nothing, and each is offered", () => {
  const other = { contributor: "b", data: { format: "b", title: { en: "B" }, picture: { width: 256, height: 224 } } };
  const offers = offersFrom([ACME, other, { contributor: "c", data: { format: "c", title: { en: "C" } } }]);
  assert.equal(offers.length, 3);
  const found = pictureFor({}, offers);
  assert.equal(found.from, "assumed");
  assert.deepEqual(found.from === "assumed" ? found.offers.map((each) => each.format) : [], ["acme", "b"]);
});

test("what cannot be read is no choice, and unreadable descriptions are left out", () => {
  for (const picture of [null, 3, { width: 0, height: 10 }, { width: 1.5, height: 2 }, { width: "4", height: 3 }]) {
    assert.equal(pictureIn({ picture }), undefined);
  }
  assert.equal(playerIn({ player: { document: 7 } }), undefined);
  assert.deepEqual(offersFrom([{ contributor: "x", data: null }, { contributor: "y", data: { title: { en: "Y" } } }]), []);
});

test("changing one setting keeps the other and everything this version does not know", () => {
  const stored = { reading: 14, later: { kept: true }, player: { document: "doc-mira" } };
  const sized = withPicture(stored, { width: 480, height: 270 });
  assert.deepEqual(sized, { ...stored, picture: { width: 480, height: 270 } });
  assert.deepEqual(withPlayer(sized, "doc-jon"), { ...sized, player: { document: "doc-jon" } });
  assert.deepEqual(withPicture(withPlayer(sized, undefined), undefined), { reading: 14, later: { kept: true } });
  assert.equal(withPlayer(stored, "doc-mira"), stored);
});

test("a typed size is whole pixels from 1 to the largest side", () => {
  assert.deepEqual(sizeFrom("480", " 270 "), { width: 480, height: 270 });
  for (const [width, height] of [["", "1"], ["0", "1"], ["1.5", "2"], ["-3", "2"], ["99999", "2"], ["abc", "2"]]) {
    assert.equal(sizeFrom(width ?? "", height ?? ""), undefined);
  }
});
