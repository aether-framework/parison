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
 * Ready-made suggestions for tests of the views that show and decide them: the ghost layer of a map, inline
 * suggestions in a table, a project's inbox.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "../contracts/agents.ts";
import type { LiveJson } from "../contracts/live.ts";
import type {
  CellsSuggestion,
  DocumentSuggestion,
  ObjectOpKind,
  ObjectSuggestion,
  PathSuggestion,
  Suggestion,
  SuggestionCommon,
} from "../contracts/suggestions.ts";

/** The cells per side of a grid chunk. */
const CHUNK_SIZE = 32;

/** The largest cell value, an unsigned 32-bit number. */
const MAX_CELL = 0xffff_ffff;

/**
 * The agent every fixture names unless overridden: "Claude", acting for Aiko, shown as a badge on her.
 *
 * @category Testing
 */
export const SUGGESTION_FIXTURE_AGENT: AgentReference = Object.freeze({
  connectionId: "00000000-0000-4000-8000-00000000a6e1",
  name: "Claude",
  ownParticipant: false,
  personId: "00000000-0000-4000-8000-0000000a1c00",
  personName: "Aiko",
});

/**
 * Fields of {@link SuggestionCommon} a fixture takes instead of its defaults.
 *
 * @category Testing
 */
export type SuggestionFixtureOverrides = Partial<SuggestionCommon>;

/**
 * Returns the common fields of a fixture: an open suggestion of {@link SUGGESTION_FIXTURE_AGENT} in a fixed project
 * and document, with the overrides applied.
 *
 * @param overrides - the fields to set instead
 * @returns the fields
 */
function common(overrides: SuggestionFixtureOverrides | undefined): SuggestionCommon {
  return {
    id: "00000000-0000-4000-8000-000000005001",
    projectId: "00000000-0000-4000-8000-000000000001",
    documentId: "00000000-0000-4000-8000-00000000d001",
    agent: SUGGESTION_FIXTURE_AGENT,
    callId: "00000000-0000-4000-8000-00000000c001",
    reason: null,
    status: "OPEN",
    created: "2026-12-05T10:00:00Z",
    decidedBy: null,
    decidedAt: null,
    acceptedVersion: null,
    ...overrides,
  };
}

/**
 * Returns an open suggestion to change one leaf of a whole document.
 *
 * @param path - the leaf, in the content history's path form
 * @param base - the value the agent read, or `undefined` for a leaf that did not exist
 * @param proposed - the proposed value, or `undefined` to remove the leaf
 * @param overrides - common fields to set instead of the defaults
 * @returns the suggestion
 * @category Testing
 */
export function pathSuggestionFixture(
  path: string,
  base: LiveJson | undefined,
  proposed: LiveJson | undefined,
  overrides?: SuggestionFixtureOverrides,
): PathSuggestion {
  return {
    ...common(overrides),
    kind: "PATH",
    target: { path },
    ...(base === undefined ? {} : { base }),
    ...(proposed === undefined ? {} : { proposed }),
  };
}

/**
 * Where the cells of a {@link cellsSuggestionFixture} lie.
 *
 * @category Testing
 */
export interface CellsFixtureOptions {
  /** The grid kind's name; `tiles` by default. */
  readonly part?: string;
  /** The layer; `ground` by default. */
  readonly layer?: string;
  /** The chunk's column. */
  readonly chunkX: number;
  /** The chunk's row. */
  readonly chunkY: number;
}

/**
 * Returns an open suggestion to paint cells of one chunk, the unit a map's ghost layer draws.
 *
 * @example
 * ```ts
 * // Grid cells (32, 0) and (33, 0), empty now, proposed as tile 7.
 * const ghost = cellsSuggestionFixture({ chunkX: 1, chunkY: 0 }, [
 *   { x: 0, y: 0, base: 0, value: 7 },
 *   { x: 1, y: 0, base: 0, value: 7 },
 * ]);
 * ```
 *
 * @param where - the grid kind, the layer and the chunk
 * @param cells - the cells in chunk-local coordinates, each with the value the agent read and the value it proposes
 * @param overrides - common fields to set instead of the defaults
 * @returns the suggestion
 * @throws RangeError if there is no cell, a coordinate is outside 0 to 31, a cell is named twice or a value is no
 *   unsigned 32-bit number
 * @category Testing
 */
export function cellsSuggestionFixture(
  where: CellsFixtureOptions,
  cells: readonly { readonly x: number; readonly y: number; readonly base: number; readonly value: number }[],
  overrides?: SuggestionFixtureOverrides,
): CellsSuggestion {
  if (cells.length === 0) {
    throw new RangeError("A cell suggestion names at least one cell");
  }
  const seen = new Set<number>();
  const base: number[] = [];
  const proposed: number[] = [];
  for (const cell of cells) {
    if (!local(cell.x) || !local(cell.y)) {
      throw new RangeError(`The cell (${cell.x}, ${cell.y}) is outside a chunk; coordinates are 0 to 31`);
    }
    if (!cellValue(cell.base) || !cellValue(cell.value)) {
      throw new RangeError(`The values of cell (${cell.x}, ${cell.y}) must be unsigned 32-bit numbers`);
    }
    const key = cell.y * CHUNK_SIZE + cell.x;
    if (seen.has(key)) {
      throw new RangeError(`The cell (${cell.x}, ${cell.y}) is named twice`);
    }
    seen.add(key);
    base.push(cell.x, cell.y, cell.base);
    proposed.push(cell.x, cell.y, cell.value);
  }
  return {
    ...common(overrides),
    kind: "CELLS",
    target: { part: where.part ?? "tiles", layer: where.layer ?? "ground", x: where.chunkX, y: where.chunkY },
    base,
    proposed,
  };
}

/**
 * The object of an {@link objectSuggestionFixture}.
 *
 * @category Testing
 */
export interface ObjectFixtureOptions {
  /** The object kind's name; `spawns` by default. */
  readonly part?: string;
  /** The layer; `objects` by default. */
  readonly layer?: string;
  /** The object's id. */
  readonly id: string;
}

/**
 * Returns an open suggestion to create, change, move or delete one object.
 *
 * @remarks
 * `data` is the live operation's payload; the fixture adds `part`, `layer` and `id` to it, as the live channel names
 * the object. A creation has no base; give the fields the agent read for the other kinds.
 *
 * @example
 * ```ts
 * const created = objectSuggestionFixture({ id: "spawn-1" }, "objects.create", { object: { x: 64, y: 32 } }, null);
 * const renamed = objectSuggestionFixture({ id: "spawn-1" }, "objects.update", { changes: { name: "Gate" } },
 *   { name: "Door" });
 * ```
 *
 * @param object - the object kind, layer and id
 * @param kind - the operation's kind
 * @param data - the operation's payload besides `part`, `layer` and `id`
 * @param base - the fields the agent read, or `null` for a creation
 * @param overrides - common fields to set instead of the defaults
 * @returns the suggestion
 * @throws RangeError if a creation has a base or another kind has none
 * @category Testing
 */
export function objectSuggestionFixture(
  object: ObjectFixtureOptions,
  kind: ObjectOpKind,
  data: { readonly [key: string]: LiveJson },
  base: Readonly<Record<string, LiveJson>> | null,
  overrides?: SuggestionFixtureOverrides,
): ObjectSuggestion {
  if ((kind === "objects.create") !== (base === null)) {
    throw new RangeError("A creation has no base, and every other object suggestion has one");
  }
  const part = object.part ?? "spawns";
  const layer = object.layer ?? "objects";
  return {
    ...common(overrides),
    kind: "OBJECT",
    target: { part, layer, id: object.id },
    base,
    proposed: { kind, data: { ...data, part, layer, id: object.id } },
  };
}

/**
 * Returns an open suggestion to rename a document.
 *
 * @param name - the proposed name
 * @param version - the document version the agent read
 * @param overrides - common fields to set instead of the defaults
 * @returns the suggestion
 * @category Testing
 */
export function documentSuggestionFixture(
  name: string,
  version: number,
  overrides?: SuggestionFixtureOverrides,
): DocumentSuggestion {
  return {
    ...common(overrides),
    kind: "DOCUMENT",
    target: { action: "rename" },
    base: { version },
    proposed: { name },
  };
}

/**
 * Returns a copy of a suggestion that went stale: its base no longer matches, so it can be rejected but not accepted.
 *
 * @typeParam S - the kind of suggestion
 * @param suggestion - the open suggestion
 * @returns the stale copy
 * @category Testing
 */
export function staleFixture<S extends Suggestion>(suggestion: S): S {
  return { ...suggestion, status: "STALE" };
}

/**
 * Tells whether a number is a chunk-local coordinate.
 *
 * @param value - the number
 * @returns `true` for an integer from 0 to 31
 */
function local(value: number): boolean {
  return Number.isInteger(value) && value >= 0 && value < CHUNK_SIZE;
}

/**
 * Tells whether a number is a cell value.
 *
 * @param value - the number
 * @returns `true` for an integer from 0 to 2^32 - 1
 */
function cellValue(value: number): boolean {
  return Number.isInteger(value) && value >= 0 && value <= MAX_CELL;
}
