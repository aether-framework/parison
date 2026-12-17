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
 * Tests of the consent page's kept choices: one entry per sign-in, read back exactly, stale or broken entries dropped,
 * and a storage that refuses never breaks the page.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { DRAFT_LIFETIME_MS, forgetConsentDraft, keepConsentDraft, readConsentDraft, type ConsentChoices, type DraftStorage } from "./consentDraft.ts";

/**
 * A storage over a map, like the browser's session storage.
 *
 * @returns the storage and its entries
 */
function memory(): { storage: NonNullable<DraftStorage>; entries: Map<string, string> } {
  const entries = new Map<string, string>();
  const storage: NonNullable<DraftStorage> = {
    get length() {
      return entries.size;
    },
    key: (index) => [...entries.keys()][index] ?? null,
    getItem: (key) => entries.get(key) ?? null,
    setItem: (key, value) => void entries.set(key, value),
    removeItem: (key) => void entries.delete(key),
  };
  return { storage, entries };
}

/** Choices a person made. */
const CHOSEN: ConsentChoices = {
  name: "Claude (Übersetzung)",
  ownParticipant: true,
  mode: "SUGGEST_DELICATE",
  grant: { projects: [{ projectId: "p-1", newWriteTools: false, modules: { "core.translation": { types: [], actions: ["READ", "CHANGE"], scopes: { language: ["ja"] }, suggest: false } } }] },
};

describe("kept consent choices", () => {
  it("read back exactly for their sign-in, and never for another", () => {
    const { storage } = memory();
    keepConsentDraft(storage, "s-1", CHOSEN, 1000);
    assert.deepEqual(readConsentDraft(storage, "s-1", 2000), CHOSEN);
    assert.equal(readConsentDraft(storage, "s-2", 2000), null);
  });

  it("are gone once the sign-in is answered", () => {
    const { storage, entries } = memory();
    keepConsentDraft(storage, "s-1", CHOSEN, 1000);
    forgetConsentDraft(storage, "s-1");
    assert.equal(readConsentDraft(storage, "s-1", 2000), null);
    assert.equal(entries.size, 0);
  });

  it("are dropped when stale, from the future or broken, whichever sign-in is read", () => {
    const { storage, entries } = memory();
    keepConsentDraft(storage, "old", CHOSEN, 0);
    keepConsentDraft(storage, "future", CHOSEN, 10 * DRAFT_LIFETIME_MS);
    entries.set("parison.consent.draft.broken", "{not json");
    entries.set("parison.consent.draft.shape", JSON.stringify({ choices: { name: 3 }, savedAt: 1 }));
    entries.set("unrelated", "kept");
    keepConsentDraft(storage, "fresh", CHOSEN, DRAFT_LIFETIME_MS);
    assert.deepEqual(readConsentDraft(storage, "fresh", DRAFT_LIFETIME_MS + 1), CHOSEN);
    assert.deepEqual([...entries.keys()].sort(), ["parison.consent.draft.fresh", "unrelated"]);
    assert.equal(readConsentDraft(storage, "fresh", 2 * DRAFT_LIFETIME_MS + 1), null);
  });

  it("keep nothing without a storage or a sign-in, and survive a storage that refuses", () => {
    keepConsentDraft(null, "s-1", CHOSEN);
    assert.equal(readConsentDraft(null, "s-1"), null);
    const { storage, entries } = memory();
    keepConsentDraft(storage, "", CHOSEN);
    assert.equal(entries.size, 0);
    const refusing: NonNullable<DraftStorage> = {
      ...storage,
      length: 1,
      key: () => {
        throw new Error("blocked");
      },
      setItem: () => {
        throw new Error("full");
      },
      removeItem: () => {
        throw new Error("blocked");
      },
    };
    assert.doesNotThrow(() => keepConsentDraft(refusing, "s-1", CHOSEN));
    assert.equal(readConsentDraft(refusing, "s-1"), null);
    assert.doesNotThrow(() => forgetConsentDraft(refusing, "s-1"));
  });
});
