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
 * Says in plain words what a suggestion changes: one sentence, the place, and the value before and after, so a
 * person can decide without knowing how the document is stored.
 *
 * @packageDocumentation
 */

import { parseHistoryPath, type CellsSuggestion, type JsonPath, type LiveJson, type Suggestion } from "@parison/module-sdk";

import type { InboxItem } from "./group.ts";

/** What a change does, which picks its icon. */
export type ChangeAction = "add" | "change" | "remove" | "create" | "delete" | "rename" | "move" | "paint" | "erase";

/**
 * The value before and after, as the person reads them.
 *
 * @remarks
 * - `text`: two texts, shown as a difference; `null` where there was none or is none after.
 * - `values`: rows of short words, one per field, such as the fields of an object an agent changes.
 */
export type ChangeShown =
  | { readonly kind: "text"; readonly before: string | null; readonly after: string | null }
  | { readonly kind: "values"; readonly rows: readonly { readonly label: string | null; readonly before: string; readonly after: string }[] }
  | { readonly kind: "effect"; readonly text: string };

/** A change in words. */
export interface ChangeWords {
  /** What it does. */
  readonly action: ChangeAction;
  /** The sentence that says it, such as "Change menu.start · Deutsch". */
  readonly sentence: string;
  /** Where it is, as a second line, or `null` when the sentence says it already. */
  readonly place: string | null;
  /** The value before and after, or `null` when the sentence says everything. */
  readonly shown: ChangeShown | null;
}

/** What the words need from their surroundings. */
export interface DescribeContext {
  /**
   * Translates a key of the shell's strings.
   *
   * @param key - the key
   * @param values - the values of its placeholders
   * @returns the text
   */
  readonly t: (key: string, values?: Readonly<Record<string, unknown>>) => string;
  /**
   * Names a document.
   *
   * @param documentId - the document
   * @returns its name, or `null` when it is not known here
   */
  readonly documentName: (documentId: string) => string | null;
  /**
   * Returns the folder a document is in.
   *
   * @param documentId - the document
   * @returns the folder, `null` at the top of the project, `undefined` when the document is not known here
   */
  readonly documentFolder: (documentId: string) => string | null | undefined;
  /**
   * Names a folder.
   *
   * @param folderId - the folder, `null` for the top of the project
   * @returns its name, or `null` when it is not known here
   */
  readonly folderName: (folderId: string | null) => string | null;
  /**
   * Names a place inside a document in its type's words, where the document is open in this tab.
   *
   * @param documentId - the document
   * @param path - the place
   * @returns the name, or `null` when the document is not open
   */
  readonly describePlace: (documentId: string, path: JsonPath) => string | null;
  /**
   * Says what a proposed value does at a place in its document type's words, where the document is open in this tab
   * and its type words it.
   *
   * @param documentId - the document
   * @param path - the place
   * @param before - what the place holds before the change, `undefined` where it is not there
   * @param after - what the change would put there, `undefined` where it removes the place
   * @returns the effect, or `null` when the type says nothing here
   */
  readonly describeEffect: (documentId: string, path: JsonPath, before: LiveJson | undefined, after: LiveJson | undefined) => string | null;
}

/** The cells of a chunk's side. */
const CHUNK = 32;

/** Ids the person never reads: uuids, long hexadecimal or numeric tokens. */
const MACHINE_TOKEN = /^(?:[0-9a-f]{8}-[0-9a-f-]{20,}|[0-9a-f]{12,}|\d{6,})$/i;

/** The longest value said in words before it is cut. */
const LONGEST_WORDS = 120;

/**
 * Returns a name a person can read, or `null` for an id.
 *
 * @param token - the name or id
 * @returns the name, or `null`
 */
function readable(token: string): string | null {
  return token === "" || MACHINE_TOKEN.test(token) ? null : token;
}

/**
 * Says a value in a few words.
 *
 * @param value - the value; `undefined` for none
 * @param context - the translations
 * @returns the words
 */
export function valueWords(value: LiveJson | undefined, context: Pick<DescribeContext, "t">): string {
  if (value === undefined || value === null || value === "") {
    return context.t("suggestions.value.nothing");
  }
  if (typeof value === "string") {
    return `“${value.length > LONGEST_WORDS ? `${value.slice(0, LONGEST_WORDS)}…` : value}”`;
  }
  if (typeof value === "boolean") {
    return context.t(value ? "suggestions.value.on" : "suggestions.value.off");
  }
  if (typeof value === "number") {
    return String(value);
  }
  if (Array.isArray(value)) {
    return context.t("suggestions.value.items", { count: value.length });
  }
  return context.t("suggestions.value.fields", { count: Object.keys(value).length });
}

/**
 * Names a place of a document by its path, for a document that is not open: its readable segments from the top.
 *
 * @example
 * ```ts
 * pathWords("/entries/{019a}/texts/ja/text"); // "entries › texts › ja › text"
 * ```
 *
 * @param path - the path, in the content history's form
 * @returns the words, or `null` for the document as a whole
 */
export function pathWords(path: JsonPath): string | null {
  const words = path
    .map((segment) => (typeof segment === "object" ? null : typeof segment === "number" ? String(segment + 1) : readable(segment)))
    .filter((word): word is string => word !== null);
  return words.length === 0 ? null : words.join(" › ");
}

/**
 * Reads a value as a JSON object.
 *
 * @param value - the value
 * @returns the object, or `null` for anything else
 */
function record(value: LiveJson | undefined): Readonly<Record<string, LiveJson>> | null {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Readonly<Record<string, LiveJson>>) : null;
}

/**
 * Reads the field of an object value as a string.
 *
 * @param value - the value
 * @param key - the field
 * @returns the string, or `null`
 */
function field(value: LiveJson | undefined, key: string): string | null {
  const found = record(value)?.[key];
  return typeof found === "string" ? found : null;
}

/**
 * Names a layer, or says "a layer" where it is known by an id alone.
 *
 * @param layer - the layer's id or name
 * @param context - the translations
 * @returns the words
 */
function layerWords(layer: string, context: Pick<DescribeContext, "t">): string {
  return readable(layer) ?? context.t("suggestions.change.aLayer");
}

/**
 * Counts the cells a painted chunk really changes.
 *
 * @param suggestion - the chunk
 * @returns the cells changed and the cells erased (set to 0)
 */
function paintedCells(suggestion: CellsSuggestion): { readonly changed: number; readonly erased: number } {
  let changed = 0;
  let erased = 0;
  for (let index = 2; index < suggestion.proposed.length; index += 3) {
    if (suggestion.proposed[index] !== suggestion.base[index]) {
      changed += 1;
      if (suggestion.proposed[index] === 0) {
        erased += 1;
      }
    }
  }
  return { changed, erased };
}

/**
 * Reads a value as a text the person reads: a string, or the `text` of an object that carries one, such as a
 * translation's `{ text, basis }`.
 *
 * @param value - the value; `undefined` for none
 * @returns the text, `null` for no value, `undefined` for a value that is no text
 */
function textOf(value: LiveJson | undefined): string | null | undefined {
  if (value === undefined) {
    return null;
  }
  if (typeof value === "string") {
    return value;
  }
  return field(value, "text") ?? undefined;
}

/**
 * Returns a text unless it is missing or blank.
 *
 * @param text - the text
 * @returns the text, or `null`
 */
function nonBlank(text: string | undefined): string | null {
  return text === undefined || text.trim() === "" ? null : text;
}

/**
 * Names where painted chunks change cells, in the grid's own columns and rows: one cell, a stretch of one row or one
 * column, or the rectangle around all of them.
 *
 * @param suggestions - the chunks of one painted area
 * @param context - the translations
 * @returns the words, or `null` when the chunks name no cell
 */
function cellsWords(suggestions: readonly Suggestion[], context: Pick<DescribeContext, "t">): string | null {
  let fromX = Number.POSITIVE_INFINITY;
  let fromY = Number.POSITIVE_INFINITY;
  let toX = Number.NEGATIVE_INFINITY;
  let toY = Number.NEGATIVE_INFINITY;
  for (const suggestion of suggestions) {
    if (suggestion.kind !== "CELLS") {
      continue;
    }
    const anyChanged = paintedCells(suggestion).changed > 0;
    for (let index = 0; index + 2 < suggestion.proposed.length; index += 3) {
      if (anyChanged && suggestion.proposed[index + 2] === suggestion.base[index + 2]) {
        continue;
      }
      const x = suggestion.target.x * CHUNK + (suggestion.proposed[index] ?? 0);
      const y = suggestion.target.y * CHUNK + (suggestion.proposed[index + 1] ?? 0);
      fromX = Math.min(fromX, x);
      fromY = Math.min(fromY, y);
      toX = Math.max(toX, x);
      toY = Math.max(toY, y);
    }
  }
  if (fromX === Number.POSITIVE_INFINITY) {
    return null;
  }
  if (fromX === toX && fromY === toY) {
    return context.t("suggestions.change.cellAt", { x: fromX, y: fromY });
  }
  if (fromY === toY) {
    return context.t("suggestions.change.cellsInRow", { y: fromY, fromX, toX });
  }
  if (fromX === toX) {
    return context.t("suggestions.change.cellsInColumn", { x: fromX, fromY, toY });
  }
  return context.t("suggestions.change.cellsInArea", { fromX, toX, fromY, toY });
}

/**
 * Says what one change of the inbox does.
 *
 * @remarks
 * - A value: "Change", "Add" or "Remove" with the place in the document type's words where the document is open here,
 *   else by its path; what it does in the type's words where the type says so, else texts, and values that carry a
 *   `text` such as a translation, are shown as a difference, other values as short words.
 * - An object: what happens to it on which layer, by the object's name where it has one, or the name Parison knew
 *   when it was proposed; a change lists each field before and after.
 * - Painted chunks: how many tiles are painted or erased, on which layer, and in which columns and rows of the grid.
 * - A document: created, deleted, renamed or moved, by its name, with the old and new name or folder.
 *
 * @param item - the change
 * @param context - the translations and the names
 * @returns the words
 */
export function describeChange(item: InboxItem, context: DescribeContext): ChangeWords {
  const first = item.suggestions[0];
  if (first === undefined) {
    return { action: "change", sentence: context.t("suggestions.change.unknown"), place: null, shown: null };
  }
  const { t } = context;
  const documentName = first.documentId === null ? null : context.documentName(first.documentId);
  const document = documentName ?? t("suggestions.change.aDocument");
  switch (first.kind) {
    case "PATH": {
      const path = safePath(first.target.path);
      const place = (first.documentId === null ? null : context.describePlace(first.documentId, path)) ?? pathWords(path) ?? t("suggestions.change.wholeDocument");
      const action: ChangeAction = first.base === undefined ? "add" : first.proposed === undefined ? "remove" : "change";
      const before = textOf(first.base);
      const after = textOf(first.proposed);
      const effect = first.documentId === null ? null : context.describeEffect(first.documentId, path, first.base, first.proposed);
      return {
        action,
        sentence: t(`suggestions.change.${action}`, { place }),
        place: null,
        shown:
          effect !== null
            ? { kind: "effect", text: effect }
            : before !== undefined && after !== undefined
            ? { kind: "text", before, after }
            : { kind: "values", rows: [{ label: null, before: valueWords(first.base, context), after: valueWords(first.proposed, context) }] },
      };
    }
    case "OBJECT": {
      const layer = layerWords(first.target.layer, context);
      const data = record(first.proposed.data);
      const name = field(data?.["object"], "name") ?? (first.base === null ? null : field(first.base, "name")) ?? nonBlank(first.target.name);
      const named = name === null ? {} : { name };
      switch (first.proposed.kind) {
        case "objects.create":
          return { action: "add", sentence: t(name === null ? "suggestions.change.objectAdd" : "suggestions.change.objectAddNamed", { layer, ...named }), place: null, shown: null };
        case "objects.delete":
          return { action: "delete", sentence: t(name === null ? "suggestions.change.objectDelete" : "suggestions.change.objectDeleteNamed", { layer, ...named }), place: null, shown: null };
        case "objects.move": {
          const x = data?.["x"];
          const y = data?.["y"];
          return {
            action: "move",
            sentence: t(name === null ? "suggestions.change.objectMove" : "suggestions.change.objectMoveNamed", { layer, ...named }),
            place: null,
            shown: {
              kind: "values",
              rows: [{
                label: null,
                before: t("suggestions.value.point", { x: first.base?.["x"] ?? "?", y: first.base?.["y"] ?? "?" }),
                after: t("suggestions.value.point", { x: x ?? "?", y: y ?? "?" }),
              }],
            },
          };
        }
        default: {
          const fields = record(data?.["changes"]) ?? {};
          return {
            action: "change",
            sentence: t(name === null ? "suggestions.change.objectChange" : "suggestions.change.objectChangeNamed", { layer, ...named }),
            place: null,
            shown: {
              kind: "values",
              rows: Object.entries(fields).map(([key, value]) => ({
                label: key,
                before: valueWords(first.base?.[key] ?? null, context),
                after: valueWords(value, context),
              })),
            },
          };
        }
      }
    }
    case "CELLS": {
      let changed = 0;
      let erased = 0;
      for (const suggestion of item.suggestions) {
        if (suggestion.kind === "CELLS") {
          const counted = paintedCells(suggestion);
          changed += counted.changed;
          erased += counted.erased;
        }
      }
      const action: ChangeAction = changed > 0 && erased === changed ? "erase" : "paint";
      return {
        action,
        sentence: t(`suggestions.change.${action}`, { count: changed, layer: layerWords(first.target.layer, context) }),
        place: cellsWords(item.suggestions, context),
        shown: null,
      };
    }
    case "DOCUMENT": {
      const proposed = first.proposed as Readonly<Record<string, LiveJson>>;
      switch (first.target.action) {
        case "create": {
          const name = typeof proposed["name"] === "string" ? proposed["name"] : t("suggestions.change.aDocument");
          const folder = typeof proposed["folder"] === "string" ? proposed["folder"] : null;
          return {
            action: "create",
            sentence: t("suggestions.change.documentCreate", { name }),
            place: t("suggestions.change.inFolder", { folder: context.folderName(folder) ?? t("suggestions.change.top") }),
            shown: null,
          };
        }
        case "delete":
          return { action: "delete", sentence: t("suggestions.change.documentDelete", { document }), place: null, shown: null };
        case "rename":
          return {
            action: "rename",
            sentence: t("suggestions.change.documentRename", { document }),
            place: null,
            shown: { kind: "text", before: documentName, after: typeof proposed["name"] === "string" ? proposed["name"] : null },
          };
        default: {
          const folder = typeof proposed["folder"] === "string" ? proposed["folder"] : null;
          return {
            action: "move",
            sentence: t("suggestions.change.documentMove", { document }),
            place: null,
            shown: {
              kind: "values",
              rows: [{ label: null, before: currentFolder(first.documentId, context), after: context.folderName(folder) ?? t("suggestions.change.top") }],
            },
          };
        }
      }
    }
    default:
      return { action: "change", sentence: t("suggestions.change.unknown"), place: null, shown: null };
  }
}

/**
 * Names the folder a document is in now.
 *
 * @param documentId - the document
 * @param context - the names
 * @returns the folder's name, the top of the project, or "another folder" when the document is not known here
 */
function currentFolder(documentId: string | null, context: DescribeContext): string {
  const folder = documentId === null ? undefined : context.documentFolder(documentId);
  if (folder === undefined) {
    return context.t("suggestions.change.elsewhere");
  }
  return context.folderName(folder) ?? context.t("suggestions.change.top");
}

/**
 * Reads a path in the content history's form, or the document as a whole for one that cannot be read.
 *
 * @param path - the path
 * @returns its segments
 */
function safePath(path: string): JsonPath {
  try {
    return parseHistoryPath(path);
  } catch {
    return [];
  }
}

/**
 * Returns the suggestion's agent's reason, if it gave one.
 *
 * @param suggestion - the suggestion
 * @returns the reason, trimmed, or `null`
 */
export function reasonOf(suggestion: Suggestion): string | null {
  const reason = suggestion.reason?.trim() ?? "";
  return reason === "" ? null : reason;
}
