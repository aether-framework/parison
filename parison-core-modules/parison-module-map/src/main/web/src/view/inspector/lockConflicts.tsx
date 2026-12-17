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
 * The map's held changes of its own settings and layers: a layer setting the person changed while someone else changed
 * it first, a layer the person deleted while someone changed it or changed while someone deleted it, and layers both
 * moved. The map keeps the other version until the person decides, in the layers panel.
 *
 * @packageDocumentation
 */

import { useDocumentParts, useLanguage, useToast } from "@parison/module-sdk";
import type { JsonPath, PartConflict } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { History } from "lucide-react";
import { useEffect } from "react";
import type { ReactElement } from "react";

import { walkLayers } from "../../model/head.ts";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { layerName } from "./describe.ts";
import { changedBy } from "./actors.ts";

/** The part key of the map's head. */
const HEAD = "@head";

/**
 * Returns the layer a place of the head names the lock of.
 *
 * @param path - the place
 * @returns the layer's id, or `null` for any other place
 */
function lockedLayer(path: JsonPath): string | null {
  const segment = path.at(-2);
  return path.at(-1) === "locked" && typeof segment === "object" ? String(segment.id) : null;
}

/** The settings of a layer a conflict can name, with the key of their word. */
const FIELDS: ReadonlySet<string> = new Set(["name", "className", "visible", "opacity", "offsetX", "offsetY", "parallaxX", "parallaxY", "tintColor"]);

/**
 * Finds a layer by its id in a stored head, at any depth.
 *
 * @param head - the head as stored
 * @param id - the layer's id
 * @returns the layer's stored name, or `null` when the head does not have it
 */
function storedName(head: unknown, id: string): string | null {
  const walk = (list: unknown): string | null => {
    if (!Array.isArray(list)) {
      return null;
    }
    for (const entry of list) {
      if (typeof entry !== "object" || entry === null) {
        continue;
      }
      const layer = entry as Record<string, unknown>;
      if (layer["id"] === id) {
        return typeof layer["name"] === "string" ? layer["name"] : "";
      }
      const inner = walk(layer["layers"]);
      if (inner !== null) {
        return inner;
      }
    }
    return null;
  };
  return typeof head === "object" && head !== null ? walk((head as Record<string, unknown>)["layers"]) : null;
}

/**
 * Says what one held place of the head is about, in the person's words.
 *
 * @param t - the texts
 * @param path - the place
 * @param current - the head as it stands
 * @param mine - the person's held version of the head
 * @returns the sentence
 */
export function conflictLine(t: MapT, path: JsonPath, current: unknown, mine: unknown): string {
  const last = path.at(-1);
  const named = (id: string): string => {
    const name = storedName(current, id) ?? storedName(mine, id);
    return name === null || name === "" ? t("layers.unnamed") : name;
  };
  const owner = path.at(-2);
  if (last === "locked" && typeof owner === "object") {
    return t(heldAt(mine, path) === true ? "edit.lock.conflictLocked" : "edit.lock.conflictUnlocked", { layer: named(String(owner.id)) });
  }
  if (typeof last === "string" && FIELDS.has(last) && typeof owner === "object") {
    return t("layerEdit.conflict.field", { layer: named(String(owner.id)), field: t(`layerEdit.field.${last as "name"}`) });
  }
  if (typeof last === "object" && path.at(-2) === "layers") {
    const id = String(last.id);
    const here = storedName(current, id) !== null;
    const held = storedName(mine, id) !== null;
    if (here && !held) {
      return t("layerEdit.conflict.deletedByMe", { layer: named(id) });
    }
    if (!here && held) {
      return t("layerEdit.conflict.deletedByThem", { layer: named(id) });
    }
  }
  if (last === "layers") {
    const group = path.at(-2);
    return typeof group === "object" ? t("layerEdit.conflict.orderIn", { group: named(String(group.id)) }) : t("layerEdit.conflict.order");
  }
  return t("edit.lock.conflictOther");
}

/**
 * Reads the person's held value at a place of their version of the head.
 *
 * @param version - the person's version
 * @param path - the place
 * @returns the value, or `undefined`
 */
function heldAt(version: unknown, path: JsonPath): unknown {
  let current: unknown = version;
  for (const segment of path) {
    if (typeof segment === "object") {
      current = Array.isArray(current) ? current.find((element: unknown) => typeof element === "object" && element !== null && (element as Record<string, unknown>)[segment.key ?? "id"] === segment.id) : undefined;
    } else {
      current = typeof current === "object" && current !== null ? (current as Record<string | number, unknown>)[segment] : undefined;
    }
  }
  return current;
}

/**
 * Tells the person, wherever the dock is, when another person's decision replaced a lock or another map setting they
 * had saved, with an undo that puts it back; mounted with the map view.
 */
export function useLockNotice(): void {
  const t = messages.useT();
  const parts = useDocumentParts<unknown, never>();
  const { head } = useMapView();
  const toast = useToast();
  const language = useLanguage();
  // A lock of this person's that another person's decision replaced: said, with the way to put it back.
  const { onReplaced } = parts;
  useEffect(
    () =>
      onReplaced((replaced) => {
        if (replaced.key !== HEAD) {
          return;
        }
        const id = lockedLayer(replaced.path);
        const layer = id === null ? undefined : walkLayers(head.layers).find((entry) => entry.layer.id === id)?.layer;
        // An agent is named with the person it acts for, so its change never reads as the person's own.
        const person = changedBy(replaced.by, language) ?? t("objectInspector.someone");
        const owner = replaced.path.at(-2);
        const other = typeof owner === "object" ? walkLayers(head.layers).find((entry) => entry.layer.id === String(owner.id))?.layer : undefined;
        const message = layer !== undefined
          ? t(replaced.mine === true ? "edit.lock.replacedLocked" : "edit.lock.replacedUnlocked", { person, layer: layerName(t, layer) })
          : replaced.path.at(-1) === "name" && typeof replaced.mine === "string" && typeof replaced.theirs === "string"
            ? t("layerEdit.replacedName", { person, mine: replaced.mine, theirs: replaced.theirs })
            : other !== undefined
            ? t("layerEdit.replaced", { person, layer: layerName(t, other) })
            : t("edit.lock.replacedOther", { person });
        toast({ kind: "info", message, action: { label: t("edit.lock.undo"), run: () => void replaced.undo() } });
      }),
    [onReplaced, head, t, toast, language],
  );
}

/**
 * The held changes of the map's head, each with the person's two ways to decide it.
 *
 * @returns the list, or nothing while none is held
 */
export function LockConflicts(): ReactElement | null {
  const t = messages.useT();
  const parts = useDocumentParts<unknown, never>();
  const held = parts.conflicts.filter((conflict: PartConflict) => conflict.key === HEAD);
  if (held.length === 0) {
    return null;
  }
  return (
    <section aria-label={t("edit.lock.conflictsLabel")} className="flex flex-col gap-2 border-b border-border/70 px-3 py-2.5" data-lock-conflicts="">
      <h3 className="flex items-center gap-1.5 text-caption font-medium text-state-outdated-text">
        <History aria-hidden className="size-3.5 shrink-0" />
        {t("edit.lock.conflictsLabel")}
      </h3>
      <ul className="flex flex-col gap-2">
        {held.map((conflict) => {
          // A change the rules did not let the person save is not someone else's: it is said so, and only the saved
          // version can be taken, as keeping theirs would be refused again.
          const lines = conflict.refused === true ? [t("conflictNotes.refused")] : conflict.paths.map((path) => conflictLine(t, path, parts.head, conflict.discarded));
          return (
            <li key={conflict.id} className="flex flex-col gap-1.5 rounded-[10px] border border-border bg-muted px-3 py-2 text-ui">
              {[...new Set(lines.length === 0 ? [t("edit.lock.conflictOther")] : lines)].map((line) => (
                <p key={line} className="text-pretty text-foreground">
                  {line}
                </p>
              ))}
              <div className="flex flex-wrap justify-end gap-1.5">
                {conflict.refused === true ? (
                  <Button variant="secondary" size="sm" onClick={() => parts.takeTheirs(conflict.id)}>
                    {t("conflictNotes.takeSaved")}
                  </Button>
                ) : (
                  <>
                    <Button variant="tertiary" size="sm" onClick={() => parts.takeTheirs(conflict.id)}>
                      {t("edit.lock.takeTheirs")}
                    </Button>
                    <Button variant="secondary" size="sm" onClick={() => parts.keepMine(conflict.id)}>
                      {t("edit.lock.keepMine")}
                    </Button>
                  </>
                )}
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
