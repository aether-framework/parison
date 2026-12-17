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
 * Tests of what a folder lock's hint may say: only the person's own access for someone who may not read the rules,
 * and every team and person for owners and administrators, with the folders above named.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { Folder, FolderAccess } from "../../api/folders.ts";
import { fullAccess, ownAccess } from "./folderAccessTip.ts";

/**
 * Builds a folder.
 *
 * @param id - the id
 * @param parent - the folder it sits in
 * @param fields - what else differs
 * @returns the folder
 */
function folder(id: string, parent: string | null, fields: Partial<Folder> = {}): Folder {
  return { id, parent, name: id, version: 1, viewRestricted: false, changeRestricted: false, canChange: true, ...fields };
}

const CHAPTERS = folder("Chapters", null, { viewRestricted: true });
const OPEN = folder("Open", "Chapters");
const REVIEW = folder("Review", "Open", { changeRestricted: true, canChange: false });

describe("ownAccess", () => {
  it("says what the folder limits and names the limiting folders above, nearest first", () => {
    const own = ownAccess(REVIEW, [CHAPTERS, OPEN, REVIEW]);
    assert.equal(own.viewLimited, false);
    assert.equal(own.changeLimited, true);
    assert.equal(own.canChange, false);
    assert.deepEqual(own.above.map((entry) => entry.name), ["Chapters"]);
  });

  it("says nothing of changing while nothing on the way limits it and the person may change", () => {
    assert.equal(ownAccess(CHAPTERS, [CHAPTERS]).canChange, null);
    assert.equal(ownAccess(folder("Mine", null, { changeRestricted: true }), []).canChange, true);
    assert.equal(ownAccess(folder("Read", null, { viewRestricted: true, canChange: false }), []).canChange, false);
  });

  it("carries no team or person, whatever the folders hold", () => {
    const own = ownAccess(REVIEW, [CHAPTERS, OPEN, REVIEW]);
    assert.deepEqual(Object.keys(own).sort(), ["above", "canChange", "changeLimited", "viewLimited"]);
  });
});

describe("fullAccess", () => {
  const access: FolderAccess = {
    folder: REVIEW,
    view: { restricted: false, teams: [], people: [] },
    change: { restricted: true, teams: [{ id: "t1", name: "Localization" }], people: [{ username: "mara", displayName: "Mara Lindqvist" }] },
    inherited: [CHAPTERS],
  };

  it("lists the teams and people of each side, and the folders above with their rules once read", () => {
    const unread = fullAccess(access, new Map());
    assert.deepEqual(unread.change, { restricted: true, teams: ["Localization"], people: ["Mara Lindqvist"] });
    assert.equal(unread.view.restricted, false);
    assert.equal(unread.above[0]?.view, null);
    const above: FolderAccess = { ...access, folder: CHAPTERS, view: { restricted: true, teams: [], people: [] }, change: { restricted: false, teams: [], people: [] }, inherited: [] };
    const read = fullAccess(access, new Map([["Chapters", above]]));
    assert.deepEqual(read.above[0]?.view, { restricted: true, teams: [], people: [] });
  });
});
