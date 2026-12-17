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
 * The live model of a document's grids and object sets: chunks and buckets loaded for the viewports, local edits
 * shown at once and rebased on everyone else's, the operations on the live channel, undo per person, and the notices.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../contracts/document.ts";
import type { HostBridge, HostLocks } from "../contracts/host.ts";
import type { LiveAck, LiveHost, LiveJson, LiveOp, LivePerson, LiveStream, LiveStreamEvent } from "../contracts/live.ts";
import { PART_LIMITS } from "../contracts/parts.ts";
import { bucketOf, cellIndex, chunkOf, coordinatesOf, decodeGridChunk, GRID_CHUNK_CELLS, GRID_CHUNK_SIZE } from "./chunks.ts";
import { boxOf, COVERED_KEY_PREFIX, CoveredCells } from "./covered.ts";
import { LiveOutbox, OUTBOX_LEASE_MS, type OutboxOp } from "./outbox.ts";
import { liveText } from "./strings.ts";
import { actorName } from "../collaboration/actors.ts";
import { stableId } from "../define/ids.ts";

/**
 * A rectangle of cells, or of an object set's units.
 *
 * @category Grid
 */
export interface GridRegion {
  /** The leftmost column or unit. */
  readonly x: number;
  /** The top row or unit. */
  readonly y: number;
  /** The columns or units across. */
  readonly width: number;
  /** The rows or units down. */
  readonly height: number;
}

/**
 * One cell written: its column, row and value, an unsigned 32-bit number.
 *
 * @category Grid
 */
export type GridCell = readonly [x: number, y: number, value: number];

/**
 * An object of an object set: any JSON object with its anchor as the numbers `x` and `y`.
 *
 * @category Grid
 */
export interface LiveObject {
  /** The horizontal position of the anchor. */
  readonly x: number;
  /** The vertical position of the anchor. */
  readonly y: number;
  /** The object's other properties. */
  readonly [property: string]: LiveJson;
}

/**
 * An edit of an object the server did not store because someone else changed or deleted the object meanwhile, held
 * until the person decides: their own value is kept here, the object keeps the other one.
 *
 * @remarks
 * - `edited`: both changed the same field of the object, or the same element of a field that lists named elements
 *   (a custom property); `path` names it, `mine` is the person's value there (`undefined` for one they removed) and
 *   `theirs` what the object holds now.
 * - `deleted`: someone deleted the object while the person changed it; `mine` is the object as the person wanted it,
 *   `theirs` is `undefined`. Keeping it creates the object again with the person's values.
 * - `removed`: the person deleted the object, but someone changed it meanwhile, which the person never saw; `mine` is
 *   `undefined`, `theirs` the object as it is now. Keeping it deletes the object after all.
 *
 * @category Grid
 */
export interface ObjectConflict {
  /** Names the conflict while it is open. */
  readonly id: string;
  /** The object kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /** The object's id. */
  readonly object: string;
  /** How the two sides disagree. */
  readonly kind: "edited" | "deleted" | "removed";
  /**
   * The place in the object: `[field]`, `[field, { id, key }]` for a named element of a field, `[]` for the whole
   * object.
   */
  readonly path: JsonPath;
  /** The person's value at the place, `undefined` for a removal. */
  readonly mine: LiveJson | undefined;
  /** What the place holds now, `undefined` when it is absent or the object is not loaded. */
  readonly theirs: LiveJson | undefined;
  /** Who made the other change, as far as this model saw it, or `null`. */
  readonly by: LivePerson | null;
  /**
   * Whether the server refused the person's edit because its layer was locked meanwhile, not over someone else's
   * change: `edited` then holds a changed field, `deleted` an object the person created, `removed` a deletion. Keeping
   * it stores it once the layer is unlocked; while it is still locked, it stays held.
   */
  readonly locked: boolean;
}

/**
 * A value the person saved that another person's decision replaced: someone kept their own held value over it, or
 * pressed Enter on a field that showed the person's value as changed meanwhile.
 *
 * @category Grid
 */
export interface ObjectReplaced {
  /** The object kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /** The object's id. */
  readonly object: string;
  /** The place in the object: `[field]` or `[field, { id, key }]` for a named element of a field. */
  readonly path: JsonPath;
  /** The person's value that was replaced, `undefined` for one that was removed with the decision. */
  readonly mine: LiveJson | undefined;
  /** The value that replaced it, `undefined` when the decision removed it. */
  readonly theirs: LiveJson | undefined;
  /** Who decided. */
  readonly by: LivePerson;
  /**
   * Puts the person's value back, as a new edit that names what the person sees now: when someone changed the place
   * once more meanwhile, it is held as a conflict instead of written over that change. It is one step to undo.
   *
   * @returns `true` when the edit was sent or nothing was left to do, `false` while this tab only reads or the object
   *   is not loaded
   */
  undo(): boolean;
}

/**
 * The tag of the stroke ids of edits that decide against another person's value: keeping a held value, or storing a
 * typed value over a value that changed meanwhile. Whoever's saved value such an edit replaces is told.
 *
 * @category Grid
 */
export const DECISION_TAG = "keep";

/**
 * The prefix of the storage key of the edits a person's model holds for a document:
 * `parison.live.held.v1:<username>:<documentId>`.
 */
export const HELD_KEY_PREFIX = "parison.live.held.v1";

/** A held edit as the model keeps and stores it. */
interface Held {
  /** The conflict's id. */
  readonly id: string;
  /** The object kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /** The object's id. */
  readonly object: string;
  /** How the sides disagree. */
  readonly kind: "edited" | "deleted" | "removed";
  /** The field, for `edited`. */
  readonly field?: string;
  /** The element of the field, for a field that lists named elements. */
  readonly element?: { readonly key: string; readonly id: string | number };
  /** The person's value at the place, absent for a removal; for `deleted` the whole object as the person wanted it. */
  readonly mine?: LiveJson;
  /** Where the object was last seen, to load it again after a reload. */
  readonly at: { readonly x: number; readonly y: number };
  /** Who made the other change, or `null`. */
  readonly by: LivePerson | null;
  /**
   * For an edit whose fate is unknown (its answer was lost, or the page went away before it), what the person started
   * from at the place: the value for `edited` (`null` when it was not set), the object for `removed`, `null` for a
   * creation held as `deleted`. Once a read shows the place still holding it, nobody else touched it, and the edit goes
   * out again on its own.
   */
  readonly base?: LiveJson | null;
  /** For `deleted`, the fields the person changed; absent when the whole object is theirs, as for a creation. */
  readonly edited?: readonly string[];
  /** Whether the server refused the edit because its layer was locked, not over someone else's change. */
  readonly locked?: boolean;
  /**
   * For a field change held for a lock, the object as the person saw it when they changed it: when someone deletes
   * the object meanwhile, the change becomes a deleted object the person can bring back with it.
   */
  readonly seen?: LiveObject;
}

/**
 * The prefix of the storage key of the object edits a page sent and has no answer for yet:
 * `parison.live.inflight.v1:<username>:<documentId>`. A page that goes away with such edits leaves them there, and
 * the next page of the person holds them until a read shows what became of them.
 */
export const INFLIGHT_KEY_PREFIX = "parison.live.inflight.v1";

/**
 * A notice that someone painted over the person's recent cells with one stroke.
 *
 * @category Grid
 */
export interface PaintedOverNotice {
  /** Who painted over them. */
  readonly by: LivePerson;
  /** The grid kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /** How many of the person's cells, over all slices of the stroke so far. */
  readonly cells: number;
  /** The box around those cells. */
  readonly region: GridRegion;
}

/**
 * The cells of one layer the person painted without a connection, or while one was lost, that somebody else had painted
 * anew before they arrived: the map shows the other person's, and the person's own are kept until they decide.
 *
 * @category Grid
 */
export interface CoveredPainting {
  /** The grid kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /** How many cells. */
  readonly cells: number;
  /** The box around them. */
  readonly region: GridRegion;
}

/** How long the notices of one stroke are gathered before the toast shows, in milliseconds. */
export const NOTICE_GATHER_MS = 1500;

/** How long a stroke's cells are gathered before they are sent as one slice, in milliseconds. */
export const SLICE_MS = 50;

/** The most cells one slice carries; the server takes up to 4,096, and 32 KiB of payload. */
export const SLICE_CELLS = 1000;

/** The most undo steps kept. */
export const UNDO_LIMIT = 200;

/**
 * The most chunks, or buckets, a viewport loads along each axis: a wider viewport loads the 64 by 64 around its
 * centre, so a zoomed-out view never enumerates millions of keys.
 */
export const MAX_VIEW_SIDE = 64;

/** The most chunks of one layer, or buckets of one object layer, kept loaded; those outside every viewport go first. */
export const MAX_LOADED = 4096;

/** The most other objects one delete names as leaving with it, as many as the server takes. */
const MAX_LEAVING = 4096;

/** The side of the largest rectangle one fill or clear sends; a larger one goes out in several under one stroke. */
export const FILL_SIDE = 512;

/** The writes of one operation to one chunk: cell indexes and values, in order. */
interface ChunkWrites {
  /** The cell indexes. */
  readonly indexes: number[];
  /** The values. */
  readonly values: number[];
  /** The document version somebody else's operation made of it, where the stream named it. */
  readonly rev?: number;
}

/** A local operation not yet acknowledged. */
interface Pending {
  /** The grid target `part/layer`, or `null` for an object operation. */
  readonly target: string | null;
  /** The grid writes per chunk key `cx,cy`. */
  readonly writes: Map<string, ChunkWrites>;
  /** The object operation, or `null` for a grid operation. */
  object: {
    readonly set: string;
    readonly id: string;
    readonly after: LiveObject | null;
    readonly changes: Readonly<Record<string, LiveJson>> | null;
    /** The undo or redo step the operation is part of, told the object as stored once acknowledged. */
    readonly step: ObjectStep | null;
    /** What the operation does. */
    readonly action: "create" | "update" | "move" | "delete";
    /** The object as the person saw it when they made the edit; `null` for a creation. */
    readonly before: LiveObject | null;
    /**
     * How often this edit was sent again on its own after the server refused it as a conflict that, as far as this
     * model knew, was none; bounds those resends, see {@link LivePartsModel.hold}.
     */
    readonly resent: number;
  } | null;
  /** The key of the operation's entry among the edits in flight in the storage, for an object edit. */
  inflight?: string;
  /** The key of the operation's entry in the outbox in the storage, see {@link Pending.byId} for an object edit. */
  outbox?: string;
  /**
   * Whether an object edit goes again under its id until it is answered, also from the next page, as a grid operation
   * does: an undo, a redo, and every edit of an object one of them is on its way for. Their order is what counts, and
   * only the server can tell which of them landed.
   */
  byId?: boolean;
  /** Whether a page gone made the object edit, so a refused undo is offered to the person, who saw it done. */
  adopted?: boolean;
  /**
   * The fields a refused earlier edit left to this object edit: they are held against what someone else made of them,
   * also where this is an undo or a redo, as no other edit would bring them back.
   */
  inherits?: ReadonlySet<string>;
  /**
   * Whether the server already took a later edit of the same object while the answer to this one is lost: what the
   * server holds says what became of this one, so it is no longer laid over it.
   */
  overtaken?: boolean;
  /** The fields of the object that a later edit of the person, already refused, wrote too: that one's value counts. */
  outdated?: ReadonlySet<string>;
  /** Whether this undo or redo went through for some fields only: the others, which someone else changed, are refused. */
  partly?: boolean;
  /** When the person made the edit, by the bridge's clock; set when it is dispatched, or taken over from the outbox. */
  made?: number;
  /** The operation's kind, once dispatched, so a `busy` answer can send it again. */
  kind?: string;
  /** The operation's payload, once dispatched. */
  data?: LiveJson;
  /** How often the server answered `busy` to it. */
  attempts?: number;
  /** Its place in the order this model sent operations in. */
  seq?: number;
  /** Whether it waits out a `busy` answer, holding back every later operation. */
  retrying?: boolean;
  /** The id the server knows it by, on every resend and from the next page as well. */
  id?: string;
  /** The person's own undos and redos still on their way when it was painted, in order. */
  over?: readonly Beneath[];
  /** Per cell `x,y`, the earlier strokes that left the cell to this one after a `busy` answer, in order. */
  under?: Map<string, readonly Under[]>;
  /** Whether the server had it already when it was sent again, with the cells since left out of it. */
  landed?: boolean;
  /**
   * Whether it was painted without a connection, or was on its way when one was lost: it may meet newer painting of
   * somebody else, which the server then leaves.
   */
  late?: boolean;
  /** Whether the server refused it for now and its cells are kept for the person to decide, see keepRefused. */
  kept?: boolean;
  /** For an operation of a page gone, the strokes that page took back, which it may have been painted over. */
  undone?: readonly string[];
  /** The strokes of the person it asked the server about when it was sent last, which the answer names by place. */
  asked?: readonly string[];
}

/** An undo or a redo on its way, as a stroke painted after it finds it. */
interface Beneath extends Taken {
  /** The stroke's cells that the person had painted again in between, as `x,y`: there the undo shows no more. */
  readonly covered: ReadonlySet<string>;
}

/** An earlier stroke of the person whose cell was left out of its resend, as a later one painted it as well. */
interface Under {
  /** The operation that left the cell out. */
  readonly from: Pending;
  /** What the model knows of the stroke; its step is corrected also once the stroke settled. */
  readonly state: StrokeState;
  /** The undos and redos it was painted over, as for {@link Pending.over}. */
  readonly over: readonly Beneath[];
}

/** The operation that wrote a cell last, as a page gone left it in the outbox. */
interface Writer {
  /** The operation's stroke id. */
  readonly stroke: string;
  /** Whether it is an undo or a redo, which brought an earlier stroke's value back. */
  readonly back: boolean;
}

/** What an undo or a redo takes back. */
interface Taken {
  /** The id of the stroke it takes back. */
  readonly stroke: string;
  /** Per cell `x,y`: the value it takes back, and the one it puts back. */
  readonly cells: ReadonlyMap<string, { readonly before: number | null; readonly after: number }>;
}

/**
 * The refusals that a write back would get as well, so a stroke refused for them is not taken back but reported: the
 * layer was locked or is gone from the head (`unknown-layer`, someone deleted it, and its stored cells wait with it in
 * case it comes back), the person may no longer edit, or the document is gone.
 */
const FINAL_REFUSALS: ReadonlySet<string> = new Set(["locked", "read-only", "not-found", "unknown-layer"]);

/**
 * How long after it was made a grid operation names its age on the wire, in milliseconds: one sent later than this,
 * as after a time offline, lets the server tell whoever painted its cells since it was made.
 */
export const LATE_MS = 1000;

/** The most cells one `grid.set` carries, as the server takes them. */
export const MAX_SET_CELLS = 4096;

/** The most cells the model remembers the last undo or redo of. */
const MAX_LAST_UNDOS = 200_000;

/** The most strokes of the person one grid operation asks about, as the server takes them. */
const MAX_OWN = 64;

/**
 * Why a stroke is refused that may be taken another time: the person may not change the map or layer now. Its cells
 * are kept for the person to decide, also of a stroke that was refused while it was drawn.
 */
const REFUSED_FOR_NOW: ReadonlySet<string> = new Set(["read-only", "not-found", "locked"]);

/** How often an operation answered `busy` is sent again before it counts as refused. */
export const BUSY_RETRIES = 8;

/** The pause before the first resend of a `busy` operation, in milliseconds; it doubles each time, up to 4 s. */
export const BUSY_FIRST_MS = 250;

/** What the model knows of one stroke while its slices are on their way. */
interface StrokeState {
  /** The stroke's undo step, or `null` for an undo or a redo, which has none of its own here. */
  readonly entry: (HistoryEntry & { readonly type: "grid" }) | null;
  /** The slices sent and not answered yet. */
  open: number;
  /** Whether a slice was refused for good. */
  failed: boolean;
  /** Whether the stroke ended, so no slice follows. */
  ended: boolean;
  /** The reasons its slices were refused for. */
  readonly reasons: Set<string>;
  /** Per cell `x,y`, the order of the last slice that wrote it. */
  readonly lastSlice: Map<string, number>;
  /** Per cell `x,y`, the value the last accepted slice wrote and that slice's order. */
  readonly accepted: Map<string, { readonly seq: number; readonly value: number }>;
  /** The cells of refused slices that no accepted slice wrote. */
  readonly refused: Set<string>;
  /** The cells whose value before the server named in an acknowledgment, so a later slice does not name it again. */
  readonly based: Set<string>;
  /** What runs once every slice is answered: undos and redos that waited for it. */
  readonly settled: (() => void)[];
  /** Whether a refused slice takes the whole stroke back; not for an undo or a redo. */
  rollback: boolean;
  /**
   * Whether a page gone made the step, so nobody here saw what was painted since its slices landed: its undo takes a
   * cell of one that had landed back only where the server is sure who wrote it.
   */
  adopted?: boolean;
}

/**
 * Starts the record of a stroke.
 *
 * @param entry - the stroke's undo step, or `null`
 * @param ended - whether no slice follows
 * @returns the record
 */
function strokeState(entry: (HistoryEntry & { readonly type: "grid" }) | null, ended: boolean): StrokeState {
  return { entry, open: 0, failed: false, ended, reasons: new Set(), lastSlice: new Map(), accepted: new Map(), refused: new Set(), based: new Set(), settled: [], rollback: true };
}

/**
 * Lists the cells of an operation's writes, with their values.
 *
 * @param writes - the writes per chunk
 * @returns the cells as `x,y` keys with their values, in order
 */
function cellsOfWrites(writes: ReadonlyMap<string, ChunkWrites>): { readonly key: string; readonly x: number; readonly y: number; readonly value: number }[] {
  const cells: { key: string; x: number; y: number; value: number }[] = [];
  for (const [chunk, written] of writes) {
    const [cx = 0, cy = 0] = chunk.split(",").map(Number);
    written.indexes.forEach((index, at) => {
      const x = cx * GRID_CHUNK_SIZE + (index % GRID_CHUNK_SIZE);
      const y = cy * GRID_CHUNK_SIZE + Math.floor(index / GRID_CHUNK_SIZE);
      cells.push({ key: `${String(x)},${String(y)}`, x, y, value: written.values[at] ?? 0 });
    });
  }
  return cells;
}

/**
 * Returns the cells of a sent undo or redo.
 *
 * @param data - the operation's payload
 * @returns the stroke it takes back with its cells, or `null` for any other operation
 */
function takenBack(data: LiveJson | undefined): Taken | null {
  if (typeof data !== "object" || data === null || Array.isArray(data)) {
    return null;
  }
  const { undoes, cells, expect } = data as { readonly undoes?: LiveJson; readonly cells?: readonly number[]; readonly expect?: readonly number[] };
  if (typeof undoes !== "string" || cells === undefined || expect === undefined) {
    return null;
  }
  return { stroke: undoes, cells: new Map(expect.map((after, at) => [`${String(cells[at * 3])},${String(cells[at * 3 + 1])}`, { before: cells[at * 3 + 2] ?? 0, after: after < 0 ? -1 - after : after }])) };
}

/**
 * Returns what a cell holds once the undos and redos on their way went, given what it holds before them.
 *
 * @param over - the undos and redos, in order
 * @param key - the cell as `x,y`
 * @param value - the value before them
 * @param writer - the stroke that wrote that value, `null` for one of nobody's here, `undefined` where the value tells
 * @returns the value after them
 */
function takenFrom(over: readonly Beneath[], key: string, value: number | null, writer: string | null | undefined): number | null {
  let [held, by] = [value, writer];
  for (const { stroke, cells, covered } of over) {
    const taken = covered.has(key) ? undefined : cells.get(key);
    if (taken?.after === held && (by === undefined || by === stroke)) {
      [held, by] = [taken.before, undefined];
    }
  }
  return held;
}

/**
 * Tells whether an undo asks the server to be sure which stroke wrote a cell last.
 *
 * @param data - the operation's payload
 * @returns `true` when it does
 */
function asksToBeSure(data: LiveJson | undefined): boolean {
  const { expect } = (data ?? {}) as { readonly expect?: LiveJson };
  return Array.isArray(expect) && expect.some((value) => typeof value === "number" && value < 0);
}

/**
 * Joins neighbors with the same value into runs, so what is told of many cells takes little room.
 *
 * @param places - the places with their values, by place
 * @returns the runs as `start, count, value, …`
 */
function runsOf<T extends number | string>(places: readonly { readonly at: number; readonly value: T }[]): (number | T)[] {
  const runs: { readonly start: number; count: number; readonly value: T }[] = [];
  for (const { at, value } of places) {
    const last = runs.at(-1);
    if (last !== undefined && last.start + last.count === at && last.value === value) {
      last.count += 1;
    } else {
      runs.push({ start: at, count: 1, value });
    }
  }
  return runs.flatMap(({ start, count, value }) => [start, count, value]);
}

/**
 * Lists the places of runs with their values.
 *
 * @param runs - the runs as {@link runsOf} returns them, or anything else for none
 * @returns the values by place
 */
function placesOf(runs: LiveJson | undefined): Map<number, LiveJson> {
  const places = new Map<number, LiveJson>();
  const list = Array.isArray(runs) ? runs : [];
  for (let run = 0; run + 2 < list.length; run += 3) {
    const [start, count] = [Number(list[run]), Number(list[run + 1])];
    for (let at = start; at < start + count; at++) {
      places.set(at, list[run + 2] ?? null);
    }
  }
  return places;
}

/**
 * Joins what the outbox keeps of one waiting undo or redo: the entry itself and those that correct it.
 *
 * @param ops - the operations of a page gone, oldest first
 * @returns the operations, with one entry for each waiting undo or redo
 */
function joinReverts(ops: readonly OutboxOp[]): OutboxOp[] {
  const joined: OutboxOp[] = [];
  const places = new Map<string, number>();
  for (const op of ops) {
    const id = strokeOf(op.data);
    const place = op.reverts === undefined ? undefined : places.get(id);
    const first = place === undefined ? undefined : joined[place];
    if (first === undefined || place === undefined) {
      if (op.reverts !== undefined) {
        places.set(id, joined.length);
      }
      joined.push(op);
      continue;
    }
    const data = first.data as { readonly cells: readonly LiveJson[] };
    const cells = [...data.cells];
    placesOf((op.data as { readonly runs?: LiveJson }).runs).forEach((before, at) => {
      cells[at * 3 + 2] = before;
    });
    joined[place] = { ...first, data: { ...data, cells } };
  }
  return joined;
}

/**
 * Reads the object edit a page gone left in the outbox.
 *
 * @param op - the operation as the outbox kept it
 * @param data - its payload
 * @returns the edit, or `null` for a grid operation
 */
function adoptedObject(op: OutboxOp, data: Readonly<Record<string, LiveJson>>): Pending["object"] {
  const action = op.kind === "objects.create" ? "create" : op.kind === "objects.update" ? "update" : op.kind === "objects.move" ? "move" : op.kind === "objects.delete" ? "delete" : null;
  if (action === null || typeof data.part !== "string" || typeof data.layer !== "string" || typeof data.id !== "string") {
    return null;
  }
  const before = (op.before ?? null) as LiveObject | null;
  const changes = action === "update" ? ((data.changes ?? {}) as Readonly<Record<string, LiveJson>>) : null;
  const after = action === "create" ? (data.object ?? null) : action === "delete" || before === null ? null : mergeChanges(before, changes ?? { x: data.x ?? before.x, y: data.y ?? before.y });
  return { set: `${data.part}/${data.layer}`, id: data.id, action, before, after: after as LiveObject | null, changes, step: null, resent: 0 };
}

/**
 * Takes cells out of an operation's writes. Their chunks stay named, so what they show is computed again.
 *
 * @param writes - the writes per chunk
 * @param left - the cells to take out, as `x,y`
 */
function leaveOut(writes: Map<string, ChunkWrites>, left: ReadonlySet<string>): void {
  for (const [chunk, written] of writes) {
    const [cx = 0, cy = 0] = chunk.split(",").map(Number);
    const kept = written.indexes.map((index) => !left.has(`${String(cx * GRID_CHUNK_SIZE + (index % GRID_CHUNK_SIZE))},${String(cy * GRID_CHUNK_SIZE + Math.floor(index / GRID_CHUNK_SIZE))}`));
    writes.set(chunk, { indexes: written.indexes.filter((_, at) => kept[at]), values: written.values.filter((_, at) => kept[at]) });
  }
}

/**
 * Returns the version an operation says its person had seen, where one is known.
 *
 * @param version - the version; 0 or no finite number for none
 * @returns the field for the payload, or nothing
 */
function seenAs(version: number): { readonly seen?: number } {
  return version > 0 && Number.isFinite(version) ? { seen: version } : {};
}

/**
 * Returns cells by their place.
 *
 * @param cells - the cells
 * @returns the cells by `x,y`, the last of a place
 */
function cellsByKey(cells: Iterable<GridCell>): Map<string, GridCell> {
  return new Map([...cells].map((cell) => [`${String(cell[0])},${String(cell[1])}`, cell]));
}

/**
 * Lists the grid steps in an undo step.
 *
 * @param entry - the step
 * @returns the step itself, those that go together in it, or none
 */
function stepsOf(entry: HistoryEntry): (HistoryEntry & { readonly type: "grid" })[] {
  return entry.type === "grid" ? [entry] : entry.type === "group" ? entry.items.flatMap(stepsOf) : [];
}

/**
 * Lists the parts of an undo step that are taken back each on their own.
 *
 * @param entry - the step
 * @returns the step itself, or the parts of several that go together
 */
function leavesOf(entry: HistoryEntry): HistoryEntry[] {
  return entry.type === "group" ? entry.items.flatMap(leavesOf) : [entry];
}

/**
 * Finds a step in a history, also among several that go together.
 *
 * @param stack - the history
 * @param entry - the step
 * @returns its place in the history, or `-1`
 */
function indexIn(stack: readonly HistoryEntry[], entry: HistoryEntry): number {
  return stack.findIndex((step) => step === entry || (step.type === "group" && step.items.includes(entry)));
}

/**
 * Takes a step out of a history, also out of several that go together; those go once none is left.
 *
 * @param stack - the history
 * @param entry - the step
 */
function removeFrom(stack: HistoryEntry[], entry: HistoryEntry): void {
  const at = indexIn(stack, entry);
  const step = stack[at];
  if (step?.type === "group") {
    step.items.splice(step.items.indexOf(entry), 1);
  }
  if (step !== undefined && (step.type !== "group" || step.items.length === 0)) {
    stack.splice(at, 1);
  }
}

/** One undo step: the cells or the object before and after. */
type HistoryEntry =
  | {
      readonly type: "grid";
      /**
       * The words of the step, for the shell's announcement of an undo or a redo; `null` for none. A stroke may
       * replace them when it ends, once it knows what it did.
       */
      label: string | null;
      readonly part: string;
      readonly layer: string;
      /** The id of the stroke, the undo or the redo that wrote the values after, which the server marked the cells with. */
      stroke: string;
      /**
       * Per cell `x,y`: the value before (`null` when unknown) and after, and for a step a page gone left, as `sure`,
       * the stroke that must be known to have written the cell last, where nothing here can tell otherwise.
       */
      readonly cells: Map<string, { readonly x: number; readonly y: number; readonly before: number | null; readonly after: number; readonly sure?: string }>;
      /**
       * For the inverse of an undo or a redo that waits for its step's slices to be answered, what lets a redo take
       * it back before it was sent; absent once sent, and for every other step.
       */
      deferred?: DeferredRevert;
      /** The step's cells that somebody else had painted since, kept for the person: taking the step back drops them. */
      covered?: Map<string, GridCell>;
      /** The kept cells the step settled by painting or dropping them: taking the step back keeps them again. */
      settled?: Map<string, GridCell>;
    }
  | {
      readonly type: "group";
      /** The words of the step, as for a grid step. */
      readonly label: string | null;
      /** The steps that are taken back together, one per layer. */
      readonly items: HistoryEntry[];
    }
  | {
      readonly type: "objects";
      /** The words of the step, as for a grid step. */
      readonly label: string | null;
      /** The objects the step changed, in the order they were changed. */
      readonly items: ObjectStep[];
    }
  | {
      readonly type: "view";
      /** The words of the step, as for a grid step. */
      readonly label: string | null;
      /** The view's own step, which takes itself back. */
      readonly step: LiveStep;
    };

/**
 * An undo or a redo of a grid step whose slices are still on their way: it shows at once and is sent once the server
 * answered them, when it knows what each cell held before the step.
 */
interface DeferredRevert {
  /** The step being taken back. */
  readonly entry: HistoryEntry & { readonly type: "grid" };
  /** The step that takes it back in turn. */
  readonly inverse: HistoryEntry & { readonly type: "grid" };
  /** The operation that shows the cells taken back meanwhile; never sent. */
  readonly shown: Pending;
  /** Its stroke id in the outbox. */
  readonly id: string;
  /** The id of the stroke it takes back. */
  readonly stroke: string;
  /** The stroke it waits for, or `null`. */
  readonly state: StrokeState | null;
  /** The key of its entry in the outbox in the storage. */
  outbox?: string | null;
  /** The cells of that entry as `x,y`, with their places in it. */
  noted: ReadonlyMap<string, number>;
  /** The keys of the entries that correct values before, as the server named them since. */
  readonly corrected: string[];
  /** Whether a redo of the undo, or an undo of the redo, took it back before it was sent. */
  cancelled: boolean;
  /** Whether its step's slices were all answered, so it may go once every earlier one went. */
  ready: boolean;
  /** Computes and sends it. */
  readonly run: () => void;
}

/**
 * A step of a view's own that the person's undo and redo take back and bring back in turn with the live edits, such
 * as a change the view made to the document's head.
 *
 * @remarks
 * The model keeps the step in the same history as the strokes and object edits, in the order they were made, so one
 * Ctrl+Z always takes back the person's latest change, whatever kind it was. Like the model's own steps, `revert`
 * should leave alone what someone else changed since, and say so.
 *
 * @category Grid
 */
export interface LiveStep {
  /** The words of the step, for the shell's announcement of an undo or a redo; `null` for none. */
  readonly label: string | null;
  /**
   * Takes the step back, for an undo, or brings back what an undo took back, for a redo.
   *
   * @returns the step that undoes what was just done, or `null` when nothing was done (the step then leaves the
   *   history)
   */
  revert(): LiveStep | null;
}

/**
 * What the server refused of one operation, for the refusal listeners: the cells a grid operation wrote, or the object
 * an object operation would have stored.
 *
 * @category Grid
 */
export interface LiveRefusal {
  /** The grid cells the refused operation wrote, as `[x, y, value]`; empty for an object operation. */
  readonly cells: readonly GridCell[];
  /** The object the refused operation would have stored, `null` for a deletion or a grid operation. */
  readonly object: { readonly id: string; readonly value: LiveObject } | null;
  /**
   * Whether nothing of the refused operation is lost and the person hears of it without the view: the refused cells
   * are kept for the person to decide, among the person's covered painting ({@link CoveredPainting}; the layer was
   * locked or the person lost their rights while they painted), or an undo or a redo refused for that reason went back
   * to its history, so the same undo or redo works once the person may again, and the model said so. A view need not
   * report such a refusal.
   */
  readonly kept: boolean;
}

/**
 * One object of an undo step: the object before and after. `after` is replaced by the object as the server stored it
 * once the operation is acknowledged, since the server may add to it (a number counted in the document's head), so an
 * undo compares with what everyone sees.
 */
interface ObjectStep {
  readonly part: string;
  readonly layer: string;
  readonly id: string;
  readonly before: LiveObject | null;
  after: LiveObject | null;
}

/**
 * One press of undo or redo, as far as a refusal for now (a lock, lost rights) gives its step back: nothing was
 * changed then, so the step goes back where it was taken from and can be taken back again once the person may.
 */
interface Attempt {
  /** The history the step was taken from: `undo` for an undo, `redo` for a redo. */
  readonly from: "undo" | "redo";
  /** The step's place in that history when it was taken, so steps recorded since stay above it. */
  readonly at: number;
  /** How many steps were recorded when it was taken: a redo has no place once a new step was recorded since. */
  readonly records: number;
  /** The words of the step. */
  readonly label: string | null;
  /** The parts of the step that are taken back each on their own, in the step's order. */
  readonly leaves: readonly HistoryEntry[];
  /** What was given back so far, per part of the step. */
  readonly given: Map<HistoryEntry, HistoryEntry>;
  /** The objects of an objects part given back so far. */
  readonly givenObjects: Set<ObjectStep>;
  /** What stands for it in its history once something was given back, or `null`. */
  placed: HistoryEntry | null;
  /** Whether the person was told. */
  told: boolean;
}

/** What an undo or a redo wrote, linked to the part of the step it took back, see {@link Attempt}. */
interface AttemptLink {
  /** The press. */
  readonly attempt: Attempt;
  /** The part of the step taken back: a grid step, or the objects step of the object. */
  readonly leaf: HistoryEntry;
  /** The object of the objects step taken back, for an object. */
  readonly object?: ObjectStep;
  /** The step that took the part back, among the other history. */
  readonly inverse: HistoryEntry;
}

/**
 * One edit of an object in a group of edits that is one undo step, as `useObjectEdits` and `ObjectSetView.edit` take it.
 *
 * @category Grid
 */
export interface ObjectEditRequest {
  /** The object kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /** The object's stable id; a new one from `stableId()` for a creation. */
  readonly id: string;
  /** What to do. */
  readonly action: "create" | "update" | "move" | "delete";
  /** The object for a creation, the changes for an update, the anchor `{ x, y }` for a move; absent for a deletion. */
  readonly value?: Readonly<Record<string, LiveJson>> | null;
}

/** One grid layer's loaded chunks. */
class GridLayer {
  /** The chunks as the server has them, by `cx,cy`; zeros for an absent chunk. */
  readonly confirmed = new Map<string, Uint32Array>();
  /** The chunks as shown: confirmed plus local writes not yet acknowledged. */
  readonly shown = new Map<string, Uint32Array>();
  /**
   * The chunks being read, with the writes the server confirmed meanwhile, others' and this tab's own, in sequence
   * order; they are laid over the read, which may have been served before them.
   */
  readonly loading = new Map<string, ChunkWrites[]>();
  /** The chunks being read whose read may be older than a change outside the live channel; they are read again. */
  readonly reread = new Set<string>();
  /** The chunks that failed to read, kept until wanted again. */
  readonly failed = new Set<string>();
  /** The document version up to which a loaded chunk shows what others painted, by `cx,cy`. */
  readonly versions = new Map<string, number>();
  /** The viewports that want chunks, by holder. */
  readonly wants = new Map<symbol, GridRegion | null>();

  /** The grid kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;

  /**
   * Creates the layer.
   *
   * @param part - the grid kind
   * @param layer - the layer
   */
  constructor(part: string, layer: string) {
    this.part = part;
    this.layer = layer;
  }
}

/** One layer of an object set: its loaded buckets and objects. */
class ObjectLayer {
  /** The buckets loaded, by `bx,by`. */
  readonly loaded = new Set<string>();
  /** The buckets being read. */
  readonly loading = new Set<string>();
  /** The buckets being read whose read may be older than a change outside the live channel. */
  readonly reread = new Set<string>();
  /** The confirmed object operations, others' and this tab's own, that arrived while a bucket was read. */
  buffered: { readonly kind: string; readonly data: Readonly<Record<string, LiveJson>> }[] = [];
  /** The objects of the loaded buckets as the server has them. */
  readonly confirmed = new Map<string, LiveObject>();
  /** The objects as shown, local operations included. */
  shown = new Map<string, LiveObject>();
  /** The viewports that want buckets, by holder. */
  readonly wants = new Map<symbol, GridRegion | null>();

  /** The object kind. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;

  /**
   * Creates the layer.
   *
   * @param part - the object kind
   * @param layer - the layer
   */
  constructor(part: string, layer: string) {
    this.part = part;
    this.layer = layer;
  }
}

/**
 * A stroke being painted: its cells are shown at once and sent in slices under one stroke id; the whole stroke is one
 * undo step.
 *
 * @category Grid
 */
export interface GridStroke {
  /** The stroke id the server records the slices under. */
  readonly id: string;
  /**
   * Paints cells as part of the stroke.
   *
   * @param cells - the cells
   */
  paint(cells: readonly GridCell[]): void;
  /**
   * Ends the stroke: its last slice is sent now. Painting after the end does nothing.
   *
   * @param label - the words of the undo step, replacing those given when the stroke began, for a stroke that only
   *   knows at its end what it did ("Painted 24 tiles on Ground"); absent keeps them
   */
  end(label?: string): void;
}

/** Counts the stroke ids made in this page. */
let strokes = 0;

/**
 * Returns a new stroke id.
 *
 * @param tag - what the stroke does, which starts the id (`erase-…`), or `null` for a plain stroke
 * @returns an id unique in this page and very likely across pages
 */
function strokeId(tag: string | null = null): string {
  strokes += 1;
  const id = `s${Date.now().toString(36)}${Math.floor(Math.random() * 0xffffff).toString(36)}${strokes.toString(36)}`;
  return tag === null ? id : `${tag}-${id}`;
}

/** What a stroke id's tag may be: lower-case letters, so the id stays within the server's pattern. */
const STROKE_TAG = /^[a-z]{1,16}$/;

/**
 * Returns the tag a stroke id was made with, the word before its first hyphen, such as `erase` or `undo`.
 *
 * @example
 * ```ts
 * strokeTagOf("erase-sm1x2y3"); // "erase"
 * strokeTagOf("sm1x2y3"); // null
 * ```
 *
 * @param stroke - the stroke id, as the stroke journal lists it
 * @returns the tag, or `null` for an id without one
 * @category Grid
 */
export function strokeTagOf(stroke: string): string | null {
  const dash = stroke.indexOf("-");
  const tag = dash < 0 ? "" : stroke.slice(0, dash);
  return STROKE_TAG.test(tag) ? tag : null;
}

/**
 * Tells whether two JSON values are equal.
 *
 * @param left - one value
 * @param right - the other
 * @returns `true` when they are deeply equal
 */
function same(left: LiveJson | undefined, right: LiveJson | undefined): boolean {
  if (left === right) {
    return true;
  }
  if (typeof left !== "object" || typeof right !== "object" || left === null || right === null) {
    return false;
  }
  if (Array.isArray(left) !== Array.isArray(right)) {
    return false;
  }
  const leftKeys = Object.keys(left);
  const rightKeys = Object.keys(right);
  if (leftKeys.length !== rightKeys.length) {
    return false;
  }
  const leftRecord = left as Readonly<Record<string, LiveJson>>;
  const rightRecord = right as Readonly<Record<string, LiveJson>>;
  return leftKeys.every((key) => Object.hasOwn(rightRecord, key) && same(leftRecord[key], rightRecord[key]));
}

/**
 * Applies changes of properties to an object: the later value of a property wins, and `null` removes it.
 *
 * @param base - the object
 * @param changes - the properties to set or remove
 * @returns a new object with the changes
 */
export function mergeChanges(base: Readonly<Record<string, LiveJson>>, changes: Readonly<Record<string, LiveJson>>): Record<string, LiveJson> {
  const merged = Object.entries(base).filter(([property]) => !Object.hasOwn(changes, property));
  for (const [property, value] of Object.entries(changes)) {
    if (value !== null) {
      merged.push([property, value]);
    }
  }
  return Object.fromEntries(merged);
}

/** The properties that name the elements of a list of objects, in the order they are tried. */
const ELEMENT_KEYS: readonly string[] = ["name", "id"];

/**
 * Returns the property that names every element of some lists of objects, each name once per list: a list of custom
 * properties is named by `name`.
 *
 * @param lists - the values of one field on several sides; values that are no lists are left out
 * @returns the property, or `null` when the lists are not all named by one of {@link ELEMENT_KEYS}
 */
function elementKeyOf(lists: readonly (LiveJson | undefined)[]): string | null {
  const arrays = lists.filter((list): list is readonly LiveJson[] => Array.isArray(list));
  if (arrays.length === 0 || arrays.length !== lists.filter((list) => list !== undefined && list !== null).length) {
    return null;
  }
  return ELEMENT_KEYS.find((key) => arrays.every((array) => {
    const seen = new Set<string | number>();
    return array.every((element) => {
      if (typeof element !== "object" || element === null || Array.isArray(element)) {
        return false;
      }
      const name = (element as Readonly<Record<string, LiveJson>>)[key];
      if ((typeof name !== "string" && typeof name !== "number") || seen.has(name)) {
        return false;
      }
      seen.add(name);
      return true;
    });
  })) ?? null;
}

/**
 * Finds the element of a list with a name.
 *
 * @param list - the list, or anything else
 * @param key - the naming property
 * @param id - the name
 * @returns the element, or `undefined`
 */
function elementOf(list: LiveJson | undefined, key: string, id: string | number): LiveJson | undefined {
  return Array.isArray(list)
    ? list.find((element) => typeof element === "object" && element !== null && !Array.isArray(element) && (element as Readonly<Record<string, LiveJson>>)[key] === id)
    : undefined;
}

/**
 * Returns a list with the element of a name replaced, removed or added at its end.
 *
 * @param list - the list, or anything else for an empty one
 * @param key - the naming property
 * @param id - the name
 * @param value - the element, `undefined` to remove it
 * @returns the new list
 */
function withElement(list: LiveJson | undefined, key: string, id: string | number, value: LiveJson | undefined): LiveJson[] {
  const elements = Array.isArray(list) ? [...(list as readonly LiveJson[])] : [];
  const at = elements.findIndex((element) => typeof element === "object" && element !== null && !Array.isArray(element) && (element as Readonly<Record<string, LiveJson>>)[key] === id);
  if (value === undefined) {
    return at < 0 ? elements : elements.filter((_, index) => index !== at);
  }
  if (at < 0) {
    elements.push(value);
  } else {
    elements[at] = value;
  }
  return elements;
}

/**
 * Returns a field of an object, `undefined` for a field it does not set or sets to `null`.
 *
 * @param object - the object, or `null`/`undefined`
 * @param field - the field
 * @returns the value
 */
function fieldOf(object: Readonly<Record<string, LiveJson>> | null | undefined, field: string): LiveJson | undefined {
  const value = object === null || object === undefined || !Object.hasOwn(object, field) ? undefined : object[field];
  return value === null ? undefined : value;
}

/**
 * Splits a refused edit of an object into what can be sent again on its own and what conflicts: per field it set, the
 * person's value against what they started from and what the object holds now. A field that lists named elements is
 * split per element, so two people who changed different custom properties never conflict.
 *
 * @param base - the values the person started from, per field the edit set
 * @param mine - the values the person set, per field; `null` removes a field
 * @param theirs - the object as it is now
 * @returns the changes nobody else touched, as a change set over `theirs`, and the places both changed
 */
export function splitRefused(
  base: Readonly<Record<string, LiveJson>>,
  mine: Readonly<Record<string, LiveJson>>,
  theirs: Readonly<Record<string, LiveJson>>,
): { readonly free: Record<string, LiveJson>; readonly clashes: { readonly field: string; readonly element?: { readonly key: string; readonly id: string | number }; readonly mine: LiveJson | undefined }[] } {
  const free: Record<string, LiveJson> = {};
  const clashes: { field: string; element?: { key: string; id: string | number }; mine: LiveJson | undefined }[] = [];
  for (const field of Object.keys(mine)) {
    const was = fieldOf(base, field);
    const wants = fieldOf(mine, field);
    const now = fieldOf(theirs, field);
    if (same(wants, now)) {
      continue;
    }
    if (same(now, was)) {
      free[field] = wants ?? null;
      continue;
    }
    const key = elementKeyOf([was, wants, now]);
    if (key === null) {
      clashes.push({ field, mine: wants });
      continue;
    }
    let list: LiveJson | undefined = now;
    let freed = false;
    const names = new Set<string | number>();
    for (const side of [was, wants, now]) {
      for (const element of Array.isArray(side) ? side : []) {
        names.add((element as Readonly<Record<string, LiveJson>>)[key] as string | number);
      }
    }
    for (const id of names) {
      const elementWas = elementOf(was, key, id);
      const elementWants = elementOf(wants, key, id);
      const elementNow = elementOf(now, key, id);
      if (same(elementWants, elementWas) || same(elementWants, elementNow)) {
        continue;
      }
      if (same(elementNow, elementWas)) {
        list = withElement(list, key, id, elementWants);
        freed = true;
      } else {
        clashes.push({ field, element: { key, id }, mine: elementWants });
      }
    }
    if (freed) {
      free[field] = list ?? null;
    }
  }
  return { free, clashes };
}

/**
 * Reads the cells the server names as runs along rows.
 *
 * @param runs - the runs as `[x, y, length, …]`, or anything else for none
 * @returns the cells as `x,y`
 */
function cellsOfRuns(runs: LiveJson | undefined): Set<string> {
  const cells = new Set<string>();
  const list = Array.isArray(runs) ? runs : [];
  for (let at = 0; at + 2 < list.length; at += 3) {
    const [x, y, length] = [Number(list[at]), Number(list[at + 1]), Number(list[at + 2])];
    for (let column = x; column < x + length; column++) {
      cells.add(`${String(column)},${String(y)}`);
    }
  }
  return cells;
}

/**
 * Reads the grid writes of an operation's payload, grouped by chunk.
 *
 * @param kind - the operation's kind
 * @param data - its payload
 * @returns the writes per chunk key, or `null` for a malformed payload
 */
function gridWrites(kind: string, data: Readonly<Record<string, LiveJson>>): Map<string, ChunkWrites> | null {
  const writes = new Map<string, ChunkWrites>();
  const add = (x: number, y: number, value: number): void => {
    const key = `${chunkOf(x)},${chunkOf(y)}`;
    let chunk = writes.get(key);
    if (chunk === undefined) {
      chunk = { indexes: [], values: [] };
      writes.set(key, chunk);
    }
    chunk.indexes.push(cellIndex(x, y));
    chunk.values.push(value >>> 0);
  };
  if (kind === "grid.set") {
    const cells = data.cells;
    if (!Array.isArray(cells)) {
      return null;
    }
    const list = cells as readonly LiveJson[];
    for (let index = 0; index + 2 < list.length; index += 3) {
      const [x, y, value] = [list[index], list[index + 1], list[index + 2]];
      if (typeof x !== "number" || typeof y !== "number" || typeof value !== "number") {
        return null;
      }
      add(x, y, value);
    }
    return writes;
  }
  const { x, y, width, height } = data;
  if (typeof x !== "number" || typeof y !== "number" || typeof width !== "number" || typeof height !== "number") {
    return null;
  }
  const value = kind === "grid.fill" && typeof data.value === "number" ? data.value : 0;
  // A rectangle that arrived late names the cells it left to somebody else's newer painting.
  const except = cellsOfRuns(data.except);
  for (let row = y; row < y + height; row++) {
    for (let column = x; column < x + width; column++) {
      if (except.size === 0 || !except.has(`${String(column)},${String(row)}`)) {
        add(column, row, value);
      }
    }
  }
  return writes;
}

/**
 * Applies writes to cells.
 *
 * @param cells - the cells of one chunk
 * @param writes - the writes to it
 */
function applyWrites(cells: Uint32Array, writes: ChunkWrites): void {
  for (let index = 0; index < writes.indexes.length; index++) {
    cells[writes.indexes[index] ?? 0] = writes.values[index] ?? 0;
  }
}

/**
 * Splits a rectangle of one value around the cells it must leave out, into operations the server takes.
 *
 * @remarks
 * The rectangle is cut along the chunk lines into tiles. A run of tiles in one tile row without a cell to leave out
 * becomes one rectangle, which grows downward while the next tile row has a run of the same columns; the cells kept in
 * the other tiles go out as cell lists of at most {@link MAX_SET_CELLS}. Every cell is looked at once. A rectangle of
 * at most {@link FILL_SIDE} a side touches at most 17 × 17 tiles, so at most 17 × 9 = 153 rectangles and, of its
 * 262,144 cells, at most 64 cell lists come out; each rectangle lies inside the original one and each list stays
 * within the server's limit of cells and of chunks one slice touches. In the common case, one later stroke inside a
 * large fill, it is a handful.
 *
 * @param rect - the rectangle, at most {@link FILL_SIDE} a side
 * @param kind - `grid.fill` or `grid.clear`
 * @param value - the value of a fill; 0 for a clear
 * @param leftOut - whether a cell is to be left out
 * @returns the operations' kinds and payloads, without part, layer and stroke; empty when every cell is left out
 */
function splitRectangle(
  rect: GridRegion,
  kind: string,
  value: number,
  leftOut: (x: number, y: number) => boolean,
): { readonly kind: string; readonly payload: Record<string, LiveJson> }[] {
  const parts: { kind: string; payload: Record<string, LiveJson> }[] = [];
  const rectangle = (area: GridRegion): void => {
    const payload: Record<string, LiveJson> = { x: area.x, y: area.y, width: area.width, height: area.height };
    if (kind === "grid.fill") {
      payload.value = value;
    }
    parts.push({ kind, payload });
  };
  const kept: number[] = [];
  // The runs of clean tiles of the tile row above, by their columns `from,to`, still open to grow downward.
  let open = new Map<string, { x: number; y: number; width: number; height: number }>();
  const right = rect.x + rect.width;
  const bottom = rect.y + rect.height;
  for (let chunkY = chunkOf(rect.y); chunkY <= chunkOf(bottom - 1); chunkY++) {
    const top = Math.max(rect.y, chunkY * GRID_CHUNK_SIZE);
    const end = Math.min(bottom, (chunkY + 1) * GRID_CHUNK_SIZE);
    const next = new Map<string, { x: number; y: number; width: number; height: number }>();
    let run: { from: number; to: number } | null = null;
    const endRun = (): void => {
      if (run === null) {
        return;
      }
      const columns = `${String(run.from)},${String(run.to)}`;
      const above = open.get(columns);
      if (above === undefined) {
        next.set(columns, { x: run.from, y: top, width: run.to - run.from, height: end - top });
      } else {
        above.height += end - top;
        open.delete(columns);
        next.set(columns, above);
      }
      run = null;
    };
    for (let chunkX = chunkOf(rect.x); chunkX <= chunkOf(right - 1); chunkX++) {
      const left = Math.max(rect.x, chunkX * GRID_CHUNK_SIZE);
      const stop = Math.min(right, (chunkX + 1) * GRID_CHUNK_SIZE);
      const tile: number[] = [];
      let clean = true;
      for (let y = top; y < end; y++) {
        for (let x = left; x < stop; x++) {
          if (leftOut(x, y)) {
            clean = false;
          } else {
            tile.push(x, y, value);
          }
        }
      }
      if (clean) {
        run = run === null ? { from: left, to: stop } : { from: run.from, to: stop };
      } else {
        endRun();
        for (const number of tile) {
          kept.push(number);
        }
      }
    }
    endRun();
    // A run of the row above that this row does not continue is finished.
    for (const finished of open.values()) {
      rectangle(finished);
    }
    open = next;
  }
  for (const finished of open.values()) {
    rectangle(finished);
  }
  for (let from = 0; from < kept.length; from += MAX_SET_CELLS * 3) {
    parts.push({ kind: "grid.set", payload: { cells: kept.slice(from, from + MAX_SET_CELLS * 3) } });
  }
  return parts;
}

/**
 * The live model of one document's grids and object sets, shared by every hook of the document's views.
 *
 * @remarks
 * Every local edit is shown at once and sent on the live channel; until the server acknowledges it, it is kept as
 * pending and laid over what the server confirmed, so the operations of others never hide it, and a refused edit
 * disappears again. Per cell and per object property, the later write wins, as on the server. Undo and redo act only
 * on this tab's own steps, and only on cells and properties that still hold what the step wrote.
 *
 * However long the connection is away, an edit made meanwhile is never given up for it: the channel answers `offline`
 * after its own wait, and the model keeps the edit pending and shown and sends it again, in its place in the order,
 * once the connection stands. Painted slices not yet acknowledged are also kept in the browser's storage
 * ({@link LiveOutbox}), so a page reloaded or closed meanwhile leaves them to the next page of the person, which sends
 * them; object edits are kept there as edits in flight, held against what the next page reads.
 */
export class LivePartsModel {
  /** The host bridge. */
  private readonly bridge: HostBridge;
  /** The project. */
  private readonly projectId: string;
  /** The document. */
  private readonly documentId: string;
  /** The grid layers by `part/layer`. */
  private readonly grids = new Map<string, GridLayer>();
  /** The object layers by `part/layer`. */
  private readonly objectLayers = new Map<string, ObjectLayer>();
  /** The local operations not yet acknowledged, in order. */
  private readonly pending: Pending[] = [];
  /** The ends of the strokes being painted. */
  private readonly strokes = new Set<() => void>();
  /** The undo steps, oldest first. */
  private readonly undoSteps: HistoryEntry[] = [];
  /** The redo steps, oldest first. */
  private readonly redoSteps: HistoryEntry[] = [];
  /** How many steps were recorded so far. */
  private records = 0;
  /** The press of undo or redo being taken back, while its writes are made. */
  private attempt: Attempt | null = null;
  /** Per grid step or object step an undo or a redo wrote, the part of the step it took back. */
  private readonly attempts = new WeakMap<object, AttemptLink>();
  /** The listeners of changes. */
  private readonly listeners = new Set<() => void>();
  /** The listeners of changes to stored objects the server told of. */
  private readonly objectChangeListeners = new Set<() => void>();
  /** The listeners of changed chunks. */
  private readonly chunkListeners = new Set<(target: string, chunks: readonly string[]) => void>();
  /** The strokes whose slices are on their way, by stroke id. */
  private readonly strokeStates = new Map<string, StrokeState>();
  /** Those who hear of changes outside the live channel, with the keys named or `null` for anything. */
  private readonly resyncListeners = new Set<(keys: readonly string[] | null) => void>();
  /** Those who hear of refused operations, with the target `part/layer` the operation wrote. */
  private readonly refusalListeners = new Set<(target: string, reason: string, refused: LiveRefusal) => void>();
  /** The handlers of the notice's "Show" action, by holder. */
  private readonly showHandlers = new Map<symbol, (notice: PaintedOverNotice) => void>();
  /** The notices being gathered, by `person/stroke`. */
  private readonly notices = new Map<string, { notice: PaintedOverNotice; cancel: () => void }>();
  /** The live stream, or `null` without a live channel. */
  private stream: LiveStream | null = null;
  /** The reads of chunks and buckets queued for the next batch. */
  private readQueued = false;
  /**
   * How often the costly steps of object layers ran: a scan of a layer's confirmed objects and a copy of its shown
   * map. Counted for the tests, which check that a read batch, an eviction and a replay do each once per layer.
   */
  private readonly counts = { confirmedScans: 0, shownCopies: 0 };
  /** Rises with every change. */
  private versionValue = 0;
  /** The reason of the last refused operation, or `null`. */
  private refusedValue: string | null = null;
  /** Whether the model was closed. */
  private closed = false;
  /** The order of the last operation sent. */
  private sequence = 0;
  /** How many operations wait out a `busy` answer; while any does, later operations are held back. */
  private retrying = 0;
  /** The operations held back behind a `busy` one or a lost connection, in order, with what sends each. */
  private readonly held: { readonly seq: number; readonly send: () => void }[] = [];
  /** The undos and redos sent and not answered, in the order they went out. */
  private readonly sentBack = new Set<Pending>();
  /** Per cell `target|x,y`, the order of the last operation sent that writes it, while operations are open. */
  private readonly lastWrites = new Map<string, number>();
  /**
   * Per cell `target|x,y` the undo or redo of this page that wrote it last, for what the next page must know of it. It
   * is emptied at {@link MAX_LAST_UNDOS} cells; a next page then leaves such a cell as it is stored.
   */
  private readonly lastUndos = new Map<string, string>();
  /** The cells each open grid operation writes, in order, so {@link lastWrites} forgets them once all settled. */
  private readonly recentWrites: { readonly seq: number; readonly keys: readonly string[] }[] = [];
  /** The edits the server refused over someone else's change, held until the person decides, oldest first. */
  private holds: Held[] = [];
  /** The conflicts as last listed, rebuilt when the version changed. */
  private listed: { readonly version: number; readonly conflicts: readonly ObjectConflict[] } | null = null;
  /** Who last changed each object, by `part/layer` and id, as the stream told. */
  private readonly changedBy = new Map<string, LivePerson>();
  /** The holder under which the model wants the objects of held edits loaded. */
  private readonly heldHolder = Symbol("held");
  /** The layers whose objects the model wants loaded for held edits, by `part/layer`. */
  private heldLayers = new Set<string>();
  /** The storage key of the held edits, or `null` without a user. */
  private readonly heldKey: string | null;
  /** The storage key of the object edits in flight, or `null` without a user. */
  private readonly inflightKey: string | null;
  /** Whether this tab only reads: another tab of the person writes, and this one sends nothing. */
  private reading = false;
  /** The values this person's own acknowledged edits stored, by `part/layer`, id and field, until someone changes them. */
  private readonly saved = new Map<string, LiveJson>();
  /** Those who hear when another person's decision replaced a value this person saved. */
  private readonly replacedListeners = new Set<(replaced: ObjectReplaced) => void>();
  /** The live channel, or `null` without one. */
  private readonly live: LiveHost | null;
  /** Stops following the channel's status, or `null` without a channel. */
  private readonly stopStatus: (() => void) | null;
  /**
   * The operations that waited for a connection longer than the channel waits, or whose answer was lost, oldest
   * first: still shown and still the person's, sent again once the connection stands, with every later operation
   * held back behind them.
   */
  private readonly waiting: Pending[] = [];
  /** The grid operations not yet answered, in the browser's storage for a next page, or `null` without a user. */
  private readonly outbox: LiveOutbox | null;
  /** What the person was told that the storage could not keep: their unsent painting, or an undo. */
  private readonly toldOutbox = new Set<string>();
  /** Whether the operations of gone pages are being taken over. */
  private adopting = false;
  /** The person's cells that arrived after newer painting of somebody else, until the person decides. */
  private readonly coveredCells: CoveredCells;
  /** The covered paintings as last listed, rebuilt when the version changed. */
  private listedCovered: { readonly version: number; readonly paintings: readonly CoveredPainting[] } | null = null;
  /** Stops hearing of what the person's other tabs store, or `null` outside a browser. */
  private readonly stopStorage: (() => void) | null;
  /** The highest document version a read or the stream named: what this page knew of the server last. */
  private contact = 0;
  /** The highest document version an operation of the stream named: up to there, every chunk it keeps current was seen. */
  private heard = 0;
  /** The undos and redos that wait, in the order they were pressed. */
  private readonly reverts: DeferredRevert[] = [];
  /** Cancels the next look for operations of a page not yet gone, or `null` while none is due. */
  private adoptLater: (() => void) | null = null;
  /**
   * Whether chunks or buckets were read while the connection did not stand, as on a page opened offline: operations
   * of others between that read and the subscription reach no stream, so they are read again once it stands.
   */
  private readUnsubscribed = false;

  /**
   * Creates the model and opens the document's live stream.
   *
   * @param bridge - the host bridge
   * @param projectId - the project
   * @param documentId - the document
   */
  constructor(bridge: HostBridge, projectId: string, documentId: string) {
    this.bridge = bridge;
    this.projectId = projectId;
    this.documentId = documentId;
    const live = typeof bridge.live === "function" ? bridge.live() : null;
    this.live = live;
    if (live !== null) {
      this.stream = live.openStream(projectId, documentId, (event) => this.receive(event));
    }
    // A channel that tells no status (a test's stand-in) sends waiting operations again only when one more waits.
    this.stopStatus = live === null || typeof live.subscribeStatus !== "function" ? null : live.subscribeStatus(() => this.connectionChanged());
    let username: string | null = null;
    try {
      username = bridge.currentUser().username;
    } catch {
      // A bridge without a signed-in person keeps held edits for the page only.
    }
    this.heldKey = username === null ? null : `${HELD_KEY_PREFIX}:${username}:${documentId}`;
    this.inflightKey = username === null ? null : `${INFLIGHT_KEY_PREFIX}:${username}:${documentId}`;
    let locks: HostLocks | null = null;
    try {
      locks = bridge.locks?.() ?? null;
    } catch {
      // A browser that refuses the locks, as some do in private windows, leaves the instant in the storage.
    }
    this.outbox = username === null || live === null || typeof bridge.storage !== "function"
      ? null
      : new LiveOutbox({ storage: () => bridge.storage(), locks, clock: bridge.clock, username, documentId });
    this.coveredCells = new CoveredCells(() => (typeof bridge.storage === "function" ? bridge.storage() : null), username === null ? null : `${COVERED_KEY_PREFIX}:${username}:${documentId}`, live);
    this.stopStorage = this.hearStorage();
    this.holds = this.readHeld();
    // Edits an earlier page of the person sent without seeing an answer: held until a read shows what became of them.
    // Several edits of one place are one chain of the person's: the last value counts, against the first base.
    const left = new Map<string, Held>();
    for (const held of Object.values(this.readInflight()).flat()) {
      const place = JSON.stringify([held.part, held.layer, held.object, held.kind === "edited" ? held.field : held.kind, held.element?.id ?? null]);
      const first = left.get(place);
      left.delete(place);
      left.set(place, first === undefined || first.kind !== held.kind ? held : { ...held, ...(first.base === undefined ? {} : { base: first.base }) });
    }
    if (left.size > 0) {
      this.writeInflight({});
      this.holds = [...this.holds, ...left.values()];
      this.writeHeld();
    }
    this.wantHeld();
    queueMicrotask(() => void this.adopt());
  }

  /**
   * Returns the version, which rises with every change of what is shown.
   *
   * @returns the version
   */
  get version(): number {
    return this.versionValue;
  }

  /**
   * Returns whether there is a live channel to send on.
   *
   * @returns `false` without one, as in a live demo
   */
  get connected(): boolean {
    return this.stream !== null;
  }

  /**
   * Returns the reason of the last refused operation.
   *
   * @returns the reason, or `null`
   */
  get refused(): string | null {
    return this.refusedValue;
  }

  /**
   * Tells whether there is a step to undo.
   *
   * @returns `true` if there is one
   */
  get canUndo(): boolean {
    return this.undoSteps.length > 0;
  }

  /**
   * Tells whether there is a step to redo.
   *
   * @returns `true` if there is one
   */
  get canRedo(): boolean {
    return this.redoSteps.length > 0;
  }

  /**
   * Returns the words of the step an undo would take back.
   *
   * @returns the label, or `null` when there is no step or it has no label
   */
  get undoLabel(): string | null {
    return this.undoSteps.at(-1)?.label ?? null;
  }

  /**
   * Returns the words of the step a redo would bring back.
   *
   * @returns the label, or `null` when there is no step or it has no label
   */
  get redoLabel(): string | null {
    return this.redoSteps.at(-1)?.label ?? null;
  }

  /**
   * Listens for changes.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  /**
   * Listens for changes to the document's stored objects that the server told of: another person's object
   * operation, the acknowledgment of this tab's own, and a change made outside the live channel (`resync`). Grid
   * operations do not count, so painting never wakes a listener.
   *
   * @param listener - called after each such change
   * @returns a function that stops listening
   */
  onObjectChange(listener: () => void): () => void {
    this.objectChangeListeners.add(listener);
    return () => {
      this.objectChangeListeners.delete(listener);
    };
  }

  /**
   * Listens for changed chunks, for a renderer that repaints only what changed.
   *
   * @param listener - called with the target `part/layer` and the changed chunk keys `cx,cy`
   * @returns a function that stops listening
   */
  subscribeChunks(listener: (target: string, chunks: readonly string[]) => void): () => void {
    this.chunkListeners.add(listener);
    return () => {
      this.chunkListeners.delete(listener);
    };
  }

  /**
   * Listens for changes of the document made outside the live channel, as a save of the head or of parts, a restore
   * or an import: the stream's `resync`. The model reads its own chunks and buckets again; a listener reads what it
   * holds itself, such as the head (`@head`).
   *
   * @param listener - called with the changed keys, the head as `@head`, or `null` when anything may have changed
   * @returns a function that stops listening
   */
  onResync(listener: (keys: readonly string[] | null) => void): () => void {
    this.resyncListeners.add(listener);
    return () => {
      this.resyncListeners.delete(listener);
    };
  }

  /**
   * Listens for operations the server refused, so a view can say why an edit disappeared again.
   *
   * @remarks
   * {@link LivePartsModel.refused} keeps only the last reason; a listener hears every refusal, the same reason twice
   * included. It is called after the refused edit was taken back from what is shown.
   *
   * @param listener - called with the target `part/layer` the operation wrote, the server's reason, such as
   *   `unknown-tile`, `out-of-bounds` or `unknown-layer` (the layer is gone from the document's head), and what was
   *   refused: the cells or the object, so a view can hold them for the person; an edit refused in a tab that only
   *   reads names nothing
   * @returns a function that stops listening
   */
  onRefused(listener: (target: string, reason: string, refused: LiveRefusal) => void): () => void {
    this.refusalListeners.add(listener);
    return () => {
      this.refusalListeners.delete(listener);
    };
  }

  /**
   * Sets the handler of the notice's "Show" action for a holder.
   *
   * @param holder - the holder
   * @param show - the handler, or `null` to remove it
   */
  setShow(holder: symbol, show: ((notice: PaintedOverNotice) => void) | null): void {
    if (show === null) {
      this.showHandlers.delete(holder);
    } else {
      this.showHandlers.set(holder, show);
    }
  }

  /**
   * Sets the region of a grid layer a holder wants loaded.
   *
   * @param holder - the holder
   * @param part - the grid kind
   * @param layer - the layer
   * @param region - the cells, or `null` to want none
   */
  wantGrid(holder: symbol, part: string, layer: string, region: GridRegion | null): void {
    const grid = this.grid(part, layer);
    const area = region === null ? null : clampedArea(region, chunkOf);
    grid.wants.set(holder, region);
    if (area === null) {
      return;
    }
    for (let chunkY = area.y; chunkY < area.y + area.height; chunkY++) {
      for (let chunkX = area.x; chunkX < area.x + area.width; chunkX++) {
        const key = `${chunkX},${chunkY}`;
        if (!grid.confirmed.has(key) && !grid.loading.has(key) && !grid.failed.has(key)) {
          grid.loading.set(key, []);
        }
      }
    }
    this.evictGrid(grid);
    this.queueRead();
  }

  /**
   * Withdraws a holder's wants of a grid layer.
   *
   * @param holder - the holder
   * @param part - the grid kind
   * @param layer - the layer
   */
  releaseGrid(holder: symbol, part: string, layer: string): void {
    this.grids.get(`${part}/${layer}`)?.wants.delete(holder);
  }

  /**
   * Sets the region of an object layer a holder wants loaded.
   *
   * @param holder - the holder
   * @param part - the object kind
   * @param layer - the layer
   * @param region - the region in the objects' units, or `null` to want none
   */
  wantObjects(holder: symbol, part: string, layer: string, region: GridRegion | null): void {
    const objects = this.objects(part, layer);
    const area = region === null ? null : clampedArea(region, bucketOf);
    objects.wants.set(holder, region);
    if (area === null) {
      return;
    }
    for (let bucketY = area.y; bucketY < area.y + area.height; bucketY++) {
      for (let bucketX = area.x; bucketX < area.x + area.width; bucketX++) {
        const key = `${bucketX},${bucketY}`;
        if (!objects.loaded.has(key) && !objects.loading.has(key)) {
          objects.loading.add(key);
        }
      }
    }
    this.evictObjects(objects);
    this.queueRead();
  }

  /**
   * Returns how many chunks of a grid layer are loaded, for the tests of eviction.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @returns the number of loaded chunks
   */
  loadedChunks(part: string, layer: string): number {
    return this.grids.get(`${part}/${layer}`)?.confirmed.size ?? 0;
  }

  /**
   * Returns how often the costly steps of object layers ran, for the tests of their cost; the package does not export
   * the model, so this is no API.
   *
   * @returns the scans of a layer's confirmed objects and the copies of a layer's shown map, since the model was made
   */
  operationCounts(): { readonly confirmedScans: number; readonly shownCopies: number } {
    return { ...this.counts };
  }

  /**
   * Withdraws a holder's wants of an object layer.
   *
   * @param holder - the holder
   * @param part - the object kind
   * @param layer - the layer
   */
  releaseObjects(holder: symbol, part: string, layer: string): void {
    this.objectLayers.get(`${part}/${layer}`)?.wants.delete(holder);
  }

  /**
   * Returns a shown cell.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @param x - the column
   * @param y - the row
   * @returns the value; 0 where nothing is set or the chunk is not loaded
   */
  cell(part: string, layer: string, x: number, y: number): number {
    return this.grids.get(`${part}/${layer}`)?.shown.get(`${chunkOf(x)},${chunkOf(y)}`)?.[cellIndex(x, y)] ?? 0;
  }

  /**
   * Returns the shown value of a cell whose chunk is loaded.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @param x - the column
   * @param y - the row
   * @returns the value, or `null` where the chunk is not loaded and the value is unknown
   */
  private knownCell(part: string, layer: string, x: number, y: number): number | null {
    return this.grids.get(`${part}/${layer}`)?.shown.get(`${chunkOf(x)},${chunkOf(y)}`)?.[cellIndex(x, y)] ?? null;
  }

  /**
   * Returns the shown cells of a loaded chunk.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @param chunkX - the chunk's column
   * @param chunkY - the chunk's row
   * @returns the cells, row by row, not to be changed; `null` when the chunk is not loaded
   */
  chunk(part: string, layer: string, chunkX: number, chunkY: number): Uint32Array | null {
    return this.grids.get(`${part}/${layer}`)?.shown.get(`${chunkX},${chunkY}`) ?? null;
  }

  /**
   * Tells whether a grid layer has chunks still being read.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @returns `true` while a read is outstanding
   */
  gridLoading(part: string, layer: string): boolean {
    return (this.grids.get(`${part}/${layer}`)?.loading.size ?? 0) > 0;
  }

  /**
   * Tells whether an object layer has buckets still being read.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @returns `true` while a read is outstanding
   */
  objectsLoading(part: string, layer: string): boolean {
    return (this.objectLayers.get(`${part}/${layer}`)?.loading.size ?? 0) > 0;
  }

  /**
   * Returns the shown objects of a layer's loaded buckets.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @returns the objects by id
   */
  objectsOf(part: string, layer: string): ReadonlyMap<string, LiveObject> {
    return this.objectLayers.get(`${part}/${layer}`)?.shown ?? new Map();
  }

  /**
   * Starts a stroke on a grid layer.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @param label - the words of the undo step, or `null`
   * @param tag - what the stroke does, as a lower-case word such as `erase`, `fill`, `paste` or `restore`; the stroke id
   *   starts with it, so the stroke journal and its readers can tell an erasure from a paint (`strokeTagOf`)
   * @returns the stroke
   */
  beginStroke(part: string, layer: string, label: string | null = null, tag: string | null = null): GridStroke {
    const id = strokeId(tag !== null && STROKE_TAG.test(tag) ? tag : null);
    if (this.refusedReading(`${part}/${layer}`)) {
      return { id, paint: () => undefined, end: () => undefined };
    }
    const entry: HistoryEntry & { type: "grid" } = { type: "grid", label, part, layer, stroke: id, cells: new Map() };
    const state = strokeState(entry, false);
    this.strokeStates.set(id, state);
    let batch: GridCell[] = [];
    let unsent: Pending | null = null;
    let seen = Infinity;
    let timer: (() => void) | null = null;
    let ended = false;
    let recorded = false;
    const end = (finalLabel?: string): void => {
      if (!ended) {
        if (finalLabel !== undefined) {
          entry.label = finalLabel;
        }
        ended = true;
        this.strokes.delete(end);
        flush();
        state.ended = true;
        this.strokeSettled(id);
      }
    };
    const flush = (): void => {
      if (timer !== null) {
        timer();
        timer = null;
      }
      const cells = batch;
      batch = [];
      const base = seen;
      seen = Infinity;
      const late = unsent?.late === true;
      if (unsent !== null) {
        const index = this.pending.indexOf(unsent);
        if (index >= 0) {
          this.pending.splice(index, 1);
        }
        unsent = null;
      }
      for (let from = 0; from < cells.length; from += SLICE_CELLS) {
        const slice = cells.slice(from, from + SLICE_CELLS);
        this.sendGrid(part, layer, "grid.set", { cells: slice.flat(), ...seenAs(base) }, id, undefined, late);
        // A later slice that writes a cell again decides what the cell holds, whatever became of earlier ones.
        for (const [x, y] of slice) {
          state.lastSlice.set(`${String(x)},${String(y)}`, this.sequence);
        }
      }
    };
    return {
      id,
      paint: (cells) => {
        if (ended || cells.length === 0) {
          return;
        }
        for (const [x, y, value] of cells) {
          const key = `${x},${y}`;
          const known = this.grids.get(`${part}/${layer}`)?.confirmed.has(`${chunkOf(x)},${chunkOf(y)}`) ?? false;
          const previous = entry.cells.get(key);
          entry.cells.set(key, { x, y, before: previous === undefined ? (known ? this.cell(part, layer, x, y) : null) : previous.before, after: value >>> 0 });
          batch.push([x, y, value >>> 0]);
        }
        if (unsent === null) {
          unsent = { target: `${part}/${layer}`, writes: new Map(), object: null, late: !this.online() };
          this.pending.push(unsent);
        }
        for (const [key, writes] of gridWrites("grid.set", { cells: cells.flat() }) ?? new Map<string, ChunkWrites>()) {
          seen = Math.min(seen, this.seenOf(`${part}/${layer}`, key));
          const existing = unsent.writes.get(key);
          if (existing === undefined) {
            unsent.writes.set(key, writes);
          } else {
            existing.indexes.push(...writes.indexes);
            existing.values.push(...writes.values);
          }
        }
        this.showLocal(part, layer, cells);
        if (!recorded) {
          recorded = true;
          this.record(entry);
          this.strokes.add(end);
        }
        if (batch.length >= SLICE_CELLS) {
          flush();
        } else if (timer === null) {
          timer = this.bridge.clock.schedule(flush, SLICE_MS);
        }
      },
      end,
    };
  }

  /**
   * Fills or clears a rectangle of a grid layer as one undo step.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @param region - the rectangle
   * @param value - the value; 0 clears
   * @param label - the words of the undo step, or `null`
   * @param tag - what the stroke does, as a lower-case word such as `erase`, `fill`, `paste` or `restore`; the stroke id
   *   starts with it, so the stroke journal and its readers can tell an erasure from a paint (`strokeTagOf`)
   */
  fill(part: string, layer: string, region: GridRegion, value: number, label: string | null = null, tag: string | null = null): void {
    if (this.refusedReading(`${part}/${layer}`)) {
      return;
    }
    const cells: GridCell[] = [];
    for (let row = region.y; row < region.y + region.height; row++) {
      for (let column = region.x; column < region.x + region.width; column++) {
        cells.push([column, row, value >>> 0]);
      }
    }
    const stroke = strokeId(tag !== null && STROKE_TAG.test(tag) ? tag : null);
    const entry: HistoryEntry & { type: "grid" } = { type: "grid", label, part, layer, stroke, cells: new Map() };
    const grid = this.grids.get(`${part}/${layer}`);
    for (const [x, y, after] of cells) {
      const known = grid?.confirmed.has(`${chunkOf(x)},${chunkOf(y)}`) ?? false;
      entry.cells.set(`${x},${y}`, { x, y, before: known ? this.cell(part, layer, x, y) : null, after });
    }
    this.showLocal(part, layer, cells);
    this.record(entry);
    // The server takes rectangles of at most FILL_SIDE a side; a larger one goes out in tiles under one stroke id.
    const state = strokeState(entry, true);
    this.strokeStates.set(stroke, state);
    for (let y = region.y; y < region.y + region.height; y += FILL_SIDE) {
      for (let x = region.x; x < region.x + region.width; x += FILL_SIDE) {
        const rect = {
          x,
          y,
          width: Math.min(FILL_SIDE, region.x + region.width - x),
          height: Math.min(FILL_SIDE, region.y + region.height - y),
        };
        const data = { ...rect, ...seenAs(this.seenIn(`${part}/${layer}`, rect)) };
        this.sendGrid(part, layer, value === 0 ? "grid.clear" : "grid.fill", value === 0 ? data : { ...data, value: value >>> 0 }, stroke);
      }
    }
    // An empty region sends nothing; its record goes at once.
    this.strokeSettled(stroke);
  }

  /**
   * Creates, changes, moves or deletes an object, as one undo step.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @param id - the object's stable id
   * @param action - what to do
   * @param value - the object for a creation, the changes for an update, the anchor for a move
   * @param label - the words of the undo step, or `null`
   */
  editObject(
    part: string,
    layer: string,
    id: string,
    action: "create" | "update" | "move" | "delete",
    value: Readonly<Record<string, LiveJson>> | null,
    label: string | null = null,
  ): void {
    this.editObjects([{ part, layer, id, action, value }], label);
  }

  /**
   * Creates, changes, moves or deletes several objects, of one layer or several, as one undo step with one label:
   * moving a selection, pasting, deleting several. Each edit goes to the server as its own operation, all under one
   * stroke id, in the order given; an undo takes back every object of the step that still holds the step's values and
   * leaves the others, as for a single edit.
   *
   * @param edits - the edits, in order; an edit of an object the group edited before starts from what that edit left,
   *   and an update, a move or a delete of an object that is neither shown nor created earlier in the group is left out
   * @param label - the words of the undo step, or `null`
   * @param tag - what the edits do, which starts the stroke id (`paste`, `delete`), or `null`
   * @returns how many edits were sent
   */
  editObjects(edits: readonly ObjectEditRequest[], label: string | null = null, tag: string | null = null): number {
    const first = edits[0];
    if (first !== undefined && this.refusedReading(`${first.part}/${first.layer}`)) {
      return 0;
    }
    const stroke = strokeId(tag);
    const items: ObjectStep[] = [];
    const sends: (() => void)[] = [];
    // An object edited twice in one group starts its second edit from what the first leaves, not from what is shown:
    // the sends wait until the step is recorded.
    const pending = new Map<string, LiveObject | null>();
    // Every delete names the group's other deletes, so their references to the object do not keep it on the server.
    const leaving: string[] = [];
    for (const edit of edits) {
      const { part, layer, id, action } = edit;
      const objects = this.objects(part, layer);
      const key = `${part}\n${layer}\n${id}`;
      const before = pending.has(key) ? (pending.get(key) ?? null) : (objects.shown.get(id) ?? null);
      let after: LiveObject | null;
      let changes: Readonly<Record<string, LiveJson>> | null = null;
      if (action === "create") {
        after = (edit.value ?? {}) as LiveObject;
      } else if (action === "delete") {
        if (before === null) {
          continue;
        }
        after = null;
      } else {
        if (before === null) {
          continue;
        }
        changes = edit.value ?? {};
        after = mergeChanges(before, changes) as LiveObject;
      }
      const step: ObjectStep = { part, layer, id, before, after };
      if (changes !== null && before !== null && after !== null) {
        // A field the person sets again while their earlier value of it is held: the new value is their decision.
        this.supersedeHeld(part, layer, id, before, action === "move" ? { x: after.x, y: after.y } : changes);
      }
      pending.set(key, after);
      items.push(step);
      if (action === "delete") {
        leaving.push(id);
      }
      sends.push(() => this.sendObject(part, layer, id, action, before, after, changes, stroke, step, leaving));
    }
    if (items.length === 0) {
      return 0;
    }
    this.record({ type: "objects", label, items });
    for (const send of sends) {
      send();
    }
    return items.length;
  }

  /**
   * Undoes the latest own step, leaving cells and properties alone that someone else changed since.
   *
   * @returns `true` when something was written back, `false` when there was no step or everything in it was skipped
   */
  undo(): boolean {
    if (this.refusedReading("")) {
      return false;
    }
    this.endStrokes();
    const entry = this.undoSteps.pop();
    if (entry === undefined) {
      return false;
    }
    const inverse = this.attemptBack(entry, "undo");
    if (inverse !== null) {
      this.redoSteps.push(inverse);
    }
    this.changed();
    return inverse !== null;
  }

  /**
   * Redoes the latest undone step, with the same care as undo.
   *
   * @returns `true` when something was written again, `false` otherwise
   */
  redo(): boolean {
    if (this.refusedReading("")) {
      return false;
    }
    this.endStrokes();
    const entry = this.redoSteps.pop();
    if (entry === undefined) {
      return false;
    }
    const inverse = this.attemptBack(entry, "redo");
    if (inverse !== null) {
      this.undoSteps.push(inverse);
    }
    this.changed();
    return inverse !== null;
  }

  /**
   * Takes a step back for an undo or a redo, remembering where it came from, so a refusal for now gives it back there
   * (see {@link LivePartsModel.giveBack}).
   *
   * @param entry - the step, already taken from its history
   * @param from - `undo` for an undo, `redo` for a redo
   * @returns the step that takes it back in turn, or `null` when nothing was done
   */
  private attemptBack(entry: HistoryEntry, from: "undo" | "redo"): HistoryEntry | null {
    const stack = from === "undo" ? this.undoSteps : this.redoSteps;
    this.attempt = { from, at: stack.length, records: this.records, label: entry.label, leaves: leavesOf(entry), given: new Map(), givenObjects: new Set(), placed: null, told: false };
    try {
      return this.takeBack(entry, from === "undo" ? "undoSkipped" : "redoSkipped", from);
    } finally {
      this.attempt = null;
    }
  }

  /**
   * Gives a part of an undo or a redo that the server refused for now (the layer was locked meanwhile, the person may
   * no longer edit) back to the history it was taken from. Nothing of it was changed, so the step stands there as
   * before and can be taken back again once the person may; the step that took it back goes from the other history
   * once nothing of it is left. The person is told once per press. A part taken back again meanwhile, by a redo of the
   * undo before its answer came, is left as that redo made it; a redo has no place once a new step was recorded since.
   *
   * @param link - the part and its press
   * @param piece - what is given back: the part itself when nothing of it was written, otherwise what was refused of it
   * @param emptied - whether nothing is left of the step that took the part back
   * @param reason - the server's reason
   */
  private giveBack(link: AttemptLink, piece: HistoryEntry, emptied: boolean, reason: string): void {
    const { attempt } = link;
    const other = attempt.from === "undo" ? this.redoSteps : this.undoSteps;
    const standing = indexIn(other, link.inverse) >= 0;
    // A new step drops the redo steps, the undo's among them: the undo is given back all the same.
    if (!standing && !(attempt.from === "undo" && attempt.records !== this.records)) {
      return;
    }
    if (emptied && standing) {
      removeFrom(other, link.inverse);
      if (link.inverse.type === "grid") {
        // What the undo had settled of the kept cells is kept again, and what it kept again is not.
        const target = `${link.inverse.part}/${link.inverse.layer}`;
        this.keepCovered(target, [...(link.inverse.settled ?? new Map<string, GridCell>()).values()]);
        this.coveredCells.drop(target, [...(link.inverse.covered ?? new Map<string, GridCell>()).keys()]);
      }
    }
    if (attempt.from === "redo" && attempt.records !== this.records) {
      return;
    }
    attempt.given.set(link.leaf, piece);
    const pieces = attempt.leaves.flatMap((leaf) => attempt.given.get(leaf) ?? []);
    const entry: HistoryEntry = pieces.length === 1 ? (pieces[0] as HistoryEntry) : { type: "group", label: attempt.label, items: pieces };
    const stack = attempt.from === "undo" ? this.undoSteps : this.redoSteps;
    if (attempt.placed === null) {
      // Steps recorded since stay above it.
      stack.splice(Math.min(attempt.at, stack.length), 0, entry);
      if (stack.length > UNDO_LIMIT) {
        stack.shift();
      }
    } else {
      const at = stack.indexOf(attempt.placed);
      if (at < 0) {
        // Taken back again meanwhile: what that did stands.
        return;
      }
      stack[at] = entry;
    }
    attempt.placed = entry;
    if (!attempt.told) {
      attempt.told = true;
      const key = reason === "locked" ? (attempt.from === "undo" ? "undoLocked" : "redoLocked") : attempt.from === "undo" ? "undoNoRights" : "redoNoRights";
      this.bridge.toast({ kind: "info", message: liveText(this.bridge, key) });
    }
    this.changed();
  }

  /**
   * Gives an object of an undo or a redo the server refused for now back to the history, see
   * {@link LivePartsModel.giveBack}.
   *
   * @param pending - the refused object operation
   * @param reason - the server's reason
   */
  private giveBackObject(pending: Pending, reason: string): void {
    const step = pending.object?.step ?? null;
    const link = step === null ? undefined : this.attempts.get(step);
    if (step === null || link?.object === undefined || link.leaf.type !== "objects" || link.inverse.type !== "objects" || !REFUSED_FOR_NOW.has(reason)) {
      return;
    }
    this.attempts.delete(step);
    pending.kept = true;
    const at = link.inverse.items.indexOf(step);
    if (at >= 0) {
      link.inverse.items.splice(at, 1);
    }
    link.attempt.givenObjects.add(link.object);
    const emptied = link.inverse.items.length === 0;
    const items = link.leaf.items.filter((item) => link.attempt.givenObjects.has(item));
    this.giveBack(link, emptied || items.length === link.leaf.items.length ? link.leaf : { type: "objects", label: link.leaf.label, items }, emptied, reason);
  }

  /**
   * Records a step of the view's own in the person's history, after every step made so far; the redo steps go, as
   * after any new edit.
   *
   * @param step - the step, already done
   * @returns `false` when this tab only reads and the step was not recorded
   */
  recordStep(step: LiveStep): boolean {
    if (this.refusedReading("")) {
      return false;
    }
    this.record({ type: "view", label: step.label, step });
    this.changed();
    return true;
  }

  /**
   * Lists the edits the server refused over someone else's change, held until the person decides.
   *
   * @remarks
   * A held edit ends when the person keeps it or takes the other value, and on its own when the object comes to hold
   * the person's value anyway. Held edits are kept in the browser's storage, so a reload or a closed tab keeps them.
   *
   * @returns the conflicts, oldest first; the same array until something changes
   */
  conflicts(): readonly ObjectConflict[] {
    if (this.listed !== null && this.listed.version === this.versionValue) {
      return this.listed.conflicts;
    }
    const conflicts = this.holds.map((held): ObjectConflict => {
      const current = this.objectLayers.get(`${held.part}/${held.layer}`)?.confirmed.get(held.object);
      const path: JsonPath = held.field === undefined ? [] : held.element === undefined ? [held.field] : [held.field, { id: held.element.id, key: held.element.key }];
      return {
        id: held.id,
        part: held.part,
        layer: held.layer,
        object: held.object,
        kind: held.kind,
        path,
        mine: held.mine,
        theirs: current === undefined ? undefined : held.kind !== "edited" ? current : theirsAt(current, held),
        by: held.by,
        locked: held.locked === true,
      };
    });
    this.listed = { version: this.versionValue, conflicts };
    return conflicts;
  }

  /**
   * Stores the person's value of a held edit after all: over the other value (`edited`), by creating the object
   * again (`deleted`) or by deleting it (`removed`). It goes to the server as a new edit that names what the person
   * sees now, so a change someone made after the conflict is not written over either; it is one step to undo.
   *
   * @param id - the conflict's id
   * @returns `true` when the edit was sent or nothing was left to do, `false` while this tab only reads, the object
   *   is not loaded to decide against, or there is no such conflict
   */
  keepMine(id: string): boolean {
    return this.keepHeld(id, DECISION_TAG);
  }

  /**
   * Stores the person's value of a held edit, as {@link LivePartsModel.keepMine} does.
   *
   * @param id - the conflict's id
   * @param tag - the stroke tag: the person's decision, or `resend` for an edit sent again on its own because nobody
   *   touched its place
   * @returns as {@link LivePartsModel.keepMine}
   */
  private keepHeld(id: string, tag: string): boolean {
    const held = this.holds.find((each) => each.id === id);
    if (held === undefined || this.reading) {
      return false;
    }
    const objects = this.objects(held.part, held.layer);
    const current = objects.shown.get(held.object) ?? null;
    const stroke = strokeId(tag);
    if (held.kind === "deleted") {
      const object = held.mine;
      if (current !== null) {
        // Someone created it again meanwhile: the conflict turns into one per field the person sees now.
        return false;
      }
      if (typeof object !== "object" || object === null || Array.isArray(object)) {
        this.dropHeld(id);
        return true;
      }
      const step: ObjectStep = { part: held.part, layer: held.layer, id: held.object, before: null, after: object as LiveObject };
      this.dropHeld(id);
      this.record({ type: "objects", label: null, items: [step] });
      this.sendObject(held.part, held.layer, held.object, "create", null, object as LiveObject, null, stroke, step);
      return true;
    }
    if (current === null) {
      if (held.kind === "removed") {
        this.dropHeld(id);
        return true;
      }
      return false;
    }
    if (held.kind === "removed") {
      const step: ObjectStep = { part: held.part, layer: held.layer, id: held.object, before: current, after: null };
      this.dropHeld(id);
      this.record({ type: "objects", label: null, items: [step] });
      this.sendObject(held.part, held.layer, held.object, "delete", current, null, null, stroke, step, [held.object]);
      return true;
    }
    const field = held.field ?? "";
    const value = held.element === undefined ? held.mine : withElement(current[field], held.element.key, held.element.id, held.mine);
    const changes: Record<string, LiveJson> = { [field]: value ?? null };
    const after = mergeChanges(current, changes) as LiveObject;
    const step: ObjectStep = { part: held.part, layer: held.layer, id: held.object, before: current, after };
    this.dropHeld(id);
    this.record({ type: "objects", label: null, items: [step] });
    this.sendObject(held.part, held.layer, held.object, "update", current, after, changes, stroke, step);
    return true;
  }

  /**
   * Drops the person's value of a held edit: the object keeps the other value, or stays deleted, or stays.
   *
   * @param id - the conflict's id
   * @returns `true` when there was such a conflict and this tab may decide it
   */
  takeTheirs(id: string): boolean {
    if (this.reading || !this.holds.some((each) => each.id === id)) {
      return false;
    }
    this.dropHeld(id);
    return true;
  }

  /**
   * Makes this tab read only, or lets it write again: while another tab of the same person writes the document, this
   * one sends no operation, so the person's two tabs never act as two people. Painting, filling, object edits, undo,
   * redo and the decisions of held edits are refused meanwhile, each reported to the refusal listeners as
   * `read-only`.
   *
   * @param reading - whether this tab only reads
   */
  setReading(reading: boolean): void {
    if (this.reading === reading) {
      return;
    }
    this.reading = reading;
    this.changed();
    if (!reading) {
      void this.adopt();
    }
  }

  /**
   * Tells the refusal listeners that this tab only reads, for an edit it refused.
   *
   * @param target - the `part/layer` the edit was for
   * @returns `true` when this tab only reads, so the caller sends nothing
   */
  private refusedReading(target: string): boolean {
    if (!this.reading) {
      return false;
    }
    this.refusedValue = "read-only";
    for (const listener of [...this.refusalListeners]) {
      listener(target, "read-only", { cells: [], object: null, kept: false });
    }
    this.changed();
    return true;
  }

  /**
   * Holds an object edit the server refused because someone changed or deleted the object meanwhile, instead of
   * dropping it.
   *
   * @remarks
   * - An update or a move refused as a `conflict` is split per field against the object as it is now: what nobody
   *   else touched is sent again on its own, naming the object as it is now; every place both changed is held. Where
   *   the object as the model knows it shows no change at all, the model is behind the server: the edit is sent again
   *   at most twice and then held whole, after the object is read again.
   * - An update or a move refused because the object is `gone` is held as `deleted`, with the object as the person
   *   wanted it.
   * - A deletion refused as a `conflict` is held as `removed`.
   * - What a later edit of the person on its way writes as well is left to that one, see
   *   {@link LivePartsModel.leaveToLater}: sent again now, the older value would win.
   * - Undo and redo made on this page leave what someone else changed, so only the fields nobody else touched go out
   *   again; nothing is held but the fields an earlier edit left them.
   * - An edit refused because its layer was `locked` meanwhile is held whole, marked as locked, see
   *   {@link LivePartsModel.holdLocked}: nothing the person placed, moved, changed or deleted is lost to a lock.
   *
   * @param pending - the refused operation
   * @param reason - the server's reason
   * @param stroke - the operation's stroke id
   * @returns `true` when the edit was held or sent again, so it is no refusal to report
   */
  private hold(pending: Pending, reason: string, stroke: string): boolean {
    const edit = pending.object;
    const tag = strokeTagOf(stroke);
    const adopted = pending.adopted === true;
    const leaves = !adopted && (tag === "undo" || tag === "redo");
    if (reason === "locked" && edit !== null && !leaves) {
      return this.holdLocked(pending, edit);
    }
    if (edit === null || (edit.before === null && edit.action !== "create") || (leaves && (reason !== "conflict" || (edit.action !== "update" && edit.action !== "move"))) || (reason !== "conflict" && reason !== "gone" && reason !== "exists")) {
      return false;
    }
    const [part = "", layer = ""] = edit.set.split("/");
    const by = this.changedBy.get(`${edit.set}\n${edit.id}`) ?? null;
    const seen = edit.before ?? edit.after;
    const at = { x: seen?.x ?? 0, y: seen?.y ?? 0 };
    if (edit.action === "delete") {
      if (reason === "gone") {
        return true;
      }
      this.addHeld([{ id: stableHoldId(), part, layer, object: edit.id, kind: "removed", at, by }]);
      return true;
    }
    if (edit.action === "create") {
      if ((tag !== DECISION_TAG && tag !== "resend" && !adopted) || reason !== "exists" || edit.after === null) {
        return false;
      }
      // A deleted object the person brought back, which someone else created again first: their values are held
      // against it field by field (see settleHeld).
      this.addHeld([{ id: stableHoldId(), part, layer, object: edit.id, kind: "deleted", mine: edit.after, at: { x: edit.after.x, y: edit.after.y }, by }]);
      return true;
    }
    if (edit.before === null || reason === "exists") {
      return false;
    }
    const wrote: Readonly<Record<string, LiveJson>> = edit.action === "move" && edit.after !== null ? { x: edit.after.x, y: edit.after.y } : (edit.changes ?? {});
    // An edit that waited out a `busy` answer may be refused after a later one that was on its way already.
    const wanted = Object.fromEntries(Object.entries(wrote).filter(([field]) => pending.outdated?.has(field) !== true));
    this.pending.filter((other) => other.object?.id === edit.id && other.object.set === edit.set && (other.seq ?? 0) < (pending.seq ?? 0)).forEach((other) => (other.outdated = new Set([...(other.outdated ?? []), ...Object.keys(wrote)])));
    if (Object.keys(wanted).length === 0) {
      return true;
    }
    if (reason === "gone") {
      this.addHeld([{ id: stableHoldId(), part, layer, object: edit.id, kind: "deleted", mine: mergeChanges(edit.before, wanted), edited: Object.keys(wanted), at, by }]);
      return true;
    }
    const objects = this.objects(part, layer);
    // What the person sees now: the stored object with their other edits still on their way, without this one.
    this.refreshObject(edit.set, edit.id);
    const current = objects.confirmed.get(edit.id);
    const base = Object.fromEntries(Object.keys(wanted).map((field) => [field, fieldOf(edit.before, field) ?? null]));
    if (current === undefined && leaves && pending.inherits === undefined) {
      return false;
    }
    if (current === undefined) {
      // The object is not loaded to compare with: every field is held, and the held edits want it loaded.
      this.addHeld(Object.keys(wanted).map((field): Held => ({ id: stableHoldId(), part, layer, object: edit.id, kind: "edited", field, mine: fieldOf(wanted, field), at, by })));
      return true;
    }
    const split = splitRefused(base, wanted, current);
    const clashes = leaves ? split.clashes.filter(({ field }) => pending.inherits?.has(field) === true) : split.clashes;
    const left = this.leaveToLater(pending, Object.keys(wanted), (field) => field in split.free || same(fieldOf(current, field), base[field] ?? undefined));
    const free = Object.fromEntries(Object.entries(split.free).filter(([field]) => !left.has(field)));
    if (leaves && clashes.length === 0 && Object.keys(free).length === 0 && left.size === 0) {
      return false;
    }
    pending.partly = clashes.length < split.clashes.length;
    if (clashes.length === 0 && Object.keys(free).length > 0 && edit.resent >= 2) {
      // The server sees a change this model never saw: the object is read again, and the edit waits for the person.
      for (const key of [`${bucketOf(current.x)},${bucketOf(current.y)}`]) {
        this.reloadBucket(objects, key);
      }
      this.queueRead();
      this.addHeld(Object.keys(free).map((field): Held => ({ id: stableHoldId(), part, layer, object: edit.id, kind: "edited", field, mine: fieldOf(wanted, field), at, by })));
      return true;
    }
    if (clashes.length > 0) {
      this.addHeld(clashes.map((clash): Held => ({ id: stableHoldId(), part, layer, object: edit.id, kind: "edited", field: clash.field, ...(clash.element === undefined ? {} : { element: clash.element }), ...(clash.mine === undefined ? {} : { mine: clash.mine }), at, by })));
    }
    if (Object.keys(free).length > 0) {
      // The server holds these fields as they are stored, also where a later deletion and its undo show them already.
      const stored = Object.fromEntries(Object.keys(free).map((field) => [field, fieldOf(current, field) ?? null]));
      const shown = mergeChanges(objects.shown.get(edit.id) ?? current, stored) as LiveObject;
      const after = mergeChanges(shown, free) as LiveObject;
      this.sendObject(part, layer, edit.id, "update", shown, after, free, strokeId("resend"), edit.step, [], clashes.length === 0 ? edit.resent + 1 : 0);
    }
    return true;
  }

  /**
   * Holds an object edit the server refused because its layer was locked meanwhile, as the person made it: a creation
   * as `deleted` with the whole object, an update or a move as `edited` per field it wrote, a deletion as `removed`.
   * Each is marked as locked. A field a later edit of the person on its way writes as well is left to that one.
   *
   * @param pending - the refused operation
   * @param edit - its object edit
   * @returns `true` when something was held or nothing was left to hold, `false` for an edit with nothing to keep
   */
  private holdLocked(pending: Pending, edit: NonNullable<Pending["object"]>): boolean {
    const [part = "", layer = ""] = edit.set.split("/");
    const seen = edit.after ?? edit.before;
    const at = { x: seen?.x ?? 0, y: seen?.y ?? 0 };
    const base = { id: stableHoldId(), part, layer, object: edit.id, at, by: null, locked: true } as const;
    if (edit.action === "create") {
      if (edit.after === null) {
        return false;
      }
      this.addHeld([{ ...base, kind: "deleted", mine: edit.after }]);
      return true;
    }
    if (edit.before === null) {
      return false;
    }
    if (edit.action === "delete") {
      this.addHeld([{ ...base, kind: "removed" }]);
      return true;
    }
    const wrote: Readonly<Record<string, LiveJson>> = edit.action === "move" && edit.after !== null ? { x: edit.after.x, y: edit.after.y } : (edit.changes ?? {});
    const later = this.pending.filter((other) => other !== pending && (other.seq ?? 0) > (pending.seq ?? 0) && other.object?.id === edit.id && other.object.set === edit.set);
    const writtenLater = (field: string): boolean => later.some((other) => other.object !== null && (other.object.action === "move" ? field === "x" || field === "y" : Object.hasOwn(other.object.changes ?? {}, field)));
    const fields = Object.keys(wrote).filter((field) => pending.outdated?.has(field) !== true && !writtenLater(field));
    const before = edit.before;
    this.addHeld(fields.map((field, index): Held => ({ ...base, id: index === 0 ? base.id : stableHoldId(), kind: "edited", field, mine: fieldOf(wrote, field), seen: before })));
    return true;
  }

  /**
   * Leaves the fields of a refused edit to the person's later edits on their way that write them too. The next one
   * then starts from what the refused edit started from for a field nobody else touched, as that never landed: when it
   * is refused in turn, only what someone else changed counts as a conflict.
   *
   * @param refused - the refused edit, already taken out of the pending ones
   * @param fields - the fields it wrote
   * @param untouched - whether nobody else touched a field, or not all of it
   * @returns the fields a later edit writes
   */
  private leaveToLater(refused: Pending, fields: readonly string[], untouched: (field: string) => boolean): ReadonlySet<string> {
    const later = this.pending.filter((other) => (other.seq ?? 0) > (refused.seq ?? 0) && other.object?.id === refused.object?.id && other.object?.set === refused.object?.set);
    const left = new Set<string>();
    for (const field of fields) {
      const heir = later.find(({ object }) => (object?.action === "move" ? field === "x" || field === "y" : Object.hasOwn(object?.changes ?? {}, field)));
      if (heir?.object == null || heir.object.before === null) {
        continue;
      }
      left.add(field);
      if (untouched(field)) {
        heir.inherits = new Set([...(heir.inherits ?? []), field]);
        heir.object = { ...heir.object, before: mergeChanges(heir.object.before, { [field]: fieldOf(refused.object?.before, field) ?? null }) as LiveObject };
      }
    }
    return left;
  }

  /**
   * Holds an object edit whose answer was lost for good, so it may or may not be stored: the edit's values are held
   * against the object, and the held edits end on their own once a read shows the object holding them (see
   * {@link LivePartsModel.settleHeld}). Undo and redo are not held: they go again under their id.
   *
   * @param pending - the operation
   * @param stroke - its stroke id
   */
  private holdUnknown(pending: Pending, stroke: string): void {
    this.addHeld(this.unknownHolds(pending, stroke));
  }

  /**
   * Returns the held edits for an object edit whose fate is unknown, each with what the person started from, so a
   * read that shows nobody else touched the place sends it again on its own (see {@link LivePartsModel.settleHeld}).
   *
   * @param pending - the operation
   * @param stroke - its stroke id
   * @returns the held edits; none for undo, redo and grid operations
   */
  private unknownHolds(pending: Pending, stroke: string): Held[] {
    const edit = pending.object;
    const tag = strokeTagOf(stroke);
    if (edit === null || tag === "undo" || tag === "redo") {
      return [];
    }
    const [part = "", layer = ""] = edit.set.split("/");
    const seen = edit.before ?? edit.after;
    const at = { x: seen?.x ?? 0, y: seen?.y ?? 0 };
    const by = this.changedBy.get(`${edit.set}\n${edit.id}`) ?? null;
    if (edit.action === "delete") {
      return [{ id: stableHoldId(), part, layer, object: edit.id, kind: "removed", at, by, ...(edit.before === null ? {} : { base: edit.before }) }];
    }
    if (edit.action === "create" || edit.after === null) {
      return edit.after === null ? [] : [{ id: stableHoldId(), part, layer, object: edit.id, kind: "deleted", mine: edit.after, at, by, base: null }];
    }
    const wanted: Readonly<Record<string, LiveJson>> = edit.action === "move" ? { x: edit.after.x, y: edit.after.y } : (edit.changes ?? {});
    return Object.keys(wanted).map((field): Held => ({
      id: stableHoldId(), part, layer, object: edit.id, kind: "edited", field, at, by,
      ...(fieldOf(wanted, field) === undefined ? {} : { mine: fieldOf(wanted, field) }),
      base: fieldOf(edit.before, field) ?? null,
    }));
  }

  /**
   * Notes an object edit in the storage for the next page: an undo, a redo and every edit of an object one of them is
   * on its way for in the outbox, to go again under their ids in order ({@link Pending.byId}), others as in flight.
   *
   * @param pending - the operation, already among the pending ones
   */
  private noteObject(pending: Pending): void {
    const tag = strokeTagOf(strokeOf(pending.data ?? null));
    // The person edits an object whose deletion a page gone left open: it is asked about, no longer made on its own.
    const asks = (held: Held): boolean => held.kind === "removed" && held.base !== undefined && held.object === pending.object?.id && `${held.part}/${held.layer}` === pending.object.set;
    if (tag !== "resend" && tag !== DECISION_TAG && this.holds.some(asks)) {
      this.holds = this.holds.map((held) => (asks(held) ? (Object.fromEntries(Object.entries(held).filter(([name]) => name !== "base")) as unknown as Held) : held));
      this.heldChanged();
    }
    const chain = this.pending.filter((other) => other !== pending && other.object !== null && other.object.id === pending.object?.id && other.object.set === pending.object.set);
    if (pending.byId !== true && tag !== "undo" && tag !== "redo" && !chain.some((other) => other.byId === true)) {
      this.noteInflight(pending);
      return;
    }
    for (const each of [...chain.filter((other) => other.byId !== true), pending]) {
      each.byId = true;
      this.noteOutbox(each);
      if (each.outbox !== undefined) {
        this.settleInflight(each);
      }
    }
  }

  /**
   * Notes an object edit as in flight in the storage, so a page that goes away before its answer leaves it to the next.
   *
   * @param pending - the operation
   */
  private noteInflight(pending: Pending): void {
    const holds = this.unknownHolds(pending, strokeOf(pending.data ?? null));
    if (holds.length === 0 || this.inflightKey === null) {
      return;
    }
    const key = stableHoldId();
    pending.inflight = key;
    this.writeInflight({ ...this.readInflight(), [key]: holds });
  }

  /**
   * Forgets an object edit in flight once it is answered.
   *
   * @param pending - the operation
   */
  private settleInflight(pending: Pending): void {
    const key = pending.inflight;
    if (key === undefined) {
      return;
    }
    pending.inflight = undefined;
    this.writeInflight(Object.fromEntries(Object.entries(this.readInflight()).filter(([entry]) => entry !== key)));
  }

  /**
   * Reads the edits in flight from the storage.
   *
   * @returns the held edits each would become, by entry
   */
  private readInflight(): Record<string, Held[]> {
    try {
      const text = this.inflightKey === null ? null : (this.bridge.storage?.()?.getItem(this.inflightKey) ?? null);
      const parsed: unknown = text === null ? {} : JSON.parse(text);
      if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
        return {};
      }
      return Object.fromEntries(Object.entries(parsed as Record<string, unknown>).map(([key, list]) => [key, Array.isArray(list) ? list.filter(isHeld) : []]));
    } catch {
      return {};
    }
  }

  /**
   * Writes the edits in flight to the storage; a failed write leaves them to this page.
   *
   * @param inflight - the entries
   */
  private writeInflight(inflight: Readonly<Record<string, Held[]>>): void {
    // A full storage only loses the hand-over to a next page; this page still settles its edits.
    this.writeEdits(this.inflightKey, Object.keys(inflight).length === 0 ? null : inflight);
  }

  /**
   * Writes object edits to the storage, also into the room of waiting undos where it is full.
   *
   * @param key - the storage key, or `null` without a signed-in person
   * @param edits - the edits, or `null` for none, which removes the entry
   */
  private writeEdits(key: string | null, edits: object | null): void {
    if (key === null) {
      return;
    }
    this.writeFirst(() => {
      try {
        const storage = this.bridge.storage?.() ?? null;
        if (edits === null) {
          storage?.removeItem(key);
        } else {
          storage?.setItem(key, JSON.stringify(edits));
        }
        return true;
      } catch {
        return false;
      }
    });
  }


  /**
   * Adds held edits, replacing an older one at the same place of the same object, and stores the list.
   *
   * @param added - the held edits
   */
  private addHeld(added: readonly Held[]): void {
    if (added.length === 0) {
      return;
    }
    const placeOf = (held: Held): string => JSON.stringify([held.part, held.layer, held.object, held.kind === "edited" ? held.field : "", held.element?.id ?? null]);
    // Two edits of one deleted object held one after the other are one version of it: the later fields go over the
    // earlier, and nothing the person changed in either is lost.
    const joined = added.map((held): Held => {
      const earlier = this.holds.find((other) => other.kind === "deleted" && placeOf(other) === placeOf(held));
      const before = earlier?.mine;
      const after = held.mine;
      if (held.kind !== "deleted" || earlier === undefined || earlier.edited === undefined || held.edited === undefined
        || typeof before !== "object" || before === null || Array.isArray(before) || typeof after !== "object" || after === null || Array.isArray(after)) {
        return held;
      }
      const later = after as Readonly<Record<string, LiveJson>>;
      const fields = held.edited;
      return { ...held, mine: mergeChanges(before as Readonly<Record<string, LiveJson>>, Object.fromEntries(fields.map((field) => [field, later[field] ?? null]))), edited: [...new Set([...earlier.edited, ...fields])] };
    });
    const places = new Set(joined.map(placeOf));
    this.holds = [...this.holds.filter((held) => !places.has(placeOf(held))), ...joined];
    this.heldChanged();
  }

  /**
   * Ends the held edits of fields of an object the person sets anew.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @param object - the object's id
   * @param before - the object before the edit
   * @param changes - the fields the edit sets; in a field of named elements, only an element it changes counts
   */
  private supersedeHeld(part: string, layer: string, object: string, before: Readonly<Record<string, LiveJson>>, changes: Readonly<Record<string, LiveJson>>): void {
    const sets = (held: Held): boolean => {
      const field = held.field ?? "";
      if (!Object.hasOwn(changes, field)) {
        return false;
      }
      return held.element === undefined || !same(elementOf(before[field], held.element.key, held.element.id), elementOf(changes[field] ?? undefined, held.element.key, held.element.id));
    };
    const kept = this.holds.filter((held) => held.kind !== "edited" || held.part !== part || held.layer !== layer || held.object !== object || !sets(held));
    if (kept.length !== this.holds.length) {
      this.holds = kept;
      this.heldChanged();
    }
  }

  /**
   * Drops a held edit and stores the list.
   *
   * @param id - the conflict's id
   */
  private dropHeld(id: string): void {
    this.holds = this.holds.filter((held) => held.id !== id);
    this.heldChanged();
  }

  /**
   * Ends the held edits the object settled on its own: one whose place now holds the person's value, and a `removed`
   * one whose object is gone. A field change held for a lock whose object is gone becomes a `deleted` one with the
   * object as the person wanted it. Runs after the objects of a layer changed.
   *
   * @param set - the layer's `part/layer`
   * @param ids - the objects that changed
   */
  private settleHeld(set: string, ids: Iterable<string>): void {
    if (this.holds.length === 0) {
      return;
    }
    const objects = this.objectLayers.get(set);
    if (objects === undefined) {
      return;
    }
    const touched = new Set(ids);
    // An object someone created again under the id of one whose deletion held the person's edit: the edit is held
    // against it field by field, as against any other change.
    const reviving = (held: Held): boolean => held.kind === "deleted" && `${held.part}/${held.layer}` === set && touched.has(held.object) && objects.confirmed.has(held.object);
    if (this.holds.some(reviving)) {
      // In order: a revived field replaces an older held edit of that field, and gives way to a later one.
      const next: Held[] = [];
      for (const held of this.holds) {
        const current = reviving(held) ? objects.confirmed.get(held.object) : undefined;
        const mine = held.mine;
        if (current === undefined) {
          next.push(held);
          continue;
        }
        if (typeof mine !== "object" || mine === null || Array.isArray(mine)) {
          continue;
        }
        const wanted = mine as Readonly<Record<string, LiveJson>>;
        const fields = held.edited ?? [...new Set([...Object.keys(wanted), ...Object.keys(current)])];
        for (const field of fields.filter((each) => !same(fieldOf(wanted, each), fieldOf(current, each)))) {
          const older = next.findIndex((other) => other.kind === "edited" && other.object === held.object && other.part === held.part && other.layer === held.layer && other.field === field && other.element === undefined);
          if (older >= 0 && held.edited === undefined) {
            // A whole object held back does not say which fields the person changed; a value the person is already
            // asked about at that field stays.
            continue;
          }
          if (older >= 0) {
            next.splice(older, 1);
          }
          next.push({ id: stableHoldId(), part: held.part, layer: held.layer, object: held.object, kind: "edited", field, ...(fieldOf(wanted, field) === undefined ? {} : { mine: fieldOf(wanted, field) }), at: held.at, by: held.by });
        }
      }
      this.holds = next;
      this.heldChanged();
    }
    // A field change held for a lock whose object someone deleted meanwhile: as when the server refuses a change of a
    // gone object, it becomes the deleted object as the person wanted it, which they can bring back.
    const gone = (held: Held): boolean => {
      if (held.kind !== "edited" || held.seen === undefined || held.field === undefined || `${held.part}/${held.layer}` !== set || !touched.has(held.object) || objects.confirmed.has(held.object)) {
        return false;
      }
      const bucket = `${bucketOf(held.at.x)},${bucketOf(held.at.y)}`;
      return objects.loaded.has(bucket) && !objects.loading.has(bucket);
    };
    if (this.holds.some(gone)) {
      const next: Held[] = [];
      const merged = new Map<string, Held>();
      for (const held of this.holds) {
        if (!gone(held) || held.seen === undefined || held.field === undefined) {
          next.push(held);
          continue;
        }
        const earlier = merged.get(held.object);
        const mine = mergeChanges((earlier?.mine ?? held.seen) as LiveObject, { [held.field]: held.mine ?? null }) as LiveObject;
        const edited = [...(earlier?.edited ?? []), held.field];
        const by = this.changedBy.get(`${set}\n${held.object}`) ?? held.by;
        const deleted: Held = { id: earlier?.id ?? stableHoldId(), part: held.part, layer: held.layer, object: held.object, kind: "deleted", mine, edited, at: held.at, by, locked: true };
        if (earlier === undefined) {
          next.push(deleted);
        } else {
          next[next.indexOf(earlier)] = deleted;
        }
        merged.set(held.object, deleted);
      }
      this.holds = next;
      this.heldChanged();
    }
    // An edit of unknown fate whose place still holds what the person started from: nobody else touched it, so it
    // goes out again as the person made it.
    const untouched = this.holds.filter((held) => {
      if (held.base === undefined || `${held.part}/${held.layer}` !== set || !touched.has(held.object)) {
        return false;
      }
      const current = objects.confirmed.get(held.object);
      const bucket = `${bucketOf(held.at.x)},${bucketOf(held.at.y)}`;
      const loaded = objects.loaded.has(bucket) && !objects.loading.has(bucket);
      // A creation is never made again on its own: someone may have deleted what it created.
      if (held.kind === "deleted" || !loaded) {
        return false;
      }
      if (held.kind === "removed") {
        return current !== undefined && same(current, held.base ?? undefined);
      }
      return current !== undefined && same(theirsAt(current, held), held.base ?? undefined);
    });
    if (untouched.length > 0 && !this.reading) {
      queueMicrotask(() => {
        for (const held of untouched) {
          if (!this.closed && this.holds.includes(held)) {
            this.keepHeld(held.id, "resend");
          }
        }
      });
    }
    const kept = this.holds.filter((held) => {
      if (`${held.part}/${held.layer}` !== set || !touched.has(held.object)) {
        return true;
      }
      const current = objects.confirmed.get(held.object);
      const bucket = current === undefined ? `${bucketOf(held.at.x)},${bucketOf(held.at.y)}` : null;
      if (held.kind === "removed") {
        return !(current === undefined && bucket !== null && objects.loaded.has(bucket) && !objects.loading.has(bucket));
      }
      return current === undefined || !same(theirsAt(current, held), held.mine);
    });
    if (kept.length !== this.holds.length) {
      this.holds = kept;
      this.heldChanged();
    }
  }

  /**
   * Stores the held edits, wants their objects loaded, and tells the listeners.
   */
  private heldChanged(): void {
    this.writeHeld();
    this.wantHeld();
    this.changed();
  }

  /**
   * Reads the held edits from the browser's storage.
   *
   * @returns the held edits; none when there are none or the storage is unavailable or holds something else
   */
  private readHeld(): Held[] {
    if (this.heldKey === null) {
      return [];
    }
    try {
      const text = this.bridge.storage?.()?.getItem(this.heldKey) ?? null;
      const parsed: unknown = text === null ? [] : JSON.parse(text);
      return Array.isArray(parsed) ? parsed.filter(isHeld) : [];
    } catch {
      return [];
    }
  }

  /**
   * Writes the held edits to the browser's storage; a failed write leaves them for this page only.
   */
  private writeHeld(): void {
    // A full storage keeps the held edits in this page; they are shown and can be decided all the same.
    this.writeEdits(this.heldKey, this.holds.length === 0 ? null : this.holds);
  }

  /**
   * Wants the objects of held edits loaded, so their conflicts can show the other value, and lets go of layers with
   * none left.
   */
  private wantHeld(): void {
    const regions = new Map<string, GridRegion>();
    for (const held of this.holds) {
      const key = `${held.part}/${held.layer}`;
      const region = regions.get(key);
      regions.set(key, region === undefined ? { x: held.at.x, y: held.at.y, width: 1, height: 1 } : union(region, { x: held.at.x, y: held.at.y, width: 1, height: 1 }));
    }
    for (const key of this.heldLayers) {
      if (!regions.has(key)) {
        const [part = "", layer = ""] = key.split("/");
        this.releaseObjects(this.heldHolder, part, layer);
      }
    }
    for (const [key, region] of regions) {
      const [part = "", layer = ""] = key.split("/");
      this.wantObjects(this.heldHolder, part, layer, region);
    }
    this.heldLayers = new Set(regions.keys());
  }

  /**
   * Listens for values of this person that another person's decision replaced.
   *
   * @param listener - called once per replaced place, with the way to put the person's value back
   * @returns a function that stops listening
   */
  onReplaced(listener: (replaced: ObjectReplaced) => void): () => void {
    this.replacedListeners.add(listener);
    return () => {
      this.replacedListeners.delete(listener);
    };
  }

  /**
   * Remembers what an acknowledged object edit of this person stored, field by field.
   *
   * @param pending - the edit
   * @param stored - the object as the server stored it, `null` or absent for a deletion
   */
  private rememberSaved(pending: Pending, stored: LiveJson | undefined): void {
    const edit = pending.object;
    if (edit === null) {
      return;
    }
    const prefix = `${edit.set}\n${edit.id}\n`;
    if (typeof stored !== "object" || stored === null || Array.isArray(stored)) {
      for (const key of [...this.saved.keys()].filter((key) => key.startsWith(prefix))) {
        this.saved.delete(key);
      }
      return;
    }
    const object = stored as Readonly<Record<string, LiveJson>>;
    const fields = edit.action === "create" ? Object.keys(object) : edit.action === "move" ? ["x", "y"] : Object.keys(edit.changes ?? {});
    for (const field of fields) {
      const value = fieldOf(object, field);
      if (value === undefined) {
        this.saved.delete(prefix + field);
      } else {
        this.saved.set(prefix + field, value);
      }
    }
  }

  /**
   * Tells the listeners when another person's operation is a decision that replaced a value this person saved, and
   * forgets the person's saved values the operation changed.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @param id - the object's id
   * @param data - the operation's payload, with the object as stored
   * @param op - the operation
   */
  private noticeReplaced(part: string, layer: string, id: string, data: Readonly<Record<string, LiveJson>>, op: LiveOp): void {
    const set = `${part}/${layer}`;
    const prefix = `${set}\n${id}\n`;
    const before = this.objectLayers.get(set)?.confirmed.get(id);
    const object = data.object;
    const after = typeof object === "object" && object !== null && !Array.isArray(object) ? (object as Readonly<Record<string, LiveJson>>) : null;
    const decided = strokeTagOf(typeof data.stroke === "string" ? data.stroke : "") === DECISION_TAG;
    const replaced: ObjectReplaced[] = [];
    for (const [key, mine] of [...this.saved]) {
      if (!key.startsWith(prefix)) {
        continue;
      }
      const field = key.slice(prefix.length);
      const now = after === null ? undefined : fieldOf(after, field);
      if (same(now, mine)) {
        continue;
      }
      // The place is someone else's now, whatever happens next.
      this.saved.delete(key);
      if (!decided || before === undefined || !same(fieldOf(before, field), mine)) {
        continue;
      }
      const elementKey = elementKeyOf([mine, now]);
      const places: { readonly path: JsonPath; readonly mine: LiveJson | undefined; readonly theirs: LiveJson | undefined; readonly element?: { readonly key: string; readonly id: string | number } }[] = [];
      if (elementKey === null) {
        places.push({ path: [field], mine, theirs: now });
      } else {
        const names = new Set<string | number>();
        for (const side of [mine, now]) {
          for (const element of Array.isArray(side) ? side : []) {
            names.add((element as Readonly<Record<string, LiveJson>>)[elementKey] as string | number);
          }
        }
        for (const name of names) {
          const mineElement = elementOf(mine, elementKey, name);
          const theirElement = elementOf(now, elementKey, name);
          if (!same(mineElement, theirElement)) {
            places.push({ path: [field, { id: name, key: elementKey }], mine: mineElement, theirs: theirElement, element: { key: elementKey, id: name } });
          }
        }
      }
      for (const place of places) {
        replaced.push({
          part, layer, object: id, path: place.path, mine: place.mine, theirs: place.theirs, by: op.by,
          undo: () => this.putBack(part, layer, id, field, place.element, place.mine, place.theirs),
        });
      }
    }
    for (const each of replaced) {
      for (const listener of [...this.replacedListeners]) {
        listener(each);
      }
    }
  }

  /**
   * Puts a value of this person back over a decision that replaced it, as a new edit that names what the person sees
   * now; a third change meanwhile makes the server refuse it, and it is held.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @param id - the object's id
   * @param field - the field
   * @param element - the named element of the field, or `undefined` for the whole field
   * @param mine - the value to put back, `undefined` to remove it
   * @param decided - the value the decision stored there: the edit names it as what it replaces, so a change made
   *   after the decision is never written over, even one already on screen
   * @returns `true` when sent or nothing was left to do, `false` while this tab only reads or the object is not loaded
   */
  private putBack(part: string, layer: string, id: string, field: string, element: { readonly key: string; readonly id: string | number } | undefined, mine: LiveJson | undefined, decided: LiveJson | undefined): boolean {
    if (this.reading) {
      this.refusedReading(`${part}/${layer}`);
      return false;
    }
    const current = this.objects(part, layer).shown.get(id) ?? null;
    if (current === null) {
      return false;
    }
    const value = element === undefined ? mine : withElement(current[field], element.key, element.id, mine);
    if (same(fieldOf(current, field), value)) {
      return true;
    }
    const changes: Record<string, LiveJson> = { [field]: value ?? null };
    const after = mergeChanges(current, changes) as LiveObject;
    const step: ObjectStep = { part, layer, id, before: current, after };
    // What the undo replaces is the decision's value, not whatever stands now.
    const replacing = element === undefined ? decided : withElement(current[field], element.key, element.id, decided);
    const seen = mergeChanges(current, { [field]: replacing ?? null }) as LiveObject;
    this.record({ type: "objects", label: null, items: [step] });
    this.sendObject(part, layer, id, "update", seen, after, changes, strokeId("restore"), step);
    return true;
  }

  /**
   * Closes the live stream and drops every timer; the model is unusable afterwards.
   */
  close(): void {
    if (this.closed) {
      return;
    }
    this.closed = true;
    this.held.length = 0;
    this.stopStatus?.();
    this.stopStorage?.();
    this.adoptLater?.();
    this.adoptLater = null;
    // The operations not yet answered stay in the storage: a next page of the person sends them.
    this.outbox?.close();
    this.stream?.close();
    this.stream = null;
    for (const gathered of this.notices.values()) {
      gathered.cancel();
    }
    this.notices.clear();
  }

  /**
   * Takes a step back, whatever it is: several steps that go together each on its own, an undo or a redo that was not
   * sent yet by not sending it, and any other by writing its values back. The covered cells the step left to decide
   * go with it, and those it settled are kept again.
   *
   * @param entry - the step
   * @param skippedKey - the text that names skipped cells
   * @param tag - the stroke tag of what is written, `undo` or `redo`
   * @returns the step that takes it back in turn, or `null` when nothing was done
   */
  private takeBack(entry: HistoryEntry, skippedKey: string, tag: string): HistoryEntry | null {
    if (entry.type === "group") {
      const items = entry.items.flatMap((item) => this.takeBack(item, skippedKey, tag) ?? []);
      return items.length === 0 ? null : { type: "group", label: entry.label, items };
    }
    if (entry.type !== "grid") {
      return this.revert(entry, skippedKey, tag);
    }
    const target = `${entry.part}/${entry.layer}`;
    let inverse: HistoryEntry | null;
    if (entry.deferred !== undefined && !entry.deferred.cancelled) {
      // It was not sent yet: not sending it is enough, and the step before it stands again as it was.
      this.cancelRevert(entry.deferred);
      inverse = entry.deferred.entry;
      this.coveredCells.drop(target, entry.deferred.entry.settled?.keys() ?? []);
    } else {
      inverse = this.revert(entry, skippedKey, tag);
      if (inverse?.type === "grid" && this.attempt !== null) {
        this.attempts.set(inverse, { attempt: this.attempt, leaf: entry, inverse });
      }
    }
    const held = this.coveredCells.of(target);
    const dropped = this.coveredCells.drop(target, [...(entry.covered ?? [])].flatMap(([key, cell]) => (held.get(key)?.cell[2] === cell[2] ? [key] : [])));
    const again = [...(entry.settled ?? []).values()];
    if (dropped.length + again.length === 0) {
      return inverse;
    }
    const back: HistoryEntry & { readonly type: "grid" } = inverse?.type === "grid" ? inverse : { type: "grid" as const, label: entry.label, part: entry.part, layer: entry.layer, stroke: strokeId(tag), cells: new Map() };
    // What the step had covered itself is offered again: the latest of the strokes still standing there counts.
    const beneath = new Map<string, GridCell>(this.undoSteps.flatMap((step) => stepsOf(step)).flatMap((step) => (`${step.part}/${step.layer}` === target ? [...(step.covered ?? [])] : [])));
    this.keepCovered(target, dropped.flatMap(([x, y]) => {
      const cell = beneath.get(`${String(x)},${String(y)}`);
      return cell === undefined ? [] : [cell];
    }));
    this.keepCovered(target, again);
    back.settled = new Map([...(back.settled ?? []), ...cellsByKey(dropped)]);
    back.covered = new Map([...(back.covered ?? []), ...cellsByKey(again.filter(([x, y]) => !back.cells.has(`${String(x)},${String(y)}`)))]);
    return back;
  }

  /**
   * Writes a step's values back where its own values still stand, and returns the step that undoes that.
   *
   * @param entry - the step, none of several that go together
   * @param skippedKey - the text that names skipped cells
   * @param tag - the stroke tag of what is written, `undo` or `redo`
   * @returns the inverse of what was written back, or `null` when nothing was
   */
  private revert(entry: HistoryEntry, skippedKey: string, tag: string): HistoryEntry | null {
    if (entry.type === "view") {
      const inverse = entry.step.revert();
      return inverse === null ? null : { type: "view", label: inverse.label, step: inverse };
    }
    if (entry.type === "group") {
      return null;
    }
    if (entry.type === "grid") {
      const waitingFor = [...this.strokeStates.values()].find((state) => state.entry === entry) ?? null;
      return waitingFor === null && this.reverts.length === 0 ? this.revertGrid(entry, skippedKey, tag) : this.deferRevert(entry, waitingFor, skippedKey, tag);
    }
    return this.revertObjects(entry, tag);
  }

  /**
   * Takes back a grid step later: while its slices are still on their way, or while an earlier undo or redo waits.
   * What it takes back shows at once; it is sent once every slice of the step is answered and every earlier waiting
   * undo or redo went, when the acknowledgments said what the server held before each cell, so it puts back a value
   * someone else painted meanwhile rather than the one this person saw. Until then the outbox keeps it for a next page.
   *
   * @param entry - the step
   * @param state - the step's stroke while still open, or `null`
   * @param skippedKey - the text that names skipped cells
   * @param tag - the stroke tag of what is written, `undo` or `redo`
   * @param adopted - its stroke id from the page gone that left it, so a cell not loaded here counts as holding the
   *   step's value; absent for one made here
   * @returns the inverse, filled in once sent; `null` when nothing would be taken back
   */
  private deferRevert(entry: HistoryEntry & { readonly type: "grid" }, state: StrokeState | null, skippedKey: string, tag: string, adopted?: string): HistoryEntry | null {
    const provisional: GridCell[] = [];
    const id = adopted ?? strokeId(tag);
    const inverse: HistoryEntry & { type: "grid" } = { type: "grid", label: entry.label, part: entry.part, layer: entry.layer, stroke: id, cells: new Map() };
    for (const [key, cell] of entry.cells) {
      const now = this.knownCell(entry.part, entry.layer, cell.x, cell.y) ?? (adopted === undefined ? null : cell.after);
      if (cell.before !== null && now === cell.after) {
        provisional.push([cell.x, cell.y, cell.before]);
        inverse.cells.set(key, { x: cell.x, y: cell.y, before: cell.after, after: cell.before });
      }
    }
    if (provisional.length === 0) {
      // Nothing of it stands: it is said at once, and nothing is sent.
      return this.revertGrid(entry, skippedKey, tag, undefined, adopted !== undefined);
    }
    const target = `${entry.part}/${entry.layer}`;
    // Its place in the order is the one it was pressed in: what is painted from now on goes after it.
    this.sequence += 1;
    const seq = this.sequence;
    const shown: Pending = { target, writes: gridWrites("grid.set", { cells: provisional.flat() }) ?? new Map<string, ChunkWrites>(), object: null, seq };
    this.pending.push(shown);
    this.refreshChunks(target, [...shown.writes.keys()]);
    const deferred: DeferredRevert = {
      entry,
      inverse,
      shown,
      id,
      stroke: entry.stroke,
      state,
      noted: new Map(),
      corrected: [],
      cancelled: false,
      ready: state === null,
      run: () => {
        inverse.deferred = undefined;
        if (this.revertGrid(entry, skippedKey, tag, inverse, adopted !== undefined, seq) === null) {
          inverse.cells.clear();
        }
        this.changed();
      },
    };
    // A cell an open stroke seemed not to change counts too: the server may still name another value before it.
    const changes = state !== null || [...inverse.cells.values()].some((cell) => cell.before !== cell.after);
    inverse.deferred = deferred;
    this.reverts.push(deferred);
    this.noteRevert(deferred);
    state?.settled.push(() => {
      deferred.ready = true;
      this.runReverts();
    });
    return changes ? inverse : null;
  }

  /**
   * Sends the waiting undos and redos that may go, in the order they were pressed, and then what was painted after
   * them: each one computes what it takes back from what shows without anything made later, be it a later undo or a
   * later stroke, which may have given a cell the very value the undo takes back.
   */
  private runReverts(): void {
    while (!this.closed && this.reverts[0]?.ready === true) {
      const next = this.reverts.shift() as DeferredRevert;
      this.pending.splice(this.pending.indexOf(next.shown), 1);
      const later = (pending: Pending): boolean => (pending.seq ?? Infinity) > (next.shown.seq ?? 0);
      const after = this.pending.filter(later);
      this.pending.splice(0, this.pending.length, ...this.pending.filter((pending) => !later(pending)));
      const target = `${next.entry.part}/${next.entry.layer}`;
      // The step may have lost cells it showed, such as those the server left as someone else painted them.
      const chunks = [...new Set([...next.shown.writes.keys(), ...[...next.entry.cells.values()].map((cell) => `${String(chunkOf(cell.x))},${String(chunkOf(cell.y))}`)])];
      this.refreshChunks(target, chunks);
      next.run();
      this.forgetRevert(next);
      this.pending.push(...after);
      this.refreshChunks(target, chunks);
    }
    this.releaseHeld();
  }

  /**
   * Takes back an undo or a redo that waits, before it was sent, as the opposite key does: what it showed goes, and the
   * step stands again.
   *
   * @param deferred - the waiting undo or redo
   */
  private cancelRevert(deferred: DeferredRevert): void {
    deferred.cancelled = true;
    deferred.ready = true;
    this.forgetRevert(deferred);
    const after = this.pending.slice(this.pending.indexOf(deferred.shown) + 1);
    this.dropShown(deferred.shown);
    const index = this.reverts.indexOf(deferred);
    if (index >= 0) {
      this.reverts.splice(index, 1);
    }
    this.uncover(deferred, after);
    this.runReverts();
  }

  /**
   * Corrects what stood before the strokes painted over a waiting undo or redo that was taken back: they found what it
   * showed, and their undo puts back what stands without it.
   *
   * @param deferred - the undo or redo taken back
   * @param after - the operations made after it, in order
   */
  private uncover(deferred: DeferredRevert, after: readonly Pending[]): void {
    const over = new Map<string, Pending>();
    for (const pending of after.filter(({ target }) => target === deferred.shown.target)) {
      pending.over = pending.over?.filter(({ cells }) => cells !== deferred.entry.cells);
      cellsOfWrites(pending.writes).filter(({ key }) => !over.has(key)).forEach(({ key }) => over.set(key, pending));
    }
    const corrected = new Map<StrokeState, Map<string, GridCell>>();
    for (const { key, x, y, value } of cellsOfWrites(deferred.shown.writes)) {
      const cell = deferred.entry.cells.get(key);
      const state = this.strokeStates.get(strokeOf(over.get(key)?.data ?? null));
      const step = state?.entry?.cells.get(key);
      if (cell !== undefined && state !== undefined && step?.before === value && !state.based.has(key)) {
        state.entry?.cells.set(key, { ...step, before: cell.after });
        corrected.set(state, (corrected.get(state) ?? new Map<string, GridCell>()).set(key, [x, y, cell.after]));
      }
    }
    for (const [{ entry }, cells] of corrected) {
      const undo = this.reverts.find((each) => each.entry === entry);
      if (undo === undefined || entry === null) {
        continue;
      }
      const left = cellsOfWrites(undo.shown.writes).flatMap(({ key, x, y, value }) => cells.get(key) ?? [x, y, value]);
      gridWrites("grid.set", { cells: left })?.forEach((writes, chunk) => undo.shown.writes.set(chunk, writes));
      this.refreshChunks(`${entry.part}/${entry.layer}`, [...undo.shown.writes.keys()]);
      this.correctReverts(entry, [...cells.values()]);
    }
  }

  /**
   * Keeps a waiting undo or redo in the outbox, so a page that goes away before a stroke's answer leaves it to the
   * next page together with the stroke. It is written once; where an answer names another value before a cell, a small
   * entry of its own corrects it ({@link LivePartsModel.correctReverts}).
   *
   * @param deferred - the undo or redo
   */
  private noteRevert(deferred: DeferredRevert): void {
    const { part, layer } = deferred.entry;
    // A cell the step seemed not to change is kept as well: the server may name another value before it.
    const steps = [...deferred.entry.cells.values()];
    // Where an undo brought the step's value back since, the next page must know that undo.
    const sure = runsOf(steps.flatMap((cell, at) => {
      const value = cell.sure ?? this.lastUndos.get(`${part}/${layer}|${String(cell.x)},${String(cell.y)}`);
      return value === undefined ? [] : [{ at, value }];
    }));
    const data = { part, layer, stroke: deferred.id, cells: steps.flatMap((cell) => [cell.x, cell.y, cell.before ?? cell.after]), expect: steps.map((cell) => cell.after), ...(sure.length === 0 ? {} : { sure }) };
    deferred.noted = new Map([...deferred.entry.cells.keys()].map((key, at) => [key, at]));
    deferred.outbox = this.outbox?.put({ kind: "grid.set", data, reverts: deferred.stroke }) ?? null;
    if (deferred.outbox === null && this.outbox !== null) {
      this.tellOutboxFull("undoNotKept");
    }
  }

  /**
   * Removes a waiting undo or redo from the outbox, once it was sent as an operation of its own or taken back.
   *
   * @param deferred - the undo or redo
   */
  private forgetRevert(deferred: DeferredRevert): void {
    if (typeof deferred.outbox === "string") {
      this.outbox?.remove(deferred.outbox);
    }
    deferred.outbox = null;
    deferred.corrected.splice(0).forEach((key) => this.outbox?.remove(key));
  }

  /**
   * Writes to the storage what the person made, and where it is full gives up the entries of waiting undos and redos
   * for it, the latest first: without its entry an undo is lost with the page, and what it took back stands again,
   * while painting or an edit that is not stored would be gone.
   *
   * @param write - writes it and tells whether the storage took it
   * @returns whether it is stored
   */
  private writeFirst(write: () => boolean): boolean {
    while (!write()) {
      const given = this.reverts.findLast((deferred) => typeof deferred.outbox === "string");
      if (given === undefined) {
        return false;
      }
      this.forgetRevert(given);
      this.tellOutboxFull("undoNotKept");
    }
    return true;
  }

  /**
   * Lets an undo or a redo a closed page left wait here for what this page sends again of its stroke.
   *
   * @remarks
   * A cell this page does not write itself before the undo, or that the server had before, may have been painted by someone else since, also with the
   * very value the stroke wrote. Such a cell is taken back only where the server knows that the stroke, or the undo
   * that brought its value back, wrote it last; a server that does not know leaves it as it is stored.
   *
   * @param stroke - the id of the stroke it takes back
   * @param data - the undo or redo as {@link LivePartsModel.noteRevert} kept it
   * @param writers - per cell `part/layer|x,y`, the operation of the page gone that wrote it last before the undo
   */
  private adoptRevert(stroke: string, data: LiveJson, writers: ReadonlyMap<string, Writer>): void {
    const { part, layer, cells, expect } = data as { readonly part: string; readonly layer: string; readonly cells: readonly number[]; readonly expect: readonly number[] };
    const entry: DeferredRevert["entry"] = { type: "grid", label: null, part, layer, stroke, cells: new Map() };
    const slices = this.pending.filter((pending) => strokeOf(pending.data ?? null) === stroke);
    const state: StrokeState = { ...strokeState(entry, true), open: slices.length, rollback: false, adopted: true };
    const noted = placesOf((data as { readonly sure?: LiveJson }).sure);
    expect.forEach((after, at) => {
      const [x = 0, y = 0, before = 0] = cells.slice(at * 3, at * 3 + 3);
      const key = `${String(x)},${String(y)}`;
      const writer = writers.get(`${part}/${layer}|${key}`);
      entry.cells.set(key, { x, y, before, after, ...(writer?.stroke === stroke ? {} : { sure: writer?.back === true ? writer.stroke : String(noted.get(at) ?? stroke) }) });
    });
    if (entry.cells.size === 0) {
      return;
    }
    this.strokeStates.set(stroke, state);
    const tag = strokeTagOf(strokeOf(data)) === "redo" ? "redo" : "undo";
    this.deferRevert(entry, state, `${tag}Skipped`, tag, strokeOf(data));
  }

  /**
   * Removes an operation that only showed cells, and shows the chunks again without it.
   *
   * @param shown - the operation
   */
  private dropShown(shown: Pending): void {
    const index = this.pending.indexOf(shown);
    if (index >= 0) {
      this.pending.splice(index, 1);
    }
    if (shown.target !== null) {
      this.refreshChunks(shown.target, [...shown.writes.keys()]);
    }
  }

  /**
   * Takes the values the server held before a slice's cells from its acknowledgment into the stroke's undo step, once
   * per cell, so an undo puts back what the server held, also a value someone else painted after this person last saw
   * the cell.
   *
   * @remarks
   * A stroke painted over an undo that was still on its way finds the value that undo takes back: what the undo puts
   * back counts. The server tells in `own` whether the stroke taken back wrote that value, or someone else an equal
   * one. Where an earlier stroke left the cell to this one after a `busy` answer, what the server found stood before
   * that earlier stroke, and this one was painted over it.
   *
   * For a page gone, the undo of this slice's stroke puts back what someone else painted, also where that equals what
   * an earlier step of the person had painted: the waiting undo of that step then names its own stroke, whose mark the
   * cell no longer carries, and leaves it.
   *
   * @param state - the slice's stroke
   * @param pending - the slice
   * @param data - the acknowledgment's data, with `was` as `[x, y, value, ...]`
   */
  private takeBefore(state: StrokeState, pending: Pending, data: LiveJson | undefined): void {
    const entry = state.entry;
    if (entry === null || typeof data !== "object" || data === null || Array.isArray(data)) {
      return;
    }
    const { was, own } = data as Readonly<Record<string, LiveJson>>;
    const payload = pending.data as Readonly<Record<string, LiveJson>>;
    if (!Array.isArray(was)) {
      return;
    }
    const writers = new Map<string, string | undefined>((Array.isArray(own) ? own : []).flatMap((x, at, list) => (at % 3 === 0 ? [[`${String(x)},${String(list[at + 1])}`, pending.asked?.[Number(list[at + 2]) - 1]] as const] : [])));
    const corrected = new Map<HistoryEntry & { readonly type: "grid" }, GridCell[]>();
    const undo = this.reverts.find((each) => each.entry === entry)?.id ?? null;
    pending.landed = Array.isArray(payload.cells) && payload.cells.length < was.length;
    for (let at = 0; at + 2 < was.length; at += 3) {
      const [x, y, found] = [was[at], was[at + 1], was[at + 2]];
      const key = `${String(x)},${String(y)}`;
      if (typeof x !== "number" || typeof y !== "number" || typeof found !== "number" || state.based.has(key)) {
        continue;
      }
      let value: number | null = found >>> 0;
      let writer = Array.isArray(own) && !writers.has(key) ? null : writers.get(key);
      for (const { entry: step, stroke } of undo === null || writer !== null ? [] : this.reverts) {
        const cell = step.cells.get(key);
        if (cell?.sure === undo && pending.asked?.includes(stroke) === true) {
          step.cells.set(key, { ...cell, sure: stroke });
        }
      }
      // One that had landed before it was sent again stood in the cell itself, so what was found lay over it.
      const under = (pending.under?.get(key) ?? []).filter(({ from }) => from.landed !== true);
      for (const { state: each, over } of [...under, { state, over: pending.over ?? [] }]) {
        const cell = each.entry?.cells.get(key);
        const before = takenFrom(over, key, value, writer);
        if (!each.based.has(key) && each.entry !== null && cell !== undefined && cell.before !== before) {
          each.entry.cells.set(key, { ...cell, before });
          corrected.set(each.entry, [...(corrected.get(each.entry) ?? []), [x, y, before ?? cell.after]]);
        }
        each.based.add(key);
        [value, writer] = [cell?.after ?? before, undefined];
      }
    }
    corrected.forEach((cells, step) => this.correctReverts(step, cells));
  }

  /**
   * Remembers with the later strokes that paint them which cells of an operation are left out of its resend: the
   * server's answer to them tells what stood before it.
   *
   * @param pending - the operation
   * @param before - what it wrote with every cell
   * @param operations - the operations of its resend, with what each writes
   */
  private passOn(pending: Pending, before: ReadonlyMap<string, ChunkWrites>, operations: readonly Pending[]): void {
    const state = this.strokeStates.get(strokeOf(pending.data ?? null));
    if (state === undefined || takenBack(pending.data) !== null) {
      return;
    }
    const from: Under = { from: pending, state, over: pending.over ?? [] };
    for (const [chunk, { indexes }] of before) {
      const left = new Set(indexes);
      operations.forEach((operation) => operation.writes.get(chunk)?.indexes.forEach((index) => left.delete(index)));
      for (let at = this.pending.indexOf(pending) + 1; at < this.pending.length && left.size > 0; at++) {
        const later = this.pending[at] as Pending;
        const writes = later.target === pending.target && (later.seq ?? 0) > (pending.seq ?? 0) ? later.writes.get(chunk) : undefined;
        // An undo that waits only shows its cells, and one that was sent writes only where its stroke still stands.
        if (writes === undefined || later.data === undefined || takenBack(later.data) !== null) {
          continue;
        }
        const taken = writes.indexes.filter((index) => left.delete(index));
        if (taken.length === 0) {
          continue;
        }
        for (const { key } of cellsOfWrites(new Map([[chunk, { indexes: taken, values: taken }]]))) {
          later.under ??= new Map();
          later.under.set(key, [...(later.under.get(key) ?? []), ...(pending.under?.get(key) ?? []), from]);
        }
      }
    }
  }

  /**
   * Corrects in the outbox what an undo that waits for a stroke puts back, once the server named the values before:
   * the stroke's answered slice is gone from the outbox, so a next page could not learn them again.
   *
   * @param entry - the stroke's step
   * @param cells - the cells with the values before that changed
   */
  private correctReverts(entry: HistoryEntry & { readonly type: "grid" }, cells: readonly GridCell[]): void {
    const deferred = this.reverts.find((each) => each.entry === entry && typeof each.outbox === "string");
    if (deferred === undefined || cells.length === 0) {
      return;
    }
    const places = cells.flatMap(([x, y, value]) => {
      const at = deferred.noted.get(`${String(x)},${String(y)}`);
      return at === undefined ? [] : [{ at, value }];
    });
    const runs = runsOf(places.sort((left, right) => left.at - right.at));
    const key = this.outbox?.put({ kind: "grid.set", data: { stroke: deferred.id, runs }, reverts: deferred.stroke });
    if (typeof key === "string") {
      deferred.corrected.push(key);
    }
  }

  /**
   * Takes the cells the server left out of an acknowledged undo or redo, because someone painted them since, out of
   * the operation and out of the inverse step, and says how many: they stay what the other person painted.
   *
   * @param pending - the acknowledged operation
   * @param data - the acknowledgment's data, with `kept` as `[x, y, ...]`
   */
  private leaveKept(pending: Pending, data: LiveJson | undefined): void {
    if (typeof data !== "object" || data === null || Array.isArray(data)) {
      return;
    }
    const kept = (data as Readonly<Record<string, LiveJson>>).kept;
    if (!Array.isArray(kept) || kept.length < 2) {
      return;
    }
    const left = new Set<string>();
    for (let at = 0; at + 1 < kept.length; at += 2) {
      left.add(`${String(kept[at])},${String(kept[at + 1])}`);
    }
    if (left.size === 0) {
      return;
    }
    leaveOut(pending.writes, left);
    const stroke = strokeOf(pending.data ?? null);
    const entry = this.strokeStates.get(stroke)?.entry;
    for (const key of left) {
      entry?.cells.delete(key);
    }
    const tag = strokeTagOf(stroke);
    this.bridge.toast({ kind: "info", message: liveText(this.bridge, tag === "redo" ? "redoSkipped" : "undoSkipped", { count: left.size }) });
  }

  /**
   * Returns the document version up to which the person saw a chunk: for one out of view, the last this page heard
   * of, and none for one in view that could not be read so far. What others painted beneath the person's own edits on
   * their way was hidden, so it counts as unseen.
   *
   * @param target - the layer as `part/layer`
   * @param chunk - the chunk as `cx,cy`
   * @returns the version, 0 for none
   */
  private seenOf(target: string, chunk: string): number {
    const grid = this.grids.get(target);
    // The stream brings every operation in order, so a loaded chunk it keeps current was seen up to the last it brought
    // anywhere; one that misses what a read has yet to bring only up to its own version.
    const awaited = grid !== undefined && (grid.loading.has(chunk) || grid.failed.has(chunk));
    const known = grid?.confirmed.has(chunk) === true ? Math.max(grid.versions.get(chunk) ?? 0, awaited ? 0 : this.heard) : awaited ? 0 : this.contact;
    return this.pending.reduce((seen, pending) => {
      const data = pending.target === target && pending.writes.has(chunk) ? (pending.data as { readonly seen?: number } | undefined) : undefined;
      return data === undefined ? seen : Math.min(seen, data.seen ?? 0);
    }, known);
  }

  /**
   * Returns the lowest document version up to which the person saw the chunks of a rectangle.
   *
   * @param target - the layer as `part/layer`
   * @param region - the rectangle
   * @returns the version, 0 for none
   */
  private seenIn(target: string, region: GridRegion): number {
    let seen = Infinity;
    for (let cy = chunkOf(region.y); cy <= chunkOf(region.y + region.height - 1); cy++) {
      for (let cx = chunkOf(region.x); cx <= chunkOf(region.x + region.width - 1); cx++) {
        seen = Math.min(seen, this.seenOf(target, `${String(cx)},${String(cy)}`));
      }
    }
    return seen;
  }

  /**
   * Takes in what the server answered to painting about covered cells: those it left to somebody else's newer painting
   * leave the stroke and are kept for the person, and those it took are decided, so nothing older is kept there.
   *
   * @remarks
   * A cell whose stroke the person took back before the answer is offered by a redo only. Where an earlier stroke of
   * theirs had left the cell to this one, that stroke's value stands then, and it is the one kept.
   *
   * @param pending - the accepted operation
   * @param data - the acknowledgment's data, with `covered` as `[x, y, length, …]`
   */
  private takeCovered(pending: Pending, data: LiveJson | undefined): void {
    const target = pending.target ?? "";
    const entry = this.strokeStates.get(strokeOf(pending.data ?? null))?.entry ?? null;
    const left = cellsOfRuns(typeof data === "object" && data !== null && !Array.isArray(data) ? (data as Readonly<Record<string, LiveJson>>).covered : undefined);
    const keep: GridCell[] = [];
    if (left.size > 0) {
      const found = new Map<string, LiveJson>();
      const { was } = data as Readonly<Record<string, LiveJson>>;
      for (let at = 0; Array.isArray(was) && at + 2 < was.length; at += 3) {
        found.set(`${String(was[at])},${String(was[at + 1])}`, was[at + 2] ?? 0);
      }
      for (const { key, x, y, value } of cellsOfWrites(pending.writes).filter((cell) => left.has(cell.key))) {
        const earlier = (pending.under?.get(key) ?? []).filter(({ from }) => from.landed !== true).map(({ state }) => state.entry);
        let kept = false;
        for (const step of [entry, ...earlier.reverse()]) {
          const after: GridCell = [x, y, step === entry ? value : (step?.cells.get(key)?.after ?? value)];
          const undo = step === null ? undefined : this.reverts.find((each) => each.entry === step);
          step?.cells.delete(key);
          if (found.get(key) === after[2]) {
            // Somebody else painted the same there: nothing is left to decide.
            kept ||= undo === undefined;
          } else if (undo !== undefined) {
            (undo.inverse.settled ??= new Map()).set(key, after);
          } else {
            if (step !== null) {
              (step.covered ??= new Map()).set(key, after);
            }
            if (!kept) {
              keep.push(after);
            }
            kept = true;
          }
        }
      }
      leaveOut(pending.writes, left);
      this.keepCovered(target, keep, pending);
    }
    const payload = (pending.data ?? {}) as { readonly expect?: LiveJson; readonly redo?: LiveJson };
    // A stroke taken back before its answer decided nothing.
    if (this.coveredCells.of(target).size > 0 && !this.reverts.some((each) => each.entry === entry) && (payload.expect === undefined || payload.redo === true)) {
      const decided = this.coveredCells.drop(target, this.paintedLast(pending).map(({ key }) => key), pending.made);
      if (entry !== null) {
        decided.forEach((cell) => (entry.settled ??= new Map()).set(`${String(cell[0])},${String(cell[1])}`, cell));
      }
    }
  }

  /**
   * Returns the cells of an operation that no later one of this page wrote: where one did, that one decides, also when
   * its answer came first, as after a lost connection.
   *
   * @param pending - the grid operation
   * @returns its cells with their values
   */
  private paintedLast(pending: Pending): ReturnType<typeof cellsOfWrites> {
    return cellsOfWrites(pending.writes).filter(({ key }) => (this.lastWrites.get(`${pending.target ?? ""}|${key}`) ?? 0) <= (pending.seq ?? 0));
  }

  /**
   * Keeps the cells of a stroke the server refused for now like covered cells, so the person can look at them,
   * discard them, or put them on top once they may again: a stroke refused because a lock was set on its layer or the
   * person lost their rights, while they painted or while they had no connection. An undo or a redo made on this page
   * is no painting: it goes back to its history (see {@link LivePartsModel.giveBack}). Of one a page gone left, only a
   * redo is kept, as nothing else would bring its cells back.
   *
   * @param pending - the refused grid operation
   * @param reason - the server's reason
   */
  private keepRefused(pending: Pending, reason: string): void {
    const { expect, redo } = (pending.data ?? {}) as { readonly expect?: LiveJson; readonly redo?: LiveJson };
    const entry = this.strokeStates.get(strokeOf(pending.data ?? null))?.entry ?? null;
    if (REFUSED_FOR_NOW.has(reason) && entry !== null && this.attempts.has(entry)) {
      // An undo or a redo made here goes back to the history instead, see giveBack: nothing of it was painted.
      pending.kept = true;
      return;
    }
    if (!REFUSED_FOR_NOW.has(reason) || (expect !== undefined && redo !== true) || (entry !== null && this.reverts.some((each) => each.entry === entry))) {
      return;
    }
    const target = pending.target ?? "";
    const kept = this.paintedLast(pending).map(({ x, y, value }): GridCell => [x, y, value]);
    pending.kept = true;
    if (entry !== null) {
      entry.covered = new Map([...(entry.covered ?? []), ...cellsByKey(kept)]);
    }
    this.keepCovered(target, kept, pending);
  }

  /**
   * Keeps covered cells for the person, and says so when the storage cannot.
   *
   * @param target - the layer as `part/layer`
   * @param cells - the cells
   * @param answered - the operation that painted them, if it was just answered: its entry gives its room up for them
   */
  private keepCovered(target: string, cells: readonly GridCell[], answered?: Pending): void {
    if (cells.length > 0 && !this.coveredCells.hold(target, cells, answered?.made ?? this.bridge.clock.now())) {
      if (answered !== undefined) {
        this.settleOutbox(answered);
      }
      this.saveCovered();
    }
  }

  /**
   * Tries again to store the covered cells this page alone has, over the entries of waiting undos, and tells the person
   * that they are gone with the page when they still do not fit: once until they are stored.
   */
  private saveCovered(): void {
    if (this.coveredCells.atRisk && !this.writeFirst(() => this.coveredCells.save())) {
      this.tellOutboxFull("coveredNotKept");
    } else {
      this.coveredCells.save();
      this.toldOutbox.delete("coveredNotKept");
    }
  }

  /**
   * Hears of covered cells the person's other tabs kept or decided.
   *
   * @returns a function that stops hearing, or `null` outside a browser
   */
  private hearStorage(): (() => void) | null {
    const target = globalThis as { readonly addEventListener?: typeof addEventListener; readonly removeEventListener?: typeof removeEventListener };
    if (typeof target.addEventListener !== "function" || typeof target.removeEventListener !== "function") {
      return null;
    }
    const heard = (): void => {
      if (this.coveredCells.refresh()) {
        this.changed();
      }
      // The other tab may have made room.
      this.saveCovered();
    };
    target.addEventListener("storage", heard);
    return () => target.removeEventListener?.("storage", heard);
  }

  /**
   * Lists the person's painting that arrived after newer painting of somebody else, by layer. Cells a stroke on its way
   * paints again are not listed.
   *
   * @returns the covered paintings; the same array until something changes
   */
  covered(): readonly CoveredPainting[] {
    if (this.listedCovered?.version !== this.versionValue) {
      const paintings = this.coveredCells.targets().flatMap((target): CoveredPainting[] => {
        const cells = this.undecided(target);
        const [part = "", layer = ""] = target.split("/");
        return cells.length === 0 ? [] : [{ part, layer, cells: cells.length, region: boxOf(cells) }];
      });
      const last = this.listedCovered?.paintings ?? [];
      this.listedCovered = { version: this.versionValue, paintings: JSON.stringify(last) === JSON.stringify(paintings) ? last : paintings };
    }
    return this.listedCovered.paintings;
  }

  /**
   * Returns a layer's covered cells that no stroke on its way paints again.
   *
   * @param target - the layer as `part/layer`
   * @returns the cells
   */
  private undecided(target: string): GridCell[] {
    const under = new Set<string>();
    for (const { data, writes } of this.pending.filter((pending) => pending.target === target)) {
      if ((data as { readonly expect?: LiveJson } | undefined)?.expect === undefined) {
        cellsOfWrites(writes).forEach(({ key }) => under.add(key));
      }
    }
    return [...this.coveredCells.of(target)].flatMap(([key, { cell }]) => (under.has(key) ? [] : [cell]));
  }

  /**
   * Paints the person's covered cells over the newer ones, as one undo step over all layers named. They are kept until
   * the server took them, so a refusal, as of a locked layer, leaves them to decide.
   *
   * @param targets - the layers as `part/layer`
   * @param label - the words of the undo step, or `null`
   * @returns `false` when nothing was painted: this tab only reads, or nothing is covered there
   */
  paintCovered(targets: readonly string[], label: string | null = null): boolean {
    if (this.refusedReading(targets[0] ?? "")) {
      return false;
    }
    this.endStrokes();
    this.coveredCells.refresh();
    const items: HistoryEntry[] = [];
    for (const target of targets) {
      const cells = this.undecided(target);
      const [part = "", layer = ""] = target.split("/");
      if (cells.length > 0) {
        const stroke = this.beginStroke(part, layer, label, "restore");
        stroke.paint(cells);
        stroke.end();
        items.push(...this.undoSteps.splice(-1));
      }
    }
    if (items.length > 0) {
      this.undoSteps.push(items.length === 1 ? (items[0] as HistoryEntry) : { type: "group", label, items });
    }
    this.changed();
    return items.length > 0;
  }

  /**
   * Lets go of the person's covered cells: the newer painting stays.
   *
   * @param targets - the layers as `part/layer`
   */
  dropCovered(targets: readonly string[]): void {
    for (const target of targets) {
      this.coveredCells.refresh();
      this.coveredCells.drop(target, [...this.coveredCells.of(target).keys()]);
      for (const step of this.undoSteps.flatMap(stepsOf).filter((each) => `${each.part}/${each.layer}` === target && each.covered !== undefined)) {
        step.covered = undefined;
        // A step of which nothing is left has nothing to take back.
        if (step.cells.size === 0) {
          this.dropStep(step);
        }
      }
    }
    this.changed();
  }

  /**
   * Writes a grid step's values back where its own values still stand, and returns the step that undoes that.
   *
   * @remarks
   * Each operation names the stroke it takes back, so the server leaves a cell another stroke painted since, also with
   * the same value. Cells the step painted with the value they held are written as well: the stroke gives them up, so
   * the undo of an earlier step, or of someone else's, finds them as that step left them.
   *
   * @param entry - the step
   * @param skippedKey - the text that names skipped cells
   * @param tag - the stroke tag of what is written, `undo` or `redo`
   * @param into - the inverse to fill, as the one a waiting undo handed out already; a new one when absent
   * @param adopted - whether a closed page left it, so a cell not loaded here counts as holding the step's value
   * @param seq - its place in the order, for one that waited; the next one when absent
   * @returns the inverse of what was written back, or `null` when nothing was
   */
  private revertGrid(entry: HistoryEntry & { readonly type: "grid" }, skippedKey: string, tag: string, into?: HistoryEntry & { type: "grid" }, adopted = false, seq?: number): HistoryEntry | null {
    {
      const id = into?.stroke ?? strokeId(tag);
      const inverse: HistoryEntry & { type: "grid" } = into ?? { type: "grid", label: entry.label, part: entry.part, layer: entry.layer, stroke: id, cells: new Map() };
      inverse.cells.clear();
      // What goes out together: the cells taken back by value, and those the server must be sure of, by their stroke; a
      // server that does not know strokes refuses the latter, so they go in operations of their own.
      const cells: GridCell[] = [];
      const groups = new Map<string, { readonly cells: GridCell[]; readonly expect: number[] }>();
      let skipped = 0;
      let unknown = 0;
      let changes = false;
      for (const [key, cell] of entry.cells) {
        if (seq !== undefined && (this.lastWrites.get(`${entry.part}/${entry.layer}|${key}`) ?? 0) > seq) {
          // The person painted the cell again after the undo, and that went out first: it stands.
          continue;
        }
        const changing = cell.before !== cell.after;
        // A cell whose value before was unknown, painted while its chunk was not loaded, cannot be taken back; nor can
        // one whose chunk is no longer loaded, whose value now is unknown and never taken for empty.
        const now = this.knownCell(entry.part, entry.layer, cell.x, cell.y) ?? (adopted || !changing ? cell.after : null);
        if (cell.before === null || now === null) {
          unknown += 1;
          continue;
        }
        if (now !== cell.after) {
          skipped += changing ? 1 : 0;
          continue;
        }
        changes ||= changing;
        cells.push([cell.x, cell.y, cell.before]);
        const group = groups.get(cell.sure ?? "") ?? { cells: [], expect: [] };
        groups.set(cell.sure ?? "", group);
        group.cells.push([cell.x, cell.y, cell.before]);
        group.expect.push(cell.sure === undefined ? cell.after : -1 - cell.after);
        inverse.cells.set(key, { x: cell.x, y: cell.y, before: cell.after, after: cell.before });
      }
      if (skipped > 0) {
        this.bridge.toast({ kind: "info", message: liveText(this.bridge, skippedKey, { count: skipped }) });
      }
      if (unknown > 0) {
        this.bridge.toast({ kind: "info", message: liveText(this.bridge, "unloadedSkipped", { count: unknown }) });
      }
      if (cells.length === 0) {
        return null;
      }
      this.showLocal(entry.part, entry.layer, cells);
      // The undo's own slices learn what the server held before them too, so a redo puts back what stood then; an
      // undo refused in part is not taken back in turn.
      const state = strokeState(inverse, true);
      state.rollback = false;
      this.strokeStates.set(id, state);
      // Each cell is written back only where it still holds what the step wrote when the server applies it: a value
      // someone painted after this screen last heard of the cell is never written over.
      for (const [sure, group] of groups) {
        for (let from = 0; from < group.cells.length; from += SLICE_CELLS) {
          this.sendGrid(entry.part, entry.layer, "grid.set", { cells: group.cells.slice(from, from + SLICE_CELLS).flat(), expect: group.expect.slice(from, from + SLICE_CELLS), undoes: sure === "" ? entry.stroke : sure, ...(tag === "redo" ? { redo: true } : {}) }, id, seq);
        }
      }
      this.strokeSettled(id);
      return changes ? inverse : null;
    }
  }

  /**
   * Takes back the objects of a step on their own terms, leaving and counting those someone changed since.
   *
   * @param entry - the step
   * @param tag - the stroke tag of what is written, `undo` or `redo`
   * @returns the inverse of what was written back, or `null` when nothing was
   */
  private revertObjects(entry: HistoryEntry & { readonly type: "objects" }, tag: string): HistoryEntry | null {
    // Every object of the step is taken back on its own terms; those someone changed since are left and counted.
    const stroke = strokeId(tag);
    const inverse: ObjectStep[] = [];
    // Each object written back with the object of the step it takes back.
    const taken: [ObjectStep, ObjectStep][] = [];
    let skipped = 0;
    // The objects the step created are the ones taking it back deletes; each delete names the others, so their
    // references to one another do not keep them on the server.
    const leaving = entry.items.filter((item) => item.before === null).map((item) => item.id);
    // Undo goes back through the step in reverse, so a group that created and then changed one object undoes in order.
    for (const item of [...entry.items].reverse()) {
      const current = this.objects(item.part, item.layer).shown.get(item.id) ?? null;
      if (item.before === null) {
        if (current === null || item.after === null || !same(current, item.after)) {
          skipped += 1;
          continue;
        }
        const step: ObjectStep = { part: item.part, layer: item.layer, id: item.id, before: item.after, after: null };
        inverse.push(step);
        taken.push([step, item]);
        this.sendObject(item.part, item.layer, item.id, "delete", current, null, null, stroke, step, leaving);
        continue;
      }
      if (item.after === null) {
        if (current !== null) {
          skipped += 1;
          continue;
        }
        const step: ObjectStep = { part: item.part, layer: item.layer, id: item.id, before: null, after: item.before };
        inverse.push(step);
        taken.push([step, item]);
        this.sendObject(item.part, item.layer, item.id, "create", null, item.before, null, stroke, step);
        continue;
      }
      if (current === null) {
        skipped += 1;
        continue;
      }
      const changes: Record<string, LiveJson> = {};
      const keys = new Set([...Object.keys(item.before), ...Object.keys(item.after)]);
      for (const key of keys) {
        if (!same(item.before[key], item.after[key]) && same(current[key], item.after[key])) {
          changes[key] = item.before[key] ?? null;
        }
      }
      if (Object.keys(changes).length === 0) {
        skipped += 1;
        continue;
      }
      const merged = mergeChanges(current, changes) as LiveObject;
      // The inverse takes the object from what was written back to what stood before it, for redo.
      const step: ObjectStep = { part: item.part, layer: item.layer, id: item.id, before: current, after: merged };
      inverse.push(step);
      taken.push([step, item]);
      this.sendObject(item.part, item.layer, item.id, "update", current, merged, changes, stroke, step);
    }
    if (skipped > 0) {
      this.bridge.toast({ kind: "info", message: liveText(this.bridge, skipped === 1 && entry.items.length === 1 ? "objectSkipped" : "objectsSkipped", { count: skipped }) });
    }
    if (inverse.length === 0) {
      return null;
    }
    // The inverse keeps the order it was written in, so taking it back, again in reverse, replays the step in order.
    const result: HistoryEntry = { type: "objects", label: entry.label, items: inverse };
    const attempt = this.attempt;
    if (attempt !== null) {
      for (const [step, object] of taken) {
        this.attempts.set(step, { attempt, leaf: entry, object, inverse: result });
      }
    }
    return result;
  }

  /**
   * Looks at a stroke after one of its slices was answered or it ended: once every slice is answered, a stroke with a
   * refused slice is taken back where the server took it, so an edit is never left half done, and its undo step goes.
   * A refusal that a write back would get as well (the layer was locked meanwhile, the person may no longer edit) is
   * the exception: what the server took stays as the stroke's undo step. The refused cells of a lock or of lost rights
   * are kept for the person to decide among {@link LivePartsModel.covered}, where the view that offers them tells the
   * person once; of a layer gone, the person is told how many cells were saved with it and how many were not. An undo
   * or a redo refused for now goes back to its history, see {@link LivePartsModel.giveBack}. Cells whose chunk is no
   * longer loaded are left alone and counted, never taken for empty.
   *
   * @param stroke - the stroke id
   */
  private strokeSettled(stroke: string): void {
    const state = this.strokeStates.get(stroke);
    if (state === undefined || state.open > 0 || !state.ended) {
      return;
    }
    this.strokeStates.delete(stroke);
    // An undo or a redo that waited for the stroke goes now, knowing what the server held before each cell.
    for (const run of state.settled.splice(0)) {
      run();
    }
    const entry = state.entry;
    const forNow = [...state.reasons].find((each) => REFUSED_FOR_NOW.has(each));
    const link = entry === null ? undefined : this.attempts.get(entry);
    if (!state.rollback && entry !== null && link?.leaf.type === "grid" && forNow !== undefined && state.refused.size > 0) {
      // An undo or a redo refused for now changed nothing where it was refused: that much of the step stays to take back.
      this.attempts.delete(entry);
      const { leaf } = link;
      const emptied = ![...entry.cells.values()].some((cell) => cell.before !== cell.after);
      const refused = state.refused;
      const piece: HistoryEntry = emptied ? leaf : { type: "grid", label: leaf.label, part: leaf.part, layer: leaf.layer, stroke: leaf.stroke, cells: new Map([...leaf.cells].filter(([key]) => refused.has(key))) };
      this.giveBack(link, piece, emptied, forNow);
    }
    if (!state.failed || entry === null || !state.rollback) {
      return;
    }
    if ([...state.reasons].some((reason) => FINAL_REFUSALS.has(reason))) {
      // A write back would be refused for the same reason (the layer was locked meanwhile, say): what the server
      // took stays, as its own undo step, and the person is told exactly how much stayed and how much did not.
      const kept = [...entry.cells.values()].filter((cell) => cell.before !== cell.after).length;
      if (kept === 0) {
        this.dropStep(entry);
      }
      // Of a lock or lost rights, the refused cells wait among the covered ones for the person's decision (see
      // keepRefused), and the view that offers them says so once, with what it offers; the cells of a layer gone wait
      // with the layer, and the person is told here.
      if (forNow === undefined) {
        this.bridge.toast({ kind: "info", message: liveText(this.bridge, "stoppedGone", { count: kept, refused: state.refused.size }) });
      }
      this.changed();
      return;
    }
    this.dropStep(entry);
    const cells: GridCell[] = [];
    const expect: number[] = [];
    let changed = 0;
    let unknown = 0;
    for (const cell of entry.cells.values()) {
      if (cell.before === null) {
        continue;
      }
      // A cell whose chunk is no longer loaded holds an unknown value; it is left alone, never taken for empty.
      const changing = cell.before !== cell.after;
      const now = this.knownCell(entry.part, entry.layer, cell.x, cell.y) ?? (changing ? null : cell.after);
      if (now === null) {
        unknown += 1;
      } else if (now === cell.after) {
        cells.push([cell.x, cell.y, cell.before]);
        expect.push(cell.after);
        changed += changing ? 1 : 0;
      }
    }
    if (unknown > 0) {
      this.bridge.toast({ kind: "info", message: liveText(this.bridge, "unloadedSkipped", { count: unknown }) });
    }
    if (cells.length > 0) {
      this.showLocal(entry.part, entry.layer, cells);
      const id = strokeId("undo");
      for (let from = 0; from < cells.length; from += SLICE_CELLS) {
        this.sendGrid(entry.part, entry.layer, "grid.set", { cells: cells.slice(from, from + SLICE_CELLS).flat(), expect: expect.slice(from, from + SLICE_CELLS), undoes: stroke }, id);
      }
    }
    if (changed > 0) {
      this.bridge.toast({ kind: "info", message: liveText(this.bridge, "rolledBack", { count: changed }) });
    }
    this.changed();
  }

  /**
   * Takes a step out of the undo steps, also out of several that go together.
   *
   * @param entry - the step
   */
  private dropStep(entry: HistoryEntry): void {
    removeFrom(this.undoSteps, entry);
  }

  /**
   * Ends every stroke still being painted, so an undo or a redo never races a stroke's last slice.
   */
  private endStrokes(): void {
    for (const end of [...this.strokes]) {
      end();
    }
  }

  /**
   * Records an undo step and drops the redo steps.
   *
   * @param entry - the step
   */
  private record(entry: HistoryEntry): void {
    this.records += 1;
    this.undoSteps.push(entry);
    if (this.undoSteps.length > UNDO_LIMIT) {
      this.undoSteps.shift();
    }
    this.redoSteps.length = 0;
  }

  /**
   * Shows local cells at once, before the server confirms them.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @param cells - the cells
   */
  private showLocal(part: string, layer: string, cells: readonly GridCell[]): void {
    const grid = this.grid(part, layer);
    const changed = new Set<string>();
    for (const [x, y, value] of cells) {
      const key = `${chunkOf(x)},${chunkOf(y)}`;
      const shown = grid.shown.get(key);
      if (shown !== undefined) {
        shown[cellIndex(x, y)] = value >>> 0;
        changed.add(key);
      }
    }
    this.emitChunks(`${part}/${layer}`, [...changed]);
    this.changed();
  }

  /**
   * Sends a grid operation, keeping it pending until the server answers.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @param kind - the operation's kind
   * @param payload - the payload without part, layer and stroke
   * @param stroke - the stroke id
   * @param seq - its place in the order, for an undo or a redo that waited; the next one when absent
   * @param late - whether some of it was painted without a connection
   */
  private sendGrid(part: string, layer: string, kind: string, payload: Readonly<Record<string, LiveJson>>, stroke: string, seq?: number, late = false): void {
    const data: Record<string, LiveJson> = { part, layer, stroke, ...payload };
    const writes = gridWrites(kind, data) ?? new Map<string, ChunkWrites>();
    if (payload.expect !== undefined) {
      // The server does not need it of an undo or a redo; painting over one on its way does.
      Object.assign(data, seenAs(Math.min(...[...writes.keys()].map((key) => this.seenOf(`${part}/${layer}`, key)))));
    }
    this.dispatch(kind, data, { target: `${part}/${layer}`, writes, object: null, late, ...(seq === undefined ? {} : { seq }) });
  }

  /**
   * Shows an object operation at once and sends it, keeping it pending until the server answers.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @param id - the object's id
   * @param action - what to do
   * @param before - the object as shown before
   * @param after - the object as shown after
   * @param changes - the changes of an update
   * @param stroke - the stroke id
   * @param step - the undo or redo step the operation belongs to, which learns the object as stored, or `null`
   * @param leaving - the ids the same group deletes; a delete names the others in `with`, so the server does not
   *   count their references to the object as keeping it
   * @param resent - how often the edit was already sent again after a refusal that held nothing, see {@link LivePartsModel.hold}
   */
  private sendObject(
    part: string,
    layer: string,
    id: string,
    action: "create" | "update" | "move" | "delete",
    before: LiveObject | null,
    after: LiveObject | null,
    changes: Readonly<Record<string, LiveJson>> | null,
    stroke: string,
    step: ObjectStep | null = null,
    leaving: readonly string[] = [],
    resent = 0,
  ): void {
    const set = `${part}/${layer}`;
    const objects = this.objects(part, layer);
    const shown = new Map(objects.shown);
    if (after === null) {
      shown.delete(id);
    } else {
      shown.set(id, after);
    }
    objects.shown = shown;
    const data: Record<string, LiveJson> = { part, layer, id, stroke };
    if (before !== null) {
      data.at = [before.x, before.y];
    }
    // Every edit of an existing object names what the person saw of it, so the server refuses it as a conflict when
    // someone else changed it meanwhile instead of writing over a value the person never saw.
    if (action === "create" && after !== null) {
      data.object = after;
    } else if (action === "move" && after !== null) {
      data.x = after.x;
      data.y = after.y;
      if (before !== null) {
        data.base = { x: before.x, y: before.y };
      }
    } else if (action === "update") {
      data.changes = changes ?? {};
      if (before !== null) {
        data.base = Object.fromEntries(Object.keys(changes ?? {}).map((field) => [field, fieldOf(before, field) ?? null]));
      }
    } else if (action === "delete") {
      const others = [...new Set(leaving)].filter((other) => other !== id).slice(0, MAX_LEAVING);
      if (others.length > 0) {
        data.with = others;
      }
      if (before !== null) {
        data.base = before;
      }
    }
    this.changed();
    this.dispatch(`objects.${action}`, data, { target: null, writes: new Map(), object: { set, id, after, changes, step, action, before, resent } });
  }

  /**
   * Sends an operation and settles it when the server answers.
   *
   * @param kind - the operation's kind
   * @param data - the payload
   * @param pending - the pending record
   */
  private dispatch(kind: string, data: LiveJson, pending: Pending): void {
    this.pending.push(pending);
    pending.id ??= stableId();
    pending.kind = kind;
    pending.data = data;
    pending.made ??= this.bridge.clock.now();
    pending.late = pending.late === true || !this.online();
    if (pending.object !== null) {
      this.noteObject(pending);
    } else {
      this.noteOutbox(pending);
    }
    pending.attempts = 0;
    if (pending.seq === undefined) {
      this.sequence += 1;
      pending.seq = this.sequence;
    }
    const seq = pending.seq;
    // An undo or a redo writes only where its step still stands, so it never stands for an earlier operation's cells.
    if (pending.target !== null && takenBack(data) === null) {
      pending.over = this.beneath(pending);
      const keys = cellsOfWrites(pending.writes).map((cell) => `${pending.target ?? ""}|${cell.key}`);
      for (const key of keys) {
        this.lastUndos.delete(key);
        this.lastWrites.set(key, Math.max(seq, this.lastWrites.get(key) ?? 0));
      }
      this.recentWrites.push({ seq, keys });
    } else if (pending.target !== null) {
      this.sentBack.add(pending);
      cellsOfWrites(pending.writes).forEach(({ key }) => this.lastUndos.set(`${pending.target ?? ""}|${key}`, strokeOf(data)));
      if (this.lastUndos.size > MAX_LAST_UNDOS) {
        this.lastUndos.clear();
      }
    }
    const state = this.strokeStates.get(strokeOf(data));
    if (state !== undefined) {
      state.open += 1;
    }
    const send = (): void => {
      const stream = this.stream;
      const answer: Promise<LiveAck> = stream === null ? Promise.resolve({ status: "rejected", reason: "offline" }) : stream.send(kind, this.onWire(pending, data), pending.id, { late: pending.late === true });
      void answer.then((ack) => this.settle(pending, ack));
    };
    // While an earlier operation waits out a `busy` answer or waits for the connection, this one waits behind it: the
    // server applies a person's operations in the order they arrive, so an undo, a restore or the next stroke must
    // never overtake a slice.
    if (this.retrying > 0 || this.waiting.length > 0 || (this.held[0]?.seq ?? Infinity) < seq) {
      const at = this.held.findIndex((other) => other.seq > seq);
      this.held.splice(at < 0 ? this.held.length : at, 0, { seq, send });
    } else {
      send();
    }
  }

  /**
   * Lists the person's undos and redos on their way that an operation paints over: the waiting ones, and the sent ones
   * without an answer.
   *
   * @param pending - the operation
   * @returns the undos and redos made before it that share a chunk with it, in order
   */
  private beneath(pending: Pending): Beneath[] {
    const earlier = (other: Pending): boolean => other.target === pending.target && (other.seq ?? 0) < (pending.seq ?? 0) && [...other.writes.keys()].some((chunk) => pending.writes.has(chunk));
    const waiting = this.reverts.filter(({ shown }) => earlier(shown)).map(({ entry, shown }) => ({ seq: shown.seq ?? 0, taken: entry }));
    const sent = [...this.sentBack].filter(earlier).flatMap((other) => {
      const taken = takenBack(other.data);
      return taken === null ? [] : [{ seq: other.seq ?? 0, taken }];
    });
    return [...waiting, ...sent].sort((left, right) => left.seq - right.seq).map(({ seq, taken }) => ({
      stroke: taken.stroke,
      cells: taken.cells,
      covered: new Set(cellsOfWrites(pending.writes).filter(({ key }) => (this.lastWrites.get(`${pending.target ?? ""}|${key}`) ?? 0) > seq).map(({ key }) => key)),
    }));
  }

  /**
   * Sends the operations held back behind a `busy` one or one waiting for the connection, in order, once none waits
   * any more.
   */
  private releaseHeld(): void {
    while (this.retrying === 0 && this.waiting.length === 0 && !this.closed && this.held.length > 0) {
      this.held.shift()?.send();
    }
  }

  /**
   * Returns the payload of a grid operation as it goes on the wire: one sent a while after it was made, as after a
   * time offline or from the outbox of a page gone, names its `age` in milliseconds, so the server tells everyone who
   * painted its cells since it was made, however long ago that is. One painted over an undo on its way names the stroke
   * that undo takes back, one of a page gone those that page took back, and the server answers where it found them.
   *
   * @param pending - the operation
   * @param data - its payload
   * @returns the payload to send
   */
  private onWire(pending: Pending, data: LiveJson): LiveJson {
    const age = pending.made === undefined ? 0 : Math.floor(this.bridge.clock.now() - pending.made);
    if (pending.target === null || typeof data !== "object" || data === null || Array.isArray(data)) {
      return data;
    }
    const own = [...new Set([...(pending.undone ?? []), ...(pending.over ?? []).map(({ stroke }) => stroke)])].slice(-MAX_OWN);
    pending.asked = own;
    return { ...(data as Readonly<Record<string, LiveJson>>), ...(age < LATE_MS ? {} : { age }), ...(own.length === 0 ? {} : { own }) };
  }

  /**
   * Keeps an operation that waited for a connection longer than the channel waits, or whose answer was lost: it stays
   * pending and shown, in its place in the order, and goes out again once the connection stands. Every later operation
   * waits behind it.
   *
   * @param pending - the operation
   */
  private wait(pending: Pending): void {
    const seq = pending.seq ?? 0;
    const at = this.waiting.findIndex((other) => (other.seq ?? 0) > seq);
    this.waiting.splice(at < 0 ? this.waiting.length : at, 0, pending);
    if (this.online()) {
      this.flushWaiting();
    }
  }

  /**
   * Sends the waiting operations again, oldest first, then the ones held back behind them.
   *
   * @remarks
   * Each goes out under its own id, so one that had landed changes nothing more and gets its first answer, whatever it
   * says now. The cells a later operation writes as well are left out, also where that leaves none: the answer still
   * tells whether it had landed. A rectangle goes out whole, as its parts would need ids the server does not know. An
   * operation that waits again (the connection dropped once more) goes back to the waiting ones.
   */
  private flushWaiting(): void {
    const reduced = new Map<string, Set<string>>();
    while (this.waiting.length > 0 && !this.closed) {
      const pending = this.waiting.shift() as Pending;
      if (this.pending.includes(pending)) {
        const parts = pending.kind === "grid.set" ? this.resendOf(pending, true) : [];
        if (parts.length === 1) {
          const target = pending.target ?? "";
          pending.writes.forEach((_, chunk) => reduced.set(target, (reduced.get(target) ?? new Set()).add(chunk)));
          this.takeResend(pending, parts);
        }
        this.sendAgain(pending, "closed");
      }
    }
    reduced.forEach((chunks, target) => {
      this.refreshChunks(target, [...chunks]);
    });
    this.releaseHeld();
  }

  /**
   * Sends an operation again, under the id it has.
   *
   * @param pending - the operation
   * @param without - the reason it counts as rejected for without a stream
   */
  private sendAgain(pending: Pending, without: string): void {
    const answer: Promise<LiveAck> = this.stream === null
      ? Promise.resolve({ status: "rejected", reason: without })
      : this.stream.send(pending.kind ?? "", this.onWire(pending, pending.data ?? null), pending.id, { late: pending.late === true });
    void answer.then((next) => this.settle(pending, next));
  }

  /**
   * Tells whether the connection stands.
   *
   * @returns `true` when the channel is online, or tells no status
   */
  private online(): boolean {
    const live = this.live;
    return live !== null && (typeof live.status !== "function" || live.status() === "online");
  }

  /**
   * Once the connection stands again: reads again what failed to read or was read without it, and sends the waiting
   * operations. What is under way when it goes is late from then on.
   */
  private connectionChanged(): void {
    if (this.closed) {
      return;
    }
    if (!this.online()) {
      this.pending.forEach((pending) => (pending.late = true));
      return;
    }
    let failed = false;
    for (const grid of this.grids.values()) {
      for (const key of grid.failed) {
        failed = true;
        grid.loading.set(key, []);
      }
      grid.failed.clear();
    }
    // A bucket whose read failed is neither loaded nor being read: it is read again where it is still wanted.
    for (const objects of this.objectLayers.values()) {
      for (const region of objects.wants.values()) {
        const area = region === null ? null : clampedArea(region, bucketOf);
        for (let bucketY = area?.y ?? 0; area !== null && bucketY < area.y + area.height; bucketY++) {
          for (let bucketX = area.x; bucketX < area.x + area.width; bucketX++) {
            const key = `${String(bucketX)},${String(bucketY)}`;
            if (!objects.loaded.has(key) && !objects.loading.has(key)) {
              objects.loading.add(key);
              failed = true;
            }
          }
        }
      }
    }
    if (failed || this.readUnsubscribed) {
      this.readUnsubscribed = false;
      this.reloadAll();
    }
    if (this.waiting.length > 0) {
      this.flushWaiting();
    }
  }

  /**
   * Notes an operation in the outbox in the storage, so a page that goes away before the server answered it
   * leaves it to the next page of the person. A storage that cannot keep it is said once, as a quiet notice.
   *
   * @param pending - the operation
   */
  private noteOutbox(pending: Pending): void {
    if (this.outbox === null || pending.kind === undefined || pending.data === undefined) {
      return;
    }
    const op: OutboxOp = { ...(pending.id === undefined ? {} : { id: pending.id }), kind: pending.kind, data: pending.data, ...(pending.made === undefined ? {} : { made: pending.made }), ...(pending.object === null || pending.object.before === null ? {} : { before: pending.object.before }) };
    this.writeFirst(() => (pending.outbox = this.outbox?.put(op) ?? undefined) !== undefined);
    if (pending.outbox === undefined) {
      this.tellOutboxFull(pending.object === null ? "outboxFull" : "undoNotKept");
    }
  }

  /**
   * Says once, as a quiet notice, that the storage is full.
   *
   * @param key - the text: what is lost with the page, the painting not sent yet, that still to decide or only an undo
   */
  private tellOutboxFull(key: "outboxFull" | "undoNotKept" | "coveredNotKept"): void {
    if (!this.toldOutbox.has(key)) {
      this.toldOutbox.add(key);
      this.bridge.toast({ kind: "info", message: liveText(this.bridge, key) });
    }
  }

  /**
   * Removes an answered operation from the outbox.
   *
   * @param pending - the operation
   */
  private settleOutbox(pending: Pending): void {
    const key = pending.outbox;
    if (key === undefined) {
      return;
    }
    pending.outbox = undefined;
    this.outbox?.remove(key);
  }

  /**
   * Takes over the painting and the undone object edits that pages of the person left unsent, when the page went away (reloaded, closed or
   * crashed) before the server answered it, and sends it, oldest first, as this model's own operations.
   *
   * @remarks
   * The operations go out as they were made and under the ids they had, so one the server has already changes nothing;
   * whoever's cells the others paint over within the server's time for notices is told. A tab that only reads takes
   * nothing over; it does once it writes.
   *
   * @returns a promise that settles once the operations were sent
   */
  private async adopt(): Promise<void> {
    if (this.outbox === null || this.closed || this.reading || this.adopting) {
      return;
    }
    this.adopting = true;
    let taken: readonly OutboxOp[];
    try {
      const orphans = await this.outbox.takeOrphans();
      taken = orphans.ops;
      if (orphans.later && this.adoptLater === null && !this.closed) {
        // A page whose lease has not lapsed yet, as right after a reload without Web Locks: look again once it has.
        this.adoptLater = this.bridge.clock.schedule(() => {
          this.adoptLater = null;
          void this.adopt();
        }, OUTBOX_LEASE_MS);
      }
    } finally {
      this.adopting = false;
    }
    if (this.closed || this.reading) {
      // Closed or made a reader meanwhile: the operations are stored again, for the page that writes next.
      for (const op of taken) {
        this.outbox.put(op);
      }
      return;
    }
    taken = joinReverts(taken);
    // A slice sent again was stored anew, after the undo of its stroke maybe: it goes before that undo again.
    const undone = new Map(taken.map((op, at) => [op.reverts ?? "", at - 0.5]));
    const place = new Map(taken.map((op, at) => [op, op.reverts === undefined ? Math.min(at, undone.get(strokeOf(op.data)) ?? at) : at]));
    taken = [...taken].sort((left, right) => (place.get(left) ?? 0) - (place.get(right) ?? 0));
    const writers = new Map<string, Writer>();
    const reverted = taken.flatMap(({ reverts }) => (reverts === undefined ? [] : [reverts]));
    for (const op of taken) {
      const data = op.data;
      if (typeof data !== "object" || data === null || Array.isArray(data)) {
        continue;
      }
      const payload = data as Readonly<Record<string, LiveJson>>;
      const object = adoptedObject(op, payload);
      if (object !== null) {
        this.dispatch(op.kind, data, { target: null, writes: new Map(), object, byId: true, adopted: true, ...(op.id === undefined ? {} : { id: op.id }), ...(op.made === undefined ? {} : { made: op.made }) });
        this.refreshObject(object.set, object.id);
        continue;
      }
      const writes = typeof payload.part === "string" && typeof payload.layer === "string" ? gridWrites(op.kind, payload) : null;
      if (writes === null) {
        continue;
      }
      const target = `${String(payload.part)}/${String(payload.layer)}`;
      if (op.reverts !== undefined) {
        this.adoptRevert(op.reverts, data, writers);
      }
      const writer: Writer = { stroke: strokeOf(data), back: op.reverts !== undefined || takenBack(data) !== null };
      cellsOfWrites(writes).forEach(({ key }) => writers.set(`${target}|${key}`, writer));
      if (op.reverts !== undefined) {
        continue;
      }
      this.dispatch(op.kind, data, { target, writes, object: null, late: true, undone: reverted, ...(op.id === undefined ? {} : { id: op.id }), ...(op.made === undefined ? {} : { made: op.made }) });
      this.refreshChunks(target, [...writes.keys()]);
    }
    for (const op of taken) {
      // An undo whose stroke was answered already has nothing left to wait for.
      this.strokeSettled(op.reverts ?? "");
    }
    if (taken.length > 0) {
      this.changed();
    }
  }

  /**
   * Forgets the cells of operations older than every open one, so {@link lastWrites} stays small.
   */
  private forgetSettledWrites(): void {
    const open = this.pending.reduce((least, pending) => Math.min(least, pending.seq ?? Infinity), Infinity);
    while (this.recentWrites.length > 0 && (this.recentWrites[0]?.seq ?? Infinity) < open) {
      const done = this.recentWrites.shift();
      for (const key of done?.keys ?? []) {
        if (this.lastWrites.get(key) === done?.seq) {
          this.lastWrites.delete(key);
        }
      }
    }
  }

  /**
   * Prepares the resend of an operation: cells a later operation of this model writes as well are left out, since the
   * later write is what the person meant last, and the operation went out before it once already. A slice keeps its
   * other cells; a rectangle is split around such cells ({@link splitRectangle}), however large it is.
   *
   * @param pending - the operation
   * @param ask - whether a slice of which nothing is left goes out empty, to learn whether it had landed
   * @returns the kinds and payloads to send, in order; empty when nothing of it is left to send
   */
  private resendOf(pending: Pending, ask = false): { readonly kind: string; readonly data: LiveJson }[] {
    const kind = pending.kind ?? "";
    const data = pending.data ?? null;
    if (pending.target === null || typeof data !== "object" || data === null || Array.isArray(data)) {
      return [{ kind, data }];
    }
    const seq = pending.seq ?? 0;
    const target = pending.target;
    const later = (key: string): boolean => (this.lastWrites.get(`${target}|${key}`) ?? 0) > seq;
    const cells = cellsOfWrites(pending.writes);
    if (!cells.some((cell) => later(cell.key))) {
      return [{ kind, data }];
    }
    const payload = data as Readonly<Record<string, LiveJson>>;
    const base = { part: payload.part ?? null, layer: payload.layer ?? null, stroke: payload.stroke ?? null, ...(payload.undoes === undefined ? {} : { undoes: payload.undoes }), ...(payload.redo === undefined ? {} : { redo: payload.redo }), ...(payload.seen === undefined ? {} : { seen: payload.seen }) };
    if (kind === "grid.set") {
      // An undo's expected values stay with their cells.
      const listed = Array.isArray(payload.cells) ? payload.cells : [];
      const expected = Array.isArray(payload.expect) ? payload.expect : null;
      const keptCells: LiveJson[] = [];
      const keptExpect: LiveJson[] = [];
      for (let at = 0; at + 2 < listed.length; at += 3) {
        if (!later(`${String(listed[at])},${String(listed[at + 1])}`)) {
          keptCells.push(listed[at] ?? 0, listed[at + 1] ?? 0, listed[at + 2] ?? 0);
          if (expected !== null) {
            keptExpect.push(expected[at / 3] ?? 0);
          }
        }
      }
      return keptCells.length === 0 && !ask ? [] : [{ kind, data: { ...base, cells: keptCells, ...(expected === null ? {} : { expect: keptExpect }) } }];
    }
    const { x, y, width, height } = payload;
    if (typeof x !== "number" || typeof y !== "number" || typeof width !== "number" || typeof height !== "number") {
      return [{ kind, data }];
    }
    const value = kind === "grid.fill" && typeof payload.value === "number" ? payload.value : 0;
    return splitRectangle({ x, y, width, height }, kind, value, (column, row) => later(`${String(column)},${String(row)}`))
      .map((part) => ({ kind: part.kind, data: { ...base, ...part.payload } }));
  }

  /**
   * Makes an operation that is sent again into the operations of its resend: the first takes its place, the others
   * follow it in the pending list with the same place in the order, its attempts and its stroke, so each is answered,
   * retried, confirmed or refused on its own, and the stroke settles once every one is answered. The cells left out
   * are no longer the operation's: no acknowledgment confirms them, and the caller shows their chunks again from what
   * the server confirmed and the later operations. The first keeps the operation's id; the others, which only a
   * `busy` answer brings about, so nothing landed, get ids the outbox keeps with them.
   *
   * @param pending - the operation
   * @param parts - the kinds and payloads of the resend, from {@link LivePartsModel.resendOf}
   * @returns the operations to send, in order; empty when nothing is left to send
   */
  private takeResend(pending: Pending, parts: readonly { readonly kind: string; readonly data: LiveJson }[]): Pending[] {
    const target = pending.target;
    // The first part takes the operation's place and payload, so whether the payload changed is decided before.
    const original = pending.data;
    const operations = parts.map((part, at): Pending => {
      const operation: Pending = at === 0 ? pending : { id: stableId(), target, writes: new Map(), object: null, attempts: pending.attempts ?? 0, seq: pending.seq ?? 0, retrying: true, late: pending.late === true, ...(pending.made === undefined ? {} : { made: pending.made }) };
      operation.kind = part.kind;
      operation.data = part.data;
      operation.over = pending.over;
      operation.under = pending.under;
      return operation;
    });
    const changed = parts.length !== 1 || parts[0]?.data !== original;
    if (target !== null && changed) {
      const before = new Map(pending.writes);
      pending.writes.clear();
      for (const operation of operations) {
        const data = operation.data;
        const payload = typeof data === "object" && data !== null && !Array.isArray(data) ? (data as Readonly<Record<string, LiveJson>>) : {};
        for (const [key, written] of gridWrites(operation.kind ?? "", payload) ?? new Map<string, ChunkWrites>()) {
          operation.writes.set(key, written);
        }
      }
      this.passOn(pending, before, operations);
    }
    if (target !== null && pending.outbox !== undefined && changed) {
      // The outbox keeps what is still to be sent, so a next page never sends the cells left out.
      this.settleOutbox(pending);
      for (const operation of operations) {
        this.noteOutbox(operation);
      }
    }
    const added = operations.slice(1);
    if (added.length > 0) {
      this.pending.splice(this.pending.indexOf(pending) + 1, 0, ...added);
      if (this.sentBack.has(pending)) {
        added.forEach((part) => this.sentBack.add(part));
      }
      this.retrying += added.length;
      const state = this.strokeStates.get(strokeOf(pending.data ?? null));
      if (state !== undefined) {
        state.open += added.length;
      }
    }
    return operations;
  }

  /**
   * Settles a pending operation: an accepted one becomes confirmed, a refused one disappears, and an unknown one is
   * read again. One the channel gave up waiting on (`offline`) and a grid operation whose answer was lost wait for
   * the connection instead and go out again ({@link LivePartsModel.wait}).
   *
   * @param pending - the operation
   * @param ack - the server's answer
   */
  private settle(pending: Pending, ack: LiveAck): void {
    const index = this.pending.indexOf(pending);
    if (index < 0 || this.closed) {
      return;
    }
    if (ack.status === "rejected" && ack.reason === "invalid" && asksToBeSure(pending.data)) {
      // An older server cannot tell which stroke wrote a cell, so what a page gone painted stays as it is stored.
      leaveOut(pending.writes, new Set(cellsOfWrites(pending.writes).map(({ key }) => key)));
      this.settle(pending, { status: "accepted", seq: 0 });
      return;
    }
    // The server's budget is spent for a moment: the operation goes again after a pause, still shown meanwhile, and
    // every later operation waits behind it, so the server applies them in the order they were made.
    if (ack.status === "rejected" && ack.reason === "busy" && (pending.attempts ?? 0) < BUSY_RETRIES && pending.kind !== undefined && pending.data !== undefined) {
      const attempt = pending.attempts ?? 0;
      pending.attempts = attempt + 1;
      if (pending.retrying !== true) {
        pending.retrying = true;
        this.retrying += 1;
      }
      // What it leaves out is decided now: everything painted later that may have gone out already did.
      const chunks = [...pending.writes.keys()];
      const operations = this.takeResend(pending, this.resendOf(pending));
      if (pending.target !== null) {
        this.refreshChunks(pending.target, chunks);
      }
      if (operations.length === 0) {
        this.settle(pending, { status: "accepted", seq: 0 });
        return;
      }
      this.bridge.clock.schedule(() => {
        if (!this.closed) {
          operations.filter((operation) => this.pending.includes(operation)).forEach((operation) => this.sendAgain(operation, "offline"));
        }
      }, Math.min(4000, BUSY_FIRST_MS * 2 ** attempt));
      return;
    }
    if (pending.retrying === true) {
      pending.retrying = false;
      this.retrying -= 1;
    }
    // The channel stopped waiting for a connection, or lost the answer: the operation is still the person's, so it
    // stays shown and goes out again once the connection stands. The server knows a slice it has by its id; another
    // object edit whose fate is unknown is held against what a read shows instead.
    if (this.stream !== null && ((ack.status === "rejected" && ack.reason === "offline") || (ack.status === "unknown" && (pending.target !== null || pending.byId === true)))) {
      this.wait(pending);
      return;
    }
    if (ack.status === "accepted" && pending.target !== null) {
      this.leaveKept(pending, ack.data);
      this.takeCovered(pending, ack.data);
    } else if (ack.status === "rejected" && pending.target !== null) {
      this.keepRefused(pending, ack.reason);
    }
    const stroke = strokeOf(pending.data ?? null);
    const state = this.strokeStates.get(stroke);
    if (state !== undefined) {
      state.open = Math.max(0, state.open - 1);
      const seq = pending.seq ?? 0;
      if (ack.status === "accepted") {
        for (const cell of cellsOfWrites(pending.writes)) {
          if ((state.accepted.get(cell.key)?.seq ?? 0) < seq) {
            state.accepted.set(cell.key, { seq, value: cell.value });
          }
          state.refused.delete(cell.key);
          const known = state.adopted === true ? state.entry?.cells.get(cell.key) : undefined;
          if (known !== undefined) {
            const { sure, ...rest } = known;
            state.entry?.cells.set(cell.key, ack.repeated === true ? { ...rest, sure: sure ?? stroke } : rest);
          }
        }
        // What was painted after a waiting undo stands above it, also once the server has it.
        const painted = new Set(this.reverts.some(({ shown }) => shown.target === pending.target && (shown.seq ?? 0) < seq) ? cellsOfWrites(pending.writes).map(({ key }) => key) : []);
        this.reverts.filter(({ shown }) => painted.size > 0 && shown.target === pending.target && (shown.seq ?? 0) < seq).forEach(({ shown }) => leaveOut(shown.writes, painted));
        this.takeBefore(state, pending, ack.data);
      } else if (ack.status === "rejected") {
        state.failed = true;
        state.reasons.add(ack.reason);
        // The refused cells were never written. Where a later slice wrote a cell again, that slice decides; where an
        // earlier accepted slice wrote it, the step keeps that value; otherwise the step forgets the cell, so an undo
        // or a rollback never writes what the server never took.
        if (state.entry !== null && pending.target !== null) {
          for (const cell of cellsOfWrites(pending.writes)) {
            if ((state.lastSlice.get(cell.key) ?? 0) > seq) {
              continue;
            }
            const taken = state.accepted.get(cell.key);
            const known = state.entry.cells.get(cell.key);
            if (taken !== undefined && known !== undefined) {
              state.entry.cells.set(cell.key, { ...known, after: taken.value });
            } else {
              state.entry.cells.delete(cell.key);
              state.refused.add(cell.key);
            }
          }
        }
      }
    }
    this.pending.splice(index, 1);
    this.sentBack.delete(pending);
    this.settleInflight(pending);
    this.settleOutbox(pending);
    this.saveCovered();
    this.forgetSettledWrites();
    if (ack.status === "rejected") {
      this.giveBackObject(pending, ack.reason);
    }
    if (ack.status === "accepted") {
      // What landed before its answer was lost came with the operations caught up on or with a read, and others may have
      // changed it since.
      if (pending.target !== null) {
        const grid = this.grids.get(pending.target);
        if (grid !== undefined && ack.repeated !== true) {
          for (const [key, writes] of pending.writes) {
            this.confirmWrites(grid, key, writes);
          }
        }
      } else if (pending.object !== null) {
        const { id, set } = pending.object;
        this.pending.filter((other) => other.object?.id === id && other.object.set === set && (other.seq ?? 0) < (pending.seq ?? 0)).forEach((other) => (other.overtaken = true));
        this.objectsChanged();
        const objects = this.objectLayers.get(pending.object.set);
        if (objects !== undefined) {
          // The acknowledgment carries the object as the server stored it, which may differ from what was sent.
          // That of a repeat carries it as it is now, `null` once it is gone: others may have changed it since.
          const echo = ack.data;
          const told = typeof echo === "object" && echo !== null && !Array.isArray(echo) && "object" in echo;
          const stored = told ? (echo as Readonly<Record<string, LiveJson>>).object : pending.object.after;
          const data: Record<string, LiveJson> = { id: pending.object.id };
          if (stored !== null && stored !== undefined) {
            data.object = stored;
          }
          const step = pending.object.step;
          // What a repeat tells may be someone else's: an undo is held against what this person wrote.
          if (ack.repeated !== true && step !== null && step.after !== null && typeof stored === "object" && stored !== null && !Array.isArray(stored)) {
            // Only what this edit wrote: a colleague's value of another field is none of the step's, so taking the
            // step back leaves it.
            const { action, changes } = pending.object;
            const wrote = action === "move" ? ["x", "y"] : action === "update" ? Object.keys(changes ?? {}) : null;
            step.after = wrote === null ? (stored as LiveObject) : mergeChanges(step.after, Object.fromEntries(wrote.map((field) => [field, fieldOf(stored as LiveObject, field) ?? null]))) as LiveObject;
          }
          this.rememberSaved(pending, ack.repeated === true && stored !== null ? pending.object.after : stored);
          const kind = stored === null || stored === undefined ? "objects.delete" : "objects.create";
          // Without the object, a repeat only says that the edit landed once; what holds now came with a read since.
          if (ack.repeated !== true || told) {
            if (objects.loading.size > 0) {
              objects.buffered.push({ kind, data });
            }
            this.applyRemoteObject(objects, kind, data);
          }
        }
      }
    } else if (ack.status === "rejected" && pending.object !== null && this.hold(pending, ack.reason, stroke)) {
      // Held for the person's decision: not a refusal to report, but for what an undo or a redo had to leave.
      this.refreshPending(pending);
      this.releaseHeld();
      if (pending.partly === true) {
        this.refusedValue = ack.reason;
        this.reportRefused(pending, ack.reason);
      }
      return;
    } else if (ack.status === "rejected") {
      this.refusedValue = ack.reason;
    } else {
      // Nobody knows whether the server stored it: what it did is held until a read shows the object holding it.
      this.holdUnknown(pending, stroke);
      this.reloadAll();
    }
    this.refreshPending(pending);
    if (state !== undefined) {
      this.strokeSettled(stroke);
    }
    this.releaseHeld();
    if (ack.status === "rejected") {
      this.reportRefused(pending, ack.reason);
    }
  }

  /**
   * Tells the listeners that the server refused an operation.
   *
   * @param pending - the operation
   * @param reason - the server's reason
   */
  private reportRefused(pending: Pending, reason: string): void {
    const target = pending.target ?? pending.object?.set ?? "";
    const refused: LiveRefusal = {
      cells: cellsOfWrites(pending.writes).map((cell): GridCell => [cell.x, cell.y, cell.value]),
      object: pending.object === null || pending.object.after === null ? null : { id: pending.object.id, value: pending.object.after },
      kept: pending.kept === true,
    };
    for (const listener of [...this.refusalListeners]) {
      listener(target, reason, refused);
    }
  }

  /**
   * Shows again what a settled operation touched: what the server confirmed, with the remaining pending operations
   * laid over it.
   *
   * @param settled - the settled operation
   */
  private refreshPending(settled: Pending): void {
    if (settled.target !== null) {
      this.refreshChunks(settled.target, [...settled.writes.keys()]);
    } else if (settled.object !== null) {
      this.refreshObject(settled.object.set, settled.object.id);
    }
    this.changed();
  }

  /**
   * Recomputes shown chunks from the confirmed cells and the pending writes.
   *
   * @param target - the grid's `part/layer`
   * @param keys - the chunk keys
   */
  private refreshChunks(target: string, keys: readonly string[]): void {
    const grid = this.grids.get(target);
    if (grid === undefined) {
      return;
    }
    const changed: string[] = [];
    for (const key of keys) {
      const confirmed = grid.confirmed.get(key);
      if (confirmed === undefined) {
        continue;
      }
      const shown = confirmed.slice();
      for (const pending of this.pending) {
        if (pending.target === target) {
          const writes = pending.writes.get(key);
          if (writes !== undefined) {
            applyWrites(shown, writes);
          }
        }
      }
      grid.shown.set(key, shown);
      changed.push(key);
    }
    this.emitChunks(target, changed);
  }

  /**
   * Recomputes a shown object from the confirmed one and the pending operations on it.
   *
   * @param set - the object layer's `part/layer`
   * @param id - the object's id
   */
  private refreshObject(set: string, id: string): void {
    this.refreshObjects(set, [id]);
  }

  /**
   * Recomputes several shown objects of one layer at once, copying the shown map a single time.
   *
   * @remarks
   * A layer of a large map holds a hundred thousand objects or more; recomputing them one by one, each with its own
   * copy of the map, made reading a whole layer quadratic. Only the objects a read or an eviction touched are passed.
   *
   * @param set - the object layer's `part/layer`
   * @param ids - the objects' ids
   */
  private refreshObjects(set: string, ids: Iterable<string>): void {
    const objects = this.objectLayers.get(set);
    if (objects === undefined) {
      return;
    }
    let shown: Map<string, LiveObject> | null = null;
    for (const id of ids) {
      let value: LiveObject | null = objects.confirmed.get(id) ?? null;
      for (const pending of this.pending) {
        if (pending.object !== null && pending.object.set === set && pending.object.id === id && pending.overtaken !== true) {
          value = pending.object.after;
        }
      }
      if (shown === null) {
        shown = new Map(objects.shown);
        this.counts.shownCopies++;
      }
      if (value === null) {
        shown.delete(id);
      } else {
        shown.set(id, value);
      }
    }
    if (shown !== null) {
      objects.shown = shown;
    }
    this.settleHeld(set, ids);
  }

  /**
   * Handles an event of the live stream.
   *
   * @param event - the event
   */
  private receive(event: LiveStreamEvent): void {
    if (this.closed) {
      return;
    }
    if (event.type === "resync") {
      for (const listener of [...this.resyncListeners]) {
        listener(event.keys ?? null);
      }
      this.objectsChanged();
      if (event.keys === undefined) {
        this.reloadAll();
      } else {
        this.reloadKeys(event.keys);
      }
      return;
    }
    if (event.type === "refused") {
      this.refusedValue = "not-found";
      this.changed();
      return;
    }
    if (event.type === "notice") {
      if (event.kind.startsWith("grid.")) {
        this.noticeOf(event.by, event.data);
      }
      return;
    }
    if (event.type !== "op") {
      return;
    }
    const op = event.op;
    const data = op.data;
    if (typeof data !== "object" || data === null || Array.isArray(data)) {
      return;
    }
    const record = data as Readonly<Record<string, LiveJson>>;
    const part = record.part;
    const layer = record.layer;
    if (typeof part !== "string" || typeof layer !== "string") {
      return;
    }
    if (op.kind.startsWith("grid.")) {
      const grid = this.grids.get(`${part}/${layer}`);
      if (grid !== undefined) {
        this.applyRemoteGrid(grid, op, record);
      }
    } else if (op.kind.startsWith("objects.")) {
      if (typeof record.id === "string") {
        this.changedBy.set(`${part}/${layer}\n${record.id}`, op.by);
        this.noticeReplaced(part, layer, record.id, record, op);
      }
      this.objectsChanged();
      const objects = this.objectLayers.get(`${part}/${layer}`);
      if (objects !== undefined) {
        if (objects.loading.size > 0) {
          objects.buffered.push({ kind: op.kind, data: record });
        }
        this.applyRemoteObject(objects, op.kind, record);
      }
    }
    this.changed();
  }

  /**
   * Applies another person's grid operation to the loaded chunks, and keeps it for the chunks being read.
   *
   * @param grid - the layer
   * @param op - the operation
   * @param data - its payload
   */
  private applyRemoteGrid(grid: GridLayer, op: LiveOp, data: Readonly<Record<string, LiveJson>>): void {
    const writes = gridWrites(op.kind, data);
    if (writes === null) {
      return;
    }
    const rev = typeof data.rev === "number" ? data.rev : 0;
    this.contact = Math.max(this.contact, rev);
    this.heard = Math.max(this.heard, rev);
    for (const [key, chunk] of writes) {
      this.confirmWrites(grid, key, { ...chunk, rev });
      // A chunk being read again, or whose read failed, misses what the stream did not bring, so a read says what it shows.
      if (!grid.loading.has(key) && !grid.failed.has(key) && grid.confirmed.has(key)) {
        grid.versions.set(key, Math.max(rev, grid.versions.get(key) ?? 0));
      }
    }
    this.refreshChunks(`${grid.part}/${grid.layer}`, [...writes.keys()]);
  }

  /**
   * Takes confirmed writes into a chunk: into its confirmed cells when loaded, kept for it when it is being read, so a
   * read served before them cannot lose them. The caller shows the chunk again.
   *
   * @param grid - the layer
   * @param key - the chunk's key
   * @param writes - the writes
   */
  private confirmWrites(grid: GridLayer, key: string, writes: ChunkWrites): void {
    const loading = grid.loading.get(key);
    if (loading !== undefined) {
      loading.push(writes);
    }
    const confirmed = grid.confirmed.get(key);
    if (confirmed !== undefined) {
      applyWrites(confirmed, writes);
    }
  }

  /**
   * Applies another person's object operation; every operation but a deletion carries the object as stored.
   *
   * @param objects - the layer
   * @param kind - the operation's kind
   * @param data - its payload
   * @param touched - gathers the id to recompute later with others, as a replay of many operations does; without it the
   *   shown object is recomputed at once
   */
  private applyRemoteObject(objects: ObjectLayer, kind: string, data: Readonly<Record<string, LiveJson>>, touched?: Set<string>): void {
    const id = data.id;
    if (typeof id !== "string") {
      return;
    }
    const object = data.object;
    if (kind === "objects.delete" || typeof object !== "object" || object === null || Array.isArray(object)) {
      objects.confirmed.delete(id);
    } else {
      const value = object as LiveObject;
      const bucket = `${bucketOf(value.x)},${bucketOf(value.y)}`;
      if (objects.loaded.has(bucket)) {
        objects.confirmed.set(id, value);
      } else {
        objects.confirmed.delete(id);
      }
    }
    if (touched === undefined) {
      this.refreshObject(`${objects.part}/${objects.layer}`, id);
    } else {
      touched.add(id);
    }
  }

  /**
   * Gathers the notices that someone's stroke painted over this person's cells, one toast per stroke.
   *
   * @remarks
   * The server sends such a notice to the person painted over and to nobody else.
   *
   * @param by - who painted
   * @param data - the notice: grid kind, layer, stroke, count and box
   */
  private noticeOf(by: LivePerson, data: LiveJson): void {
    if (typeof data !== "object" || data === null || Array.isArray(data)) {
      return;
    }
    const notice = data as Readonly<Record<string, LiveJson>>;
    const { part, layer, stroke, cells, x, y, width, height } = notice;
    if (typeof part !== "string" || typeof layer !== "string" || typeof cells !== "number" || typeof x !== "number" || typeof y !== "number" || typeof width !== "number" || typeof height !== "number") {
      return;
    }
    // Keyed by participant: an agent's strokes are told apart from its person's, and named as the agent's.
    const key = `${by.participant ?? by.id}/${String(stroke)}`;
    const gathered = this.notices.get(key);
    const region = gathered === undefined ? { x, y, width, height } : union(gathered.notice.region, { x, y, width, height });
    const next: PaintedOverNotice = { by, part, layer, cells: (gathered?.notice.cells ?? 0) + cells, region };
    if (gathered !== undefined) {
      gathered.cancel();
    }
    this.notices.set(key, { notice: next, cancel: this.bridge.clock.schedule(() => this.showNotice(key), NOTICE_GATHER_MS) });
  }

  /**
   * Shows the gathered notice of one stroke as a quiet toast.
   *
   * @param key - the notice's `person/stroke`
   */
  private showNotice(key: string): void {
    const gathered = this.notices.get(key);
    this.notices.delete(key);
    if (gathered === undefined || this.closed) {
      return;
    }
    const { notice } = gathered;
    // An agent is named with its person ("Gärtner (for Mira)"), so the person knows it was a bot, not a colleague.
    const person = notice.by.displayName === "" ? liveText(this.bridge, "someone") : actorName(notice.by, this.bridge.language(), { honorific: true });
    const handlers = [...this.showHandlers.values()];
    const show = handlers[handlers.length - 1];
    this.bridge.toast({
      kind: "info",
      message: liveText(this.bridge, "paintedOver", { person, count: notice.cells }),
      ...(show === undefined ? {} : { action: { label: liveText(this.bridge, "show"), run: () => show(notice) } }),
    });
  }

  /**
   * Reads every loaded chunk and bucket again, after the stream missed operations or one's answer was lost.
   */
  private reloadAll(): void {
    for (const grid of this.grids.values()) {
      for (const key of [...grid.confirmed.keys(), ...grid.loading.keys()]) {
        this.reloadChunk(grid, key);
      }
    }
    for (const objects of this.objectLayers.values()) {
      for (const key of [...objects.loaded, ...objects.loading]) {
        this.reloadBucket(objects, key);
      }
    }
    this.queueRead();
  }

  /**
   * Reads some parts again after they changed outside the live channel; parts not loaded are left alone.
   *
   * @param keys - the part keys
   */
  private reloadKeys(keys: readonly string[]): void {
    for (const key of keys) {
      for (const grid of this.grids.values()) {
        const at = coordinatesOf(key, `${grid.part}/${grid.layer}/`);
        if (at !== null && (grid.confirmed.has(`${at[0]},${at[1]}`) || grid.loading.has(`${at[0]},${at[1]}`))) {
          this.reloadChunk(grid, `${at[0]},${at[1]}`);
        }
      }
      for (const objects of this.objectLayers.values()) {
        const at = coordinatesOf(key, `${objects.part}/${objects.layer}/`);
        if (at !== null && (objects.loaded.has(`${at[0]},${at[1]}`) || objects.loading.has(`${at[0]},${at[1]}`))) {
          this.reloadBucket(objects, `${at[0]},${at[1]}`);
        }
      }
    }
    this.queueRead();
  }

  /**
   * Reads a chunk again; one whose read is under way is read once more after it, since that read may be older.
   *
   * @param grid - the layer
   * @param key - the chunk's key
   */
  private reloadChunk(grid: GridLayer, key: string): void {
    if (grid.loading.has(key)) {
      grid.reread.add(key);
    } else {
      grid.loading.set(key, []);
    }
  }

  /**
   * Reads a bucket again; one whose read is under way is read once more after it.
   *
   * @param objects - the layer
   * @param key - the bucket's key
   */
  private reloadBucket(objects: ObjectLayer, key: string): void {
    if (objects.loading.has(key)) {
      objects.reread.add(key);
    } else {
      objects.loading.add(key);
    }
  }

  /**
   * Drops loaded chunks of a layer beyond {@link MAX_LOADED}, those outside every viewport and without unconfirmed
   * writes, the ones loaded first going first.
   *
   * @param grid - the layer
   */
  private evictGrid(grid: GridLayer): void {
    if (grid.confirmed.size <= MAX_LOADED) {
      return;
    }
    const wanted = [...grid.wants.values()].flatMap((region) => (region === null ? [] : [clampedArea(region, chunkOf)]));
    const target = `${grid.part}/${grid.layer}`;
    for (const key of [...grid.confirmed.keys()]) {
      if (grid.confirmed.size <= MAX_LOADED) {
        return;
      }
      const [x = 0, y = 0] = key.split(",").map(Number);
      const busy = this.pending.some((pending) => pending.target === target && pending.writes.has(key));
      if (!busy && !wanted.some((area) => x >= area.x && x < area.x + area.width && y >= area.y && y < area.y + area.height)) {
        grid.confirmed.delete(key);
        grid.shown.delete(key);
        grid.versions.delete(key);
      }
    }
  }

  /**
   * Drops loaded buckets of an object layer beyond {@link MAX_LOADED}, those outside every viewport going first.
   *
   * @remarks
   * The buckets to drop are chosen first; their objects are then found in one scan of the layer's objects and
   * recomputed with one copy of the shown map, however many buckets go.
   *
   * @param objects - the layer
   */
  private evictObjects(objects: ObjectLayer): void {
    if (objects.loaded.size <= MAX_LOADED) {
      return;
    }
    const wanted = [...objects.wants.values()].flatMap((region) => (region === null ? [] : [clampedArea(region, bucketOf)]));
    const evicted = new Set<string>();
    for (const key of [...objects.loaded]) {
      if (objects.loaded.size <= MAX_LOADED) {
        break;
      }
      const [x = 0, y = 0] = key.split(",").map(Number);
      if (!wanted.some((area) => x >= area.x && x < area.x + area.width && y >= area.y && y < area.y + area.height)) {
        objects.loaded.delete(key);
        evicted.add(key);
      }
    }
    if (evicted.size > 0) {
      this.refreshObjects(`${objects.part}/${objects.layer}`, this.dropObjectsIn(objects, evicted));
    }
  }

  /**
   * Removes the confirmed objects that lie in some buckets of a layer, in one scan of its objects.
   *
   * @param objects - the layer
   * @param buckets - the buckets as `bx,by`
   * @returns the ids of the removed objects
   */
  private dropObjectsIn(objects: ObjectLayer, buckets: ReadonlySet<string>): string[] {
    this.counts.confirmedScans++;
    const dropped: string[] = [];
    // Deleting the entry being visited is safe while iterating a Map, so no copy of the objects is needed.
    for (const [id, object] of objects.confirmed) {
      if (buckets.has(`${bucketOf(object.x)},${bucketOf(object.y)}`)) {
        objects.confirmed.delete(id);
        dropped.push(id);
      }
    }
    return dropped;
  }

  /**
   * Reads the chunks and buckets waiting, in batches, in the next microtask.
   */
  private queueRead(): void {
    if (this.readQueued || this.closed) {
      return;
    }
    this.readQueued = true;
    queueMicrotask(() => {
      this.readQueued = false;
      void this.readWaiting();
    });
  }

  /**
   * Reads the chunks and buckets waiting, up to the read limits per call, until none waits.
   */
  private async readWaiting(): Promise<void> {
    const keys: string[] = [];
    for (const grid of this.grids.values()) {
      for (const key of grid.loading.keys()) {
        keys.push(`${grid.part}/${grid.layer}/${key}`);
      }
    }
    for (const objects of this.objectLayers.values()) {
      for (const key of objects.loading) {
        keys.push(`${objects.part}/${objects.layer}/${key}`);
      }
    }
    const unique = [...new Set(keys)];
    for (let from = 0; from < unique.length; from += PART_LIMITS.maxKeysPerRead) {
      await this.readBatch(unique.slice(from, from + PART_LIMITS.maxKeysPerRead));
    }
  }

  /**
   * Reads one batch of chunks and buckets and takes them in.
   *
   * @param keys - the part keys
   */
  private async readBatch(keys: readonly string[]): Promise<void> {
    const result = await this.bridge.readParts(this.projectId, this.documentId, { keys, head: false });
    if (this.closed) {
      return;
    }
    const incoming = new Map<ObjectLayer, Map<string, unknown>>();
    if (result.kind !== "parts") {
      for (const key of keys) {
        this.takeIn(key, undefined, true, incoming, 0);
      }
      this.changed();
      return;
    }
    if (!this.online()) {
      this.readUnsubscribed = true;
    }
    const version = result.read.summary.version ?? 0;
    this.contact = Math.max(this.contact, version);
    const contents = new Map(result.read.parts.map((part) => [part.key, part.content]));
    const omitted = new Set(result.read.omitted);
    for (const key of keys) {
      if (!omitted.has(key)) {
        this.takeIn(key, contents.get(key), false, incoming, version);
      }
    }
    this.takeInBuckets(incoming);
    this.changed();
    if (omitted.size > 0) {
      this.queueRead();
    }
  }

  /**
   * Takes in one part read: a chunk or a bucket, absent when its content is `undefined`.
   *
   * @param key - the part key
   * @param content - the content, or `undefined` for an absent part
   * @param failed - whether the read failed
   * @param incoming - gathers the buckets read, by layer, for {@link LivePartsModel.takeInBuckets} to take in at once
   * @param version - the document version it was read at
   */
  private takeIn(key: string, content: unknown, failed: boolean, incoming: Map<ObjectLayer, Map<string, unknown>>, version: number): void {
    for (const grid of this.grids.values()) {
      const at = coordinatesOf(key, `${grid.part}/${grid.layer}/`);
      if (at === null) {
        continue;
      }
      const chunkKey = `${at[0]},${at[1]}`;
      const buffered = grid.loading.get(chunkKey);
      if (buffered === undefined) {
        return;
      }
      grid.loading.delete(chunkKey);
      if (grid.reread.delete(chunkKey)) {
        grid.loading.set(chunkKey, []);
        this.queueRead();
        return;
      }
      if (failed) {
        grid.failed.add(chunkKey);
        return;
      }
      let cells: Uint32Array;
      try {
        const text = (content as { readonly cells?: unknown } | undefined)?.cells;
        cells = typeof text === "string" ? decodeGridChunk(text) : new Uint32Array(GRID_CHUNK_CELLS);
      } catch {
        grid.failed.add(chunkKey);
        return;
      }
      grid.confirmed.set(chunkKey, cells);
      grid.versions.set(chunkKey, buffered.reduce((latest, { rev = 0 }) => Math.max(latest, rev), version));
      for (const writes of buffered) {
        applyWrites(cells, writes);
      }
      this.refreshChunks(`${grid.part}/${grid.layer}`, [chunkKey]);
      return;
    }
    for (const objects of this.objectLayers.values()) {
      const at = coordinatesOf(key, `${objects.part}/${objects.layer}/`);
      if (at === null) {
        continue;
      }
      const bucketKey = `${at[0]},${at[1]}`;
      if (!objects.loading.delete(bucketKey)) {
        return;
      }
      if (objects.reread.delete(bucketKey)) {
        objects.loading.add(bucketKey);
        this.queueRead();
        return;
      }
      if (failed) {
        return;
      }
      let buckets = incoming.get(objects);
      if (buckets === undefined) {
        buckets = new Map();
        incoming.set(objects, buckets);
      }
      buckets.set(bucketKey, content);
      return;
    }
  }

  /**
   * Takes in the buckets a read batch brought, layer by layer, each step once per layer.
   *
   * @remarks
   * A layer of a large map holds a hundred thousand objects in hundreds of buckets. Per layer, one scan of its
   * objects drops what the buckets held before, the buckets' objects are set, the operations buffered while buckets
   * loaded are replayed once, and the touched objects are recomputed with one copy of the shown map. Replaying once
   * after every bucket of the batch is in gives what replaying after each bucket gave: an operation lands exactly when
   * its object's bucket is loaded.
   *
   * @param incoming - the buckets taken in, by layer, each with its content or `undefined` for an absent bucket
   */
  private takeInBuckets(incoming: ReadonlyMap<ObjectLayer, ReadonlyMap<string, unknown>>): void {
    for (const [objects, buckets] of incoming) {
      const ids = new Set(this.dropObjectsIn(objects, new Set(buckets.keys())));
      for (const [bucketKey, content] of buckets) {
        objects.loaded.add(bucketKey);
        if (typeof content === "object" && content !== null) {
          for (const [id, object] of Object.entries(content as Readonly<Record<string, LiveObject>>)) {
            objects.confirmed.set(id, object);
            ids.add(id);
          }
        }
      }
      const replay = objects.buffered;
      if (objects.loading.size === 0) {
        objects.buffered = [];
      }
      for (const op of replay) {
        this.applyRemoteObject(objects, op.kind, op.data, ids);
      }
      this.refreshObjects(`${objects.part}/${objects.layer}`, ids);
    }
  }

  /**
   * Returns a grid layer, creating it on first use.
   *
   * @param part - the grid kind
   * @param layer - the layer
   * @returns the layer
   */
  private grid(part: string, layer: string): GridLayer {
    const key = `${part}/${layer}`;
    let grid = this.grids.get(key);
    if (grid === undefined) {
      grid = new GridLayer(part, layer);
      this.grids.set(key, grid);
    }
    return grid;
  }

  /**
   * Returns an object layer, creating it on first use.
   *
   * @param part - the object kind
   * @param layer - the layer
   * @returns the layer
   */
  private objects(part: string, layer: string): ObjectLayer {
    const key = `${part}/${layer}`;
    let objects = this.objectLayers.get(key);
    if (objects === undefined) {
      objects = new ObjectLayer(part, layer);
      this.objectLayers.set(key, objects);
    }
    return objects;
  }

  /**
   * Tells the chunk listeners which chunks changed.
   *
   * @param target - the grid's `part/layer`
   * @param chunks - the chunk keys
   */
  private emitChunks(target: string, chunks: readonly string[]): void {
    if (chunks.length === 0) {
      return;
    }
    for (const listener of [...this.chunkListeners]) {
      listener(target, chunks);
    }
  }

  /**
   * Tells the listeners of changes to stored objects.
   */
  private objectsChanged(): void {
    for (const listener of [...this.objectChangeListeners]) {
      listener();
    }
  }

  /**
   * Raises the version and tells the listeners.
   */
  private changed(): void {
    this.versionValue += 1;
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/**
 * Returns the chunks or buckets a region covers, at most {@link MAX_VIEW_SIDE} along each axis around its centre.
 *
 * @param region - the region in cells or units
 * @param cellOf - turns a coordinate into a chunk's or bucket's
 * @returns the covered area in chunks or buckets
 */
function clampedArea(region: GridRegion, cellOf: (coordinate: number) => number): GridRegion {
  const fromX = cellOf(region.x);
  const fromY = cellOf(region.y);
  const toX = cellOf(region.x + Math.max(1, region.width) - 1);
  const toY = cellOf(region.y + Math.max(1, region.height) - 1);
  const width = toX - fromX + 1;
  const height = toY - fromY + 1;
  const x = width > MAX_VIEW_SIDE ? fromX + Math.floor((width - MAX_VIEW_SIDE) / 2) : fromX;
  const y = height > MAX_VIEW_SIDE ? fromY + Math.floor((height - MAX_VIEW_SIDE) / 2) : fromY;
  return { x, y, width: Math.min(width, MAX_VIEW_SIDE), height: Math.min(height, MAX_VIEW_SIDE) };
}

/**
 * Returns the smallest rectangle around two.
 *
 * @param left - one rectangle
 * @param right - the other
 * @returns the rectangle around both
 */
function union(left: GridRegion, right: GridRegion): GridRegion {
  const x = Math.min(left.x, right.x);
  const y = Math.min(left.y, right.y);
  return {
    x,
    y,
    width: Math.max(left.x + left.width, right.x + right.width) - x,
    height: Math.max(left.y + left.height, right.y + right.height) - y,
  };
}

/**
 * Returns the value a held edit's place holds in an object now.
 *
 * @param object - the object as stored
 * @param held - the held edit
 * @returns the value, `undefined` when absent
 */
function theirsAt(object: Readonly<Record<string, LiveJson>>, held: Held): LiveJson | undefined {
  const value = fieldOf(object, held.field ?? "");
  return held.element === undefined ? value : elementOf(value, held.element.key, held.element.id);
}

/**
 * Tells whether a value read from the storage is a held edit.
 *
 * @param value - the value
 * @returns `true` when it has the shape of one
 */
function isHeld(value: unknown): value is Held {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const held = value as Partial<Record<keyof Held, unknown>>;
  const at = held.at as { readonly x?: unknown; readonly y?: unknown } | undefined;
  return typeof held.id === "string" && typeof held.part === "string" && typeof held.layer === "string" && typeof held.object === "string"
    && (held.kind === "edited" || held.kind === "deleted" || held.kind === "removed") && (held.kind !== "edited" || typeof held.field === "string")
    && typeof at === "object" && at !== null && typeof at.x === "number" && typeof at.y === "number";
}

/** Counts the held edits made in this page. */
let holdCount = 0;

/**
 * Returns a new id of a held edit.
 *
 * @returns an id unique in this page and very likely across pages
 */
function stableHoldId(): string {
  holdCount += 1;
  return `h${Date.now().toString(36)}${Math.floor(Math.random() * 0xffffff).toString(36)}${holdCount.toString(36)}`;
}

/**
 * Returns the stroke id an operation's payload names.
 *
 * @param data - the payload
 * @returns the stroke id, or the empty string
 */
function strokeOf(data: LiveJson): string {
  return typeof data === "object" && data !== null && !Array.isArray(data) && typeof (data as Readonly<Record<string, LiveJson>>).stroke === "string"
    ? ((data as Readonly<Record<string, LiveJson>>).stroke as string)
    : "";
}
