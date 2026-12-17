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
 * The shapes of suggestions: changes an agent proposed instead of storing them, waiting for a person's decision.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "./agents.ts";
import type { LiveJson } from "./live.ts";

/**
 * What a suggestion changes.
 *
 * @remarks
 * - `PATH`: one leaf of a whole document's content.
 * - `OBJECT`: one object of an object set, as a live `objects.*` operation.
 * - `CELLS`: painted cells of one 32 by 32 chunk of a grid layer.
 * - `DOCUMENT`: a document as a whole: created, deleted, renamed or moved.
 *
 * @category Suggestions
 */
export type SuggestionKind = "PATH" | "OBJECT" | "CELLS" | "DOCUMENT";

/**
 * Where a suggestion stands.
 *
 * @remarks
 * - `OPEN`: waiting for a decision.
 * - `ACCEPTED`: applied exactly as proposed, by the person in `decidedBy`.
 * - `REJECTED`: dropped; no document changed.
 * - `STALE`: what it was based on changed meanwhile, so it can no longer be accepted; it stays readable, can be
 *   rejected and can be cleared together with the other stale ones.
 *
 * Suggestions never expire by time.
 *
 * @category Suggestions
 */
export type SuggestionStatus = "OPEN" | "ACCEPTED" | "REJECTED" | "STALE";

/**
 * The fields every kind of suggestion has.
 *
 * @category Suggestions
 */
export interface SuggestionCommon {
  /** The suggestion's id. */
  readonly id: string;
  /** The project. */
  readonly projectId: string;
  /** The document it changes, or `null` for a proposed creation of a document. */
  readonly documentId: string | null;
  /** The agent that proposed it, with the person it acts for. */
  readonly agent: AgentReference;
  /**
   * The tool call it came from. Every suggestion of one call shares it, above all the chunks of one painted area, so
   * they are reviewed together.
   */
  readonly callId: string;
  /** The agent's one-line reason, or `null`. */
  readonly reason: string | null;
  /** Where it stands. */
  readonly status: SuggestionStatus;
  /** When it was proposed, as an ISO 8601 instant. */
  readonly created: string;
  /** The account id of the person who accepted or rejected it, or `null` while nobody did or its agent withdrew it. */
  readonly decidedBy: string | null;
  /** When it was accepted, rejected or withdrawn, as an ISO 8601 instant, or `null`. */
  readonly decidedAt: string | null;
  /**
   * Whether its own agent took it back. A withdrawn suggestion is `REJECTED` with `decidedBy` `null`, and reads as
   * withdrawn by the agent, not as rejected by its person. Absent counts as `false`.
   */
  readonly withdrawn?: boolean;
  /** The document version accepting it produced, or `null` unless it was accepted. */
  readonly acceptedVersion: number | null;
}

/**
 * A suggestion to change one leaf of a whole document's content.
 *
 * @remarks
 * Accepting writes `proposed` only while the leaf still holds `base`; otherwise the suggestion is stale.
 *
 * @example
 * ```ts
 * const japanese: PathSuggestion = {
 *   ...common,
 *   kind: "PATH",
 *   target: { path: "/entries/{019a}/texts/ja/text" },
 *   base: "",
 *   proposed: "こんにちは",
 * };
 * ```
 *
 * @category Suggestions
 */
export interface PathSuggestion extends SuggestionCommon {
  /** The kind. */
  readonly kind: "PATH";
  /** The leaf, as a path in the content history's form, such as `/entries/{019a}/texts/ja/text`. */
  readonly target: { readonly path: string };
  /** The value the agent read; absent when the leaf did not exist. */
  readonly base?: LiveJson;
  /** The value it proposes; absent to remove the leaf. */
  readonly proposed?: LiveJson;
}

/**
 * The kinds of live operation an object suggestion carries.
 *
 * @category Suggestions
 */
export type ObjectOpKind = "objects.create" | "objects.update" | "objects.move" | "objects.delete";

/**
 * A suggestion to create, change, move or delete one object of an object set.
 *
 * @remarks
 * The proposal is the live operation that accepting sends, in the live channel's own payload: `part`, `layer` and
 * `id`, and the `object` of a creation, the `changes` of an update or the `x` and `y` of a move. Accepting applies it
 * with `base` as the operation's base, so a field someone else changed meanwhile makes the suggestion stale instead of
 * being overwritten.
 *
 * @category Suggestions
 */
export interface ObjectSuggestion extends SuggestionCommon {
  /** The kind. */
  readonly kind: "OBJECT";
  /**
   * The object: its kind's name, its layer and its id, as the live `objects.*` operations name them, and its `name`
   * as Parison knew it when the change was proposed, where it had one. The name is for people to read; the object is
   * found by its id alone.
   */
  readonly target: { readonly part: string; readonly layer: string; readonly id: string; readonly name?: string };
  /**
   * The fields the agent read: for an update or a move the old value of every field it sets (`null` for a field that
   * was not set), for a deletion the whole object; `null` for a creation.
   */
  readonly base: Readonly<Record<string, LiveJson>> | null;
  /** The operation accepting sends. */
  readonly proposed: { readonly kind: ObjectOpKind; readonly data: LiveJson };
}

/**
 * A suggestion to paint cells of one chunk of a grid layer.
 *
 * @remarks
 * A call that paints a larger area makes one suggestion per 32 by 32 chunk it touches, all with the same `callId`;
 * each chunk goes stale on its own, as soon as one of its cells no longer holds its base. Cells are written as in a
 * `grid.set` operation, a flat list `[x, y, value, x, y, value, ...]`, but with coordinates local to the chunk, 0 to
 * 31; values are unsigned 32-bit numbers. `base` and `proposed` name the same cells in the same order. The cell at
 * local `x`, `y` of the chunk at `target.x`, `target.y` is the grid cell `target.x * 32 + x`, `target.y * 32 + y`.
 *
 * @example
 * ```ts
 * // Two cells of the chunk (1, 0): grid cells (32, 0) and (33, 0), both empty, proposed as tile 7.
 * const grass: CellsSuggestion = {
 *   ...common,
 *   kind: "CELLS",
 *   target: { part: "tiles", layer: "ground", x: 1, y: 0 },
 *   base: [0, 0, 0, 1, 0, 0],
 *   proposed: [0, 0, 7, 1, 0, 7],
 * };
 * ```
 *
 * @category Suggestions
 */
export interface CellsSuggestion extends SuggestionCommon {
  /** The kind. */
  readonly kind: "CELLS";
  /** The chunk: the grid kind's name, the layer and the chunk's coordinates. */
  readonly target: { readonly part: string; readonly layer: string; readonly x: number; readonly y: number };
  /** The cells as the agent read them, `[x, y, value, ...]` in chunk-local coordinates. */
  readonly base: readonly number[];
  /** The cells as proposed, the same cells in the same order. */
  readonly proposed: readonly number[];
}

/**
 * What a document suggestion does to a document as a whole.
 *
 * @category Suggestions
 */
export type DocumentSuggestionAction = "create" | "delete" | "rename" | "move";

/**
 * A suggestion to create, delete, rename or move a document.
 *
 * @remarks
 * `proposed` depends on the action: a creation names the type (`module:type`), the folder (`null` at the top), the
 * name and the content; a deletion is empty; a rename has the new name; a move the new folder. `base` holds the
 * document version the agent read, and is `null` for a creation, whose `documentId` is `null` as well.
 *
 * @category Suggestions
 */
export interface DocumentSuggestion extends SuggestionCommon {
  /** The kind. */
  readonly kind: "DOCUMENT";
  /** What happens to the document. */
  readonly target: { readonly action: DocumentSuggestionAction };
  /** The document version the agent read, or `null` for a creation. */
  readonly base: { readonly version: number } | null;
  /** The details of the action. */
  readonly proposed:
    | { readonly type: string; readonly folder: string | null; readonly name: string; readonly content: LiveJson }
    | { readonly name: string }
    | { readonly folder: string | null }
    | Readonly<Record<string, never>>;
}

/**
 * A change an agent proposed instead of storing it.
 *
 * @remarks
 * Everyone who sees the document sees its pending suggestions, marked as pending. They never appear in the document's
 * content, in exports, or in what tools and other agents read. Accepting applies exactly the proposal or nothing; a
 * stale suggestion cannot be accepted. Switch on `kind` to read `target`, `base` and `proposed`.
 *
 * @category Suggestions
 */
export type Suggestion = PathSuggestion | ObjectSuggestion | CellsSuggestion | DocumentSuggestion;

/**
 * What became of accepting a suggestion.
 *
 * @remarks
 * - `accepted`: applied; `version` is the document version it produced.
 * - `stale`: its base no longer matched; nothing changed and it is now `STALE`.
 * - `refused`: the person may not change the place, or the project requires someone other than the agent's person to
 *   accept; nothing changed.
 *
 * @category Suggestions
 */
export type SuggestionAcceptance =
  | { readonly status: "accepted"; readonly version: number }
  | { readonly status: "stale" }
  | { readonly status: "refused"; readonly reason: string };

/**
 * The suggestions of one document and the actions on them.
 *
 * @category Suggestions
 */
export interface SuggestionsView {
  /**
   * Whether the suggestions are known: `loading` until the first read answers, `failed` when it could not be made
   * (the lists are then empty and the next change of the document reads again), `off` where the host has no
   * suggestions at all, such as a module's isolated test or a live demo.
   */
  readonly status: "loading" | "ready" | "failed" | "off";
  /** The open suggestions, oldest first. */
  readonly open: readonly Suggestion[];
  /** The stale suggestions, oldest first; readable, never acceptable. */
  readonly stale: readonly Suggestion[];
  /**
   * Accepts one suggestion.
   *
   * @param id - the suggestion's id
   * @returns what became of it
   */
  accept(id: string): Promise<SuggestionAcceptance>;
  /**
   * Rejects one suggestion, open or stale; no document changes.
   *
   * @param id - the suggestion's id
   */
  reject(id: string): Promise<void>;
  /**
   * Accepts every open suggestion of one tool call, each on its own: the chunks still holding their base are applied,
   * the others turn stale.
   *
   * @param callId - the tool call's id
   * @returns what became of each suggestion, by id
   */
  acceptAll(callId: string): Promise<Readonly<Record<string, SuggestionAcceptance>>>;
  /**
   * Rejects every stale suggestion of the document at once; none of them can be accepted any more.
   *
   * @returns how many were rejected
   */
  clearStale(): Promise<number>;
}

/**
 * What the host knows of one document's suggestions.
 *
 * @category Suggestions
 */
export interface SuggestionsState {
  /** Whether they are known; see {@link SuggestionsView.status}. */
  readonly status: "loading" | "ready" | "failed";
  /** The open and stale suggestions, oldest first. */
  readonly suggestions: readonly Suggestion[];
}

/**
 * The host's side of suggestions: reads them per document, follows their changes live, and decides them.
 *
 * @remarks
 * The shell implements it over the server's suggestion endpoints and the live channel; the fake host keeps them in
 * memory. Modules use `useSuggestions`, never this.
 *
 * @category Suggestions
 */
export interface HostSuggestions {
  /**
   * Returns what is known of a document's suggestions; the same object until they change.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @returns the state
   */
  state(projectId: string, documentId: string): SuggestionsState;
  /**
   * Follows a document's suggestions; the first listener starts the read, and the host reads again whenever they
   * change on the server.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param listener - called after the state changed
   * @returns a function that stops listening
   */
  subscribe(projectId: string, documentId: string, listener: () => void): () => void;
  /**
   * Accepts a suggestion.
   *
   * @param projectId - the project
   * @param id - the suggestion
   * @returns what became of it; rejects only when the server cannot be reached
   */
  accept(projectId: string, id: string): Promise<SuggestionAcceptance>;
  /**
   * Rejects a suggestion.
   *
   * @param projectId - the project
   * @param id - the suggestion
   * @returns a promise that settles when it is rejected
   */
  reject(projectId: string, id: string): Promise<void>;
  /**
   * Accepts every open suggestion of one tool call in a document, each on its own.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param callId - the tool call
   * @returns what became of each, by id
   */
  acceptAll(projectId: string, documentId: string, callId: string): Promise<Readonly<Record<string, SuggestionAcceptance>>>;
  /**
   * Rejects every stale suggestion of a document in one step.
   *
   * @remarks
   * Optional, so hosts written before it stay valid; without it `useSuggestions` rejects the stale ones one by one.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @returns how many were rejected
   */
  clearStale?(projectId: string, documentId: string): Promise<number>;
}

/**
 * The signature of the hook that returns a document's suggestions, re-rendering when they change.
 *
 * @remarks
 * The hook arrives with the SDK's collaboration hooks.
 *
 * @param documentId - the document
 * @returns its suggestions and the actions on them
 * @category Suggestions
 */
export type UseSuggestions = (documentId: string) => SuggestionsView;
