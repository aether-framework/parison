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
 * The ghosts of a map: the changes agents proposed for it, read from its suggestions and sorted by the layer they
 * change, ready to be drawn over that layer.
 *
 * @remarks
 * Pure and without React, so it is tested on its own. A suggestion is never applied here: ghosts are drawn above the
 * map and never reach its cells, its objects, a save or an export. A suggestion that cannot be read (cells outside
 * their chunk, lists of different lengths, a value that is no unsigned 32-bit number, an unknown operation) is left
 * out rather than drawn wrong.
 *
 * @packageDocumentation
 */

import type { AgentReference, CellsSuggestion, LiveJson, ObjectOpKind, ObjectSuggestion, Suggestion } from "@parison/module-sdk";

import { CellSet } from "./outline.ts";

/** The cells per side of a chunk, the unit cell suggestions are stored in. */
export const SUGGESTION_CHUNK = 32;

/** Where a ghost stands: waiting for a decision, or outdated because the map changed under it. */
export type GhostStatus = "OPEN" | "STALE";

/** A cell an agent proposed, in the layer's own cell coordinates. */
export interface CellGhost {
  /** The column. */
  readonly x: number;
  /** The row. */
  readonly y: number;
  /** The value proposed: a gid with its flip bits on a tile layer, a legend value on a data layer; 0 clears the cell. */
  readonly value: number;
}

/**
 * The cells one tool call proposed for one layer with one status: the chunks of one painted area, shown and outlined
 * as one.
 */
export interface CellGhostGroup {
  /** The tool call. */
  readonly callId: string;
  /** Whether the chunks wait for a decision or are outdated. */
  readonly status: GhostStatus;
  /** The agent, with the person it acts for. */
  readonly agent: AgentReference;
  /** The agent's one-line reason, or `null`. */
  readonly reason: string | null;
  /** When its oldest chunk was proposed, as an ISO 8601 instant. */
  readonly created: string;
  /** The ids of the suggestions, one per chunk, oldest first. */
  readonly suggestionIds: readonly string[];
  /** The cells, chunk by chunk; a cell two chunks of one group name (which no valid suggestion does) once. */
  readonly cells: readonly CellGhost[];
}

/** An object an agent proposed to add, change, move or remove. */
export interface ObjectGhost {
  /** The suggestion's id. */
  readonly suggestionId: string;
  /** The tool call. */
  readonly callId: string;
  /** Whether it waits for a decision or is outdated. */
  readonly status: GhostStatus;
  /** The agent, with the person it acts for. */
  readonly agent: AgentReference;
  /** The agent's one-line reason, or `null`. */
  readonly reason: string | null;
  /** When it was proposed, as an ISO 8601 instant. */
  readonly created: string;
  /** The object's id. */
  readonly objectId: string;
  /** What is proposed. */
  readonly op: ObjectOpKind;
  /** For an addition the whole object as stored, for a change the changed fields, for a move `x` and `y`; else empty. */
  readonly fields: Readonly<Record<string, LiveJson>>;
}

/** The ghosts of one layer. */
export interface LayerGhosts {
  /** The layer. */
  readonly layerId: string;
  /** The groups of proposed cells, oldest first. */
  readonly cells: readonly CellGhostGroup[];
  /** The proposed objects, oldest first. */
  readonly objects: readonly ObjectGhost[];
  /** The suggestions behind them, open and outdated. */
  readonly count: number;
  /** Of those, the outdated ones. */
  readonly outdated: number;
  /**
   * A text that changes exactly when what is drawn changes: the ids and statuses of its suggestions. The view compares
   * it to draw a layer's ghosts anew only when they changed.
   */
  readonly signature: string;
}

/** The ghosts of a map. */
export interface MapGhosts {
  /** The ghosts by layer. */
  readonly layers: ReadonlyMap<string, LayerGhosts>;
  /** The suggestions with a ghost, open and outdated. */
  readonly count: number;
  /** Of those, the outdated ones. */
  readonly outdated: number;
}

/** A map without ghosts. */
export const NO_GHOSTS: MapGhosts = Object.freeze({ layers: new Map<string, LayerGhosts>(), count: 0, outdated: 0 });

/** The largest cell value. */
const MAX_CELL = 0xffff_ffff;

/** The operations an object suggestion may carry. */
const OBJECT_OPS: ReadonlySet<string> = new Set<ObjectOpKind>(["objects.create", "objects.update", "objects.move", "objects.delete"]);

/**
 * Reads the cells of a cell suggestion in the layer's coordinates.
 *
 * @param suggestion - the suggestion
 * @returns the cells, or `null` when the suggestion cannot be read
 */
export function cellsOf(suggestion: CellsSuggestion): CellGhost[] | null {
  const { target, proposed, base } = suggestion;
  if (!Number.isSafeInteger(target.x) || !Number.isSafeInteger(target.y) || !Array.isArray(proposed) || proposed.length % 3 !== 0 || proposed.length === 0) {
    return null;
  }
  if (!Array.isArray(base) || base.length !== proposed.length) {
    return null;
  }
  const cells: CellGhost[] = [];
  const seen = new Set<number>();
  for (let index = 0; index < proposed.length; index += 3) {
    const x = proposed[index];
    const y = proposed[index + 1];
    const value = proposed[index + 2];
    if (!local(x) || !local(y) || !Number.isInteger(value) || (value as number) < 0 || (value as number) > MAX_CELL) {
      return null;
    }
    if (base[index] !== x || base[index + 1] !== y) {
      return null;
    }
    const key = (y as number) * SUGGESTION_CHUNK + (x as number);
    if (seen.has(key)) {
      return null;
    }
    seen.add(key);
    cells.push({ x: target.x * SUGGESTION_CHUNK + (x as number), y: target.y * SUGGESTION_CHUNK + (y as number), value: value as number });
  }
  return cells;
}

/**
 * Returns whether a value is a chunk-local coordinate.
 *
 * @param value - the value
 * @returns `true` for an integer from 0 to 31
 */
function local(value: number | undefined): boolean {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) < SUGGESTION_CHUNK;
}

/**
 * Reads an object suggestion.
 *
 * @param suggestion - the suggestion
 * @param status - its status
 * @returns the ghost, or `null` when it cannot be read
 */
function objectOf(suggestion: ObjectSuggestion, status: GhostStatus): ObjectGhost | null {
  const { target, proposed } = suggestion;
  if (typeof target.id !== "string" || target.id === "" || !OBJECT_OPS.has(proposed.kind)) {
    return null;
  }
  const data = proposed.data;
  if (typeof data !== "object" || data === null || Array.isArray(data)) {
    return null;
  }
  const record = data as Readonly<Record<string, LiveJson>>;
  let fields: Readonly<Record<string, LiveJson>> = {};
  if (proposed.kind === "objects.create") {
    const object = record.object;
    if (typeof object !== "object" || object === null || Array.isArray(object)) {
      return null;
    }
    fields = object as Readonly<Record<string, LiveJson>>;
  } else if (proposed.kind === "objects.update") {
    const changes = record.changes;
    if (typeof changes !== "object" || changes === null || Array.isArray(changes)) {
      return null;
    }
    fields = changes as Readonly<Record<string, LiveJson>>;
  } else if (proposed.kind === "objects.move") {
    if (typeof record.x !== "number" || typeof record.y !== "number" || !Number.isFinite(record.x) || !Number.isFinite(record.y)) {
      return null;
    }
    fields = { x: record.x, y: record.y };
  }
  return { suggestionId: suggestion.id, callId: suggestion.callId, status, agent: suggestion.agent, reason: suggestion.reason, created: suggestion.created, objectId: target.id, op: proposed.kind, fields };
}

/**
 * Sorts a map's open and outdated suggestions into ghosts by layer.
 *
 * @remarks
 * Cell suggestions of one tool call on one layer become one group per status, so the chunks of one painted area are
 * drawn and outlined as one, and its outdated chunks apart from the open ones. Suggestions of other documents,
 * accepted or rejected ones, path and document suggestions have no ghost on the map and are left out.
 *
 * @param suggestions - the suggestions, oldest first
 * @param documentId - the map's document id; suggestions of other documents are left out
 * @returns the ghosts
 */
export function mapGhostsOf(suggestions: readonly Suggestion[], documentId: string): MapGhosts {
  const cellGroups = new Map<string, Map<string, { group: Omit<CellGhostGroup, "cells" | "suggestionIds">; ids: string[]; cells: CellGhost[]; seen: CellSet }>>();
  const objects = new Map<string, ObjectGhost[]>();
  const signatures = new Map<string, string[]>();
  const counts = new Map<string, { count: number; outdated: number }>();
  const note = (layerId: string, suggestion: Suggestion, status: GhostStatus): void => {
    const list = signatures.get(layerId) ?? [];
    list.push(`${suggestion.id}:${status}`);
    signatures.set(layerId, list);
    const count = counts.get(layerId) ?? { count: 0, outdated: 0 };
    count.count++;
    if (status === "STALE") {
      count.outdated++;
    }
    counts.set(layerId, count);
  };
  for (const suggestion of suggestions) {
    if (suggestion.documentId !== documentId || (suggestion.status !== "OPEN" && suggestion.status !== "STALE")) {
      continue;
    }
    const status: GhostStatus = suggestion.status;
    if (suggestion.kind === "CELLS") {
      const layerId = suggestion.target.layer;
      const cells = typeof layerId === "string" ? cellsOf(suggestion) : null;
      if (cells === null) {
        continue;
      }
      const groups = cellGroups.get(layerId) ?? new Map();
      cellGroups.set(layerId, groups);
      const key = `${suggestion.callId}\u0000${status}`;
      let entry = groups.get(key);
      if (entry === undefined) {
        entry = { group: { callId: suggestion.callId, status, agent: suggestion.agent, reason: suggestion.reason, created: suggestion.created }, ids: [], cells: [], seen: new CellSet() };
        groups.set(key, entry);
      }
      entry.ids.push(suggestion.id);
      for (const cell of cells) {
        if (entry.seen.add(cell.x, cell.y)) {
          entry.cells.push(cell);
        }
      }
      note(layerId, suggestion, status);
    } else if (suggestion.kind === "OBJECT") {
      const ghost = typeof suggestion.target.layer === "string" ? objectOf(suggestion, status) : null;
      if (ghost === null) {
        continue;
      }
      const list = objects.get(suggestion.target.layer) ?? [];
      list.push(ghost);
      objects.set(suggestion.target.layer, list);
      note(suggestion.target.layer, suggestion, status);
    }
  }
  const layers = new Map<string, LayerGhosts>();
  let count = 0;
  let outdated = 0;
  for (const [layerId, tally] of counts) {
    const groups = [...(cellGroups.get(layerId)?.values() ?? [])].map(
      (entry): CellGhostGroup => ({ ...entry.group, suggestionIds: entry.ids, cells: entry.cells }),
    );
    layers.set(layerId, {
      layerId,
      cells: groups,
      objects: objects.get(layerId) ?? [],
      count: tally.count,
      outdated: tally.outdated,
      signature: (signatures.get(layerId) ?? []).join("|"),
    });
    count += tally.count;
    outdated += tally.outdated;
  }
  return { layers, count, outdated };
}
