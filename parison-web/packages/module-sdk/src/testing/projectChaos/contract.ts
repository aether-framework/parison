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
 * What a project chaos run takes, does and tells: the options of a module, the steps, the rules and the outcome.
 *
 * @packageDocumentation
 */

import type { DocumentTypeRef } from "../../contracts/module.ts";
import type { ChaosTextLink, ChaosTextOutbox } from "./texts.ts";

/**
 * The random choices of one edit; the same step makes the same choices in every replay.
 *
 * @category Project chaos
 */
export interface ChaosRandom {
  /**
   * Returns a whole number.
   *
   * @param bound - the bound, at least 1
   * @returns a number from 0 (inclusive) to `bound` (exclusive)
   */
  int(bound: number): number;
  /**
   * Decides with a probability.
   *
   * @param probability - how likely `true` is, from 0 to 1
   * @returns the decision
   */
  chance(probability: number): boolean;
  /**
   * Picks one element.
   *
   * @typeParam T - the elements
   * @param items - the elements, at least one
   * @returns the picked element
   * @throws Error if `items` is empty
   */
  pick<T>(items: readonly T[]): T;
  /**
   * Makes an id that no other step of the run makes.
   *
   * @returns the id
   */
  id(): string;
}

/**
 * One step of a run. A step that does not apply (nothing to undo, no such slot) does nothing.
 *
 * @remarks
 * `who` is the person's number, from 0. `pick` chooses among what is there, modulo their number.
 *
 * - `edit`: the person makes the random edit of `seed`. `change`: the person makes the given change; only tests that
 *   spell out their steps use it.
 * - `type`: the person finishes typing a text into a slot they see.
 * - `undo`, `redo`: one step of the person's history, in which edits and texts stand in one order.
 * - `decide`: the person decides an open conflict of the document or a refused text.
 * - `flush`: the person saves now. `reload`: the person reloads the page and takes back their unsaved changes.
 * - `offline`: every request of the person fails until they are back.
 * - `net`: what happens to one waiting request or notification: it is delivered, the server processes it while the
 *   answer stays on its way, it is dropped, or it fails. A dropped one that was processed is a lost answer.
 * - `tick`: time passes.
 * - `rest`: the network heals, everything is decided and saved, and everyone must see what the server holds.
 * - `undoAll`: the person undoes everything since the last rest; when nobody else did anything meanwhile, everything
 *   must be as it was then. `redoAll` does all of it again.
 *
 * @typeParam C - the content of the document
 * @category Project chaos
 */
export type ProjectChaosStep<C = unknown> =
  | { readonly t: "edit"; readonly who: number; readonly seed: number }
  | { readonly t: "change"; readonly who: number; readonly change: (content: C) => C }
  | { readonly t: "type"; readonly who: number; readonly slot: string; readonly text: string }
  | { readonly t: "undo" | "redo" | "flush" | "reload" | "undoAll" | "redoAll"; readonly who: number }
  | { readonly t: "decide"; readonly who: number; readonly choice: "mine" | "theirs"; readonly pick: number }
  | { readonly t: "offline"; readonly who: number; readonly on: boolean }
  | { readonly t: "net"; readonly action: "deliver" | "process" | "drop" | "fail"; readonly pick: number }
  | { readonly t: "tick"; readonly ms: number }
  | { readonly t: "rest" };

/**
 * What must always be true.
 *
 * @remarks
 * - `part-lost`: a part someone added is there once everyone rests, unless someone deleted it.
 * - `part-twice`: the stored content has every part once.
 * - `text-lost`: a typed text is in its row or in an outbox until the person or a later text replaced it.
 * - `row-out-of-step`: a row is aside exactly while the stored document has no such slot.
 * - `undo-took-others`: undo and redo leave alone a text someone else changed since.
 * - `undo-incomplete`: undoing everything gives what was there before, texts and translations included, and redoing
 *   everything gives what was there before the undo.
 * - `no-rest`: with the network healed, everyone comes to rest and sees what the server holds.
 * - `fault`: nothing throws.
 *
 * @category Project chaos
 */
export type ProjectChaosRule = "part-lost" | "part-twice" | "text-lost" | "row-out-of-step" | "undo-took-others" | "undo-incomplete" | "no-rest" | "fault";

/**
 * A broken rule.
 *
 * @category Project chaos
 */
export interface ProjectChaosFailure {
  /** The rule. */
  readonly rule: ProjectChaosRule;
  /** What was found. */
  readonly detail: string;
}

/**
 * What happened in a run, to tell a run that held from one in which nothing happened.
 *
 * @category Project chaos
 */
export interface ProjectChaosStats {
  /** The saves of the document the server stored. */
  readonly saves: number;
  /** The texts the server stored. */
  readonly texts: number;
  /** The conflicts and refused texts that were decided. */
  readonly decisions: number;
  /** The requests and notifications that were dropped or failed. */
  readonly faults: number;
  /** The steps that were undone. */
  readonly undone: number;
  /** The undone or redone steps that left alone what someone else changed. */
  readonly leftAlone: number;
  /** The times everything since a rest was undone and compared with it. */
  readonly undoneAll: number;
}

/**
 * The outcome of a run.
 *
 * @typeParam C - the content of the document
 * @category Project chaos
 */
export interface ProjectChaosResult<C = unknown> {
  /** The steps that ran, which {@link ProjectChaos.replay} takes. */
  readonly steps: readonly ProjectChaosStep<C>[];
  /** What happened. */
  readonly stats: ProjectChaosStats;
  /** The broken rule, or `null` when every rule held. */
  readonly failure: ProjectChaosFailure | null;
}

/**
 * The document and the texts a chaos run is about.
 *
 * @typeParam C - the content of the document
 * @category Project chaos
 */
export interface ProjectChaosOptions<C> {
  /** The document type, with the options the module opens it with. */
  readonly documentType: DocumentTypeRef<C>;
  /** The content every run starts with. */
  readonly initial: C;
  /**
   * Makes a random edit a person could make: add, delete, move, change.
   *
   * @param content - what the person sees
   * @param random - the random choices; no other source of chance may be used
   * @returns the new content, or the same object for no edit
   */
  edit(content: C, random: ChaosRandom): C;
  /**
   * Lists the ids of the parts of a content that must never get lost, such as the steps of a scene at every depth.
   *
   * @param content - the content
   * @returns the ids; one that is listed twice breaks the rule `part-twice`
   */
  parts(content: C): readonly string[];
  /**
   * Lists the slots for texts a content has, such as `line.s1`.
   *
   * @param content - the content
   * @returns the slots
   */
  slots(content: C): readonly string[];
  /**
   * Makes the module's store of typed texts for one page of one person.
   *
   * @defaultValue `createTextOutbox`
   * @param link - the server, the storage and the clock
   * @returns the store
   */
  outbox?(link: ChaosTextLink): ChaosTextOutbox;
  /**
   * How many people edit.
   *
   * @defaultValue 2
   */
  readonly people?: 2 | 3;
  /**
   * How many steps a seed makes before everyone rests the first time.
   *
   * @defaultValue 60
   */
  readonly steps?: number;
}

/**
 * Runs the chaos.
 *
 * @typeParam C - the content of the document
 * @category Project chaos
 */
export interface ProjectChaos<C> {
  /**
   * Runs the steps of every seed and stops at the first broken rule.
   *
   * @param seeds - the seeds, from `seedRange`
   * @returns a promise of what happened in all runs together
   * @throws Error when a rule breaks; the message names the seed, the rule and the shortened steps
   */
  check(seeds: readonly number[]): Promise<ProjectChaosStats>;
  /**
   * Runs the steps of one seed.
   *
   * @param seed - the seed
   * @returns a promise of the outcome, with the steps as they ran
   */
  run(seed: number): Promise<ProjectChaosResult<C>>;
  /**
   * Runs given steps, then brings everyone to rest.
   *
   * @param steps - the steps, spelled out or from an earlier outcome
   * @returns a promise of the outcome
   */
  replay(steps: readonly ProjectChaosStep<C>[]): Promise<ProjectChaosResult<C>>;
  /**
   * Shortens a failed run to steps of which none can be left out without another outcome.
   *
   * @param result - the failed run
   * @returns a promise of the short run, which breaks the same rule; a run that did not fail comes back as it is
   */
  shorten(result: ProjectChaosResult<C>): Promise<ProjectChaosResult<C>>;
}
