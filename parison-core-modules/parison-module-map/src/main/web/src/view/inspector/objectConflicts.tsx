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
 * The map's held object edits: changes the server did not store because someone else changed or deleted the same
 * object first. They wait for the person's decision in a list at the top of the inspector, and at the field they
 * belong to while the object is selected; nothing of either person is written over unseen.
 *
 * @packageDocumentation
 */

import { useLanguage, useObjectConflicts, useObjectReplaced, useToast, useViewState } from "@parison/module-sdk";
import type { DocumentConflict, LiveJson, ObjectConflict } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { History } from "lucide-react";
import { useEffect, useMemo, useRef } from "react";
import type { ReactElement } from "react";

import { lockOf } from "../../edit/headEdits.ts";
import { isObjectTool } from "../../edit/objects/session.ts";
import { ObjectSelection } from "../../edit/objects/selection.ts";
import { useEditingState } from "../../edit/useEditing.ts";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { useLockNotice } from "./lockConflicts.tsx";
import { objectName } from "./PropertyForm.tsx";
import { changedBy } from "./actors.ts";
import { layerName } from "./describe.ts";

/** The object kind of a map's objects. */
const OBJECTS = "objects";

/**
 * Returns the held edits of the map's objects.
 *
 * @returns the conflicts and the decisions
 */
function useMapConflicts(): ReturnType<typeof useObjectConflicts> {
  const all = useObjectConflicts();
  const conflicts = useMemo(() => all.conflicts.filter((conflict) => conflict.part === OBJECTS), [all.conflicts]);
  return useMemo(() => ({ ...all, conflicts }), [all, conflicts]);
}

/**
 * Names a field of an object for people.
 *
 * @param t - the strings
 * @param conflict - the conflict, or the replaced value, whose place it is
 * @returns the field's label, or the property's own name for a custom property
 */
function fieldWords(t: MapT, conflict: Pick<ObjectConflict, "path">): string {
  const [field, element] = conflict.path;
  if (typeof element === "object") {
    return String(element.id);
  }
  switch (field) {
    case "name":
      return t("inspector.name");
    case "type":
      return t("inspector.className");
    case "x":
    case "y":
      return t("objectInspector.conflicts.position");
    case "width":
    case "height":
      return t("inspector.size");
    case "rotation":
      return t("inspector.rotation");
    case "visible":
      return t("objectInspector.visible");
    case "opacity":
      return t("objectInspector.opacity");
    case "text":
      return t("objectInspector.text");
    default:
      return String(field ?? "");
  }
}

/**
 * Puts a held value in words: a custom property by its value, text as it is, anything else as short JSON.
 *
 * @param value - the value
 * @returns the words
 */
function valueWords(value: LiveJson | undefined): string {
  if (value === undefined || value === null) {
    return "";
  }
  if (typeof value === "object" && !Array.isArray(value)) {
    const record = value as Readonly<Record<string, LiveJson>>;
    if ("value" in record) {
      return valueWords(record.value);
    }
    if (typeof record.text === "string") {
      return record.text;
    }
  }
  return typeof value === "object" ? JSON.stringify(value) : String(value);
}

/**
 * Returns the conflicts of one object as the inspector's fields read them, with places relative to the object: a top
 * field at `[field]`, a custom property's value at `["properties", { id, key: "name" }, "value"]`.
 *
 * @param layerId - the object's layer
 * @param id - the object's id
 * @returns the conflicts, for the `FieldConflicts` context of the object's form
 */
export function useFieldConflictsOf(layerId: string | null, id: string | null): readonly DocumentConflict[] {
  const { conflicts, keepMine, takeTheirs } = useMapConflicts();
  const t = messages.useT();
  return useMemo(
    () =>
      conflicts
        .filter((conflict) => conflict.kind === "edited" && conflict.layer === layerId && conflict.object === id)
        .map((conflict): DocumentConflict => {
          const element = typeof conflict.path[1] === "object";
          const valued = (side: LiveJson | undefined): boolean => typeof side === "object" && side !== null && !Array.isArray(side) && "value" in side;
          const byValue = element && valued(conflict.mine) && valued(conflict.theirs);
          const at = (side: LiveJson | undefined): unknown => (byValue ? (side as Readonly<Record<string, LiveJson>>).value : side);
          return {
            id: conflict.id,
            path: byValue ? [...conflict.path, "value"] : conflict.path,
            mine: at(conflict.mine),
            theirs: at(conflict.theirs),
            by: conflict.by === null ? null : { username: conflict.by.username, displayName: conflict.by.displayName },
            adds: false,
            place: fieldWords(t, conflict),
            keepMineEffect: undefined,
            takeTheirsEffect: undefined,
            keepMine: () => void keepMine(conflict.id),
            takeTheirs: () => void takeTheirs(conflict.id),
            setMine: () => undefined,
          };
        }),
    [conflicts, keepMine, takeTheirs, layerId, id, t],
  );
}

/**
 * Tells the person, once per new held edit, that a change of theirs waits for a decision, with the way to the list.
 *
 * @remarks
 * Mounted with the map view, so the notice comes whichever tab of the dock is open. Edits held because their layer
 * was locked meanwhile are named so, and that they are kept.
 */
export function useConflictNotice(): void {
  const { conflicts } = useMapConflicts();
  const toast = useToast();
  const t = messages.useT();
  const language = useLanguage();
  const { content, head } = useMapView();
  const [, setTab] = useViewState<string | null>("dockTab", null);
  // A value of this person that another person's decision replaced: said, with the way to put it back. Putting it back
  // is a new edit against what stands now, so a change made after the decision is held, never written over.
  useObjectReplaced((replaced) => {
    if (replaced.part !== OBJECTS) {
      return;
    }
    const info = content.objects(replaced.layer).get(replaced.object);
    const values = {
      person: changedBy(replaced.by, language) ?? replaced.by.displayName,
      field: fieldWords(t, replaced),
      object: info === undefined ? t("inspector.object") : objectName(t, info),
      mine: valueWords(replaced.mine),
      theirs: valueWords(replaced.theirs),
    };
    const key = replaced.theirs === undefined ? "replacedRemoved" : replaced.mine === undefined ? "replacedAdded" : "replaced";
    toast({ kind: "info", message: t(`objectInspector.conflicts.${key}`, values), action: { label: t("objectInspector.conflicts.undo"), run: () => void replaced.undo() } });
  });
  const seen = useRef<ReadonlySet<string> | null>(null);
  useEffect(() => {
    const ids = new Set(conflicts.map((conflict) => conflict.id));
    const before = seen.current;
    seen.current = ids;
    // Conflicts already held when the map opened, after a reload or from a tab closed before its edits were answered,
    // are named once, so the person finds them whichever panel is open.
    if (before === null) {
      if (conflicts.length > 0) {
        toast({ kind: "info", message: t("objectInspector.conflicts.waiting", { count: conflicts.length }), action: { label: t("objectInspector.conflicts.open"), run: () => setTab("inspector") } });
      }
      return;
    }
    const fresh = conflicts.filter((conflict) => !before.has(conflict.id));
    const first = fresh[0];
    if (first === undefined) {
      return;
    }
    const object = content.objects(first.layer).get(first.object);
    // Edits refused because their layer was locked meanwhile are said as such: they are kept, not lost to somebody.
    const locked = fresh.every((conflict) => conflict.locked);
    const layer = lockOf(head, first.layer)?.layer;
    toast({
      kind: "info",
      message: t(locked ? "objectInspector.conflicts.appearedLocked" : "objectInspector.conflicts.appeared", {
        count: fresh.length,
        object: object === undefined ? t("inspector.object") : objectName(t, object),
        layer: layer === undefined ? t("objectInspector.conflicts.aLayer") : layerName(t, layer),
      }),
      action: { label: t("objectInspector.conflicts.open"), run: () => setTab("inspector") },
    });
  }, [conflicts, toast, t, content, setTab, head]);
}

/**
 * Mounts {@link useConflictNotice} and the notice of replaced map settings inside the map view's context; draws
 * nothing.
 *
 * @returns nothing
 */
export function ConflictNotice(): null {
  useConflictNotice();
  useLockNotice();
  return null;
}

/**
 * The list of held edits at the top of the inspector: what the person wanted, what stands now and who changed it,
 * with the two ways to decide and a way to see the object. An edit held because its layer was locked meanwhile says
 * so; while the layer, or a group around it, stays locked its keeping button waits and a line says what to unlock.
 *
 * @returns the list, or nothing while no edit is held
 */
export function ObjectConflictList(): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const { conflicts, keepMine, takeTheirs } = useMapConflicts();
  const { content, stage, select, setActiveLayer, head } = useMapView();
  const editing = useEditingState();
  if (conflicts.length === 0) {
    return null;
  }
  const show = (conflict: ObjectConflict): void => {
    const middle = stage.cellAt({ x: stage.viewSize.width / 2, y: stage.viewSize.height / 2 });
    if (editing.enabled) {
      setActiveLayer(conflict.layer);
      if (!isObjectTool(editing.tool)) {
        editing.setTool("objects");
      }
      editing.objects.select(ObjectSelection.of([{ layerId: conflict.layer, id: conflict.object }]), true);
    }
    select({ kind: "object", layerId: conflict.layer, id: conflict.object, cell: middle, source: "list" });
  };
  return (
    <section className="flex flex-col gap-2" aria-label={t("objectInspector.conflicts.label")} data-object-conflicts="">
      <h3 className="flex items-center gap-1.5 text-caption font-medium text-state-outdated-text">
        <History aria-hidden className="size-3.5 shrink-0" />
        {t("objectInspector.conflicts.label")}
      </h3>
      <ul className="flex flex-col gap-2">
        {conflicts.map((conflict) => {
          const info = content.objects(conflict.layer).get(conflict.object);
          const object = info === undefined ? t("inspector.object") : objectName(t, info);
          // Mid-sentence the unknown person is lower case; where a sentence starts with them it is capitalized.
          const person = changedBy(conflict.by, language) ?? t(conflict.kind === "deleted" ? "objectInspector.someone" : "objectInspector.conflicts.someone");
          const loaded = conflict.kind === "deleted" || conflict.theirs !== undefined || conflict.kind === "edited";
          const lock = lockOf(head, conflict.layer);
          const layer = lock === null ? t("objectInspector.conflicts.aLayer") : layerName(t, lock.layer);
          // While the layer (or a group around it) stays locked, keeping would only be refused again.
          const stillLocked = lock !== null && lock.lockedBy !== null;
          const words = conflict.locked
            ? conflict.kind === "deleted"
              ? t("objectInspector.conflicts.lockedPlaced", { object, layer })
              : conflict.kind === "removed"
                ? t("objectInspector.conflicts.lockedDeleted", { object, layer })
                : t("objectInspector.conflicts.lockedEdited", { field: fieldWords(t, conflict), object, layer, mine: valueWords(conflict.mine) })
            : conflict.kind === "deleted"
              ? t("objectInspector.conflicts.deleted", { person, object })
              : conflict.kind === "removed"
                ? t("objectInspector.conflicts.removed", { person, object })
                : conflict.mine === undefined
                  ? t("objectInspector.conflicts.editedRemoved", { field: fieldWords(t, conflict), object, person, theirs: valueWords(conflict.theirs) })
                  : conflict.theirs === undefined
                    ? t("objectInspector.conflicts.editedAdded", { field: fieldWords(t, conflict), object, person, mine: valueWords(conflict.mine) })
                    : t("objectInspector.conflicts.edited", { field: fieldWords(t, conflict), object, person, mine: valueWords(conflict.mine), theirs: valueWords(conflict.theirs) });
          const [keep, take] = conflict.locked
            ? conflict.kind === "deleted"
              ? [t("objectInspector.conflicts.placeIt"), t("objectInspector.conflicts.discardMine")]
              : conflict.kind === "removed"
                ? [t("objectInspector.conflicts.deleteIt"), t("objectInspector.conflicts.keepObject")]
                : [t("objectInspector.conflicts.storeMine"), t("objectInspector.conflicts.discardMine")]
            : conflict.kind === "deleted"
              ? [t("objectInspector.conflicts.restore"), t("objectInspector.conflicts.leaveDeleted")]
              : conflict.kind === "removed"
                ? [t("objectInspector.conflicts.deleteAnyway"), t("objectInspector.conflicts.keepObject")]
                : [t("objectInspector.conflicts.keepMine"), t("objectInspector.conflicts.takeTheirs")];
          return (
            <li key={conflict.id} data-object-conflict={conflict.kind} className="flex flex-col gap-1.5 rounded-[10px] border border-border bg-muted px-3 py-2 text-ui">
              <p className="text-pretty break-words text-foreground">{words}</p>
              {loaded ? null : <p className="text-caption text-text-secondary">{t("objectInspector.conflicts.notLoaded")}</p>}
              {conflict.locked && stillLocked ? <p className="text-caption text-text-secondary">{t("objectInspector.conflicts.stillLocked", { layer: layerName(t, lock.lockedBy ?? lock.layer) })}</p> : null}
              <div className="flex flex-wrap justify-end gap-1.5">
                {info === undefined ? null : (
                  <Button variant="tertiary" size="sm" onClick={() => show(conflict)}>
                    {t("objectInspector.conflicts.show")}
                  </Button>
                )}
                <Button variant="tertiary" size="sm" onClick={() => takeTheirs(conflict.id)}>
                  {take}
                </Button>
                <Button variant="secondary" size="sm" disabled={!loaded || (conflict.locked && stillLocked)} onClick={() => keepMine(conflict.id)}>
                  {keep}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
