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
 * Tests of how documents and places come to the front of the tab row: documents get tabs of their own, places share
 * one preview tab; which tabs the tab menu's closes close, how pinning reorders the row, and which tab comes to the
 * front after a close.
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { bringToFront, nextInFront, nothingToClose, pinTab, tabsToClose } from "./tabRow.ts";

describe("tabsToClose", () => {
  const row = ["d1", "d2", "d3", "d4"];
  const none = new Set<string>();
  const clean = (): boolean => false;

  it("closes the others, those to the left, those to the right and all, in the row's order", () => {
    assert.deepEqual(tabsToClose(row, none, "d2", "others", clean), ["d1", "d3", "d4"]);
    assert.deepEqual(tabsToClose(row, none, "d3", "left", clean), ["d1", "d2"]);
    assert.deepEqual(tabsToClose(row, none, "d2", "right", clean), ["d3", "d4"]);
    assert.deepEqual(tabsToClose(row, none, "d2", "all", clean), row);
  });

  it("leaves pinned tabs open", () => {
    const pinned = new Set(["d1"]);
    assert.deepEqual(tabsToClose(row, pinned, "d2", "others", clean), ["d3", "d4"]);
    assert.deepEqual(tabsToClose(row, pinned, "d3", "left", clean), ["d2"]);
    assert.deepEqual(tabsToClose(row, pinned, "d2", "all", clean), ["d2", "d3", "d4"]);
  });

  it("closes only the tabs without unsaved changes for 'saved'", () => {
    assert.deepEqual(tabsToClose(row, new Set(["d4"]), "d1", "saved", (key) => key === "d2"), ["d1", "d3"]);
  });

  it("closes nothing for a tab that is not open", () => {
    assert.deepEqual(tabsToClose(row, none, "d9", "left", clean), []);
    assert.deepEqual(tabsToClose(row, none, "d9", "right", clean), []);
  });
});

describe("nothingToClose", () => {
  it("says there are no such tabs, that they are pinned, or that they have unsaved changes", () => {
    assert.equal(nothingToClose(["d1", "d2"], new Set(), "d1", "left", () => false), "none");
    assert.equal(nothingToClose(["d1"], new Set(), "d1", "others", () => false), "none");
    assert.equal(nothingToClose(["d1", "d2"], new Set(["d1"]), "d2", "left", () => false), "pinned");
    assert.equal(nothingToClose(["d1", "d2"], new Set(["d1"]), "d2", "saved", (key) => key === "d2"), "unsaved");
    assert.equal(nothingToClose(["d1", "d2"], new Set(), "d1", "right", () => false), null);
  });
});

describe("pinTab", () => {
  it("moves a pinned tab to the end of the pinned ones and an unpinned one right after them", () => {
    const pinned = pinTab({ tabs: ["d1", "d2", "d3"], pinned: ["d1"] }, "d3", true);
    assert.deepEqual(pinned, { tabs: ["d1", "d3", "d2"], pinned: ["d1", "d3"] });
    assert.deepEqual(pinTab(pinned, "d1", false), { tabs: ["d3", "d1", "d2"], pinned: ["d3"] });
  });

  it("changes nothing for a tab already in that state or not open, and drops pins without a tab", () => {
    const row = { tabs: ["d1", "d2"], pinned: ["d1"] };
    assert.equal(pinTab(row, "d1", true), row);
    assert.equal(pinTab(row, "d2", false), row);
    assert.equal(pinTab(row, "d9", true), row);
    assert.deepEqual(pinTab({ tabs: ["d1", "d2"], pinned: ["gone"] }, "d2", true), { tabs: ["d2", "d1"], pinned: ["d2"] });
  });
});

describe("nextInFront", () => {
  it("brings the nearest tab after the one in front, else the nearest before it", () => {
    assert.equal(nextInFront(["d1", "d2", "d3", "d4"], new Set(["d2", "d3"]), "d2"), "d4");
    assert.equal(nextInFront(["d1", "d2", "d3"], new Set(["d2", "d3"]), "d3"), "d1");
  });

  it("changes nothing when the tab in front stays, and finds nothing when every tab closes", () => {
    assert.equal(nextInFront(["d1", "d2"], new Set(["d2"]), "d1"), undefined);
    assert.equal(nextInFront(["d1", "d2"], new Set(["d1", "d2"]), "d1"), undefined);
    assert.equal(nextInFront(["d1"], new Set(["d1"]), undefined), undefined);
  });
});

describe("bringToFront", () => {
  it("gives a document a tab of its own at the end and leaves the preview alone", () => {
    assert.deepEqual(bringToFront({ tabs: ["place:members", "d1"], preview: "place:members" }, "d2"), {
      tabs: ["place:members", "d1", "d2"],
      preview: "place:members",
    });
  });

  it("puts the next place in the preview tab, where the place before it was", () => {
    const first = bringToFront({ tabs: ["d1"], preview: null }, "place:members");
    assert.deepEqual(first, { tabs: ["d1", "place:members"], preview: "place:members" });
    const withDocument = bringToFront(first, "d2");
    assert.deepEqual(bringToFront(withDocument, "place:places/acme.tilemap/palettes"), {
      tabs: ["d1", "place:places/acme.tilemap/palettes", "d2"],
      preview: "place:places/acme.tilemap/palettes",
    });
  });

  it("never replaces a place the person kept, and keeps the row of a key that has a tab", () => {
    const kept = { tabs: ["d1", "place:members"], preview: null };
    assert.deepEqual(bringToFront(kept, "place:languages"), { tabs: ["d1", "place:members", "place:languages"], preview: "place:languages" });
    const row = { tabs: ["d1", "place:members", "place:languages"], preview: "place:languages" };
    assert.equal(bringToFront(row, "place:members"), row);
    assert.equal(bringToFront(row, "d1"), row);
  });

  it("appends the place when the preview it remembers has no tab any more", () => {
    assert.deepEqual(bringToFront({ tabs: ["d1"], preview: "place:members" }, "place:export"), { tabs: ["d1", "place:export"], preview: "place:export" });
  });
});
