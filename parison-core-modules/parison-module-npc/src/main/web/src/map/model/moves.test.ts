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
 * Checks the queue of moved stops against a small model of tabs, a shared storage and a server, in seeded random
 * orders of moving, opening, saving, closing and reloading: the last move of each stop reaches the server, no move is
 * made twice, and nothing stays behind.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { CharacterJson } from "../../editor/inherit/model/inheritance.ts";
import { ALWAYS } from "../../schedule/model/schedule.ts";
import type { StopJson } from "../../schedule/model/schedule.ts";
import type { KeptTexts } from "../../service/keptTexts.ts";

import { StopMoves } from "./moves.ts";
import { applyMove, isMoved, locateStop } from "./stops.ts";
import type { StopMove } from "./stops.ts";
import { createStore } from "./store.ts";
import type { MapCharactersStore } from "./store.ts";

/** The seeds of the long run. */
const SEEDS = 600;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 60);

/** The stops of the one character. */
const STOPS = ["s1", "s2", "s3"] as const;

/**
 * Makes a seeded source of numbers in [0, 1) (mulberry32).
 *
 * @param seed - the seed
 * @returns the source
 */
function prng(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4_294_967_296;
  };
}

/** A storage in memory that can refuse to keep. */
class Storage implements KeptTexts {
  /** What is kept. */
  readonly texts = new Map<string, string>();
  /** Whether it refuses new texts. */
  full = false;

  /**
   * Reads what is kept.
   *
   * @returns a copy of it
   */
  read(): ReadonlyMap<string, string> {
    return new Map(this.texts);
  }

  /**
   * Keeps or removes a text.
   *
   * @param id - the change
   * @param value - the text, or `null`
   */
  write(id: string, value: string | null): void {
    if (value === null) this.texts.delete(id);
    else if (this.full) throw new Error("full");
    else this.texts.set(id, value);
  }
}

/**
 * Makes a character whose stops all stand at the same place.
 *
 * @returns its content
 */
function character(): CharacterJson {
  const stops: StopJson[] = STOPS.map((id) => ({ id, at: { map: { document: "map" }, object: "start" }, time: { leaveAt: 480 } }) as StopJson);
  return {
    key: "tom",
    values: { schedule: { planSets: [{ id: "set", name: "Always", when: ALWAYS, onNoPlan: "STAY_HOME", plans: [{ id: "work", name: "Work", when: ALWAYS, body: { stops } }] }] } },
  } as unknown as CharacterJson;
}

/**
 * Reads a stop of a character.
 *
 * @param content - the character
 * @param stop - the stop's id
 * @returns the stop
 */
function stopOf(content: CharacterJson, stop: string): StopJson {
  const found = locateStop(content.values?.schedule as never, stop);
  assert.ok(found !== null);
  return found.stop;
}

/**
 * Gives a stop another time, as a colleague does.
 *
 * @param content - the character
 * @param stop - the stop's id
 * @param minute - when the character leaves it
 * @returns the changed content
 */
function timed(content: CharacterJson, stop: string, minute: number): CharacterJson {
  const before = stopOf(content, stop);
  return JSON.parse(JSON.stringify(content).replace(JSON.stringify(before), JSON.stringify({ ...before, time: { leaveAt: minute } }))) as CharacterJson;
}

/**
 * Makes a move of a stop as it stands in a content.
 *
 * @param content - the content
 * @param stop - the stop
 * @param object - the new place
 * @returns the move
 */
function moveOf(content: CharacterJson, stop: string, object: string): StopMove {
  return { character: "tom", plan: "work", stop, before: stopOf(content, stop), map: "map", object };
}

/** One browser tab: its queue, and the document while this tab has it open. */
interface Tab {
  /** What the tools of this tab fill. */
  inbox: MapCharactersStore;
  /** The queue. */
  queue: StopMoves;
  /** The open document with what is not saved, or `null` while it is not open here. */
  open: CharacterJson | null;
  /** The moves that are in the open document and wait to be saved with it. */
  readonly made: WeakSet<StopMove>;
}

/**
 * Opens a tab over the shared storage.
 *
 * @param storage - the storage
 * @returns the tab
 */
function tab(storage: Storage): Tab {
  const inbox = createStore();
  const queue = new StopMoves(inbox, storage);
  queue.follow();
  return { inbox, queue, open: null, made: new WeakSet() };
}

/**
 * Puts a move into a tab as the stop tool does.
 *
 * @param at - the tab
 * @param move - the move
 */
function drop(at: Tab, move: StopMove): void {
  at.inbox.update((state) => ({ ...state, moves: [...state.moves, move] }));
}

/**
 * Runs one random order of events and checks that nothing was lost or made twice.
 *
 * @param seed - the seed
 * @param count - how many tabs are open
 * @param held - whether the person also holds a stop for a while before dropping it, in place of closing the tab, while a
 *   colleague changes the times of stops whose move is being saved
 */
function run(seed: number, count: number, held = false): void {
  const random = prng(seed);
  const storage = new Storage();
  const tabs = Array.from({ length: count }, () => tab(storage));
  const log: string[] = [];
  const wanted = new Map<string, string>();
  const times = new Map<string, number>();
  const minutes = new Map<string, number>();
  let server = character();
  let places = 0;
  let crashed = false;
  let grabbed: { readonly stop: string; readonly seen: CharacterJson } | null = null;
  const where = (text: string): string => `seed ${String(seed)}, ${String(count)} tabs, ${text}\n${log.slice(-14).join("\n")}`;

  /**
   * Writes what waits into the document of the tab that has it open, as the writer component does.
   *
   * @param at - the tab
   */
  const write = (at: Tab): void => {
    if (at.open === null) return;
    at.queue.sync();
    for (const move of at.queue.list()) {
      if (at.made.has(move)) continue;
      const next = applyMove(at.open, move);
      if (next === at.open) {
        assert.ok(isMoved(at.open, move), where(`dropped ${move.stop} -> ${move.object}`));
      } else {
        times.set(move.object, (times.get(move.object) ?? 0) + 1);
        at.open = next;
      }
      at.made.add(move);
    }
  };
  const save = (at: Tab): void => {
    if (at.open === null) return;
    // What a colleague stored meanwhile comes back with the answer to the save.
    for (const [stop, minute] of minutes) at.open = timed(at.open, stop, minute);
    server = at.open;
    for (const move of at.queue.list()) if (at.made.has(move)) at.queue.settle(move, true);
  };
  const act = (index: number): void => {
    const at = tabs[index] as Tab;
    const roll = random();
    if (roll < 0.35) {
      const stop = grabbed?.stop ?? (STOPS[Math.floor(random() * STOPS.length)] as string);
      const seen = grabbed?.seen ?? server;
      grabbed = null;
      // The map shows what is saved, so a stop whose last move is still being saved is grabbed at its old place.
      places += 1;
      log.push(`tab ${String(index)} moves ${stop} to p${String(places)}`);
      wanted.set(stop, `p${String(places)}`);
      drop(at, moveOf(seen, stop, `p${String(places)}`));
      const own = at.queue.list().find((move) => move.stop === stop);
      assert.equal(own?.object, `p${String(places)}`, where("the queue does not hold the move"));
      assert.ok(storage.texts.get(`tom/${stop}`)?.includes(`"p${String(places)}"`), where("the move is not kept at once"));
    } else if (roll < 0.55) {
      if (tabs.some((each) => each.open !== null)) return;
      log.push(`tab ${String(index)} opens the document`);
      at.open = server;
    } else if (roll < 0.7) {
      log.push(`tab ${String(index)} writes`);
      write(at);
    } else if (roll < 0.82) {
      log.push(`tab ${String(index)} saves`);
      save(at);
    } else if (roll < 0.88) {
      log.push(`tab ${String(index)} closes the document`);
      save(at);
      at.open = null;
    } else if (roll < 0.94) {
      log.push(`tab ${String(index)} hears of the storage`);
      at.queue.sync();
    } else if (held && roll < 0.97) {
      const saving = at.queue.list().find((move) => at.made.has(move));
      if (saving === undefined) return;
      minutes.set(saving.stop, 500 + places);
      server = timed(server, saving.stop, 500 + places);
      log.push(`a colleague changes the time of ${saving.stop}`);
    } else if (held) {
      grabbed ??= { stop: STOPS[Math.floor(random() * STOPS.length)] as string, seen: server };
      log.push(`${grabbed.stop} is grabbed`);
    } else {
      log.push(`tab ${String(index)} is gone and opened again`);
      if (at.open !== null && at.open !== server) crashed = true;
      tabs[index] = tab(storage);
    }
  };
  for (let step = 0; step < 60; step += 1) act(Math.floor(random() * count));

  for (const at of tabs) {
    save(at);
    at.open = null;
  }
  for (const at of tabs) {
    at.open = server;
    write(at);
    save(at);
    at.open = null;
  }
  for (const at of tabs) at.queue.sync();
  for (const [stop, object] of wanted) assert.equal((stopOf(server, stop).at as { readonly object: string }).object, object, where(`${stop} is not where it was moved`));
  for (const [stop, minute] of minutes) assert.deepEqual(stopOf(server, stop).time, { leaveAt: minute }, where(`${stop} lost the colleague's time`));
  if (!crashed) for (const [object, made] of times) assert.equal(made, 1, where(`the move to ${object} was made ${String(made)} times`));
  assert.equal(storage.texts.size, 0, where("a move stayed in the storage"));
  for (const at of tabs) {
    assert.deepEqual(at.queue.list(), [], where("a move stayed in a queue"));
    assert.deepEqual(at.inbox.get().moves, [], where("a move stayed with the tools"));
  }
}

describe("moved stops on their way", () => {
  for (const count of [1, 2, 3]) {
    test(`reach the server once with ${String(count)} tabs (${seedsTitle(RUN, SEEDS)})`, () => {
      for (const seed of RUN) run(seed, count);
    });
  }

  test(`reach the server once when a stop is held while the move before is saved (${seedsTitle(RUN, SEEDS)})`, () => {
    for (const seed of RUN) run(seed, 1, true);
  });

  test("know of a held stop only where the last stored move took it, so a colleague's newer place wins", () => {
    const grabbed = character();
    const at = tab(new Storage());
    for (const object of ["p1", "p2"]) {
      drop(at, moveOf(grabbed, "s1", object));
      at.queue.settle(at.queue.list()[0] as StopMove, true);
    }
    drop(at, moveOf(grabbed, "s1", "p3"));
    const late = at.queue.list()[0] as StopMove;
    for (const [found, object] of [["p2", "p3"], ["mill", "mill"], ["p1", "p1"]] as const) {
      const now = applyMove(grabbed, moveOf(grabbed, "s1", found));
      assert.equal((stopOf(applyMove(now, late), "s1").at as { readonly object: string }).object, object);
    }
  });

  test("are known as made by the next page although a colleague changed the time since, and only there", () => {
    const move: StopMove = { ...moveOf(character(), "s1", "p2"), through: [{ map: "map", object: "p1" }] };
    const made = timed(applyMove(character(), move), "s1", 605);
    assert.equal(applyMove(made, move), made);
    assert.equal(isMoved(made, move), true);
    assert.equal(isMoved(applyMove(character(), moveOf(character(), "s1", "p1")), move), false);
    // Without an earlier move, a stop with another time is one that someone changed.
    const single = moveOf(character(), "s1", "p2");
    const changed = timed(character(), "s1", 605);
    assert.equal(applyMove(changed, single), changed);
    assert.equal(isMoved(timed(applyMove(character(), single), "s1", 605), single), false);
  });

  test("forget a refused move: a held stop dropped after it is taken from where it was grabbed alone", () => {
    const at = tab(new Storage());
    drop(at, moveOf(character(), "s1", "p1"));
    at.queue.settle(at.queue.list()[0] as StopMove, false);
    const late = moveOf(character(), "s1", "p2");
    drop(at, late);
    assert.deepEqual(at.queue.list(), [late]);
  });

  test("wait in the page when the storage is full, say so, and are kept once it has room", () => {
    const storage = new Storage();
    storage.full = true;
    const at = tab(storage);
    drop(at, moveOf(character(), "s1", "p1"));
    assert.equal(at.queue.list().length, 1);
    assert.equal(at.queue.atRisk(), true);
    storage.full = false;
    at.queue.sync();
    assert.equal(at.queue.atRisk(), false);
    assert.equal(storage.texts.size, 1);
  });

  test("leave the moves of another project alone", () => {
    const inbox = createStore();
    const here = new Storage();
    const there = new Storage();
    const first = new StopMoves(inbox, here);
    const leave = first.follow();
    const move = moveOf(character(), "s1", "p1");
    inbox.update((state) => ({ ...state, moves: [move] }));
    leave();
    const second = new StopMoves(inbox, there);
    second.follow();
    assert.deepEqual(second.list(), []);
    assert.equal(there.texts.size, 0);
    assert.equal(here.texts.size, 1);
  });

  test("go into the queue of their own project while the queues of several follow the tools", () => {
    const inbox = createStore();
    const here = new Storage();
    const there = new Storage();
    const first = new StopMoves(inbox, here, "a");
    const second = new StopMoves(inbox, there, "b");
    first.follow();
    second.follow();
    const move = { ...moveOf(character(), "s1", "p1"), project: "b" };
    inbox.update((state) => ({ ...state, moves: [move] }));
    assert.deepEqual(first.list(), []);
    assert.deepEqual(second.list(), [move]);
    assert.equal(here.texts.size, 0);
    assert.equal(there.texts.size, 1);
  });

  test("wait for their own map when no queue of their project follows the tools", () => {
    const inbox = createStore();
    const move = { ...moveOf(character(), "s1", "p1"), project: "b" };
    inbox.update((state) => ({ ...state, moves: [move] }));
    const first = new StopMoves(inbox, new Storage(), "a");
    first.follow();
    assert.deepEqual(first.list(), []);
    const second = new StopMoves(inbox, new Storage(), "b");
    second.follow();
    assert.deepEqual(second.list(), [move]);
  });

  test("are written by one at a time: the background work where there is one, otherwise the open map", () => {
    const queue = new StopMoves(createStore(), new Storage());
    const [map, background, second] = [{}, {}, {}];
    let heard = 0;
    queue.subscribe(() => (heard += 1));
    assert.equal(queue.writer(), null);
    const leaveMap = queue.claim(map, false);
    assert.equal(queue.writer(), map);
    const leaveBackground = queue.claim(background, true);
    assert.equal(queue.writer(), background);
    const leaveSecond = queue.claim(second, true);
    assert.equal(queue.writer(), background);
    leaveBackground();
    assert.equal(queue.writer(), second);
    leaveSecond();
    assert.equal(queue.writer(), map);
    leaveMap();
    assert.equal(queue.writer(), null);
    assert.equal(heard, 6);
  });

  test("leave a kept text alone that is not a move", () => {
    const storage = new Storage();
    storage.texts.set("tom/s1", "{");
    storage.texts.set("tom/s2", "{\"character\":\"tom\"}");
    assert.deepEqual(new StopMoves(createStore(), storage).list(), []);
    assert.equal(storage.texts.size, 2);
  });
});
