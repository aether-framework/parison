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
 * Painting offline for minutes, through the real live channel client and a scripted server that keeps a bounded
 * catch-up log and retires an idle stream as the real one does: 2, 10 and 60 minutes without a connection, with and
 * without another person painting the same and other cells meanwhile, with the tab reloaded or closed while offline,
 * with and without Web Locks, and a seeded run of drops, reconnects, reloads and long waits. Nothing the person
 * painted may be dropped, an older slice may never land after a newer one of the same person, and everyone converges.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { Session } from "node:inspector";
import { describe, test } from "node:test";

import type { HostBridge, HostLockOptions, HostLocks } from "../contracts/host.ts";
import type { PartsReadRequest, PartsReadResult } from "../contracts/parts.ts";
import { createLiveChannel, LIVE_TIMING, type LiveChannel, type LiveSocket, type LiveSocketEvents } from "../host/live.ts";
import { shrink } from "../document/chaos/shrink.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { patience } from "../testing/patience.ts";
import { seedRange } from "../testing/seeds.ts";
import { GRID_CHUNK_CELLS, GRID_CHUNK_SIZE, encodeGridChunk } from "./chunks.ts";
import { COVERED_KEY_PREFIX, CoveredCells } from "./covered.ts";
import { LivePartsModel, SLICE_MS, strokeTagOf, type GridRegion } from "./model.ts";
import { OUTBOX_KEY_PREFIX, OUTBOX_LEASE_MS } from "./outbox.ts";

/** The grid kind and layer of every test. */
const PART = "tiles";
const LAYER = "ground";
/** The object kind and layer of the object tests, and the one object they edit. */
const PINS = "pins";
const MARKERS = "markers";
const PIANO = "019a0000-0000-7000-8000-0000000000a1";
/** How long the server keeps an idle stream, as the real server does by default. */
const STREAM_RETENTION_MS = 10 * 60_000;
/** A minute. */
const MINUTE = 60_000;

/** The fake clock of the tests. */
type Clock = ReturnType<typeof createFakeHost>["clock"];

/** A write the server applied. */
interface Applied {
  /** Who wrote it. */
  readonly by: string;
  /** The cell `x,y`. */
  readonly cell: string;
  /** The value. */
  readonly value: number;
  /** What the cell held before. */
  readonly prev: number;
  /** The stroke id. */
  readonly stroke: string;
  /** Which of the server's connections brought it. */
  readonly line: number;
  /** Whether it arrived late. */
  readonly late: boolean;
}

/**
 * A storage in memory with the methods of the browser's `Storage` the model uses.
 */
class MemoryStorage {
  /** The entries. */
  readonly entries = new Map<string, string>();
  /** The characters written so far. */
  written = 0;
  /** Tells how many characters fit, given those of everything but waiting undos; `null` for no limit. */
  room: ((painting: number) => number) | null = null;

  /**
   * Tells how many characters some entries take.
   *
   * @param entries - the entries; all of them by default
   * @returns the characters of their keys and values
   */
  size(entries: readonly (readonly [string, string])[] = [...this.entries]): number {
    return entries.reduce((sum, [key, value]) => sum + key.length + value.length, 0);
  }

  /**
   * Returns the number of entries.
   *
   * @returns the count
   */
  get length(): number {
    return this.entries.size;
  }

  /**
   * Returns the key at a position.
   *
   * @param index - the position
   * @returns the key, or `null`
   */
  key(index: number): string | null {
    return [...this.entries.keys()][index] ?? null;
  }

  /**
   * Reads an entry.
   *
   * @param key - the key
   * @returns the value, or `null`
   */
  getItem(key: string): string | null {
    return this.entries.get(key) ?? null;
  }

  /**
   * Writes an entry.
   *
   * @param key - the key
   * @param value - the value
   */
  setItem(key: string, value: string): void {
    // Only a storage with little room weighs what it holds, so a write to a long outbox costs no more than to a short one.
    const entries = this.room === null ? [] : [...this.entries].filter(([each]) => each !== key).concat([[key, value]]);
    if (this.room !== null && this.size(entries) > this.room(this.size(entries.filter(([, text]) => !text.includes('"reverts":'))))) {
      throw new Error("QuotaExceededError");
    }
    this.written += value.length;
    this.entries.set(key, value);
  }

  /**
   * Removes an entry.
   *
   * @param key - the key
   */
  removeItem(key: string): void {
    this.entries.delete(key);
  }

  /**
   * Counts the outbox entries.
   *
   * @returns how many painted slices wait in the storage
   */
  outbox(): number {
    return [...this.entries.keys()].filter((key) => key.startsWith(OUTBOX_KEY_PREFIX)).length;
  }
}

/**
 * Web Locks shared by the pages of one browser; a page that crashes or closes releases its locks at once.
 */
class BrowserLocks {
  /** The held locks: name to holding page. */
  private readonly held = new Map<string, number>();

  /**
   * Returns the locks one page sees.
   *
   * @param page - the page's number
   * @returns the locks
   */
  forPage(page: number): HostLocks {
    return {
      request: async (name: string, options: HostLockOptions, callback: (lock: object | null) => Promise<void>): Promise<void> => {
        if (this.held.has(name)) {
          if (options.ifAvailable === true) {
            await callback(null);
            return;
          }
          throw new Error(`the test's locks do not queue: ${name}`);
        }
        this.held.set(name, page);
        try {
          await callback({});
        } finally {
          if (this.held.get(name) === page) {
            this.held.delete(name);
          }
        }
      },
    };
  }

  /**
   * Releases every lock of a page, as the browser does when it closes.
   *
   * @param page - the page's number
   */
  release(page: number): void {
    for (const [name, holder] of [...this.held]) {
      if (holder === page) {
        this.held.delete(name);
      }
    }
  }
}

/** One connection the server sees. */
interface Connection {
  /** The client. */
  readonly client: Client;
  /** The socket's events. */
  readonly events: LiveSocketEvents;
  /** Whether the connection still carries messages. */
  alive: boolean;
  /** Whether it subscribed to the document. */
  subscribed: boolean;
  /** The frames on their way to the client. */
  arriving: Promise<void>;
  /** The run of the last operation refused as `busy`, whose later operations are refused as well. */
  refusedRun?: unknown;
  /** What is left of the frames it may send at once, and when that was counted. */
  frames?: { left: number; at: number };
  /** How many more answers reach the client before the line dies unnoticed on its side only, or absent for all. */
  hears?: number;
}

/**
 * The scripted server: one document, one grid layer, a sequence log kept for catch-up up to a bound, an epoch that
 * changes when the stream was idle longer than the retention, and every operation that landed with its answer, stored.
 */
class Server {
  /** The cells by `x,y`. */
  readonly cells = new Map<string, number>();
  /** The objects by id, as stored; most tests edit only the piano. */
  readonly objects = new Map<string, Record<string, unknown>>([[PIANO, { name: "piano", x: 10, y: 10 }]]);
  /** Every write applied, in order. */
  readonly applied: Applied[] = [];
  /** Per cell the stroke that wrote it last, whether that was an undo, and the painted stroke beneath or given back; memory only. */
  readonly marks = new Map<string, { readonly stroke: string; readonly back: boolean; readonly beneath: string | null; readonly found: number }>();
  /** The document's version, one more with every operation that landed. */
  version = 0;
  /** Per cell the version its value last changed at, and who changed it; stored with the cells. */
  readonly changes = new Map<string, { readonly version: number; readonly by: string }>();
  /** What late painting found painted the same by somebody else, as `name|x,y|value`: nothing was left to decide. */
  readonly equal = new Set<string>();
  /** The cells late painting left to somebody else's, with the stroke and what they held. */
  readonly asked: { readonly by: string; readonly stroke: string; readonly cell: string; readonly held: number }[] = [];
  /** Whether it knows which stroke wrote a cell; an older server does not. */
  knowsStrokes = true;
  /** How many of the next operations it refuses as `busy`. */
  busy = 0;
  /** What is left of the operations it takes at once and when that was counted, or `null` without the real server's limits. */
  budget: { left: number; at: number } | null = null;
  /** How many connections it closed for sending too many frames. */
  flooded = 0;
  /** The person whose frames are held back, with the frames, or `null`. */
  private delayed: { readonly client: Client; readonly held: (() => void)[] } | null = null;
  /** The ages late grid operations named, in order. */
  readonly ages: { readonly by: string; readonly age: number }[] = [];
  /** The connections. */
  readonly connections: Connection[] = [];
  /** The clock. */
  private readonly clock: Clock;
  /** How many operations the log keeps. */
  private readonly retained: number;
  /** The epoch. */
  private epoch = "e1";
  /** The epochs made so far. */
  private epochs = 1;
  /** The sequence number of the last operation. */
  private seq = 0;
  /** The log for catch-up. */
  private log: { readonly seq: number; readonly key: string; readonly frame: Record<string, unknown>; readonly echo: Record<string, unknown> | undefined }[] = [];
  /** Whether the stream dropped what its operations answered, as the real one over its byte bound. */
  forgetsEchoes = false;
  /** What each operation that landed was answered, by the person and its id; stored with the cells. */
  private readonly landed = new Map<string, Record<string, unknown> | undefined>();
  /** Since when nobody subscribes, or `null`. */
  private idleSince: number | null = 0;

  /**
   * Creates the server.
   *
   * @param clock - the clock
   * @param retained - how many operations the log keeps
   */
  constructor(clock: Clock, retained: number) {
    this.clock = clock;
    this.retained = retained;
  }

  /**
   * Accepts a connection and welcomes it.
   *
   * @param connection - the connection
   */
  open(connection: Connection): void {
    this.connections.push(connection);
    this.send(connection, { t: "welcome", v: 1, connection: `c${String(this.connections.length)}`, heartbeatMs: 20_000 });
  }

  /**
   * Handles a frame from a connection.
   *
   * @param connection - the connection
   * @param frame - the frame
   */
  receive(connection: Connection, frame: Record<string, unknown>): void {
    if (this.budget !== null) {
      connection.frames ??= { left: 240, at: this.clock.now() };
      if (!this.take(connection.frames, 60, 240)) {
        this.flooded += 1;
        this.closed(connection);
        connection.events.close(4429);
        return;
      }
    }
    if (frame.t === "ping") {
      this.send(connection, { t: "pong" });
    } else if (frame.t === "sub") {
      this.subscribe(connection, frame);
    } else if (frame.t === "op") {
      this.operation(connection, frame);
    }
  }

  /**
   * Takes one from what may come at once, refilled by the time that went by.
   *
   * @param bucket - what is left, changed in place
   * @param rate - how many come back a second
   * @param burst - the most there can be
   * @returns whether one was left
   */
  private take(bucket: { left: number; at: number }, rate: number, burst: number): boolean {
    const now = this.clock.now();
    bucket.left = Math.min(burst, bucket.left + ((now - bucket.at) / 1_000) * rate);
    bucket.at = now;
    if (bucket.left < 1) {
      return false;
    }
    bucket.left -= 1;
    return true;
  }

  /**
   * Notes that a connection ended.
   *
   * @param connection - the connection
   */
  closed(connection: Connection): void {
    connection.alive = false;
    connection.subscribed = false;
    if (this.idleSince === null && !this.connections.some((each) => each.alive && each.subscribed)) {
      this.idleSince = this.clock.now();
    }
  }

  /**
   * Restarts: what it keeps in memory only is gone, and so are the connections, which the pages notice later when it
   * went silently.
   *
   * @param silent - whether the pages hear nothing of it until their heartbeat
   */
  restart(silent = false): void {
    for (const connection of this.connections.filter(({ alive }) => alive)) {
      connection.alive = false;
      connection.subscribed = false;
      if (!silent) {
        connection.events.close(1006);
      }
    }
    this.newEpoch();
    this.marks.clear();
    this.idleSince = this.clock.now();
  }

  /**
   * Starts a new stream: no operation of the old one is known any more, while the writers of cells still are.
   */
  private newEpoch(): void {
    this.epochs += 1;
    this.epoch = `e${String(this.epochs)}`;
    this.seq = 0;
    this.log = [];
  }

  /**
   * Returns the cells of a chunk, for reads.
   *
   * @param part - the chunk's part key, `tiles/ground/cx,cy`
   * @returns the chunk's content
   */
  chunk(part: string): { readonly cells: string | null } {
    const [chunkX = 0, chunkY = 0] = (part.split("/").at(-1) ?? "").split(",").map(Number);
    const cells = new Uint32Array(GRID_CHUNK_CELLS);
    for (const [key, value] of this.cells) {
      const [x = 0, y = 0] = key.split(",").map(Number);
      if (Math.floor(x / GRID_CHUNK_SIZE) === chunkX && Math.floor(y / GRID_CHUNK_SIZE) === chunkY) {
        cells[(y - chunkY * GRID_CHUNK_SIZE) * GRID_CHUNK_SIZE + x - chunkX * GRID_CHUNK_SIZE] = value;
      }
    }
    return { cells: encodeGridChunk(cells) };
  }

  /**
   * The one object most tests edit, as stored.
   *
   * @returns the object, or `null` once deleted
   */
  get piano(): Record<string, unknown> | null {
    return this.objects.get(PIANO) ?? null;
  }

  set piano(stored: Record<string, unknown> | null) {
    if (stored === null) {
      this.objects.delete(PIANO);
    } else {
      this.objects.set(PIANO, stored);
    }
  }

  /**
   * Returns the objects' bucket, for reads.
   *
   * @returns the bucket's content
   */
  bucket(): Record<string, unknown> {
    return Object.fromEntries(this.objects);
  }

  /**
   * Subscribes a connection, with a catch-up when the log still reaches back far enough.
   *
   * @param connection - the connection
   * @param frame - the `sub` frame
   */
  private subscribe(connection: Connection, frame: Record<string, unknown>): void {
    if (this.idleSince !== null && this.clock.now() - this.idleSince >= STREAM_RETENTION_MS) {
      this.newEpoch();
    }
    this.idleSince = null;
    connection.subscribed = true;
    const since = typeof frame.since === "number" ? frame.since : null;
    const oldest = this.log[0]?.seq ?? this.seq + 1;
    const missed = since === null ? [] : frame.epoch === this.epoch && since + 1 >= oldest ? this.log.filter((entry) => entry.seq > since) : null;
    this.send(connection, { t: "subscribed", doc: "d1", epoch: this.epoch, seq: this.seq, resync: missed === null, peers: [] });
    for (const entry of missed ?? []) {
      this.send(connection, entry.echo === undefined || !entry.key.startsWith(`${connection.client.name}:`) ? entry.frame : { ...entry.frame, ...(this.forgetsEchoes ? { again: true } : { echo: entry.echo }) });
    }
  }

  /**
   * Applies an operation: one that landed is answered again, a new one is applied, logged, sent to the others and acked.
   *
   * @param connection - the connection
   * @param frame - the `op` frame
   */
  private operation(connection: Connection, frame: Record<string, unknown>): void {
    const id = String(frame.id);
    const key = `${connection.client.name}:${id}`;
    if (this.landed.has(key)) {
      // As the real server: cells hear their first answer, an object edit the object as it is now, `null` once gone.
      const echo = String(frame.kind).startsWith("objects.") ? { object: this.objects.get(String((frame.data as Record<string, unknown>).id)) ?? null } : this.landed.get(key);
      const seq = this.log.find((entry) => entry.key === key)?.seq ?? this.seq;
      this.send(connection, { t: "ack", doc: "d1", id, seq, repeated: true, ...(echo === undefined ? {} : { data: echo }) });
      return;
    }
    const gated = frame.run !== undefined && frame.run === connection.refusedRun;
    if (this.budget !== null && !gated) {
      // The clock stands still while operations are handled, which takes the real server some 10 ms each.
      this.budget.left += 0.3;
    }
    if (gated || this.busy > 0 || (this.budget !== null && !this.take(this.budget, 30, 120))) {
      this.busy -= gated || this.busy === 0 ? 0 : 1;
      connection.refusedRun = frame.run ?? connection.refusedRun;
      this.send(connection, { t: "nack", doc: "d1", id, reason: "busy" });
      return;
    }
    let data = frame.data as Record<string, unknown>;
    if (frame.kind === "grid.fill" || frame.kind === "grid.clear") {
      const [x, y, width, height] = [Number(data.x), Number(data.y), Number(data.width), Number(data.height)];
      const value = frame.kind === "grid.fill" ? Number(data.value) : 0;
      data = { ...data, cells: Array.from({ length: width * height }, (_, at) => [x + (at % width), y + Math.floor(at / width), value]).flat() };
      frame = { ...frame, kind: "grid.set" };
    }
    if (String(frame.kind).startsWith("objects.")) {
      this.objectEdit(connection, id, key, String(frame.kind), data);
      return;
    }
    if (frame.kind !== "grid.set" || !Array.isArray(data.cells)) {
      this.send(connection, { t: "nack", doc: "d1", id, reason: "unknown-kind" });
      return;
    }
    const cells = data.cells as number[];
    const expect = Array.isArray(data.expect) ? (data.expect as number[]) : null;
    const undoes = this.knowsStrokes && typeof data.undoes === "string" ? data.undoes : null;
    const own = this.knowsStrokes && Array.isArray(data.own) ? (data.own as string[]) : null;
    if (undoes === null && expect?.some((value) => value < 0) === true) {
      this.send(connection, { t: "nack", doc: "d1", id, reason: "invalid" });
      return;
    }
    if (typeof data.age === "number") {
      this.ages.push({ by: connection.client.name, age: data.age });
    }
    const was: number[] = [];
    const kept: number[] = [];
    const written: number[] = [];
    const owned: number[] = [];
    // As the real server: late painting leaves the cells somebody else changed since its painter saw them.
    const seen = typeof data.seen === "number" ? data.seen : 0;
    const covered: number[] = [];
    const changes = new Map(this.changes);
    // An operation that names a cell twice still finds who wrote it before the operation.
    const marks = new Map(this.marks);
    for (let at = 0; at + 2 < cells.length; at += 3) {
      const cell = `${String(cells[at])},${String(cells[at + 1])}`;
      const value = cells[at + 2] ?? 0;
      const prev = this.cells.get(cell) ?? 0;
      was.push(cells[at] ?? 0, cells[at + 1] ?? 0, prev);
      // As the real server: an undo's cell that no longer holds what its stroke wrote is left as it is.
      const mark = marks.get(cell);
      // The stroke whose value lies there: what an undo put back is the stroke's that had painted it, where that is known.
      const painter = mark === undefined ? null : mark.back ? mark.beneath : mark.stroke;
      const known = mark === undefined || own === null ? 0 : own.lastIndexOf(mark.stroke) + 1;
      if (known > 0 || mark === undefined || mark.back) {
        owned.push(cells[at] ?? 0, cells[at + 1] ?? 0, known === 0 && mark !== undefined ? -1 : known);
      }
      // An undo that names its stroke leaves what another stroke wrote since, also the same value; a negative value
      // asks for a cell known to be the stroke's own.
      const wanted = expect?.[at / 3] ?? 0;
      const foreign = undoes !== null && mark?.stroke !== undoes && painter !== undoes && (wanted < 0 || (data.redo !== true && painter !== null));
      if (expect !== null && (foreign || prev !== (wanted < 0 ? -1 - wanted : wanted))) {
        kept.push(cells[at] ?? 0, cells[at + 1] ?? 0);
        continue;
      }
      const change = changes.get(cell);
      if (frame.late === true && expect === null && change !== undefined && change.version > seen && change.by !== connection.client.name) {
        covered.push(cells[at] ?? 0, cells[at + 1] ?? 0, 1);
        this.asked.push({ by: connection.client.name, stroke: String(data.stroke), cell, held: prev });
        if (prev === value) {
          this.equal.add(`${connection.client.name}|${cell}|${String(value)}`);
        }
        continue;
      }
      if (prev !== value) {
        this.changes.set(cell, { version: this.version + 1, by: connection.client.name });
      }
      written.push(cells[at] ?? 0, cells[at + 1] ?? 0, value);
      this.cells.set(cell, value);
      const last = this.marks.get(cell);
      const stroke = String(data.stroke);
      const back = expect !== null && data.redo !== true;
      // Painted over a stroke its sender had taken back, it lies on what that one had found.
      const gone = undoes === null && last?.back === false && own?.includes(last.stroke) === true;
      const under = last === undefined || (back && (last.stroke !== undoes || last.found !== value)) ? null : back || last.back ? last.beneath : last.stroke;
      this.marks.set(cell, { stroke, back, ...(last !== undefined && (last.stroke === stroke || gone) ? { beneath: last.beneath, found: last.found } : { beneath: under, found: prev }) });
      this.applied.push({ by: connection.client.name, cell, value, prev, stroke: String(data.stroke), line: this.connections.indexOf(connection), late: frame.late === true });
    }
    const others = { part: data.part, layer: data.layer, stroke: data.stroke, cells: written };
    this.sequence(connection, id, key, String(frame.kind), others, { was, ...(kept.length === 0 ? {} : { kept }), ...(covered.length === 0 ? {} : { covered }), ...(own === null ? {} : { own: owned }) });
  }

  /**
   * Applies an object edit with the checks of the real server: one someone changed since the sender saw it refuses the
   * edit as a `conflict`, one that is gone as `gone`, and the creation of one that is there as `exists`.
   *
   * @param connection - the connection
   * @param id - the operation's id
   * @param key - the operation's key in the log
   * @param kind - the operation's kind
   * @param data - the payload
   */
  private objectEdit(connection: Connection, id: string, key: string, kind: string, data: Record<string, unknown>): void {
    const name = String(data.id);
    const held = this.objects.get(name);
    const changes = kind === "objects.move" ? { x: data.x, y: data.y } : ((data.changes ?? {}) as Record<string, unknown>);
    const base = data.base === undefined ? null : (data.base as Record<string, unknown>);
    const differs = (left: unknown, right: unknown): boolean => JSON.stringify(left ?? null) !== JSON.stringify(right ?? null);
    const reason = kind === "objects.create" ? (held === undefined ? null : "exists")
      : held === undefined ? "gone"
        : kind === "objects.delete" ? (base !== null && [...new Set([...Object.keys(base), ...Object.keys(held)])].some((field) => differs(held[field], base[field])) ? "conflict" : null)
          : Object.entries(base ?? {}).some(([field, seen]) => differs(held[field], seen) && differs(held[field], changes[field])) ? "conflict" : null;
    if (reason !== null) {
      this.send(connection, { t: "nack", doc: "d1", id, reason });
      return;
    }
    const stored = kind === "objects.delete" ? null : kind === "objects.create" ? (data.object as Record<string, unknown>) : Object.fromEntries(Object.entries({ ...held, ...changes }).filter(([, value]) => value !== null));
    if (stored === null) {
      this.objects.delete(name);
    } else {
      this.objects.set(name, stored);
    }
    this.sequence(connection, id, key, kind, { part: data.part, layer: data.layer, id: name, stroke: data.stroke, ...(stored === null ? {} : { object: stored }) }, { object: stored });
  }

  /**
   * Logs an applied operation, sends it to the others and acknowledges it.
   *
   * @param connection - the sender's connection
   * @param id - the operation's id
   * @param key - its key in the log
   * @param kind - its kind
   * @param data - what the others receive
   * @param echo - what only the sender receives, or `undefined`
   */
  private sequence(connection: Connection, id: string, key: string, kind: string, data: Record<string, unknown>, echo: Record<string, unknown> | undefined): void {
    this.seq += 1;
    this.version += 1;
    this.landed.set(key, echo);
    const op = { t: "op", doc: "d1", seq: this.seq, id, kind, data: { ...data, rev: this.version }, by: connection.client.person };
    this.log.push({ seq: this.seq, key, frame: op, echo });
    while (this.log.length > this.retained) {
      this.log.shift();
    }
    for (const other of this.connections) {
      if (other !== connection && other.alive && other.subscribed) {
        this.send(other, op);
      }
    }
    this.send(connection, { t: "ack", doc: "d1", id, seq: this.seq, ...(echo === undefined ? {} : { data: echo }) });
  }

  /**
   * Holds back every frame to a person, in order.
   *
   * @param client - the person
   * @returns sends what was held back, each in a task of its own, and everything from then on at once
   */
  delay(client: Client): () => Promise<void> {
    const held: (() => void)[] = [];
    this.delayed = { client, held };
    return async () => {
      // An answer to what a held frame sets off queues behind the frames still held, as on one socket.
      for (let each = held.shift(); each !== undefined; each = held.shift()) {
        each();
        await new Promise((resolve) => setImmediate(resolve));
      }
      this.delayed = null;
    };
  }

  /**
   * Sends a message, in a task of its own, if the connection still carries messages then.
   *
   * @param connection - the connection
   * @param message - the message
   */
  private send(connection: Connection, message: Record<string, unknown>): void {
    if (this.delayed?.client === connection.client) {
      this.delayed.held.push(() => this.deliver(connection, message));
      return;
    }
    this.deliver(connection, message);
  }

  /**
   * Hands a message to the connection's client, one task later. As in a browser, what a message leads to at once is done
   * before the next one arrives.
   *
   * @param connection - the connection
   * @param message - the message
   */
  private deliver(connection: Connection, message: Record<string, unknown>): void {
    if (connection.hears !== undefined) {
      connection.hears -= message.t === "ack" || message.t === "nack" ? 1 : 0;
      if (connection.hears < 0) {
        return;
      }
    }
    connection.arriving = connection.arriving.then(() => {
      if (connection.alive) {
        connection.events.message(JSON.stringify(message));
      }
    });
    for (let turn = 0; turn < 8; turn++) {
      connection.arriving = connection.arriving.then(() => undefined);
    }
  }
}

/**
 * One person with one browser: a storage and locks shared by their pages, and the current page.
 */
class Client {
  /** The person's name, also their username. */
  readonly name: string;
  /** The person as the server names them. */
  readonly person: { readonly id: string; readonly username: string; readonly displayName: string };
  /** The browser's storage. */
  readonly storage: MemoryStorage;
  /** The browser's locks, or `null` for a browser without Web Locks. */
  readonly locks: BrowserLocks | null;
  /** The toasts the pages showed. */
  readonly toasts: string[] = [];
  /** The server. */
  private readonly server: Server;
  /** The clock. */
  private readonly clock: Clock;
  /** Whether the network is up. */
  online = true;
  /** How many answers its next connections hear before they go deaf, or `undefined` for all. */
  hears: number | undefined = undefined;
  /** Whether the server fails to answer its reads, while the line stands. */
  failsReads = false;
  /** How many columns of the map the person looks at. */
  private readonly columns: number;
  /** The number of the current page. */
  page = 0;
  /** The current page's bridge, on which the map opens again after it was left. */
  private bridge: HostBridge | null = null;
  /** The current page's channel. */
  channel: LiveChannel | null = null;
  /** The current page's model. */
  model: LivePartsModel | null = null;
  /** The current page's connection, or `null`. */
  connection: Connection | null = null;

  /**
   * Creates the person and opens the first page.
   *
   * @param name - the name
   * @param server - the server
   * @param clock - the clock
   * @param withLocks - whether the browser has Web Locks
   * @param storage - the browser's storage, that of another tab's person for a second tab
   * @param options - how many columns of the map it looks at, one chunk by default, and the first tab of the browser
   *   when this one is another, whose locks it shares
   */
  constructor(name: string, server: Server, clock: Clock, withLocks = true, storage = new MemoryStorage(), options: { readonly columns?: number; readonly beside?: Client } = {}) {
    this.name = name;
    this.storage = storage;
    this.person = { id: `id-${name}`, username: name, displayName: name };
    this.server = server;
    this.clock = clock;
    this.locks = options.beside?.locks ?? (withLocks ? new BrowserLocks() : null);
    this.columns = options.columns ?? GRID_CHUNK_SIZE;
    // The pages of the two tabs have numbers of their own.
    this.page = options.beside === undefined ? 0 : 10_000;
    this.openPage();
  }

  /**
   * Opens a new page: a new channel and model, sharing the storage and locks.
   */
  openPage(): void {
    this.page += 1;
    const page = this.page;
    // A page that is gone runs nothing any more: its timers do nothing once a later page opened or the tab closed.
    const shared = this.clock;
    const clock = {
      now: () => shared.now(),
      schedule: (callback: () => void, delayMs: number) => shared.schedule(() => {
        if (page === this.page) {
          callback();
        }
      }, delayMs),
    };
    const channel = createLiveChannel({
      url: () => "ws://parison.test/api/v1/live?csrf=t",
      open: (_url: string, _protocol: string, events: LiveSocketEvents): LiveSocket => {
        const connection: Connection = { client: this, events, alive: false, subscribed: false, arriving: Promise.resolve(), ...(this.hears === undefined ? {} : { hears: this.hears }) };
        if (page === this.page && this.online) {
          connection.alive = true;
          this.connection = connection;
          queueMicrotask(() => this.server.open(connection));
        } else {
          queueMicrotask(() => events.close(1006));
        }
        return {
          send: (data: string) => {
            if (connection.alive) {
              const frame = JSON.parse(data) as Record<string, unknown>;
              queueMicrotask(() => {
                if (connection.alive) {
                  this.server.receive(connection, frame);
                }
              });
            }
          },
          close: () => {
            if (connection.alive) {
              this.server.closed(connection);
            }
          },
        };
      },
      clock,
      random: () => 0.5,
      sessionEnded: () => undefined,
    });
    const locks = this.locks?.forPage(page) ?? null;
    const bridge = {
      hasMessages: () => true,
      registerMessages: () => undefined,
      translate: (_namespace: string, key: string, values?: Readonly<Record<string, string | number>>) => `${key}${values === undefined ? "" : ` ${JSON.stringify(values)}`}`,
      toast: (toast: { readonly message: string }) => this.toasts.push(toast.message),
      clock,
      currentUser: () => ({ username: this.name, displayName: this.name, administrator: false }),
      storage: () => this.storage as unknown as Storage,
      locks: () => locks,
      readParts: (_project: string, _document: string, request: PartsReadRequest): Promise<PartsReadResult> =>
        !this.online || this.failsReads ? Promise.resolve({ kind: "problem", status: 0, title: "offline" } as unknown as PartsReadResult) : Promise.resolve({
          kind: "parts",
          read: { summary: { version: this.server.version } as never, dataVersion: 1, head: null, parts: request.keys.map((key) => ({ key, content: key.startsWith(`${PINS}/`) ? this.server.bucket() : this.server.chunk(key), revision: 1, hash: "h" })), absent: [], omitted: [] },
        }),
      live: () => channel,
    } as unknown as HostBridge;
    this.channel = channel;
    this.bridge = bridge;
    this.openMap();
  }

  /**
   * Leaves the map and stays in the app: its model closes, while the page and its connection live on.
   */
  leave(): void {
    this.model?.close();
    this.model = null;
  }

  /**
   * Opens the map on the open page.
   */
  openMap(): void {
    this.model = new LivePartsModel(this.bridge as HostBridge, "p1", "d1");
    this.model.wantGrid(Symbol("view"), PART, LAYER, { x: 0, y: 0, width: this.columns, height: GRID_CHUNK_SIZE });
    this.model.wantObjects(Symbol("view"), PINS, MARKERS, { x: 0, y: 0, width: 64, height: 64 });
  }

  /**
   * Renames the object, as the inspector's Name field does.
   *
   * @param name - the new name
   */
  rename(name: string): void {
    assert.equal(this.model?.editObjects([{ part: PINS, layer: MARKERS, id: PIANO, action: "update", value: { name } }], "renamed"), 1, `${this.name} could rename`);
  }

  /**
   * Presses Ctrl+Z.
   *
   * @returns whether something was taken back
   */
  undo(): boolean {
    return this.model?.undo() ?? false;
  }

  /**
   * Presses Ctrl+Shift+Z.
   *
   * @returns whether something was brought back
   */
  redo(): boolean {
    return this.model?.redo() ?? false;
  }

  /**
   * Drops the network. A loud drop closes the socket at once; a silent one loses every frame until the heartbeat
   * finds the connection dead.
   *
   * @param silent - whether the drop is silent
   */
  drop(silent = false): void {
    this.online = false;
    const connection = this.connection;
    this.connection = null;
    if (connection !== null && connection.alive) {
      this.server.closed(connection);
      if (!silent) {
        connection.events.close(1006);
      }
    }
  }

  /**
   * Brings the network back; the channel reconnects at its next attempt.
   */
  restore(): void {
    this.online = true;
  }

  /**
   * Closes the tab or reloads it while nothing runs any more on the old page: its sockets are dead, its locks
   * released, and a new page opens.
   *
   * @param reopen - whether a new page opens, as a reload does
   */
  crash(reopen = true): void {
    const connection = this.connection;
    this.connection = null;
    if (connection !== null && connection.alive) {
      this.server.closed(connection);
      connection.alive = false;
    }
    this.locks?.release(this.page);
    this.channel = null;
    this.model = null;
    if (reopen) {
      this.openPage();
    } else {
      this.page += 1;
    }
  }

  /**
   * Paints cells with one stroke.
   *
   * @param cells - the cells as `[x, y, value]`
   * @returns the stroke's id
   */
  paint(cells: readonly (readonly [number, number, number])[]): string {
    const model = this.model;
    assert.ok(model !== null, `${this.name} has no page`);
    const stroke = model.beginStroke(PART, LAYER, "Painted");
    stroke.paint(cells);
    stroke.end();
    return stroke.id;
  }

  /**
   * Returns the cells kept for the person to decide, as the browser's storage has them.
   *
   * @returns the person's values by `x,y`
   */
  offered(): Map<string, number> {
    const kept = new CoveredCells(() => this.storage as unknown as Storage, `${COVERED_KEY_PREFIX}:${this.name}:d1`);
    return new Map([...kept.of(`${PART}/${LAYER}`)].map(([key, { cell }]) => [key, cell[2]]));
  }

  /**
   * Returns the cells kept for the person to decide, as the open map has them, also those the storage refused.
   *
   * @returns the person's values by `x,y`
   */
  keptHere(): Map<string, number> {
    const model = this.model as unknown as { readonly coveredCells: CoveredCells } | null;
    // What the storage event of the person's other tab does in a browser.
    model?.coveredCells.refresh();
    return new Map([...(model?.coveredCells.of(`${PART}/${LAYER}`) ?? [])].map(([key, { cell }]) => [key, cell[2]]));
  }

  /**
   * Tells whether anything the open map sent has no answer yet.
   *
   * @returns whether something is on its way
   */
  get busy(): boolean {
    return ((this.model as unknown as { readonly pending: readonly unknown[] } | null)?.pending.length ?? 0) > 0;
  }

  /**
   * Tells whether a cell the open map painted still waits for an answer, also where its chunk is not loaded.
   *
   * @param cell - the cell as `x,y`
   * @param value - its value
   * @returns whether it waits
   */
  waitsFor(cell: string, value: number): boolean {
    const model = this.model as unknown as { readonly pending: readonly { readonly data?: unknown }[] } | null;
    return model?.pending.some(({ data }) => JSON.stringify(data).includes(`${cell},${String(value)}`)) ?? false;
  }

  /**
   * Puts the person's kept cells on top, as the notice's button does.
   *
   * @returns whether something was painted
   */
  putOnTop(): boolean {
    return this.model?.paintCovered([`${PART}/${LAYER}`], "Put on top") ?? false;
  }

  /**
   * Returns a cell as the current page shows it.
   *
   * @param x - the column
   * @param y - the row
   * @returns the value
   */
  shown(x: number, y: number): number {
    return this.model?.cell(PART, LAYER, x, y) ?? -1;
  }
}

/**
 * Lets the clock run until every client that is online is connected and every answer settled.
 *
 * @param clock - the clock
 */
async function rest(clock: Clock): Promise<void> {
  await clock.advance(SLICE_MS);
  await clock.advance(LIVE_TIMING.backoffMs.at(-1) ?? 15_000);
  await clock.advance(LIVE_TIMING.backoffMs.at(-1) ?? 15_000);
  await clock.advance(2_000);
}

/**
 * Builds a world of a server and people.
 *
 * @param names - the people
 * @param options - the server's log bound and whether the browsers have locks
 * @returns the clock, the server and the people
 */
async function world(names: readonly string[], options: { readonly retained?: number; readonly locks?: boolean } = {}): Promise<{ readonly clock: Clock; readonly server: Server; readonly people: Client[] }> {
  const clock = createFakeHost().clock;
  const server = new Server(clock, options.retained ?? 250);
  const people = names.map((name) => new Client(name, server, clock, options.locks ?? true));
  await rest(clock);
  return { clock, server, people };
}

/**
 * Asserts that nothing the person painted was taken back or refused.
 *
 * @param client - the person
 */
function assertNothingTakenBack(client: Client): void {
  const bad = client.toasts.filter((toast) => toast.startsWith("rolledBack") || toast.startsWith("stopped"));
  assert.deepEqual(bad, [], `${client.name} saw edits taken back`);
}

/**
 * Asserts that every page shows what the server stores in the cells given.
 *
 * @param server - the server
 * @param people - the people
 * @param cells - the cells
 */
function assertConverged(server: Server, people: readonly Client[], cells: readonly (readonly [number, number])[]): void {
  for (const person of people) {
    for (const [x, y] of cells) {
      assert.equal(person.shown(x, y), server.cells.get(`${String(x)},${String(y)}`) ?? 0, `${person.name} shows the server's ${String(x)},${String(y)}`);
    }
  }
}

describe("painting offline for minutes", () => {
  for (const minutes of [2, 10, 60]) {
    for (const silent of [false, true]) {
      test(`${String(minutes)} minutes offline (${silent ? "silent" : "loud"} drop): every stroke is kept and stored after the reconnect, nothing is taken back`, async () => {
        const { clock, server, people } = await world(["ada"]);
        const [ada] = people as [Client];
        ada.paint([[0, 0, 1], [1, 0, 1]]);
        // The stroke goes into the socket the moment the network goes, and is lost on the way.
        await clock.advance(SLICE_MS);
        ada.drop(silent);
        ada.paint([[2, 0, 2], [3, 0, 2]]);
        await clock.advance(SLICE_MS);
        await clock.advance(minutes * MINUTE - 30_000);
        ada.paint([[3, 0, 3], [4, 0, 3]]);
        await clock.advance(30_000);
        for (const [x, value] of [[0, 1], [1, 1], [2, 2], [3, 3], [4, 3]] as const) {
          assert.equal(ada.shown(x, 0), value, `the painting shows while offline at ${String(x)},0`);
        }
        ada.restore();
        await rest(clock);
        assert.deepEqual([0, 1, 2, 3, 4].map((x) => server.cells.get(`${String(x)},0`)), [1, 1, 2, 3, 3], "every cell is stored with the last value painted");
        assertNothingTakenBack(ada);
        assertConverged(server, people, [[0, 0], [1, 0], [2, 0], [3, 0], [4, 0]]);
        assert.equal(ada.storage.outbox(), 0, "nothing is left waiting in the storage");
        assert.ok(ada.model?.canUndo, "the strokes stay undoable");
      });
    }
  }

  for (const minutes of [2, 10, 60]) {
    test(`${String(minutes)} minutes offline while someone paints the same and other cells: the colleague's newer cell stays, and one click puts the late one on top`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.drop();
      ada.paint([[0, 0, 10], [1, 0, 10]]);
      await clock.advance(minutes * MINUTE / 2);
      bea.paint([[1, 0, 20], [2, 0, 20]]);
      await clock.advance(minutes * MINUTE / 2);
      assert.equal(server.cells.get("2,0"), 20);
      ada.restore();
      await rest(clock);
      assert.equal(server.cells.get("0,0"), 10, "Ada's own cell is stored");
      assert.equal(server.cells.get("1,0"), 20, "the cell both painted keeps Bea's newer value");
      assert.equal(server.cells.get("2,0"), 20, "Bea's other cell stays");
      assertNothingTakenBack(ada);
      assertConverged(server, people, [[0, 0], [1, 0], [2, 0]]);
      assert.deepEqual(ada.model?.covered(), [{ part: PART, layer: LAYER, cells: 1, region: { x: 1, y: 0, width: 1, height: 1 } }], "Ada is told how much and where");
      assert.deepEqual(bea.model?.covered(), [], "Bea is not");
      assert.ok(ada.putOnTop());
      await rest(clock);
      assert.deepEqual([0, 1, 2].map((x) => server.cells.get(`${String(x)},0`)), [10, 10, 20], "Ada's cell is on top");
      assert.deepEqual(ada.model?.covered(), []);
      assert.ok(ada.undo());
      await rest(clock);
      assert.deepEqual([0, 1, 2].map((x) => server.cells.get(`${String(x)},0`)), [10, 20, 20], "one undo takes the click back");
      assert.equal(ada.model?.covered()[0]?.cells, 1, "and offers the cell again");
      assertConverged(server, people, [[0, 0], [1, 0], [2, 0]]);
    });
  }

  test("a stroke whose slice was lost with the connection is not sent over a newer stroke of the same person", async () => {
    const { clock, server, people } = await world(["ada"], { retained: 1 });
    const [ada] = people as [Client];
    await clock.advance(SLICE_MS);
    ada.drop(true);
    ada.paint([[5, 5, 1]]);
    await clock.advance(SLICE_MS);
    await clock.advance(3 * MINUTE);
    ada.paint([[5, 5, 2]]);
    await clock.advance(11 * MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("5,5"), 2, "the newer value stands");
    assert.deepEqual(server.applied.filter((write) => write.cell === "5,5").map((write) => write.value), [2], "the older value never lands after it");
    assertConverged(server, people, [[5, 5]]);
  });

  for (const minutes of [2, 10, 60]) {
    for (const withLocks of [true, false]) {
      test(`a reload ${String(minutes)} minutes into painting offline keeps the painting and sends it from the new page (${withLocks ? "with" : "without"} Web Locks)`, async () => {
        const { clock, server, people } = await world(["ada", "bea"], { locks: withLocks });
        const [ada, bea] = people as [Client, Client];
        ada.drop();
        ada.paint([[0, 1, 7], [1, 1, 7]]);
        await clock.advance(minutes * MINUTE);
        bea.paint([[1, 1, 8], [2, 1, 8]]);
        await clock.advance(SLICE_MS);
        assert.ok(ada.storage.outbox() > 0, "the painting waits in the storage");
        ada.crash();
        await clock.advance(withLocks ? SLICE_MS : OUTBOX_LEASE_MS + SLICE_MS);
        assert.ok(ada.storage.outbox() > 0, "the new page took the painting over and keeps it in the storage");
        ada.restore();
        await rest(clock);
        assert.equal(server.cells.get("0,1"), 7);
        assert.equal(server.cells.get("1,1"), 8, "Bea's newer value stays");
        assert.deepEqual([...ada.offered()], [["1,1", 7]], "Ada's is offered to her");
        assert.equal(server.cells.get("2,1"), 8);
        assert.equal(ada.storage.outbox(), 0, "nothing is left waiting in the storage");
        assertConverged(server, people, [[0, 1], [1, 1], [2, 1]]);
      });
    }
  }

  test("a tab closed while offline leaves the painting to the next page opened later, which sends it", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint([[9, 9, 4]]);
    await clock.advance(5 * MINUTE);
    ada.crash(false);
    await clock.advance(30 * MINUTE);
    ada.restore();
    ada.openPage();
    await rest(clock);
    assert.equal(server.cells.get("9,9"), 4);
    assert.equal(ada.storage.outbox(), 0);
  });

  test("a second page of the same person that only reads takes nothing over while the first is open", async () => {
    const { clock, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint([[3, 3, 5]]);
    await clock.advance(3 * MINUTE);
    const first = ada.model;
    const before = ada.storage.outbox();
    // A second page while the first stays open: its lock is held, so the painting stays the first page's.
    ada.openPage();
    await clock.advance(SLICE_MS);
    assert.equal(ada.storage.outbox(), before, "the first page's painting stays in the storage, untouched");
    assert.notEqual(first, ada.model);
  });
});

/**
 * A seeded generator of numbers in [0, 1).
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

/** The steps of a seeded run. */
type Step =
  | { readonly type: "paint"; readonly who: number; readonly cells: readonly (readonly [number, number])[] }
  | { readonly type: "drop"; readonly who: number; readonly silent: boolean }
  | { readonly type: "restore"; readonly who: number }
  | { readonly type: "reload"; readonly who: number }
  | { readonly type: "undo"; readonly who: number }
  | { readonly type: "redo"; readonly who: number }
  | { readonly type: "busy"; readonly who: number; readonly refuse: number; readonly strokes: readonly (readonly (readonly [number, number])[])[]; readonly lost: boolean }
  | { readonly type: "fill"; readonly who: number; readonly region: GridRegion; readonly erase: boolean }
  | { readonly type: "decide"; readonly who: number; readonly mine: boolean }
  | { readonly type: "wait"; readonly ms: number };

/** The waits a run picks from: a moment, half a minute, just past the channel's two minutes, past the retention. */
const WAITS: readonly number[] = [SLICE_MS, 30_000, 2 * MINUTE + 5_000, 11 * MINUTE];

/**
 * Draws the steps of one run.
 *
 * @param seed - the seed
 * @param count - how many steps
 * @param busy - whether the server is busy at times, also for strokes whose answers are lost
 * @returns the steps
 */
function draw(seed: number, count: number, busy = false): Step[] {
  const random = mulberry32(seed);
  const pick = (bound: number): number => Math.floor(random() * bound);
  const steps: Step[] = [];
  for (let at = 0; at < count; at++) {
    const roll = random();
    const who = pick(3);
    if (busy && random() < 0.15) {
      const strokes = Array.from({ length: 2 + pick(2) }, () => Array.from({ length: 1 + pick(3) }, (): readonly [number, number] => [pick(4), pick(2)]));
      steps.push({ type: "busy", who, refuse: 1 + pick(3), strokes, lost: random() < 0.7 });
    } else if (roll < 0.45) {
      const cells = Array.from({ length: 1 + pick(3) }, (): readonly [number, number] => [pick(4), pick(2)]);
      steps.push({ type: "paint", who, cells });
    } else if (roll < 0.58) {
      steps.push({ type: "drop", who, silent: random() < 0.5 });
    } else if (roll < 0.72) {
      steps.push({ type: "restore", who });
    } else if (roll < 0.77) {
      steps.push({ type: "reload", who });
    } else if (roll < 0.85) {
      steps.push({ type: "undo", who });
    } else if (roll < 0.88) {
      steps.push({ type: "redo", who });
    } else {
      steps.push({ type: "wait", ms: WAITS[pick(WAITS.length)] ?? SLICE_MS });
    }
  }
  return steps;
}

/**
 * Draws the steps of a run of two people who paint, fill and erase the same cells through long outages, and decide now
 * and then about painting of theirs that arrived late.
 *
 * @param seed - the seed
 * @param count - how many steps
 * @returns the steps
 */
function drawLate(seed: number, count: number): Step[] {
  const random = mulberry32(seed);
  const pick = (bound: number): number => Math.floor(random() * bound);
  const ways: readonly (readonly [number, () => Step])[] = [
    [0.3, () => ({ type: "paint", who: pick(2), cells: Array.from({ length: 1 + pick(3) }, (): readonly [number, number] => [pick(4), pick(2)]) })],
    [0.36, () => ({ type: "busy", who: pick(2), refuse: 1 + pick(3), strokes: Array.from({ length: 1 + pick(2) }, () => Array.from({ length: 1 + pick(3) }, (): readonly [number, number] => [pick(4), pick(2)])), lost: random() < 0.3 })],
    [0.48, () => ({ type: "fill", who: pick(2), region: { x: pick(3), y: 0, width: 1 + pick(2), height: 1 + pick(2) }, erase: random() < 0.5 })],
    [0.58, () => ({ type: "drop", who: pick(2), silent: random() < 0.5 })],
    [0.7, () => ({ type: "restore", who: pick(2) })],
    [0.75, () => ({ type: "reload", who: pick(2) })],
    [0.83, () => ({ type: "undo", who: pick(2) })],
    [0.87, () => ({ type: "redo", who: pick(2) })],
    [0.92, () => ({ type: "decide", who: pick(2), mine: random() < 0.8 })],
    [1, () => ({ type: "wait", ms: WAITS[pick(WAITS.length)] ?? SLICE_MS })],
  ];
  return Array.from({ length: count }, () => {
    const roll = random();
    return (ways.find(([below]) => roll < below) ?? (ways[0] as (typeof ways)[number]))[1]();
  });
}

/**
 * Plays one run and returns what broke. After every step, no write of a person lands after a later write of theirs
 * to the same cell, no undo or redo writes over another person's value, and no late painting writes over what somebody
 * else changed since its painter's page last heard of the server. At rest, everyone online, each person's last value of
 * each cell they painted was stored or is offered to them, every page shows the server's cells, and putting the offered
 * cells on top paints exactly those, which one undo takes back.
 *
 * @param seed - the seed, for the messages
 * @param steps - the steps
 * @returns the violations, empty when none
 */
async function play(seed: number, steps: readonly Step[]): Promise<string[]> {
  const { clock, server, people } = await world(["ada", "bea", "cem"], { retained: 8 });
  // Every painted value is unique and rises, so the order of a person's writes is the order of the values.
  let next = 1;
  const last = new Map<string, number>();
  const cells = Array.from({ length: 8 }, (_, index): readonly [number, number] => [index % 4, Math.floor(index / 4)]);
  const author = new Map<number, string>();
  // What each person's page showed in each cell after each step, as `name|x,y|value`.
  const shownTo = new Set<string>();
  const look = (): void => {
    for (const person of people) {
      for (const [x, y] of cells) {
        shownTo.add(`${person.name}|${String(x)},${String(y)}|${String(person.shown(x, y))}`);
      }
    }
  };
  const checkOrder = (at: number): string[] => {
    const seen = new Map<string, number>();
    // Every painted value is unique, so it names its painter.
    const lastBy = new Map<string, string>();
    const changedAt = new Map<string, { readonly by: string; readonly at: number }>();
    for (const [index, write] of server.applied.entries()) {
      const key = `${write.by}|${write.cell}`;
      const tag = strokeTagOf(write.stroke);
      const previous = lastBy.get(write.cell);
      lastBy.set(write.cell, write.by);
      const change = changedAt.get(write.cell);
      if (write.prev !== write.value) {
        changedAt.set(write.cell, { by: write.by, at: index });
      }
      const known = heardBy.get(write.stroke) ?? heard.get(`${write.by}|${String(tag)}`) ?? { at: 0, line: -1 };
      if (write.line !== known.line && tag !== "undo" && tag !== "redo" && change !== undefined && change.by !== write.by && change.at >= known.at) {
        return [`seed ${String(seed)} step ${String(at)}: ${write.by}'s late ${String(write.value)} at ${write.cell} went over ${change.by}'s newer ${String(write.prev)}`];
      }
      if (tag === "restore") {
        // Painting put on top is older than what its person painted there since and took back.
        continue;
      }
      if (tag === "undo" || tag === "redo") {
        // An undo or a redo never writes over a value another person painted that its own person never saw there;
        // an empty cell is nobody's.
        const painter = author.get(write.prev);
        if (painter !== undefined && painter !== write.by && previous !== write.by && !shownTo.has(`${write.by}|${write.cell}|${String(write.prev)}`)) {
          return [`seed ${String(seed)} step ${String(at)}: ${write.by}'s ${tag} wrote ${String(write.value)} at ${write.cell} over ${previous}'s ${String(write.prev)}`];
        }
        continue;
      }
      const rank = ranks.get(String(tag)) ?? write.value;
      if (rank < (seen.get(key) ?? 0)) {
        return [`seed ${String(seed)} step ${String(at)}: ${write.by} wrote ${String(write.value)} at ${write.cell} after ${String(seen.get(key))}`];
      }
      seen.set(key, rank);
    }
    return [];
  };
  // A fill's place among the painting by its tag, and what each person gave up by an undo or by deciding.
  const ranks = new Map<string, number>();
  const gaveUp = new Set<string>();
  // How many writes the server had applied when a person's page last heard of it, and the line it had, -1 for none; by
  // person, and by stroke as it was painted.
  type Heard = { readonly at: number; readonly line: number };
  const heard = new Map<string, Heard>();
  const heardBy = new Map<string, Heard>();
  const stands = (person: Client): Set<string> => {
    const offered = person.offered();
    return new Set([...last].flatMap(([key, value]) => {
      const [name = "", cell = ""] = key.split("|");
      const [x = 0, y = 0] = cell.split(",").map(Number);
      return name === person.name && (person.shown(x, y) === value || offered.get(cell) === value) ? [key] : [];
    }));
  };
  for (const [at, step] of steps.entries()) {
    const person = step.type === "wait" ? null : (people[step.who] as Client);
    for (const each of people) {
      const up = each.online && each.connection?.alive === true && each.connection.subscribed;
      heard.set(each.name, up ? { at: server.applied.length, line: server.connections.indexOf(each.connection as Connection) } : { at: heard.get(each.name)?.at ?? 0, line: -1 });
    }
    const before = person === null ? new Set<string>() : stands(person);
    if ((step.type === "paint" || step.type === "busy") && person !== null) {
      if (step.type === "busy") {
        server.busy = step.refuse;
      }
      for (const each of step.type === "busy" ? step.strokes : [step.cells]) {
        const painted = each.map(([x, y]): readonly [number, number, number] => [x, y, next++]);
        heardBy.set(person.paint(painted), heard.get(person.name) as Heard);
        for (const [x, y, value] of painted) {
          gaveUp.delete(`${person.name}|${String(x)},${String(y)}`);
          last.set(`${person.name}|${String(x)},${String(y)}`, value);
          author.set(value, person.name);
        }
      }
      if (step.type === "busy" && step.lost) {
        await loseAnswer(person);
      }
      await clock.advance(SLICE_MS);
    } else if (step.type === "fill" && person !== null) {
      const rank = next++;
      // The tag tells the fill's writes apart.
      const tag = `fill${[...String(rank)].map((digit) => "abcdefghij"[Number(digit)] ?? "").join("")}`;
      ranks.set(tag, rank);
      heard.set(`${person.name}|${tag}`, heard.get(person.name) as Heard);
      person.model?.fill(PART, LAYER, step.region, step.erase ? 0 : rank, "Filled", tag);
      author.set(rank, person.name);
      for (const [x, y] of cells) {
        if (x >= step.region.x && x < step.region.x + step.region.width && y < step.region.height) {
          gaveUp.delete(`${person.name}|${String(x)},${String(y)}`);
          last.set(`${person.name}|${String(x)},${String(y)}`, step.erase ? 0 : rank);
        }
      }
      await clock.advance(SLICE_MS);
    } else if (step.type === "decide" && person !== null) {
      if (step.mine) {
        heard.set(`${person.name}|restore`, heard.get(person.name) as Heard);
        person.putOnTop();
      } else {
        person.offered().forEach((_, cell) => gaveUp.add(`${person.name}|${cell}`));
        person.model?.dropCovered([`${PART}/${LAYER}`]);
      }
      await clock.advance(SLICE_MS);
    } else if (step.type === "drop" && person !== null) {
      person.drop(step.silent);
    } else if (step.type === "restore" && person !== null) {
      person.restore();
    } else if (step.type === "reload" && person !== null) {
      person.crash();
      await clock.advance(SLICE_MS);
    } else if (step.type === "undo" && person !== null) {
      person.undo();
      await clock.advance(SLICE_MS);
    } else if (step.type === "redo" && person !== null) {
      person.redo();
      await clock.advance(SLICE_MS);
    } else if (step.type === "wait") {
      await clock.advance(step.ms);
    }
    if (step.type === "undo" || step.type === "redo") {
      const after = stands(person as Client);
      for (const key of before) {
        if (!after.has(key) || last.get(key) === 0) {
          gaveUp.add(key);
        }
      }
      after.forEach((key) => last.get(key) === 0 || gaveUp.delete(key));
    }
    look();
    const broken = checkOrder(at);
    if (broken.length > 0) {
      return broken;
    }
  }
  for (const person of people) {
    person.restore();
  }
  await rest(clock);
  await rest(clock);
  const violations = checkOrder(steps.length);
  for (const [key, value] of last) {
    const [name = "", cell = ""] = key.split("|");
    const offered = people.find((each) => each.name === name)?.offered().get(cell);
    if (offered !== value && !server.equal.has(`${key}|${String(value)}`) && !gaveUp.has(key) && !server.applied.some((write) => write.by === name && write.cell === cell && write.value === value)) {
      violations.push(`seed ${String(seed)}: ${name}'s last value ${String(value)} at ${cell} neither reached the server nor is offered`);
    }
  }
  for (const person of people) {
    for (const [x, y] of cells) {
      const stored = server.cells.get(`${String(x)},${String(y)}`) ?? 0;
      if (person.shown(x, y) !== stored) {
        violations.push(`seed ${String(seed)}: ${person.name} shows ${String(person.shown(x, y))} at ${String(x)},${String(y)}, the server ${String(stored)}`);
      }
    }
    if (person.storage.outbox() !== 0) {
      violations.push(`seed ${String(seed)}: ${person.name} left ${String(person.storage.outbox())} slices in the storage`);
    }
    const bad = person.toasts.filter((toast) => toast.startsWith("rolledBack") || toast.startsWith("stopped"));
    if (bad.length > 0) {
      violations.push(`seed ${String(seed)}: ${person.name} saw ${bad.join(", ")}`);
    }
  }
  const held = (): string => JSON.stringify(cells.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0));
  for (const person of people) {
    const offered = person.offered();
    const listed = (person.model?.covered() ?? []).reduce((sum, each) => sum + each.cells, 0);
    if (listed !== offered.size) {
      violations.push(`seed ${String(seed)}: ${person.name} is told of ${String(listed)} cells of ${String(offered.size)}`);
    }
    const before = held();
    if (offered.size > 0 && person.putOnTop()) {
      await rest(clock);
      const mine = JSON.stringify(cells.map(([x, y], at) => offered.get(`${String(x)},${String(y)}`) ?? (JSON.parse(before) as number[])[at]));
      if (held() !== mine || person.offered().size > 0) {
        violations.push(`seed ${String(seed)}: ${person.name} put ${JSON.stringify([...offered])} on top of ${before} and got ${held()}`);
      }
      person.undo();
      await rest(clock);
      if (held() !== before || JSON.stringify([...person.offered()].sort()) !== JSON.stringify([...offered].sort())) {
        violations.push(`seed ${String(seed)}: one undo of ${person.name}'s click left ${held()} of ${before}, offered ${JSON.stringify([...person.offered()])} of ${JSON.stringify([...offered])}`);
      }
      for (const each of people) {
        if (cells.some(([x, y]) => each.shown(x, y) !== (server.cells.get(`${String(x)},${String(y)}`) ?? 0))) {
          violations.push(`seed ${String(seed)}: ${each.name} shows another map after ${person.name}'s click and undo`);
        }
      }
    }
  }
  if (violations.length > 0 && process.env.OFFLINE_CHAOS_DEBUG === String(seed)) {
    console.log(JSON.stringify(violations), JSON.stringify(steps), JSON.stringify(server.applied));
  }
  return violations;
}

/** A step of a run over a chunk border with two tabs, storages that take nothing and reads that fail. */
type StormStep =
  | { readonly type: "paint"; readonly who: number; readonly cells: readonly (readonly [number, number])[] }
  | { readonly type: "drop" | "restore" | "reload" | "leave" | "rereads"; readonly who: number }
  | { readonly type: "half"; readonly who: number; readonly cell: readonly [number, number] }
  | { readonly type: "missed"; readonly who: number; readonly cells: readonly (readonly [number, number])[] }
  | { readonly type: "decide"; readonly who: number; readonly mine: boolean }
  | { readonly type: "room"; readonly slack: number | null }
  | { readonly type: "wait"; readonly ms: number };

/**
 * Draws a run of two tabs of Ada's and one of Bea's, who paint beside a chunk border.
 *
 * @param seed - the seed
 * @param count - how many steps
 * @returns the steps
 */
function drawStorm(seed: number, count: number): StormStep[] {
  const random = mulberry32(seed);
  const pick = (bound: number): number => Math.floor(random() * bound);
  const cell = (): readonly [number, number] => [GRID_CHUNK_SIZE - 2 + pick(4), pick(2)];
  const ways: readonly (readonly [number, () => StormStep])[] = [
    [0.42, () => ({ type: "paint", who: pick(3), cells: Array.from({ length: 1 + pick(4) }, cell) })],
    [0.54, () => ({ type: "drop", who: pick(2) })],
    [0.66, () => ({ type: "restore", who: pick(2) })],
    [0.7, () => ({ type: "reload", who: pick(2) })],
    [0.73, () => ({ type: "leave", who: pick(2) })],
    [0.78, () => ({ type: "half", who: pick(2), cell: cell() })],
    [0.83, () => ({ type: "missed", who: pick(2), cells: [cell(), cell()] })],
    [0.85, () => ({ type: "rereads", who: pick(2) })],
    [0.89, () => ({ type: "decide", who: pick(2), mine: random() < 0.6 })],
    [0.96, () => ({ type: "room", slack: random() < 0.3 ? null : random() < 0.3 ? -1 : pick(120) })],
    [1, () => ({ type: "wait", ms: WAITS[pick(WAITS.length)] ?? SLICE_MS })],
  ];
  return Array.from({ length: count }, () => {
    const roll = random();
    return (ways.find(([below]) => roll < below) ?? (ways[0] as (typeof ways)[number]))[1]();
  });
}

/**
 * Plays one run of {@link drawStorm} and returns what broke.
 *
 * @remarks
 * - Late painting never goes over somebody else's value its tab had not shown when it was painted.
 * - It asks about no value the tab did show then, unless a read had failed or own painting hid something.
 * - A person's last value of a cell is stored, kept for them to decide, in the storage or in an open page, given up by
 *   them, or they were told in words that fit before the page that alone had it went away.
 * - At rest every page shows the server's cells, and nothing waits in the storage.
 *
 * @param seed - the seed, for the messages
 * @param steps - the steps
 * @returns the violations, empty when none
 */
async function playStorm(seed: number, steps: readonly StormStep[]): Promise<string[]> {
  const clock = createFakeHost().clock;
  const server = new Server(clock, 8);
  const columns = 2 * GRID_CHUNK_SIZE;
  const ada = new Client("ada", server, clock, true, new MemoryStorage(), { columns });
  const tabs = [ada, new Client("ada", server, clock, true, ada.storage, { columns, beside: ada }), new Client("bea", server, clock, true, new MemoryStorage(), { columns })];
  const bea = tabs[2] as Client;
  await rest(clock);
  const cells = Array.from({ length: 8 }, (_, at): readonly [number, number] => [GRID_CHUNK_SIZE - 2 + (at % 4), Math.floor(at / 4)]);
  const author = new Map<number, string>();
  let next = 1;
  // Each person's last value of a cell with the tab it was painted in, by `name|x,y`.
  const last = new Map<string, number>();
  const settled = new Set<string>();
  // What each tab showed so far, as `tab|x,y|value`; what it knew at each stroke, and what it showed right then.
  const shown = new Set<string>();
  const strokes = new Map<string, { readonly knew: ReadonlySet<string>; readonly showed: ReadonlyMap<string, number>; readonly exact: boolean }>();
  // Since when each tab's open map had no failed read.
  const missedReads = new Set<number>();
  const toasts = [0, 0, 0];
  const look = (): void => tabs.forEach((tab, index) => cells.forEach(([x, y]) => shown.add(`${String(index)}|${String(x)},${String(y)}|${String(tab.shown(x, y))}`)));
  const paint = async (index: number, where: readonly (readonly [number, number])[]): Promise<void> => {
    const tab = tabs[index] as Client;
    look();
    const knew = new Set([...shown].filter((each) => each.startsWith(`${String(index)}|`)).map((each) => each.slice(2)));
    const showed = new Map(cells.map(([x, y]) => [`${String(x)},${String(y)}`, tab.shown(x, y)]));
    const exact = !tab.busy && !missedReads.has(index);
    const painted = where.map(([x, y]): readonly [number, number, number] => [x, y, next++]);
    strokes.set(tab.paint(painted), { knew, showed, exact });
    for (const [x, y, value] of painted) {
      author.set(value, tab.name);
      last.set(`${tab.name}|${String(x)},${String(y)}`, value);
    }
    await clock.advance(SLICE_MS);
  };
  // What a page that goes takes with it: told of before in words that fit, or lost.
  const goes = (index: number, stays: boolean): void => {
    const tab = tabs[index] as Client;
    const told = tab.toasts.slice(toasts[index]);
    const stored = tab.offered();
    const here = tab.keptHere();
    const waiting = [...tab.storage.entries].filter(([key]) => key.startsWith(OUTBOX_KEY_PREFIX)).map(([, text]) => text).join();
    for (const [key, value] of last) {
      const [name = "", cell = ""] = key.split("|");
      if (name !== tab.name || stored.get(cell) === value || waiting.includes(`${cell},${String(value)}`)) {
        continue;
      }
      if (here.get(cell) === value ? !stays && told.some((text) => text.startsWith("coveredNotKept")) : told.some((text) => text.startsWith("outboxFull")) && tab.waitsFor(cell, value)) {
        settled.add(`${key}|${String(value)}`);
      }
    }
    if (!stays) {
      toasts[index] = tab.toasts.length;
    }
  };
  const check = (): string[] => [
    ...server.applied.flatMap(({ by, cell, value, prev, stroke, late }) => {
      const known = strokes.get(stroke);
      const painter = author.get(prev);
      return !late || known === undefined || painter === undefined || painter === by || known.knew.has(`${cell}|${String(prev)}`) ? [] : [`${by}'s late ${String(value)} at ${cell} went over ${painter}'s ${String(prev)}, which the tab had not shown`];
    }),
    ...server.asked.flatMap(({ by, cell, held, stroke }) => {
      const known = strokes.get(stroke);
      return known?.exact === true && known.showed.get(cell) === held ? [`${by} is asked about ${String(held)} at ${cell}, which the tab showed when they painted`] : [];
    }),
  ].map((text) => `seed ${String(seed)}: ${text}`);
  for (const step of steps) {
    const index = "who" in step ? step.who : 0;
    const tab = tabs[index] as Client;
    if (step.type === "paint") {
      await paint(index, step.cells);
    } else if (step.type === "drop") {
      tab.drop();
    } else if (step.type === "restore") {
      tab.restore();
      await clock.advance(LIVE_TIMING.backoffMs.at(-1) ?? 15_000);
    } else if (step.type === "reload") {
      goes(index, false);
      missedReads.delete(index);
      tab.crash();
      await clock.advance(SLICE_MS);
    } else if (step.type === "leave") {
      goes(index, true);
      missedReads.delete(index);
      tab.leave();
      await clock.advance(SLICE_MS);
      tab.openMap();
      await clock.advance(SLICE_MS);
    } else if (step.type === "half") {
      // Answered in part: the server has what was painted late, the tab does not hear so, and Bea goes on painting.
      tab.drop();
      await paint(index, [step.cell]);
      tab.hears = 0;
      tab.restore();
      await clock.advance(LIVE_TIMING.backoffMs.at(-1) ?? 15_000);
      await paint(2, [step.cell]);
      tab.hears = undefined;
      tab.drop();
      tab.restore();
    } else if (step.type === "missed") {
      // The line comes back without a catch-up, the chunks fail to be read again, and Bea goes on painting.
      tab.drop();
      await paint(2, step.cells.slice(0, 1));
      server.restart();
      tab.failsReads = true;
      missedReads.add(index);
      tab.restore();
      await clock.advance(LIVE_TIMING.backoffMs.at(-1) ?? 15_000);
      await paint(2, step.cells.slice(1));
      tab.drop();
      await paint(index, step.cells.slice(0, 1));
      tab.failsReads = false;
    } else if (step.type === "rereads") {
      server.restart();
      await clock.advance(2_000);
    } else if (step.type === "decide") {
      if (step.mine) {
        const kept = tab.keptHere();
        tab.putOnTop();
        // What went on top is painted now: it is the person's last value, over what their other tab painted before.
        kept.forEach((value, cell) => {
          const [x = 0, y = 0] = cell.split(",").map(Number);
          if (tab.shown(x, y) === value) {
            last.set(`${tab.name}|${cell}`, value);
          }
        });
      } else {
        tab.keptHere().forEach((value, cell) => settled.add(`${tab.name}|${cell}|${String(value)}`));
        tab.model?.dropCovered([`${PART}/${LAYER}`]);
      }
      await clock.advance(SLICE_MS);
    } else if (step.type === "room") {
      const size = ada.storage.size() + (step.slack ?? 0);
      ada.storage.room = step.slack === null ? null : step.slack < 0 ? () => -1 : () => size;
    } else if (step.type === "wait") {
      await clock.advance(step.ms);
    }
    look();
    const broken = check();
    if (broken.length > 0) {
      return broken.slice(0, 2);
    }
  }
  ada.storage.room = null;
  for (const tab of tabs) {
    tab.drop();
    tab.restore();
  }
  await rest(clock);
  await rest(clock);
  const violations = check().slice(0, 2);
  for (const [key, value] of last) {
    const [name = "", cell = ""] = key.split("|");
    const kept = name === "bea" ? [bea.offered().get(cell), bea.keptHere().get(cell)] : [ada.offered().get(cell), ...tabs.slice(0, 2).map((tab) => tab.keptHere().get(cell))];
    if (!kept.includes(value) && !settled.has(`${key}|${String(value)}`) && !server.equal.has(`${key}|${String(value)}`) && !server.applied.some((write) => write.by === name && write.cell === cell && write.value === value)) {
      violations.push(`seed ${String(seed)}: ${name}'s last value ${String(value)} at ${cell} is neither stored nor kept, and nobody told them`);
    }
  }
  for (const [index, tab] of tabs.entries()) {
    const wrong = cells.filter(([x, y]) => tab.shown(x, y) !== (server.cells.get(`${String(x)},${String(y)}`) ?? 0));
    if (wrong.length > 0) {
      violations.push(`seed ${String(seed)}: tab ${String(index)} shows something else than the server at ${JSON.stringify(wrong)}`);
    }
    if (tab.storage.outbox() !== 0) {
      violations.push(`seed ${String(seed)}: tab ${String(index)} left ${String(tab.storage.outbox())} slices in the storage`);
    }
  }
  return violations;
}

describe("undo after painting offline never writes over another person's value", () => {
  for (const minutes of [2, 10, 60]) {
    test(`undo of a stroke replayed after ${String(minutes)} minutes puts back what someone painted meanwhile, not the value before`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.drop();
      ada.paint([[0, 0, 10], [1, 0, 10]]);
      await clock.advance(minutes * MINUTE / 2);
      bea.paint([[0, 0, 20]]);
      await clock.advance(minutes * MINUTE / 2);
      ada.restore();
      await rest(clock);
      assert.equal(server.cells.get("0,0"), 20, "Bea's newer value stays");
      assert.ok(ada.undo());
      await rest(clock);
      assert.deepEqual([server.cells.get("0,0"), server.cells.get("1,0"), ada.offered().size], [20, 0, 0], "the whole stroke is taken back, also what was offered of it");
      assert.ok(ada.redo());
      await rest(clock);
      assert.deepEqual([server.cells.get("0,0"), server.cells.get("1,0"), ada.offered().get("0,0")], [20, 10, 10], "and brought back, also the offer");
      assert.ok(ada.putOnTop());
      await rest(clock);
      assert.equal(server.cells.get("0,0"), 10);
      assert.ok(ada.undo());
      await rest(clock);
      assert.equal(server.cells.get("0,0"), 20, "Bea's value comes back, not the empty cell Ada saw");
      assert.equal(server.cells.get("1,0"), 10, "Ada's other cell is of the stroke before");
      assertConverged(server, people, [[0, 0], [1, 0]]);
      assert.ok(ada.redo());
      await rest(clock);
      assert.equal(server.cells.get("0,0"), 10, "redo paints Ada's value again");
      assert.ok(ada.undo());
      await rest(clock);
      assert.equal(server.cells.get("0,0"), 20, "and undo puts Bea's back again");
    });
  }

  test("undo pressed while the stroke still waits offline shows at once and goes after the replay, putting back the other's value", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint([[0, 0, 10], [1, 0, 10]]);
    await clock.advance(3 * MINUTE);
    bea.paint([[0, 0, 20]]);
    await clock.advance(SLICE_MS);
    assert.ok(ada.undo());
    await clock.advance(SLICE_MS);
    assert.deepEqual([ada.shown(0, 0), ada.shown(1, 0)], [0, 0], "the undo shows while offline");
    await clock.advance(8 * MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 20);
    assert.equal(server.cells.get("1,0"), 0);
    assertConverged(server, people, [[0, 0], [1, 0]]);
    assert.ok(server.applied.filter((write) => write.by === "ada" && strokeTagOf(write.stroke) === "undo").every((write) => write.prev === 10), "the undo wrote only over Ada's own cells");
  });

  test("redo before a waiting undo was sent takes it back: nothing of the undo goes out", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint([[2, 2, 10]]);
    await clock.advance(SLICE_MS);
    assert.ok(ada.undo());
    assert.equal(ada.shown(2, 2), 0);
    assert.ok(ada.redo());
    assert.equal(ada.shown(2, 2), 10);
    await clock.advance(5 * MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("2,2"), 10);
    assert.deepEqual(server.applied.filter((write) => strokeTagOf(write.stroke) === "undo"), [], "no undo was sent");
    assert.ok(ada.model?.canUndo, "the stroke can be undone again");
  });

  test("an undo made offline after the stroke was saved leaves a cell someone painted meanwhile and says so", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[0, 0, 10], [1, 0, 10]]);
    await rest(clock);
    ada.drop();
    bea.paint([[0, 0, 20]]);
    await clock.advance(SLICE_MS);
    assert.equal(ada.shown(0, 0), 10, "Ada has not heard of Bea's paint");
    assert.ok(ada.undo());
    await clock.advance(10 * MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 20, "Bea's value stays");
    assert.equal(server.cells.get("1,0"), 0);
    assertConverged(server, people, [[0, 0], [1, 0]]);
    assert.ok(ada.toasts.some((toast) => toast.startsWith("undoSkipped") && toast.includes('"count":1')), ada.toasts.join(" | "));
  });

  test("an undo whose answer was lost says after a short outage what it left", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[0, 0, 10], [1, 0, 10]]);
    await rest(clock);
    // Both go out in one task, Bea's first, and Ada's connection dies before either reaches her.
    bea.paint([[0, 0, 20]]);
    assert.ok(ada.undo());
    await loseAnswer(ada);
    assert.equal(server.cells.get("1,0"), 0, "the undo arrived");
    ada.drop(true);
    await clock.advance(20_000);
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 20, "Bea's value stays");
    assertConverged(server, people, [[0, 0], [1, 0]]);
    assert.ok(ada.toasts.some((toast) => toast.startsWith("undoSkipped") && toast.includes('"count":1')), ada.toasts.join(" | "));
  });

  test("an undo after someone painted over the replayed cells leaves them and says how many", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint([[0, 0, 10], [1, 0, 10]]);
    await clock.advance(10 * MINUTE);
    ada.restore();
    await rest(clock);
    bea.paint([[0, 0, 30]]);
    await rest(clock);
    assert.ok(ada.undo());
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 30);
    assert.equal(server.cells.get("1,0"), 0);
    assert.ok(ada.toasts.some((toast) => toast.startsWith("undoSkipped") && toast.includes('"count":1')), ada.toasts.join(" | "));
  });

  for (const minutes of [10, 60]) {
    test(`a stroke replayed after ${String(minutes)} minutes names its age, so the server tells whoever painted its cells since`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      ada.drop();
      ada.paint([[4, 4, 1]]);
      await clock.advance(minutes * MINUTE);
      ada.restore();
      await rest(clock);
      const named = server.ages.filter((each) => each.by === "ada");
      assert.equal(named.length, 1, "the replayed slice names its age");
      assert.ok((named[0]?.age ?? 0) >= minutes * MINUTE, `age ${String(named[0]?.age)}`);
      ada.paint([[5, 4, 1]]);
      await rest(clock);
      assert.equal(server.ages.length, 1, "a slice sent at once names none");
    });
  }
});

describe("object edits made offline for minutes", () => {
  for (const minutes of [2, 10, 60]) {
    test(`a rename made ${String(minutes)} minutes offline is stored after the reconnect`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      ada.drop();
      ada.rename("ada_offline");
      await clock.advance(minutes * MINUTE);
      assert.equal(ada.model?.objectsOf(PINS, MARKERS).get(PIANO)?.name, "ada_offline", "the rename shows while offline");
      ada.restore();
      await rest(clock);
      assert.equal(server.piano?.name, "ada_offline");
      assert.deepEqual(ada.model?.conflicts(), []);
    });

    test(`a rename made ${String(minutes)} minutes offline is held when someone renamed the object meanwhile, never written over it`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.drop();
      ada.rename("ada_offline");
      await clock.advance(minutes * MINUTE / 2);
      bea.rename("bea_online");
      await clock.advance(minutes * MINUTE / 2);
      ada.restore();
      await rest(clock);
      assert.equal(server.piano?.name, "bea_online", "Bea's saved name stays");
      assert.deepEqual(ada.model?.conflicts().map((each) => [each.kind, each.mine, each.theirs]), [["edited", "ada_offline", "bea_online"]], "Ada's name is held for her decision");
    });
  }

  test("a rename made offline survives a reload ten minutes in and is stored from the new page", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.rename("ada_offline");
    await clock.advance(10 * MINUTE);
    ada.crash();
    await clock.advance(SLICE_MS);
    ada.restore();
    await rest(clock);
    assert.equal(server.piano?.name, "ada_offline");
  });
});

/** Every cell the tests of a closed page look at. */
const UNDONE: readonly (readonly [number, number])[] = [[0, 0], [1, 0], [2, 0]];

/**
 * Lets the server take what the person sent, and kills the connection before the answer arrives.
 *
 * @param client - the person
 */
async function loseAnswer(client: Client): Promise<void> {
  const connection = client.connection;
  if (connection === null) {
    return;
  }
  // A frame is taken one task after it was sent, and its answer arrives one task after that.
  await Promise.resolve();
  connection.alive = false;
}

/**
 * Returns what the server holds in the cells of {@link UNDONE}.
 *
 * @param server - the server
 * @returns the values
 */
function stored(server: Server): number[] {
  return UNDONE.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0);
}

/**
 * The seeds of the check of undos through reloads and restarts that fail, each with its cause. They draw equal values
 * and a restart, after which the server tells nobody who painted a cell: no answer lets the page tell its own value
 * from a colleague's equal one. They failed the same way before strokes were told apart at all.
 */
const FORGOTTEN_WRITERS: ReadonlyMap<number, string> = new Map([
  [151, "Ada's undo of an answered stroke goes out after the restart and takes Bea's equal value"],
  [533, "Ada's strokes were stored and the last answer lost; undoing the upper one takes Bea's equal value"],
]);

/** No seed: whatever Bea undoes and redoes as well, the check holds. */
const NO_SEEDS: ReadonlyMap<number, string> = new Map();

describe("an undo that waits for its stroke's answer outlives the page", () => {
  for (const knows of [true, false]) {
    for (const stored of [true, false]) {
      for (const withLocks of [true, false]) {
        const how = `${stored ? "whose answer is lost" : "that never reached the server"} (${withLocks ? "with" : "without"} Web Locks${knows ? "" : ", a server that does not tell strokes apart"})`;

        /**
         * Opens Ada's and Bea's pages, has Ada paint over a stored 3 and a free cell, and leaves the stroke unanswered.
         *
         * @returns the world and its two people
         */
        const unanswered = async (): Promise<{ readonly clock: Clock; readonly server: Server; readonly people: Client[]; readonly ada: Client; readonly bea: Client }> => {
          const { clock, server, people } = await world(["ada", "bea"], { locks: withLocks });
          server.knowsStrokes = knows;
          const [ada, bea] = people as [Client, Client];
          bea.paint([[0, 0, 3]]);
          await rest(clock);
          if (!stored) {
            ada.drop();
          }
          ada.paint([[0, 0, 7], [1, 0, 7]]);
          if (stored) {
            // The server stores the stroke, and the connection dies before its answer arrives.
            await loseAnswer(ada);
            assert.equal(server.cells.get("1,0"), 7, "the server stored the stroke");
          }
          return { clock, server, people, ada, bea };
        };

        /**
         * Closes Ada's page, opens the next one and lets everything settle.
         *
         * @param ada - Ada
         * @param clock - the clock
         */
        const reopen = async (ada: Client, clock: Clock): Promise<void> => {
          ada.crash(false);
          await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
          ada.restore();
          ada.openPage();
          await rest(clock);
          await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
          await rest(clock);
          assert.equal(ada.storage.outbox(), 0, "nothing is left waiting in the storage");
        };

        // Where the server cannot tell strokes apart, a value it stored before the page closed may be someone else's as
        // well, so such a cell is left as it is stored.
        const stands = stored && !knows;
        const left = stands ? 7 : 0;

        test(`of a stroke ${how}: ${stands ? "what the server stored stands" : "the stroke stays undone, and once only"}`, async () => {
          const { clock, server, people, ada, bea } = await unanswered();
          assert.ok(ada.undo());
          await reopen(ada, clock);
          assert.equal(server.cells.get("0,0"), stands ? 7 : 3, "the value before comes back");
          assert.equal(server.cells.get("1,0") ?? 0, left, "the free cell is free again");
          assertConverged(server, people, UNDONE);
          assert.deepEqual(ada.toasts, [], "nothing claims that a cell was left");
          bea.paint([[0, 0, 7]]);
          await rest(clock);
          ada.crash();
          await rest(clock);
          assert.equal(server.cells.get("0,0"), 7, "a later page takes nothing back a second time");
        });

        test(`and is taken back by a redo, of a stroke ${how}: the stroke stands`, async () => {
          const { clock, server, people, ada } = await unanswered();
          assert.ok(ada.undo());
          assert.ok(ada.redo());
          await reopen(ada, clock);
          assert.equal(server.cells.get("0,0"), 7);
          assert.equal(server.cells.get("1,0"), 7);
          assertConverged(server, people, UNDONE);
        });

        test(`leaves what someone else painted meanwhile, of a stroke ${how}`, async () => {
          const { clock, server, people, ada, bea } = await unanswered();
          assert.ok(ada.undo());
          bea.paint([[0, 0, 9], [2, 0, 9]]);
          await rest(clock);
          await reopen(ada, clock);
          assert.equal(server.cells.get("0,0"), 9, "Bea's value stands");
          assert.equal(server.cells.get("1,0") ?? 0, left);
          assertConverged(server, people, UNDONE);
        });

        test(`leaves the very value the stroke wrote where someone else painted it meanwhile, of a stroke ${how}`, async () => {
          const { clock, server, people, ada, bea } = await unanswered();
          assert.ok(ada.undo());
          bea.paint([[0, 0, 7], [2, 0, 7]]);
          await rest(clock);
          await reopen(ada, clock);
          assert.equal(server.cells.get("0,0"), 7, "Bea's value stands");
          assert.equal(server.cells.get("1,0") ?? 0, left);
          assertConverged(server, people, UNDONE);
        });

        test(`keeps the order of a stroke painted after it, of a stroke ${how}`, async () => {
          const { clock, server, people, ada } = await unanswered();
          assert.ok(ada.undo());
          ada.paint([[1, 0, 5], [2, 0, 5]]);
          await reopen(ada, clock);
          assert.deepEqual(UNDONE.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0), [stands ? 7 : 3, 5, 5]);
          assertConverged(server, people, UNDONE);
        });

        test(`takes back what the server had not stored yet of a stroke that gave a cell two values, after a stroke ${how}`, async () => {
          const { clock, server, people, ada } = await unanswered();
          const stroke = ada.model?.beginStroke(PART, LAYER, "Twice");
          stroke?.paint([[2, 0, 4]]);
          await clock.advance(SLICE_MS);
          stroke?.paint([[2, 0, 6]]);
          stroke?.end();
          // The first of the two slices reached the server, its answer and the second one did not.
          server.cells.set("2,0", 4);
          assert.ok(ada.undo());
          assert.ok(ada.undo());
          await reopen(ada, clock);
          assert.deepEqual(UNDONE.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0), [stands ? 7 : 3, left, 4]);
          assertConverged(server, people, UNDONE);
        });
      }
    }
  }

  for (const reload of [true, false]) {
    const how = reload ? "after a reload" : "in the same page";

    /**
     * Brings Ada back online, from a new page or in the same one, and lets everything settle.
     *
     * @param ada - the person who painted offline
     * @param clock - the clock
     * @returns a promise that settles once everything is at rest
     */
    const back = async (ada: Client, clock: Clock): Promise<void> => {
      ada.restore();
      if (reload) {
        ada.crash();
      }
      await rest(clock);
      assert.equal(ada.storage.outbox(), 0, "nothing is left waiting in the storage");
    };

    test(`the same value painted again after the undo stays, ${how}`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      ada.paint([[0, 0, 3]]);
      await rest(clock);
      ada.drop();
      ada.paint([[0, 0, 7], [1, 0, 7]]);
      assert.ok(ada.undo());
      ada.paint([[0, 0, 7]]);
      assert.equal(ada.shown(0, 0), 7);
      await back(ada, clock);
      assert.equal(server.cells.get("0,0"), 7, "the second stroke stands");
      assert.equal(server.cells.get("1,0") ?? 0, 0, "the first one stays undone");
      assertConverged(server, people, UNDONE);
      assert.deepEqual(ada.toasts, []);
    });

    test(`the same value painted again and undone again gives the value before both, ${how}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      bea.paint([[0, 0, 3]]);
      await rest(clock);
      ada.drop();
      ada.paint([[0, 0, 7]]);
      assert.ok(ada.undo());
      ada.paint([[0, 0, 7], [1, 0, 5]]);
      assert.ok(ada.undo());
      ada.paint([[2, 0, 5]]);
      await back(ada, clock);
      assert.deepEqual(UNDONE.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0), [3, 0, 5]);
      assertConverged(server, people, UNDONE);
    });
  }

  test("a second tab of the person leaves it alone while the first is open, and sends it once the first is closed", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint([[0, 0, 7]]);
    assert.ok(ada.undo());
    const first = ada.page;
    const before = ada.storage.outbox();
    assert.equal(before, 2, "the stroke and its undo wait in the storage");
    ada.openPage();
    await clock.advance(SLICE_MS);
    assert.equal(ada.storage.outbox(), before, "both stay the first tab's");
    ada.locks?.release(first);
    ada.restore();
    ada.crash();
    await rest(clock);
    assert.equal(server.cells.get("0,0") ?? 0, 0);
    assert.equal(ada.storage.outbox(), 0);
  });

  for (const knows of [true, false]) {
    test(`an undo of a stroke answered in part takes back ${knows ? "all of it" : "what the server had not stored yet, and leaves the rest"}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      server.knowsStrokes = knows;
      bea.paint([[0, 0, 9]]);
      await rest(clock);
      ada.drop();
      ada.paint(Array.from({ length: 1001 }, (_, at) => [at % 32, Math.floor(at / 32), 7] as const));
      assert.ok(ada.undo());
      // Of the two slices only the first is answered.
      const receive = server.receive.bind(server);
      let ops = 0;
      server.receive = (connection, frame) => {
        if (frame.t === "op" && connection.client === ada) {
          ops += 1;
          if (ops > 1) {
            return;
          }
        }
        receive(connection, frame);
      };
      ada.restore();
      await rest(clock);
      assert.equal(server.cells.get("0,0"), 7, "the first slice landed on Bea's value");
      server.receive = receive;
      ada.crash();
      await rest(clock);
      assert.equal(server.cells.get("0,0"), knows ? 9 : 7, "Bea's value comes back where the stroke is known to be Ada's");
      assert.equal(server.cells.get("1,0"), knows ? 0 : 7);
      assert.equal(server.cells.get("8,31") ?? 0, 0, "the second slice stays undone");
      assertConverged(server, people, UNDONE);
    });
  }

  for (const [closed, knows] of [[false, true], [false, false], [true, true], [true, false]]) {
    test(`several undos wait in turn, also of strokes answered before, and all of them go out${closed === true ? " from the next page" : ""}${knows === true ? "" : ", as far as a server that does not tell strokes apart lets them"}`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      server.knowsStrokes = knows === true;
      ada.paint([[0, 0, 1], [1, 0, 1]]);
      await rest(clock);
      ada.paint([[0, 0, 2], [2, 0, 2]]);
      await rest(clock);
      ada.drop();
      ada.paint([[0, 0, 3]]);
      assert.ok(ada.undo() && ada.undo() && ada.undo());
      if (closed === true) {
        ada.crash();
      }
      ada.restore();
      await rest(clock);
      assert.deepEqual(UNDONE.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0), closed === true && knows !== true ? [2, 1, 2] : [0, 0, 0]);
      assert.equal(ada.storage.outbox(), 0);
      assert.deepEqual(ada.toasts, []);
      assertConverged(server, people, UNDONE);
    });
  }

  for (const knows of [true, false]) {
    test(`a redo that waits for an undo whose answer is lost ${knows ? "brings the stroke back" : "leaves what a server stored that does not tell strokes apart"}`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      server.knowsStrokes = knows;
      ada.paint([[0, 0, 7]]);
      await rest(clock);
      assert.ok(ada.undo());
      await loseAnswer(ada);
      assert.equal(server.cells.get("0,0"), 0, "the server stored the undo");
      assert.ok(ada.redo());
      ada.crash();
      await rest(clock);
      assert.equal(server.cells.get("0,0"), knows ? 7 : 0, "someone else may have cleared the cell since");
      assert.equal(ada.storage.outbox(), 0);
      assertConverged(server, people, UNDONE);
    });
  }

  // Fewer cells where Bea takes back too, so what she gives back often lies under strokes of Ada's, and as many again.
  for (const [undoes, width, known] of [[false, 4, FORGOTTEN_WRITERS], [true, 2, NO_SEEDS], [true, 4, NO_SEEDS]] as const) {
    test(`whatever a person paints, undoes and redoes, the next page stores what the closed one showed and keeps what others painted${undoes ? `, undid and redid in ${String(width)} cells` : ""}, seeded`, { timeout: patience(120_000) }, async () => {
      const failures: string[] = [];
      const forgotten: number[] = [];
      const seeds = seedRange(1, 800, 200);
      const cells = Array.from({ length: width }, (_, x): readonly [number, number] => [x, 0]);
      for (const seed of seeds) {
        const random = mulberry32(seed);
        // What happens to the line and the server is drawn apart from what people do.
        const fate = mulberry32(seed + 1_000_000);
        // So is what Bea takes back and brings back.
        const hers = mulberry32(seed + 2_000_000);
        const { clock, server, people } = await world(["ada", "bea"], { locks: random() < 0.5 });
        const [ada, bea] = people as [Client, Client];
        const steps: string[] = [];
        // In every second seed the storage has little room beside the painting, so an undo may not outlive the page.
        const tight = seed % 2 === 0;
        if (tight) {
          ada.storage.room = (painting) => painting + 500;
        }
        let value = 1;
        // Two seeds of three paint from two values only, so a stroke often writes what an earlier or another's wrote.
        const draw = (from = random): (readonly [number, number, number])[] =>
          Array.from({ length: 1 + Math.floor(from() * 3) }, () => [Math.floor(from() * cells.length), 0, seed % 3 === 0 ? value++ : 1 + Math.floor(from() * 2)] as const);
        const stored = (): number[] => cells.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0);
        // Bea has strokes to take back, which Ada saw.
        for (let stroke = 0; undoes && stroke < 3; stroke++) {
          const painted = draw(hers);
          bea.paint(painted);
          await rest(clock);
          steps.push(`Bea ${JSON.stringify(painted)}`);
        }
        // Ada's steps since her page opened, as the cells each painted, and whether the server answered it.
        type Step = { readonly stroke: string; readonly painted: ReadonlyMap<number, number>; answered: boolean };
        let done: Step[] = [];
        let undone: Step[] = [];
        // The values of the steps taken back or brought back since her page opened, per cell: an undo the storage had no
        // room for is lost with the page, so one of them may stand again.
        const back = new Map<number, number[]>();
        const redone = new Set<number>();
        // The toasts before her page opened: each page says it once.
        let told = 0;
        let lost = false;
        for (let at = 0; at < 16 && failures.length < 3; at++) {
          // Often a step's frames are out before the next one.
          if (fate() < 0.3) {
            await clock.advance(SLICE_MS);
            steps.push("a moment");
            if (ada.online && !lost) {
              for (const step of [...done, ...undone]) {
                step.answered = true;
              }
            }
          }
          const roll = random();
          if (roll < 0.35) {
            const painted = draw();
            const stroke = ada.paint(painted);
            done.push({ stroke, painted: new Map(painted.map(([x, , each]) => [x, each])), answered: false });
            undone = [];
            steps.push(`paint ${JSON.stringify(painted)}`);
          } else if (roll < 0.68) {
            const undo = roll < 0.58;
            const [from, to] = undo ? [done, undone] : [undone, done];
            const step = from.pop();
            if (step === undefined) {
              continue;
            }
            (undo ? () => ada.undo() : () => ada.redo())();
            to.push(step);
            step.painted.forEach((_, x) => (undo ? redone.delete(x) : redone.add(x)));
            step.painted.forEach((each, x) => back.set(x, [...(back.get(x) ?? []), each]));
            steps.push(undo ? "undo" : "redo");
          } else if (roll < 0.76) {
            await loseAnswer(ada);
            lost = true;
            steps.push("lose the answer");
          } else if (roll < 0.82) {
            ada.drop();
            steps.push("drop");
          } else if (roll < 0.88 && ada.online && !lost) {
            await rest(clock);
            for (const step of [...done, ...undone]) {
              step.answered = true;
            }
            steps.push("rest");
          } else {
            const shown = cells.map(([x, y]) => ada.shown(x, y));
            const before = stored();
            const toasts = ada.toasts.length;
            // Half of the time the same page goes on once its line is back.
            const live = random() < 0.5;
            // The server may restart after Bea painted, which makes it forget who painted what, or Ada stays away for
            // longer than it keeps operations.
            const outage = fate();
            const restarts = outage < 0.3;
            const away = outage > 0.7;
            if (live) {
              ada.drop();
            } else {
              ada.crash(false);
            }
            const painted = random() < 0.5 ? draw() : [];
            // The strokes the server had already when Bea painted, whose answers were lost: her painting is the later one.
            const had = new Set(server.applied.map(({ stroke }) => stroke));
            const acts: string[] = [JSON.stringify(painted)];
            const written = server.applied.length;
            bea.paint(painted);
            for (let act = undoes ? Math.floor(hers() * 4) : 0; act > 0; act--) {
              await clock.advance(SLICE_MS);
              const undo = hers() < 0.7;
              if (undo ? bea.undo() : bea.redo()) {
                acts.push(undo ? "undo" : "redo");
              }
            }
            await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
            // What Bea wrote last in each cell, by painting or by taking back.
            const others = new Map<number, number>();
            const tookBack = new Set<number>();
            const changed = new Set<number>();
            for (const { by, cell, value: each, prev, stroke } of server.applied.slice(written)) {
              const x = Number(cell.split(",")[0]);
              if (by === "bea") {
                others.set(x, each);
                if (each !== prev) {
                  changed.add(x);
                }
                tookBack[strokeTagOf(stroke) === "undo" ? "add" : "delete"](x);
              }
            }
            if (restarts) {
              server.restart();
              await rest(clock);
            } else if (away) {
              if (outage > 0.85) {
                bea.drop();
              }
              await clock.advance(11 * MINUTE);
              bea.restore();
            }
            ada.restore();
            if (!live) {
              ada.openPage();
            }
            await rest(clock);
            steps.push(`${live ? "line back" : "reload"}${restarts ? " and restart" : away ? " after 11 minutes" : ""}, Bea ${acts.join(", ")}`);
            const after = stored();
            // Only an undo she was told is lost with the page may be missing.
            const gaveUp = tight && ada.toasts.slice(told).some((toast) => toast.startsWith("undoNotKept"));
            const wrong = cells.some(([x]) => {
              const other = others.get(x);
              // Her stroke the server had before Bea painted lands once, also where its answer was lost: Bea's is the later.
              const standing = done.some((step) => !step.answered && step.painted.has(x) && !had.has(step.stroke));
              // What Ada showed is stored, unless Bea painted the cell and nothing of Ada's was to be painted over it.
              // Where Bea took back her own, Ada's undo of what lay beneath may have made the cell hers again.
              const returned = undoes && other === before[x] && tookBack.has(x) && after[x] === shown[x];
              // Where Bea changed the cell, hers stays and Ada's is offered; the same value again leaves nothing to decide.
              if (standing && !returned && other !== undefined && changed.has(x)) {
                return after[x] !== other || (other !== shown[x] && !gaveUp && !back.has(x) && ada.offered().get(`${String(x)},0`) !== shown[x]) || ada.shown(x, 0) !== other || bea.shown(x, 0) !== other;
              }
              const meant = other === undefined || standing ? [shown[x]] : [other];
              // A redo goes by the value: it paints over a colleague's that equals what the undo had put back.
              if (redone.has(x) && other === before[x]) {
                meant.push(shown[x]);
              }
              // Where Bea took back all she painted the cell holds again what it held, which may be Ada's own to take back.
              if (undoes && other === before[x] && tookBack.has(x)) {
                meant.push(shown[x]);
              }
              // A server that forgot the writers cannot confirm that a cell is still Ada's, so the next page's undo or
              // redo may leave the cell as it is.
              if (!live && restarts && other === undefined && back.has(x)) {
                meant.push(before[x]);
              }
              if (gaveUp && back.has(x)) {
                meant.push(before[x], ...(back.get(x) ?? []), ...done.map((step) => step.painted.get(x)));
              }
              return !meant.includes(after[x]) || ada.shown(x, 0) !== after[x] || bea.shown(x, 0) !== after[x];
            });
            if ((restarts || undoes) && wrong && ada.storage.outbox() === 0 && known.has(seed)) {
              forgotten.push(seed);
              break;
            }
            if (wrong || ada.storage.outbox() !== 0) {
              failures.push(`seed ${String(seed)}: showed ${String(shown)}, held ${String(before)}, stored ${String(after)}, left ${String(ada.storage.outbox())}, now ${[ada, bea].map((client) => cells.map(([x, y]) => client.shown(x, y)).join()).join(" and ")}: ${steps.join(", ")}`);
              break;
            }
            const strokes = done.length;
            done = [];
            undone = [];
            if (live && undoes && !restarts) {
              // Once Ada took back all her page painted, what Bea wrote last stands again wherever it was hers.
              for (let step = 0; step < strokes; step++) {
                ada.undo();
                await rest(clock);
              }
              const left = stored();
              const gone = [...others].filter(([x, other]) => left[x] !== other && !(tookBack.has(x) && other === before[x]));
              if (gone.length > 0 && known.has(seed)) {
                forgotten.push(seed);
              } else if (gone.length > 0) {
                failures.push(`seed ${String(seed)}: the undos left ${String(left)} where Bea wrote ${JSON.stringify(gone)}, held ${String(before)}, now 0: ${steps.join(", ")}`);
              }
            }
            if (live) {
              break;
            }
            told = toasts;
            back.clear();
            redone.clear();
            lost = false;
          }
        }
      }
      assert.deepEqual(failures, []);
      assert.deepEqual(forgotten, seeds.filter((seed) => known.has(seed)), "a listed seed that passes by now leaves the list");
    });
  }

  for (const restarted of [false, true]) {
    test(`several undos that wait leave a colleague's equal values from the next page${restarted ? ", also once the server forgot who painted" : ""}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.paint([[0, 0, 1], [1, 0, 1]]);
      await rest(clock);
      ada.drop();
      ada.paint([[2, 0, 3]]);
      assert.ok(ada.undo() && ada.undo());
      bea.paint([[0, 0, 1]]);
      await rest(clock);
      if (restarted) {
        server.marks.clear();
      }
      ada.crash();
      ada.restore();
      await rest(clock);
      assert.deepEqual(stored(server), [1, restarted ? 1 : 0, 0]);
      assert.equal(ada.storage.outbox(), 0);
      assertConverged(server, people, UNDONE);
    });
  }

  test("an undo leaves a colleague's equal value that the undo of a later stroke put back from the next page", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[0, 0, 2], [1, 0, 2]]);
    await rest(clock);
    ada.drop();
    ada.paint([[0, 0, 1], [1, 0, 1]]);
    assert.ok(ada.undo() && ada.undo());
    ada.crash(false);
    bea.paint([[0, 0, 2]]);
    await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
    ada.restore();
    ada.openPage();
    await rest(clock);
    assert.deepEqual([stored(server)[0], stored(server)[1]], [2, 0]);
    assertConverged(server, people, UNDONE);
  });

  test("shows what stands below a stroke once the redo it was painted over is taken back", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.paint([[0, 0, 2]]);
    await rest(clock);
    assert.ok(ada.undo() && ada.redo());
    ada.drop();
    ada.paint([[0, 0, 1]]);
    assert.ok(ada.undo());
    assert.equal(ada.shown(0, 0), 2);
    assert.ok(ada.undo());
    assert.equal(ada.shown(0, 0), 0);
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("0,0") ?? 0, 0);
    assertConverged(server, people, [[0, 0]]);
  });

  test("says that an undo is lost with the page, not the painting, when only the undo gave up its room", async () => {
    const { people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint([[0, 0, 7], [1, 0, 7]]);
    const full = ada.storage.size();
    ada.storage.room = () => full;
    assert.ok(ada.undo());
    assert.deepEqual(ada.toasts.map((toast) => toast.split(" ")[0]), ["undoNotKept"]);
  });

  test("gives its room in a full storage to what is painted after it", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    const half = (from: number, value: number): (readonly [number, number, number])[] => Array.from({ length: 500 }, (_, at) => [(from + at) % 32, Math.floor((from + at) / 32), value] as const);
    ada.drop();
    ada.paint(half(0, 1_000_001));
    const painted = ada.storage.size();
    assert.ok(ada.undo());
    const full = ada.storage.size();
    assert.ok(full < 2 * painted + painted && full > painted, "the undo is stored beside the stroke");
    // Both strokes fit, or the first one with its undo, and not all three.
    ada.storage.room = () => Math.max(full, 2 * painted) + 200;
    ada.paint(half(500, 1_000_002));
    ada.crash(false);
    ada.restore();
    ada.openPage();
    await rest(clock);
    assert.equal(server.cells.get("20,15"), 1_000_002, "the first cell painted after the undo");
    assert.equal(server.cells.get("7,31"), 1_000_002, "the last one");
    assertConverged(server, people, [[20, 15], [7, 31]]);
    assert.equal(ada.storage.outbox(), 0);
  });

  for (const again of [false, true]) {
    test(`an undo stored before the page closed ${again ? "stays when it was brought back and taken back again" : "is brought back where it still stands"}, and the page shows what is stored`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.paint([[0, 0, 7], [1, 0, 7]]);
      await rest(clock);
      ada.drop();
      assert.ok(ada.undo() && ada.redo());
      if (again) {
        assert.ok(ada.undo());
      }
      ada.crash(false);
      bea.paint([[0, 0, 9]]);
      await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
      ada.restore();
      ada.openPage();
      await rest(clock);
      assert.deepEqual(UNDONE.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0), [9, again ? 0 : 7, 0]);
      assertConverged(server, people, UNDONE);
    });
  }

  test("holds nothing back that the storage could not keep: it is sent at once, after what waits already", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.paint([[0, 0, 1], [1, 0, 1]]);
    assert.ok(ada.undo());
    ada.paint([[0, 0, 2]]);
    ada.storage.room = () => 0;
    ada.paint([[0, 0, 3], [1, 0, 3]]);
    // The server takes what was sent before the page goes away, before any answer arrives.
    await loseAnswer(ada);
    ada.storage.entries.clear();
    ada.crash();
    await rest(clock);
    assert.deepEqual(UNDONE.map(([x, y]) => server.cells.get(`${String(x)},${String(y)}`) ?? 0), [3, 3, 0]);
    assertConverged(server, people, UNDONE);
  });

  test("gives its room in a full storage to an object edit made after it", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint(Array.from({ length: 200 }, (_, at) => [at % 32, Math.floor(at / 32), 7] as const));
    assert.ok(ada.undo());
    const full = ada.storage.size();
    ada.storage.room = () => full;
    ada.rename("grand piano");
    ada.crash(false);
    ada.restore();
    ada.openPage();
    await rest(clock);
    assert.equal(server.piano?.name, "grand piano", "the edit is stored from the next page");
    assert.equal(server.cells.get("0,0"), 7, "the undo made room for it");
  });

  test("writes about as much to the storage as the stroke, however many slices the stroke has", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    const before = ada.storage.written;
    const stroke = ada.model?.beginStroke(PART, LAYER, "Scribbled");
    for (let slice = 0; slice < 40; slice++) {
      stroke?.paint(Array.from({ length: 1000 }, (_, at) => [at % 250, slice * 4 + Math.floor(at / 250), 7] as const));
    }
    stroke?.end();
    const painted = ada.storage.written - before;
    assert.ok(ada.undo());
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("0,0") ?? 0, 0);
    assert.equal(ada.storage.outbox(), 0);
    assert.ok(ada.storage.written - before < 3 * painted, `wrote ${String(ada.storage.written - before)} characters for ${String(painted)} painted`);
  });

  test("of a stroke refused in part leaves what someone else painted on a refused cell", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint(Array.from({ length: 1001 }, (_, at) => [at % 32, Math.floor(at / 32), 7] as const));
    assert.ok(ada.undo());
    const receive = server.receive.bind(server);
    let ops = 0;
    server.receive = (connection, frame) => {
      if (frame.t !== "op" || connection.client !== ada) {
        receive(connection, frame);
        return;
      }
      // The first slice is refused, the second one is never answered.
      ops += 1;
      if (ops === 1) {
        queueMicrotask(() => connection.events.message(JSON.stringify({ t: "nack", doc: "d1", id: frame.id, reason: "invalid" })));
      }
    };
    ada.restore();
    await rest(clock);
    bea.paint([[0, 0, 7]]);
    await rest(clock);
    server.receive = receive;
    ada.crash();
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 7, "Bea's value stands");
    assert.equal(server.cells.get("8,31") ?? 0, 0, "the second slice stays undone");
    assertConverged(server, people, UNDONE);
    assert.equal(ada.storage.outbox(), 0);
  });

  test("of a stroke the server refuses from the next page, nothing is stored and nothing is left waiting", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint([[0, 0, 7]]);
    assert.ok(ada.undo());
    const receive = server.receive.bind(server);
    server.receive = (connection, frame) => {
      if (frame.t === "op") {
        queueMicrotask(() => connection.events.message(JSON.stringify({ t: "nack", doc: "d1", id: frame.id, reason: "locked" })));
      } else {
        receive(connection, frame);
      }
    };
    ada.crash();
    ada.restore();
    await rest(clock);
    assert.deepEqual(server.applied, []);
    assert.equal(ada.model?.cell(PART, LAYER, 0, 0), 0, "the cell shows as it is stored");
    assert.equal(ada.storage.outbox(), 0);
  });
});

describe("an undo takes back its own stroke, not an equal value of another", () => {
  for (const knows of [true, false]) {
    test(`a colleague's repaint with the same value ${knows ? "stays" : "goes where the server cannot tell, as it always did"}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      server.knowsStrokes = knows;
      ada.paint([[0, 0, 7], [1, 0, 7]]);
      await rest(clock);
      bea.paint([[0, 0, 7]]);
      await rest(clock);
      assert.ok(ada.undo());
      await rest(clock);
      assert.deepEqual(stored(server), [knows ? 7 : 0, 0, 0]);
      assert.ok(ada.redo());
      await rest(clock);
      assert.deepEqual(stored(server), [7, 7, 0]);
      assert.ok(ada.undo());
      await rest(clock);
      assert.deepEqual(stored(server), [knows ? 7 : 0, 0, 0]);
      assertConverged(server, people, UNDONE);
    });
  }

  for (const value of [7, 5]) {
    test(`painting ${String(value)} over an undo that waits goes out at once and undoes to what the undo put back`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.paint([[0, 0, 7], [1, 0, 7]]);
      bea.paint([[1, 0, 3]]);
      // What the server sends Ada takes its time, so what follows goes out before her first answer.
      const late = server.delay(ada);
      await clock.advance(SLICE_MS);
      assert.ok(ada.undo());
      ada.paint([[0, 0, value]]);
      await clock.advance(SLICE_MS);
      assert.equal(server.cells.get("0,0"), value, "nothing holds it back");
      await late();
      await rest(clock);
      assert.deepEqual([ada.shown(0, 0), server.cells.get("0,0")], [value, value], "the undo leaves it");
      assert.ok(ada.undo());
      await rest(clock);
      assert.deepEqual(stored(server).slice(0, 1), [0]);
      assert.deepEqual(ada.toasts.filter((text) => text.includes("painted")), []);
      assertConverged(server, people, UNDONE);
    });
  }

  test("strokes that painted over each other with the same value undo to the value before all of them", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[0, 0, 7], [1, 0, 7], [2, 0, 7]]);
    await rest(clock);
    ada.paint([[0, 0, 7]]);
    bea.paint([[1, 0, 7]]);
    await rest(clock);
    ada.undo();
    bea.undo();
    await rest(clock);
    assert.deepEqual(stored(server), [7, 7, 7]);
    assert.ok(ada.undo());
    await rest(clock);
    assert.deepEqual(stored(server), [0, 0, 0]);
    assert.deepEqual([...ada.toasts, ...bea.toasts], []);
    assertConverged(server, people, UNDONE);
  });
});

describe("strokes painted over one another before the server answered are taken back one by one", () => {
  // How Ada's line goes and comes back on the same page: whether the server has her strokes, and what happens.
  const WAYS: readonly (readonly [string, boolean, (clock: Clock, server: Server, ada: Client) => Promise<void>])[] = [
    ["the line is back after 11 minutes", false, (clock) => clock.advance(11 * MINUTE)],
    ["the server restarted", false, (_clock, server) => Promise.resolve(server.restart())],
    ["the server restarted, and only the answers were lost", true, async (_clock, server, ada) => {
      await loseAnswer(ada);
      server.restart(true);
    }],
    ["only the answers were lost, for 11 minutes", true, async (clock, _server, ada) => {
      await loseAnswer(ada);
      ada.drop(true);
      await clock.advance(11 * MINUTE);
    }],
  ];
  for (const [way, taken, happens] of WAYS) {
    for (const second of [7, 5]) {
      for (const undos of [1, 2]) {
        // Ada does not hear of what a colleague paints while her line is down.
        for (const other of taken ? [0] : [0, 9]) {
          test(`7, then ${String(second)}, ${String(undos)} undone, over a ${String(other)} she does not see: ${way}`, async () => {
            const { clock, server, people } = await world(["ada", "bea"]);
            const [ada, bea] = people as [Client, Client];
            if (!taken) {
              ada.drop(true);
              bea.paint([[0, 0, other]]);
              await clock.advance(SLICE_MS);
            }
            ada.paint([[0, 0, 7]]);
            ada.paint([[0, 0, second]]);
            for (let at = 0; at < undos; at++) {
              assert.ok(ada.undo());
            }
            await happens(clock, server, ada);
            ada.restore();
            await rest(clock);
            await rest(clock);
            assert.equal(server.cells.get("0,0") ?? 0, undos === 1 && other === 0 ? 7 : other);
            assert.equal(ada.storage.outbox(), 0);
            assert.deepEqual([...ada.offered().values()], undos === 1 && other !== 0 ? [7] : [], "the stroke that stands is offered where Bea's is newer");
            assertConverged(server, people, [[0, 0]]);
          });
        }
      }
    }
  }

  // Ada's 7 was stored and its answer lost; Bea painted 9 over it before Ada, who does not see it, painted on.
  for (const second of [7, 5]) {
    for (const undos of [1, 2]) {
      test(`7, Bea's 9, then ${String(second)}, ${String(undos)} undone after 11 minutes: the 9 she does not see comes back`, async () => {
        const { clock, server, people } = await world(["ada", "bea"]);
        const [ada, bea] = people as [Client, Client];
        ada.paint([[0, 0, 7]]);
        await loseAnswer(ada);
        assert.equal(server.cells.get("0,0"), 7);
        ada.drop(true);
        bea.paint([[0, 0, 9]]);
        await clock.advance(SLICE_MS);
        ada.paint([[0, 0, second]]);
        for (let at = 0; at < undos; at++) {
          assert.ok(ada.undo());
        }
        await clock.advance(11 * MINUTE);
        ada.restore();
        await rest(clock);
        await rest(clock);
        assert.equal(server.cells.get("0,0"), 9);
        assert.equal(ada.storage.outbox(), 0);
        assertConverged(server, people, [[0, 0]]);
      });
    }
  }

  for (const other of [7, 9]) {
    test(`a 7 stored over Bea's ${String(other)} Ada does not see, its answer lost, gives that back when undone`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      // Both go out in one task, Bea's first, and Ada's connection dies before either reaches her.
      bea.paint([[0, 0, other]]);
      ada.paint([[0, 0, 7]]);
      await loseAnswer(ada);
      assert.equal(server.cells.get("0,0"), 7);
      assert.ok(ada.undo());
      ada.drop(true);
      await clock.advance(11 * MINUTE);
      ada.restore();
      await rest(clock);
      await rest(clock);
      assert.equal(server.cells.get("0,0"), other);
      assertConverged(server, people, [[0, 0]]);
    });
  }

  test("a stroke painted over one that a busy server refused at first", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    server.busy = 1;
    ada.paint([[0, 0, 7]]);
    ada.paint([[0, 0, 5]]);
    await rest(clock);
    assert.ok(ada.undo());
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 7);
    assert.ok(ada.undo());
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 0);
  });
});

/** What the check of the strokes beneath an operation reads of one the model keeps without an answer. */
interface Waiting {
  /** The grid it paints, as `part/layer`. */
  readonly target: string | null;
  /** Per chunk its cells, by their places in the chunk. */
  readonly writes: ReadonlyMap<string, { readonly indexes: readonly number[] }>;
  /** Its place in the order. */
  readonly seq?: number;
  /** Its payload. */
  readonly data?: { readonly stroke?: string; readonly undoes?: string };
  /** Per cell, the operations that left it to this one. */
  readonly under?: ReadonlyMap<string, readonly { readonly from: Waiting }[]>;
}

/** What the check of the strokes beneath an operation reads of the model. */
interface Insides {
  /** The operations without an answer. */
  readonly pending: readonly Waiting[];
  /** The strokes the model knows, by their ids. */
  readonly strokeStates: ReadonlyMap<string, unknown>;
  /** Leaves cells out of a resend. */
  passOn(pending: Waiting, before: Waiting["writes"], operations: readonly Waiting[]): void;
  /** Makes an operation into those of its resend. */
  takeResend(pending: Waiting, parts: readonly unknown[]): readonly Waiting[];
}

/**
 * Lists the cells of an operation.
 *
 * @param writes - its cells per chunk, by their places in the chunk
 * @returns the cells as `x,y`, each once
 */
function cellsIn(writes: Waiting["writes"]): Set<string> {
  return new Set([...writes].flatMap(([chunk, { indexes }]) => {
    const [cx = 0, cy = 0] = chunk.split(",").map(Number);
    return indexes.map((index) => `${String(cx * GRID_CHUNK_SIZE + (index % GRID_CHUNK_SIZE))},${String(cy * GRID_CHUNK_SIZE + Math.floor(index / GRID_CHUNK_SIZE))}`);
  }));
}

/**
 * Follows a page with the plain way to tell which later operation a cell left out of a resend goes to: walk every one
 * that waits, cell by cell. The model goes chunk by chunk in its place, which must tell the same.
 *
 * @param client - the person whose open page is followed
 * @returns tells where the model and the walk differed, at every resend since and now, and how many strokes were compared
 */
function walkBeside(client: Client): () => { readonly wrong: string[]; readonly compared: number } {
  const model = client.model as unknown as Insides;
  // Per operation and cell, the earlier strokes whose cell was left out of their resend because this one paints it.
  const onto = new Map<Waiting, Map<string, string[]>>();
  const paints = (each: Waiting): boolean => each.seq !== undefined && each.data !== undefined && each.data.undoes === undefined;
  const idOf = (each: Waiting): string => each.data?.stroke ?? "";
  const passOn = model.passOn.bind(model);
  model.passOn = (pending, before, operations) => {
    if (model.strokeStates.has(idOf(pending)) && paints(pending)) {
      const kept = new Set(operations.flatMap(({ writes }) => [...cellsIn(writes)]));
      const left = new Set([...cellsIn(before)].filter((key) => !kept.has(key)));
      for (const other of model.pending.filter((each) => each.target === pending.target && paints(each) && (each.seq ?? 0) > (pending.seq ?? 0)).sort((one, two) => (one.seq ?? 0) - (two.seq ?? 0))) {
        for (const key of cellsIn(other.writes)) {
          if (left.delete(key)) {
            const cells = onto.get(other) ?? new Map<string, string[]>();
            onto.set(other, cells.set(key, [...(onto.get(pending)?.get(key) ?? []), idOf(pending), ...(cells.get(key) ?? [])]));
          }
        }
      }
    }
    passOn(pending, before, operations);
    compare();
  };
  const takeResend = model.takeResend.bind(model);
  model.takeResend = (pending, parts) => {
    const operations = takeResend(pending, parts);
    const cells = onto.get(pending);
    if (cells !== undefined) {
      operations.forEach((part) => onto.set(part, cells));
    }
    return operations;
  };
  const wrong: string[] = [];
  let compared = 0;
  const compare = (): void => {
    for (const pending of model.pending.filter(paints)) {
      for (const key of new Set([...(onto.get(pending)?.keys() ?? []), ...(pending.under?.keys() ?? [])])) {
        const walked = onto.get(pending)?.get(key) ?? [];
        const listed = (pending.under?.get(key) ?? []).map(({ from }) => idOf(from));
        compared += walked.length;
        if (walked.join() !== listed.join()) {
          wrong.push(`${idOf(pending)} at ${key}: the walk finds ${walked.join()}, the model tells ${listed.join()}`);
        }
      }
    }
  };
  return () => {
    compare();
    return { wrong, compared };
  };
}

/**
 * Paints many slices one after the other.
 *
 * @param clock - the clock
 * @param client - who paints
 * @param count - how many slices
 * @returns how long each took, in milliseconds
 */
async function paintSlices(clock: Clock, client: Client, count: number): Promise<number[]> {
  const took: number[] = [];
  for (let at = 0; at < count; at++) {
    const start = performance.now();
    client.paint(Array.from({ length: 60 }, (_, cell) => [(at + (cell % 10)) % 32, (Math.floor((at * 3) / 32) + Math.floor(cell / 10)) % 32, 1 + (at % 200)]));
    await clock.advance(SLICE_MS);
    took.push(performance.now() - start);
  }
  return took;
}

/**
 * Finds the middle of some measurements, which a pause of a busy machine does not move.
 *
 * @param values - the measurements
 * @returns the median
 */
function middle(values: readonly number[]): number {
  return values.toSorted((left, right) => left - right)[values.length >> 1] ?? 0;
}

/**
 * Counts how often the blocks of the SDK's own code run: every call, every turn of a loop and every branch taken, as
 * the engine counts them. Unlike the time it is the same on a busy machine. What the tests and their fakes do is not
 * counted. The engine counts only in code that first ran while it counts, so this starts before the first test.
 */
const counting = new Session();
counting.connect();
counting.post("Profiler.enable");
counting.post("Profiler.startPreciseCoverage", { callCount: true, detailed: true });

/**
 * Counts the blocks of the SDK's own code that run meanwhile.
 *
 * @param work - what to count
 * @returns the number of blocks that ran
 */
async function countBlocks(work: () => Promise<void>): Promise<number> {
  // Taking the counts sets them back to zero.
  counting.post("Profiler.takePreciseCoverage");
  await work();
  let blocks = 0;
  // The session is in this thread, so it answers before the call returns.
  counting.post("Profiler.takePreciseCoverage", (error, coverage) => {
    assert.equal(error, null);
    for (const script of coverage.result.filter(({ url }) => /\/module-sdk\/src\/(?!testing\/)/.test(url) && !url.endsWith(".test.ts"))) {
      blocks += script.functions.reduce((sum, { ranges }) => sum + ranges.reduce((inner, { count }) => inner + count, 0), 0);
    }
  });
  return blocks;
}

describe("the undo of a stroke whose value lies in the cell after a restart", () => {
  test("a stroke painted and undone before the line went leaves the same value a colleague painted", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[1, 0, 2]]);
    assert.ok(ada.undo());
    ada.drop();
    bea.paint([[1, 0, 2]]);
    await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
    server.restart();
    await rest(clock);
    ada.restore();
    await rest(clock);
    await rest(clock);
    assert.equal(server.cells.get("1,0"), 2, "Bea's cell stays");
    assertConverged(server, people, [[1, 0]]);
  });

  test("a stroke the server had stored goes, as the server still knows that it landed", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.paint([[1, 0, 2]]);
    await loseAnswer(ada);
    assert.equal(server.cells.get("1,0"), 2);
    assert.ok(ada.undo());
    server.restart(true);
    ada.restore();
    await rest(clock);
    await rest(clock);
    assert.equal(server.cells.get("1,0"), 0);
    assert.equal(ada.storage.outbox(), 0);
    assertConverged(server, people, [[1, 0]]);
  });
});

describe("painting while many slices wait", () => {
  test("a slice painted after many that wait takes no longer than an early one", { timeout: patience(120_000) }, async () => {
    const { clock, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    const took = await paintSlices(clock, ada, 1600);
    const [early, late] = [middle(took.slice(0, 200)), middle(took.slice(1400))];
    assert.ok(late < early * 4, `an early slice takes ${early.toFixed(2)} ms, a late one ${late.toFixed(2)} ms`);
  });

  /**
   * Counts the work of sending a long outbox.
   *
   * @param count - how many slices wait
   * @param back - lets Ada send them
   * @param away - how long she is away before, in milliseconds
   * @returns the blocks of code that ran, and the characters written to the browser's storage
   */
  async function flush(count: number, back: (clock: Clock, ada: Client) => Promise<void> | void, away = SLICE_MS): Promise<{ readonly blocks: number; readonly written: number }> {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    await paintSlices(clock, ada, count);
    await clock.advance(away);
    const written = ada.storage.written;
    const blocks = await countBlocks(async () => {
      await back(clock, ada);
      await rest(clock);
    });
    assert.equal(ada.storage.outbox(), 0);
    assert.equal(server.cells.get("5,5"), ada.shown(5, 5));
    return { blocks, written: ada.storage.written - written };
  }

  /**
   * Tells how many blocks run when the chunk is laid out once per answer with every cell that still waits, of the 60
   * each slice has. Nothing else may walk over all that waits.
   *
   * @param count - how many slices wait
   * @returns the number of blocks
   */
  const layout = (count: number): number => (60 * count * (count + 1)) / 2;

  for (const [way, layouts, back] of [
    ["the line is back", 1, (_clock: Clock, ada: Client) => ada.restore()],
    // The next page lays the chunk out for every slice it takes over as well.
    ["the next page takes it over", 2, async (clock: Clock, ada: Client) => {
      ada.crash(false);
      await clock.advance(OUTBOX_LEASE_MS);
      ada.restore();
      ada.openPage();
    }],
  ] as const) {
    test(`four times as many slices do not take sixteen times as much work to send once ${way}`, { timeout: patience(120_000) }, async () => {
      const [short, long] = [await flush(300, back), await flush(1200, back)];
      assert.ok(short.blocks > layout(300) / 2, `the work was counted: ${String(short.blocks)} blocks`);
      assert.ok(long.blocks < short.blocks * 16, `300 slices take ${String(short.blocks)} blocks, 1200 take ${String(long.blocks)}`);
      assert.ok(long.blocks < layout(1200) * (layouts + 0.25), `1200 slices take ${String(long.blocks)} blocks, laying the chunk out ${String(layouts * layout(1200))}`);
      assert.ok(long.written <= short.written * 5, `300 slices write ${String(short.written)} characters, 1200 write ${String(long.written)}`);
    });
  }

  test("slices that go out again without the cells painted over take no more work than whole ones", { timeout: patience(120_000) }, async () => {
    const back = (_clock: Clock, ada: Client): void => ada.restore();
    const [whole, reduced] = [await flush(1200, back), await flush(1200, back, 3 * MINUTE)];
    // Fewer cells wait, so less than one laying out of them all; the whole ones alone would hide a walk both take.
    assert.ok(reduced.blocks < layout(1200) * 0.75, `reduced slices take ${String(reduced.blocks)} blocks, laying the chunk out whole ${String(layout(1200))}`);
    assert.ok(reduced.blocks > 0 && reduced.blocks < whole.blocks, `whole slices take ${String(whole.blocks)} blocks, reduced ones ${String(reduced.blocks)}`);
  });

  test("a cell left out of a resend goes to the same later stroke as a walk over everything that waits finds, seeded", { timeout: patience(120_000) }, async () => {
    const failures: string[] = [];
    let compared = 0;
    for (const seed of seedRange(1, 2400, 1200)) {
      const random = mulberry32(seed);
      const { clock, server, people } = await world(["ada", "bea"], { locks: random() < 0.5 });
      const [ada, bea] = people as [Client, Client];
      const width = 2 + Math.floor(random() * 4);
      // Some seeds paint across the border of two chunks.
      const left = random() < 0.3 ? GRID_CHUNK_SIZE - 2 : 0;
      const draw = (): (readonly [number, number, number])[] =>
        Array.from({ length: 1 + Math.floor(random() * 6) }, () => [left + Math.floor(random() * width), Math.floor(random() * 2), 1 + Math.floor(random() * 3)] as const);
      let walk = walkBeside(ada);
      let before = 0;
      const steps: string[] = [];
      for (let at = 0; at < 40 && failures.length < 3; at++) {
        const roll = random();
        if (roll < 0.4) {
          ada.paint(draw());
          steps.push("paint");
        } else if (roll < 0.5) {
          const stroke = ada.model?.beginStroke(PART, LAYER, "Painted");
          for (let slice = 0; slice < 3; slice++) {
            stroke?.paint(draw());
            await clock.advance(SLICE_MS);
          }
          stroke?.end();
          steps.push("paint on");
        } else if (roll < 0.6) {
          ada.undo();
          steps.push("undo");
        } else if (roll < 0.65) {
          ada.redo();
          steps.push("redo");
        } else if (roll < 0.72) {
          bea.paint(draw());
          steps.push("Bea paints");
        } else if (roll < 0.78) {
          ada.drop();
          steps.push("drop");
        } else if (roll < 0.83) {
          ada.restore();
          steps.push("line back");
        } else if (roll < 0.86) {
          server.busy = 1 + Math.floor(random() * 3);
          steps.push("busy");
        } else if (roll < 0.89) {
          ada.crash();
          walk = walkBeside(ada);
          before = 0;
          steps.push("reload");
        } else {
          await clock.advance(WAITS[Math.floor(random() * WAITS.length)] ?? SLICE_MS);
          steps.push("wait");
        }
        const { wrong, compared: count } = walk();
        compared += count - before;
        before = count;
        if (wrong.length > 0) {
          failures.push(`seed ${String(seed)} after ${steps.join(", ")}: ${wrong.slice(0, 2).join("; ")}`);
          break;
        }
      }
    }
    assert.deepEqual(failures, []);
    assert.ok(compared > 10_000, `only ${String(compared)} strokes were compared`);
  });
});

describe("painting that arrives after newer painting of somebody else", () => {
  const TARGETS = [`${PART}/${LAYER}`];

  test("what somebody painted beneath a stroke still on its way was not seen, so the next stroke there leaves it as well", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    server.busy = 1;
    ada.paint([[0, 0, 1]]);
    await clock.advance(SLICE_MS);
    bea.paint([[0, 0, 9]]);
    await clock.advance(SLICE_MS);
    assert.equal(ada.shown(0, 0), 1, "Ada sees her own");
    ada.paint([[0, 0, 2]]);
    await loseAnswer(ada);
    ada.drop();
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 9);
    assert.deepEqual([...ada.offered()], [["0,0", 2]], "only her latest is offered");
    assertConverged(server, people, [[0, 0]]);
  });

  test("erasing and filling are painting: what somebody erased stays empty, and a late erasure is offered", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[0, 0, 1], [1, 0, 1], [2, 0, 1]]);
    await rest(clock);
    ada.drop();
    ada.model?.fill(PART, LAYER, { x: 0, y: 0, width: 4, height: 1 }, 5, "Filled");
    ada.model?.fill(PART, LAYER, { x: 2, y: 0, width: 1, height: 1 }, 0, "Erased");
    bea.model?.fill(PART, LAYER, { x: 0, y: 0, width: 1, height: 1 }, 0, "Erased");
    bea.paint([[2, 0, 8]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.deepEqual([0, 1, 2, 3].map((x) => server.cells.get(`${String(x)},0`)), [0, 5, 8, 5]);
    assert.deepEqual([...ada.offered()].sort(), [["0,0", 5], ["2,0", 0]]);
    assert.ok(ada.putOnTop());
    await rest(clock);
    assert.deepEqual([0, 1, 2, 3].map((x) => server.cells.get(`${String(x)},0`)), [5, 5, 0, 5]);
    assertConverged(server, people, [[0, 0], [1, 0], [2, 0], [3, 0]]);
  });

  test("an answer that is lost is heard again after a reload, and nothing is stored or offered twice", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint([[0, 0, 1], [1, 0, 1]]);
    bea.paint([[0, 0, 9]]);
    await clock.advance(MINUTE);
    ada.hears = 0;
    ada.restore();
    await rest(clock);
    assert.deepEqual([server.cells.get("0,0"), server.cells.get("1,0"), ada.offered().size], [9, 1, 0], "stored, but not answered");
    bea.paint([[1, 0, 9]]);
    await clock.advance(SLICE_MS);
    ada.hears = undefined;
    ada.crash();
    await rest(clock);
    assert.deepEqual([...ada.offered()], [["0,0", 1]], "what the first answer left; the cell painted over since was stored once");
    assert.deepEqual([server.cells.get("0,0"), server.cells.get("1,0"), ada.storage.outbox()], [9, 9, 0]);
    assert.equal(server.applied.filter(({ by }) => by === "ada").length, 1);
  });

  test("several outages in a row, a reload and another person in the same browser: the offer waits for its painter", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    for (const x of [0, 1, 2]) {
      ada.drop();
      ada.paint([[x, 0, 1]]);
      bea.paint([[x, 0, 9]]);
      await clock.advance(MINUTE);
      ada.restore();
      await rest(clock);
    }
    ada.crash();
    await rest(clock);
    assert.deepEqual(ada.model?.covered().map(({ cells, region }) => [cells, region.width]), [[3, 3]], "told again after the reload, all outages together");
    const cem = new Client("cem", server, clock, true);
    ada.storage.entries.forEach((value, key) => cem.storage.entries.set(key, value));
    cem.crash();
    await rest(clock);
    assert.deepEqual([cem.model?.covered(), cem.putOnTop()], [[], false], "the next person at the browser sees and sends nothing of it");
    assert.ok(ada.putOnTop());
    await rest(clock);
    assert.deepEqual([0, 1, 2].map((x) => server.cells.get(`${String(x)},0`)), [1, 1, 1]);
  });

  test("keeping the newer painting ends the offer for good", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint([[0, 0, 1]]);
    bea.paint([[0, 0, 9]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    ada.model?.dropCovered(TARGETS);
    assert.equal(ada.model?.canUndo, false, "nothing of the stroke is left to take back");
    ada.crash();
    await rest(clock);
    assert.deepEqual([ada.model?.covered(), server.cells.get("0,0")], [[], 9]);
  });

  test("a stroke refused online because a lock was set while it was drawn is kept through a reload and lands once unlocked", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    const receive = server.receive.bind(server);
    const locked = (connection: Connection, frame: Record<string, unknown>): void =>
      frame.t === "op" ? connection.events.message(JSON.stringify({ t: "nack", doc: "d1", id: frame.id, reason: "locked" })) : receive(connection, frame);
    server.receive = locked;
    ada.paint([[0, 0, 7], [1, 0, 7]]);
    await rest(clock);
    assert.deepEqual([ada.shown(0, 0), server.cells.get("0,0") ?? 0], [0, 0], "nothing is shown as if it were stored");
    assert.equal(ada.model?.covered()[0]?.cells, 2, "both cells are offered");
    assert.deepEqual([...ada.offered()], [["0,0", 7], ["1,0", 7]], "and kept in the browser's storage");
    ada.crash();
    await rest(clock);
    assert.equal(ada.model?.covered()[0]?.cells, 2, "the reload still offers them");
    // A second attempt while the layer is still locked keeps the offer.
    assert.ok(ada.putOnTop());
    await rest(clock);
    assert.equal(ada.model?.covered()[0]?.cells, 2);
    server.receive = receive;
    assert.ok(ada.putOnTop());
    await rest(clock);
    assert.deepEqual([server.cells.get("0,0"), server.cells.get("1,0"), ada.model?.covered()], [7, 7, []]);
  });

  test("a refusal of the click keeps the offer", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint([[0, 0, 1]]);
    bea.paint([[0, 0, 9]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    const receive = server.receive.bind(server);
    server.receive = (connection, frame) => frame.t === "op" ? connection.events.message(JSON.stringify({ t: "nack", doc: "d1", id: frame.id, reason: "locked" })) : receive(connection, frame);
    assert.ok(ada.putOnTop());
    assert.deepEqual(ada.model?.covered(), [], "not offered while on its way");
    await rest(clock);
    assert.equal(ada.model?.covered()[0]?.cells, 1);
    assert.deepEqual([ada.shown(0, 0), server.cells.get("0,0")], [9, 9]);
  });

  for (const reason of ["read-only", "not-found", "unknown-layer"]) {
    test(`strokes that arrive to be refused as ${reason} are reported with every cell, and an offer made before stays${reason === "unknown-layer" ? "" : ", with them beside it until the person may paint again"}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.drop();
      ada.paint([[0, 0, 1]]);
      bea.paint([[0, 0, 9]]);
      await clock.advance(MINUTE);
      ada.restore();
      await rest(clock);
      const told: number[][] = [];
      ada.model?.onRefused((_target, refused, what) => {
        assert.equal(refused, reason);
        told.push(...what.cells.map((cell) => [...cell]));
      });
      ada.drop();
      ada.paint([[1, 0, 2], [2, 0, 2]]);
      ada.paint([[3, 0, 3]]);
      const receive = server.receive.bind(server);
      server.receive = (connection, frame) => frame.t === "op" ? connection.events.message(JSON.stringify({ t: "nack", doc: "d1", id: frame.id, reason })) : receive(connection, frame);
      await clock.advance(MINUTE);
      ada.restore();
      await rest(clock);
      assert.deepEqual(told.map(([x]) => x).sort(), [1, 2, 3]);
      assert.deepEqual([1, 2, 3].map((x) => ada.shown(x, 0)), [0, 0, 0], "nothing is shown as if it were stored");
      if (reason === "unknown-layer") {
        assert.equal(ada.model?.covered()[0]?.cells, 1, "a layer gone is asked about elsewhere");
        return;
      }
      assert.equal(ada.model?.covered()[0]?.cells, 4, "the refused strokes are kept as well");
      ada.crash();
      await rest(clock);
      assert.equal(ada.model?.covered()[0]?.cells, 4, "also after a reload");
      server.receive = receive;
      assert.ok(ada.putOnTop());
      await rest(clock);
      assert.deepEqual([0, 1, 2, 3].map((x) => server.cells.get(`${String(x)},0`)), [1, 2, 2, 3], "the rights are back");
      assert.deepEqual(ada.model?.covered(), []);
    });
  }

  test("two tabs of one person share the offer", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint([[0, 0, 1]]);
    bea.paint([[0, 0, 9]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    const tab = new Client("ada", server, clock, true, ada.storage);
    await rest(clock);
    assert.equal(tab.model?.covered()[0]?.cells, 1, "the other tab offers it as well");
    assert.ok(tab.putOnTop());
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 1);
    const writes = server.applied.length;
    assert.equal(ada.putOnTop(), false, "the first tab finds it decided");
    await rest(clock);
    assert.equal(server.applied.length, writes);
  });

  test("painting kept to decide takes the room of its own entry in a full storage, and is there after a reload", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    ada.paint([[0, 0, 1], [1, 0, 1]]);
    await clock.advance(SLICE_MS);
    const full = ada.storage.size();
    ada.storage.room = () => full;
    bea.paint([[0, 0, 9]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    ada.crash();
    await rest(clock);
    assert.deepEqual([[...ada.offered()], server.cells.get("0,0"), ada.storage.outbox()], [[["0,0", 1]], 9, 0]);
    assert.deepEqual(ada.toasts, [], "nothing is at risk, so nothing is said");
  });

  test("a storage that takes nothing: the person is told in words that fit, also after they were told offline, and leaving the map loses nothing", async () => {
    const { clock, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.storage.room = () => -1;
    ada.drop();
    ada.paint([[0, 0, 1]]);
    await clock.advance(SLICE_MS);
    assert.deepEqual(ada.toasts, ["outboxFull"]);
    bea.paint([[0, 0, 9]]);
    await clock.advance(MINUTE);
    const asks = (): boolean => {
      const leaving = new Event("beforeunload", { cancelable: true });
      window.dispatchEvent(leaving);
      return leaving.defaultPrevented;
    };
    const window = new EventTarget();
    const before = [globalThis.addEventListener, globalThis.removeEventListener] as const;
    Object.assign(globalThis, { addEventListener: window.addEventListener.bind(window), removeEventListener: window.removeEventListener.bind(window) });
    try {
      assert.equal(asks(), false);
      ada.restore();
      await rest(clock);
      assert.deepEqual(ada.toasts, ["outboxFull", "coveredNotKept"]);
      assert.ok(asks(), "the browser asks before the page goes");
      ada.leave();
      assert.ok(asks(), "also after the map was left");
      ada.openMap();
      await rest(clock);
      assert.equal(ada.model?.covered()[0]?.cells, 1, "the map opened again has it");
      ada.model?.dropCovered(TARGETS);
      assert.equal(asks(), false, "nothing is at risk once decided");
    } finally {
      Object.assign(globalThis, { addEventListener: before[0], removeEventListener: before[1] });
    }
  });

  test("a stroke over a chunk border is not asked about what its painter saw on one side", async () => {
    const { clock, server } = await world([]);
    const [ada, bea] = ["ada", "bea"].map((name) => new Client(name, server, clock, true, new MemoryStorage(), { columns: 2 * GRID_CHUNK_SIZE })) as [Client, Client];
    await rest(clock);
    bea.paint([[GRID_CHUNK_SIZE, 0, 9]]);
    await rest(clock);
    assert.equal(ada.shown(GRID_CHUNK_SIZE, 0), 9);
    ada.drop();
    ada.paint([[GRID_CHUNK_SIZE - 1, 0, 1], [GRID_CHUNK_SIZE, 0, 1]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.deepEqual([server.cells.get(`${String(GRID_CHUNK_SIZE)},0`), ada.offered().size], [1, 0]);
  });

  test("what a failed read left out was not seen, also after somebody painted elsewhere in the chunk", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.drop();
    bea.paint([[0, 0, 9]]);
    await clock.advance(SLICE_MS);
    server.restart();
    ada.failsReads = true;
    ada.restore();
    await rest(clock);
    bea.paint([[1, 0, 9]]);
    await clock.advance(SLICE_MS);
    assert.deepEqual([ada.shown(0, 0), ada.shown(1, 0)], [0, 9]);
    ada.drop();
    ada.paint([[0, 0, 1]]);
    ada.failsReads = false;
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.deepEqual([server.cells.get("0,0"), [...ada.offered()]], [9, [["0,0", 1]]]);
  });

  test("two tabs that keep painting at the same time, one without room, keep both", async () => {
    const storage = new MemoryStorage();
    const key = `${COVERED_KEY_PREFIX}:ada:d1`;
    const target = `${PART}/${LAYER}`;
    const [first, second] = [0, 1].map(() => new CoveredCells(() => storage as unknown as Storage, key)) as [CoveredCells, CoveredCells];
    storage.room = () => -1;
    assert.equal(first.hold(target, [[0, 0, 1]], 100), false);
    storage.room = null;
    assert.ok(second.hold(target, [[1, 0, 2]], 200));
    assert.ok(first.hold(target, [[2, 0, 3]], 300));
    await Promise.resolve();
    const read = new CoveredCells(() => storage as unknown as Storage, key);
    assert.deepEqual([...read.of(target).keys()].sort(), ["0,0", "1,0", "2,0"]);
    assert.equal(first.drop(target, ["1,0"]).length, 1);
    assert.equal(second.refresh(), true);
    assert.deepEqual([...second.of(target).keys()].sort(), ["0,0", "2,0"]);
    assert.ok(second.hold(target, [[2, 0, 4]], 250));
    assert.deepEqual([second.of(target).get("2,0")?.cell, second.drop(target, ["2,0"], 250)], [[2, 0, 3], []], "what was painted later in the other tab stays");
  });

  test("painting without anybody else's, and painting online, is offered nothing", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[0, 0, 1]]);
    bea.paint([[0, 0, 9]]);
    ada.paint([[0, 0, 2]]);
    await rest(clock);
    ada.drop();
    ada.paint([[0, 0, 3]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.deepEqual([server.cells.get("0,0"), ada.offered().size, bea.offered().size], [3, 0, 0]);
  });

  test("20,000 cells that arrive late are told apart without a pause", { timeout: patience(120_000) }, async () => {
    const { clock, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    const side = GRID_CHUNK_SIZE;
    ada.drop();
    for (let stroke = 0; stroke < 1_000; stroke++) {
      ada.paint(Array.from({ length: 20 }, (_, at) => [(stroke * 20 + at) % side, Math.floor((stroke * 20 + at) / side), 1 + (stroke % 7)] as const));
      await clock.advance(SLICE_MS);
    }
    bea.model?.fill(PART, LAYER, { x: 0, y: 0, width: side, height: side }, 9, "Filled");
    await clock.advance(MINUTE);
    const begun = performance.now();
    ada.restore();
    await rest(clock);
    const took = performance.now() - begun;
    const left = ada.offered().size;
    console.log(`late arrival of 20,000 cells in 1,000 strokes over one chunk: ${took.toFixed(0)} ms, ${String(left)} cells offered`);
    assert.equal(left, side * side);
    assert.equal(ada.storage.outbox(), 0);
    assert.ok(took < patience(20_000), `took ${took.toFixed(0)} ms`);
  });
});

describe("three people painting through drops, reconnects, reloads and long waits, seeded", () => {
  test("nothing painted is dropped, no older write lands after a newer one, and everyone converges", { timeout: patience(120_000) }, async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 200, 50)) {
      if (failures.length >= 3) {
        break;
      }
      const steps = draw(seed, 30);
      const broken = await play(seed, steps);
      if (broken.length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await play(seed, candidate)).length > 0, 200);
        failures.push(...broken, `seed ${String(seed)}, minimal steps: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });

  test("late painting by two people leaves what is newer and offers the rest, and one click and one undo are exact", { timeout: patience(300_000) }, async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 2_000, 300)) {
      if (failures.length >= 3) {
        break;
      }
      const steps = drawLate(seed, 30);
      const broken = await play(seed, steps);
      if (broken.length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await play(seed, candidate)).length > 0, 200);
        failures.push(...broken, `seed ${String(seed)}, minimal steps: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });

  test("two tabs beside a chunk border, storages that take nothing and reads that fail: nothing is overwritten, lost or asked without need", { timeout: patience(300_000) }, async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 3_000, 400)) {
      if (failures.length >= 6) {
        break;
      }
      const steps = drawStorm(seed, 25);
      const broken = await playStorm(seed, steps);
      if (broken.length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await playStorm(seed, candidate)).length > 0, 200);
        failures.push(...broken, `seed ${String(seed)}, minimal steps: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });

  test("the same while the server is busy at times and its answers are lost", { timeout: patience(120_000) }, async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 400, 100)) {
      if (failures.length >= 3) {
        break;
      }
      const steps = draw(seed, 30, true);
      const broken = await play(seed, steps);
      if (broken.length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await play(seed, candidate)).length > 0, 200);
        failures.push(...broken, `seed ${String(seed)}, minimal steps: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });
});

describe("what a busy server refused, its answers lost", () => {
  const ways: Readonly<Record<string, (ada: Client, clock: Clock, server: Server) => Promise<void>>> = {
    "after a reload": async (ada) => {
      ada.drop();
      ada.restore();
      ada.crash();
      await Promise.resolve();
    },
    "after a reconnect": async (ada, clock) => {
      ada.drop();
      await clock.advance(2_000);
      ada.restore();
    },
    "after a restart of the server": async (ada, clock, server) => {
      ada.drop(true);
      server.restart(true);
      await clock.advance(MINUTE);
      ada.restore();
    },
  };
  for (const [way, back] of Object.entries(ways)) {
    test(`stays beneath what was painted over it, ${way}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada] = people as [Client, Client];
      server.busy = 1;
      ada.paint([[0, 0, 1], [1, 0, 1]]);
      ada.paint([[0, 0, 2]]);
      await loseAnswer(ada);
      await back(ada, clock, server);
      await rest(clock);
      assert.deepEqual(stored(server), [2, 1, 0]);
      assert.equal(ada.storage.outbox(), 0);
      assertConverged(server, people, UNDONE);
      assertNothingTakenBack(ada);
    });

    test(`stays beneath an area filled or cleared over it, and the other way round, ${way}`, async () => {
      for (const order of ["fill", "clear", "paint"] as const) {
        const { clock, server, people } = await world(["ada", "bea"]);
        const [ada] = people as [Client, Client];
        server.busy = 1;
        const region = { x: 0, y: 0, width: 2, height: 1 };
        if (order === "paint") {
          ada.model?.fill(PART, LAYER, region, 6, "Filled");
        }
        ada.paint([[0, 0, 1], [2, 0, 1]]);
        if (order !== "paint") {
          ada.model?.fill(PART, LAYER, region, order === "fill" ? 6 : 0, "Filled");
        }
        await loseAnswer(ada);
        await back(ada, clock, server);
        await rest(clock);
        assert.deepEqual(stored(server), order === "fill" ? [6, 6, 1] : order === "clear" ? [0, 0, 1] : [1, 6, 1], order);
        assertConverged(server, people, UNDONE);
      }
    });

    test(`an earlier name stays beneath a later one, ${way}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada] = people as [Client, Client];
      server.busy = 1;
      ada.rename("first");
      ada.rename("second");
      await loseAnswer(ada);
      await back(ada, clock, server);
      await rest(clock);
      assert.equal(server.piano?.name, "second");
      assert.deepEqual(ada.model?.conflicts(), []);
    });

    for (const seconds of [15, 30]) {
      test(`${String(seconds)} seconds of brush work offline end as painted when the line goes again while they are sent, ${way}`, { timeout: patience(120_000) }, async () => {
        for (const seed of seedRange(1, 20, 4)) {
          const { clock, server, people } = await world(["ada"]);
          const [ada] = people as [Client];
          const random = mulberry32(seed);
          server.budget = { left: 120, at: clock.now() };
          const painted = new Map<string, number>();
          ada.drop();
          const [centerX, centerY] = [32, 32];
          for (let at = 0; at * SLICE_MS < seconds * 1_000; at++) {
            // The brush goes back and forth over the same ground, with a new tile every second or so.
            const [x, y] = [Math.round(centerX + 24 * Math.sin(at / 7)), Math.round(centerY + 24 * Math.sin(at / 11))];
            const value = 1 + Math.floor((at * SLICE_MS) / 1_000);
            const cells = Array.from({ length: 81 }, (_, cell) => [x - 4 + (cell % 9), y - 4 + Math.floor(cell / 9), value] as const).filter(() => random() < 0.9);
            ada.paint(cells);
            cells.forEach(([cellX, cellY]) => painted.set(`${String(cellX)},${String(cellY)}`, value));
            await clock.advance(SLICE_MS);
          }
          // The line goes three times while the painting is on its way, each time with all but the first answers.
          ada.hears = Math.floor(random() * 160);
          ada.restore();
          for (let loss = 0; loss < 3; loss++) {
            for (let wait = 0; wait < 1_200 && ada.connection?.subscribed !== true; wait++) {
              await clock.advance(50);
            }
            await clock.advance(Math.floor(random() * 3_000));
            ada.paint([[0, 0, 90 + loss], [1, 0, 90 + loss]]);
            painted.set("0,0", 90 + loss).set("1,0", 90 + loss);
            await clock.advance(SLICE_MS);
            ada.hears = loss < 2 ? Math.floor(random() * 160) : undefined;
            await back(ada, clock, server);
          }
          await rest(clock);
          await rest(clock);
          const wrong = [...painted].filter(([cell, value]) => server.cells.get(cell) !== value);
          assert.deepEqual(wrong.slice(0, 5), [], `seed ${String(seed)}: ${String(wrong.length)} of ${String(painted.size)} cells are wrong`);
          assert.equal(server.flooded, 0, "never more frames than the server takes");
          assert.equal(ada.storage.outbox(), 0);
        }
      });
    }
  }

  test("a name of the person's own that landed before a restart does not show again over a colleague's newer one", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.rename("ada");
    await loseAnswer(ada);
    ada.drop(true);
    await clock.advance(2_000);
    bea.rename("bea");
    await clock.advance(2_000);
    server.restart(true);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.piano?.name, "bea");
    assert.equal(ada.model?.objectsOf(PINS, MARKERS).get(PIANO)?.name, "bea", "Ada sees what the server holds");
  });

  for (const restarted of [false, true]) {
    test(`a repeated name shows the colleague's newer one, and its undo leaves that alone, ${restarted ? "after a restart" : "while the stream stands"}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.rename("ada");
      await loseAnswer(ada);
      ada.drop(true);
      await clock.advance(2_000);
      bea.rename("bea");
      await clock.advance(2_000);
      if (restarted) {
        server.restart(true);
        await clock.advance(MINUTE);
      }
      ada.restore();
      await rest(clock);
      assert.equal(ada.model?.objectsOf(PINS, MARKERS).get(PIANO)?.name, "bea", "Ada sees Bea's name");
      ada.undo();
      await rest(clock);
      assert.equal(server.piano?.name, "bea", "Ada's undo leaves Bea's name");
    });
  }

  test("a stroke whose answer the stream dropped is taken back to what it had found, and a colleague's newer tile stays", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    bea.paint([[0, 0, 3], [1, 0, 3]]);
    await rest(clock);
    server.forgetsEchoes = true;
    ada.paint([[0, 0, 5], [1, 0, 5]]);
    await loseAnswer(ada);
    ada.drop(true);
    bea.paint([[1, 0, 9]]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assertConverged(server, people, [[0, 0], [1, 0]]);
    assert.equal(server.cells.get("1,0"), 9);
    assert.ok(ada.undo());
    await rest(clock);
    assert.equal(server.cells.get("0,0"), 3, "the value the stroke had painted over is back");
    assert.equal(server.cells.get("1,0"), 9, "Bea's tile stays");
    assertConverged(server, people, [[0, 0], [1, 0]]);
  });

  test("a repeated edit of an object deleted meanwhile does not bring it back, and neither does its undo", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.rename("ada");
    await loseAnswer(ada);
    ada.drop(true);
    await clock.advance(2_000);
    server.piano = null;
    server.restart(true);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(ada.model?.objectsOf(PINS, MARKERS).get(PIANO), undefined, "the pin is gone for Ada");
    ada.undo();
    await rest(clock);
    assert.equal(server.piano, null);
    assert.equal(ada.model?.objectsOf(PINS, MARKERS).get(PIANO), undefined, "and stays gone");
  });
});

describe("the undo of two strokes whose value a colleague's write put in the cell", () => {
  for (const [how, silent] of [["the line died unnoticed", true], ["the line dropped with the strokes on their way", false]] as const) {
    test(`no restart: the tile Bea's undo gave back stays, ${how}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      const [grass, water, stone] = [1, 3, 2];
      bea.paint([[0, 0, grass]]);
      await rest(clock);
      bea.paint([[0, 0, water]]);
      await rest(clock);
      if (silent) {
        ada.drop(true);
      }
      ada.paint([[0, 0, stone]]);
      if (silent) {
        await clock.advance(2_000);
      }
      ada.paint([[0, 0, grass]]);
      ada.drop(silent);
      await clock.advance(SLICE_MS);
      assert.equal(server.cells.get("0,0"), water, "nothing of Ada's arrived");
      assert.ok(bea.undo());
      await clock.advance(3 * MINUTE);
      assert.equal(server.cells.get("0,0"), grass, "Bea took her water back");
      ada.restore();
      await rest(clock);
      await rest(clock);
      ada.undo();
      await rest(clock);
      ada.undo();
      await rest(clock);
      assert.equal(server.cells.get("0,0"), grass, "Ada's undos do not bring back the water");
      assertConverged(server, people, [[0, 0]]);
    });
  }

  test("after a restart: two strokes painted and undone do not empty the equal tile Bea painted", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.paint([[1, 0, 2]]);
    assert.ok(ada.undo());
    ada.paint([[1, 0, 1]]);
    assert.ok(ada.undo());
    ada.drop();
    bea.paint([[1, 0, 1]]);
    await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
    server.restart();
    await rest(clock);
    ada.restore();
    await rest(clock);
    await rest(clock);
    assert.equal(server.cells.get("1,0"), 1, "Bea's cell stays");
    assertConverged(server, people, [[1, 0]]);
  });
});

describe("an operation whose answer was lost lands once", () => {
  /** How the person comes back, by name. */
  const ways: Readonly<Record<string, (ada: Client, clock: Clock, server: Server) => Promise<void>>> = {
    "after three minutes offline": async (ada, clock) => {
      await clock.advance(3 * MINUTE);
      ada.restore();
      await rest(clock);
    },
    "after eleven minutes, which end the stream": async (ada, clock) => {
      await clock.advance(11 * MINUTE);
      ada.restore();
      await rest(clock);
    },
    "from a new page": async (ada, clock) => {
      ada.restore();
      ada.crash();
      await rest(clock);
    },
    "from another tab that takes the closed one's outbox over": async (ada, clock) => {
      ada.crash(false);
      await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
      ada.restore();
      ada.openPage();
      await rest(clock);
    },
    "after a restart of the server": async (ada, clock, server) => {
      server.restart();
      await rest(clock);
      ada.restore();
      await rest(clock);
    },
    "from a new page after a restart": async (ada, clock, server) => {
      server.restart();
      await rest(clock);
      ada.restore();
      ada.crash();
      await rest(clock);
    },
  };
  for (const [way, back] of Object.entries(ways)) {
    for (const value of [9, 7]) {
      test(`a stroke stays below what Bea painted over it, ${value === 7 ? "the same value" : "another value"}, ${way}`, async () => {
        const { clock, server, people } = await world(["ada", "bea"]);
        const [ada, bea] = people as [Client, Client];
        ada.paint([[0, 0, 7], [1, 0, 7]]);
        await loseAnswer(ada);
        ada.drop();
        bea.paint([[0, 0, value]]);
        await rest(clock);
        await back(ada, clock, server);
        await rest(clock);
        assert.deepEqual(stored(server), [value, 7, 0], "Bea's later stroke stays");
        assert.equal(server.applied.filter(({ by }) => by === "ada").length, 2, "Ada's stroke landed once");
        assert.equal(ada.storage.outbox(), 0);
        assertConverged(server, people, UNDONE);
        assertNothingTakenBack(ada);
      });
    }

    test(`an undo and a redo take effect once, ${way}`, async () => {
      for (const redo of [false, true]) {
        const { clock, server, people } = await world(["ada", "bea"]);
        const [ada, bea] = people as [Client, Client];
        ada.paint([[0, 0, 7], [1, 0, 7]]);
        await rest(clock);
        assert.ok(ada.undo());
        if (redo) {
          await rest(clock);
          assert.ok(ada.redo());
        }
        await loseAnswer(ada);
        ada.drop();
        // Bea paints what the operation expects in the cell, so a second landing would take it.
        bea.paint([[0, 0, redo ? 4 : 7]]);
        await rest(clock);
        if (redo) {
          assert.ok(bea.undo());
          await rest(clock);
          bea.paint([[0, 0, 5]]);
          await rest(clock);
        }
        await back(ada, clock, server);
        await rest(clock);
        assert.deepEqual(stored(server), [redo ? 5 : 7, redo ? 7 : 0, 0]);
        assert.equal(ada.storage.outbox(), 0);
        assertConverged(server, people, UNDONE);
      }
    });
  }

  test("strokes an older version stored without an id are still sent, once", async () => {
    const { clock, server, people } = await world(["ada"]);
    const [ada] = people as [Client];
    ada.drop();
    ada.paint([[0, 0, 7], [1, 0, 7]]);
    await clock.advance(SLICE_MS);
    ada.crash(false);
    let without = 0;
    for (const [key, text] of [...ada.storage.entries]) {
      if (key.startsWith(OUTBOX_KEY_PREFIX)) {
        const { id, ...entry } = JSON.parse(text) as Record<string, unknown>;
        ada.storage.setItem(key, JSON.stringify(entry));
        without += id === undefined ? 0 : 1;
      }
    }
    assert.ok(without > 0, "the storage holds strokes without ids");
    await clock.advance(OUTBOX_LEASE_MS + SLICE_MS);
    ada.restore();
    ada.openPage();
    await rest(clock);
    assert.deepEqual(stored(server), [7, 7, 0]);
    assert.equal(server.applied.length, 2);
    assert.equal(ada.storage.outbox(), 0);
  });
});

/**
 * Edits objects, as the inspector does.
 *
 * @param client - who edits
 * @param edits - per object its action and value
 * @returns how many edits were sent
 */
function editPins(client: Client, edits: readonly { readonly id: string; readonly action: "create" | "update" | "delete" | "move"; readonly value?: Record<string, string | number | null> }[]): number {
  return client.model?.editObjects(edits.map((edit) => ({ part: PINS, layer: MARKERS, ...edit })), "edited") ?? 0;
}

/** The ways a person goes away from the map and comes back to it. */
const LEAVING: Readonly<Record<string, (ada: Client) => void>> = {
  "the map was left and opened again": (ada) => {
    ada.leave();
    ada.openMap();
  },
  "the page was reloaded": (ada) => ada.crash(),
};

/** The ways of {@link LEAVING}, and staying on the map. */
const LEAVING_OR_NOT: typeof LEAVING = { ...LEAVING, "with the map open": () => undefined };

describe("an undo of objects outlives the page", () => {
  for (const [way, leave] of Object.entries(LEAVING)) {
    test(`made while the line was down, ${way}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada] = people as [Client, Client];
      ada.rename("ada");
      await rest(clock);
      ada.drop();
      assert.ok(ada.undo());
      leave(ada);
      await clock.advance(MINUTE);
      ada.restore();
      await rest(clock);
      assert.equal(server.piano?.name, "piano", "the name is taken back");
      assert.deepEqual(ada.model?.conflicts(), []);
      assert.equal(ada.storage.outbox(), 0);
    });

    test(`answered busy after the person went, ${way}`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      ada.rename("ada");
      await rest(clock);
      server.busy = 3;
      assert.ok(ada.undo());
      ada.leave();
      await rest(clock);
      server.busy = 0;
      assert.equal(server.piano?.name, "ada", "the busy server took nothing");
      leave(ada);
      await rest(clock);
      assert.equal(server.piano?.name, "piano");
    });

    test(`of more objects than go out when a map is left, deleted, created and edited, ${way}`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      const ids = Array.from({ length: 330 }, (_, at) => `pin-${String(at)}`);
      const pin = (at: number): Record<string, string | number> => ({ name: `n${String(at)}`, x: at % 60, y: Math.floor(at / 60) });
      ids.slice(0, 220).forEach((id, at) => server.objects.set(id, pin(at)));
      ada.crash();
      await rest(clock);
      assert.equal(editPins(ada, ids.map((id, at) => (at < 110 ? { id, action: "update", value: { name: "changed" } } : at < 220 ? { id, action: "delete" } : { id, action: "create", value: pin(at) }))), 330);
      await rest(clock);
      assert.equal(server.objects.get("pin-0")?.name, "changed");
      assert.ok(!server.objects.has("pin-110") && server.objects.has("pin-329"));
      assert.ok(ada.undo());
      leave(ada);
      await rest(clock);
      assert.deepEqual(ids.filter((id, at) => JSON.stringify(server.objects.get(id)) !== JSON.stringify(at < 220 ? pin(at) : undefined)), [], "every object is as it was before");
      assert.deepEqual(ada.model?.conflicts(), []);
    });

    test(`is offered over what a colleague changed meanwhile, ${way}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.rename("ada");
      await rest(clock);
      ada.drop();
      assert.ok(ada.undo());
      leave(ada);
      bea.rename("bea");
      await clock.advance(MINUTE);
      ada.restore();
      await rest(clock);
      assert.equal(server.piano?.name, "bea", "nothing goes over Bea's name");
      assert.deepEqual(ada.model?.conflicts().map(({ kind, mine, theirs }) => [kind, mine, theirs]), [["edited", "piano", "bea"]]);
    });

    test(`of a deletion is offered where a colleague created the object again, and of a creation where one changed it, ${way}`, async () => {
      const { clock, server, people } = await world(["ada"]);
      const [ada] = people as [Client];
      editPins(ada, [{ id: PIANO, action: "delete" }, { id: "new", action: "create", value: { name: "new", x: 3, y: 3 } }]);
      await rest(clock);
      ada.drop();
      assert.ok(ada.undo());
      leave(ada);
      server.piano = { name: "bea", x: 10, y: 10 };
      server.objects.set("new", { name: "bea too", x: 3, y: 3 });
      ada.restore();
      await rest(clock);
      assert.equal(server.piano?.name, "bea");
      assert.equal(server.objects.get("new")?.name, "bea too");
      assert.deepEqual(ada.model?.conflicts().map(({ object, kind, mine }) => [object, kind, mine]).sort(), [["new", "removed", undefined], [PIANO, "edited", "piano"]].sort());
    });

    test(`is not made a second time over a colleague who brought the value back, ${way}`, async () => {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      ada.rename("ada");
      await rest(clock);
      assert.ok(ada.undo());
      await loseAnswer(ada);
      ada.drop(true);
      ada.leave();
      await rest(clock);
      assert.equal(server.piano?.name, "piano", "the undo landed unheard");
      bea.rename("ada");
      await rest(clock);
      ada.restore();
      ada.openMap();
      leave(ada);
      await rest(clock);
      assert.equal(server.piano?.name, "ada", "Bea's decision stands");
      assert.deepEqual(ada.model?.conflicts(), []);
    });

    for (const landed of [false, true]) {
      test(`of an edit on its way itself that ${landed ? "landed unheard" : "did not land"}, ${way}`, async () => {
        const { clock, server, people } = await world(["ada"]);
        const [ada] = people as [Client];
        ada.rename("ada");
        if (landed) {
          await loseAnswer(ada);
        }
        ada.drop(true);
        assert.ok(ada.undo());
        leave(ada);
        assert.equal(server.piano?.name, landed ? "ada" : "piano");
        ada.restore();
        await rest(clock);
        assert.equal(server.piano?.name, "piano");
        assert.deepEqual(ada.model?.conflicts(), []);
      });

      test(`and redone, with an edit after it, of an edit that ${landed ? "landed unheard" : "did not land"}, ${way}`, async () => {
        const { clock, server, people } = await world(["ada"]);
        const [ada] = people as [Client];
        ada.rename("ada");
        if (landed) {
          await loseAnswer(ada);
        }
        ada.drop(true);
        assert.ok(ada.undo());
        assert.ok(ada.redo());
        editPins(ada, [{ id: PIANO, action: "update", value: { size: 3 } }]);
        leave(ada);
        ada.restore();
        await rest(clock);
        assert.deepEqual(server.piano, { name: "ada", x: 10, y: 10, size: 3 });
        assert.deepEqual(ada.model?.conflicts(), []);
      });
    }
  }

  for (const [way, leave] of Object.entries(LEAVING_OR_NOT)) {
    // Each run starts from color blue and size 5, set by the person, with the line down; Bea makes the color green.
    const cases: Readonly<Record<string, readonly [act: (ada: Client) => void, stored: Record<string, unknown>]>> = {
      "a redo": [(ada) => ada.redo(), { color: "green", size: 5 }],
      "another edit": [(ada) => editPins(ada, [{ id: PIANO, action: "update", value: { size: 7 } }]), { color: "green", size: 7 }],
      "two more edits": [
        (ada) => {
          editPins(ada, [{ id: PIANO, action: "update", value: { size: 7, color: "pink" } }]);
          editPins(ada, [{ id: PIANO, action: "update", value: { size: 8 } }]);
        },
        { color: "green", size: 8 },
      ],
      "an edit and its undo": [
        (ada) => {
          editPins(ada, [{ id: PIANO, action: "update", value: { size: 7 } }]);
          ada.undo();
        },
        { color: "green", size: 1 },
      ],
    };
    for (const [name, [act, stored]] of Object.entries(cases)) {
      test(`of two fields does not win over ${name} after it where a colleague changed the other field, ${way}`, async () => {
        const { clock, server, people } = await world(["ada", "bea"]);
        const [ada, bea] = people as [Client, Client];
        server.piano = { name: "piano", x: 10, y: 10, color: "red", size: 1 };
        ada.crash();
        bea.crash();
        await rest(clock);
        editPins(ada, [{ id: PIANO, action: "update", value: { color: "blue", size: 5 } }]);
        await rest(clock);
        ada.drop();
        assert.ok(ada.undo());
        act(ada);
        leave(ada);
        editPins(bea, [{ id: PIANO, action: "update", value: { color: "green" } }]);
        await clock.advance(MINUTE);
        ada.restore();
        await rest(clock);
        await rest(clock);
        assert.deepEqual({ color: server.piano.color, size: server.piano.size }, stored);
      });
    }

    test(`of two fields, deleted or removed and added again after it, loses nothing, ${way}`, async () => {
      for (const again of [false, true]) {
        const { clock, server, people } = await world(["ada", "bea"]);
        const [ada, bea] = people as [Client, Client];
        server.piano = { name: "piano", x: 10, y: 10, color: "red", size: 1 };
        ada.crash();
        bea.crash();
        await rest(clock);
        editPins(ada, [{ id: PIANO, action: "update", value: { color: "blue", size: 5 } }]);
        await rest(clock);
        ada.drop();
        assert.ok(ada.undo());
        editPins(ada, [{ id: PIANO, action: "delete" }]);
        if (again) {
          assert.ok(ada.undo());
        }
        leave(ada);
        editPins(bea, [{ id: PIANO, action: "update", value: { color: "green" } }]);
        await clock.advance(MINUTE);
        ada.restore();
        await rest(clock);
        await rest(clock);
        assert.equal(server.piano?.color, "green", "Bea's color stands");
        assert.equal(server.piano.size, 1, "what nobody else touched is taken back");
        if (!again) {
          assert.ok(ada.model?.conflicts().some(({ kind }) => kind === "removed"), "the deletion is asked about");
        }
      }
    });
  }

  for (const [way, leave] of Object.entries(LEAVING_OR_NOT)) {
    test(`that adds a removed field back or removes an added one gives way to what came after it, ${way}`, async () => {
      for (const [from, to, then] of [[1, null, 7], [1, null, null], [undefined, 5, 7], [undefined, 5, null]] as const) {
        const { clock, server, people } = await world(["ada", "bea"]);
        const [ada, bea] = people as [Client, Client];
        server.piano = { name: "piano", x: 10, y: 10, color: "red", ...(from === undefined ? {} : { size: from }) };
        ada.crash();
        bea.crash();
        await rest(clock);
        ada.model?.editObjects([{ part: PINS, layer: MARKERS, id: PIANO, action: "update", value: { color: "blue", size: to } }], "edited");
        await rest(clock);
        assert.equal(server.piano.size, to ?? undefined);
        ada.drop();
        assert.ok(ada.undo());
        assert.equal(ada.model?.objectsOf(PINS, MARKERS).get(PIANO)?.size, from);
        if (then === null) {
          assert.ok(ada.redo());
        } else {
          editPins(ada, [{ id: PIANO, action: "update", value: { size: then } }]);
        }
        leave(ada);
        editPins(bea, [{ id: PIANO, action: "update", value: { color: "green" } }]);
        await clock.advance(MINUTE);
        ada.restore();
        await rest(clock);
        await rest(clock);
        assert.deepEqual([server.piano.color, server.piano.size], ["green", then ?? to ?? undefined]);
      }
    });
  }

  test("that took back only its own field is reported, and neither its redo nor the next undos touch the colleague's field", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    server.piano = { name: "piano", x: 10, y: 10, color: "red", size: 1 };
    ada.crash();
    bea.crash();
    await rest(clock);
    editPins(ada, [{ id: PIANO, action: "update", value: { color: "blue", size: 5 } }]);
    await rest(clock);
    ada.drop();
    assert.ok(ada.undo());
    const told: string[] = [];
    ada.model?.onRefused((_, reason) => told.push(reason));
    editPins(bea, [{ id: PIANO, action: "update", value: { color: "green" } }]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.deepEqual([server.piano.color, server.piano.size], ["green", 1]);
    assert.deepEqual([told, ada.model?.refused], [["conflict"], "conflict"], "the color could not be taken back");
    for (const size of [5, 1, 5, 1]) {
      assert.ok(size === 5 ? ada.redo() : ada.undo());
      await rest(clock);
      assert.deepEqual([server.piano.color, server.piano.size], ["green", size]);
    }
    assert.equal(told.length, 1);
  });

  test("leaves what a colleague changed in other fields before the person saw it, for fields set, added and removed and for a move", async () => {
    type Change = { readonly action: "update" | "move"; readonly value: Record<string, string | number | null> };
    const cases: readonly (readonly [mine: Change, theirs: Record<string, string | number | null>])[] = [
      [{ action: "update", value: { size: 5 } }, { color: "green" }],
      [{ action: "update", value: { size: null } }, { color: null }],
      [{ action: "update", value: { label: "new" } }, { color: "green", note: "hers" }],
      [{ action: "move", value: { x: 20, y: 30 } }, { color: "green", size: 9 }],
      [{ action: "update", value: { x: 20, size: 5 } }, { y: 40, color: "green" }],
    ];
    for (const [mine, theirs] of cases) {
      const { clock, server, people } = await world(["ada", "bea"]);
      const [ada, bea] = people as [Client, Client];
      server.piano = { name: "piano", x: 10, y: 10, color: "red", size: 1 };
      ada.crash();
      bea.crash();
      await rest(clock);
      const before = server.piano;
      const merged = (...parts: readonly Record<string, unknown>[]): Record<string, unknown> => Object.fromEntries(Object.entries(Object.assign({}, ...parts) as Record<string, unknown>).filter(([, value]) => value !== null));
      bea.model?.editObjects([{ part: PINS, layer: MARKERS, id: PIANO, action: "update", value: theirs }]);
      ada.model?.editObjects([{ part: PINS, layer: MARKERS, id: PIANO, ...mine }]);
      await rest(clock);
      const name = JSON.stringify([mine, theirs]);
      assert.deepEqual(server.piano, merged(before, theirs, mine.value), name);
      for (const round of [1, 2]) {
        assert.ok(ada.undo(), name);
        await rest(clock);
        assert.deepEqual(server.piano, merged(before, theirs), `${name} undo ${String(round)}`);
        assert.ok(ada.redo(), name);
        await rest(clock);
        assert.deepEqual(server.piano, merged(before, theirs, mine.value), `${name} redo ${String(round)}`);
      }
    }
  });

  test("refused after a later edit of the same field, as the server was busy, never offers its older, undone value", async () => {
    const before: readonly FieldStep[] = [["busy", "bea", 2, 7], ["edit", "bea", 1, 2], ["undo", "bea", 1, 7], ["edit", "ada", 2, 3]];
    assert.deepEqual(await playFields([...before, ["edit", "bea", 1, 7], ["leave", "ada", 0, 1], ["leave", "bea", 1, 4]]), []);
  });

  test("and every edit of two people on the fields of one object keeps the newest value or asks, also when both undo and lose the line, seeded", { timeout: patience(120_000) }, async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 1500, 150)) {
      if (failures.length >= 3) {
        break;
      }
      const steps = drawFields(seed);
      if ((await playFields(steps)).length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await playFields(candidate)).length > 0, 200);
        failures.push(`seed ${String(seed)}: ${(await playFields(shrunk)).join("; ")}, minimal steps: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });

  test("of two fields and its redo lose nothing of the edit itself while the map stays open", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    server.piano = { name: "piano", x: 10, y: 10, color: "red", size: 1 };
    ada.crash();
    bea.crash();
    await rest(clock);
    ada.drop();
    editPins(ada, [{ id: PIANO, action: "update", value: { color: "blue", size: 5 } }]);
    assert.ok(ada.undo());
    assert.ok(ada.redo());
    editPins(bea, [{ id: PIANO, action: "update", value: { color: "green" } }]);
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    await rest(clock);
    assert.deepEqual({ color: server.piano.color, size: server.piano.size }, { color: "green", size: 5 });
    assert.deepEqual(ada.model?.conflicts().map(({ mine, theirs }) => [mine, theirs]), [["blue", "green"]]);
  });

  test("whose answer was lost while the map stays open is made once", async () => {
    const { clock, server, people } = await world(["ada", "bea"]);
    const [ada, bea] = people as [Client, Client];
    ada.rename("ada");
    await rest(clock);
    ada.drop(true);
    assert.ok(ada.undo());
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.piano?.name, "piano");
    assert.ok(ada.redo());
    await loseAnswer(ada);
    ada.drop(true);
    await clock.advance(2_000);
    bea.rename("piano");
    await clock.advance(MINUTE);
    ada.restore();
    await rest(clock);
    assert.equal(server.piano?.name, "piano", "the redo does not go over Bea's name again");
    assert.equal(ada.model?.objectsOf(PINS, MARKERS).get(PIANO)?.name, "piano");
  });

  test("a deletion a page gone left open asks before it takes an object the person edited since", async () => {
    assert.deepEqual(await playPins([["busy", 0], ["drop", 2], ["name", 3], ["delete", 3], ["restore", 0], ["leave", 1], ["size", 3]]), []);
  });

  test("whatever a person edits, undoes and redoes, leaving the map in between, is stored or offered, and nothing goes over a colleague's later edit, seeded", { timeout: patience(120_000) }, async () => {
    const failures: string[] = [];
    for (const seed of seedRange(1, 400, 80)) {
      if (failures.length >= 3) {
        break;
      }
      const steps = drawPins(seed);
      const broken = await playPins(steps);
      if (broken.length > 0) {
        const shrunk = await shrink(steps, async (candidate) => (await playPins(candidate)).length > 0, 200);
        failures.push(`seed ${String(seed)}: ${(await playPins(shrunk)).join("; ")}, minimal steps: ${JSON.stringify(shrunk)}`);
      }
    }
    assert.deepEqual(failures, []);
  });
});

/** One step of a seeded run over objects. */
type PinStep = readonly [what: "name" | "size" | "both" | "delete" | "create" | "undo" | "redo" | "leave" | "reload" | "drop" | "restore" | "busy" | "hears" | "bea" | "wait", which: number];

/**
 * Draws a seeded run over objects.
 *
 * @param seed - the seed
 * @returns the steps
 */
function drawPins(seed: number): PinStep[] {
  const random = mulberry32(seed);
  const often: readonly PinStep[0][] = ["name", "name", "size", "both", "both", "delete", "create", "undo", "undo", "undo", "redo", "leave", "reload", "drop", "restore", "restore", "busy", "hears", "bea", "wait", "wait"];
  return Array.from({ length: 24 }, () => [often[Math.floor(random() * often.length)] ?? "wait", Math.floor(random() * 4)]);
}

/**
 * Plays a run: Ada edits four objects, undoes and redoes, leaves the map, reloads, loses the line and the answers;
 * Bea edits two of them at times.
 *
 * @param steps - the steps
 * @returns what broke: an object that is neither as Ada saw it last nor offered to her, though nobody else edited it,
 *   a later edit of Bea's that is gone, or a size, which only Ada writes, that is not hers
 */
async function playPins(steps: readonly PinStep[]): Promise<string[]> {
  const { clock, server, people } = await world(["ada", "bea"]);
  const [ada, bea] = people as [Client, Client];
  const ids = [PIANO, "pin-1", "pin-2", "pin-3"];
  ids.slice(1).forEach((id, at) => server.objects.set(id, { name: id, x: at + 1, y: 1 }));
  ada.crash();
  bea.crash();
  await rest(clock);
  // What Ada saw after her last edit, and what Bea wrote last where Ada edited nothing since.
  const intent = new Map<string, string>(ids.map((id) => [id, showPin(server.objects.get(id))]));
  const hers = new Map<string, string>();
  const touched = new Set<string>();
  // The size Ada wrote or took back last: an edit whose fate is unknown may not be shown for a moment.
  const sizes = new Map<string, string>(ids.map((id) => [id, sizeOf(intent.get(id))]));
  let next = 0;
  for (const [what, which] of steps) {
    const id = ids[which] ?? PIANO;
    const value = `v${String(next++)}`;
    const before = new Map(ids.map((each) => [each, showPin(ada.model?.objectsOf(PINS, MARKERS).get(each))]));
    let acted = false;
    if (what === "name" || what === "size") {
      acted = editPins(ada, [{ id, action: "update", value: { [what]: value } }]) > 0;
    } else if (what === "both") {
      acted = editPins(ada, [{ id, action: "update", value: { name: value, size: value } }]) > 0;
    } else if (what === "delete") {
      acted = editPins(ada, [{ id, action: "delete" }]) > 0;
    } else if (what === "create") {
      // Only a page that has read the layer knows the object is gone.
      acted = ada.model?.objectsLoading(PINS, MARKERS) === false && before.get(id) === "gone" && intent.get(id) === "gone" && editPins(ada, [{ id, action: "create", value: { name: value, x: 5, y: 5 } }]) > 0;
    } else if (what === "undo" || what === "redo") {
      acted = ada[what]();
    } else if (what === "leave") {
      ada.leave();
      ada.openMap();
    } else if (what === "reload") {
      ada.crash();
    } else if (what === "drop") {
      ada.drop(which < 2);
    } else if (what === "restore") {
      ada.hears = undefined;
      ada.restore();
    } else if (what === "busy") {
      server.busy = 1 + which;
    } else if (what === "hears") {
      if (ada.connection !== null) {
        ada.connection.hears = which;
      }
    } else if (what === "bea") {
      const changed = ids[which % 2] ?? PIANO;
      if (editPins(bea, [{ id: changed, action: "update", value: { name: `b${value}` } }]) > 0) {
        touched.add(changed);
        // While the server is busy, her edit lands at some later time.
        hers.delete(changed);
        await clock.advance(50);
        if (server.objects.get(changed)?.name === `b${value}`) {
          hers.set(changed, `b${value}`);
        }
      }
    } else {
      await clock.advance([0, 200, 5_000, MINUTE][which] ?? 0);
    }
    if (acted) {
      for (const each of ids) {
        const now = showPin(ada.model?.objectsOf(PINS, MARKERS).get(each));
        if (now !== before.get(each)) {
          intent.set(each, now);
          hers.delete(each);
          if (now === "gone" || sizeOf(now) !== sizeOf(before.get(each))) {
            sizes.set(each, sizeOf(now));
          }
        }
      }
    }
    await clock.advance(0);
  }
  server.busy = 0;
  ada.drop();
  ada.restore();
  await rest(clock);
  await rest(clock);
  const conflicts = ada.model?.conflicts() ?? [];
  const offered = new Set(conflicts.map(({ object }) => object));
  // Bea only ever writes names, so a size is Ada's alone: it is stored as she left it, or she is asked about it.
  const asked = new Set(conflicts.filter(({ path }) => path.length === 0 || path[0] === "size").map(({ object }) => object));
  return ids.flatMap((id) => {
    const stored = server.objects.get(id);
    const lost = !touched.has(id) && !offered.has(id) && showPin(stored) !== intent.get(id);
    const over = hers.has(id) && stored?.name !== hers.get(id);
    const left = String(sizes.get(id));
    const size = stored !== undefined && intent.get(id) !== "gone" && !asked.has(id) && sizeOf(showPin(stored)) !== left;
    return [...(size ? [`${id} has the size ${sizeOf(showPin(stored))}, Ada left ${left}`] : []), ...(lost ? [`${id} is ${showPin(stored)}, Ada left ${String(intent.get(id))}`] : []), ...(over ? [`${id} is ${showPin(stored)}, Bea wrote ${String(hers.get(id))} later`] : [])];
  });
}

/** The fields two people edit in a seeded run over one object. */
const FIELDS = ["color", "size", "label"] as const;

/** One step of a seeded run of two people over the fields of one object; `mask` picks the fields of an edit. */
type FieldStep = readonly [what: "edit" | "undo" | "redo" | "leave" | "reload" | "drop" | "restore" | "hears" | "busy" | "wait", who: "ada" | "bea", which: number, mask: number];

/**
 * Draws a seeded run over the fields of one object.
 *
 * @param seed - the seed
 * @returns the steps
 */
function drawFields(seed: number): FieldStep[] {
  const random = mulberry32(seed * 7919 + 13);
  const often: readonly FieldStep[0][] = ["edit", "edit", "edit", "edit", "undo", "undo", "redo", "leave", "reload", "drop", "restore", "restore", "hears", "busy", "wait", "wait"];
  return Array.from({ length: 20 }, () => [often[Math.floor(random() * often.length)] ?? "wait", random() < 0.65 ? "ada" : "bea", Math.floor(random() * 4), 1 + Math.floor(random() * 7)]);
}

/**
 * Plays a run: two people edit one to three fields of the same object, undo, redo, leave the map, reload and lose the
 * line and the answers.
 *
 * @param steps - the steps
 * @returns what broke: an undo or a redo that took back what the other person wrote last, a typed value that is neither
 *   stored nor offered to who typed it last, or an undone value that is stored again
 */
async function playFields(steps: readonly FieldStep[]): Promise<string[]> {
  const { clock, server, people } = await world(["ada", "bea"]);
  const [ada, bea] = people as [Client, Client];
  const who = { ada, bea };
  server.piano = { name: "piano", x: 10, y: 10, color: "-0", size: "-0", label: "-0" };
  ada.crash();
  bea.crash();
  await rest(clock);
  const shown = (client: Client): Readonly<Record<string, unknown>> => client.model?.objectsOf(PINS, MARKERS).get(PIANO) ?? {};
  // Per field who wrote it last, whether by typing it, and the value.
  const last = new Map<string, { readonly by: string; readonly typed: boolean; readonly value: unknown }>(FIELDS.map((field) => [field, { by: "", typed: false, value: "-0" }]));
  const broken: string[] = [];
  let next = 0;
  for (const [what, name, which, mask] of steps) {
    const client = who[name];
    const before = shown(client);
    next += 1;
    if (what === "edit") {
      editPins(client, [{ id: PIANO, action: "update", value: Object.fromEntries(FIELDS.filter((_, at) => (mask & (1 << at)) !== 0).map((field) => [field, `${name}-${String(next)}`])) }]);
    } else if (what === "undo" || what === "redo") {
      client[what]();
    } else if (what === "leave") {
      client.leave();
      client.openMap();
    } else if (what === "reload") {
      client.crash();
    } else if (what === "drop") {
      client.drop(which < 2);
    } else if (what === "restore") {
      client.hears = undefined;
      client.restore();
    } else if (what === "hears") {
      if (client.connection !== null) {
        client.connection.hears = which;
      }
    } else if (what === "busy") {
      server.busy = 1 + which;
    } else {
      await clock.advance([0, 200, 5_000, MINUTE][which] ?? 0);
    }
    if (what === "edit" || what === "undo" || what === "redo") {
      const after = shown(client);
      for (const field of FIELDS.filter((each) => after[each] !== before[each])) {
        const known = last.get(field);
        if (what !== "edit" && known?.typed === true && known.by !== name && before[field] === known.value) {
          broken.push(`${name}'s ${what} took back ${field} ${String(known.value)}`);
        }
        last.set(field, { by: name, typed: what === "edit", value: after[field] });
      }
    }
    await clock.advance(0);
  }
  server.busy = 0;
  for (const client of [ada, bea]) {
    client.hears = undefined;
    client.drop();
    client.restore();
  }
  await rest(clock);
  await rest(clock);
  await rest(clock);
  const stored = server.piano;
  for (const [field, { by, typed, value }] of last) {
    const asked = by !== "" && who[by as "ada" | "bea"].model?.conflicts().some(({ path, mine }) => path[0] === field && mine === value) === true;
    // An undo leaves what the other person changed meanwhile, but its own older value never comes back.
    if (stored[field] !== value && !asked && (typed || String(stored[field]).startsWith(by))) {
      broken.push(`${field} is ${String(stored[field])}, ${by} left ${String(value)}`);
    }
  }
  return broken;
}

/**
 * Reads the size from an object written down.
 *
 * @param text - the text of {@link showPin}
 * @returns the size, or `"none"`
 */
function sizeOf(text: string | undefined): string {
  return text === undefined || text === "gone" ? "none" : String((JSON.parse(text) as readonly unknown[])[1] ?? "none");
}

/**
 * Writes an object down to compare it.
 *
 * @param object - the object, or `undefined` for none
 * @returns its text
 */
function showPin(object: Readonly<Record<string, unknown>> | undefined): string {
  return object === undefined ? "gone" : JSON.stringify([object.name ?? null, object.size ?? null]);
}
