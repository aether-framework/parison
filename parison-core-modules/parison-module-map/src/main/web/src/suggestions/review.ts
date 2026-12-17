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
 * The review of a map's suggestions: what a person decides one at a time, in a fixed order, so the next one is always
 * at hand, and what became of a decision.
 *
 * @remarks
 * Pure, so the order, the stepping and the summaries are tested on their own. An item is what a person decides at
 * once: the cells one tool call proposed for one layer (all its chunks), one object, or one change of the map as a
 * document (a new name, a move, its removal).
 *
 * @packageDocumentation
 */

import type { AgentReference, DocumentSuggestion, Suggestion, SuggestionAcceptance } from "@parison/module-sdk";

import type { CellGhostGroup, GhostStatus, MapGhosts, ObjectGhost } from "./ghosts.ts";

/** The fields every item has. */
interface ItemCommon {
  /** The item's key, stable while its suggestions stay. */
  readonly key: string;
  /** Whether it waits for a decision or is outdated. */
  readonly status: GhostStatus;
  /** The agent, with the person it acts for. */
  readonly agent: AgentReference;
  /** The agent's one-line reason, or `null`. */
  readonly reason: string | null;
  /** The tool call it came from. */
  readonly callId: string;
  /** When it was proposed, as an ISO 8601 instant. */
  readonly created: string;
  /** The ids of its suggestions: one per chunk for cells, one otherwise. */
  readonly ids: readonly string[];
}

/** Cells one tool call proposed for one layer. */
export interface CellsItem extends ItemCommon {
  /** The kind. */
  readonly kind: "cells";
  /** The layer. */
  readonly layerId: string;
  /** The cells. */
  readonly group: CellGhostGroup;
}

/** One object proposed to be added, changed, moved or removed. */
export interface ObjectItem extends ItemCommon {
  /** The kind. */
  readonly kind: "object";
  /** The layer. */
  readonly layerId: string;
  /** The proposal. */
  readonly ghost: ObjectGhost;
}

/** A change of the map as a document: a new name, another folder, or its removal. */
export interface DocumentItem extends ItemCommon {
  /** The kind. */
  readonly kind: "document";
  /** The map itself has no layer. */
  readonly layerId: null;
  /** The suggestion. */
  readonly suggestion: DocumentSuggestion;
}

/** What a person decides at once. */
export type ReviewItem = CellsItem | ObjectItem | DocumentItem;

/** The items of one tool call, as a run of an agent's work. */
export interface ReviewRun {
  /** The tool call. */
  readonly callId: string;
  /** The agent. */
  readonly agent: AgentReference;
  /** The reason of its first item that has one, or `null`. */
  readonly reason: string | null;
  /** Its items, in review order. */
  readonly items: readonly ReviewItem[];
  /** How many of them wait for a decision. */
  readonly open: number;
}

/**
 * Returns the items to review on a map, in the order a person steps through them: changes of the map as a document
 * first, then by when they were proposed, then by the layers' order from the top, as the layers panel lists them.
 *
 * @param ghosts - the map's ghosts
 * @param suggestions - the map's open and outdated suggestions, for the changes of the map as a document
 * @param documentId - the map
 * @param layerOrder - the layers' ids, topmost first
 * @returns the items
 */
export function reviewItemsOf(ghosts: MapGhosts, suggestions: readonly Suggestion[], documentId: string, layerOrder: readonly string[]): ReviewItem[] {
  const items: ReviewItem[] = [];
  for (const suggestion of suggestions) {
    if (suggestion.kind !== "DOCUMENT" || suggestion.documentId !== documentId || (suggestion.status !== "OPEN" && suggestion.status !== "STALE")) {
      continue;
    }
    items.push({
      kind: "document",
      key: `document:${suggestion.id}`,
      status: suggestion.status,
      agent: suggestion.agent,
      reason: suggestion.reason,
      callId: suggestion.callId,
      created: suggestion.created,
      ids: [suggestion.id],
      layerId: null,
      suggestion,
    });
  }
  for (const [layerId, layer] of ghosts.layers) {
    for (const group of layer.cells) {
      items.push({
        kind: "cells",
        key: `cells:${layerId}:${group.callId}:${group.status}`,
        status: group.status,
        agent: group.agent,
        reason: group.reason,
        callId: group.callId,
        created: group.created,
        ids: group.suggestionIds,
        layerId,
        group,
      });
    }
    for (const ghost of layer.objects) {
      items.push({
        kind: "object",
        key: `object:${ghost.suggestionId}`,
        status: ghost.status,
        agent: ghost.agent,
        reason: ghost.reason,
        callId: ghost.callId,
        created: ghost.created,
        ids: [ghost.suggestionId],
        layerId,
        ghost,
      });
    }
  }
  const rank = new Map(layerOrder.map((id, index) => [id, index]));
  const layerRank = (item: ReviewItem): number => (item.layerId === null ? -1 : (rank.get(item.layerId) ?? layerOrder.length));
  return items.sort(
    (a, b) =>
      Number(a.kind !== "document") - Number(b.kind !== "document") || (a.created < b.created ? -1 : a.created > b.created ? 1 : 0) || layerRank(a) - layerRank(b) || (a.key < b.key ? -1 : a.key > b.key ? 1 : 0),
  );
}

/**
 * Returns the item a step away from another, round the end.
 *
 * @param items - the items
 * @param key - the item stepped from, or `null` to start at the first (forward) or the last (back)
 * @param step - 1 for the next, -1 for the previous
 * @returns the item's key, or `null` without items
 */
export function stepFrom(items: readonly ReviewItem[], key: string | null, step: 1 | -1): string | null {
  if (items.length === 0) {
    return null;
  }
  const index = key === null ? -1 : items.findIndex((item) => item.key === key);
  if (index === -1) {
    return (step === 1 ? items[0] : items[items.length - 1])?.key ?? null;
  }
  return items[(index + step + items.length) % items.length]?.key ?? null;
}

/**
 * Returns the item to show after the shown one was decided and is gone: the one that took its place in the order, or
 * the last when it was the last.
 *
 * @param before - the items before the decision
 * @param after - the items after it
 * @param key - the decided item
 * @returns the key to show, or `null` when none is left
 */
export function successorOf(before: readonly ReviewItem[], after: readonly ReviewItem[], key: string): string | null {
  if (after.some((item) => item.key === key)) {
    return key;
  }
  if (after.length === 0) {
    return null;
  }
  const remaining = new Set(after.map((item) => item.key));
  const index = before.findIndex((item) => item.key === key);
  for (let at = index + 1; at < before.length; at++) {
    const candidate = before[at];
    if (candidate !== undefined && remaining.has(candidate.key)) {
      return candidate.key;
    }
  }
  // Nothing after it is left; anything new comes at the end, so the person goes on there.
  const known = new Set(before.map((item) => item.key));
  const fresh = after.find((item) => !known.has(item.key));
  return (fresh ?? after[after.length - 1])?.key ?? null;
}

/**
 * Groups items into the runs of the tool calls they came from, in the order of their first item.
 *
 * @param items - the items, in review order
 * @returns the runs
 */
export function runsOf(items: readonly ReviewItem[]): ReviewRun[] {
  const runs = new Map<string, { agent: AgentReference; reason: string | null; items: ReviewItem[] }>();
  for (const item of items) {
    const run = runs.get(item.callId);
    if (run === undefined) {
      runs.set(item.callId, { agent: item.agent, reason: item.reason, items: [item] });
    } else {
      run.items.push(item);
      run.reason ??= item.reason;
    }
  }
  return [...runs].map(([callId, run]) => ({ callId, agent: run.agent, reason: run.reason, items: run.items, open: run.items.filter((item) => item.status === "OPEN").length }));
}

/** What became of deciding one item or a run. */
export interface DecisionSummary {
  /** The suggestions applied. */
  readonly accepted: number;
  /** The suggestions that turned out outdated and were not applied. */
  readonly stale: number;
  /** The reasons the server gave for refusing, once each. */
  readonly refused: readonly string[];
}

/**
 * Sums up what became of accepting suggestions.
 *
 * @param outcomes - what became of each
 * @returns the summary
 */
export function summaryOf(outcomes: readonly SuggestionAcceptance[]): DecisionSummary {
  let accepted = 0;
  let stale = 0;
  const refused = new Set<string>();
  for (const outcome of outcomes) {
    if (outcome.status === "accepted") {
      accepted++;
    } else if (outcome.status === "stale") {
      stale++;
    } else {
      refused.add(outcome.reason);
    }
  }
  return { accepted, stale, refused: [...refused] };
}

/**
 * Returns whether a cells item proposes something for a cell.
 *
 * @param item - the item
 * @param cell - the cell, in the layer's coordinates
 * @returns `true` when one of its cells is that one
 */
export function proposesCell(item: CellsItem, cell: { readonly x: number; readonly y: number }): boolean {
  return item.group.cells.some((candidate) => candidate.x === cell.x && candidate.y === cell.y);
}
