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
 * Two and three people editing the same objects of a map over the live channel: edits of the same field, deletions
 * against edits, a person offline whose edits arrive late, reloads. Nothing another person stored may be written over
 * by someone who never saw it, and nothing a person did may vanish without their decision.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge } from "../contracts/host.ts";
import type { LiveAck, LiveJson, LivePerson, LiveStreamEvent } from "../contracts/live.ts";
import type { PartsReadRequest, PartsReadResult } from "../contracts/parts.ts";
import { Rng } from "../document/chaos/rng.ts";
import { shrink } from "../document/chaos/shrink.ts";
import { seedRange } from "../testing/seeds.ts";
import { bucketOf } from "./chunks.ts";
import { HELD_KEY_PREFIX, LivePartsModel, splitRefused } from "./model.ts";
import type { ObjectConflict, ObjectReplaced } from "./model.ts";
import { OUTBOX_HEARTBEAT_MS } from "./outbox.ts";

/** The object kind and layer of every test. */
const PART = "pins";
const LAYER = "markers";
/** The object every test edits. */
const PIANO = "019a0000-0000-7000-8000-0000000000a1";

/** An object as stored. */
type Obj = Record<string, LiveJson>;

/** One operation on its way to the server. */
interface Wire {
  readonly from: Person;
  /** The listener of the tab that sent it; the server echoes an operation to every other tab, the sender's own too. */
  readonly tab: ((event: LiveStreamEvent) => void) | null;
  readonly kind: string;
  readonly data: Obj;
  readonly answer: (ack: LiveAck) => void;
}

/** A write the server stored, for the invariants. */
interface Stored {
  readonly by: string;
  readonly kind: string;
  readonly object: string;
  readonly base: Obj | null;
  readonly changes: Obj | null;
}

/**
 * Tells whether two JSON values are equal as the server compares them: numbers by value, `null` and absent alike.
 *
 * @param left - one value
 * @param right - the other
 * @returns `true` when the same
 */
function sameJson(left: LiveJson | undefined, right: LiveJson | undefined): boolean {
  const leftAbsent = left === undefined || left === null;
  const rightAbsent = right === undefined || right === null;
  if (leftAbsent || rightAbsent) {
    return leftAbsent && rightAbsent;
  }
  if (typeof left !== "object" || typeof right !== "object") {
    return left === right;
  }
  if (Array.isArray(left) || Array.isArray(right)) {
    return Array.isArray(left) && Array.isArray(right) && left.length === right.length && left.every((value, index) => sameJson(value, right[index]));
  }
  const keys = new Set([...Object.keys(left), ...Object.keys(right)]);
  return [...keys].every((key) => sameJson((left as Obj)[key], (right as Obj)[key]));
}

/** One person with one tab: storage, model and connection. */
class Person {
  /** The model of the open tab, or `null` while the tab is closed. */
  model: LivePartsModel | null = null;
  /** Whether the tab's connection is up. */
  online = true;
  /** Whether the answer to the person's next operation is lost on the way back, though the server handled it. */
  loseNext = false;
  /** Operations waiting for the connection, in order. */
  readonly outbox: Wire[] = [];
  /** Events the server sent while the connection was down, delivered as the catch-up on reconnect. */
  readonly missed: LiveStreamEvent[] = [];
  /** The listener of the open stream. */
  listener: ((event: LiveStreamEvent) => void) | null = null;
  /** The browser's storage of the person. */
  readonly storage = new Map<string, string>();
  /** The toasts the person's tab showed, as their keys. */
  readonly toasts: string[] = [];
  /** The person as the live channel names them. */
  readonly person: LivePerson;
  /** The name. */
  readonly name: string;

  /**
   * Creates the person.
   *
   * @param name - the name
   * @param person - how the live channel names them; by default a person of that name
   */
  constructor(name: string, person?: LivePerson) {
    this.name = name;
    this.person = person ?? { id: name, username: name, displayName: name };
  }
}

/** The server, its live hub and the people. */
class World {
  /** The buckets by part key. */
  readonly parts = new Map<string, Record<string, Obj>>();
  /** The operations on their way, in arrival order; {@link World.pump} handles them. */
  readonly wire: Wire[] = [];
  /** Every stored write. */
  readonly log: Stored[] = [];
  /** The people. */
  readonly people: Person[] = [];
  /** Whether the layer is locked: the server then refuses every operation as `locked`. */
  locked = false;
  /** The stream's sequence. */
  private seq = 0;

  /**
   * Creates the world with one object.
   *
   * @param object - the object
   */
  constructor(object: Obj) {
    this.parts.set(this.keyOf(object), { [PIANO]: object });
  }

  /**
   * Returns the part key of an object.
   *
   * @param object - the object
   * @returns the key
   */
  keyOf(object: Obj): string {
    return `${PART}/${LAYER}/${String(bucketOf(object.x as number))},${String(bucketOf(object.y as number))}`;
  }

  /**
   * Finds an object as stored.
   *
   * @param id - its id
   * @returns the object and its part key, or `null`
   */
  find(id: string): { readonly key: string; readonly object: Obj } | null {
    for (const [key, bucket] of this.parts) {
      const object = bucket[id];
      if (object !== undefined) {
        return { key, object };
      }
    }
    return null;
  }

  /**
   * Opens a person's tab: a new model on the person's storage.
   *
   * @param person - the person
   * @returns the model
   */
  open(person: Person): LivePartsModel {
    const buckets = this.parts;
    const wire = this.wire;
    const storage = {
      getItem: (key: string) => person.storage.get(key) ?? null,
      setItem: (key: string, value: string) => void person.storage.set(key, value),
      removeItem: (key: string) => void person.storage.delete(key),
    };
    const bridge = {
      hasMessages: () => true,
      registerMessages: () => undefined,
      translate: (_namespace: string, key: string) => key,
      toast: (toast: { readonly message: string }) => void person.toasts.push(toast.message),
      // The wait for more of a stroke is over at once; the heartbeat of the outbox never comes in so short a run.
      clock: { now: () => 0, schedule: (run: () => void, delay: number) => (delay < OUTBOX_HEARTBEAT_MS ? queueMicrotask(run) : undefined, () => undefined) },
      currentUser: () => ({ username: person.name, displayName: person.name, administrator: false }),
      storage: () => storage,
      readParts: (_project: string, _document: string, request: PartsReadRequest): Promise<PartsReadResult> => {
        const parts = request.keys.flatMap((key) => {
          const stored = buckets.get(key);
          return stored === undefined ? [] : [{ key, content: structuredClone(stored), revision: 1, hash: "h" }];
        });
        return Promise.resolve({ kind: "parts", read: { summary: {} as never, dataVersion: 1, head: null, parts, absent: [], omitted: [] } });
      },
      live: () => ({
        openStream: (_project: string, _document: string, listen: (event: LiveStreamEvent) => void) => {
          person.listener = listen;
          return {
            send: (kind: string, data: LiveJson): Promise<LiveAck> =>
              new Promise((resolve) => {
                const sent: Wire = { from: person, tab: listen, kind, data: data as Obj, answer: resolve };
                if (person.online) {
                  wire.push(sent);
                } else {
                  person.outbox.push(sent);
                }
              }),
            close: () => {
              person.listener = null;
              for (const wire of person.outbox.splice(0)) {
                wire.answer({ status: "rejected", reason: "closed" });
              }
            },
          };
        },
      }),
    } as unknown as HostBridge;
    const model = new LivePartsModel(bridge, "p", "d");
    model.wantObjects(Symbol(person.name), PART, LAYER, { x: 0, y: 0, width: 512, height: 512 });
    person.model = model;
    return model;
  }

  /**
   * Adds a person and opens their tab.
   *
   * @param name - the name
   * @param as - how the live channel names the participant, for an agent acting for a person; a person by default
   * @returns the person
   */
  join(name: string, as?: LivePerson): Person {
    const person = new Person(name, as);
    this.people.push(person);
    this.open(person);
    return person;
  }

  /**
   * Closes a person's tab and opens it again, as a reload does.
   *
   * @param person - the person
   */
  reload(person: Person): void {
    person.model?.close();
    person.model = null;
    this.open(person);
  }

  /**
   * Cuts or restores a person's connection. Coming back, the person gets what they missed, then their waiting
   * operations go out in order, as the live channel does after a reconnect.
   *
   * @param person - the person
   * @param online - whether the connection is up
   */
  connect(person: Person, online: boolean): void {
    person.online = online;
    if (!online) {
      // Operations sent but not yet handled wait for the connection, ahead of everything sent after them.
      const inFlight = this.wire.filter((wire) => wire.from === person);
      this.wire.splice(0, this.wire.length, ...this.wire.filter((wire) => wire.from !== person));
      person.outbox.unshift(...inFlight);
    }
    if (online) {
      for (const event of person.missed.splice(0)) {
        person.listener?.(event);
      }
      this.wire.push(...person.outbox.splice(0));
    }
  }

  /**
   * Handles every operation on its way, in order, and lets the answers and reads settle.
   */
  async pump(): Promise<void> {
    for (let round = 0; round < 50; round++) {
      while (this.wire.length > 0) {
        const wire = this.wire.shift() as Wire;
        const ack = this.apply(wire);
        wire.answer(wire.from.loseNext ? { status: "unknown" } : ack);
        wire.from.loseNext = false;
        // Each message of a socket is its own task in a browser: the answer settles before the next message arrives.
        for (let tick = 0; tick < 20; tick++) {
          await Promise.resolve();
        }
      }
      for (let tick = 0; tick < 20; tick++) {
        await Promise.resolve();
      }
      if (this.wire.length === 0) {
        return;
      }
    }
  }

  /**
   * Applies one operation as the server does: the base check, then the write and its broadcast.
   *
   * @param wire - the operation
   * @returns the answer
   */
  private apply(wire: Wire): LiveAck {
    const { kind, data } = wire;
    const id = data.id as string;
    const found = this.find(id);
    const base = (data.base ?? null) as Obj | null;
    if (this.locked) {
      return { status: "rejected", reason: "locked" };
    }
    if (kind === "objects.create") {
      if (found !== null) {
        return { status: "rejected", reason: "exists" };
      }
    } else if (found === null) {
      return { status: "rejected", reason: "gone" };
    }
    let after: Obj | null = null;
    if (kind === "objects.delete") {
      if (base !== null && !sameJson(found?.object, base)) {
        return { status: "rejected", reason: "conflict" };
      }
    } else if (kind === "objects.create") {
      after = structuredClone(data.object as Obj);
    } else {
      const changes = (kind === "objects.move" ? { x: data.x, y: data.y } : data.changes) as Obj;
      const before = found?.object ?? {};
      for (const [field, seen] of Object.entries(base ?? {})) {
        if (!sameJson(before[field], seen) && !sameJson(before[field], changes[field])) {
          return { status: "rejected", reason: "conflict" };
        }
      }
      after = { ...before };
      after = Object.fromEntries([...Object.entries(after).filter(([field]) => !Object.hasOwn(changes, field)), ...Object.entries(changes).filter(([, value]) => value !== null)]);
    }
    if (found !== null) {
      this.parts.set(found.key, Object.fromEntries(Object.entries(this.parts.get(found.key) ?? {}).filter(([other]) => other !== id)));
    }
    if (after !== null) {
      const key = this.keyOf(after);
      this.parts.set(key, { ...this.parts.get(key), [id]: after });
    }
    this.log.push({ by: wire.from.name, kind, object: id, base, changes: (data.changes ?? null) as Obj | null });
    this.seq += 1;
    const payload: Obj = { part: data.part ?? null, layer: data.layer ?? null, id, stroke: data.stroke ?? null };
    if (after !== null) {
      payload.object = after;
    }
    const event: LiveStreamEvent = { type: "op", op: { seq: this.seq, id: `o${String(this.seq)}`, kind, data: payload, by: wire.from.person } };
    for (const person of this.people) {
      if (person.listener !== wire.tab && person.model !== null) {
        if (person.online) {
          person.listener?.(event);
        } else {
          person.missed.push(event);
        }
      }
    }
    return { status: "accepted", seq: this.seq, data: { object: after } };
  }

  /**
   * Returns the object as stored.
   *
   * @returns the object, or `null` when it is gone
   */
  stored(): Obj | null {
    return this.find(PIANO)?.object ?? null;
  }
}

/**
 * Renames the object in a person's tab, as the inspector's Name field does on Enter.
 *
 * @param person - the person
 * @param name - the new name
 * @param field - the field, `name` by default
 */
function rename(person: Person, name: string, field = "name"): void {
  const sent = person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "update", value: { [field]: name } }], "renamed");
  assert.equal(sent, 1, `${person.name} could edit`);
}

/**
 * Deletes the object in a person's tab.
 *
 * @param person - the person
 */
function remove(person: Person): void {
  assert.equal(person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "delete" }], "deleted"), 1, `${person.name} could delete`);
}

/**
 * Returns the conflicts a person's tab lists.
 *
 * @param person - the person
 * @returns the conflicts
 */
function conflicts(person: Person): readonly ObjectConflict[] {
  return person.model?.conflicts() ?? [];
}

/**
 * Returns the object as a person's tab shows it.
 *
 * @param person - the person
 * @returns the object, or `undefined`
 */
function shown(person: Person): Readonly<Obj> | undefined {
  return person.model?.objectsOf(PART, LAYER).get(PIANO);
}

/**
 * Creates a world with the piano and two people who have loaded it.
 *
 * @returns the world, Erik and Mara
 */
async function twoPeople(): Promise<{ readonly world: World; readonly erik: Person; readonly mara: Person }> {
  const world = new World({ name: "piano", type: "furniture", x: 100, y: 100, properties: [{ name: "hp", type: "int", value: 3 }, { name: "tone", type: "string", value: "warm" }] });
  const erik = world.join("erik");
  const mara = world.join("mara");
  await world.pump();
  assert.equal(shown(erik)?.name, "piano");
  assert.equal(shown(mara)?.name, "piano");
  return { world, erik, mara };
}

describe("objects edited by two people", () => {
  test("both press Enter within one round trip: the later is held for its author, the earlier stays stored", async () => {
    const { world, erik, mara } = await twoPeople();
    rename(erik, "keys");
    rename(mara, "grand_piano");
    await world.pump();
    assert.equal(world.stored()?.name, "keys", "the value stored first stays");
    assert.deepEqual(conflicts(erik), [], "Erik's value was stored, he has nothing to decide");
    const [held] = conflicts(mara);
    assert.equal(conflicts(mara).length, 1);
    assert.equal(held?.kind, "edited");
    assert.deepEqual(held?.path, ["name"]);
    assert.equal(held?.mine, "grand_piano", "Mara's value is held, not dropped");
    assert.equal(held?.theirs, "keys");
    assert.equal(held?.by?.id, "erik");
    assert.equal(shown(mara)?.name, "keys", "the object shows the stored value until Mara decides");

    assert.equal(mara.model?.keepMine(held?.id ?? ""), true);
    await world.pump();
    assert.equal(world.stored()?.name, "grand_piano", "Mara decided, having seen Erik's value");
    assert.deepEqual(conflicts(mara), []);
    assert.equal(shown(erik)?.name, "grand_piano");
    const last = world.log.at(-1);
    assert.deepEqual(last?.base, { name: "keys" }, "the decision names the value it replaces");
  });

  test("taking the other value ends the conflict and stores nothing", async () => {
    const { world, erik, mara } = await twoPeople();
    rename(erik, "keys");
    rename(mara, "grand_piano");
    await world.pump();
    const writes = world.log.length;
    assert.equal(mara.model?.takeTheirs(conflicts(mara)[0]?.id ?? ""), true);
    await world.pump();
    assert.deepEqual(conflicts(mara), []);
    assert.equal(world.stored()?.name, "keys");
    assert.equal(world.log.length, writes);
  });

  test("an edit made offline is held when it arrives after someone else changed the same field", async () => {
    const { world, erik, mara } = await twoPeople();
    world.connect(mara, false);
    rename(mara, "mara_offline");
    await world.pump();
    rename(erik, "erik_online");
    await world.pump();
    assert.equal(world.stored()?.name, "erik_online");
    world.connect(mara, true);
    await world.pump();
    assert.equal(world.stored()?.name, "erik_online", "the stale value never replaced the saved one");
    assert.deepEqual(conflicts(mara).map((each) => [each.kind, each.mine, each.theirs]), [["edited", "mara_offline", "erik_online"]]);
  });

  test("a held edit survives a reload of the tab and is still decided there", async () => {
    const { world, erik, mara } = await twoPeople();
    world.connect(mara, false);
    rename(mara, "mara_offline");
    rename(erik, "erik_online");
    await world.pump();
    world.connect(mara, true);
    await world.pump();
    assert.equal(conflicts(mara).length, 1);
    world.reload(mara);
    await world.pump();
    const [held] = conflicts(mara);
    assert.equal(held?.mine, "mara_offline", "the reload kept Mara's value");
    assert.equal(held?.theirs, "erik_online", "and loaded the object to show the other value");
    assert.equal(mara.model?.keepMine(held?.id ?? ""), true);
    await world.pump();
    assert.equal(world.stored()?.name, "mara_offline");
    assert.equal(mara.storage.get(`${HELD_KEY_PREFIX}:mara:d`), undefined, "a decided conflict leaves the storage");
  });

  test("an edit made offline survives closing the tab before the connection came back, held against what stands", async () => {
    const { world, erik, mara } = await twoPeople();
    world.connect(mara, false);
    rename(mara, "mara_offline");
    rename(erik, "erik_online");
    await world.pump();
    world.reload(mara);
    world.connect(mara, true);
    await world.pump();
    assert.equal(world.stored()?.name, "erik_online", "nothing stale was written");
    assert.deepEqual(conflicts(mara).map((each) => [each.kind, each.mine, each.theirs]), [["edited", "mara_offline", "erik_online"]]);
  });

  test("an edit made offline in a tab closed before it was sent goes out from the next page when nobody else touched it", async () => {
    const { world, mara } = await twoPeople();
    world.connect(mara, false);
    rename(mara, "mara_offline");
    world.reload(mara);
    world.connect(mara, true);
    await world.pump();
    await world.pump();
    assert.equal(world.stored()?.name, "mara_offline");
    assert.deepEqual(conflicts(mara), []);
  });

  test("a deletion made offline does not take along a rename it never saw; it is held instead", async () => {
    const { world, erik, mara } = await twoPeople();
    world.connect(mara, false);
    remove(mara);
    rename(erik, "erik_online");
    await world.pump();
    world.connect(mara, true);
    await world.pump();
    assert.equal(world.stored()?.name, "erik_online", "Erik's renamed object is still there");
    const [held] = conflicts(mara);
    assert.equal(held?.kind, "removed");
    assert.equal(held?.mine, undefined);
    assert.equal((held?.theirs as Obj | undefined)?.name, "erik_online", "Mara sees what she would delete");
    assert.equal(shown(mara)?.name, "erik_online", "the object is back on Mara's map until she decides");
    assert.equal(mara.model?.keepMine(held?.id ?? ""), true);
    await world.pump();
    assert.equal(world.stored(), null, "deleted once Mara saw the rename and decided");
    assert.deepEqual(conflicts(mara), []);
  });

  test("an edit of an object someone deleted meanwhile is held, and keeping it brings the object back with it", async () => {
    const { world, erik, mara } = await twoPeople();
    rename(mara, "mara_late");
    remove(erik);
    world.wire.reverse();
    await world.pump();
    assert.equal(world.stored(), null);
    const [held] = conflicts(mara);
    assert.equal(held?.kind, "deleted");
    assert.equal((held?.mine as Obj | undefined)?.name, "mara_late");
    assert.equal(held?.by?.id, "erik");
    assert.equal(mara.model?.keepMine(held?.id ?? ""), true);
    await world.pump();
    assert.equal(world.stored()?.name, "mara_late");
    assert.equal(world.stored()?.type, "furniture", "with everything else it had");
  });

  test("a move refused because the layer was locked meanwhile is held, and keeping it once unlocked stores it", async () => {
    const { world, mara } = await twoPeople();
    world.locked = true;
    assert.equal(mara.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "move", value: { x: 140, y: 160 } }], "moved"), 1);
    await world.pump();
    assert.deepEqual([world.stored()?.x, world.stored()?.y], [100, 100], "the server kept the object where it was");
    const held = conflicts(mara);
    assert.deepEqual(held.map((conflict) => [conflict.kind, conflict.path, conflict.mine, conflict.locked]), [["edited", ["x"], 140, true], ["edited", ["y"], 160, true]], "the move is kept for Mara, marked as refused for a lock");
    // A second attempt while the layer is still locked keeps it held.
    assert.equal(mara.model?.keepMine(held[0]?.id ?? ""), true);
    await world.pump();
    assert.equal(conflicts(mara).length, 2);
    world.reload(mara);
    await world.pump();
    assert.equal(conflicts(mara).length, 2, "a reload keeps it");
    assert.ok(conflicts(mara).every((conflict) => conflict.locked));
    world.locked = false;
    for (const conflict of conflicts(mara)) {
      assert.equal(mara.model?.keepMine(conflict.id), true);
      await world.pump();
    }
    assert.deepEqual([world.stored()?.x, world.stored()?.y, conflicts(mara).length], [140, 160, 0]);
  });

  test("an object placed on a layer locked meanwhile is held and placed once unlocked; a deletion refused so is held too", async () => {
    const { world, mara } = await twoPeople();
    world.locked = true;
    const lamp = "019a0000-0000-7000-8000-00000000c0de";
    assert.equal(mara.model?.editObjects([{ part: PART, layer: LAYER, id: lamp, action: "create", value: { name: "lamp", type: "light", x: 20, y: 30 } }], "placed"), 1);
    remove(mara);
    await world.pump();
    const held = conflicts(mara);
    assert.deepEqual(held.map((conflict) => [conflict.object, conflict.kind, conflict.locked]), [[lamp, "deleted", true], [PIANO, "removed", true]]);
    assert.equal((held[0]?.mine as Obj | undefined)?.name, "lamp", "the placed object is kept whole");
    world.locked = false;
    assert.equal(mara.model?.keepMine(held[0]?.id ?? ""), true);
    await world.pump();
    assert.equal(world.find(lamp)?.object.name, "lamp");
    assert.equal(mara.model?.takeTheirs(held[1]?.id ?? ""), true);
    assert.equal(world.stored()?.name, "piano", "discarding the deletion leaves the object");
    assert.deepEqual(conflicts(mara), []);
  });

  test("an undo of a deletion refused because the layer was locked stays to undo: after the unlock Ctrl+Z brings the object back", async () => {
    const { world, mara } = await twoPeople();
    remove(mara);
    await world.pump();
    assert.equal(world.stored(), null);
    world.locked = true;
    mara.toasts.length = 0;
    mara.model?.undo();
    await world.pump();
    assert.equal(world.stored(), null, "the server kept the object deleted");
    assert.equal(shown(mara), undefined, "the tab shows what is stored");
    assert.deepEqual(conflicts(mara), [], "an undo is no edit to decide about");
    assert.deepEqual([mara.model?.canUndo, mara.model?.canRedo], [true, false], "the history is as before the undo");
    assert.deepEqual(mara.toasts, ["undoLocked"]);
    world.locked = false;
    assert.equal(mara.model?.undo(), true);
    await world.pump();
    assert.equal(world.stored()?.name, "piano", "a plain Ctrl+Z brings it back");
    assert.equal(shown(mara)?.name, "piano");
  });

  test("a redo of a deletion refused because the layer was locked stays to redo once unlocked", async () => {
    const { world, mara } = await twoPeople();
    remove(mara);
    await world.pump();
    mara.model?.undo();
    await world.pump();
    assert.equal(world.stored()?.name, "piano");
    world.locked = true;
    mara.toasts.length = 0;
    mara.model?.redo();
    await world.pump();
    assert.equal(world.stored()?.name, "piano");
    assert.deepEqual([mara.model?.canUndo, mara.model?.canRedo], [false, true]);
    assert.deepEqual(conflicts(mara), []);
    assert.deepEqual(mara.toasts, ["redoLocked"]);
    world.locked = false;
    assert.equal(mara.model?.redo(), true);
    await world.pump();
    assert.equal(world.stored(), null);
  });

  test("an undo of a rename refused as locked stays to undo, and works once unlocked", async () => {
    const { world, mara } = await twoPeople();
    rename(mara, "keys");
    await world.pump();
    world.locked = true;
    mara.model?.undo();
    await world.pump();
    assert.deepEqual([world.stored()?.name, shown(mara)?.name], ["keys", "keys"]);
    assert.deepEqual([mara.model?.canUndo, mara.model?.canRedo, conflicts(mara).length], [true, false, 0]);
    world.locked = false;
    mara.model?.undo();
    await world.pump();
    assert.equal(world.stored()?.name, "piano");
  });

  test("a field change held for a lock whose object a colleague deletes meanwhile can bring the object back with the change", async () => {
    const { world, erik, mara } = await twoPeople();
    world.locked = true;
    rename(mara, "a long text the person wrote");
    await world.pump();
    assert.deepEqual(conflicts(mara).map((conflict) => [conflict.kind, conflict.locked]), [["edited", true]]);
    world.locked = false;
    remove(erik);
    await world.pump();
    assert.equal(world.stored(), null);
    const held = conflicts(mara);
    assert.deepEqual(held.map((conflict) => conflict.kind), ["deleted"], "the held change became a deleted object to bring back");
    const mine = held[0]?.mine as Obj | undefined;
    assert.deepEqual([mine?.name, mine?.type], ["a long text the person wrote", "furniture"], "with the change and everything else it had");
    assert.equal(mara.model?.keepMine(held[0]?.id ?? ""), true);
    await world.pump();
    assert.deepEqual([world.stored()?.name, world.stored()?.type], ["a long text the person wrote", "furniture"]);
    assert.deepEqual(conflicts(mara), []);
  });

  test("different fields and different custom properties of one object are both stored, without a conflict", async () => {
    const { world, erik, mara } = await twoPeople();
    rename(erik, "keys");
    rename(mara, "instrument", "type");
    const props = (person: Person, name: string, value: LiveJson): void => {
      const list = (shown(person)?.properties ?? []) as Obj[];
      person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "update", value: { properties: list.map((each) => (each.name === name ? { ...each, value } : each)) } }]);
    };
    props(erik, "hp", 5);
    props(mara, "tone", "bright");
    await world.pump();
    const stored = world.stored();
    assert.equal(stored?.name, "keys");
    assert.equal(stored?.type, "instrument");
    assert.deepEqual((stored?.properties as Obj[]).map((each) => each.value), [5, "bright"], "both properties stand");
    assert.deepEqual(conflicts(erik), []);
    assert.deepEqual(conflicts(mara), []);
  });

  test("the same custom property changed by both is held at that property only", async () => {
    const { world, erik, mara } = await twoPeople();
    const props = (person: Person, name: string, value: LiveJson): void => {
      const list = (shown(person)?.properties ?? []) as Obj[];
      person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "update", value: { properties: list.map((each) => (each.name === name ? { ...each, value } : each)) } }]);
    };
    props(erik, "hp", 5);
    props(mara, "hp", 9);
    await world.pump();
    const [held] = conflicts(mara);
    assert.deepEqual(held?.path, ["properties", { id: "hp", key: "name" }]);
    assert.equal((held?.mine as Obj | undefined)?.value, 9);
    assert.equal((held?.theirs as Obj | undefined)?.value, 5);
    assert.equal(mara.model?.keepMine(held?.id ?? ""), true);
    await world.pump();
    assert.deepEqual((world.stored()?.properties as Obj[]).map((each) => each.value), [9, "warm"]);
  });

  test("a held custom property stays held when the person changes another property, and ends when they set it anew", async () => {
    const { world, erik, mara } = await twoPeople();
    const props = (person: Person, name: string, value: LiveJson): void => {
      const list = (shown(person)?.properties ?? []) as Obj[];
      person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "update", value: { properties: list.map((each) => (each.name === name ? { ...each, value } : each)) } }]);
    };
    props(erik, "hp", 5);
    props(mara, "hp", 9);
    await world.pump();
    assert.equal(conflicts(mara).length, 1);
    props(mara, "tone", "dark");
    await world.pump();
    assert.deepEqual((world.stored()?.properties as Obj[]).map((each) => each.value), [5, "dark"]);
    assert.equal((conflicts(mara)[0]?.mine as Obj | undefined)?.value, 9, "the other property's edit did not decide it");
    props(mara, "hp", 7);
    await world.pump();
    assert.deepEqual(conflicts(mara), [], "a new value of the property is the person's decision");
    assert.deepEqual((world.stored()?.properties as Obj[]).map((each) => each.value), [7, "dark"]);
  });

  test("three people on one field: each later value is held for its author, the first stays", async () => {
    const { world, erik, mara } = await twoPeople();
    const olga = world.join("olga");
    await world.pump();
    rename(erik, "e");
    rename(mara, "m");
    rename(olga, "o");
    await world.pump();
    assert.equal(world.stored()?.name, "e");
    assert.deepEqual(conflicts(mara).map((each) => each.mine), ["m"]);
    assert.deepEqual(conflicts(olga).map((each) => each.mine), ["o"]);
    mara.model?.keepMine(conflicts(mara)[0]?.id ?? "");
    await world.pump();
    assert.equal(world.stored()?.name, "m");
    assert.equal(conflicts(olga)[0]?.theirs, "m", "Olga's conflict now shows Mara's value");
    olga.model?.keepMine(conflicts(olga)[0]?.id ?? "");
    await world.pump();
    assert.equal(world.stored()?.name, "o");
  });

  test("an undo is never held: it leaves what someone else changed, as before", async () => {
    const { world, erik, mara } = await twoPeople();
    rename(erik, "keys");
    await world.pump();
    assert.equal(erik.model?.undo(), true);
    rename(mara, "grand");
    world.wire.reverse();
    await world.pump();
    assert.equal(world.stored()?.name, "grand");
    assert.deepEqual(conflicts(erik), [], "the refused undo is no conflict to decide");
  });

  test("a tab that only reads sends nothing and decides nothing", async () => {
    const { world, mara } = await twoPeople();
    mara.model?.setReading(true);
    assert.equal(mara.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "update", value: { name: "x" } }]), 0);
    assert.equal(mara.model?.refused, "read-only");
    await world.pump();
    assert.equal(world.log.length, 0);
  });

  test("every edit of an existing object names what its author saw", async () => {
    const { world, erik } = await twoPeople();
    rename(erik, "keys");
    erik.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "move", value: { x: 120, y: 100 } }]);
    remove(erik);
    await world.pump();
    assert.deepEqual(world.log.map((write) => write.base === null ? null : Object.keys(write.base).sort()), [["name"], ["x", "y"], ["name", "properties", "type", "x", "y"]]);
  });

  test("a decision over a value I saved tells me what was replaced and by whom, and undo puts my value back", async () => {
    const { world, erik, mara } = await twoPeople();
    const told: ObjectReplaced[] = [];
    erik.model?.onReplaced((replaced) => told.push(replaced));
    rename(erik, "keys");
    rename(mara, "grand_piano");
    await world.pump();
    assert.equal(told.length, 0, "a held edit replaces nothing");
    assert.equal(mara.model?.keepMine(conflicts(mara)[0]?.id ?? ""), true);
    await world.pump();
    assert.equal(world.stored()?.name, "grand_piano");
    assert.equal(told.length, 1);
    assert.deepEqual([told[0]?.path, told[0]?.mine, told[0]?.theirs, told[0]?.by.id], [["name"], "keys", "grand_piano", "mara"]);
    assert.equal(told[0]?.undo(), true);
    await world.pump();
    assert.equal(world.stored()?.name, "keys", "Erik's value is back, as a new edit over the value he was shown");
    assert.deepEqual(world.log.at(-1)?.base, { name: "grand_piano" });
  });

  test("undo of a replaced value after a third change is held, not forced", async () => {
    const { world, erik, mara } = await twoPeople();
    const olga = world.join("olga");
    await world.pump();
    const told: ObjectReplaced[] = [];
    erik.model?.onReplaced((replaced) => told.push(replaced));
    rename(erik, "keys");
    rename(mara, "grand_piano");
    await world.pump();
    mara.model?.keepMine(conflicts(mara)[0]?.id ?? "");
    await world.pump();
    world.connect(erik, false);
    assert.equal(told[0]?.undo(), true);
    rename(olga, "olgas");
    await world.pump();
    world.connect(erik, true);
    await world.pump();
    assert.equal(world.stored()?.name, "olgas", "Olga's later value is not written over");
    assert.deepEqual(conflicts(erik).map((each) => [each.kind, each.mine, each.theirs]), [["edited", "keys", "olgas"]]);
  });

  test("undo of a replaced value after a third change already on my screen is held, not forced", async () => {
    const { world, erik, mara } = await twoPeople();
    const olga = world.join("olga");
    await world.pump();
    const told: ObjectReplaced[] = [];
    erik.model?.onReplaced((replaced) => told.push(replaced));
    rename(erik, "keys");
    rename(mara, "grand_piano");
    await world.pump();
    mara.model?.keepMine(conflicts(mara)[0]?.id ?? "");
    await world.pump();
    rename(olga, "olgas");
    await world.pump();
    assert.equal(shown(erik)?.name, "olgas", "Erik's map shows Olga's value");
    assert.equal(told[0]?.undo(), true);
    await world.pump();
    assert.equal(world.stored()?.name, "olgas", "the undo of a decision never writes over a later change");
    assert.deepEqual(conflicts(erik).map((each) => [each.kind, each.mine, each.theirs]), [["edited", "keys", "olgas"]]);
  });

  test("an ordinary later edit by someone who saw my value is no decision and tells nobody; nor does a resend", async () => {
    const { world, erik, mara } = await twoPeople();
    const told: ObjectReplaced[] = [];
    erik.model?.onReplaced((replaced) => told.push(replaced));
    rename(erik, "keys");
    await world.pump();
    rename(mara, "grand_piano");
    await world.pump();
    assert.equal(world.stored()?.name, "grand_piano");
    assert.deepEqual(told, []);
  });

  test("a decision over one of my custom properties names that property only", async () => {
    const { world, erik, mara } = await twoPeople();
    const told: ObjectReplaced[] = [];
    erik.model?.onReplaced((replaced) => told.push(replaced));
    const props = (person: Person, name: string, value: LiveJson): void => {
      const list = (shown(person)?.properties ?? []) as Obj[];
      person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "update", value: { properties: list.map((each) => (each.name === name ? { ...each, value } : each)) } }]);
    };
    props(erik, "hp", 5);
    props(mara, "hp", 9);
    await world.pump();
    mara.model?.keepMine(conflicts(mara)[0]?.id ?? "");
    await world.pump();
    assert.deepEqual(told.map((each) => [each.path, (each.mine as Obj | undefined)?.value, (each.theirs as Obj | undefined)?.value]), [[["properties", { id: "hp", key: "name" }], 5, 9]]);
    told[0]?.undo();
    await world.pump();
    assert.deepEqual((world.stored()?.properties as Obj[]).map((each) => each.value), [5, "warm"]);
  });

  test("splitRefused keeps what nobody else touched and names what both changed", () => {
    const base = { name: "a", type: "t", properties: [{ name: "hp", value: 1 }, { name: "tone", value: "w" }] };
    const mine = { name: "b", type: "u", properties: [{ name: "hp", value: 2 }, { name: "tone", value: "x" }] };
    const theirs = { name: "c", type: "t", properties: [{ name: "hp", value: 1 }, { name: "tone", value: "y" }], x: 0, y: 0 };
    const { free, clashes } = splitRefused({ name: base.name, type: base.type, properties: base.properties }, mine, theirs);
    assert.deepEqual(free, { type: "u", properties: [{ name: "hp", value: 2 }, { name: "tone", value: "y" }] });
    assert.deepEqual(clashes, [{ field: "name", mine: "b" }, { field: "properties", element: { key: "name", id: "tone" }, mine: { name: "tone", value: "x" } }]);
  });
});

/** The fields the chaos run edits. */
const FIELDS = ["name", "type"] as const;

/** One step of the chaos run. */
type Step =
  | { readonly op: "edit"; readonly who: number; readonly field: (typeof FIELDS)[number] }
  | { readonly op: "delete" | "keep" | "take" | "toggle" | "reload" | "lose"; readonly who: number }
  | { readonly op: "pump" };

/**
 * Draws the steps of one chaos run.
 *
 * @param seed - the seed
 * @param count - how many steps
 * @returns the steps
 */
function draw(seed: number, count: number): Step[] {
  const rng = new Rng(seed);
  return Array.from({ length: count }, (): Step => {
    const who = rng.int(3);
    return rng.weighted<Step>([
      [6, { op: "edit", who, field: rng.pick(FIELDS) }],
      [1, { op: "delete", who }],
      [2, { op: "keep", who }],
      [2, { op: "take", who }],
      [1, { op: "toggle", who }],
      [1, { op: "reload", who }],
      [1, { op: "lose", who }],
      [4, { op: "pump" }],
    ]);
  });
}

/**
 * Plays the steps of a chaos run and checks the invariants once everyone is online and everything settled.
 *
 * @param steps - the steps
 * @param agents - whether the second and third participants are agents: the first person's own and someone else's
 * @returns the violations, empty when none
 */
async function play(steps: readonly Step[], agents = false): Promise<string[]> {
  const world = new World({ name: "piano", type: "t0", x: 100, y: 100 });
  // With agents, p1 is p0's own agent, shown as a badge on p0 (same account, its own participant), and p2 is the agent
  // of someone else, a participant of its own.
  const people = agents
    ? [
      world.join("p0"),
      world.join("p1", { id: "p0", username: "p0", displayName: "p0", participant: "c-p1", agent: { connectionId: "c-p1", name: "Claude", ownParticipant: false, personId: "p0", personName: "p0" } }),
      world.join("p2", { id: "u-ada", username: "ada", displayName: "Ada", participant: "c-p2", agent: { connectionId: "c-p2", name: "Lektor-Bot", ownParticipant: true, personId: "u-ada", personName: "Ada" } }),
    ]
    : [world.join("p0"), world.join("p1"), world.join("p2")];
  await world.pump();
  // Every value a person typed, and whether the person decided it away themselves.
  const typed: { who: number; field: string; value: string; gone: boolean }[] = [];
  let count = 0;
  for (const step of steps) {
    if (step.op === "pump") {
      await world.pump();
      continue;
    }
    const person = people[step.who] as Person;
    if (step.op === "edit" && shown(person) !== undefined) {
      count += 1;
      const value = `v${String(count)}`;
      if (person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "update", value: { [step.field]: value } }]) === 1) {
        typed.push({ who: step.who, field: step.field, value, gone: false });
      }
    } else if (step.op === "delete" && shown(person) !== undefined) {
      person.model?.editObjects([{ part: PART, layer: LAYER, id: PIANO, action: "delete" }]);
    } else if (step.op === "keep" || step.op === "take") {
      const conflict = conflicts(person)[0];
      if (conflict !== undefined) {
        if (step.op === "take") {
          for (const entry of typed) {
            if (entry.who === step.who && (conflict.kind === "deleted" ? (conflict.mine as Obj | undefined)?.[entry.field] === entry.value : conflict.mine === entry.value)) {
              entry.gone = true;
            }
          }
          person.model?.takeTheirs(conflict.id);
        } else {
          person.model?.keepMine(conflict.id);
        }
      }
    } else if (step.op === "lose") {
      person.loseNext = true;
    } else if (step.op === "toggle") {
      world.connect(person, !person.online);
    } else if (step.op === "reload") {
      // Operations still waiting or on their way are handed to the next page of the person through the storage.
      world.reload(person);
    }
  }
  for (const person of people) {
    world.connect(person, true);
  }
  await world.pump();
  await world.pump();
  const problems: string[] = [];
  const stored = world.stored();
  typed.forEach((entry, index) => {
    if (entry.gone) {
      return;
    }
    const person = people[entry.who] as Person;
    const onServer = stored !== null && stored[entry.field] === entry.value;
    const held = conflicts(person).some((conflict) =>
      (conflict.kind === "edited" && conflict.mine === entry.value) || (conflict.kind === "deleted" && (conflict.mine as Obj | undefined)?.[entry.field] === entry.value));
    // Written over, or deleted, by someone who saw it: a write whose base held the value.
    const seen = world.log.some((write) => write.base !== null && write.base[entry.field] === entry.value);
    const later = typed.some((other, at) => at > index && other.who === entry.who && other.field === entry.field);
    if (!onServer && !held && !seen && !later) {
      problems.push(`${person.name}'s ${entry.field}=${entry.value} is not stored, not held and was never seen by whoever replaced it`);
    }
  });
  for (const write of world.log) {
    if (write.kind !== "objects.create" && write.base === null) {
      problems.push(`${write.by} wrote ${write.kind} without naming what they saw`);
    }
  }
  return problems;
}

describe("objects edited by three people, chaos", () => {
  test("no typed value vanishes and nothing is written over unseen, over seeded runs", async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 300, 75)) {
      if (failures.length >= 3) {
        break;
      }
      const steps = draw(seed, Number(process.env.OBJECT_CHAOS_STEPS ?? "40"));
      const found = await play(steps);
      if (found.length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await play(candidate)).length > 0, 300);
        failures.push(`seed ${String(seed)}: ${(await play(shrunk)).join("; ")}\n  shrunk: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });
});

describe("objects edited by a person, their own agent and another person's agent, chaos", () => {
  test("an agent is never its person's echo: no typed value vanishes and nothing is written over unseen, over seeded runs", async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 300, 75)) {
      if (failures.length >= 3) {
        break;
      }
      const steps = draw(seed, Number(process.env.OBJECT_CHAOS_STEPS ?? "40"));
      const found = await play(steps, true);
      if (found.length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await play(candidate, true)).length > 0, 300);
        failures.push(`seed ${String(seed)}: ${(await play(shrunk, true)).join("; ")}\n  shrunk: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });

  test("a person's own agent changing the field the person changes at the same time is held for the later one, naming the agent", async () => {
    const world = new World({ name: "piano", type: "t0", x: 100, y: 100 });
    const mira = world.join("mira");
    const claude = world.join("claude", { id: "mira", username: "mira", displayName: "Mira", participant: "c-1", agent: { connectionId: "c-1", name: "Claude", ownParticipant: false, personId: "mira", personName: "Mira" } });
    await world.pump();
    rename(claude, "keys");
    rename(mira, "grand");
    await world.pump();
    assert.equal(world.stored()?.name, "keys");
    const held = conflicts(mira);
    assert.deepEqual(held.map((conflict) => [conflict.mine, conflict.theirs, conflict.by?.agent?.name]), [["grand", "keys", "Claude"]]);
  });
});
