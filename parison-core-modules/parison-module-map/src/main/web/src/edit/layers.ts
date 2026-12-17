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
 * Managing the map's layers in the map itself, as Tiled does: adding tile, object, image and group layers, renaming,
 * duplicating, deleting, moving them into and out of groups, and changing a layer's settings, for everyone.
 *
 * @remarks
 * Every action changes the map's head through the view's parts store, so it is saved, merged and, where two people
 * changed the same setting or one deleted what the other changed, held for a decision like every other change of the
 * head. Every action is one step of the person's undo, in order with their strokes and object edits; taking a step
 * back leaves alone what someone else changed since and says so, so an undo never takes another person's change with
 * it.
 *
 * A head the server refuses is never put back as a whole, since it holds other people's changes too. A deleted layer
 * whose objects documents use comes back alone, by the parts store, and the person is told which documents need it.
 * Any other refusal keeps every change here, unsaved, and says so: taking the refused one back saves the rest. Only a
 * lock goes back by itself.
 *
 * Deleting a layer removes it from the head only: its cells and objects stay stored with its id, so an undo, or
 * anyone who brings it back, has them again.
 *
 * @packageDocumentation
 */

import { stableId, useHostClock, useLiveSteps, useModuleParts, useToast } from "@parison/module-sdk";
import type { DocumentParts, LiveStep } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useRef } from "react";

import { MAP } from "../documents.ts";
import { messages } from "../messages.ts";
import type { MapT } from "../messages.ts";
import { allLayers, copyLayer, copyParts, countOfKind, findLayer, insertLayer, loweredPlace, moveLayer, newLayer, nextTmxId, placeAgain, raisedPlace, removeLayer, restoreLayer, sameLayer, setLayerFields } from "./layerOps.ts";
import type { FoundLayer, LayerPlace, NewLayerKind } from "./layerOps.ts";

/** The settings of a layer a person changes, by the names the server stores them under. */
export interface LayerFields {
  /** The name. */
  readonly name?: string;
  /** The class. */
  readonly className?: string;
  /** Whether the map shows it. */
  readonly visible?: boolean;
  /** Whether it is locked against edits. */
  readonly locked?: boolean;
  /** Its opacity, 0 to 1. */
  readonly opacity?: number;
  /** Its offset across, in pixels. */
  readonly offsetX?: number;
  /** Its offset down, in pixels. */
  readonly offsetY?: number;
  /** Its parallax across. */
  readonly parallaxX?: number;
  /** Its parallax down. */
  readonly parallaxY?: number;
  /** Its tint as `#AARRGGBB`, or `null` for none. */
  readonly tintColor?: string | null;
}

/** What {@link useLayerActions} gives the view; every function answers `false` when nothing was done. */
export interface LayerActions {
  /** Whether this person may change the layers here: they may edit, and this tab writes. */
  readonly canEdit: boolean;
  /** Whether a change of the head waits for the server. */
  readonly pending: boolean;
  /**
   * Adds an empty layer above another, in its group, as Tiled does, named as Tiled names it ("Tile Layer 3").
   *
   * @param kind - the kind
   * @param above - the layer it goes above, or `null` for the top of the map
   * @returns the new layer's id, or `null`
   */
  readonly add: (kind: NewLayerKind, above: string | null) => string | null;
  /**
   * Changes settings of a layer, as one step.
   *
   * @param layerId - the layer
   * @param fields - the settings and their new values
   * @returns whether anything changed
   */
  readonly set: (layerId: string, fields: LayerFields) => boolean;
  /**
   * Deletes a layer, a group with what it holds; its content stays stored for an undo.
   *
   * @param layerId - the layer
   * @returns whether it was deleted
   */
  readonly remove: (layerId: string) => boolean;
  /**
   * Moves a layer to a place, into or out of groups.
   *
   * @param layerId - the layer
   * @param place - where it goes, its index counted without the layer itself
   * @returns whether it moved
   */
  readonly move: (layerId: string, place: LayerPlace) => boolean;
  /**
   * Raises a layer one step, into a group above it or out of the top of its group, as Tiled's Ctrl+Shift+Up.
   *
   * @param layerId - the layer
   * @returns whether it moved
   */
  readonly raise: (layerId: string) => boolean;
  /**
   * Lowers a layer one step, as Tiled's Ctrl+Shift+Down.
   *
   * @param layerId - the layer
   * @returns whether it moved
   */
  readonly lower: (layerId: string) => boolean;
  /**
   * Puts a layer into a new group at its place, as Tiled's "Group Layers".
   *
   * @param layerId - the layer
   * @returns the group's id, or `null`
   */
  readonly group: (layerId: string) => string | null;
  /**
   * Takes the layers out of a group, where the group was, and deletes it, as Tiled's "Ungroup Layers".
   *
   * @param groupId - the group
   * @returns whether it was ungrouped
   */
  readonly ungroup: (groupId: string) => boolean;
  /**
   * Duplicates a layer above itself with its cells or objects, as Tiled's "Duplicate Layers" (Ctrl+Shift+D).
   *
   * @param layerId - the layer
   * @returns the copy's id once its content is read, or `null`
   */
  readonly duplicate: (layerId: string) => Promise<string | null>;
  /**
   * Brings back a layer someone deleted, as it was, at its place: right above the layer that was below it.
   *
   * @param layer - the layer as stored before it was deleted
   * @param place - where it was
   * @param below - the layer that was right below it, or `null`
   * @returns whether it came back; `false` when the map has it already
   */
  readonly restore: (layer: Readonly<Record<string, unknown>>, place: LayerPlace, below: string | null) => boolean;
}

/** What the view tells the actions, besides the parts store. */
export interface LayerActionsOptions {
  /** Whether the person may edit the map in this view. */
  readonly canEdit: boolean;
  /** The active layer. */
  readonly activeLayer: string | null;
  /**
   * Makes a layer the active one.
   *
   * @param layerId - the layer, or `null`
   */
  readonly setActiveLayer: (layerId: string | null) => void;
  /**
   * Says something to screen readers.
   *
   * @param words - the words
   */
  readonly announce: (words: string) => void;
  /**
   * Hears of the layers this person deleted, a group's layers included, so their disappearance is not taken for
   * someone else's deletion.
   *
   * @param layerIds - the layers
   */
  readonly onRemoved?: (layerIds: readonly string[]) => void;
  /**
   * Hears of the layers this person put back (an undo of their deletion, or bringing a layer back), so their return
   * is not taken for someone else's.
   *
   * @param layerIds - the layers
   */
  readonly onRestored?: (layerIds: readonly string[]) => void;
}

/** How many layers or documents a message names before it only counts the rest. */
const NAMES_IN_MESSAGE = 3;

/** The most parts one duplicate copies; a larger layer is refused with a sentence. */
export const DUPLICATE_PART_LIMIT = 1024;

/**
 * The values of settings a stored layer may leave out, as the head's reader fills them in, so that taking a change
 * back writes the value the layer showed rather than removing a member the server's codec requires.
 */
const SETTING_DEFAULTS: Readonly<Record<string, unknown>> = { name: "", className: "", visible: true, locked: false, opacity: 1, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 };

/** The part kinds that hold a layer's content, by the layer's stored kind. */
const CONTENT_KINDS: Readonly<Record<string, string>> = { TILES: "tiles", DATA: "data", OBJECTS: "objects" };

/**
 * Returns the name a layer is shown with in sentences.
 *
 * @param t - the texts
 * @param layer - the stored layer
 * @returns its name, or the words for an unnamed layer
 */
function nameOf(t: MapT, layer: FoundLayer["layer"] | undefined): string {
  const name = layer?.["name"];
  return typeof name === "string" && name !== "" ? name : t("layers.unnamed");
}

/**
 * Lists names in a sentence, the first ones by name and the rest by number.
 *
 * @param t - the texts
 * @param names - the names
 * @returns the list
 */
function listed(t: MapT, names: readonly string[]): string {
  const shown = names.slice(0, NAMES_IN_MESSAGE).join(t("layers.listSeparator"));
  return names.length <= NAMES_IN_MESSAGE ? shown : t("layerEdit.andMore", { names: shown, count: names.length - NAMES_IN_MESSAGE });
}

/**
 * Returns the id of the layer right below another in its list, to find its place again after others moved.
 *
 * @param head - the head as stored
 * @param place - the place
 * @returns the id of the layer below, or `null` at the bottom
 */
export function belowOf(head: unknown, place: LayerPlace): string | null {
  const list = allLayers(head).filter((entry) => entry.place.parent === place.parent);
  const below = list.find((entry) => entry.place.index === place.index - 1);
  const id = below?.layer["id"];
  return typeof id === "string" ? id : null;
}

/**
 * Returns the layer that becomes active when one goes: the one below it in the panel, else the one above, else its
 * group.
 *
 * @param head - the head as stored, with the layer still in it
 * @param layerId - the layer that goes
 * @returns the neighbor's id, or `null`
 */
export function neighborOf(head: unknown, layerId: string): string | null {
  const found = findLayer(head, layerId);
  if (found === null) {
    return null;
  }
  const siblings = allLayers(head).filter((entry) => entry.place.parent === found.place.parent);
  const pick = siblings.find((entry) => entry.place.index === found.place.index - 1) ?? siblings.find((entry) => entry.place.index === found.place.index + 1);
  const id = pick?.layer["id"];
  return typeof id === "string" ? id : found.place.parent;
}

/**
 * The actions on the map's layers, written into its head for everyone.
 *
 * @param parts - the view's document in parts
 * @param documentId - the map document's id, to read the content a duplicate copies
 * @param options - permissions, the active layer and the live region
 * @returns the actions
 */
export function useLayerActions(parts: DocumentParts<unknown, never>, documentId: string, options: LayerActionsOptions): LayerActions {
  const t = messages.useT();
  const toast = useToast();
  const record = useLiveSteps();
  const { read, keys } = useModuleParts(MAP);
  const { editHead } = parts;
  const canEdit = options.canEdit && parts.writer === "here";
  const latest = useRef(options);
  const headRef = useRef(parts.head);
  const partsRef = useRef(parts);
  const clock = useHostClock();
  // Whether a layer change of this person waits to be saved, so a refusal of the head concerns it.
  const changed = useRef(false);
  // The last change while it is a lock: refused, that one setting goes back by itself, since a lock that only seems to
  // hold is worse than none.
  const lock = useRef<{ readonly layerId: string; readonly name: string; readonly before: unknown; readonly after: unknown } | null>(null);
  useEffect(() => {
    latest.current = options;
    headRef.current = parts.head;
    partsRef.current = parts;
  });

  const pending = parts.dirtyKeys.includes("@head");
  const refusal = parts.rejected.get("@head") ?? null;
  useEffect(() => {
    if (!pending) {
      changed.current = false;
      lock.current = null;
      return;
    }
    if (refusal === null || !changed.current) {
      return;
    }
    const refused = lock.current;
    lock.current = null;
    if (refused === null) {
      toast({ kind: "error", message: t("layerEdit.notSaved", { reason: refusal }) });
      return;
    }
    editHead((head) => {
      const found = findLayer(head, refused.layerId);
      return found === null || !sameLayer(found.layer["locked"], refused.after) ? head : (setLayerFields(head, refused.layerId, { locked: refused.before }) ?? head);
    });
    toast({ kind: "error", message: t("edit.lock.refused", { layer: refused.name, reason: refusal }) });
  }, [pending, refusal, editHead, toast, t]);

  const { onLayersKept } = parts;
  useEffect(
    () =>
      onLayersKept((layers) => {
        latest.current.onRestored?.(layers.map((layer) => layer.id));
        const users = new Map(layers.flatMap((layer) => layer.documents).map((each) => [each.id, each.id === documentId ? t("layerEdit.inUse.thisMap", { name: each.name }) : each.name]));
        const layer = listed(t, layers.map((each) => nameOf(t, each.content as FoundLayer["layer"])));
        toast({
          kind: "info",
          message: users.size === 0 ? t("layerEdit.keptPlain", { count: layers.length, layer }) : t("layerEdit.kept", { count: layers.length, layer, documents: listed(t, [...users.values()]) }),
        });
      }),
    [onLayersKept, toast, t, documentId],
  );

  /**
   * Changes the head with one computed change.
   *
   * @param compute - computes the new head, or `null` when there is nothing to do
   * @returns the result of the change, or `null` when nothing changed
   */
  const change = useCallback(
    <R>(compute: (head: unknown) => { readonly head: unknown; readonly result: R } | null): R | null => {
      let outcome: { readonly head: unknown; readonly result: R } | null = null;
      const taken = editHead((head) => {
        outcome = compute(head);
        return outcome === null ? head : outcome.head;
      });
      if (!taken) {
        toast({ kind: "error", message: t("layerEdit.notNow") });
        return null;
      }
      if (outcome === null) {
        return null;
      }
      changed.current = true;
      lock.current = null;
      return (outcome as { readonly result: R }).result;
    },
    [editHead, toast, t],
  );

  /** Tells that a step found someone else's change and left it. */
  const skipped = useCallback((name: string) => toast({ kind: "info", message: t("layerEdit.undoSkipped", { layer: name }) }), [toast, t]);

  // The steps, each taking itself back and returning the step that brings it back again.
  const steps = useMemo(() => {
    const fieldsStep = (layerId: string, name: string, before: Readonly<Record<string, unknown>>, after: Readonly<Record<string, unknown>>, label: string): LiveStep => ({
      label,
      revert: () => {
        const back: Record<string, unknown> = {};
        const forth: Record<string, unknown> = {};
        let now = name;
        let already = false;
        const done = change((head) => {
          const found = findLayer(head, layerId);
          if (found === null) {
            return null;
          }
          now = nameOf(t, found.layer);
          already = Object.keys(after).every((key) => sameLayer(found.layer[key], before[key]));
          for (const key of Object.keys(after)) {
            // Only what still holds this step's value goes back; someone else's later change stays.
            if (sameLayer(found.layer[key], after[key])) {
              back[key] = before[key];
              forth[key] = after[key];
            }
          }
          if (Object.keys(back).length === 0) {
            return null;
          }
          const next = setLayerFields(head, layerId, back);
          return next === null ? null : { head: next, result: true };
        });
        if (done === null) {
          if (!already) {
            skipped(now);
          }
          return null;
        }
        return fieldsStep(layerId, now, forth, back, label);
      },
    });
    const addedStep = (layer: FoundLayer["layer"], label: string): LiveStep => ({
      label,
      revert: () => {
        const id = String(layer["id"]);
        const removed = change((head) => {
          const found = findLayer(head, id);
          if (found === null || !sameLayer(found.layer, layer)) {
            return null;
          }
          const next = removeLayer(head, id);
          return next === null ? null : { head: next.head, result: { found, below: belowOf(head, found.place) } };
        });
        if (removed === null) {
          skipped(nameOf(t, layer));
          return null;
        }
        latest.current.onRemoved?.(allLayers({ layers: [removed.found.layer] }).map((entry) => String(entry.layer["id"])));
        if (latest.current.activeLayer === id) {
          latest.current.setActiveLayer(neighborOf(headRef.current, id));
        }
        return removedStep(removed.found.layer, removed.found.place, removed.below, label);
      },
    });
    const removedStep = (layer: FoundLayer["layer"], place: LayerPlace, below: string | null, label: string): LiveStep => ({
      label,
      revert: () => {
        let there = false;
        const back = change((head) => {
          const next = restoreLayer(head, layer, placeAgain(head, place, below));
          there = next === null;
          return next === null ? null : { head: next.head, result: next };
        });
        if (back === null) {
          if (there) {
            toast({ kind: "info", message: t("layerEdit.alreadyBack", { layer: nameOf(t, layer) }) });
          }
          return null;
        }
        latest.current.onRestored?.(back.restored);
        return addedStep(back.layer, label);
      },
    });
    const movedStep = (layerId: string, name: string, from: LayerPlace, fromBelow: string | null, to: string | null, label: string): LiveStep => ({
      label,
      revert: () => {
        const moved = change((head) => {
          const found = findLayer(head, layerId);
          // Someone moved it on since: their place stands.
          if (found === null || found.place.parent !== to) {
            return null;
          }
          const target = placeAgain(head, from, fromBelow);
          const next = moveLayer(head, layerId, target.index === Number.MAX_SAFE_INTEGER ? { ...target, index: 0 } : target);
          return next === null ? null : { head: next, result: { place: found.place, below: belowOf(head, found.place) } };
        });
        if (moved === null) {
          skipped(name);
          return null;
        }
        return movedStep(layerId, name, moved.place, moved.below, from.parent, label);
      },
    });
    const composite = (label: string, parts: readonly LiveStep[]): LiveStep => ({
      label,
      revert: () => {
        const inverse: LiveStep[] = [];
        for (const part of [...parts].reverse()) {
          const back = part.revert();
          if (back !== null) {
            inverse.push(back);
          }
        }
        return inverse.length === 0 ? null : composite(label, inverse);
      },
    });
    return { fieldsStep, addedStep, removedStep, movedStep, composite };
  }, [change, skipped, toast, t]);

  const say = useCallback((words: string) => latest.current.announce(words), []);

  const add = useCallback(
    (kind: NewLayerKind, above: string | null): string | null => {
      if (!canEdit) {
        return null;
      }
      const id = stableId();
      let label = "";
      const added = change((head) => {
        const found = above === null ? null : findLayer(head, above);
        const place: LayerPlace = found === null ? { parent: null, index: Number.MAX_SAFE_INTEGER } : { parent: found.place.parent, index: found.place.index + 1 };
        const name = t(`layerEdit.newName.${kind}`, { number: countOfKind(head, kind) + 1 });
        const layer = newLayer(head, kind, id, nextTmxId(head), name);
        const next = insertLayer(head, layer, place);
        label = t("layerEdit.added", { layer: name });
        return next === null ? null : { head: next, result: layer };
      });
      if (added === null) {
        return null;
      }
      record(steps.addedStep(added, label));
      latest.current.setActiveLayer(id);
      say(label);
      return id;
    },
    [canEdit, change, record, steps, t, say],
  );

  const set = useCallback(
    (layerId: string, fields: LayerFields): boolean => {
      if (!canEdit) {
        return false;
      }
      const wanted: Record<string, unknown> = {};
      for (const [key, value] of Object.entries(fields)) {
        // An unset tint is stored without the member.
        wanted[key] = key === "tintColor" && value === null ? undefined : value;
      }
      let before: Record<string, unknown> = {};
      let storedLock: unknown = undefined;
      let name = "";
      let label = "";
      const done = change((head) => {
        const found = findLayer(head, layerId);
        if (found === null) {
          return null;
        }
        name = nameOf(t, found.layer);
        storedLock = found.layer["locked"];
        before = {};
        const after: Record<string, unknown> = {};
        for (const [key, value] of Object.entries(wanted)) {
          const was = found.layer[key] ?? SETTING_DEFAULTS[key];
          if (!sameLayer(was, value)) {
            before[key] = was;
            after[key] = value;
          }
        }
        if (Object.keys(after).length === 0) {
          return null;
        }
        const next = setLayerFields(head, layerId, after);
        label = "name" in after ? t("layerEdit.renamed", { layer: name, name: String(after["name"]) }) : t("layerEdit.changed", { layer: name });
        return next === null ? null : { head: next, result: after };
      });
      if (done === null) {
        return false;
      }
      if (Object.keys(done).length === 1 && "locked" in done) {
        lock.current = { layerId, name, before: storedLock, after: done["locked"] };
      }
      record(steps.fieldsStep(layerId, typeof done["name"] === "string" ? done["name"] : name, before, done, label));
      say(label);
      return true;
    },
    [canEdit, change, record, steps, t, say],
  );

  const remove = useCallback(
    (layerId: string): boolean => {
      if (!canEdit) {
        return false;
      }
      let label = "";
      let neighbor: string | null = null;
      const removed = change((head) => {
        const next = removeLayer(head, layerId);
        if (next === null) {
          return null;
        }
        neighbor = neighborOf(head, layerId);
        label = t("layerEdit.removed", { layer: nameOf(t, next.removed.layer) });
        return { head: next.head, result: { found: next.removed, below: belowOf(head, next.removed.place) } };
      });
      if (removed === null) {
        return false;
      }
      latest.current.onRemoved?.(allLayers({ layers: [removed.found.layer] }).map((entry) => String(entry.layer["id"])));
      const step = steps.removedStep(removed.found.layer, removed.found.place, removed.below, label);
      record(step);
      const active = latest.current.activeLayer;
      if (active !== null && (active === layerId || allLayers({ layers: [removed.found.layer] }).some((entry) => entry.layer["id"] === active))) {
        latest.current.setActiveLayer(neighbor);
      }
      // Tiled asks nothing before it deletes a layer: undo is the safety, offered right here as well.
      toast({ kind: "info", message: label, action: { label: t("layerEdit.undo"), run: () => void step.revert() } });
      return true;
    },
    [canEdit, change, record, steps, t, toast],
  );

  const moveTo = useCallback(
    (layerId: string, target: (head: unknown) => LayerPlace | null, wordsKey: "moved" | "raised" | "lowered"): boolean => {
      if (!canEdit) {
        return false;
      }
      let label = "";
      let name = "";
      const moved = change((head) => {
        const found = findLayer(head, layerId);
        const place = target(head);
        if (found === null || place === null) {
          return null;
        }
        const next = moveLayer(head, layerId, place);
        if (next === null || sameLayer(next, head)) {
          return null;
        }
        name = nameOf(t, found.layer);
        label = t(`layerEdit.${wordsKey}`, { layer: name });
        return { head: next, result: { from: found.place, below: belowOf(head, found.place), to: place.parent } };
      });
      if (moved === null) {
        return false;
      }
      record(steps.movedStep(layerId, name, moved.from, moved.below, moved.to, label));
      say(label);
      return true;
    },
    [canEdit, change, record, steps, t, say],
  );

  const move = useCallback((layerId: string, place: LayerPlace) => moveTo(layerId, () => place, "moved"), [moveTo]);
  const raise = useCallback((layerId: string) => moveTo(layerId, (head) => raisedPlace(head, layerId), "raised"), [moveTo]);
  const lower = useCallback((layerId: string) => moveTo(layerId, (head) => loweredPlace(head, layerId), "lowered"), [moveTo]);

  const group = useCallback(
    (layerId: string): string | null => {
      if (!canEdit) {
        return null;
      }
      const id = stableId();
      let label = "";
      const done = change((head) => {
        const found = findLayer(head, layerId);
        if (found === null) {
          return null;
        }
        const name = t("layerEdit.newName.GROUP", { number: countOfKind(head, "GROUP") + 1 });
        const groupLayer = newLayer(head, "GROUP", id, nextTmxId(head), name);
        const withGroup = insertLayer(head, groupLayer, { parent: found.place.parent, index: found.place.index + 1 });
        const next = withGroup === null ? null : moveLayer(withGroup, layerId, { parent: id, index: 0 });
        label = t("layerEdit.grouped", { layer: nameOf(t, found.layer) });
        return next === null ? null : { head: next, result: { group: groupLayer, from: found.place, below: belowOf(head, found.place), name: nameOf(t, found.layer) } };
      });
      if (done === null) {
        return null;
      }
      record(steps.composite(label, [steps.addedStep({ ...done.group }, label), steps.movedStep(layerId, done.name, done.from, done.below, id, label)]));
      say(label);
      return id;
    },
    [canEdit, change, record, steps, t, say],
  );

  const ungroup = useCallback(
    (groupId: string): boolean => {
      if (!canEdit) {
        return false;
      }
      let label = "";
      const done = change((head) => {
        const found = findLayer(head, groupId);
        if (found === null || found.layer["kind"] !== "GROUP") {
          return null;
        }
        const inner = Array.isArray(found.layer["layers"]) ? (found.layer["layers"] as unknown[]) : [];
        let next: unknown = head;
        const moves: { id: string; name: string; from: LayerPlace; below: string | null }[] = [];
        // The layers come out where the group was, in their order, and the group goes.
        inner.forEach((entry, offset) => {
          const id = (entry as Record<string, unknown>)["id"];
          if (typeof id !== "string" || next === null) {
            return;
          }
          const from = findLayer(next, id);
          if (from === null) {
            return;
          }
          moves.push({ id, name: nameOf(t, from.layer), from: from.place, below: belowOf(next, from.place) });
          next = moveLayer(next, id, { parent: found.place.parent, index: found.place.index + offset });
        });
        if (next === null) {
          return null;
        }
        const emptied = findLayer(next, groupId);
        const removed = removeLayer(next, groupId);
        if (removed === null || emptied === null) {
          return null;
        }
        label = t("layerEdit.ungrouped", { layer: nameOf(t, found.layer) });
        return { head: removed.head, result: { moves, group: emptied, below: belowOf(next, emptied.place) } };
      });
      if (done === null) {
        return false;
      }
      record(
        steps.composite(label, [
          ...done.moves.map((entry) => steps.movedStep(entry.id, entry.name, entry.from, entry.below, done.group.place.parent, label)),
          steps.removedStep(done.group.layer, done.group.place, done.below, label),
        ]),
      );
      if (latest.current.activeLayer === groupId) {
        latest.current.setActiveLayer(done.moves.at(-1)?.id ?? null);
      }
      say(label);
      return true;
    },
    [canEdit, change, record, steps, t, say],
  );

  const duplicate = useCallback(
    async (layerId: string): Promise<string | null> => {
      if (!canEdit) {
        return null;
      }
      const source = findLayer(headRef.current, layerId);
      if (source === null) {
        return null;
      }
      const name = nameOf(t, source.layer);
      // The content of every layer copied: its stored parts, read from the server.
      const inner = allLayers({ layers: [source.layer] });
      const prefixes = inner.flatMap((entry) => {
        const kind = CONTENT_KINDS[String(entry.layer["kind"])];
        return kind === undefined ? [] : [{ id: String(entry.layer["id"]), kind }];
      });
      const content = new Map<string, unknown>();
      try {
        for (const { id, kind } of prefixes) {
          const listed = await keys(documentId, `${kind}/${id}/`);
          if (listed === null) {
            toast({ kind: "error", message: t("layerEdit.duplicateFailed", { layer: name }) });
            return null;
          }
          if (content.size + listed.length > DUPLICATE_PART_LIMIT) {
            toast({ kind: "error", message: t("layerEdit.duplicateTooLarge", { layer: name, count: DUPLICATE_PART_LIMIT }) });
            return null;
          }
          let rest = [...listed];
          while (rest.length > 0) {
            const answer = await read(documentId, { head: false, keys: rest.slice(0, 512) });
            if (answer === null) {
              toast({ kind: "error", message: t("layerEdit.duplicateFailed", { layer: name }) });
              return null;
            }
            for (const part of answer.parts) {
              content.set(part.key, part.content);
            }
            const omitted = new Set(answer.omitted);
            const asked = rest.slice(0, 512);
            rest = [...asked.filter((key) => omitted.has(key)), ...rest.slice(512)];
            if (asked.every((key) => omitted.has(key))) {
              toast({ kind: "error", message: t("layerEdit.duplicateTooLarge", { layer: name, count: DUPLICATE_PART_LIMIT }) });
              return null;
            }
          }
        }
      } catch {
        toast({ kind: "error", message: t("layerEdit.duplicateFailed", { layer: name }) });
        return null;
      }
      let copyId: string | null = null;
      let label = "";
      const copied: { readonly layer: FoundLayer["layer"]; readonly parts: ReadonlyMap<string, unknown> } | null = change((head) => {
        const found = findLayer(head, layerId);
        if (found === null) {
          return null;
        }
        const copyName = t("layerEdit.copyName", { layer: nameOf(t, found.layer) });
        const copy = copyLayer(found.layer, stableId, nextTmxId(head), copyName);
        copyId = String(copy.layer["id"]);
        const withCopy = insertLayer(head, copy.layer, { parent: found.place.parent, index: found.place.index + 1 });
        if (withCopy === null) {
          return null;
        }
        // Objects get new stable ids and the map's next Tiled ids, as Tiled numbers a duplicate's objects.
        const root = withCopy as Readonly<Record<string, unknown>>;
        const stored = typeof root["nextObjectId"] === "number" ? root["nextObjectId"] : 1;
        const copiedContent = copyParts(content, copy.mapping, stored, stableId);
        const copiedParts = copiedContent.parts;
        const nextObject = copiedContent.nextObjectId;
        label = t("layerEdit.duplicated", { layer: nameOf(t, found.layer) });
        return { head: { ...root, nextObjectId: nextObject }, result: { layer: copy.layer, parts: copiedParts } };
      });
      if (copied === null || copyId === null) {
        return null;
      }
      const newId: string = copyId;
      const result = copied;
      if (result.parts.size > 0) {
        // The copied parts are new keys: the store has to know they are absent before it writes them.
        partsRef.current.want([...result.parts.keys()]);
        await waitForKeys(() => partsRef.current.loadedKeys, [...result.parts.keys()], (run, delay) => clock.schedule(run, delay));
        for (const [key, value] of result.parts) {
          partsRef.current.editPart(key, () => value as never);
        }
        partsRef.current.want([]);
      }
      record(steps.addedStep(result.layer, label));
      latest.current.setActiveLayer(newId);
      say(label);
      return newId;
    },
    [canEdit, change, documentId, keys, read, record, steps, t, toast, say, clock],
  );

  const restore = useCallback(
    (layer: Readonly<Record<string, unknown>>, place: LayerPlace, below: string | null): boolean => {
      if (!canEdit) {
        return false;
      }
      const label = t("layerEdit.holds.broughtBack", { layer: nameOf(t, layer) });
      const done = change((head) => {
        const next = restoreLayer(head, layer, placeAgain(head, place, below));
        return next === null ? null : { head: next.head, result: next };
      });
      if (done === null) {
        return false;
      }
      latest.current.onRestored?.(done.restored);
      record(steps.addedStep(done.layer, label));
      say(label);
      return true;
    },
    [canEdit, change, record, steps, t, say],
  );

  return useMemo(
    () => ({ canEdit, pending, add, set, remove, move, raise, lower, group, ungroup, duplicate, restore }),
    [canEdit, pending, add, set, remove, move, raise, lower, group, ungroup, duplicate, restore],
  );
}

/** How often a duplicate looks whether the parts store knows the copy's new parts, in milliseconds. */
const KEYS_POLL_MS = 50;

/** How many times it looks before it writes anyway: ten seconds. */
const KEYS_POLLS = 200;

/**
 * Waits until the parts store knows the state of every key, or a bound passed.
 *
 * @param loaded - returns the keys whose state the store knows now
 * @param wanted - the keys
 * @param schedule - runs a function after a delay
 * @returns a promise that settles once they are known or the bound passed
 */
function waitForKeys(loaded: () => ReadonlySet<string>, wanted: readonly string[], schedule: (run: () => void, delay: number) => unknown): Promise<void> {
  return new Promise((resolve) => {
    let polls = 0;
    const look = (): void => {
      const known = loaded();
      if (wanted.every((key) => known.has(key)) || polls++ >= KEYS_POLLS) {
        resolve();
        return;
      }
      schedule(look, KEYS_POLL_MS);
    };
    look();
  });
}
