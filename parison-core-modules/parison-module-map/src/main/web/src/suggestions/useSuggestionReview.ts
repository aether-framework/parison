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
 * The review of a map's suggestions as the map view holds it: which item is looked at, stepping between items, and
 * deciding them, with what became of each decision said in words.
 *
 * @packageDocumentation
 */

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";

import { actorName, useToast, useViewState } from "@parison/module-sdk";
import type { AgentReference, Suggestion, SuggestionAcceptance, SuggestionsView } from "@parison/module-sdk";

import type { MapT } from "../messages.ts";
import type { MapHeadJson } from "../model/head.ts";
import { walkLayers } from "../model/head.ts";
import { mapObjectOf } from "../model/objects.ts";
import type { WorldRect } from "../render/paintTypes.ts";
import type { MapGeometry } from "../render/orientation.ts";
import type { MapPainter } from "../render/paintTypes.ts";
import type { LayerPlacement } from "../render/geometry.ts";
import { objectSpaceOf } from "../edit/objects/shapes.ts";
import type { MapStage } from "../view/canvas/stage.ts";
import type { LayerContentStore } from "../view/content.ts";
import { layerName } from "../view/inspector/describe.ts";
import type { MapGhosts } from "./ghosts.ts";
import { ghostGrid } from "./ghostOverlay.ts";
import { outlineOf } from "./outline.ts";
import { reviewItemsOf, runsOf, stepFrom, successorOf, summaryOf } from "./review.ts";
import type { ReviewItem, ReviewRun } from "./review.ts";

/** The id of the overlay that marks the item looked at. */
export const FOCUS_OVERLAY = "core.map.suggestion-focus";

/** What the map view offers for reviewing suggestions. */
export interface SuggestionReview {
  /** Whether the suggestions are known; `off` where the host has none. */
  readonly status: SuggestionsView["status"];
  /** The items, in review order. */
  readonly items: readonly ReviewItem[];
  /** The items by tool call. */
  readonly runs: readonly ReviewRun[];
  /** How many items are outdated. */
  readonly outdated: number;
  /** The item looked at, or `null`. */
  readonly focused: ReviewItem | null;
  /** Whether a decision is being made; the actions wait for it. */
  readonly busy: boolean;
  /** What became of the last decision, in words, or empty. */
  readonly said: string;
  /**
   * Looks at an item, bringing it into view on the map.
   *
   * @param key - the item's key, or `null` to stop looking
   */
  readonly focus: (key: string | null) => void;
  /**
   * Looks at the next or the previous item, round the end.
   *
   * @param step - 1 for the next, -1 for the previous
   */
  readonly step: (step: 1 | -1) => void;
  /**
   * Accepts an item: each of its suggestions on its own.
   *
   * @param item - the item
   * @returns a promise that settles when it is decided
   */
  readonly accept: (item: ReviewItem) => Promise<void>;
  /**
   * Rejects an item.
   *
   * @param item - the item
   * @returns a promise that settles when it is decided
   */
  readonly reject: (item: ReviewItem) => Promise<void>;
  /**
   * Accepts every open suggestion of a tool call on this map.
   *
   * @param callId - the tool call
   * @returns a promise that settles when it is decided
   */
  readonly acceptRun: (callId: string) => Promise<void>;
  /**
   * Rejects every outdated suggestion of the map at once.
   *
   * @returns a promise that settles when they are gone
   */
  readonly clearOutdated: () => Promise<void>;
  /**
   * Says what an item proposes, naming the agent and the person it acts for.
   *
   * @param item - the item
   * @returns the words
   */
  readonly describe: (item: ReviewItem) => string;
  /**
   * Says what an item proposes without naming the agent, for a list under a heading that names it.
   *
   * @param item - the item
   * @returns the words
   */
  readonly summarize: (item: ReviewItem) => string;
  /**
   * Names an agent with the person it acts for.
   *
   * @param agent - the agent
   * @returns the name
   */
  readonly agentName: (agent: AgentReference) => string;
  /**
   * Returns why an item does not show on the map, or `null` while it shows.
   *
   * @param item - the item
   * @returns the words, or `null`
   */
  readonly hiddenWhy: (item: ReviewItem) => string | null;
}

/** The review, for the panels and the map's keys; `null` outside a map view. */
export const SuggestionReviewContext = createContext<SuggestionReview | null>(null);

/**
 * Returns the map view's review of suggestions.
 *
 * @returns the review, or `null` outside a map view
 */
export function useSuggestionReview(): SuggestionReview | null {
  return useContext(SuggestionReviewContext);
}

/** What the review is made from. */
export interface SuggestionReviewOptions {
  /** The map's suggestions, as `useSuggestions` gives them. */
  readonly view: SuggestionsView;
  /** The map's ghosts. */
  readonly ghosts: MapGhosts;
  /** The map's id. */
  readonly documentId: string;
  /** The map's head. */
  readonly head: MapHeadJson;
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The loaded content, for where an object stands. */
  readonly content: LayerContentStore;
  /** The stage. */
  readonly stage: MapStage;
  /** How each layer is moved. */
  readonly placements: ReadonlyMap<string, LayerPlacement>;
  /** The layers that show. */
  readonly shown: ReadonlySet<string>;
  /** Whether suggestions show on the map. */
  readonly ghostsShown: boolean;
  /** The strings. */
  readonly t: MapT;
  /** The interface language. */
  readonly language: string;
}

/**
 * Returns where an item lies on the map, in world pixels of its layer, or `null` for a change of the map as a whole
 * or an object not loaded.
 *
 * @param item - the item
 * @param geometry - the map's geometry
 * @param content - the loaded content
 * @param head - the map's head
 * @returns the rectangle
 */
export function itemBounds(item: ReviewItem, geometry: MapGeometry, content: LayerContentStore, head: MapHeadJson): WorldRect | null {
  if (item.kind === "document") {
    return null;
  }
  if (item.kind === "cells") {
    const layer = walkLayers(head.layers).find((entry) => entry.layer.id === item.layerId)?.layer;
    const subdivision = layer?.kind === "data" ? (layer.spec?.subdivision ?? 1) : 1;
    const grid = ghostGrid(geometry, subdivision);
    if (grid === null || item.group.cells.length === 0) {
      return null;
    }
    let x0 = Infinity;
    let y0 = Infinity;
    let x1 = -Infinity;
    let y1 = -Infinity;
    for (const cell of item.group.cells) {
      const rect = grid.rect(cell.x, cell.y);
      x0 = Math.min(x0, rect.x);
      y0 = Math.min(y0, rect.y);
      x1 = Math.max(x1, rect.x + rect.width);
      y1 = Math.max(y1, rect.y + rect.height);
    }
    return { x: x0, y: y0, width: x1 - x0, height: y1 - y0 };
  }
  const space = objectSpaceOf(geometry);
  const current = content.objects(item.layerId).get(item.ghost.objectId);
  const fields = item.ghost.fields;
  const proposed = item.ghost.op === "objects.create" ? mapObjectOf(item.ghost.objectId, { ...fields }) : null;
  const x = proposed?.x ?? (typeof fields.x === "number" ? fields.x : current?.x);
  const y = proposed?.y ?? (typeof fields.y === "number" ? fields.y : current?.y);
  if (x === undefined || y === undefined) {
    return null;
  }
  const at = space.toWorld({ x, y });
  const width = Math.max(proposed?.width ?? current?.width ?? 0, geometry.cellWidth);
  const height = Math.max(proposed?.height ?? current?.height ?? 0, geometry.cellHeight);
  return { x: at.x, y: at.y - (current?.gid !== undefined && current.gid !== 0 ? height : 0), width, height };
}

/**
 * Keeps the review of a map's suggestions: the items in order, the one looked at (kept with the view), and the
 * decisions.
 *
 * @remarks
 * After a decision the item goes from the list once the host has read the suggestions again; the review then looks at
 * the item that took its place, so a person works through a list by accepting or rejecting alone. Every decision says
 * what became of it: how many changes were applied, how many had become outdated meanwhile, and why the server refused
 * one, if it did.
 *
 * @param options - the suggestions, the map and the stage
 * @returns the review
 */
export function useSuggestionReviewState(options: SuggestionReviewOptions): SuggestionReview {
  const { view, ghosts, documentId, head, geometry, content, stage, placements, shown, ghostsShown, t, language } = options;
  const toast = useToast();
  const [focusedKey, setFocusedKey] = useViewState<string | null>("suggestionFocus", null);
  const [busy, setBusy] = useState(false);
  const [said, setSaid] = useState("");
  const layerOrder = useMemo(() => walkLayers(head.layers).map((entry) => entry.layer.id), [head.layers]);
  const all = useMemo<readonly Suggestion[]>(() => [...view.open, ...view.stale], [view.open, view.stale]);
  // Stepping follows the list beside the map: run by run, each in review order.
  const items = useMemo(() => runsOf(reviewItemsOf(ghosts, all, documentId, layerOrder)).flatMap((run) => run.items), [ghosts, all, documentId, layerOrder]);
  const runs = useMemo(() => runsOf(items), [items]);
  const outdated = useMemo(() => items.filter((item) => item.status === "STALE").reduce((sum, item) => sum + item.ids.length, 0), [items]);

  // An item that was decided gives way to the one that took its place.
  const previous = useRef(items);
  useEffect(() => {
    const before = previous.current;
    previous.current = items;
    if (focusedKey !== null && !items.some((item) => item.key === focusedKey)) {
      setFocusedKey(before.some((item) => item.key === focusedKey) ? successorOf(before, items, focusedKey) : null);
    }
  }, [items, focusedKey, setFocusedKey]);
  const focused = useMemo(() => items.find((item) => item.key === focusedKey) ?? null, [items, focusedKey]);
  const focusedNow = useRef<ReviewItem | null>(focused);
  useEffect(() => {
    focusedNow.current = focused;
  }, [focused]);

  const agentName = useCallback(
    (agent: AgentReference) => actorName({ displayName: agent.personName, agent: { name: agent.name, ownParticipant: agent.ownParticipant } }, language),
    [language],
  );
  const layerWords = useCallback(
    (layerId: string): string => {
      const layer = walkLayers(head.layers).find((entry) => entry.layer.id === layerId)?.layer;
      return layer === undefined ? layerId : layerName(t, layer);
    },
    [head.layers, t],
  );
  const describe = useCallback(
    (item: ReviewItem): string => {
      const agent = agentName(item.agent);
      if (item.kind === "cells") {
        return t("review.cells", { agent, count: item.group.cells.length, layer: layerWords(item.layerId) });
      }
      if (item.kind === "object") {
        const ghost = item.ghost;
        const current = content.objects(item.layerId).get(ghost.objectId);
        const name = (ghost.op === "objects.create" && typeof ghost.fields.name === "string" && ghost.fields.name !== "" ? ghost.fields.name : current?.name) ?? t("suggestions.unnamedObject");
        const op = ghost.op === "objects.create" ? "create" : ghost.op === "objects.update" ? "update" : ghost.op === "objects.move" ? "move" : "delete";
        return t(`suggestions.object.${op}`, { agent, layer: layerWords(item.layerId), object: name });
      }
      const proposed = item.suggestion.proposed as { readonly name?: unknown };
      const action = item.suggestion.target.action;
      return action === "rename"
        ? t("review.document.rename", { agent, name: typeof proposed.name === "string" ? proposed.name : "" })
        : t(`review.document.${action}`, { agent, name: "" });
    },
    [agentName, layerWords, content, t],
  );
  const summarize = useCallback(
    (item: ReviewItem): string => {
      if (item.kind === "cells") {
        return t("review.short.cells", { count: item.group.cells.length, layer: layerWords(item.layerId) });
      }
      if (item.kind === "object") {
        const ghost = item.ghost;
        const current = content.objects(item.layerId).get(ghost.objectId);
        const name = (ghost.op === "objects.create" && typeof ghost.fields.name === "string" && ghost.fields.name !== "" ? ghost.fields.name : current?.name) ?? t("suggestions.unnamedObject");
        const op = ghost.op === "objects.create" ? "create" : ghost.op === "objects.update" ? "update" : ghost.op === "objects.move" ? "move" : "delete";
        return t(`review.short.${op}`, { layer: layerWords(item.layerId), object: name });
      }
      const proposed = item.suggestion.proposed as { readonly name?: unknown };
      const action = item.suggestion.target.action;
      return action === "rename"
        ? t("review.short.rename", { name: typeof proposed.name === "string" ? proposed.name : "" })
        : t(action === "delete" ? "review.short.deleteMap" : action === "move" ? "review.short.moveMap" : "review.short.createDocument");
    },
    [layerWords, content, t],
  );
  const hiddenWhy = useCallback(
    (item: ReviewItem): string | null => {
      if (item.layerId === null) {
        return null;
      }
      if (!ghostsShown) {
        return t("review.hiddenAll");
      }
      return shown.has(item.layerId) ? null : t("review.hiddenLayer", { layer: layerWords(item.layerId) });
    },
    [ghostsShown, shown, layerWords, t],
  );

  // The item looked at is brought into view, as its layer shows it.
  const bounds = useMemo(() => (focused === null ? null : itemBounds(focused, geometry, content, head)), [focused, geometry, content, head]);
  const framedKey = useRef<string | null>(null);
  useEffect(() => {
    if (focused === null || bounds === null) {
      framedKey.current = null;
      return;
    }
    if (framedKey.current === focused.key) {
      return;
    }
    framedKey.current = focused.key;
    const placement = focused.layerId === null ? undefined : placements.get(focused.layerId);
    const box = { ...bounds, x: bounds.x + (placement?.offsetX ?? 0), y: bounds.y + (placement?.offsetY ?? 0) };
    // The map moves only as far as it must: not at all for a proposal in view, to it at the same zoom when it fits,
    // and out only for one larger than the view.
    const seen = stage.visibleRect();
    const zoom = stage.camera?.zoom ?? 1;
    if (seen !== null && box.x >= seen.x && box.y >= seen.y && box.x + box.width <= seen.x + seen.width && box.y + box.height <= seen.y + seen.height) {
      return;
    }
    if (seen !== null && box.width <= seen.width * 0.8 && box.height <= seen.height * 0.6) {
      stage.centerOn({ x: box.x + box.width / 2, y: box.y + box.height / 2 }, zoom);
    } else {
      stage.frame(box);
    }
  }, [focused, bounds, placements, stage]);

  // The item looked at is marked on the map in the color of "here", over its ghost.
  useEffect(() => {
    if (focused === null || focused.layerId === null || bounds === null || !ghostsShown) {
      return undefined;
    }
    const item = focused;
    const layerId = focused.layerId;
    const description = describe(item);
    let loops: { readonly x: number; readonly y: number }[][] | null = null;
    if (item.kind === "cells") {
      const layer = walkLayers(head.layers).find((entry) => entry.layer.id === layerId)?.layer;
      const grid = ghostGrid(geometry, layer?.kind === "data" ? (layer.spec?.subdivision ?? 1) : 1);
      loops = grid === null ? null : outlineOf(grid, item.group.cells);
    }
    const box = bounds;
    return stage.setOverlay({
      id: FOCUS_OVERLAY,
      layer: layerId,
      pending: true,
      front: true,
      drawChunk(painter: MapPainter, tile) {
        const near = box.x <= tile.x + tile.width + 8 && tile.x <= box.x + box.width + 8 && box.y <= tile.y + tile.height + 8 && tile.y <= box.y + box.height + 8;
        if (!near) {
          return;
        }
        const shapes = loops ?? [
          [
            { x: box.x - 3, y: box.y - 3 },
            { x: box.x + box.width + 3, y: box.y - 3 },
            { x: box.x + box.width + 3, y: box.y + box.height + 3 },
            { x: box.x - 3, y: box.y + box.height + 3 },
          ],
        ];
        for (const loop of shapes) {
          if (loop.length >= 3) {
            painter.polygon(loop, { stroke: "paper", lineWidth: 6, opacity: 0.8, description });
            painter.polygon(loop, { stroke: "accent", lineWidth: 3, description });
          }
        }
      },
    });
  }, [focused, bounds, ghostsShown, describe, head.layers, geometry, stage]);

  const focus = useCallback((key: string | null) => {
    framedKey.current = null;
    setFocusedKey(key);
  }, [setFocusedKey]);
  const step = useCallback((direction: 1 | -1) => focus(stepFrom(items, focusedKey, direction)), [focus, items, focusedKey]);

  const run = useCallback(
    async (decide: () => Promise<string>): Promise<void> => {
      if (busy) {
        return;
      }
      setBusy(true);
      setSaid("");
      try {
        const words = await decide();
        setSaid(words);
      } catch {
        const words = t("review.failed");
        setSaid(words);
        toast({ kind: "error", message: words });
      } finally {
        setBusy(false);
      }
    },
    [busy, t, toast],
  );
  const wordsOf = useCallback(
    (outcomes: readonly SuggestionAcceptance[]): string => {
      const summary = summaryOf(outcomes);
      const parts: string[] = [];
      if (summary.accepted > 0) {
        parts.push(t("review.accepted", { count: summary.accepted }));
      }
      if (summary.stale > 0) {
        parts.push(t("review.staleAfter", { count: summary.stale }));
      }
      for (const reason of summary.refused) {
        parts.push(t("review.refused", { reason }));
      }
      // The bar over the map says it where the eyes are; without it, a toast does.
      if ((summary.refused.length > 0 || summary.stale > 0) && focusedNow.current === null) {
        toast({ kind: summary.refused.length > 0 ? "error" : "info", message: parts.join(" ") });
      }
      return parts.join(" ");
    },
    [t, toast],
  );
  const accept = useCallback(
    (item: ReviewItem) => run(async () => wordsOf(await Promise.all(item.ids.map((id) => view.accept(id))))),
    [run, wordsOf, view],
  );
  const reject = useCallback(
    (item: ReviewItem) =>
      run(async () => {
        await Promise.all(item.ids.map((id) => view.reject(id)));
        return t("review.rejected");
      }),
    [run, view, t],
  );
  const acceptRun = useCallback(
    (callId: string) => run(async () => wordsOf(Object.values(await view.acceptAll(callId)))),
    [run, wordsOf, view],
  );
  const clearOutdated = useCallback(
    () =>
      run(async () => {
        const count = await view.clearStale();
        return t("review.cleared", { count });
      }),
    [run, view, t],
  );

  return useMemo(
    () => ({ status: view.status, items, runs, outdated, focused, busy, said, focus, step, accept, reject, acceptRun, clearOutdated, describe, summarize, agentName, hiddenWhy }),
    [view.status, items, runs, outdated, focused, busy, said, focus, step, accept, reject, acceptRun, clearOutdated, describe, summarize, agentName, hiddenWhy],
  );
}
