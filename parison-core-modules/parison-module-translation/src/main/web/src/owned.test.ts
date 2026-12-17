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
 * Tests of the rows another module owns and of speakers that are documents: the model never renames, removes or
 * re-owns an owned row, editing the row beside it leaves it alone, and choosing a speaker writes only who speaks.
 *
 * @remarks
 * The seeded run drives every operation of the table model and the bulk bar in random order, owned rows among the
 * targets, and checks after each step that every owned row is still there with its key and owner, that no row became
 * owned, and that a step aimed at other rows left the owned rows exactly as they were.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { isDeepStrictEqual } from "node:util";

import { seedRange } from "@parison/module-sdk/testing";

import { random } from "./chaos.test-support.ts";
import type { Random } from "./chaos.test-support.ts";
import { applyBulk, BULK_ACTIONS, bulkChange, bulkCounts, revertBulk } from "./editor/bulk/bulk.ts";
import type { BulkChange } from "./editor/bulk/bulk.ts";
import { restoreEntry } from "./editor/rows.ts";
import {
  TableRuleError,
  addLocale,
  confirmText,
  insertEntry,
  isOwned,
  keepTranslations,
  ownerOf,
  parseTable,
  removeEntries,
  removeLocale,
  renameKey,
  renameLocale,
  serializeTable,
  setMaxLength,
  setNote,
  setSourceLocale,
  setSpeaker,
  setSpeakerRef,
  setText,
  speakerRefOf,
} from "./table.ts";
import type { TranslationEntry, TranslationTable } from "./table.ts";

function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

const MIRA = "019a0000-0000-7000-8000-00000000c001";
const BRAM = "019a0000-0000-7000-8000-00000000c002";

/** Mira's name, owned by the characters module. */
const NAME = id(1);
/** A row of the table's own, right beside it. */
const PLAIN = id(2);
/** Mira's description, retired with her. */
const DESCRIPTION = id(3);

function table(): TranslationTable {
  return parseTable({
    sourceLocale: "en",
    locales: ["en", "de"],
    entries: [
      { id: NAME, key: "mira.name", texts: { en: { text: "Mira" } }, owner: { document: MIRA, slot: "name", module: "core.npc" } },
      { id: PLAIN, key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" } }, speaker: "Guard" },
      {
        id: DESCRIPTION,
        key: "mira.description",
        texts: { en: { text: "A smith" } },
        owner: { document: MIRA, slot: "description", module: "core.npc", aside: ["owner-trashed"] },
      },
    ],
  });
}

function entry(source: TranslationTable, entryId: string): TranslationEntry {
  const found = source.entries.find((each) => each.id === entryId);
  assert.ok(found !== undefined, `no entry ${entryId}`);
  return found;
}

function throwsOwned(run: () => unknown): void {
  assert.throws(run, (error: unknown) => error instanceof TableRuleError && error.rule === "ownedRow");
}

describe("owned rows", () => {
  test("reads the owner of a row and nothing for a row of the table's own or a broken owner", () => {
    const source = table();
    assert.deepEqual(ownerOf(entry(source, NAME)), { document: MIRA, slot: "name", module: "core.npc", retired: false, aside: [] });
    assert.deepEqual(ownerOf(entry(source, DESCRIPTION)), { document: MIRA, slot: "description", module: "core.npc", retired: true, aside: ["owner-trashed"] });
    assert.equal(ownerOf(entry(source, PLAIN)), null);
    assert.equal(isOwned(entry(source, PLAIN)), false);
    const broken = parseTable({ sourceLocale: "en", locales: ["en"], entries: [{ id: id(9), key: "x", texts: {}, owner: { module: "core.npc" } }] });
    assert.equal(ownerOf(entry(broken, id(9))), null);
    // A broken owner is still never touched by the model: the server judges what it is.
    assert.equal(isOwned(entry(broken, id(9))), true);
  });

  test("never renames the key of an owned row", () => {
    const source = table();
    throwsOwned(() => renameKey(source, NAME, "mira.first_name"));
    assert.equal(renameKey(source, NAME, "mira.name"), source);
    assert.equal(entry(renameKey(source, PLAIN, "menu.begin"), PLAIN).key, "menu.begin");
  });

  test("never removes an owned row, and removes the rows beside it", () => {
    const source = table();
    const after = removeEntries(source, [NAME, PLAIN, DESCRIPTION]);
    assert.deepEqual(after.entries.map((each) => each.id), [NAME, DESCRIPTION]);
    assert.equal(after.entries[0], source.entries[0]);
    assert.equal(removeEntries(source, [NAME]), source);
  });

  test("never puts an owned row back that is gone, since only its module adds it", () => {
    const source = table();
    const without = { ...source, entries: source.entries.filter((each) => each.id !== NAME) };
    assert.equal(restoreEntry(without, entry(source, NAME), 0), null);
  });

  test("the bulk bar's delete leaves owned rows out of its count and its change", () => {
    const source = table();
    assert.equal(bulkCounts(source, [NAME, PLAIN, DESCRIPTION], "de").delete, 1);
    const after = applyBulk(source, "delete", [NAME, PLAIN, DESCRIPTION], "de");
    assert.deepEqual(after.entries.map((each) => each.id), [NAME, DESCRIPTION]);
  });

  test("editing the row beside an owned row leaves the owned row exactly as it was", () => {
    const source = table();
    const owned = entry(source, NAME);
    let next = setText(source, PLAIN, "de", "Los");
    next = setNote(next, PLAIN, "Main menu");
    next = setSpeaker(next, PLAIN, "Bram");
    next = renameKey(next, PLAIN, "menu.go");
    next = setMaxLength(next, PLAIN, 12);
    assert.equal(entry(next, NAME), owned);
  });

  test("the texts, the note and the speaker of an owned row stay writable", () => {
    const source = table();
    let next = setText(source, NAME, "de", "Mira");
    next = setText(next, NAME, "en", "Mira Stone");
    next = setNote(next, NAME, "Her full name");
    const written = entry(next, NAME);
    assert.equal(written.key, "mira.name");
    assert.deepEqual(ownerOf(written), ownerOf(entry(source, NAME)));
    assert.equal(written.note, "Her full name");
  });
});

describe("speakers that are documents", () => {
  test("choosing a speaker writes who speaks and the name kept beside it, nothing else", () => {
    const source = table();
    const after = setSpeakerRef(source, PLAIN, { document: MIRA, name: "Mira" });
    const before = entry(source, PLAIN);
    const chosen = entry(after, PLAIN);
    assert.equal(speakerRefOf(chosen), MIRA);
    assert.equal(chosen.speaker, "Mira");
    const without = (of: TranslationEntry): Record<string, unknown> =>
      Object.fromEntries(Object.entries(of).filter(([name]) => name !== "speakerRef" && name !== "speaker"));
    assert.deepEqual(without(chosen), without(before));
    const others = (of: TranslationTable): readonly TranslationEntry[] => of.entries.filter((each) => each.id !== PLAIN);
    others(after).forEach((each, at) => assert.equal(each, others(source)[at]));
    assert.deepEqual(Object.keys(after).sort(), Object.keys(source).sort());
    assert.deepEqual((serializeTable(after)["entries"] as Record<string, unknown>[])[1]?.["speakerRef"], { speaker: { document: MIRA } });
  });

  test("choosing the same speaker again changes nothing", () => {
    const once = setSpeakerRef(table(), PLAIN, { document: MIRA, name: "Mira" });
    assert.equal(setSpeakerRef(once, PLAIN, { document: MIRA, name: "Mira" }), once);
  });

  test("a renamed speaker keeps its reference and refreshes the kept name", () => {
    const once = setSpeakerRef(table(), PLAIN, { document: MIRA, name: "Mira" });
    const renamed = setSpeakerRef(once, PLAIN, { document: MIRA, name: "Mira Stone" });
    assert.equal(speakerRefOf(entry(renamed, PLAIN)), MIRA);
    assert.equal(entry(renamed, PLAIN).speaker, "Mira Stone");
  });

  test("a name too long to keep is cut, never refused, so the reference is written", () => {
    const long = "M".repeat(140);
    const after = setSpeakerRef(table(), PLAIN, { document: BRAM, name: long });
    assert.equal(speakerRefOf(entry(after, PLAIN)), BRAM);
    assert.equal(entry(after, PLAIN).speaker?.length, 100);
    const blank = setSpeakerRef(table(), PLAIN, { document: BRAM, name: "  \n " });
    assert.equal(speakerRefOf(entry(blank, PLAIN)), BRAM);
    assert.equal(entry(blank, PLAIN).speaker, "Guard");
  });

  test("letting go of the speaker document keeps the typed name", () => {
    const once = setSpeakerRef(table(), PLAIN, { document: MIRA, name: "Mira" });
    const released = setSpeakerRef(once, PLAIN, null);
    assert.equal(speakerRefOf(entry(released, PLAIN)), null);
    assert.equal(entry(released, PLAIN).speaker, "Mira");
  });

  test("typing another speaker's name lets go of the document; typing the same name keeps it", () => {
    const once = setSpeakerRef(table(), PLAIN, { document: MIRA, name: "Mira" });
    assert.equal(setSpeaker(once, PLAIN, "Mira"), once);
    const typed = setSpeaker(once, PLAIN, "Old Mira");
    assert.equal(speakerRefOf(entry(typed, PLAIN)), null);
    assert.equal(entry(typed, PLAIN).speaker, "Old Mira");
    const cleared = setSpeaker(once, PLAIN, "");
    assert.equal(speakerRefOf(entry(cleared, PLAIN)), null);
    assert.equal(entry(cleared, PLAIN).speaker, undefined);
  });

  test("an owned row can have a speaker document like any row", () => {
    const after = setSpeakerRef(table(), NAME, { document: MIRA, name: "Mira" });
    const named = entry(after, NAME);
    assert.equal(speakerRefOf(named), MIRA);
    assert.equal(named.key, "mira.name");
    assert.deepEqual(ownerOf(named), ownerOf(entry(table(), NAME)));
  });
});

/** One step of the seeded run, with the rows it aims at; `null` targets mean the whole table. */
interface Step {
  readonly label: string;
  readonly targets: readonly string[] | null;
  readonly apply: (current: TranslationTable) => TranslationTable;
}

const KEYS = ["mira.name", "mira.first", "menu.start", "menu.go", "bram.name", "line.a", "line.b", "mira.description"];
const LOCALES = ["en", "de", "ja", "fr"];
const NAMES = ["Mira", "Bram", "Guard", "", "Mira Stone"];

function ids(current: TranslationTable): readonly string[] {
  return current.entries.map((each) => each.id);
}

function step(rng: Random, current: TranslationTable, made: { next: number }, removed: TranslationEntry[], bulks: BulkChange[]): Step {
  const all = ids(current);
  const target = all.length === 0 ? NAME : rng.pick(all);
  const some = all.filter(() => rng.next() < 0.5);
  const locale = rng.pick(current.locales);
  switch (rng.below(16)) {
    case 0:
      return { label: `rename ${target}`, targets: [target], apply: (t) => renameKey(t, target, rng.pick(KEYS)) };
    case 1:
      return { label: `remove ${some.join(",")}`, targets: some, apply: (t) => removeEntries(t, some) };
    case 2: {
      const fresh = id(100 + made.next++);
      return { label: `insert ${fresh}`, targets: [], apply: (t) => insertEntry(t, rng.below(2) === 0 ? null : target, `${rng.pick(KEYS)}.${String(made.next)}`, fresh) };
    }
    case 3:
      return { label: `text ${target} ${locale}`, targets: [target], apply: (t) => setText(t, target, locale, rng.pick(["", "Hallo", "Mira", "Start"]), { draft: rng.below(2) === 0 }) };
    case 4:
      return { label: `note ${target}`, targets: [target], apply: (t) => setNote(t, target, rng.pick(["", "a note"])) };
    case 5:
      return { label: `speaker ${target}`, targets: [target], apply: (t) => setSpeaker(t, target, rng.pick(NAMES)) };
    case 6: {
      const speaker = rng.below(3) === 0 ? null : { document: rng.pick([MIRA, BRAM]), name: rng.pick(NAMES) };
      return { label: `speaker ref ${target}`, targets: [target], apply: (t) => setSpeakerRef(t, target, speaker) };
    }
    case 7:
      return { label: `max ${target}`, targets: [target], apply: (t) => setMaxLength(t, target, rng.below(2) === 0 ? undefined : 1 + rng.below(40)) };
    case 8:
      return { label: `confirm ${target} ${locale}`, targets: [target], apply: (t) => confirmText(t, target, locale) };
    case 9:
      return { label: `keep ${target}`, targets: [target], apply: (t) => keepTranslations(t, target, "Old") };
    case 10: {
      const action = rng.pick(BULK_ACTIONS);
      return {
        label: `bulk ${action} ${some.join(",")}`,
        targets: action === "delete" || action === "speaker" || action === "maxLength" ? some : null,
        apply: (t) => {
          const after = applyBulk(t, action, some, locale, { speaker: rng.pick(NAMES), maxLength: 1 + rng.below(30) });
          bulks.push(bulkChange(t, after));
          return after;
        },
      };
    }
    case 11: {
      const change = bulks.length === 0 ? null : bulks[rng.below(bulks.length)];
      return { label: "undo a bulk", targets: null, apply: (t) => (change === null || change === undefined ? t : revertBulk(t, change).table) };
    }
    case 12: {
      const gone = removed.length === 0 ? null : removed[rng.below(removed.length)];
      return { label: `restore ${gone?.id ?? "-"}`, targets: [], apply: (t) => (gone === null || gone === undefined ? t : (restoreEntry(t, gone, rng.below(5)) ?? t)) };
    }
    case 13: {
      const fresh = rng.pick(LOCALES);
      return { label: `add locale ${fresh}`, targets: null, apply: (t) => addLocale(t, fresh) };
    }
    case 14:
      return { label: `remove locale ${locale}`, targets: null, apply: (t) => removeLocale(t, locale) };
    default:
      return rng.below(2) === 0
        ? { label: `rename locale ${locale}`, targets: null, apply: (t) => renameLocale(t, locale, rng.pick(LOCALES)) }
        : { label: `source locale ${locale}`, targets: null, apply: (t) => setSourceLocale(t, locale) };
  }
}

describe("seeded: no edit changes an owned row's key, owner or existence", () => {
  /** The seeds: 1 to 300 in the long run, the first 40 of them in the gate. */
  const SEEDS = seedRange(1, 300, 40);
  const STEPS = 80;
  for (const seed of SEEDS) {
    test(`seed ${String(seed)}`, () => {
      const rng = random(seed);
      const start = table();
      const owned = start.entries.filter(isOwned).map((each) => ({ id: each.id, key: each.key, owner: each["owner"] }));
      let current = start;
      const made = { next: 0 };
      const removed: TranslationEntry[] = [];
      const bulks: BulkChange[] = [];
      const log: string[] = [];
      for (let at = 0; at < STEPS; at++) {
        const next = step(rng, current, made, removed, bulks);
        log.push(next.label);
        let after: TranslationTable;
        try {
          after = next.apply(current);
        } catch (error) {
          if (!(error instanceof TableRuleError)) {
            throw error;
          }
          after = current;
        }
        const where = `seed ${String(seed)}, step ${String(at + 1)}\n${log.map((line, index) => `${String(index + 1)}. ${line}`).join("\n")}`;
        for (const row of owned) {
          const kept = after.entries.find((each) => each.id === row.id);
          assert.ok(kept !== undefined, `the owned row ${row.key} is gone\n${where}`);
          assert.equal(kept.key, row.key, `the owned row's key changed\n${where}`);
          assert.ok(isDeepStrictEqual(kept["owner"], row.owner), `the owned row's owner changed\n${where}`);
          const before = current.entries.find((each) => each.id === row.id);
          if (next.targets !== null && !next.targets.includes(row.id)) {
            assert.equal(kept, before, `a step aimed at other rows changed the owned row ${row.key}\n${where}`);
          }
        }
        assert.equal(after.entries.filter(isOwned).length, owned.length, `a row became owned\n${where}`);
        for (const gone of current.entries) {
          if (!after.entries.some((each) => each.id === gone.id)) {
            removed.push(gone);
          }
        }
        current = after;
      }
    });
  }
});
