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
 * Tests of the live model against a scripted server: acknowledged cells that a stale read must not lose, resyncs by
 * key, notices, redo of objects, undo during a stroke, tiled fills, unknown cells, bounded viewports, and which history
 * the shell's undo keys reach.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentHistory } from "../contracts/document.ts";
import type { DocumentStore, HostBridge } from "../contracts/host.ts";
import type { LiveAck, LiveJson, LiveStreamEvent } from "../contracts/live.ts";
import type { PartsReadRequest, PartsReadResult } from "../contracts/parts.ts";
import { historyToUse, registerHistorySource } from "../document/store/historySource.ts";
import { seedRange } from "../testing/seeds.ts";
import { encodeGridChunk, GRID_CHUNK_CELLS } from "./chunks.ts";
import { BUSY_FIRST_MS, FILL_SIDE, LivePartsModel, MAX_LOADED, MAX_SET_CELLS, MAX_VIEW_SIDE, NOTICE_GATHER_MS, SLICE_CELLS, SLICE_MS } from "./model.ts";
import type { LiveStep } from "./model.ts";

/** A pin's id. */
const PIN = "019a0000-0000-7000-8000-0000000000a1";

/** A scripted server and the model under test. */
interface Harness {
  /** The model. */
  readonly model: LivePartsModel;
  /** The stored parts. */
  readonly parts: Map<string, unknown>;
  /** The operations sent, in order. */
  readonly sent: { readonly kind: string; readonly data: Record<string, LiveJson> }[];
  /** The toasts shown. */
  readonly toasts: string[];
  /** Whether reads wait until released. */
  holdReads: boolean;
  /** Whether the server numbers created objects, as a stamp does, with a counter in `tmxId`. */
  numbering: boolean;
  /** The answers of the next operations, in order: a refusal's reason, or an empty text to accept. */
  readonly answers: string[];
  /** Releases the reads held, in order. */
  readonly release: () => void;
  /** Hands the model an event of the stream. */
  readonly emit: (event: LiveStreamEvent) => void;
  /** Runs the timers due after a time. */
  readonly advance: (ms: number) => void;
  /** Lets promises settle. */
  readonly settle: () => Promise<void>;
}

/**
 * Builds a model on a scripted server whose operations write cells and objects into its parts.
 *
 * @param parts - the stored parts
 * @returns the harness
 */
function harness(parts: Map<string, unknown> = new Map()): Harness {
  let now = 0;
  const timers: { at: number; run: () => void; live: boolean }[] = [];
  const held: (() => void)[] = [];
  let listener: (event: LiveStreamEvent) => void = () => undefined;
  const sent: Harness["sent"] = [];
  const toasts: string[] = [];
  const self: Harness = {
    model: null as unknown as LivePartsModel,
    parts,
    sent,
    toasts,
    holdReads: false,
    numbering: false,
    answers: [],
    release: () => {
      for (const run of held.splice(0)) {
        run();
      }
    },
    emit: (event) => listener(event),
    advance: (ms) => {
      now += ms;
      for (const timer of [...timers].sort((left, right) => left.at - right.at)) {
        if (timer.live && timer.at <= now) {
          timer.live = false;
          timer.run();
        }
      }
    },
    settle: async () => {
      for (let round = 0; round < 10; round++) {
        await Promise.resolve();
      }
    },
  };
  let counter = 0;
  const write = (data: Record<string, LiveJson>, x: number, y: number, value: number): void => {
    const key = `${String(data.part)}/${String(data.layer)}/${Math.floor(x / 32)},${Math.floor(y / 32)}`;
    const stored = parts.get(key) as Uint32Array | undefined;
    const chunk = stored ?? new Uint32Array(GRID_CHUNK_CELLS);
    chunk[(((y % 32) + 32) % 32) * 32 + (((x % 32) + 32) % 32)] = value;
    parts.set(key, chunk);
  };
  const apply = (kind: string, data: Record<string, LiveJson>): Record<string, LiveJson> | undefined => {
    if (kind === "grid.set") {
      const cells = data.cells as number[];
      for (let index = 0; index < cells.length; index += 3) {
        const [x = 0, y = 0, value = 0] = cells.slice(index, index + 3);
        write(data, x, y, value);
      }
      return undefined;
    }
    if (kind === "grid.fill" || kind === "grid.clear") {
      const [x, y, width, height] = [data.x, data.y, data.width, data.height] as number[];
      const value = kind === "grid.fill" ? (data.value as number) : 0;
      for (let row = y ?? 0; row < (y ?? 0) + (height ?? 0); row++) {
        for (let column = x ?? 0; column < (x ?? 0) + (width ?? 0); column++) {
          write(data, column, row, value);
        }
      }
      return undefined;
    }
    if (kind.startsWith("objects.")) {
      const key = `${String(data.part)}/${String(data.layer)}/0,0`;
      const bucket = { ...((parts.get(key) as Record<string, LiveJson> | undefined) ?? {}) };
      const id = String(data.id);
      const current = bucket[id] as Record<string, LiveJson> | undefined;
      const numbered: Record<string, LiveJson> = self.numbering && kind === "objects.create" ? { tmxId: ++counter } : {};
      const next = kind === "objects.create" ? { ...(data.object as Record<string, LiveJson>), name: `${String((data.object as Record<string, LiveJson>).name)}`, ...numbered }
        : kind === "objects.update" ? { ...current, ...(data.changes as Record<string, LiveJson>) }
          : kind === "objects.move" ? { ...current, x: data.x as number, y: data.y as number } : null;
      if (next === null) {
        bucket[id] = null;
      } else {
        bucket[id] = next;
      }
      parts.set(key, bucket);
      return { object: next };
    }
    return undefined;
  };
  const bridge = {
    hasMessages: () => true,
    language: () => "en",
    registerMessages: () => undefined,
    translate: (_namespace: string, key: string, values?: Readonly<Record<string, string | number>>) =>
      `${key}${values === undefined ? "" : ` ${JSON.stringify(values)}`}`,
    toast: (toast: { readonly message: string }) => toasts.push(toast.message),
    clock: {
      now: () => now,
      schedule: (run: () => void, delay: number) => {
        const timer = { at: now + delay, run, live: true };
        timers.push(timer);
        return () => {
          timer.live = false;
        };
      },
    },
    currentUser: () => ({ username: "me", displayName: "Me", administrator: false }),
    readParts: (_project: string, _document: string, request: PartsReadRequest): Promise<PartsReadResult> => {
      const snapshot = request.keys.flatMap((key) => {
        const stored = parts.get(key);
        if (stored === undefined) {
          return [];
        }
        const content = stored instanceof Uint32Array ? { cells: encodeGridChunk(stored) } : structuredClone(stored);
        return [{ key, content, revision: 1, hash: "h" }];
      });
      const result: PartsReadResult = {
        kind: "parts",
        read: { summary: {} as never, dataVersion: 1, head: null, parts: snapshot, absent: [], omitted: [] },
      };
      return new Promise((resolve) => {
        if (self.holdReads) {
          held.push(() => resolve(result));
        } else {
          resolve(result);
        }
      });
    },
    live: () => ({
      openStream: (_project: string, _document: string, listen: (event: LiveStreamEvent) => void) => {
        listener = listen;
        return {
          send: (kind: string, data: LiveJson): Promise<LiveAck> => {
            const record = data as Record<string, LiveJson>;
            sent.push({ kind, data: record });
            const answer = self.answers.shift() ?? "";
            if (answer !== "") {
              return Promise.resolve({ status: "rejected", reason: answer });
            }
            const echo = apply(kind, record);
            return Promise.resolve(echo === undefined ? { status: "accepted", seq: sent.length } : { status: "accepted", seq: sent.length, data: echo });
          },
          close: () => undefined,
        };
      },
    }),
  } as unknown as HostBridge;
  (self as { model: LivePartsModel }).model = new LivePartsModel(bridge, "p", "d");
  return self;
}

/**
 * Returns a stored chunk with one cell set.
 *
 * @param index - the cell's index
 * @param value - its value
 * @returns the chunk
 */
function chunk(index: number, value: number): Uint32Array {
  const cells = new Uint32Array(GRID_CHUNK_CELLS);
  cells[index] = value;
  return cells;
}

/**
 * Returns a seeded generator of numbers in `[0, 1)`.
 *
 * @param seed - the seed
 * @returns the generator
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Returns a cell as the scripted server stores it.
 *
 * @param run - the harness
 * @param x - the column
 * @param y - the row
 * @returns the stored value; 0 where nothing is stored
 */
function storedCell(run: Harness, x: number, y: number): number {
  const stored = run.parts.get(`tiles/ground/${String(Math.floor(x / 32))},${String(Math.floor(y / 32))}`) as Uint32Array | undefined;
  return stored?.[(y % 32) * 32 + (x % 32)] ?? 0;
}

/**
 * Lists the cells an operation writes, as `x,y` keys.
 *
 * @param op - the operation as sent
 * @returns the cells it writes
 */
function cellsOf(op: { readonly kind: string; readonly data: Record<string, LiveJson> }): string[] {
  if (op.kind === "grid.set") {
    const cells = op.data.cells as number[];
    const keys: string[] = [];
    for (let index = 0; index < cells.length; index += 3) {
      keys.push(`${String(cells[index])},${String(cells[index + 1])}`);
    }
    return keys;
  }
  const [x = 0, y = 0, width = 0, height = 0] = [op.data.x, op.data.y, op.data.width, op.data.height] as number[];
  const keys: string[] = [];
  for (let row = y; row < y + height; row++) {
    for (let column = x; column < x + width; column++) {
      keys.push(`${String(column)},${String(row)}`);
    }
  }
  return keys;
}

/**
 * Loads more chunks than a layer keeps, in a viewport far from the origin, and asks for it again, so the model evicts
 * the loaded chunks no viewport wants any more.
 *
 * @param run - the harness
 * @param holder - the viewport that wants the far region
 * @returns the first column of the far region, whose chunk stays loaded
 */
async function loadFarAndEvict(run: Harness, holder: symbol): Promise<number> {
  const fromX = 100 * 32;
  const far = { x: fromX, y: 0, width: MAX_VIEW_SIDE * 32, height: MAX_VIEW_SIDE * 32 };
  run.model.wantGrid(holder, "tiles", "ground", far);
  for (let round = 0; round < 100 && run.model.gridLoading("tiles", "ground"); round++) {
    await run.settle();
  }
  assert.equal(run.model.gridLoading("tiles", "ground"), false, "the far region loaded");
  assert.ok(run.model.loadedChunks("tiles", "ground") > MAX_LOADED, "more chunks are loaded than a layer keeps");
  run.model.wantGrid(holder, "tiles", "ground", far);
  assert.equal(run.model.loadedChunks("tiles", "ground"), MAX_LOADED);
  return fromX;
}

describe("LivePartsModel", () => {
  test("keeps its own acknowledged cells when a resync's read was served before them", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    assert.equal(run.model.cell("tiles", "ground", 0, 0), 5);

    run.holdReads = true;
    run.emit({ type: "resync" });
    await run.settle();
    const stale = new Map(run.parts);
    run.parts.clear();
    for (const [key, value] of stale) {
      run.parts.set(key, value instanceof Uint32Array ? value.slice() : value);
    }
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[1, 0, 9]]);
    stroke.end();
    await run.settle();
    run.release();
    await run.settle();

    assert.equal(run.model.cell("tiles", "ground", 1, 0), 9);
    run.model.undo();
    await run.settle();
    assert.equal(run.model.cell("tiles", "ground", 1, 0), 0);
    assert.deepEqual(run.toasts, []);
  });

  test("keeps its own acknowledged cells painted into a chunk still being read", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.holdReads = true;
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[2, 0, 7]]);
    stroke.end();
    await run.settle();
    run.parts.set("tiles/ground/0,0", chunk(0, 5));
    run.release();
    await run.settle();
    assert.equal(run.model.cell("tiles", "ground", 2, 0), 7);
    assert.equal(run.model.cell("tiles", "ground", 0, 0), 5);
  });

  test("a resync with keys reads only those chunks, and one during a read reads again after it", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)], ["tiles/ground/1,0", chunk(0, 6)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 64, height: 32 });
    await run.settle();
    run.parts.set("tiles/ground/0,0", chunk(0, 8));
    run.parts.set("tiles/ground/1,0", chunk(0, 9));
    run.holdReads = true;
    run.emit({ type: "resync", keys: ["tiles/ground/0,0", "@head"] });
    await run.settle();
    run.emit({ type: "resync", keys: ["tiles/ground/0,0"] });
    run.holdReads = false;
    run.release();
    await run.settle();
    assert.equal(run.model.cell("tiles", "ground", 0, 0), 8);
    assert.equal(run.model.cell("tiles", "ground", 32, 0), 6, "a chunk the resync did not name is not read again");
  });

  test("shows a notice once per stroke, gathered, and none for operations", async () => {
    const run = harness();
    const by = { id: "ada", username: "ada", displayName: "Ada" };
    run.emit({ type: "op", op: { seq: 1, id: "o", kind: "grid.set", by, data: { part: "tiles", layer: "ground", cells: [1, 1, 1] } } });
    run.emit({ type: "notice", kind: "grid.set", by, data: { part: "tiles", layer: "ground", stroke: "s", cells: 2, x: 1, y: 1, width: 2, height: 1 } });
    run.emit({ type: "notice", kind: "grid.set", by, data: { part: "tiles", layer: "ground", stroke: "s", cells: 1, x: 5, y: 1, width: 1, height: 1 } });
    run.advance(NOTICE_GATHER_MS - 1);
    assert.deepEqual(run.toasts, []);
    run.advance(1);
    assert.deepEqual(run.toasts, ['paintedOver {"person":"Ada","count":3}']);
  });

  test("redoes an undone change of an object", async () => {
    const run = harness(new Map([["pins/markers/0,0", { [PIN]: { name: "Well", x: 1, y: 1 } }]]));
    run.model.wantObjects(Symbol("view"), "pins", "markers", { x: 0, y: 0, width: 512, height: 512 });
    await run.settle();
    run.model.editObject("pins", "markers", PIN, "update", { name: "Old well" });
    await run.settle();
    run.model.undo();
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get(PIN)?.name, "Well");
    assert.equal(run.model.canRedo, true);
    run.model.redo();
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get(PIN)?.name, "Old well");
    assert.deepEqual(run.toasts, []);
    assert.deepEqual(run.sent.map((op) => op.kind), ["objects.update", "objects.update", "objects.update"]);
  });

  test("edits several objects as one step with one label, and undoes and redoes them together", async () => {
    const run = harness(new Map([["pins/markers/0,0", { a: { name: "A", x: 1, y: 1 }, b: { name: "B", x: 5, y: 5 } }]]));
    run.model.wantObjects(Symbol("view"), "pins", "markers", { x: 0, y: 0, width: 512, height: 512 });
    await run.settle();
    const sent = run.model.editObjects(
      [
        { part: "pins", layer: "markers", id: "a", action: "move", value: { x: 11, y: 1 } },
        { part: "pins", layer: "markers", id: "b", action: "move", value: { x: 15, y: 5 } },
        { part: "pins", layer: "markers", id: "gone", action: "delete" },
      ],
      "Moved 2 pins",
    );
    await run.settle();
    assert.equal(sent, 2);
    assert.equal(run.model.undoLabel, "Moved 2 pins");
    assert.equal(new Set(run.sent.map((op) => op.data.stroke)).size, 1, "one stroke for the group");
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("a")?.x, 1);
    assert.equal(run.model.objectsOf("pins", "markers").get("b")?.x, 5);
    assert.equal(run.model.canUndo, false);
    assert.equal(run.model.redoLabel, "Moved 2 pins");
    run.model.redo();
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("a")?.x, 11);
    assert.equal(run.model.objectsOf("pins", "markers").get("b")?.x, 15);
    assert.deepEqual(run.toasts, []);
  });

  test("a group that edits one object twice sends both edits and undoes and redoes them in order, without a false skip", async () => {
    const run = harness(new Map([["pins/markers/0,0", { a: { name: "A", x: 1, y: 1 } }]]));
    run.model.wantObjects(Symbol("view"), "pins", "markers", { x: 0, y: 0, width: 512, height: 512 });
    await run.settle();
    const made = run.model.editObjects([
      { part: "pins", layer: "markers", id: "new", action: "create", value: { name: "N", x: 2, y: 2 } },
      { part: "pins", layer: "markers", id: "new", action: "update", value: { name: "Nora" } },
    ], "Placed");
    assert.equal(made, 2);
    const moved = run.model.editObjects([
      { part: "pins", layer: "markers", id: "a", action: "move", value: { x: 5, y: 1 } },
      { part: "pins", layer: "markers", id: "a", action: "move", value: { x: 9, y: 1 } },
    ], "Moved twice");
    assert.equal(moved, 2);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("new")?.name, "Nora");
    assert.equal(run.model.objectsOf("pins", "markers").get("a")?.x, 9);
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("a")?.x, 1);
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").has("new"), false);
    assert.deepEqual(run.toasts, []);
    assert.equal(run.model.redo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("new")?.name, "Nora");
    assert.equal(run.model.redo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("a")?.x, 9);
    assert.deepEqual(run.toasts, []);
  });

  test("each delete of a group names the other objects the group deletes, so their references to it do not keep it, and so does an undo that deletes", async () => {
    const run = harness(new Map([["pins/markers/0,0", { a: { name: "A", x: 1, y: 1 }, b: { name: "B", x: 5, y: 5 }, c: { name: "C", x: 9, y: 9 } }]]));
    run.model.wantObjects(Symbol("view"), "pins", "markers", { x: 0, y: 0, width: 512, height: 512 });
    await run.settle();
    run.model.editObjects([
      { part: "pins", layer: "markers", id: "a", action: "delete" },
      { part: "pins", layer: "markers", id: "b", action: "delete" },
      { part: "pins", layer: "markers", id: "c", action: "update", value: { name: "Cee" } },
    ], "Deleted");
    await run.settle();
    assert.deepEqual(run.sent.map((op) => [op.kind, op.data.with]), [["objects.delete", ["b"]], ["objects.delete", ["a"]], ["objects.update", undefined]]);
    run.model.editObjects([{ part: "pins", layer: "markers", id: "c", action: "delete" }], "Deleted one");
    await run.settle();
    assert.equal(run.sent[3]?.data.with, undefined, "a single delete names no others");
    assert.equal(run.model.undo(), true);
    assert.equal(run.model.undo(), true);
    await run.settle();
    run.sent.splice(0);
    run.model.editObjects([
      { part: "pins", layer: "markers", id: "n1", action: "create", value: { name: "N1", x: 2, y: 2 } },
      { part: "pins", layer: "markers", id: "n2", action: "create", value: { name: "N2", x: 3, y: 3 } },
    ], "Pasted");
    await run.settle();
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.deepEqual(run.sent.slice(2).map((op) => [op.kind, op.data.with]), [["objects.delete", ["n1"]], ["objects.delete", ["n2"]]]);
  });

  test("an undo of a group leaves the objects someone else changed since, takes back the rest and says how many it left", async () => {
    const run = harness(new Map([["pins/markers/0,0", { a: { name: "A", x: 1, y: 1 }, b: { name: "B", x: 5, y: 5 } }]]));
    run.model.wantObjects(Symbol("view"), "pins", "markers", { x: 0, y: 0, width: 512, height: 512 });
    await run.settle();
    run.model.editObjects([
      { part: "pins", layer: "markers", id: "a", action: "delete" },
      { part: "pins", layer: "markers", id: "b", action: "update", value: { name: "Bee" } },
    ], "Changed");
    await run.settle();
    run.emit({ type: "op", op: { kind: "objects.update", data: { part: "pins", layer: "markers", id: "b", object: { name: "Theirs", x: 5, y: 5 } }, by: { username: "mira", displayName: "Mira" }, seq: 99 } } as unknown as LiveStreamEvent);
    await run.settle();
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("a")?.name, "A", "the deleted object comes back");
    assert.equal(run.model.objectsOf("pins", "markers").get("b")?.name, "Theirs", "their change stays");
    assert.equal(run.toasts.length, 1);
    assert.match(run.toasts[0] ?? "", /objectsSkipped/);
  });

  test("takes the object as the server stored it into the step, so undoing a numbered creation deletes it", async () => {
    const run = harness();
    run.numbering = true;
    run.model.wantObjects(Symbol("view"), "pins", "markers", { x: 0, y: 0, width: 512, height: 512 });
    await run.settle();
    run.model.editObjects([
      { part: "pins", layer: "markers", id: "a", action: "create", value: { name: "A", x: 1, y: 1 } },
      { part: "pins", layer: "markers", id: "b", action: "create", value: { name: "B", x: 2, y: 2 } },
    ], "Pasted 2 pins", "paste");
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("b")?.tmxId, 2);
    assert.match(String(run.sent[0]?.data.stroke), /^paste-/);
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").size, 0);
    assert.equal(run.model.redo(), true);
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").get("a")?.tmxId, 3, "a re-creation gets a fresh number");
    assert.equal(run.model.undo(), true, "and is undone by the number it got");
    await run.settle();
    assert.equal(run.model.objectsOf("pins", "markers").size, 0);
    assert.deepEqual(run.toasts, []);
  });

  test("reads a layer of many objects in many buckets with one scan and one copy per read, and drops a bucket's objects on a reread", async () => {
    // A layer like the collision of a large map: 60,000 objects in 400 buckets. Scanning the objects and copying the
    // shown map per bucket made the read quadratic; a read batch does each once per layer.
    const stored = new Map<string, unknown>();
    for (let bucket = 0; bucket < 400; bucket++) {
      const bx = bucket % 20;
      const by = Math.floor(bucket / 20);
      const objects: Record<string, { x: number; y: number }> = {};
      for (let index = 0; index < 150; index++) {
        objects[`o${String(bucket)}-${String(index)}`] = { x: bx * 512 + index, y: by * 512 + 1 };
      }
      stored.set(`walls/collision/${String(bx)},${String(by)}`, objects);
    }
    const run = harness(stored);
    run.model.wantObjects(Symbol("view"), "walls", "collision", { x: 0, y: 0, width: 20 * 512, height: 20 * 512 });
    await run.settle();
    assert.equal(run.model.objectsOf("walls", "collision").size, 60_000);
    assert.deepEqual(run.model.operationCounts(), { confirmedScans: 1, shownCopies: 1 });

    stored.set("walls/collision/0,0", { moved: { x: 3, y: 3 } });
    run.emit({ type: "resync", keys: ["walls/collision/0,0"] });
    await run.settle();
    const shown = run.model.objectsOf("walls", "collision");
    assert.equal(shown.size, 60_000 - 150 + 1);
    assert.equal(shown.has("o0-0"), false);
    assert.equal(shown.get("moved")?.x, 3);
    assert.deepEqual(run.model.operationCounts(), { confirmedScans: 2, shownCopies: 2 });
  });

  test("replays the operations buffered while buckets load with one copy of the shown map", async () => {
    const stored = new Map<string, unknown>([
      ["walls/collision/0,0", { a: { x: 1, y: 1 } }],
      ["walls/collision/1,0", { b: { x: 513, y: 1 } }],
    ]);
    const run = harness(stored);
    run.holdReads = true;
    run.model.wantObjects(Symbol("view"), "walls", "collision", { x: 0, y: 0, width: 1024, height: 512 });
    await run.settle();
    const by = { id: "ada", username: "ada", displayName: "Ada" };
    for (let index = 0; index < 20; index++) {
      const data = { part: "walls", layer: "collision", id: `n${String(index)}`, object: { x: 2 + index, y: 2 } };
      run.emit({ type: "op", op: { seq: index + 1, id: `op${String(index)}`, kind: "objects.create", by, data } });
    }
    const before = run.model.operationCounts();
    run.release();
    await run.settle();
    assert.equal(run.model.objectsOf("walls", "collision").size, 22);
    const after = run.model.operationCounts();
    assert.equal(after.shownCopies - before.shownCopies, 1);
    assert.equal(after.confirmedScans - before.confirmedScans, 1);
  });

  test("evicts many buckets with one scan of the objects and one copy of the shown map", async () => {
    const side = MAX_VIEW_SIDE * 512;
    const stored = new Map<string, unknown>([
      ["walls/collision/0,0", { a: { x: 1, y: 1 } }],
      ["walls/collision/5,5", { b: { x: 5 * 512 + 1, y: 5 * 512 + 1 } }],
    ]);
    const run = harness(stored);
    const first = Symbol("first");
    run.model.wantObjects(first, "walls", "collision", { x: 0, y: 0, width: side, height: side });
    await run.settle();
    run.model.releaseObjects(first, "walls", "collision");
    const second = Symbol("second");
    const far = { x: side * 2, y: 0, width: side, height: side };
    run.model.wantObjects(second, "walls", "collision", far);
    await run.settle();
    assert.equal(run.model.objectsOf("walls", "collision").size, 2);
    const before = run.model.operationCounts();
    // Both regions are loaded now, twice what may stay: wanting the second again drops every bucket of the first.
    run.model.wantObjects(second, "walls", "collision", far);
    const after = run.model.operationCounts();
    assert.equal(run.model.objectsOf("walls", "collision").size, 0);
    assert.equal(after.confirmedScans - before.confirmedScans, 1);
    assert.equal(after.shownCopies - before.shownCopies, 1);
  });

  test("an undo during a stroke ends the stroke first, so its last slice never lands after the undo", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[3, 0, 4]]);
    run.model.undo();
    await run.settle();
    stroke.paint([[4, 0, 4]]);
    run.advance(SLICE_MS);
    await run.settle();
    assert.deepEqual(run.sent.map((op) => op.data.cells), [[3, 0, 4], [3, 0, 0]]);
    assert.equal(run.model.cell("tiles", "ground", 3, 0), 0);
  });

  test("an undo pressed while a slice waits out a busy answer goes after it, so the undo stands", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    run.answers.push("busy");
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[3, 0, 4]]);
    stroke.end();
    await run.settle();
    run.model.undo();
    await run.settle();
    assert.equal(run.sent.length, 1, "the undo waits behind the slice that is to go again");
    run.advance(BUSY_FIRST_MS);
    await run.settle();
    // The undo waits until the slice is answered, so it knows what the server held before the cell and never writes
    // back over a value someone else painted meanwhile; it then writes the cell, and what was meant last wins.
    assert.deepEqual(run.sent.map((op) => op.data.cells), [[3, 0, 4], [3, 0, 4], [3, 0, 0]]);
    assert.equal((run.parts.get("tiles/ground/0,0") as Uint32Array)[3], 0);
    assert.equal(run.model.cell("tiles", "ground", 3, 0), 0);
  });

  test("a later stroke over the same cells goes after a slice that waits out a busy answer", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    run.answers.push("busy");
    const first = run.model.beginStroke("tiles", "ground");
    first.paint([[3, 0, 4]]);
    first.end();
    await run.settle();
    const second = run.model.beginStroke("tiles", "ground");
    second.paint([[3, 0, 6]]);
    second.end();
    await run.settle();
    run.advance(BUSY_FIRST_MS);
    await run.settle();
    assert.equal((run.parts.get("tiles/ground/0,0") as Uint32Array)[3], 6);
    assert.equal(run.model.cell("tiles", "ground", 3, 0), 6);
  });

  test("a stroke refused because its layer was locked keeps what the server took, keeps the rest for the person and says so", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[3, 0, 4]]);
    run.advance(SLICE_MS);
    await run.settle();
    run.answers.push("locked");
    stroke.paint([[4, 0, 6]]);
    stroke.end();
    await run.settle();
    assert.equal(run.sent.length, 2, "nothing is sent to a locked layer to take the accepted slice back");
    assert.equal(run.model.cell("tiles", "ground", 3, 0), 4);
    assert.equal(run.model.cell("tiles", "ground", 4, 0), 0, "the map shows what is stored");
    assert.deepEqual(run.model.covered(), [{ part: "tiles", layer: "ground", cells: 1, region: { x: 4, y: 0, width: 1, height: 1 } }], "the refused cell is kept and offered back");
    // This harness has no browser storage, so the person is also told to decide before the page goes.
    // The view that offers it tells the person, once, with the count it offers (the map's late painting notice).
    assert.deepEqual(run.toasts, ["coveredNotKept"]);
    // Once the layer is unlocked, the person puts it on top.
    assert.equal(run.model.paintCovered(["tiles/ground"]), true);
    await run.settle();
    assert.equal(storedCell(run, 4, 0), 6);
    assert.deepEqual(run.model.covered(), []);
  });

  test("of a stroke whose slices are all refused as locked, every cell is kept; letting them go leaves the map as it is", async () => {
    const run = harness();
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    run.answers.push("locked", "locked");
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[1, 1, 2]]);
    run.advance(SLICE_MS);
    await run.settle();
    stroke.paint([[2, 1, 2]]);
    stroke.end();
    await run.settle();
    assert.equal(run.model.covered()[0]?.cells, 2);
    // This harness has no browser storage, so the person is also told to decide before the page goes.
    assert.deepEqual(run.toasts, ["coveredNotKept"], "the view that offers the cells tells the person, once");
    run.model.dropCovered(["tiles/ground"]);
    assert.deepEqual(run.model.covered(), []);
    assert.equal(storedCell(run, 1, 1), 0);
    assert.equal(run.model.canUndo, false, "nothing of the stroke is left to take back");
  });

  test("a lock that arrives at any point of a stroke never loses a cell: what was refused is offered and lands once unlocked, seeded", async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 400, 60)) {
      const random = mulberry32(seed);
      const run = harness();
      run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
      await run.settle();
      const slices = 1 + Math.floor(random() * 6);
      const lockAt = Math.floor(random() * (slices + 1));
      // What the person meant last, per cell.
      const meant = new Map<string, number>();
      const stroke = run.model.beginStroke("tiles", "ground");
      for (let slice = 0; slice < slices; slice++) {
        if (slice === lockAt) {
          // The lock is set: every operation from now on is refused, also slices sent before but answered after.
          run.answers.push(...Array.from({ length: 200 }, () => "locked"));
        }
        const cells: [number, number, number][] = Array.from({ length: 1 + Math.floor(random() * 5) }, () => [Math.floor(random() * 6), Math.floor(random() * 3), 1 + Math.floor(random() * 9)]);
        stroke.paint(cells);
        cells.forEach(([x, y, value]) => meant.set(`${String(x)},${String(y)}`, value));
        if (random() < 0.7) {
          run.advance(SLICE_MS);
          await run.settle();
        }
      }
      stroke.end();
      await run.settle();
      const missing = [...meant].filter(([key, value]) => {
        const [x = 0, y = 0] = key.split(",").map(Number);
        return storedCell(run, x, y) !== value;
      });
      // A refused cell may hold the person's value already, from an earlier slice the server took: it is offered too.
      const offered = run.model.covered().reduce((sum, painting) => sum + painting.cells, 0);
      if (offered < missing.length) {
        failures.push(`seed ${String(seed)}: ${String(missing.length)} cells not stored, ${String(offered)} offered`);
        continue;
      }
      // The layer is unlocked again, and the person puts theirs on top.
      run.answers.length = 0;
      if (offered > 0) {
        run.model.paintCovered(["tiles/ground"]);
        await run.settle();
      }
      const lost = [...meant].filter(([key, value]) => {
        const [x = 0, y = 0] = key.split(",").map(Number);
        return storedCell(run, x, y) !== value;
      });
      if (lost.length > 0 || run.model.covered().length > 0) {
        failures.push(`seed ${String(seed)}: lost ${lost.map(([key]) => key).join(" ")} after putting it on top`);
      }
    }
    assert.deepEqual(failures, []);
  });

  test("an undo refused because the layer was locked leaves the history as it was, so the same undo works once unlocked", async () => {
    const run = harness();
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    for (const value of [2, 3]) {
      const stroke = run.model.beginStroke("tiles", "ground");
      stroke.paint([[1, 1, value], [2, 1, value]]);
      stroke.end();
      await run.settle();
    }
    run.answers.push("locked");
    run.model.undo();
    await run.settle();
    assert.deepEqual([storedCell(run, 1, 1), run.model.cell("tiles", "ground", 1, 1)], [3, 3], "the stroke stands");
    assert.equal(run.model.canRedo, false, "nothing was undone, so nothing waits to be redone");
    assert.equal(run.model.canUndo, true);
    assert.deepEqual(run.model.covered(), [], "an undo is no painting to offer");
    assert.deepEqual(run.toasts, ["undoLocked"], "the person hears once that nothing changed and to undo again");
    // The layer is unlocked: the same Ctrl+Z takes the second stroke back, the next one the first.
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.deepEqual([storedCell(run, 1, 1), storedCell(run, 2, 1)], [2, 2]);
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.deepEqual([storedCell(run, 1, 1), storedCell(run, 2, 1)], [0, 0]);
  });

  test("a redo refused because the layer was locked stays to be redone once unlocked, and is not offered as painting", async () => {
    const run = harness();
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[1, 1, 2]]);
    stroke.end();
    await run.settle();
    run.model.undo();
    await run.settle();
    assert.equal(storedCell(run, 1, 1), 0);
    run.answers.push("locked");
    run.model.redo();
    await run.settle();
    assert.deepEqual([storedCell(run, 1, 1), run.model.cell("tiles", "ground", 1, 1)], [0, 0]);
    assert.deepEqual([run.model.canUndo, run.model.canRedo], [false, true], "the history is as before the redo");
    assert.deepEqual(run.model.covered(), []);
    assert.deepEqual(run.toasts, ["redoLocked"]);
    assert.equal(run.model.redo(), true);
    await run.settle();
    assert.equal(storedCell(run, 1, 1), 2);
  });

  test("an undo whose first slice is refused as locked and whose second lands keeps the refused cells to undo once unlocked", async () => {
    const run = harness();
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 64, height: 64 });
    await run.settle();
    const cells: [number, number, number][] = Array.from({ length: SLICE_CELLS + 10 }, (_, at) => [at % 64, Math.floor(at / 64), 7]);
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint(cells);
    stroke.end();
    await run.settle();
    run.answers.push("locked", "");
    run.model.undo();
    await run.settle();
    const standing = cells.filter(([x, y]) => storedCell(run, x, y) === 7).length;
    assert.ok(standing > 0 && standing < cells.length, "one slice was taken back, the other was refused");
    assert.deepEqual([run.model.canUndo, run.model.canRedo], [true, true]);
    assert.equal(run.model.undo(), true, "the refused part is still there to undo");
    await run.settle();
    assert.equal(cells.filter(([x, y]) => storedCell(run, x, y) !== 0).length, 0);
    assert.equal(run.model.redo(), true);
    await run.settle();
    assert.equal(run.model.redo(), true);
    await run.settle();
    assert.equal(cells.filter(([x, y]) => storedCell(run, x, y) !== 7).length, 0, "both parts redo to the stroke");
  });

  test("undo and redo refused while the layer is locked never change the history, and after the unlock everything can be taken back, seeded", async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 300, 40)) {
      const random = mulberry32(seed);
      const run = harness();
      run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
      await run.settle();
      let locked = false;
      const snapshot = (): string => JSON.stringify([[0, 1, 2, 3, 4, 5].map((x) => storedCell(run, x, 0)), run.model.canUndo, run.model.canRedo, run.model.undoLabel, run.model.redoLabel]);
      for (let step = 0; step < 14; step++) {
        const roll = random();
        if (roll < 0.2) {
          locked = !locked;
        } else if (roll < 0.5 && !locked) {
          const stroke = run.model.beginStroke("tiles", "ground");
          stroke.paint(Array.from({ length: 1 + Math.floor(random() * 3) }, (): [number, number, number] => [Math.floor(random() * 6), 0, 1 + Math.floor(random() * 9)]));
          stroke.end();
          await run.settle();
        } else {
          const before = snapshot();
          run.answers.length = 0;
          if (locked) {
            run.answers.push(...Array.from({ length: 20 }, () => "locked"));
          }
          if (roll < 0.75) {
            run.model.undo();
          } else {
            run.model.redo();
          }
          await run.settle();
          if (locked && snapshot() !== before) {
            failures.push(`seed ${String(seed)} step ${String(step)}: a refused ${roll < 0.75 ? "undo" : "redo"} changed ${before} to ${snapshot()}`);
            break;
          }
        }
      }
      run.answers.length = 0;
      for (let guard = 0; guard < 40 && run.model.canUndo; guard++) {
        run.model.undo();
        await run.settle();
      }
      const left = [0, 1, 2, 3, 4, 5].filter((x) => storedCell(run, x, 0) !== 0);
      if (left.length > 0) {
        failures.push(`seed ${String(seed)}: cells ${left.join(" ")} could not be taken back after the unlock`);
      }
    }
    assert.deepEqual(failures, []);
  });

  test("a cell written by an accepted and by a refused slice of a stroke is taken back to its value before it", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[3, 0, 4]]);
    run.advance(SLICE_MS);
    await run.settle();
    run.answers.push("unknown-tile");
    stroke.paint([[3, 0, 8]]);
    stroke.end();
    await run.settle();
    assert.deepEqual(run.sent.at(-1)?.data.cells, [3, 0, 0]);
    assert.equal((run.parts.get("tiles/ground/0,0") as Uint32Array)[3], 0);
    assert.equal(run.model.cell("tiles", "ground", 3, 0), 0);
  });

  test("a rectangle over 4,096 cells answered busy after a later own write goes again around that write, which stands", async () => {
    const run = harness();
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 128, height: 128 });
    await run.settle();
    run.answers.push("busy");
    run.model.fill("tiles", "ground", { x: 0, y: 0, width: 100, height: 100 }, 3, "Filled");
    // The rectangle went out before its busy answer came back; this stroke goes out before that answer as well.
    const stroke = run.model.beginStroke("tiles", "ground", "Painted");
    stroke.paint([[40, 40, 9], [41, 40, 9]]);
    stroke.end();
    assert.equal(run.sent.length, 2, "both left before the busy answer came back");
    await run.settle();
    run.advance(BUSY_FIRST_MS);
    await run.settle();
    const resend = run.sent.slice(2);
    assert.ok(resend.length > 1, "the rectangle went again in parts");
    assert.ok(resend.length <= 8, `the parts stay few: ${String(resend.length)}`);
    for (const op of resend) {
      if (op.kind === "grid.set") {
        assert.ok((op.data.cells as number[]).length / 3 <= MAX_SET_CELLS, "a set within what the server takes");
      } else {
        assert.equal(op.kind, "grid.fill");
        assert.ok((op.data.width as number) <= FILL_SIDE && (op.data.height as number) <= FILL_SIDE, "a rectangle within what the server takes");
      }
      assert.equal(op.data.stroke, run.sent[0]?.data.stroke, "every part keeps the rectangle's stroke");
    }
    const written = resend.flatMap(cellsOf);
    assert.equal(written.length, 100 * 100 - 2, "every cell but the later ones, each once");
    assert.equal(new Set(written).size, written.length);
    assert.ok(!written.includes("40,40") && !written.includes("41,40"), "the later own write is left out");
    assert.equal(storedCell(run, 40, 40), 9);
    assert.equal(storedCell(run, 41, 40), 9);
    assert.equal(storedCell(run, 0, 0), 3);
    assert.equal(storedCell(run, 99, 99), 3);
    assert.equal(storedCell(run, 100, 0), 0);
    assert.equal(run.model.cell("tiles", "ground", 40, 40), 9);
    assert.equal(run.model.cell("tiles", "ground", 42, 40), 3);
    assert.deepEqual(run.toasts, []);
    // The stroke and the rectangle are one undo step each; undoing both leaves the layer as it was.
    assert.equal(run.model.undoLabel, "Painted");
    assert.equal(run.model.undo(), true);
    assert.equal(run.model.undoLabel, "Filled");
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.equal(run.model.undo(), false, "nothing more to undo");
    for (const [x, y] of [[0, 0], [40, 40], [41, 40], [99, 99]] as const) {
      assert.equal(storedCell(run, x, y), 0, `${String(x)},${String(y)} back to empty`);
    }
  });

  test("the resend of the largest rectangle around later writes in every other chunk stays bounded and within the server's limits", async () => {
    const run = harness();
    // Off the chunk lines, so the rectangle touches 17 × 17 chunks.
    const region = { x: 16, y: 16, width: FILL_SIDE, height: FILL_SIDE };
    run.answers.push("busy");
    run.model.fill("tiles", "ground", region, 3);
    const later: [number, number, number][] = [];
    for (let chunkY = 0; chunkY <= 16; chunkY++) {
      for (let chunkX = (chunkY % 2); chunkX <= 16; chunkX += 2) {
        later.push([Math.max(region.x, chunkX * 32) + 1, Math.max(region.y, chunkY * 32) + 1, 9]);
      }
    }
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint(later);
    stroke.end();
    await run.settle();
    run.advance(BUSY_FIRST_MS);
    await run.settle();
    const resend = run.sent.slice(2);
    assert.ok(resend.length <= 17 * 9 + 64, `at most 217 operations: ${String(resend.length)}`);
    for (const op of resend) {
      if (op.kind === "grid.set") {
        const cells = cellsOf(op);
        assert.ok(cells.length <= MAX_SET_CELLS);
        assert.ok(new Set(cells.map((cell) => cell.split(",").map((number) => Math.floor(Number(number) / 32)).join(","))).size <= 289);
      } else {
        assert.ok((op.data.width as number) <= FILL_SIDE && (op.data.height as number) <= FILL_SIDE);
      }
    }
    const written = resend.flatMap(cellsOf);
    assert.equal(written.length, FILL_SIDE * FILL_SIDE - later.length, "every other cell once");
    assert.equal(new Set(written).size, written.length);
    for (const [x, y] of later) {
      assert.equal(storedCell(run, x, y), 9);
    }
    assert.equal(storedCell(run, 16, 16), 3);
    assert.equal(storedCell(run, 16 + FILL_SIDE - 1, 16 + FILL_SIDE - 1), 3);
  });

  test("a rectangle split around a later own write and refused in part is taken back exactly", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 128, height: 128 });
    await run.settle();
    run.answers.push("busy");
    run.model.fill("tiles", "ground", { x: 0, y: 0, width: 100, height: 100 }, 3);
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[40, 40, 9]]);
    stroke.end();
    await run.settle();
    // The stroke is accepted; of the rectangle's parts the first is accepted and the second refused.
    run.answers.push("", "unknown-tile");
    run.advance(BUSY_FIRST_MS);
    await run.settle();
    for (let y = 0; y < 100; y++) {
      for (let x = 0; x < 100; x++) {
        const expected = x === 40 && y === 40 ? 9 : x === 0 && y === 0 ? 5 : 0;
        assert.equal(storedCell(run, x, y), expected, `stored ${String(x)},${String(y)}`);
        assert.equal(run.model.cell("tiles", "ground", x, y), expected, `shown ${String(x)},${String(y)}`);
      }
    }
    assert.ok(run.toasts.some((toast) => toast.startsWith("rolledBack")), "the person is told");
    assert.equal(run.model.undo(), true, "the stroke's step stays");
  });

  test("a refused stroke is taken back where its chunks are loaded, and cells of an evicted chunk are left alone and counted", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    const near = Symbol("near");
    const far = Symbol("far");
    run.model.wantGrid(near, "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    run.model.wantGrid(far, "tiles", "ground", { x: 100 * 32, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[3, 0, 4], [3201, 0, 6]]);
    run.advance(SLICE_MS);
    await run.settle();
    run.model.releaseGrid(near, "tiles", "ground");
    const fromX = await loadFarAndEvict(run, far);
    assert.equal(run.model.chunk("tiles", "ground", 0, 0), null, "the chunk no viewport wants is evicted");
    assert.notEqual(run.model.chunk("tiles", "ground", fromX / 32, 0), null);
    const before = run.sent.length;
    run.answers.push("unknown-tile");
    stroke.paint([[3202, 0, 7]]);
    stroke.end();
    await run.settle();
    const writtenBack = run.sent.slice(before + 1);
    assert.deepEqual(writtenBack.map((op) => op.data.cells), [[3201, 0, 0]], "only the loaded cell is taken back");
    assert.equal(storedCell(run, 3, 0), 4, "the evicted cell is never taken for empty");
    assert.equal(storedCell(run, 3201, 0), 0);
    assert.equal(storedCell(run, 3202, 0), 0);
    assert.deepEqual(run.toasts, ['unloadedSkipped {"count":1}', 'rolledBack {"count":1}']);
  });

  test("an undo whose step reaches into an evicted chunk writes back the loaded cells and leaves the others, counted", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    const near = Symbol("near");
    const far = Symbol("far");
    run.model.wantGrid(near, "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    run.model.wantGrid(far, "tiles", "ground", { x: 100 * 32, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground", "Painted");
    stroke.paint([[3, 0, 4], [3201, 0, 6]]);
    stroke.end();
    await run.settle();
    run.model.releaseGrid(near, "tiles", "ground");
    await loadFarAndEvict(run, far);
    const before = run.sent.length;
    assert.equal(run.model.undo(), true);
    await run.settle();
    assert.deepEqual(run.sent.slice(before).map((op) => op.data.cells), [[3201, 0, 0]]);
    assert.equal(storedCell(run, 3, 0), 4, "the evicted cell is never taken for empty");
    assert.equal(storedCell(run, 3201, 0), 0);
    assert.deepEqual(run.toasts, ['unloadedSkipped {"count":1}']);
    // The redo takes back exactly what the undo wrote.
    assert.equal(run.model.redo(), true);
    await run.settle();
    assert.deepEqual(run.sent.slice(before + 1).map((op) => op.data.cells), [[3201, 0, 6]]);
    assert.equal(storedCell(run, 3201, 0), 6);
    assert.equal(storedCell(run, 3, 0), 4);
  });

  test("sends a fill wider than the server takes in tiles under one stroke, as one undo step", async () => {
    const run = harness();
    run.model.fill("tiles", "ground", { x: 0, y: 0, width: FILL_SIDE + 1, height: 1 }, 3);
    await run.settle();
    assert.deepEqual(run.sent.map((op) => [op.kind, op.data.width, op.data.stroke === run.sent[0]?.data.stroke]),
      [["grid.fill", FILL_SIDE, true], ["grid.fill", 1, true]]);
  });

  test("counts cells painted where nothing was loaded as left alone by an undo, which then reports it did nothing", async () => {
    const run = harness();
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[1, 1, 2]]);
    stroke.end();
    await run.settle();
    assert.equal(run.model.undo(), false);
    assert.deepEqual(run.toasts, ['unloadedSkipped {"count":1}']);
    assert.equal(run.model.undo(), false, "nothing left to undo");
  });

  test("names its strokes and object steps for the shell's undo and redo, and keeps the words through both", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground", "Paint stroke");
    stroke.paint([[3, 0, 4]]);
    stroke.end();
    run.model.fill("tiles", "ground", { x: 0, y: 1, width: 2, height: 1 }, 7);
    assert.equal(run.model.undoLabel, null, "a fill without words");
    assert.equal(run.model.undo(), true);
    assert.equal(run.model.undoLabel, "Paint stroke");
    assert.equal(run.model.undo(), true);
    assert.equal(run.model.redoLabel, "Paint stroke");
    assert.equal(run.model.redo(), true);
    assert.equal(run.model.undoLabel, "Paint stroke");
    run.model.editObject("pins", "markers", "well", "create", { name: "Well", x: 1, y: 1 }, "Well placed");
    assert.equal(run.model.undoLabel, "Well placed");
  });

  test("a view's own step sits in the history in order with the strokes, and undo and redo take it back and bring it back in turn", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const stroke = run.model.beginStroke("tiles", "ground", "Paint stroke");
    stroke.paint([[3, 0, 4]]);
    stroke.end();
    await run.settle();
    let name = "Tile Layer 2";
    const step = (from: string, to: string): LiveStep => ({
      label: `Renamed ${from} to ${to}`,
      revert: () => {
        if (name !== to) {
          return null;
        }
        name = from;
        return step(to, from);
      },
    });
    name = "Floor";
    assert.equal(run.model.recordStep(step("Tile Layer 2", "Floor")), true);
    assert.equal(run.model.undoLabel, "Renamed Tile Layer 2 to Floor");
    assert.equal(run.model.undo(), true);
    assert.equal(name, "Tile Layer 2");
    assert.equal(run.model.redoLabel, "Renamed Floor to Tile Layer 2");
    assert.equal(run.model.undoLabel, "Paint stroke", "the stroke before it is next");
    assert.equal(run.model.redo(), true);
    assert.equal(name, "Floor");
    // A step that finds nothing to take back leaves the history.
    name = "Changed by someone else";
    assert.equal(run.model.undo(), false);
    assert.equal(run.model.canRedo, false);
    assert.equal(run.model.undoLabel, "Paint stroke");
  });

  test("a new view step drops the redo steps, and a tab that only reads records none", async () => {
    const run = harness();
    const noop: LiveStep = { label: "noop", revert: () => noop };
    run.model.recordStep(noop);
    run.model.undo();
    assert.equal(run.model.canRedo, true);
    run.model.recordStep(noop);
    assert.equal(run.model.canRedo, false);
    run.model.setReading(true);
    assert.equal(run.model.recordStep(noop), false);
  });

  test("a stroke refused because its layer was deleted keeps what the server took, takes nothing back and names the refused cells", async () => {
    const run = harness(new Map([["tiles/ground/0,0", chunk(0, 5)]]));
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
    await run.settle();
    const refusals: { target: string; reason: string; cells: readonly (readonly number[])[] }[] = [];
    run.model.onRefused((target, reason, refused) => refusals.push({ target, reason, cells: refused.cells }));
    const stroke = run.model.beginStroke("tiles", "ground");
    stroke.paint([[3, 0, 4]]);
    run.advance(SLICE_MS);
    await run.settle();
    run.answers.push("unknown-layer");
    stroke.paint([[4, 0, 6], [5, 0, 7]]);
    stroke.end();
    await run.settle();
    assert.equal(run.sent.length, 2, "nothing is sent to a deleted layer to take the accepted slice back");
    assert.equal(storedCell(run, 3, 0), 4, "the accepted slice stays stored with the layer");
    assert.deepEqual(refusals, [{ target: "tiles/ground", reason: "unknown-layer", cells: [[4, 0, 6], [5, 0, 7]] }]);
    assert.deepEqual(run.toasts, ['stoppedGone {"count":1,"refused":2}']);
  });

  test("loads at most a bounded area of a huge viewport", async () => {
    const run = harness();
    run.holdReads = true;
    run.model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 100_000, height: 100_000 });
    run.holdReads = false;
    run.release();
    await run.settle();
    assert.ok(run.model.loadedChunks("tiles", "ground") <= MAX_VIEW_SIDE * MAX_VIEW_SIDE);
  });

  test("the shell's undo keys reach the view's history while it has a step, else the store's", () => {
    const store = {} as DocumentStore;
    const own: DocumentHistory = { canUndo: true, canRedo: true, undo: () => undefined, redo: () => undefined };
    const view = { canUndo: false, canRedo: true, undo: () => undefined, redo: () => undefined };
    assert.equal(historyToUse(store, own, false), own);
    const release = registerHistorySource(store, view);
    assert.equal(historyToUse(store, own, false), own, "nothing to undo in the view");
    assert.equal(historyToUse(store, own, true), view);
    release();
    assert.equal(historyToUse(store, own, true), own);
  });
});
