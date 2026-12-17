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
 * Chaos tests of the whole-document store: two or three people with real stores edit one tileset or one translation
 * table on a shared fake server while requests and notifications are delayed, reordered, dropped and failed, pages
 * are reloaded, backups restored and stores held; a reference model checks after every step that nobody's value
 * disappears without their decision, that no save writes over a value its person never saw, that undo touches only
 * the person's own work, and at the end that everyone comes to rest with the same content.
 *
 * @remarks
 * The sweeps run fixed seeds (a fixed share of them in the gate, all of them in the long run) and print, for every
 * kind of failure, its seeds and one run shrunk to the fewest steps.
 * Every defect a sweep found has a named test below with its shrunk steps, which replays the same run every time.
 * A failure message carries everything needed to replay it: the document, the number of people, the seed and the
 * steps, for `run(config, steps)`.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "../../testing/seeds.ts";
import { TABLE, TABLE_WITH_LISTS, TILESET, type ChaosDocument, type EditSpec } from "./docs.ts";
import { describeFailure, run, shrinkRun, type Op, type RunConfig, type RunStats, type Situation } from "./harness.ts";

/** How many seeds every sweep runs in the long run. */
const SWEEP = 200;

/** The seeds of every sweep: 1 to {@link SWEEP} in the long run, the first 40 of them in the gate. */
const SEEDS = seedRange(1, SWEEP, 40);

/** Names the seeds of a sweep in its title. */
const SWEPT = seedsTitle(SEEDS, SWEEP);

/**
 * The situations the steered sweeps stay away from, each with a defect of its own and a named test below: repeated
 * ids, and going on working while a revert waits for the server.
 */
const STEERED: readonly Situation[] = ["repeatedIds", "editDuringRevert"];

/**
 * A seed of the translation table sweep about saves without an answer that shows a known limit: an entry one person
 * removed and put back can land on the other side of a neighbor they moved meanwhile, which turns the moved order
 * round. It is a defect of merging orders, not of saves without an answer.
 */
const ORDER_TURNED: readonly number[] = [131];

/** The steps of every run of a sweep, before everyone is driven to rest. */
const STEPS = 60;

/**
 * Runs the seeds of a sweep and fails with every kind of failure found.
 *
 * @param document - the document the people edit
 * @param avoid - the situations the generator stays away from
 * @param twoTabs - whether the first person has the document open in two tabs
 * @param unsettled - whether people take changes back and leave while a save of theirs has no answer
 * @param orderTurned - the seeds known to lose an order; each must still show exactly that, so that a fix is noticed here
 * @returns a promise that settles when every seed ran; it rejects with the failures
 */
async function sweep(document: ChaosDocument, avoid: readonly Situation[], twoTabs = false, unsettled = false, orderTurned: readonly number[] = []): Promise<void> {
  const kinds = new Map<string, { readonly seeds: number[]; readonly report: string }>();
  for (const seed of SEEDS) {
    const config: RunConfig = { seed, document, clients: seed % 3 === 0 ? 3 : 2, steps: STEPS, avoid, twoTabs, unsettled };
    const result = await run(config);
    if (orderTurned.includes(seed)) {
      assert.equal(result.failure?.kind, "I1 (order)", `seed ${String(seed)} shows its known limit`);
      continue;
    }
    if (result.failure === null) {
      continue;
    }
    const known = kinds.get(result.failure.kind);
    if (known !== undefined) {
      known.seeds.push(seed);
    } else {
      kinds.set(result.failure.kind, { seeds: [seed], report: describeFailure(config, await shrinkRun(config, result, 400)) });
    }
  }
  if (kinds.size > 0) {
    const failed = [...kinds.values()].reduce((sum, kind) => sum + kind.seeds.length, 0);
    assert.fail(
      `${String(failed)} of ${String(SEEDS.length)} seeds broke an invariant, in ${String(kinds.size)} kinds:\n\n`
        + [...kinds].map(([kind, found]) => `[${kind}] seeds ${found.seeds.join(", ")}; the first, shrunk:\n${found.report}`).join("\n\n"),
    );
  }
}

/**
 * Replays a run and fails with its failure.
 *
 * @param document - the document
 * @param clients - how many people
 * @param seed - the seed of the choices made when everyone is driven to rest
 * @param ops - the steps
 * @param twoTabs - whether the first person has the document open in two tabs; the second tab's index follows the
 *   people's
 * @returns a promise that settles when the run held; it rejects with the failure
 */
async function replay(document: ChaosDocument, clients: 2 | 3, seed: number, ops: readonly Op[], twoTabs = false): Promise<void> {
  const config: RunConfig = { seed, document, clients, steps: 0, twoTabs };
  const result = await run(config, ops);
  if (result.failure !== null) {
    assert.fail(describeFailure(config, result));
  }
}

/**
 * Writes an edit step.
 *
 * @param c - the person
 * @param edit - the edit
 * @returns the step
 */
function edit(c: number, edit: EditSpec): Op {
  return { t: "edit", c, edit };
}

/**
 * Writes the step that delivers one waiting request or notification.
 *
 * @param pick - which of the waiting ones, in the order they were sent
 * @returns the step
 */
function deliver(pick: number): Op {
  return { t: "net", action: "deliver", pick };
}

describe("the chaos itself", () => {
  test("a run sees stored and refused saves, conflicts, decisions, restored backups and faults", async () => {
    const totals: RunStats = { saves: 0, refused: 0, conflicts: 0, decisions: 0, locked: 0, retyped: 0, restores: 0, reviews: 0, discards: 0, faults: 0, handovers: 0 };
    for (let seed = 1; seed <= 40; seed++) {
      const result = await run({ seed, document: seed % 2 === 0 ? TABLE : TILESET, clients: seed % 3 === 0 ? 3 : 2, steps: STEPS });
      for (const key of Object.keys(totals) as (keyof RunStats)[]) {
        totals[key] += result.stats[key];
      }
    }
    for (const [key, least] of Object.entries({ saves: 100, refused: 30, conflicts: 40, decisions: 40, restores: 15, reviews: 1, faults: 80 })) {
      assert.ok(totals[key as keyof RunStats] >= least, `40 runs saw only ${String(totals[key as keyof RunStats])} ${key}, fewer than ${String(least)}: the chaos went quiet`);
    }
  });

  test("the same seed gives the same run", async () => {
    const config: RunConfig = { seed: 7, document: TILESET, clients: 3, steps: STEPS };
    const first = await run(config);
    const second = await run(config);
    assert.deepEqual(second.ops, first.ops);
    assert.deepEqual(second.stats, first.stats);
    assert.deepEqual((await run(config, first.ops)).failure, first.failure);
  });
});

describe("chaos sweeps", () => {
  test(`a tileset survives ${String(STEPS)} steps for ${SWEPT}`, async () => {
    await sweep(TILESET, []);
  });

  test(`a translation table survives ${String(STEPS)} steps for ${SWEPT}`, async () => {
    await sweep(TABLE, []);
  });

  test(`a tileset survives ${SWEPT} away from the situations with known defects`, async () => {
    await sweep(TILESET, STEERED);
  });

  test(`a translation table survives ${SWEPT} away from the situations with known defects`, async () => {
    await sweep(TABLE, STEERED);
  });

  test(`a tileset one person has open in two tabs survives ${SWEPT}`, async () => {
    await sweep(TILESET, [...STEERED, "editDuringHandover"], true);
  });

  test(`a translation table one person has open in two tabs survives ${SWEPT}`, async () => {
    await sweep(TABLE, [...STEERED, "editDuringHandover"], true);
  });

  test(`what people take back in a tileset while its save has no answer stays taken back for ${SWEPT}`, async () => {
    await sweep(TILESET, STEERED, false, true);
  });

  test(`what people take back in a translation table while its save has no answer stays taken back for ${SWEPT}`, async () => {
    await sweep(TABLE, STEERED, false, true, ORDER_TURNED);
  });

  test(`what one person takes back in two tabs of a tileset while its save has no answer stays taken back for ${SWEPT}`, async () => {
    await sweep(TILESET, STEERED, true, true);
  });

  test(`what one person takes back in two tabs of a translation table while its save has no answer stays taken back for ${SWEPT}`, async () => {
    await sweep(TABLE, STEERED, true, true);
  });

  test(`lists that are created in two tabs of a translation table survive ${SWEPT}`, async () => {
    await sweep(TABLE_WITH_LISTS, STEERED, true);
  });

  test(`lists that are created in two tabs of a translation table while a save has no answer survive ${SWEPT}`, async () => {
    await sweep(TABLE_WITH_LISTS, STEERED, true, true);
  });
});

/**
 * The seeds in which a person takes a document over, discards the offered backup in the new tab, and the old tab still
 * shows what it held: the steered run of a table, and the one about saves without an answer of a tileset.
 */
const DISCARDED_IN_THE_NEW_TAB: readonly RunConfig[] = [
  { seed: 2_000_494, document: TABLE, clients: 2, steps: STEPS, avoid: [...STEERED, "editDuringHandover"], twoTabs: true },
  { seed: 2_000_605, document: TILESET, clients: 2, steps: STEPS, avoid: STEERED, twoTabs: true, unsettled: true },
];

/**
 * The seeds in which a person creates a list in the old tab, decides about it in the new one, and goes on with the list
 * in the old tab: what differs from the saved content is the same place both times, with more in it the second time.
 */
const LIST_GOES_ON_IN_THE_OLD_TAB: readonly RunConfig[] = [
  { seed: 749, document: TABLE_WITH_LISTS, clients: 2, steps: STEPS, avoid: STEERED, twoTabs: true },
  { seed: 1871, document: TABLE_WITH_LISTS, clients: 2, steps: STEPS, avoid: STEERED, twoTabs: true },
  { seed: 637, document: TABLE_WITH_LISTS, clients: 2, steps: STEPS, avoid: STEERED, twoTabs: true, unsettled: true },
  { seed: 1265, document: TABLE_WITH_LISTS, clients: 2, steps: STEPS, avoid: STEERED, twoTabs: true, unsettled: true },
];

describe("found by the chaos", () => {
  for (const config of LIST_GOES_ON_IN_THE_OLD_TAB) {
    test(`what the old tab adds to a list it created is not lost with the decision about the list, seed ${String(config.seed)}`, async () => {
      const result = await run(config);
      assert.equal(result.failure, null, describeFailure(config, result));
    });
  }

  for (const config of DISCARDED_IN_THE_NEW_TAB) {
    test(`a backup discarded in the new tab stays discarded while the old one still shows it, seed ${String(config.seed)}`, async () => {
      const result = await run(config);
      assert.equal(result.failure, null, describeFailure(config, result));
    });
  }

  for (const typed of ["before", "after"] as const) {
    test(`what the old tab typed beyond an offered backup, ${typed} the new tab discarded it, is not lost`, async () => {
      // ada's first tab waits for a read while she types, so her second tab takes the document over without it and is
      // offered her first text. She types a German text into the old tab, too, and discards the offer in the new one:
      // only the English text, which she was offered, may go.
      const e1 = ["entries", { id: "e1" }, "texts"] as const;
      const beyond = [edit(0, { k: "set", ensure: true, path: [...e1, "de"], value: "t1002" }), { t: "tick", ms: 800 }] as const;
      const discard = { t: "discard", c: 2 } as const;
      await replay(TABLE, 2, 1, [
        { t: "refresh", c: 0 },
        edit(0, { k: "set", ensure: true, path: [...e1, "en"], value: "t1001" }),
        { t: "tick", ms: 800 },
        { t: "claim", c: 2 },
        { t: "tick", ms: 8_000 },
        ...(typed === "before" ? [...beyond, discard] : [discard, ...beyond]),
      ], true);
    });
  }

  test("a restored backup never replaces the newer value of an open conflict", async () => {
    // ada types 1000 and reloads; ben saves 1009; ada types 1016 into the new page and then restores the backup.
    // Her 1016 met ben's 1009 as a conflict; the backup's 1000 must not take its place unseen.
    const probability = ["tiles", { id: 1, key: "id" }, "probability"] as const;
    await replay(TILESET, 2, 85, [
      edit(0, { k: "set", path: probability, value: 1000 }),
      { t: "reload", c: 0, save: false },
      edit(1, { k: "set", path: probability, value: 1009 }),
      edit(0, { k: "set", path: probability, value: 1016 }),
    ]);
  });

  test("a value typed over a backup's value before restoring it survives closing the page", async () => {
    // ben restores a backup over a text he typed again meanwhile: the backup's text is held as his, the newer one
    // stands in the content, unsaved. Closing the page must keep both, also the newer one.
    const de = ["entries", { id: "e1" }, "texts", "de"] as const;
    const en = ["entries", { id: "e1" }, "texts", "en"] as const;
    await replay(TABLE, 3, 1662, [
      edit(1, { k: "set", path: de, value: "t1003" }),
      edit(0, { k: "set", path: en, value: "t1004" }),
      { t: "tick", ms: 800 },
      { t: "net", action: "forbidden", pick: 1 },
      edit(1, { k: "set", path: en, value: "t1015" }),
      deliver(0),
      { t: "tick", ms: 20_000 },
      { t: "net", action: "network", pick: 2 },
      { t: "net", action: "drop", pick: 4 },
      { t: "net", action: "drop", pick: 1 },
      deliver(0),
      { t: "reload", c: 1, save: true },
      { t: "restore", c: 1 },
      deliver(0),
      deliver(0),
      { t: "net", action: "server", pick: 0 },
      edit(1, { k: "set", path: en, value: "t1048" }),
      deliver(0),
      { t: "reload", c: 1, save: false },
    ]);
  });

  test("two conflicts inside an element the other side then removes both keep the person's values", async () => {
    // ada and ben each type the French and the German text of one entry; ada's save is stored first, so ben has two
    // conflicts. Then ada removes the entry. ben's conflict about the removed entry must hold both of his texts.
    const fr = ["entries", { id: "e1" }, "texts", "fr"] as const;
    const de = ["entries", { id: "e1" }, "texts", "de"] as const;
    await replay(TABLE, 2, 68, [
      edit(0, { k: "set", path: fr, value: "t1000" }),
      edit(1, { k: "set", path: fr, value: "t1002" }),
      edit(0, { k: "set", path: de, value: "t1004" }),
      edit(1, { k: "set", path: de, value: "t1005" }),
      { t: "tick", ms: 30_000 },
      deliver(2),
      edit(0, { k: "del", path: ["entries", { id: "e1" }] }),
    ]);
  });

  test("a refused save is not shown as failed once nothing is unsaved", async () => {
    // cyd keeps her key at a conflict; it repeats the key of an entry ada added, and the server refuses the save. She
    // takes the server's content in the review. Nothing is unsaved then, and the store must not go on showing a failure.
    const entry = (id: string): readonly ["entries", { readonly id: string }] => ["entries", { id }];
    await replay(TABLE, 3, 12, [
      edit(2, { k: "del", path: entry("e2") }),
      edit(0, { k: "set", path: [...entry("e1"), "texts", "en"], value: "t1002" }),
      edit(1, { k: "set", path: [...entry("e1"), "note"], value: "t1003" }),
      edit(2, { k: "set", path: [...entry("e1"), "note"], value: "t1006" }),
      edit(0, { k: "set", path: [...entry("e2"), "key"], value: "menu.save" }),
      edit(0, { k: "add", path: ["entries"], key: "id", at: 4, element: { id: "n1012", key: "menu.load", texts: { en: "t1013" }, note: "" } }),
      edit(2, { k: "set", path: [...entry("e1"), "texts", "en"], value: "t1016" }),
      edit(1, { k: "del", path: entry("e2") }),
      edit(1, { k: "set", path: [...entry("e3"), "key"], value: "menu.back" }),
      edit(2, { k: "set", path: [...entry("e1"), "texts", "fr"], value: "t1019" }),
      edit(2, { k: "set", path: [...entry("e3"), "key"], value: "menu.load" }),
    ]);
  });

  test("a stored save whose answer was lost is not added a second time after someone edited what it added", async () => {
    // ben adds a collision shape; the server stores it, the answer is lost. cyd reads the shape and moves it. ben's
    // store tries again, meets cyd's save, and must not add his shape a second time under a new number.
    await replay(TILESET, 3, 1182, [
      edit(1, { k: "addShape", tile: 3, id: 1, name: "s1005", x: 1006 }),
      edit(0, { k: "addShape", tile: 1, id: 1, name: "s1015", x: 1016 }),
      edit(2, { k: "set", path: ["tiles", { id: 3, key: "id" }, "properties", { id: "solid", key: "name" }, "value"], value: "t1017" }),
      { t: "tick", ms: 800 },
      { t: "net", action: "drop", pick: 1 },
      { t: "net", action: "process", pick: 4 },
      { t: "net", action: "drop", pick: 0 },
      deliver(0),
      { t: "net", action: "network", pick: 0 },
      { t: "net", action: "network", pick: 0 },
      { t: "net", action: "network", pick: 0 },
      deliver(0),
      edit(2, { k: "set", path: ["tiles", { id: 3, key: "id" }, "collision", "objects", { id: 1, key: "tmxId" }, "x"], value: 1028 }),
    ]);
  });

  test("a backup whose changes a closed page still saved is not added a second time by restoring it", async () => {
    // ada adds a collision shape and reloads; the closed page's save reaches the server afterwards. In the new page she
    // moves the shape, then restores the backup, which holds the same shape as an addition: it must not come twice.
    await replay(TILESET, 3, 156, [
      { t: "reload", c: 1, save: false },
      edit(0, { k: "addShape", tile: 1, id: 1, name: "s1006", x: 1007 }),
      { t: "tick", ms: 30_000 },
      { t: "reload", c: 0, save: false },
      deliver(2),
      deliver(3),
      deliver(1),
      deliver(0),
      deliver(1),
      edit(0, { k: "set", path: ["tiles", { id: 1, key: "id" }, "collision", "objects", { id: 1, key: "tmxId" }, "x"], value: 1031 }),
    ]);
  });

  test("undoing a removal after taking the other version does not add the element's old shapes beside the saved ones", async () => {
    // ada moves a shape of tile 2 and saves; ben, who has not read that, removes tile 2. His save is refused, the
    // conflict shows ada's tile, and he takes it. His undo of the removal must not add the shape as he knew it as a
    // second shape beside the one ada moved.
    const tile = ["tiles", { id: 2, key: "id" }] as const;
    await replay(TILESET, 2, 1, [
      edit(0, { k: "set", path: [...tile, "collision", "objects", { id: 1, key: "tmxId" }, "x"], value: 1031 }),
      edit(1, { k: "del", path: tile }),
      { t: "flush", c: 0 },
      deliver(0),
      { t: "flush", c: 1 },
      deliver(2),
      deliver(2),
      { t: "decide", c: 1, choice: "theirs", pick: 0 },
      { t: "undo", c: 1 },
    ]);
  });

  test("a move made after a save timed out is not lost when the save was stored after all", async () => {
    // ben adds an entry; the save gets no answer within the bound and is stored later. He moves the entry up. Nobody
    // else does anything; the move must reach the server.
    await replay(TABLE, 2, 630, [
      edit(1, { k: "add", path: ["entries"], key: "id", at: 3, element: { id: "n1007", key: "key.1008", texts: { en: "t1009" }, note: "x" } }),
      { t: "tick", ms: 800 },
      { t: "tick", ms: 20_000 },
      deliver(0),
      edit(1, { k: "move", path: ["entries", { id: "n1007" }], to: 2 }),
    ]);
  });

  test("an edit made while a revert waits for the server is kept or refused, never dropped unseen", async () => {
    // ben asks to discard his changes; before the server's content came he sets a tile's type, and the store takes it.
    await replay(TILESET, 2, 37, [
      { t: "revert", c: 1 },
      edit(1, { k: "set", path: ["tiles", { id: 3, key: "id" }, "type"], value: "t1001" }),
    ]);
  });

  test("keeping a removal does not remove another person's new element with the same id", async () => {
    // ada adds a second entry with the id e2 before the first; ben, who has not read that, removes e2. Whatever ben
    // decides, his removal is about the entry he saw, and ada's new entry is not his to remove unseen.
    await replay(TABLE, 2, 442, [
      edit(0, { k: "set", path: ["entries", { id: "e3" }, "note"], value: "t1000" }),
      { t: "tick", ms: 20_000 },
      deliver(0),
      { t: "reload", c: 0, save: true },
      edit(0, { k: "add", path: ["entries"], key: "id", dup: true, at: 1, element: { id: "e2", key: "key.1014", texts: { en: "t1015" }, note: "", _u: 1016 } }),
      edit(1, { k: "del", path: ["entries", { id: "e2" }] }),
    ]);
  });

  test("a value typed into a property is not lost when another person adds a second property with the same name", async () => {
    // ada sets the author and saves; then she adds a second property named author before the first. ben, who has not
    // read that, types a new value for the author he sees. His value must end in the content, in a conflict or in a
    // backup, never in neither because the name now finds another element.
    const author = ["properties", { id: "author", key: "name" }, "value"] as const;
    await replay(TILESET, 3, 1353, [
      edit(0, { k: "set", path: author, value: "t1000" }),
      { t: "tick", ms: 30_000 },
      edit(0, { k: "add", path: ["properties"], key: "name", dup: true, at: 0, element: { name: "author", type: "string", value: "t1014", _u: 1015 } }),
      edit(1, { k: "set", path: author, value: "t1029" }),
      deliver(1),
    ]);
  });

  test("an element one person removed and another moved comes back after everything the mover put before it", async () => {
    // ben removes e1 and moves e3 before e2; ada moves e2 and then e3 before e1. ben's merge keeps e1 at a conflict;
    // it must stand after both entries ada moved past it, not merely after the one before it in her list.
    await replay(TABLE, 2, 1783, [
      edit(1, { k: "del", path: ["entries", { id: "e1" }] }),
      edit(1, { k: "move", path: ["entries", { id: "e2" }], to: 1 }),
      edit(0, { k: "move", path: ["entries", { id: "e2" }], to: 0 }),
      edit(0, { k: "move", path: ["entries", { id: "e3" }], to: 1 }),
    ]);
  });

  test("a tile one person removed comes back before the tile another person moved behind it", async () => {
    // ada removes tiles 3 and 2 and moves tile 1 first; ben moves tile 1 behind tile 2 and sets tile 2's type. Tile 2
    // comes back at a conflict: before tile 1, which ben moved behind it, though tile 0 stood before it.
    await replay(TILESET, 2, 1369, [
      edit(0, { k: "del", path: ["tiles", { id: 3, key: "id" }] }),
      edit(1, { k: "move", path: ["tiles", { id: 1, key: "id" }], to: 3 }),
      edit(0, { k: "del", path: ["tiles", { id: 2, key: "id" }] }),
      edit(1, { k: "set", path: ["tiles", { id: 2, key: "id" }, "type"], value: "t1019" }),
      { t: "edit", c: 0, edit: { k: "set", path: ["tiles", { id: 0, key: "id" }, "animation"], value: [{ tileid: 3, duration: 1024 }, { tileid: 2, duration: 1025 }, { tileid: 1, duration: 1026 }] }, restore: true },
      edit(0, { k: "move", path: ["tiles", { id: 1, key: "id" }], to: 0 }),
    ]);
  });

  test("an order a person keeps at a conflict is safe in the backup a reload leaves", async () => {
    // ada and ben both move entries; ada's read meets ben's order as a conflict, and she reloads before deciding. Her
    // order waits in the backup.
    await replay(TABLE, 2, 2497, [
      edit(1, { k: "set", path: ["entries", { id: "e1" }, "note"], value: "t1000" }),
      { t: "tick", ms: 800 },
      edit(0, { k: "move", path: ["entries", { id: "e2" }], to: 2 }),
      { t: "flush", c: 1 },
      edit(1, { k: "add", path: ["entries"], key: "id", at: 1, element: { id: "n1002", key: "menu.load", texts: { en: "t1003" }, note: "" } }),
      edit(1, { k: "set", path: ["entries", { id: "e2" }, "key"], value: "menu.help" }),
      { t: "net", action: "forbidden", pick: 0 },
      { t: "refresh", c: 0 },
      deliver(0),
      edit(0, { k: "set", path: ["entries", { id: "e3" }, "key"], value: "menu.help" }),
      edit(1, { k: "move", path: ["entries", { id: "n1002" }], to: 2 }),
      deliver(0),
      { t: "tick", ms: 20_000 },
      deliver(2),
      { t: "net", action: "process", pick: 2 },
      { t: "tick", ms: 800 },
      deliver(4),
      { t: "reload", c: 0, save: true },
    ]);
  });

  test("a conflict inside an object the server's form leaves out after the person's save can still be kept", async () => {
    // ada removes the English text of e1; cyd removes its German text, types an English one and reloads. Restoring
    // the backup meets ada's removal at a conflict and saves the rest: the texts are empty now, and the server leaves
    // them out. cyd's English text waits at the conflict, and keeping it must write it.
    await replay(TABLE, 3, 1272, [
      edit(0, { k: "del", path: ["entries", { id: "e1" }, "texts", "en"] }),
      edit(2, { k: "del", path: ["entries", { id: "e1" }, "texts", "de"] }),
      edit(2, { k: "set", ensure: true, path: ["entries", { id: "e1" }, "texts", "en"], value: "t1011" }),
      { t: "reload", c: 2, save: false },
    ]);
  });

  test("a backup the closed page saved after all is not restored over an order someone decided since", async () => {
    // ben moves e2 first and reloads while that save has no answer; the closed page's save is stored after all and its
    // backup removed, but the new page still offers it. cyd meets ben's order at a conflict and keeps hers. Restoring
    // the offer would merge ben's old move again from its old base and put e2 first over cyd's decision, unseen.
    const e1 = ["entries", { id: "e1" }] as const;
    const e2 = ["entries", { id: "e2" }] as const;
    await replay(TABLE, 3, 174, [
      edit(1, { k: "set", path: [...e1, "note"], value: "t1000" }),
      edit(2, { k: "add", path: ["entries"], key: "id", at: 2, element: { id: "n1001", key: "menu.save", texts: { en: "t1002" }, note: "" } }),
      { t: "tick", ms: 800 },
      edit(1, { k: "set", ensure: true, path: [...e2, "texts", "fr"], value: "t1003" }),
      { t: "flush", c: 2 },
      edit(1, { k: "move", path: [...e2], to: 0 }),
      { t: "net", action: "forbidden", pick: 0 },
      { t: "tick", ms: 30_000 },
      edit(2, { k: "set", path: [...e2, "key"], value: "menu.back" }),
      { t: "reload", c: 1, save: true },
      { t: "net", action: "server", pick: 1 },
      edit(1, { k: "set", ensure: true, path: [...e2, "texts", "fr"], value: "t1007" }),
      { t: "net", action: "network", pick: 6 },
      edit(1, { k: "set", path: [...e2, "key"], value: "menu.help" }),
      { t: "net", action: "process", pick: 6 },
      edit(2, { k: "move", path: ["entries", { id: "n1001" }], to: 1 }),
      edit(1, { k: "set", path: [...e1, "note"], value: "t1015" }),
    ], true);
  });

  test("a tab that gave the document up shows the server's content when a save it had sent without an answer is stored", async () => {
    // ada's second tab owns the document; she adds a terrain mark there, the save gets no answer, and her first tab
    // takes over. The mark reaches the server through the backup; the second tab must show it, not take it out.
    await replay(TILESET, 3, 123, [
      edit(3, { k: "add", path: ["wangSets", 0, "tiles"], key: "tileId", at: 1, element: { tileId: 2, wangId: "1000,0,1,0,1,0,1,0" } }),
      { t: "net", action: "network", pick: 0 },
    ], true);
  });

  test("a tab that gives the document up to the person's other tab ends with the server's content and nothing unsaved", async () => {
    // ada types in one tab, takes the document over in her other tab while the first tab's save is on its way, and
    // types again in the first tab before the handover is done.
    const en = ["entries", { id: "e1" }, "texts", "en"] as const;
    await replay(TABLE, 3, 282, [
      edit(0, { k: "set", ensure: true, path: en, value: "t1001" }),
      { t: "claim", c: 3 },
      edit(0, { k: "set", ensure: true, path: en, value: "t1004" }),
      { t: "tick", ms: 800 },
      deliver(0),
    ], true);
  });
});
