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
 * The stops the person moved on the map, on their way to the documents of their characters.
 *
 * @remarks
 * The map says at once that a stop moved, while the character's document may still have to be opened. Each move waits
 * here and, through the browser's storage, outlives the map and the page until the document took it and saved it.
 * Every browser tab of the person has its own queue over the one storage, and the storage is what counts: a move that
 * is no longer in it was written by some tab and is forgotten in all.
 *
 * A stop has one waiting move: moving it again before the first move was saved replaces that. The map shows what is
 * saved, so the person grabs the stop at its old place while the first move may be in the document already; the new
 * move takes it from either. The same holds for a stop grabbed before the first move was saved and dropped after it,
 * so the last stored move of each stop is remembered.
 *
 * @packageDocumentation
 */

import type { KeptTexts } from "../../service/keptTexts.ts";

import { followStored, followUp } from "./stops.ts";
import type { StopMove } from "./stops.ts";
import type { MapCharactersStore } from "./store.ts";

/** The moves some queue took from the tools already, so that the queue of another project leaves them alone. */
const taken = new WeakSet<StopMove>();

/**
 * Names the one place a move waits under.
 *
 * @param move - the move
 * @returns the name
 */
function placeOf(move: StopMove): string {
  return `${move.character}/${move.stop}`;
}

/**
 * Tells whether a kept value is a place on a map.
 *
 * @param value - the value
 * @returns `true` for a place
 */
function isPlace(value: unknown): boolean {
  if (typeof value !== "object" || value === null) return false;
  const place = value as Partial<Readonly<Record<"map" | "object", unknown>>>;
  return typeof place.map === "string" && typeof place.object === "string";
}

/**
 * Reads a kept move.
 *
 * @param text - the text
 * @returns the move, or `null` when the text is not one
 */
function parse(text: string): StopMove | null {
  let value: unknown;
  try {
    value = JSON.parse(text);
  } catch {
    return null;
  }
  if (typeof value !== "object" || value === null) return null;
  const move = value as Partial<Readonly<Record<keyof StopMove, unknown>>>;
  const texts = [move.character, move.plan, move.stop, move.map, move.object].every((each) => typeof each === "string");
  if (move.name !== undefined && typeof move.name !== "string") return null;
  const through = (value as { readonly through?: unknown }).through ?? [];
  if (!Array.isArray(through) || !through.every(isPlace)) return null;
  return texts && typeof move.before === "object" && move.before !== null ? (value as StopMove) : null;
}

/** The waiting moves of one person in one project. */
export class StopMoves {
  /** Where the tools put a move; it stays visible there until it is written. */
  private readonly inbox: MapCharactersStore;
  /** Where the moves are kept, or `null` for this page alone. */
  private readonly kept: KeptTexts | null;
  /** The project whose moves are taken from the tools, or `null` for those of every project. */
  private readonly project: string | null;
  /** The moves by the place they wait under. */
  private readonly waiting = new Map<string, StopMove>();
  /** The last stored move by its place, for a stop that was grabbed before it was stored. */
  private readonly stored = new Map<string, StopMove>();
  /** The text the storage keeps of each move, as this queue last read or wrote it. */
  private readonly texts = new Map<string, string>();
  /** Who listens for changes. */
  private readonly listeners = new Set<() => void>();
  /** Who offers to write the moves, the one that does first: the background work before the maps. */
  private readonly writers: { readonly writer: object; readonly first: boolean }[] = [];
  /** The moves as last listed. */
  private listed: readonly StopMove[] = [];
  /** Whether a move was at risk when the listeners heard last. */
  private risky = false;
  /** Whether the person was told of the risk there is now. */
  private warned = false;

  /**
   * Creates the queue with the moves an earlier page or another tab left.
   *
   * @param inbox - the store the map's tools put moves into
   * @param kept - where the moves are kept, or `null` for nowhere
   * @param project - the project whose moves are taken from the tools, or `null` for those of every project
   */
  constructor(inbox: MapCharactersStore, kept: KeptTexts | null, project: string | null = null) {
    this.inbox = inbox;
    this.kept = kept;
    this.project = project;
    this.read();
    this.listed = [...this.waiting.values()];
  }

  /**
   * Returns the waiting moves.
   *
   * @returns the moves, the same list until one changes
   */
  list(): readonly StopMove[] {
    return this.listed;
  }

  /**
   * Listens for changes of the queue.
   *
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  /**
   * Offers to write the moves. One writer at a time does, so that each move is made, and told of, once.
   *
   * @param writer - who offers
   * @param first - whether it goes before those that do not, as the background work goes before an open map
   * @returns a function that takes the offer back; the next writer goes on
   */
  claim(writer: object, first: boolean): () => void {
    const offer = { writer, first };
    const at = first ? this.writers.findIndex((each) => !each.first) : -1;
    this.writers.splice(at === -1 ? this.writers.length : at, 0, offer);
    for (const listener of [...this.listeners]) listener();
    return () => {
      this.writers.splice(this.writers.indexOf(offer), 1);
      for (const listener of [...this.listeners]) listener();
    };
  }

  /**
   * Returns who writes the moves now.
   *
   * @returns the writer, or `null` while nobody offers to
   */
  writer(): object | null {
    return this.writers[0]?.writer ?? null;
  }

  /**
   * Tells whether a move is in this page alone, since the storage did not take it: closing the page loses it.
   *
   * @returns `true` while there is such a move
   */
  atRisk(): boolean {
    return [...this.waiting.keys()].some((place) => !this.texts.has(place));
  }

  /**
   * Asks to tell the person of the risk, which whoever writes the moves does.
   *
   * @returns `true` the first time; `false` until every move was safe in between
   */
  warn(): boolean {
    const first = !this.warned;
    this.warned = true;
    return first;
  }

  /**
   * Follows the tools and keeps each new move at once; what the other tabs do is read with {@link StopMoves.sync}.
   * The open map follows for its project and nobody else, since all maps' tools fill the one store.
   *
   * @returns a function that stops following; what waits stays kept
   */
  follow(): () => void {
    const stop = this.inbox.subscribe(() => this.take());
    this.take();
    this.sync();
    return stop;
  }

  /** Takes over what the other tabs did to the moves; to be called when the storage may have changed. */
  sync(): void {
    this.read();
    this.tell();
  }

  /**
   * Lets a move go: it is saved, or cannot be made. A newer move of the same stop stays.
   *
   * @param move - the move
   * @param stored - whether it is saved
   */
  settle(move: StopMove, stored: boolean): void {
    const place = placeOf(move);
    if (stored) this.stored.set(place, move);
    if (this.waiting.get(place) === move) {
      this.waiting.delete(place);
      const text = this.texts.get(place);
      this.texts.delete(place);
      // Another tab may have moved the stop again meanwhile; that move is read below.
      if (text !== undefined && this.kept?.read().get(place) === text) this.kept.write(place, null);
      this.read();
    }
    this.release(move);
    this.tell();
  }

  /** Lets every move go without writing it: the person signed out, and the next one sees none of them. */
  leave(): void {
    for (const move of this.waiting.values()) this.release(move);
    this.waiting.clear();
    this.texts.clear();
    this.tell();
  }

  /** Takes the moves the tools made since. */
  private take(): void {
    const fresh = this.inbox.get().moves.filter((move) => !taken.has(move) && (this.project === null || move.project === undefined || move.project === this.project));
    if (fresh.length === 0) return;
    for (const move of fresh) taken.add(move);
    // Another tab may have moved the stop, or saved a move of it, a moment ago.
    this.read();
    for (const made of fresh) {
      const place = placeOf(made);
      const before = this.waiting.get(place);
      const stored = this.stored.get(place);
      const behind = stored === undefined ? made : followStored(stored, made);
      const move = before === undefined ? behind : followUp(before, made);
      taken.add(move);
      if (move !== made) this.inbox.update((state) => ({ ...state, moves: state.moves.map((each) => (each === made ? move : each)) }));
      this.waiting.set(place, move);
      this.keep(place, move);
      if (before !== undefined) this.release(before);
    }
    this.tell();
  }

  /**
   * Keeps a move in the storage.
   *
   * @param place - the place it waits under
   * @param move - the move
   */
  private keep(place: string, move: StopMove): void {
    this.texts.delete(place);
    if (this.kept === null) return;
    const text = JSON.stringify(move);
    try {
      this.kept.write(place, text);
      this.texts.set(place, text);
    } catch {
      // The storage is full or closed: the move waits in this page alone, and atRisk says so.
    }
  }

  /** Reads the storage: takes what other tabs left there, forgets what they wrote, and keeps what it did not take. */
  private read(): void {
    if (this.kept === null) return;
    const now = this.kept.read();
    for (const [place, move] of [...this.waiting]) {
      const known = this.texts.get(place);
      if (known === undefined) {
        this.keep(place, move);
      } else if (!now.has(place)) {
        this.waiting.delete(place);
        this.texts.delete(place);
        this.release(move);
      }
    }
    for (const [place, text] of now) {
      if (this.texts.get(place) === text || (this.waiting.has(place) && !this.texts.has(place))) continue;
      const move = parse(text);
      if (move === null || placeOf(move) !== place) continue;
      const before = this.waiting.get(place);
      if (before !== undefined && JSON.stringify(before) === text) continue;
      this.waiting.set(place, move);
      this.texts.set(place, text);
      if (before !== undefined) this.release(before);
    }
  }

  /**
   * Takes a move out of the tools' store.
   *
   * @param move - the move
   */
  private release(move: StopMove): void {
    this.inbox.update((state) => (state.moves.includes(move) ? { ...state, moves: state.moves.filter((each) => each !== move) } : state));
  }

  /** Tells the listeners when the moves, or whether one is at risk, differ from what they heard last. */
  private tell(): void {
    const next = [...this.waiting.values()];
    if (!this.atRisk()) this.warned = false;
    const same = next.length === this.listed.length && next.every((move, at) => move === this.listed[at]);
    if (same && this.atRisk() === this.risky) return;
    this.risky = this.atRisk();
    if (!same) this.listed = next;
    for (const listener of [...this.listeners]) listener();
  }
}
