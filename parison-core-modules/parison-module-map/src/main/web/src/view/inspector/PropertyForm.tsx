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
 * The form that edits custom properties: typed fields from a schema, the properties no schema names, and the form
 * that adds one. The object inspector and the tileset editor both build on it.
 *
 * @remarks
 * Every field takes its value on Enter or when it is left, never on each key. Each entry of the form is something
 * with stored `properties`, such as a selected object or a tile; a change is sent to every entry through the form's
 * `send`, which the caller turns into one labeled step. Object references and locations need a surrounding map
 * view and fall back to plain fields elsewhere.
 *
 * @packageDocumentation
 */

import { useAsset, useAssetActions, useDraft, useHostClock, useLanguage, useObjectSearch, usePermissionsNow, useToast } from "@parison/module-sdk";
import type { ChangeOutcome, JsonPath, LiveJson } from "@parison/module-sdk";
import { Checkbox, Combobox, IconButton, Select } from "@parison/ui";
import type { ComboboxOption } from "@parison/ui";
import { FileSearch, MousePointerClick, OctagonX, Plus, RotateCcw, Trash2, X } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { ReactElement, ReactNode } from "react";

import { propertyAt, storedProperties, withAdded, withoutAt, withValueAt } from "../../edit/objects/properties.ts";
import type { PropertyChange, PropertyPath, PropertyShape, StoredProperty } from "../../edit/objects/properties.ts";
import { tidy } from "../../edit/objects/shapes.ts";
import { walkLayers } from "../../model/head.ts";
import { displayNameOf, humanize } from "../../model/objects.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { checkValue, fromTiled, localized, tiledFormOf, toTiled } from "../../model/schema.ts";
import type { SchemaField, SchemaProblem, Unit } from "../../model/schema.ts";
import { messages } from "../../messages.ts";
import { NOTE_READ_MS, useConflictAround, useFieldConflict } from "./fieldConflicts.ts";
import type { MapT } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { layerName } from "./describe.ts";
import { changedBy } from "./actors.ts";
import { useKeepDraft } from "./keptDrafts.tsx";
import { useObjectPick } from "../canvas/objectPick.ts";
import { findValue, useFollowedRows, valueKeyOf } from "./rows.ts";
import { LocationField, locationOfText, textOfLocation } from "../../embed/LocationField.tsx";

/** Something whose stored `properties` the form edits: a selected object, a tile. */
export interface FormEntry {
  /** The entry as stored. */
  readonly stored: Readonly<Record<string, LiveJson>>;
}

/** A field's value across the selection: the text they share, `null` where they differ, `undefined` where none is set. */
type Shared = string | null | undefined;

/** What the words of a change say it did. */
export type Done = "changed" | "added" | "removed";

/**
 * What became of a value a field handed over to be stored.
 *
 * @remarks
 * - `applied` and `unchanged`: the value is the stored one now.
 * - `locked`: an open conflict covers the place; nothing changed, and the field keeps the text until it is decided.
 * - `readOnly`: the person cannot change the place right now; nothing changed, and the field keeps the text.
 * - `gone`: what the field belonged to (a shape, a frame, a property, an object) is no longer there, because someone
 *   removed it meanwhile; nothing changed and nothing was created again.
 */
export type CommitOutcome = ChangeOutcome | "gone";

/** What every editor of the form needs. */
export interface FormContext {
  /** The strings. */
  readonly t: MapT;
  /** The interface language. */
  readonly language: string;
  /** The entries edited together: the selected objects, or the chosen tile. */
  readonly selected: readonly FormEntry[];
  /** The map being edited, for object references and locations; `null` outside a map view, where both are plain text. */
  readonly mapId: string | null;
  /**
   * Sends one labeled change to every entry.
   *
   * @param word - what the change did
   * @param field - the field's name, for the words
   * @param changes - the fields of one entry to send, or `null` to leave it alone; it is given the entry as it is
   *   stored at that moment, never as an editor showed it earlier, and every entry the change goes to
   * @param decided - whether the value is the person's decision against a value another person stored meanwhile,
   *   which that person is told of
   * @returns what became of the change; `gone` when none of the entries exists any more
   */
  readonly send: (word: Done, field: string, changes: (entry: FormEntry, all: readonly FormEntry[]) => Readonly<Record<string, LiveJson>> | null, decided?: boolean) => CommitOutcome;
  /**
   * Where the one entry edited sits in its document (a tile: `["tiles", { id: 12 }]`, the tileset: `[]`), so a field
   * of a property can show a conflict at its place; absent for several entries, or where conflicts do not apply.
   */
  readonly place?: JsonPath;
}

/** The Tiled types the inspector has words for. */
export type TiledType = "string" | "int" | "float" | "bool" | "color" | "file" | "object" | "class" | "list";

/** The types the "Add property" form offers, as Tiled names them. */
const ADDABLE: readonly TiledType[] = ["string", "int", "float", "bool", "color", "file", "object"];

/** The Tiled types the inspector has words for. */
const TILED_TYPES: ReadonlySet<string> = new Set<TiledType>([...ADDABLE, "class", "list"]);

/**
 * Tells whether a Tiled type is one the inspector has words for.
 *
 * @param type - the type
 * @returns whether it is
 */
export function isTiledType(type: string): type is TiledType {
  return TILED_TYPES.has(type);
}

/**
 * Returns the stored properties of a selected object.
 *
 * @param entry - the object
 * @returns its properties
 */
export function propertiesOf(entry: FormEntry): readonly StoredProperty[] {
  return storedProperties(entry.stored.properties);
}

/**
 * Returns the value the selection shares at a place of its properties.
 *
 * @param selected - the objects
 * @param path - the place
 * @returns the shared text, `null` for differing values, `undefined` when no object sets it
 */
function sharedAt(selected: readonly FormEntry[], path: PropertyPath): Shared {
  let shared: Shared;
  let first = true;
  for (const entry of selected) {
    const found = propertyAt(propertiesOf(entry), path);
    const value = found === undefined ? undefined : typeof found.value === "string" ? found.value : "";
    if (first) {
      shared = value;
      first = false;
    } else if (shared !== value) {
      return null;
    }
  }
  return shared;
}

/**
 * Returns a field for a stored property the schema does not name: typed by its Tiled type, members and items
 * included.
 *
 * @param property - the stored property
 * @returns the field
 */
export function fieldOfStored(property: StoredProperty): SchemaField {
  const name = typeof property.name === "string" ? property.name : "";
  const type = typeof property.type === "string" ? property.type : "string";
  const propertyType = typeof property.propertyType === "string" && property.propertyType !== "" ? { propertyType: property.propertyType } : {};
  switch (type) {
    case "int":
    case "float":
    case "bool":
    case "color":
    case "file":
    case "object":
      return { name, type, required: false, ...propertyType };
    case "class":
      return { name, type: "class", required: false, members: { closed: false, fields: storedProperties(property.members).map(fieldOfStored) }, ...propertyType };
    case "list":
      return { name, type: "list", required: false, item: { name: "", type: "text", required: false } };
    default: {
      const value = typeof property.value === "string" ? property.value : "";
      return { name, type: value.includes("\n") ? "multiline" : "text", required: false, ...propertyType };
    }
  }
}

/**
 * Returns the name people read for a field.
 *
 * @param field - the field
 * @param language - the interface language
 * @returns the label, or the name in words
 */
function labelOf(field: SchemaField, language: string): string {
  // A property's name is the person's own key, as Tiled and the game read it, so it is shown as written.
  return localized(field.label, language) ?? field.name;
}


/**
 * Returns the name of an object for the words of a change.
 *
 * @param t - the strings
 * @param object - the object
 * @returns its name, or its shape when it has none
 */
export function objectName(t: MapT, object: MapObjectInfo): string {
  return displayNameOf(object) ?? t("inspector.unnamedObject", { shape: t(`inspector.shapes.${object.gid !== 0 ? "tile" : object.shape}`) });
}

/**
 * Puts a schema problem in words.
 *
 * @param t - the strings
 * @param problem - the problem
 * @returns the sentence
 */
export function problemWords(t: MapT, problem: SchemaProblem): string {
  const limit = problem.limit ?? 0;
  switch (problem.code) {
    case "max-length":
      return t("objectInspector.problem.maxLength", { limit });
    case "required":
    case "integer":
    case "number":
    case "bool":
    case "color":
    case "enum":
    case "pattern":
    case "object":
      return t(`objectInspector.problem.${problem.code}`);
    default:
      return t(`objectInspector.problem.${problem.code}`, { limit });
  }
}

/**
 * Returns the short sign of a unit.
 *
 * @param t - the strings
 * @param unit - the unit
 * @returns the sign
 */
function unitSign(t: MapT, unit: Unit): string {
  return t(`objectInspector.units.${unit}`);
}

/**
 * Says the range of a number field, with its unit.
 *
 * @param t - the strings
 * @param field - the field
 * @returns the words, or `null` for a field without a range
 */
function rangeWords(t: MapT, field: SchemaField): string | null {
  const unit = field.unit === undefined ? "" : ` ${unitSign(t, field.unit)}`;
  if (field.min !== undefined && field.max !== undefined) {
    return t("objectInspector.range.both", { min: field.min, max: field.max, unit });
  }
  if (field.min !== undefined) {
    return t("objectInspector.range.min", { min: field.min, unit });
  }
  if (field.max !== undefined) {
    return t("objectInspector.range.max", { max: field.max, unit });
  }
  return null;
}

// ---------------------------------------------------------------------------------------------------------------
// Inputs

/**
 * A problem with a value, said with its icon and words in the problem color.
 *
 * @param props - the id the field names in `aria-describedby`, and the words
 * @returns the line
 */
function Problem(props: { readonly id?: string; readonly children: ReactNode }): ReactElement {
  return (
    <p id={props.id} className="flex items-start gap-1 text-caption text-state-problem-text" data-problem="">
      <OctagonX aria-hidden className="mt-0.5 size-3.5 shrink-0" />
      <span className="min-w-0">{props.children}</span>
    </p>
  );
}

/**
 * Since when each "changed meanwhile" note has been on screen, by the place of its field (or its label), so a field
 * drawn anew at the same place goes on counting from when the note first appeared there.
 */
const NOTES_SHOWN = new Map<string, { readonly key: string; readonly at: number }>();

/** The classes of a field a person types into. */
const FIELD_CLASS =
  "h-7 w-full min-w-0 rounded-[7px] border border-field-edge bg-background px-2 text-ui text-foreground outline-none placeholder:text-muted-foreground focus-visible:ring-2 focus-visible:ring-ring aria-invalid:border-destructive read-only:bg-muted";

/**
 * A text field that takes its value on Enter or when it is left, and puts it back on Escape; a value that does not
 * fit is kept in the field with its words, and not taken.
 *
 * A field whose value met another person's save while the person's own was unsaved (a conflict of the document) shows
 * the person's value as if typed, with the note that the stored value changed meanwhile: Enter keeps the person's
 * value, Escape takes the stored one, and another value typed and committed decides it as well. Leaving the field
 * decides nothing; the conflict waits.
 *
 * What `onCommit` answers decides what happens to the typed text: a value that was stored ends the draft; one that an
 * open conflict or a lost right kept out stays in the field with a line that says why, and Enter tries again; one
 * whose element is gone ends in a notice that quotes the text and offers to copy it. The same holds when the field
 * goes away with typed text. `onCommit` must change the document as it is at that moment, and only the field's own
 * element: it may run after the render it was made in, when the list around the element has changed.
 *
 * @param props - the id, the value (`null` for mixed), the words for an empty field, the check, what a new value does,
 *   whether it holds several lines, how it is typed, its description, whether it is set in figures, the place of
 *   its value where a conflict can sit at it, and for a value without a place of its own (a member, a list item) the
 *   place it lies `within`
 * @returns the field
 */
export function CommitField(props: {
  readonly id: string;
  readonly value: string | null;
  readonly placeholder?: string;
  readonly check?: (text: string) => string | null;
  readonly onCommit: (text: string, decided: boolean) => CommitOutcome;
  readonly multiline?: boolean;
  readonly inputMode?: "text" | "numeric" | "decimal";
  readonly describedBy?: string;
  readonly figures?: boolean;
  readonly step?: number;
  readonly label?: string;
  readonly place?: JsonPath | undefined;
  readonly noteId?: string;
  readonly within?: JsonPath | undefined;
}): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const shown = props.value ?? "";
  // A draft exists only while the person types: it remembers the value it started from, so a value that changes
  // under it (another person's save, an undo) is noticed instead of either replacing the typing or being written over
  // without a word. A commit ends the draft, so no typed text lingers to come back when the field later shows the
  // value it started from again.
  // A draft the document did not take (an open conflict, a right that is gone) remembers why, and stays.
  const [kept, setDraft] = useState<{ readonly base: string; readonly text: string; readonly problem: string | null; readonly waits?: "locked" | "readOnly" } | null>(null);
  // A draft whose text is still the value it started from holds nothing of the person's: when the value moves under
  // it, the field simply shows the new value.
  const ownDraft = kept !== null && kept.text === kept.base && kept.base !== shown ? null : kept;
  // A conflict of exactly the field's place shows the person's value as a draft, with the saved one and who saved it,
  // until they decide; a field inside a larger place in conflict says that it is part of it.
  const found = useFieldConflict(props.place);
  const conflict = found === null || !found.exact
    ? undefined
    : { mine: found.mine, theirs: found.theirs, keep: found.conflict.keepMine, take: found.conflict.takeTheirs };
  const partOf = found !== null && !found.exact ? found.conflict : null;
  const conflictAround = useConflictAround(props.within);
  const person = changedBy(found?.conflict.by, language);
  const draft = ownDraft ?? (conflict === undefined ? null : { base: shown, text: conflict.mine, problem: null });
  const text = draft === null ? shown : draft.text;
  const problem = draft?.problem ?? (ownDraft?.waits === undefined ? null : t(ownDraft.waits === "locked" ? "objectInspector.waitsForConflict" : "objectInspector.waitsForRights"));
  const changedMeanwhile = conflict !== undefined || (draft !== null && draft.base !== shown && draft.text !== shown);
  const meanwhileValue = conflict === undefined ? shown : conflict.theirs;
  const errorId = `${props.id}-problem`;
  const keepDraft = useKeepDraft();
  const fieldName = (): string => {
    const labelled = props.label ?? globalThis.document.querySelector(`label[for="${CSS.escape(props.id)}"]`)?.textContent?.trim() ?? "";
    return labelled === "" ? t("objectInspector.thisField") : labelled;
  };
  // A key decides against the other value only once its note has been on screen for a moment; one pressed before
  // that was on its way before the person could read it, so it only shows the note again (see NOTE_READ_MS).
  const clock = useHostClock();
  // The note is what the person reads: the other value. A re-read that renews the conflict with the same value, or
  // turns a changed draft into a held conflict, shows nothing new.
  const noteKey = changedMeanwhile ? meanwhileValue : null;
  // Where the note stands on screen: a field drawn anew at the same place (another render of its row) shows the same
  // note on, so the time it has been visible is kept per place, not per field instance.
  const spot = props.place === undefined ? (props.label ?? props.id) : JSON.stringify(props.place);
  const noteShown = useRef<{ readonly key: string; readonly at: number } | null>(NOTES_SHOWN.get(spot) ?? null);
  useEffect(() => {
    if (noteKey === null) {
      noteShown.current = null;
      NOTES_SHOWN.delete(spot);
    } else if (noteShown.current?.key !== noteKey) {
      noteShown.current = { key: noteKey, at: clock.now() };
      NOTES_SHOWN.set(spot, noteShown.current);
    }
  }, [noteKey, clock, spot]);
  const [reminded, setReminded] = useState<string | null>(null);
  const tooSoon = (): boolean => {
    const shownAt = noteShown.current;
    if (noteKey === null) {
      return false;
    }
    if (shownAt?.key === noteKey && clock.now() - shownAt.at >= NOTE_READ_MS) {
      return false;
    }
    setReminded(noteKey);
    return true;
  };
  // A field in a narrow row leaves the note about a conflict to its row (see {@link FieldConflictNote}).
  const meanwhileId = found !== null && props.noteId !== undefined ? props.noteId : `${props.id}-meanwhile`;
  // Answers whether nothing of the typing is left in the field: it was stored, or there was nothing to store.
  const commit = (next: string): boolean => {
    if (conflict !== undefined) {
      setDraft(null);
      if (next === conflict.mine) {
        conflict.keep();
        return true;
      }
      conflict.take();
      if (next === conflict.theirs) {
        return true;
      }
    }
    if (draft === null && next === shown) {
      return true;
    }
    if (draft !== null && next === draft.base) {
      // The person typed and took it back: nothing of theirs to store, and a newer value is never written over.
      setDraft(null);
      return true;
    }
    if (next === shown && props.value !== null) {
      setDraft(null);
      return true;
    }
    if (next === "" && props.value === null) {
      // Leaving a mixed field without typing keeps every object's own value.
      setDraft(null);
      return true;
    }
    const found = props.check?.(next) ?? null;
    if (found !== null) {
      setDraft({ base: draft?.base ?? shown, text: next, problem: found });
      return false;
    }
    // A value stored over a note the person read is their decision against the other value, which its author is told.
    const outcome = props.onCommit(next, changedMeanwhile);
    // An element that is gone under a conflict that covers the field was removed by the other side of that conflict:
    // the text waits for the decision, like any edit of a place in conflict.
    const waits = outcome === "locked" || (outcome === "gone" && (partOf !== null || conflictAround)) ? "locked" : outcome === "readOnly" ? "readOnly" : null;
    if (waits !== null) {
      setDraft({ base: draft?.base ?? shown, text: next, problem: null, waits });
      return false;
    }
    setDraft(null);
    if (outcome === "gone") {
      keepDraft({ message: t("objectInspector.draftGone", { text: next, field: fieldName() }), text: next }, "info");
    }
    return true;
  };
  const type = (value: string): void => setDraft({ base: draft?.base ?? shown, text: value, problem: null });
  // A field that goes away while the person types in it (another tile or object chosen, the panel closed) stores what
  // was typed, as leaving it would: the browser sends no blur to a field it removes. What cannot be stored is never
  // dropped without a word: a draft that met a newer value, one with a problem, one whose element is gone, or one the
  // person may no longer store is kept in the panel's list of texts that were not stored (or said in a toast where no
  // panel keeps one), with the typed text and the way to store it anyway or to copy it.
  // The permissions as they are when the field goes away, which its last render may not have seen.
  const permissionsNow = usePermissionsNow();
  const pending = useRef<{ readonly draft: typeof ownDraft; readonly shown: string; readonly commit: (text: string, decided: boolean) => CommitOutcome; readonly check: ((text: string) => string | null) | undefined; readonly mixed: boolean; readonly field: string }>({ draft: null, shown, commit: props.onCommit, check: props.check, mixed: props.value === null, field: "" });
  useEffect(() => {
    const labelled = props.label ?? globalThis.document.querySelector(`label[for="${CSS.escape(props.id)}"]`)?.textContent?.trim() ?? "";
    pending.current = { draft: ownDraft, shown, commit: props.onCommit, check: props.check, mixed: props.value === null, field: labelled };
  });
  useEffect(
    () => () => {
      const { draft: open, shown: now, commit: store, check, mixed, field: name } = pending.current;
      if (open === null || open.text === open.base || open.text === now || (mixed && open.text === "")) {
        return;
      }
      const text = open.text;
      const field = name === "" ? t("objectInspector.thisField") : name;
      if (!permissionsNow().canEdit) {
        keepDraft({ message: t("objectInspector.draftNoRights", { text, field }), text }, "error");
        return;
      }
      const problem = open.problem ?? check?.(text) ?? null;
      if (problem !== null) {
        keepDraft({ message: t("objectInspector.draftInvalid", { text, field, problem }), text }, "error");
        return;
      }
      // What the document does not take is kept with the typed text: the field is gone. A text an open conflict kept
      // out can be stored once the conflict is decided, so its line offers to try again.
      // "Use mine" over a value that changed meanwhile is the person's decision against it.
      const decided = open.base !== now;
      const hand = (): void => {
        const outcome = store(text, decided);
        if (outcome === "gone") {
          keepDraft({ message: t("objectInspector.draftGone", { text, field }), text }, "info");
        } else if (outcome === "locked") {
          keepDraft({ message: t("objectInspector.draftLocked", { text, field }), text, again: { label: t("objectInspector.storeNow"), run: hand } }, "error");
        } else if (outcome === "readOnly") {
          keepDraft({ message: t("objectInspector.draftNoRights", { text, field }), text }, "error");
        }
      };
      if (open.base !== now) {
        keepDraft({ message: t("objectInspector.draftKeptOut", { text, field, value: now === "" ? t("objectInspector.notSet") : now }), text, again: { label: t("objectInspector.useMine"), run: hand } }, "info");
        return;
      }
      hand();
    },
    // The cleanup reads the latest state from the ref; it runs once, when the field goes away.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [],
  );
  // Typing is the person's until it is stored: never shown as saved, stored when the page goes away and before a
  // save. Without the person's word a value someone else stored meanwhile is never replaced: that typing, one with a
  // problem and one that waits for a conflict or a right stays in the field, counted as unsaved. When the field goes
  // away, the effect above deals with what is left; a draft stored here leaves it nothing to do.
  const ownTyping = ownDraft !== null && ownDraft.text !== ownDraft.base && ownDraft.text !== shown && !(props.value === null && ownDraft.text === "");
  useDraft(
    `property:${props.id}`,
    !ownTyping
      ? null
      : {
          flush: () => {
            if (changedMeanwhile || !commit(text)) return false;
            pending.current = { ...pending.current, draft: null };
            return true;
          },
        },
  );
  const noteValue = meanwhileValue === "" ? t("objectInspector.notSet") : meanwhileValue;
  const noteText = person === null || conflict === undefined ? t("objectInspector.changedMeanwhile", { value: noteValue }) : t("objectInspector.changedMeanwhileBy", { value: noteValue, person });
  const describedBy = [problem === null ? null : errorId, changedMeanwhile || partOf !== null ? meanwhileId : null, props.describedBy ?? null].filter((id) => id !== null).join(" ");
  const common = {
    id: props.id,
    value: text,
    placeholder: props.value === null ? t("objectInspector.mixed") : props.placeholder,
    "aria-invalid": problem !== null ? true : undefined,
    "aria-describedby": describedBy === "" ? undefined : describedBy,
    ...(props.label === undefined ? {} : { "aria-label": props.label }),
    // Leaving the field stores the typing, except over a value another person stored meanwhile: that waits for Enter
    // (keep mine) or Escape (take theirs), as the note under the field says.
    onBlur: () => {
      if (!changedMeanwhile) {
        commit(text);
      }
    },
  };
  return (
    <div className="flex min-w-0 flex-1 flex-col gap-1">
      {props.multiline === true ? (
        <textarea
          {...common}
          rows={3}
          onChange={(event) => type(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
              event.preventDefault();
              if (!tooSoon()) {
                commit(text);
              }
            } else if (event.key === "Escape" && draft !== null) {
              event.preventDefault();
              event.stopPropagation();
              if (!tooSoon()) {
                setDraft(null);
                conflict?.take();
              }
            }
          }}
          className={`${FIELD_CLASS} h-auto min-h-16 resize-y py-1${found === null ? "" : " border-state-outdated-text"}`}
        />
      ) : (
        <input
          {...common}
          type="text"
          inputMode={props.inputMode ?? "text"}
          onChange={(event) => type(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Enter") {
              event.preventDefault();
              if (!tooSoon()) {
                commit(text);
              }
            } else if (event.key === "Escape" && draft !== null) {
              event.preventDefault();
              event.stopPropagation();
              if (!tooSoon()) {
                setDraft(null);
                conflict?.take();
              }
            } else if (props.step !== undefined && (event.key === "ArrowUp" || event.key === "ArrowDown")) {
              const base = Number(text.replace(",", "."));
              if (Number.isFinite(base) && text.trim() !== "") {
                event.preventDefault();
                const next = String(tidy(base + (event.key === "ArrowUp" ? props.step : -props.step)));
                if (conflict === undefined) {
                  if (!changedMeanwhile || !tooSoon()) {
                    commit(next);
                  }
                } else {
                  // In a conflict the arrows change the person's draft; Enter keeps it, Escape takes theirs.
                  setDraft({ base: shown, text: next, problem: null });
                }
              }
            }
          }}
          className={`${FIELD_CLASS}${props.figures === true ? " figures" : ""}${found === null ? "" : " border-state-outdated-text"}`}
        />
      )}
      {found !== null && props.noteId !== undefined ? null : changedMeanwhile ? (
        <>
          <p
            id={meanwhileId}
            className={`text-caption ${conflict === undefined ? "text-text-secondary" : "text-state-outdated-text"}${reminded === noteKey ? " font-medium" : ""}`}
            role="status"
            data-field-conflict={conflict === undefined ? undefined : ""}
            data-note-reminded={reminded === noteKey ? "" : undefined}
          >
            {noteText}
          </p>
          {/* Said again for screen readers when a key came before the note could be read. */}
          <span className="sr-only" aria-live="assertive">
            {reminded === noteKey ? t("objectInspector.readNoteFirst", { note: noteText }) : ""}
          </span>
        </>
      ) : partOf !== null ? (
        <p id={meanwhileId} className="text-caption text-state-outdated-text" role="status" data-field-conflict="">
          {t("objectInspector.partOfConflict", { person: person ?? t("objectInspector.someone"), place: partOf.place })}
        </p>
      ) : null}
      {/* A key pressed before the note could be read decides nothing; the field says so where the eyes are. */}
      {noteKey !== null && reminded === noteKey ? (
        <p aria-hidden className="text-caption font-medium text-state-outdated-text" data-read-note-first="">
          {t("objectInspector.readNoteFirstShort")}
        </p>
      ) : null}
      {problem === null ? null : <Problem id={errorId}>{problem}</Problem>}
    </div>
  );
}

/**
 * The note about a conflict at a field's place, for a row of narrow fields that cannot each hold it: it says what the
 * field itself would say, and the field names it in `aria-describedby` when given the same `id` as `noteId`.
 *
 * @param props - the field's place and the note's id
 * @returns the note, or nothing without a conflict there
 */
export function FieldConflictNote(props: { readonly place: JsonPath | undefined; readonly id: string }): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const found = useFieldConflict(props.place);
  if (found === null) {
    return null;
  }
  const person = changedBy(found.conflict.by, language) ?? t("objectInspector.someone");
  const value = found.theirs === "" ? t("objectInspector.notSet") : found.theirs;
  return (
    <p id={props.id} className="text-caption text-pretty text-state-outdated-text" role="status" data-field-conflict="">
      {found.exact
        ? t("objectInspector.changedMeanwhileBy", { value, person })
        : t("objectInspector.partOfConflict", { person, place: found.conflict.place })}
    </p>
  );
}

/**
 * One row of the form: a label beside its editor, a description and a problem below, and buttons at its end.
 *
 * @param props - the label, the id it names, the description, a stored value's problem, the editor, the buttons, and
 *   whether the editor takes the row's whole width under its label
 * @returns the row
 */
export function Row(props: {
  readonly label: string;
  readonly htmlFor?: string;
  readonly hint?: string | null;
  readonly hintId?: string;
  readonly problem?: string | null;
  readonly problemId?: string;
  readonly caption?: string;
  readonly children: ReactNode;
  readonly actions?: ReactNode;
  readonly wide?: boolean;
  readonly name?: string;
}): ReactElement {
  const label =
    props.htmlFor === undefined ? (
      <span className="min-w-0 truncate pt-1 text-ui text-text-secondary">{props.label}</span>
    ) : (
      <label htmlFor={props.htmlFor} className="min-w-0 truncate pt-1 text-ui text-text-secondary" title={props.label}>
        {props.label}
      </label>
    );
  return (
    <div data-property={props.name} className={`group ${props.wide === true ? "flex flex-col gap-1" : "grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] items-start gap-2"}`}>
      <div className="flex min-w-0 flex-col">
        {label}
        {props.caption === undefined ? null : <span className="truncate text-caption text-muted-foreground">{props.caption}</span>}
      </div>
      <div className="flex min-w-0 flex-col gap-1">
        <div className="flex min-w-0 items-start gap-1">
          {props.children}
          {props.actions === undefined || props.actions === null ? null : (
            // Where a pointer can hover, the row's own buttons wait until the row is hovered or focused, so a long
            // list of properties reads as values, not as a column of icons.
            <span className="flex shrink-0 items-start transition-opacity group-focus-within:opacity-100 group-hover:opacity-100 motion-reduce:transition-none [@media(hover:hover)]:opacity-0">
              {props.actions}
            </span>
          )}
        </div>
        {props.hint === undefined || props.hint === null ? null : (
          <p id={props.hintId} className="text-caption text-text-secondary">
            {props.hint}
          </p>
        )}
        {props.problem === undefined || props.problem === null ? null : <Problem {...(props.problemId === undefined ? {} : { id: props.problemId })}>{props.problem}</Problem>}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------------------------------------------
// Property editors

/** What an editor of one property gets. */
interface EditorProps {
  /** The form. */
  readonly form: FormContext;
  /** The field. */
  readonly field: SchemaField;
  /** Where the property is. */
  readonly path: PropertyPath;
  /** The shape of each step of the path, for creating what is not set yet. */
  readonly shapes: readonly PropertyShape[];
  /** Whether the schema names the field, so it can be reset rather than removed. */
  readonly typed: boolean;
  /** The words of the field's Tiled type, for properties no schema names. */
  readonly caption?: string;
  /**
   * How many leading steps of the place must be stored for a new value to apply; 0 when absent. A field a schema
   * names is created by its first value, so it needs none. A property no schema names exists only as stored: a value
   * for one that someone removed meanwhile is not stored, and never creates it again.
   */
  readonly must?: number;
  /**
   * Finds the place in an entry's properties as they are stored now, for a place that has no name of its own (an item
   * of a list, and everything in it): `null` when it is gone. Absent for a place found by its names, which is `path`.
   *
   * @param properties - the entry's stored properties
   * @returns the place now, or `null`
   */
  readonly locate?: (properties: readonly StoredProperty[]) => PropertyPath | null;
}

/**
 * Finds where an editor's property is in an entry's properties as they are stored now.
 *
 * @param props - the editor's properties
 * @param properties - the entry's stored properties
 * @returns the place, or `null` when what must be stored for it is gone
 */
function placeNow(props: EditorProps, properties: readonly StoredProperty[]): PropertyPath | null {
  const at = props.locate === undefined ? props.path : props.locate(properties);
  if (at === null) {
    return null;
  }
  const must = props.must ?? 0;
  return must === 0 || propertyAt(properties, at.slice(0, must)) !== undefined ? at : null;
}

/**
 * Sends a new value for a property to every selected object, as each is stored at that moment.
 *
 * @remarks
 * The value is set in each entry's own current properties, so it touches nothing but its property. When the property
 * must be stored already and no entry holds it any more, nothing is sent and nothing is created.
 *
 * @param props - the editor's properties
 * @param change - the value and reference
 * @param label - the field's name for the words
 * @param decided - whether the value is the person's decision against a value another person stored meanwhile
 * @returns what became of the value
 */
function setProperty(props: EditorProps, change: PropertyChange, label: string, decided = false): CommitOutcome {
  let stands = false;
  const outcome = props.form.send("changed", label, (entry, all) => {
    // Several entries share a field when any of them holds the property; the others get it with the value.
    if (!all.some((other) => placeNow(props, propertiesOf(other)) !== null)) {
      return null;
    }
    stands = true;
    const properties = propertiesOf(entry);
    return { properties: withValueAt(properties, placeNow(props, properties) ?? props.path, change, props.shapes) as LiveJson };
  }, decided);
  return stands ? outcome : "gone";
}

/**
 * Returns the function that says a change did nothing because its property is gone, for the controls that hold no
 * typed text (a box, a list, a chooser); a field with typed text says it itself, with the text.
 *
 * @returns the function: it takes what became of the change and the field's name, and returns the outcome
 */
function useGoneNotice(): (outcome: CommitOutcome, field: string) => CommitOutcome {
  const toast = useToast();
  const t = messages.useT();
  return (outcome, field) => {
    if (outcome === "gone") {
      toast({ kind: "info", message: t("objectInspector.gone", { field }) });
    }
    return outcome;
  };
}

/**
 * Edits one property by its field's type: text and numbers in a field, booleans in a box, enums in a list or as
 * boxes, colors with a swatch, references with their pickers, class values and lists with their members and items.
 *
 * @param props - the form, the field, the place and how to create it
 * @returns the editor
 */
export function PropertyEditor(props: EditorProps): ReactElement {
  const { form, field, path, typed } = props;
  const { t, language, selected } = form;
  const documentId = form.mapId;
  const id = useId();
  const hintId = `${id}-hint`;
  const label = labelOf(field, language);
  const shared = sharedAt(selected, path);
  const set = shared !== undefined;
  const value = shared === undefined ? "" : shared;
  const mixed = shared === null;
  const stored = shared ?? "";
  const storedProblem = set && !mixed ? checkValue(field, stored) : null;
  const problemId = `${id}-stored`;
  const description = localized(field.description, language);
  const range = field.type === "int" || field.type === "float" ? rangeWords(t, field) : null;
  const hint = [description, range, field.type === "vector" ? t("objectInspector.vector", { count: field.arity ?? 2 }) : null].filter((part) => part !== null && part !== undefined).join(" · ");
  const placeholder = field.default === undefined || field.default === "" ? t("objectInspector.notSet") : t("objectInspector.defaultValue", { value: field.default });
  const said = useGoneNotice();
  const commit = (text: string, decided = false): CommitOutcome => setProperty(props, { value: text }, label, decided);
  const choose = (text: string): void => void said(commit(text), label);
  // A top-level property's value has a place of its own in the document, where a conflict can sit.
  const place: JsonPath | undefined = form.place === undefined || path.length !== 1 ? undefined : [...form.place, "properties", { id: String(path[0]), key: "name" }, "value"];
  // A member or an item has no place of its own; it lies within its top-level property.
  const within: JsonPath | undefined = form.place === undefined || path.length === 1 ? undefined : [...form.place, "properties", { id: String(path[0]), key: "name" }];
  const check = (text: string): string | null => {
    const problem = checkValue(field, text);
    return problem === null ? null : problemWords(t, problem);
  };

  // A typed property that holds its default needs no reset: taking it away changes nothing anyone sees.
  const atDefault = typed && set && !mixed && field.default !== undefined && JSON.stringify(fromTiled(field, stored)) === JSON.stringify(fromTiled(field, field.default));
  // A reference field without a class default has its own clear button; a reset beside it would say the same.
  const clears = typed && field.default === undefined && (field.type === "location" || field.type === "object" || field.type === "file");
  const remove =
    !set || atDefault || clears ? null : (
      <IconButton
        label={typed ? t("objectInspector.reset", { name: label }) : t("objectInspector.remove", { name: label })}
        icon={typed ? <RotateCcw /> : <Trash2 />}
        tooltip
        onClick={(event) => {
          // The row goes away with its button; the focus moves to the section's "Add property", not to the page.
          const scope = event.currentTarget.closest("section, fieldset, form");
          form.send("removed", label, (entry) => {
            const properties = propertiesOf(entry);
            const at = placeNow(props, properties);
            return at === null || propertyAt(properties, at) === undefined ? null : { properties: withoutAt(properties, at) as LiveJson };
          });
          globalThis.setTimeout(() => scope?.querySelector<HTMLElement>("[data-add-property]")?.focus(), 0);
        }}
        className="size-7 shrink-0"
      />
    );

  if (field.type === "class") {
    return <ClassEditor {...props} label={label} remove={remove} />;
  }
  if (field.type === "list") {
    return <ListEditor {...props} label={label} remove={remove} />;
  }

  let editor: ReactNode;
  switch (field.type) {
    case "bool": {
      const checked = mixed ? "indeterminate" : (set ? stored : (field.default ?? "false")) === "true";
      editor = (
        <div className="flex h-7 items-center">
          <Checkbox id={id} checked={checked} aria-describedby={hint === "" ? undefined : hintId} onCheckedChange={(next) => choose(next ? "true" : "false")} />
        </div>
      );
      break;
    }
    case "enum": {
      const names = mixed ? [] : ((fromTiled(field, set ? stored : (field.default ?? "")) as readonly string[] | null) ?? []);
      if (field.flags === true) {
        return (
          <fieldset className="flex flex-col gap-1">
            <legend className="mb-1 flex w-full items-center gap-1 text-ui text-text-secondary">
              <span className="min-w-0 flex-1 truncate">{label}</span>
              {mixed ? <span className="text-caption text-muted-foreground">{t("objectInspector.mixed")}</span> : null}
              {remove}
            </legend>
            <div className="flex flex-wrap gap-x-3 gap-y-1 ps-0.5">
              {(field.values ?? []).map((name) => {
                const boxId = `${id}-${name}`;
                return (
                  <span key={name} className="inline-flex items-center gap-1.5">
                    <Checkbox
                      id={boxId}
                      checked={mixed ? "indeterminate" : names.includes(name)}
                      onCheckedChange={(next) => choose(toTiled(field, next ? [...names, name] : names.filter((other) => other !== name)))}
                    />
                    <label htmlFor={boxId} className="text-ui text-foreground">
                      {humanize(name)}
                    </label>
                  </span>
                );
              })}
            </div>
            {storedProblem === null ? null : <Problem>{problemWords(t, storedProblem)}</Problem>}
          </fieldset>
        );
      }
      editor = (
        <Select
          id={id}
          value={mixed ? "" : (names[0] ?? "")}
          placeholder={mixed ? t("objectInspector.mixed") : t("objectInspector.notSet")}
          options={(field.values ?? []).map((name) => ({ value: name, label: humanize(name) }))}
          onValueChange={(name) => choose(toTiled(field, [name]))}
          aria-describedby={hint === "" ? undefined : hintId}
          aria-invalid={storedProblem === null ? undefined : true}
          className="h-7 min-w-0 flex-1"
        />
      );
      break;
    }
    case "color":
      editor = <ColorEditor id={id} value={value} placeholder={placeholder} check={check} onCommit={commit} name={label} />;
      break;
    case "file":
      editor = <FileEditor form={form} path={path} props={props} label={label} />;
      break;
    case "object":
      editor =
        documentId === null ? (
          <CommitField id={id} value={value} placeholder={placeholder} check={check} onCommit={commit} inputMode="numeric" figures place={place} {...(hint === "" ? {} : { describedBy: hintId })} />
        ) : (
          <ObjectRefEditor id={id} form={form} path={path} props={props} label={label} />
        );
      break;
    case "location":
      editor = mixed ? (
        <span className="pt-1 text-ui text-text-secondary">{t("objectInspector.mixed")}</span>
      ) : (
        <LocationField
          bare
          {...(documentId === null ? {} : { startMap: documentId })}
          label={label}
          value={locationOfText(stored)}
          onChange={(next) => choose(next === null ? "" : textOfLocation(next))}
          {...(field.kinds === undefined ? {} : { accepts: field.kinds })}
        />
      );
      break;
    default: {
      const numeric = field.type === "int" || field.type === "float";
      editor = (
        <span className="flex min-w-0 flex-1 items-start gap-1.5">
          <CommitField
            id={id}
            value={value}
            placeholder={placeholder}
            check={check}
            onCommit={commit}
            place={place}
            within={within}
            multiline={field.type === "multiline"}
            inputMode={field.type === "int" ? "numeric" : field.type === "float" || field.type === "vector" ? "decimal" : "text"}
            figures={numeric || field.type === "vector"}
            {...(numeric ? { step: field.step ?? 1 } : {})}
            {...(hint === "" ? {} : { describedBy: hintId })}
          />
          {field.unit === undefined ? null : <span className="flex h-7 shrink-0 items-center text-caption text-text-secondary">{unitSign(t, field.unit)}</span>}
        </span>
      );
    }
  }
  return (
    <Row
      label={label}
      htmlFor={field.type === "file" || (field.type === "object" && documentId !== null) || field.type === "location" ? undefined : id}
      hint={hint === "" ? null : hint}
      hintId={hintId}
      problem={storedProblem === null ? null : problemWords(t, storedProblem)}
      problemId={problemId}
      {...(props.caption === undefined ? {} : { caption: props.caption })}
      actions={remove}
      wide={field.type === "multiline" || field.type === "location"}
      {...(path.length === 1 ? { name: field.name } : {})}
    >
      {editor}
    </Row>
  );
}

/**
 * A color: a swatch that opens the system's color chooser, and the text Tiled writes (`#AARRGGBB`).
 *
 * @param props - the id, the value (`null` for mixed), the words for an empty field, the check, what a new value does
 *   and the field's name
 * @returns the editor
 */
function ColorEditor(props: {
  readonly id: string;
  readonly value: string | null;
  readonly placeholder: string;
  readonly check: (text: string) => string | null;
  readonly onCommit: (text: string) => CommitOutcome;
  readonly name: string;
}): ReactElement {
  const t = messages.useT();
  const said = useGoneNotice();
  const chooser = useRef<HTMLInputElement | null>(null);
  const value = props.value ?? "";
  const hex = /^#[0-9a-fA-F]{8}$/.test(value) ? `#${value.slice(3)}` : /^#[0-9a-fA-F]{6}$/.test(value) ? value : "#000000";
  const alpha = /^#[0-9a-fA-F]{8}$/.test(value) ? value.slice(1, 3) : "ff";
  const latest = useRef<(text: string) => void>(() => undefined);
  useEffect(() => {
    latest.current = (text) => void said(props.onCommit(text), props.name);
  });
  useEffect(() => {
    const input = chooser.current;
    if (input === null) {
      return undefined;
    }
    // The chooser's `change` fires once when the person settles on a color; React's onChange fires on every move.
    const onChange = (): void => latest.current(`#${alpha}${input.value.slice(1)}`.toLowerCase());
    input.addEventListener("change", onChange);
    return () => input.removeEventListener("change", onChange);
  }, [alpha]);
  return (
    <span className="flex min-w-0 flex-1 items-start gap-1.5">
      <span className="relative size-7 shrink-0 overflow-hidden rounded-[7px] border border-field-edge focus-within:ring-2 focus-within:ring-ring">
        <span aria-hidden className="absolute inset-0" style={{ background: value === "" ? "transparent" : hex, opacity: parseInt(alpha, 16) / 255 }} />
        <input ref={chooser} type="color" defaultValue={hex} key={hex} aria-label={t("objectInspector.chooseColor", { name: props.name })} className="absolute inset-0 size-full cursor-pointer opacity-0" />
      </span>
      <CommitField id={props.id} value={props.value} placeholder={props.placeholder} check={props.check} onCommit={props.onCommit} figures />
    </span>
  );
}

/**
 * A file: its name, a button that opens the shell's file picker, and one that empties it.
 *
 * @param props - the form, the place, the editor's properties and the field's name
 * @returns the editor
 */
function FileEditor(props: { readonly form: FormContext; readonly path: PropertyPath; readonly props: EditorProps; readonly label: string }): ReactElement {
  const { form, path, label } = props;
  const { t, selected } = form;
  const said = useGoneNotice();
  const { pickAsset } = useAssetActions();
  const properties = selected.map((entry) => propertyAt(propertiesOf(entry), path));
  const first = properties[0];
  const same = properties.every((property) => JSON.stringify(property?.file ?? null) === JSON.stringify(first?.file ?? null) && property?.value === first?.value);
  const fileRef = same && first !== undefined && typeof first.file === "object" && first.file !== null && !Array.isArray(first.file) ? (first.file as { asset: string; revision?: number }) : null;
  const asset = useAsset(fileRef);
  const path_ = same && first !== undefined && typeof first.value === "string" ? first.value : "";
  const words = !same
    ? t("objectInspector.mixed")
    : asset.status === "available"
      ? asset.asset.name
      : path_ === ""
        ? t("objectInspector.file.none")
        : first?.document !== undefined
          ? path_
          : t("objectInspector.file.missing", { path: path_ });
  const choose = async (): Promise<void> => {
    const picked = await pickAsset({ kind: "any", title: t("objectInspector.file.title", { name: label }), current: fileRef });
    if (picked === null) {
      return;
    }
    // The path is written fresh from the file on export; the text keeps a readable name until then.
    // The file is set on the property as it is stored when the picker closes, which may be much later.
    said(setProperty(props.props, { value: path_ === "" ? picked.asset : path_, file: picked }, label), label);
  };
  return (
    <span className="flex min-w-0 flex-1 items-center gap-1">
      <span className={`min-w-0 flex-1 truncate text-ui ${asset.status === "available" || !same ? "text-foreground" : "text-text-secondary"}`} title={path_}>
        {words}
      </span>
      <IconButton label={t("objectInspector.file.choose", { name: label })} icon={<FileSearch />} tooltip onClick={() => void choose()} className="size-7 shrink-0" />
    </span>
  );
}

/**
 * An object reference: the target by name, a list of the map's objects to choose from by the keyboard, and a pick
 * on the map.
 *
 * @param props - the id, the form, the place, the editor's properties and the field's name
 * @returns the editor
 */
function ObjectRefEditor(props: { readonly id: string; readonly form: FormContext; readonly path: PropertyPath; readonly props: EditorProps; readonly label: string }): ReactElement {
  const { id, form, path, label } = props;
  const { t, selected } = form;
  const said = useGoneNotice();
  const { head, content } = useMapView();
  const pick = useObjectPick();
  const [query, setQuery] = useState("");
  const [waiting, setWaiting] = useState(false);
  const search = useObjectSearch({ part: "objects", query, limit: 20 });
  useSyncExternalStore(content.subscribe, content.version, content.version);

  const layers = useMemo(() => walkLayers(head.layers).map((entry) => entry.layer).filter((layer) => layer.kind === "objects"), [head.layers]);
  const layerNames = useMemo(() => new Map(layers.map((layer) => [layer.id, layerName(t, layer)])), [layers, t]);
  // Every loaded object, to name a target and to find its Tiled id.
  const loaded = new Map<string, { layerId: string; object: MapObjectInfo }>();
  for (const layer of layers) {
    for (const object of content.objects(layer.id).values()) {
      loaded.set(object.id, { layerId: layer.id, object });
    }
  }
  const properties = selected.map((entry) => propertyAt(propertiesOf(entry), path));
  const targetOf = (property: StoredProperty | undefined): string => (property === undefined ? "" : typeof property.object === "string" ? `#${property.object}` : `=${typeof property.value === "string" ? property.value : ""}`);
  const same = properties.every((property) => targetOf(property) === targetOf(properties[0]));
  const first = properties[0];
  const targetId = same && first !== undefined && typeof first.object === "string" ? first.object : null;
  const tmxText = same && first !== undefined && typeof first.value === "string" ? first.value : "";
  const target =
    targetId !== null
      ? loaded.get(targetId)
      : tmxText !== "" && tmxText !== "0"
        ? [...loaded.values()].find((entry) => String(entry.object.tmxId) === tmxText)
        : undefined;
  const words = !same
    ? null
    : target !== undefined
      ? objectName(t, target.object)
      : targetId === null && (tmxText === "" || tmxText === "0")
        ? t("objectInspector.object.none")
        : t("objectInspector.object.notLoaded", { id: tmxText === "" ? "?" : tmxText });

  const choose = (objectId: string): void => {
    const found = loaded.get(objectId);
    // A target found by the search but not loaded has no known Tiled id here; the server writes its current one.
    const tmxId = found === undefined ? 0 : found.object.tmxId;
    said(setProperty(props.props, { value: String(tmxId), object: objectId }, label), label);
  };

  // A field that goes away takes back its own pick, never one another field asked for since.
  const takeBack = useRef<(() => boolean) | null>(null);
  useEffect(() => () => {
    takeBack.current?.();
  }, [pick]);

  const options: ComboboxOption[] = [];
  const listed = new Set<string>();
  const add = (layerId: string, objectId: string, name: string, kind: string | undefined): void => {
    if (listed.has(objectId)) {
      return;
    }
    listed.add(objectId);
    options.push({
      value: `${layerId}/${objectId}`,
      label: name,
      description: [kind === undefined ? null : humanize(kind), layerNames.get(layerId) ?? null].filter((part) => part !== null).join(" · "),
    });
  };
  for (const entry of loaded.values()) {
    add(entry.layerId, entry.object.id, objectName(t, entry.object), entry.object.type);
  }
  for (const hit of search.results) {
    add(hit.layer, hit.id, hit.displayName ?? (hit.name === undefined || hit.name === null ? t("objectInspector.object.unnamed") : humanize(hit.name)), hit.type ?? undefined);
  }
  options.sort((a, b) => a.label.localeCompare(b.label));
  const value = target === undefined ? null : `${target.layerId}/${target.object.id}`;

  return (
    <span className="flex min-w-0 flex-1 items-start gap-1">
      <Combobox
        id={id}
        value={value}
        options={options}
        onValueChange={(chosen) => {
          choose(chosen.slice(chosen.indexOf("/") + 1));
        }}
        onQueryChange={setQuery}
        placeholder={words ?? t("objectInspector.mixed")}
        emptyText={search.status === "loading" ? t("objectInspector.object.searching") : t("objectInspector.object.noMatch")}
        aria-label={label}
        className="min-w-0 flex-1 [&_input]:h-7"
      />
      {pick === null ? null : (
        <IconButton
          label={waiting ? t("objectInspector.pick.cancel") : t("objectInspector.object.pick", { name: label })}
          icon={<MousePointerClick />}
          tooltip
          aria-pressed={waiting}
          className="size-7 shrink-0 aria-pressed:bg-glass-selected aria-pressed:text-foreground"
          onClick={() => {
            if (waiting) {
              pick.cancel();
              return;
            }
            setWaiting(true);
            takeBack.current = pick.start(
              label,
              (picked) => {
                setWaiting(false);
                choose(picked.id);
              },
              () => setWaiting(false),
            );
          }}
        />
      )}
      {targetId === null && (tmxText === "" || tmxText === "0") && same ? null : (
        <IconButton label={t("objectInspector.object.clear", { name: label })} icon={<X />} tooltip className="size-7 shrink-0" onClick={() => void said(setProperty(props.props, { value: "0", object: null }, label), label)} />
      )}
    </span>
  );
}

/**
 * Returns the place of a member below a place.
 *
 * @param place - the place of the class value, or `null` when it is gone
 * @param name - the member's name
 * @returns the member's place, or `null`
 */
function below(place: PropertyPath | null, name: string): PropertyPath | null {
  return place === null ? null : [...place, name];
}

/**
 * A class value: its members, typed by the class's schema, or as the object stores them.
 *
 * @param props - the editor's properties, the field's name and its remove button
 * @returns the editor
 */
function ClassEditor(props: EditorProps & { readonly label: string; readonly remove: ReactNode }): ReactElement {
  const { form, field, path, shapes, label, remove, locate } = props;
  const members = field.members?.fields ?? [];
  const storedMembers = form.selected.length === 1 ? storedProperties(propertyAt(propertiesOf(form.selected[0] as FormEntry), path)?.members) : [];
  const extra = storedMembers.filter((member) => !members.some((known) => known.name === member.name)).map(fieldOfStored);
  return (
    <fieldset className="flex flex-col gap-1.5 rounded-[8px] border border-border/70 px-2 pt-1 pb-2">
      <legend className="flex w-full items-center gap-1 px-1 text-ui text-text-secondary">
        <span className="min-w-0 flex-1 truncate">{label}</span>
        {field.propertyType === undefined ? null : <span className="shrink-0 text-caption text-muted-foreground">{field.propertyType}</span>}
        {remove}
      </legend>
      {[...members, ...extra].map((member) => (
        <PropertyEditor
          key={member.name}
          form={form}
          field={member}
          path={[...path, member.name]}
          shapes={[...shapes, tiledFormOf(member)]}
          typed={members.includes(member)}
          // A member the class's schema names is created by its first value, as far as the value above it may be; a
          // member only stored must still be stored.
          must={members.includes(member) ? (props.must ?? 0) : path.length + 1}
          {...(locate === undefined ? {} : { locate: (properties: readonly StoredProperty[]) => below(locate(properties), member.name) })}
        />
      ))}
    </fieldset>
  );
}

/**
 * A list value: its items, each an editor of the list's item field, with buttons to add and take away items.
 *
 * @param props - the editor's properties, the field's name and its remove button
 * @returns the editor
 */
function ListEditor(props: EditorProps & { readonly label: string; readonly remove: ReactNode }): ReactElement {
  const { form, field, path, shapes, label, remove } = props;
  const { t } = form;
  const item = field.item ?? { name: "", type: "text", required: false };
  const single = form.selected.length === 1 ? form.selected[0] : undefined;
  const items = single === undefined ? [] : storedProperties(propertyAt(propertiesOf(single), path)?.items);
  const itemShape = tiledFormOf(item);
  // Items have no names: a row follows its item by the item's value and its place among equal ones, so what is typed
  // in a row stays with that item when another person removes or adds items before it.
  const texts = items.map((stored) => JSON.stringify(stored));
  const rows = useFollowedRows("", JSON.stringify(texts), texts.length, (index) => valueKeyOf(texts, index), (key) => findValue(texts, key));
  const said = useGoneNotice();
  // The list as it is stored now, in an entry's current properties.
  const listNow = (properties: readonly StoredProperty[]): PropertyPath | null => (props.locate === undefined ? path : props.locate(properties));
  return (
    <fieldset className="flex flex-col gap-1.5 rounded-[8px] border border-border/70 px-2 pt-1 pb-2">
      <legend className="flex w-full items-center gap-1 px-1 text-ui text-text-secondary">
        <span className="min-w-0 flex-1 truncate">{label}</span>
        {remove}
      </legend>
      {single === undefined ? <p className="text-caption text-text-secondary">{t("objectInspector.list.single")}</p> : null}
      {items.map((stored, index) => {
        const typed = { ...(typeof stored.type === "string" ? fieldOfStored(stored) : item), name: "", label: { en: t("objectInspector.list.item", { index: index + 1 }) } } as SchemaField;
        const row = rows[index];
        if (row === undefined) {
          return null;
        }
        const locateItem = (properties: readonly StoredProperty[]): PropertyPath | null => {
          const list = listNow(properties);
          if (list === null) {
            return null;
          }
          const at = findValue(storedProperties(propertyAt(properties, list)?.items).map((entry) => JSON.stringify(entry)), row.key);
          return at === null ? null : [...list, at];
        };
        return <PropertyEditor key={row.token} form={form} field={typed} path={[...path, index]} shapes={[...shapes, itemShape]} typed={false} must={path.length + 1} locate={locateItem} />;
      })}
      {single === undefined ? null : (
        <button
          type="button"
          onClick={() =>
            void said(
              ((): CommitOutcome => {
                let stands = false;
                const outcome = form.send("added", t("objectInspector.list.itemOf", { name: label }), (entry) => {
                  const current = propertiesOf(entry);
                  // The item is added to the list as it is stored now; a list that must be stored and is gone gets none.
                  const at = placeNow(props, current);
                  if (at === null) {
                    return null;
                  }
                  stands = true;
                  const base = propertyAt(current, at) === undefined ? withValueAt(current, at, { value: "" }, shapes) : [...current];
                  return { properties: withAdded(base, at, "", itemShape, item.default ?? (item.type === "bool" ? "false" : item.type === "int" || item.type === "float" ? "0" : "")) as LiveJson };
                });
                return stands ? outcome : "gone";
              })(),
              label,
            )
          }
          className="inline-flex h-7 items-center gap-1.5 self-start rounded-[7px] px-2 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-3.5"
        >
          <Plus aria-hidden />
          {t("objectInspector.list.add")}
        </button>
      )}
    </fieldset>
  );
}

/**
 * The form that adds a property: a name and a Tiled type.
 *
 * @param props - the form and the names already taken
 * @returns the form
 */
export function AddProperty(props: { readonly form: FormContext; readonly taken: ReadonlySet<string> }): ReactElement {
  const { form, taken } = props;
  const { t } = form;
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [type, setType] = useState<TiledType>("string");
  const [problem, setProblem] = useState<string | null>(null);
  const nameId = useId();
  const typeId = useId();
  const opener = useRef<HTMLButtonElement | null>(null);
  // Where the focus goes once the form has closed: the new property's field, or back to "Add property".
  const focusNext = useRef<{ readonly property: string | null } | null>(null);
  const add = (): void => {
    const trimmed = name.trim();
    if (trimmed === "") {
      setProblem(t("objectInspector.add.empty"));
      return;
    }
    if (taken.has(trimmed)) {
      setProblem(t("objectInspector.add.duplicate", { name: trimmed }));
      return;
    }
    const value = type === "bool" ? "false" : type === "int" || type === "float" || type === "object" ? "0" : "";
    // An entry that got a property of this name meanwhile keeps it: a name is never stored twice.
    form.send("added", trimmed, (entry) => (propertyAt(propertiesOf(entry), [trimmed]) === undefined ? { properties: withAdded(propertiesOf(entry), [], trimmed, { type }, value) as LiveJson } : null));
    setName("");
    setProblem(null);
    setOpen(false);
    // The next thing to do is to give the new property its value, so its field takes the focus.
    focusNext.current = { property: trimmed };
  };
  useEffect(() => {
    const next = focusNext.current;
    if (open || next === null) {
      return;
    }
    focusNext.current = null;
    const scope = opener.current?.closest("section, fieldset, form") ?? null;
    const row = next.property === null ? null : scope?.querySelector<HTMLElement>(`[data-property="${CSS.escape(next.property)}"]`);
    const target = row?.querySelector<HTMLElement>("input, textarea, select, button") ?? opener.current;
    target?.focus();
  }, [open]);
  if (!open) {
    return (
      <button
        ref={opener}
        type="button"
        data-add-property=""
        onClick={() => setOpen(true)}
        className="inline-flex h-7 items-center gap-1.5 self-start rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-4"
      >
        <Plus aria-hidden />
        {t("objectInspector.add.open")}
      </button>
    );
  }
  return (
    <div className="flex flex-col gap-1.5 rounded-[8px] border border-border/70 p-2" role="group" aria-label={t("objectInspector.add.open")}>
      <div className="flex min-w-0 items-end gap-1.5">
        <span className="flex min-w-0 flex-1 flex-col gap-1">
          <label htmlFor={nameId} className="text-caption text-text-secondary">
            {t("objectInspector.add.name")}
          </label>
          <input
            id={nameId}
            // The form opens on the person's request, so the name field takes the focus at once.
            autoFocus
            value={name}
            aria-invalid={problem === null ? undefined : true}
            aria-describedby={problem === null ? undefined : `${nameId}-problem`}
            onChange={(event) => {
              setName(event.target.value);
              setProblem(null);
            }}
            onKeyDown={(event) => {
              if (event.key === "Enter") {
                event.preventDefault();
                add();
              } else if (event.key === "Escape") {
                event.preventDefault();
                setOpen(false);
                focusNext.current = { property: null };

              }
            }}
            className={FIELD_CLASS}
          />
        </span>
        <span className="flex w-28 shrink-0 flex-col gap-1">
          <label htmlFor={typeId} className="text-caption text-text-secondary">
            {t("objectInspector.add.type")}
          </label>
          <Select id={typeId} value={type} options={ADDABLE.map((value) => ({ value, label: t(`objectInspector.types.${value}`) }))} onValueChange={(next) => setType(isTiledType(next) ? next : "string")} className="h-7" />
        </span>
      </div>
      {problem === null ? null : <Problem id={`${nameId}-problem`}>{problem}</Problem>}
      <div className="flex justify-end gap-1">
        <button
          type="button"
          onClick={() => {
            setOpen(false);
            setProblem(null);
            focusNext.current = { property: null };
          }}
          className="inline-flex h-7 items-center rounded-[7px] px-2 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
        >
          {t("objectInspector.add.cancel")}
        </button>
        <button
          type="button"
          onClick={add}
          className="inline-flex h-7 items-center rounded-[7px] border border-border bg-muted px-2.5 text-caption font-medium text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
        >
          {t("objectInspector.add.submit")}
        </button>
      </div>
    </div>
  );
}
