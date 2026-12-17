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
 * What a person painted on a layer that someone else deleted meanwhile, held for their decision: bring the layer back
 * with their edits, or let it go.
 *
 * @remarks
 * A layer's deletion removes it from the map's head only; what was stored on it stays with its id. Edits that reach
 * the server after the deletion are refused (`unknown-layer`): the live model keeps what the server took and names
 * the refused cells and objects, and they are held here, kept in the browser's storage, so a reload keeps them too. A
 * layer this person painted on that disappears without such a refusal (an earlier deletion that arrived late, say) is
 * held the same way, with nothing of its own to replay, so the person learns of it and can bring it back. Bringing it
 * back puts the layer, as this view last saw it, at its place, and paints the held cells and stores the held objects
 * again, as steps of the person's undo.
 *
 * @packageDocumentation
 */

import { takeOverEntries, useHostClock, useLiveRefusals, useObjectEdits, usePerson, useToast } from "@parison/module-sdk";
import type { GridCell, LiveJson } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { Undo2 } from "lucide-react";
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import { allLayers } from "../../edit/layerOps.ts";
import type { LayerPlace } from "../../edit/layerOps.ts";
import { belowOf } from "../../edit/layers.ts";
import type { LayerActions } from "../../edit/layers.ts";
import { messages } from "../../messages.ts";
import type { LayerContentStore } from "../content.ts";

/** The prefix of the key of a map's held edits in the person's storage, which signing out asks about. */
const LAYER_HOLDS_KEY_PREFIX = "layerHolds/";

/** How often held edits are sent again after the server refused their replay, before they stay held for good. */
const REPLAY_ATTEMPTS = 3;

/** The most cells one hold keeps; beyond them the oldest go, and the hold says how many it keeps. */
const MAX_HELD_CELLS = 65_536;

/** What is held for one deleted layer. */
export interface LayerHold {
  /** The layer's id. */
  readonly layerId: string;
  /** The layer as this view last saw it, as stored. */
  readonly layer: Readonly<Record<string, unknown>>;
  /** Where it was. */
  readonly place: LayerPlace;
  /** The layer that was right below it, or `null`. */
  readonly below: string | null;
  /** The grid kind of the held cells, `tiles` or `data`. */
  readonly part: string;
  /** The held cells, as `[x, y, value]`, the last value per cell. */
  readonly cells: readonly GridCell[];
  /** The held objects: the value the person wanted, `null` for a deletion. */
  readonly objects: readonly { readonly id: string; readonly value: Readonly<Record<string, LiveJson>> | null }[];
}

/** What {@link useLayerHolds} gives the panel. */
export interface LayerHolds {
  /** The holds, oldest first. */
  readonly holds: readonly LayerHold[];
  /**
   * Brings a layer back with the held edits.
   *
   * @param layerId - the layer
   */
  readonly bringBack: (layerId: string) => void;
  /**
   * Drops what is held for a layer.
   *
   * @param layerId - the layer
   */
  readonly letGo: (layerId: string) => void;
  /**
   * Tells which layers this person deleted, so their disappearance is not held.
   *
   * @param layerIds - the layers
   */
  readonly removedHere: (layerIds: readonly string[]) => void;
  /**
   * Tells which layers this person put back, so their return is not said as someone else's.
   *
   * @param layerIds - the layers
   */
  readonly restoredHere: (layerIds: readonly string[]) => void;
}

/** The context the map view gives the panel. */
export const LayerHoldsContext = createContext<LayerHolds | null>(null);

/**
 * Returns the holds of the surrounding map view.
 *
 * @returns the holds, or `null` outside a map view
 */
export function useLayerHoldsView(): LayerHolds | null {
  return useContext(LayerHoldsContext);
}

/**
 * Reads the holds kept in the browser.
 *
 * @param storage - the person's storage, or `null`
 * @param key - the key of the map
 * @returns the holds
 */
function readHolds(storage: Storage | null, key: string): LayerHold[] {
  try {
    const text = storage?.getItem(key);
    const parsed: unknown = text === null || text === undefined ? [] : JSON.parse(text);
    return Array.isArray(parsed) ? (parsed as LayerHold[]).filter((hold) => typeof hold.layerId === "string" && Array.isArray(hold.cells)) : [];
  } catch {
    return [];
  }
}

/**
 * Keeps the holds in the browser, or removes the key when none is left.
 *
 * @param storage - the person's storage, or `null`
 * @param key - the key of the map
 * @param holds - the holds
 */
function writeHolds(storage: Storage | null, key: string, holds: readonly LayerHold[]): void {
  try {
    if (holds.length === 0) {
      storage?.removeItem(key);
    } else {
      storage?.setItem(key, JSON.stringify(holds));
    }
  } catch {
    // A full storage keeps them for the page.
  }
}

/**
 * Holds what this person painted on layers someone else deleted.
 *
 * @param options - the stored head, the layer actions, the loaded content and the document
 * @returns the holds
 */
export function useLayerHolds(options: { readonly head: unknown; readonly actions: LayerActions; readonly content: LayerContentStore; readonly documentId: string }): LayerHolds {
  const { head, actions, content, documentId } = options;
  const person = usePerson();
  const storage = useMemo(() => person.storage(), [person]);
  const clock = useHostClock();
  const edit = useObjectEdits();
  const key = `${LAYER_HOLDS_KEY_PREFIX}${documentId}`;
  const [holds, setHolds] = useState<readonly LayerHold[]>(() => {
    // An earlier version kept them here; those of a map not opened yet stay there, under a key that names the person.
    takeOverEntries(storage, `parison.map.layerHolds.v1:${person.username}:${documentId}`, (rest) => (rest === "" ? key : null));
    return readHolds(storage, key);
  });
  // Every layer this view saw, with where it was, so a deleted one can be put back as it was.
  const known = useRef(new Map<string, { readonly layer: Readonly<Record<string, unknown>>; readonly place: LayerPlace; readonly below: string | null }>());
  const own = useRef(new Set<string>());
  // The layers this person deleted in this view, and those they put back themselves.
  const deletedHere = useRef(new Set<string>());
  const restored = useRef(new Set<string>());
  const toast = useToast();
  const t = messages.useT();
  const present = useRef(new Set<string>());
  // Refusals for layers the view still shows: the deletion has not reached this view's head yet.
  const waiting = useRef(new Map<string, { readonly part: string; readonly cells: readonly GridCell[]; readonly objects: LayerHold["objects"] }>());

  const update = useCallback(
    (change: (now: readonly LayerHold[]) => readonly LayerHold[]) => {
      setHolds((now) => {
        const next = change(now);
        if (next !== now) {
          writeHolds(storage, key, next);
        }
        return next;
      });
    },
    [storage, key],
  );

  const hold = useCallback(
    (layerId: string, part: string, cells: readonly GridCell[], objects: LayerHold["objects"]) => {
      const seen = known.current.get(layerId);
      if (seen === undefined) {
        return;
      }
      update((now) => {
        const before = now.find((entry) => entry.layerId === layerId);
        const byCell = new Map<string, GridCell>((before?.cells ?? []).map((cell) => [`${String(cell[0])},${String(cell[1])}`, cell]));
        for (const cell of cells) {
          byCell.delete(`${String(cell[0])},${String(cell[1])}`);
          byCell.set(`${String(cell[0])},${String(cell[1])}`, cell);
        }
        const byObject = new Map((before?.objects ?? []).map((object) => [object.id, object]));
        for (const object of objects) {
          byObject.set(object.id, object);
        }
        const next: LayerHold = {
          layerId,
          layer: seen.layer,
          place: seen.place,
          below: seen.below,
          part: before?.part ?? part,
          cells: [...byCell.values()].slice(-MAX_HELD_CELLS),
          objects: [...byObject.values()],
        };
        return [...now.filter((entry) => entry.layerId !== layerId), next];
      });
    },
    [update],
  );

  // The head as it changes: what the view saw is remembered; a layer this person painted on that disappears without
  // their own deletion is held, so they learn of it.
  useEffect(() => {
    const now = new Set<string>();
    for (const entry of allLayers(head)) {
      const id = String(entry.layer["id"]);
      now.add(id);
      known.current.set(id, { layer: entry.layer, place: entry.place, below: belowOf(head, entry.place) });
    }
    for (const id of present.current) {
      const early = waiting.current.get(id);
      if (!now.has(id) && early !== undefined) {
        // Refused before this view heard of the deletion: held now that it has.
        waiting.current.delete(id);
        hold(id, early.part, early.cells, early.objects);
      } else if (!now.has(id) && !own.current.has(id) && content.cells(id).wroteHere()) {
        const part = known.current.get(id)?.layer["kind"] === "DATA" ? "data" : "tiles";
        hold(id, part, [], []);
      }
    }
    // A layer this person deleted that comes back by someone else's hand is said, so nobody is surprised by it.
    const all = allLayers(head);
    const back = [...now].filter((id) => !present.current.has(id) && deletedHere.current.has(id));
    for (const id of back) {
      const found = all.find((entry) => entry.layer["id"] === id);
      const inner = found !== undefined && found.place.parent !== null && back.includes(found.place.parent);
      // A group this person's own layer came back in is not someone else's doing either.
      const mine = found !== undefined && allLayers({ layers: [found.layer] }).some((entry) => restored.current.has(String(entry.layer["id"])));
      if (!mine && !inner) {
        const name = typeof found?.layer["name"] === "string" && found.layer["name"] !== "" ? found.layer["name"] : t("layers.unnamed");
        toast({ kind: "info", message: t("layerEdit.broughtBackByOther", { layer: name }) });
      }
      deletedHere.current.delete(id);
    }
    for (const id of back) {
      restored.current.delete(id);
    }
    for (const id of now) {
      own.current.delete(id);
    }
    present.current = now;
  }, [head, content, hold, toast, t]);

  useLiveRefusals((target, reason, refused) => {
    if (reason !== "unknown-layer") {
      return;
    }
    const [part = "", layerId = ""] = target.split("/");
    const objects = refused.object === null ? [] : [{ id: refused.object.id, value: refused.object.value }];
    const attempts = replayed.current.get(layerId);
    if (present.current.has(layerId) && attempts !== undefined) {
      // A replay that reached the server before the layer did is held again, and tried again once the head is saved.
      hold(layerId, part, refused.cells, objects);
      if (attempts < REPLAY_ATTEMPTS) {
        replays.current.add(layerId);
      }
      return;
    }
    if (present.current.has(layerId)) {
      // The server knows of the deletion before this view does: wait for the head to say so.
      const before = waiting.current.get(layerId);
      waiting.current.set(layerId, { part, cells: [...(before?.cells ?? []), ...refused.cells], objects: [...(before?.objects ?? []), ...objects] });
      return;
    }
    hold(layerId, part, refused.cells, objects);
  });

  // Replays wait until the layer is back in the head, the head is saved, and its cells can be written.
  const replays = useRef(new Set<string>());
  const replayed = useRef(new Map<string, number>());
  const headPending = actions.pending;
  const replay = useCallback(() => {
    for (const layerId of [...replays.current]) {
      const entry = holds.find((each) => each.layerId === layerId);
      if (entry === undefined) {
        replays.current.delete(layerId);
        continue;
      }
      if (!present.current.has(layerId) || headPending) {
        continue;
      }
      if (entry.cells.length > 0) {
        const writer = content.cells(layerId).writer();
        if (writer === null) {
          continue;
        }
        const name = typeof entry.layer["name"] === "string" ? entry.layer["name"] : layerId;
        const stroke = writer.beginStroke(t("layerEdit.holds.broughtBack", { layer: name }));
        stroke.paint(entry.cells);
        stroke.end();
      }
      replayed.current.set(layerId, (replayed.current.get(layerId) ?? 0) + 1);
      if (entry.objects.length > 0) {
        edit(
          entry.objects.map((object) => {
            const exists = content.objects(layerId).has(object.id);
            return object.value === null
              ? { part: "objects", layer: layerId, id: object.id, action: "delete" as const }
              : { part: "objects", layer: layerId, id: object.id, action: exists ? ("update" as const) : ("create" as const), value: object.value };
          }),
        );
      }
      replays.current.delete(layerId);
      update((now) => now.filter((each) => each.layerId !== layerId));
    }
  }, [holds, content, edit, update, t, headPending]);
  useEffect(() => {
    if (replays.current.size === 0) {
      return undefined;
    }
    replay();
    if (replays.current.size === 0) {
      return undefined;
    }
    // The layer's cells come to be written once its source has mounted; look again shortly, a bounded number of times.
    let tries = 0;
    let cancel: () => void = () => undefined;
    const again = (): void => {
      replay();
      tries += 1;
      if (replays.current.size > 0 && tries < 40) {
        cancel = clock.schedule(again, 250);
      }
    };
    cancel = clock.schedule(again, 250);
    return () => cancel();
  }, [head, holds, replay, clock]);

  const bringBack = useCallback(
    (layerId: string) => {
      const entry = holds.find((each) => each.layerId === layerId);
      if (entry === undefined) {
        return;
      }
      if (present.current.has(layerId) || actions.restore(entry.layer, entry.place, entry.below)) {
        replays.current.add(layerId);
        if (entry.cells.length === 0 && entry.objects.length === 0) {
          update((now) => now.filter((each) => each.layerId !== layerId));
        }
      }
    },
    [holds, actions, update],
  );
  const letGo = useCallback((layerId: string) => update((now) => now.filter((each) => each.layerId !== layerId)), [update]);
  const removedHere = useCallback((layerIds: readonly string[]) => {
    for (const id of layerIds) {
      own.current.add(id);
      deletedHere.current.add(id);
    }
  }, []);
  const restoredHere = useCallback((layerIds: readonly string[]) => {
    for (const id of layerIds) {
      restored.current.add(id);
    }
  }, []);
  // A layer that is back, by anyone's hand, needs nothing held any more unless edits wait to be replayed.
  const shown = useMemo(() => {
    const now = new Set(allLayers(head).map((entry) => String(entry.layer["id"])));
    return holds.filter((entry) => !now.has(entry.layerId) || entry.cells.length > 0 || entry.objects.length > 0);
  }, [holds, head]);
  return useMemo(() => ({ holds: shown, bringBack, letGo, removedHere, restoredHere }), [shown, bringBack, letGo, removedHere, restoredHere]);
}

/**
 * The held edits of deleted layers, each with the person's two ways to decide; shown in the layers panel.
 *
 * @returns the list, or nothing while none is held
 */
export function LayerHoldList(): ReactElement | null {
  const t = messages.useT();
  const view = useLayerHoldsView();
  if (view === null || view.holds.length === 0) {
    return null;
  }
  return (
    <section aria-label={t("layerEdit.holds.label")} className="flex flex-col gap-2 border-b border-border/70 px-3 py-2.5" data-layer-holds="">
      <h3 className="flex items-center gap-1.5 text-caption font-medium text-state-outdated-text">
        <Undo2 aria-hidden className="size-3.5 shrink-0" />
        {t("layerEdit.holds.label")}
      </h3>
      <ul className="flex flex-col gap-2">
        {view.holds.map((entry) => {
          const name = typeof entry.layer["name"] === "string" && entry.layer["name"] !== "" ? entry.layer["name"] : t("layers.unnamed");
          return (
            <li key={entry.layerId} className="flex flex-col gap-1.5 rounded-[10px] border border-border bg-muted px-3 py-2 text-ui">
              <p className="text-pretty text-foreground">{t("layerEdit.holds.deleted", { layer: name })}</p>
              {entry.cells.length > 0 ? <p className="text-pretty text-text-secondary">{t("layerEdit.holds.kept", { count: entry.cells.length })}</p> : null}
              {entry.objects.length > 0 ? <p className="text-pretty text-text-secondary">{t("layerEdit.holds.keptObjects", { count: entry.objects.length })}</p> : null}
              <p className="text-pretty text-text-secondary">{t("layerEdit.holds.earlier")}</p>
              <div className="flex flex-wrap justify-end gap-1.5">
                <Button variant="tertiary" size="sm" onClick={() => view.letGo(entry.layerId)}>
                  {t("layerEdit.holds.letGo")}
                </Button>
                <Button variant="secondary" size="sm" onClick={() => view.bringBack(entry.layerId)}>
                  {t("layerEdit.holds.bringBack", { layer: name })}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
