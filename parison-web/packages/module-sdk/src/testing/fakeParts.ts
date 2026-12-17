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
 * The fake server's live operations on grids and object sets: what the real server does to the stored parts, without
 * a module's rules.
 *
 * @packageDocumentation
 */

import type { LiveJson, LivePerson } from "../contracts/live.ts";
import { mergeChanges } from "../grid/model.ts";
import { bucketOf, cellIndex, chunkOf, decodeGridChunk, encodeGridChunk, GRID_CHUNK_CELLS, gridChunkKey, isLayerId, objectBucketKey } from "../grid/chunks.ts";

/** The operation kinds handled. */
export const FAKE_PART_KINDS: ReadonlySet<string> = new Set(["grid.set", "grid.fill", "grid.clear", "objects.create", "objects.update", "objects.move", "objects.delete"]);

/** What applying an operation gave: the parts to write and the payload for the others, or a refusal. */
export type FakePartOutcome =
  | {
      /** The new content per key; `undefined` removes the part. */
      readonly parts: ReadonlyMap<string, unknown>;
      /** The payload for the others, without the version. */
      readonly data: Record<string, LiveJson>;
      /** What only the sender's acknowledgment carries, or `undefined`. */
      readonly echo?: LiveJson;
      /** The notices of the people painted over, by participant id (the account id of a person in a browser). */
      readonly notices: ReadonlyMap<string, LiveJson>;
    }
  | { readonly reason: string };

/** What is known of the last write of a cell. */
export interface FakeWriter {
  /** Who changed the cell last, or `null` when it was only written with the value it held. */
  readonly by: LivePerson | null;
  /** The document version of that change, `0` when none is known. */
  readonly version: number;
  /** The stroke that wrote it last, also with the value it held. */
  readonly stroke: string;
  /** Whether that was an undo, so the cell belongs to no stroke. */
  readonly back: boolean;
  /** The value that edit found there. */
  readonly found: number;
  /** The stroke that had painted what that edit painted over or, for a cell put back, what lies there now. */
  readonly beneath: string | null;
}

/** Who wrote each cell last, by `part/layer/x,y`. */
export type FakeWriters = Map<string, FakeWriter>;

/**
 * Applies a live operation on a grid or an object set to a document's parts, as the server does.
 *
 * @param parts - the document's parts by key
 * @param kind - the operation's kind
 * @param raw - its payload
 * @param by - who sent it
 * @param writers - who wrote which cells, updated in place
 * @param version - the document version the operation makes
 * @param late - whether it was made without a connection, so its painting leaves what others changed since its `seen`
 * @returns the parts to write and the payload, or the reason of a refusal
 */
export function applyFakePartOp(
  parts: Readonly<Record<string, unknown>>,
  kind: string,
  raw: LiveJson,
  by: LivePerson,
  writers: FakeWriters,
  version = 0,
  late = false,
): FakePartOutcome {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return { reason: "invalid" };
  }
  const data = raw as Readonly<Record<string, LiveJson>>;
  const { part, layer } = data;
  if (typeof part !== "string" || typeof layer !== "string" || !isLayerId(layer)) {
    return { reason: "invalid" };
  }
  const stroke = typeof data.stroke === "string" ? data.stroke : `fake-${Math.random().toString(36).slice(2)}`;
  return kind.startsWith("grid.") ? gridOp(parts, kind, data, part, layer, stroke, by, writers, version, late) : objectOp(parts, kind, data, part, layer, stroke);
}

/**
 * Tells whether a JSON value is a cell's value.
 *
 * @param value - the JSON value
 * @returns `true` for an unsigned 32-bit number
 */
function isCellValue(value: LiveJson | undefined): value is number {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) <= 0xffffffff;
}

/**
 * Applies a grid operation.
 *
 * @param parts - the parts
 * @param kind - the kind
 * @param data - the payload
 * @param part - the grid kind
 * @param layer - the layer
 * @param stroke - the stroke id
 * @param by - who sent it
 * @param writers - who wrote which cells
 * @param version - the document version the operation makes
 * @param late - whether it was made without a connection
 * @returns the outcome
 */
function gridOp(
  parts: Readonly<Record<string, unknown>>,
  kind: string,
  data: Readonly<Record<string, LiveJson>>,
  part: string,
  layer: string,
  stroke: string,
  by: LivePerson,
  writers: FakeWriters,
  version: number,
  late: boolean,
): FakePartOutcome {
  const cells: [number, number, number][] = [];
  let expect: readonly LiveJson[] | null = null;
  const undoes = typeof data.undoes === "string" ? data.undoes : null;
  const own = Array.isArray(data.own) ? data.own : null;
  if (kind === "grid.set") {
    const list = data.cells;
    if (!Array.isArray(list) || list.length % 3 !== 0) {
      return { reason: "invalid" };
    }
    if (data.expect !== undefined && data.expect !== null) {
      if (!Array.isArray(data.expect) || data.expect.length !== list.length / 3 || !data.expect.every((value) => isCellValue(value) || (undoes !== null && typeof value === "number" && isCellValue(-1 - value)))) {
        return { reason: "invalid" };
      }
      expect = data.expect;
    }
    const values = list as readonly LiveJson[];
    for (let index = 0; index < values.length; index += 3) {
      const [x, y, value] = [values[index], values[index + 1], values[index + 2]];
      if (!Number.isInteger(x) || !Number.isInteger(y) || !Number.isInteger(value) || (value as number) < 0 || (value as number) > 0xffffffff) {
        return { reason: "invalid" };
      }
      cells.push([x as number, y as number, value as number]);
    }
  } else {
    const { x, y, width, height } = data;
    if (!Number.isInteger(x) || !Number.isInteger(y) || !Number.isInteger(width) || !Number.isInteger(height) || (width as number) < 1 || (height as number) < 1 || (width as number) > 512 || (height as number) > 512) {
      return { reason: "invalid" };
    }
    const value = kind === "grid.fill" ? data.value : 0;
    if (!Number.isInteger(value)) {
      return { reason: "invalid" };
    }
    for (let row = y as number; row < (y as number) + (height as number); row++) {
      for (let column = x as number; column < (x as number) + (width as number); column++) {
        cells.push([column, row, value as number]);
      }
    }
  }
  const chunks = new Map<string, Uint32Array>();
  const dirty = new Set<string>();
  const over = new Map<string, { person: LivePerson; cells: number; minX: number; minY: number; maxX: number; maxY: number }>();
  // As the server: what each named cell held before, and the cells an undo left because they changed since.
  const was: number[] = [];
  const kept: number[] = [];
  const sent: number[] = [];
  const owned: number[] = [];
  // As runs of one row: what late painting left because somebody else changed it since its painter saw it.
  const covered: number[] = [];
  const seen = typeof data.seen === "number" ? data.seen : 0;
  // Who wrote the cells before the operation, also where it names a cell twice.
  const found = new Map(cells.map(([x, y]) => [`${String(x)},${String(y)}`, writers.get(`${part}/${layer}/${String(x)},${String(y)}`)]));
  for (const [at, [x, y, value]] of cells.entries()) {
    const key = gridChunkKey(part, layer, chunkOf(x), chunkOf(y));
    let chunk = chunks.get(key);
    if (chunk === undefined) {
      const stored = parts[key] as { readonly cells?: unknown } | undefined;
      chunk = typeof stored?.cells === "string" ? decodeGridChunk(stored.cells) : new Uint32Array(GRID_CHUNK_CELLS);
      chunks.set(key, chunk);
    }
    const index = cellIndex(x, y);
    const before = chunk[index] ?? 0;
    if (was.length / 3 < 4096) {
      was.push(x, y, before);
    }
    const cell = `${part}/${layer}/${x},${y}`;
    const previous = writers.get(cell);
    const finder = found.get(`${String(x)},${String(y)}`);
    const place = finder === undefined || own === null ? 0 : own.lastIndexOf(finder.stroke) + 1;
    if (own !== null && (place > 0 || finder === undefined || finder.back)) {
      // A cell an undo put back is nobody's stroke, which is more than not knowing who wrote it.
      owned.push(x, y, place === 0 && finder !== undefined ? -1 : place);
    }
    if (expect !== null) {
      // An undo leaves what another stroke painted since, also with the same value; a negative value asks for a cell
      // known to be the undone stroke's own. A cell put back is the stroke's that had painted what was put back.
      const painter = finder?.back === true ? finder.beneath : (finder?.stroke ?? null);
      const wanted = expect[at] as number;
      const foreign = undoes !== null && finder?.stroke !== undoes && painter !== undoes && (wanted < 0 || (data.redo !== true && painter !== null));
      if (foreign || before !== (wanted < 0 ? -1 - wanted : wanted)) {
        kept.push(x, y);
        continue;
      }
    }
    const changer = finder?.by ?? null;
    if (late && expect === null && finder !== undefined && changer !== null && finder.version > seen && (changer.participant ?? changer.id) !== (by.participant ?? by.id)) {
      if (covered.at(-2) === y && (covered.at(-3) ?? 0) + (covered.at(-1) ?? 0) === x) {
        covered[covered.length - 1] = (covered.at(-1) ?? 0) + 1;
      } else {
        covered.push(x, y, 1);
      }
      continue;
    }
    sent.push(x, y, value);
    const back = expect !== null && data.redo !== true;
    // Painted over a stroke its sender had taken back, it lies on what that one had found.
    const gone = undoes === null && previous?.back === false && own?.includes(previous.stroke) === true;
    const last = previous === undefined ? null : back || previous.back ? previous.beneath : previous.stroke;
    const beneath = back && (previous?.stroke !== undoes || previous.found !== value) ? null : last;
    writers.set(cell, { ...(chunk[index] === value ? { by: previous?.by ?? null, version: previous?.version ?? 0 } : { by, version }), stroke, back, ...(previous?.stroke === stroke || gone ? { found: previous.found, beneath: previous.beneath } : { found: before, beneath }) });
    if (chunk[index] === value) {
      continue;
    }
    chunk[index] = value;
    dirty.add(key);
    const person = previous?.by ?? null;
    // Participants, as the server keys them: an agent painting over its own person's cells tells the person.
    if (person !== null && (person.participant ?? person.id) !== (by.participant ?? by.id)) {
      const entry = over.get(person.participant ?? person.id) ?? { person, cells: 0, minX: x, minY: y, maxX: x, maxY: y };
      entry.cells += 1;
      entry.minX = Math.min(entry.minX, x);
      entry.minY = Math.min(entry.minY, y);
      entry.maxX = Math.max(entry.maxX, x);
      entry.maxY = Math.max(entry.maxY, y);
      over.set(person.participant ?? person.id, entry);
    }
  }
  const written = new Map<string, unknown>();
  for (const key of dirty) {
    const text = encodeGridChunk(chunks.get(key) ?? new Uint32Array(GRID_CHUNK_CELLS));
    written.set(key, text === null ? undefined : { cells: text });
  }
  const notices = new Map<string, LiveJson>();
  for (const [person, entry] of over) {
    notices.set(person, {
      part,
      layer,
      stroke,
      cells: entry.cells,
      x: entry.minX,
      y: entry.minY,
      width: entry.maxX - entry.minX + 1,
      height: entry.maxY - entry.minY + 1,
    });
  }
  // What only the sender names (the expected values, the strokes, the age) is no part of what the others apply.
  const others = Object.fromEntries(Object.entries(data).filter(([name]) => !["expect", "undoes", "redo", "own", "age", "seen"].includes(name)));
  const echo: Record<string, LiveJson> = cells.length <= 4096 ? { was } : {};
  if (kept.length > 0) {
    echo.kept = kept;
  }
  if (own !== null && cells.length <= 4096) {
    echo.own = owned;
  }
  if (covered.length > 0) {
    echo.covered = covered;
  }
  return {
    parts: written,
    data: { ...others, stroke, ...(kind === "grid.set" ? { cells: sent } : covered.length > 0 ? { except: covered } : {}) },
    ...(Object.keys(echo).length === 0 ? {} : { echo }),
    notices,
  };
}

/**
 * Tells whether two JSON values are the same as the server compares a base: numbers by value, `null` and absent alike,
 * objects property by property, arrays element by element.
 *
 * @param left - one value
 * @param right - the other
 * @returns `true` when they are the same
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
  const leftRecord = left as Readonly<Record<string, LiveJson>>;
  const rightRecord = right as Readonly<Record<string, LiveJson>>;
  return [...new Set([...Object.keys(leftRecord), ...Object.keys(rightRecord)])].every((key) => sameJson(leftRecord[key], rightRecord[key]));
}

/**
 * Tells whether an object changed since the person who sent an update, a move or a deletion saw it, as the server's
 * base check does: a field the edit sets holds neither the value in the payload's `base` nor the one the edit writes,
 * or, for a deletion, the object differs from the base anywhere. Without a base nothing counts as changed.
 *
 * @param kind - the operation's kind
 * @param before - the object as stored
 * @param data - the payload
 * @returns `true` when the edit must be refused as a conflict
 */
function changedSince(kind: string, before: Readonly<Record<string, LiveJson>>, data: Readonly<Record<string, LiveJson>>): boolean {
  const base = data.base;
  if (typeof base !== "object" || base === null || Array.isArray(base)) {
    return false;
  }
  const seen = base as Readonly<Record<string, LiveJson>>;
  if (kind === "objects.delete") {
    return !sameJson(before, seen);
  }
  const wanted = (kind === "objects.move" ? { x: data.x ?? null, y: data.y ?? null } : (data.changes ?? {})) as Readonly<Record<string, LiveJson>>;
  return Object.keys(seen).some((field) => !sameJson(before[field], seen[field]) && !sameJson(before[field], wanted[field]));
}

/**
 * Applies an object operation.
 *
 * @param parts - the parts
 * @param kind - the kind
 * @param data - the payload
 * @param part - the object kind
 * @param layer - the layer
 * @param stroke - the stroke id
 * @returns the outcome
 */
function objectOp(
  parts: Readonly<Record<string, unknown>>,
  kind: string,
  data: Readonly<Record<string, LiveJson>>,
  part: string,
  layer: string,
  stroke: string,
): FakePartOutcome {
  const id = data.id;
  if (typeof id !== "string") {
    return { reason: "invalid" };
  }
  const prefix = `${part}/${layer}/`;
  let from: string | null = null;
  for (const [key, bucket] of Object.entries(parts)) {
    if (key.startsWith(prefix) && typeof bucket === "object" && bucket !== null && Object.hasOwn(bucket, id)) {
      from = key;
    }
  }
  const bucketObject = (key: string): Record<string, LiveJson> => ({ ...((parts[key] as Record<string, LiveJson> | undefined) ?? {}) });
  const before = from === null ? null : (bucketObject(from)[id] as Record<string, LiveJson>);
  let after: Record<string, LiveJson> | null;
  if (kind === "objects.create") {
    if (from !== null) {
      return { reason: "exists" };
    }
    const object = data.object;
    if (typeof object !== "object" || object === null || Array.isArray(object)) {
      return { reason: "invalid" };
    }
    after = { ...(object as Record<string, LiveJson>) };
  } else if (before === null) {
    return { reason: "gone" };
  } else if (changedSince(kind, before, data)) {
    return { reason: "conflict" };
  } else if (kind === "objects.delete") {
    after = null;
  } else if (kind === "objects.move") {
    after = { ...before, x: data.x ?? null, y: data.y ?? null };
  } else {
    const changes = data.changes;
    if (typeof changes !== "object" || changes === null || Array.isArray(changes)) {
      return { reason: "invalid" };
    }
    after = mergeChanges(before, changes as Record<string, LiveJson>);
  }
  if (after !== null && (typeof after.x !== "number" || typeof after.y !== "number" || !Number.isFinite(after.x) || !Number.isFinite(after.y))) {
    return { reason: "invalid" };
  }
  const written = new Map<string, unknown>();
  if (from !== null) {
    const bucket = Object.fromEntries(Object.entries(bucketObject(from)).filter(([key]) => key !== id));
    written.set(from, Object.keys(bucket).length === 0 ? undefined : bucket);
  }
  if (after !== null) {
    const to = objectBucketKey(part, layer, bucketOf(after.x as number), bucketOf(after.y as number));
    const bucket = written.has(to) ? { ...((written.get(to) as Record<string, LiveJson> | undefined) ?? {}) } : bucketObject(to);
    bucket[id] = after;
    written.set(to, bucket);
  }
  const payload: Record<string, LiveJson> = { part, layer, id, stroke };
  if (after !== null) {
    payload.object = after;
  }
  return { parts: written, data: payload, echo: { object: after }, notices: new Map() };
}

/**
 * Returns the object an object operation names, as the parts hold it.
 *
 * @param parts - the document's parts
 * @param data - the operation's payload
 * @returns the object, or `null` when its kind and layer hold none of that id
 */
export function fakeObject(parts: Readonly<Record<string, unknown>>, data: LiveJson): LiveJson {
  const op = (typeof data === "object" && data !== null && !Array.isArray(data) ? data : {}) as Readonly<Record<string, LiveJson>>;
  const id = String(op.id);
  const prefix = `${String(op.part)}/${String(op.layer)}/`;
  const bucket = Object.entries(parts).find(([key, value]) => key.startsWith(prefix) && typeof value === "object" && value !== null && Object.hasOwn(value, id))?.[1];
  return bucket === undefined ? null : ((bucket as Readonly<Record<string, LiveJson>>)[id] ?? null);
}

/**
 * Returns the cells a grid operation writes, with the value each holds before it and the value it takes.
 *
 * @param parts - the document's parts before the operation
 * @param data - the operation's payload: `grid.set` cells, or a `grid.fill` or `grid.clear` rectangle
 * @returns the cells as column, row, value before and value after
 */
export function fakeGridValues(parts: Readonly<Record<string, unknown>>, data: LiveJson): (readonly [number, number, number, number])[] {
  const op = (typeof data === "object" && data !== null && !Array.isArray(data) ? data : {}) as Readonly<Record<string, LiveJson>>;
  const prefix = `${String(op.part)}/${String(op.layer)}/`;
  const chunks = new Map<string, Uint32Array | null>();
  const valueAt = (x: number, y: number): number => {
    const key = `${String(Math.floor(x / 32))},${String(Math.floor(y / 32))}`;
    if (!chunks.has(key)) {
      const stored = parts[prefix + key] as { readonly cells?: unknown } | undefined;
      chunks.set(key, typeof stored?.cells === "string" ? decodeGridChunk(stored.cells) : null);
    }
    const cells = chunks.get(key);
    return cells === null || cells === undefined ? 0 : (cells[(((y % 32) + 32) % 32) * 32 + (((x % 32) + 32) % 32)] ?? 0);
  };
  const out: (readonly [number, number, number, number])[] = [];
  if (Array.isArray(op.cells)) {
    const cells = op.cells as readonly number[];
    for (let index = 0; index + 2 < cells.length; index += 3) {
      const x = cells[index] ?? 0;
      const y = cells[index + 1] ?? 0;
      out.push([x, y, valueAt(x, y), (cells[index + 2] ?? 0) >>> 0]);
    }
    return out;
  }
  const x0 = typeof op.x === "number" ? op.x : 0;
  const y0 = typeof op.y === "number" ? op.y : 0;
  const width = typeof op.width === "number" ? op.width : 0;
  const height = typeof op.height === "number" ? op.height : 0;
  const value = typeof op.value === "number" ? op.value >>> 0 : 0;
  for (let y = y0; y < y0 + height; y++) {
    for (let x = x0; x < x0 + width; x++) {
      out.push([x, y, valueAt(x, y), value]);
    }
  }
  return out;
}
