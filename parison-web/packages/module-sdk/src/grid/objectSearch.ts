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
 * The server's object search, applied to parts held in memory: what the fake host answers, with the server's rules.
 *
 * @packageDocumentation
 */

import {
  OBJECT_DISPLAY_PROPERTIES,
  OBJECT_SEARCH_LIMITS,
  type ObjectSearchOutcome,
  type ObjectSearchRequest,
  type ObjectSearchResult,
} from "../contracts/parts.ts";
import { isLayerId } from "./chunks.ts";

/** The longest object id the server's index keeps. */
const MAX_ID = 64;

/** The longest folded piece of a search text, as the server keeps it. */
const MAX_PIECE = 250;

/**
 * Folds a text as the server does: Unicode normalization form NFC, upper-cased and then lower-cased without a locale,
 * and NFC again, so `STRASSE` and `Straße` fold alike.
 *
 * @param text - the text
 * @returns the folded text
 */
export function foldText(text: string): string {
  return text.normalize("NFC").toUpperCase().toLowerCase().normalize("NFC");
}

/**
 * Returns a name written for machines in words, as the server reads it: underscores and hyphens become spaces and
 * words joined in camel case are parted.
 *
 * @param name - the name
 * @returns the words
 */
export function nameInWords(name: string): string {
  return name
    .replace(/([\p{Ll}0-9])(\p{Lu})/gu, "$1 $2")
    .replace(/[_-]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

/**
 * Returns a value's text without surrounding white space.
 *
 * @param value - the value
 * @returns the text, or `null` for no string or a blank one
 */
function textOf(value: unknown): string | null {
  if (typeof value !== "string") {
    return null;
  }
  const text = value.trim();
  return text === "" ? null : text;
}

/**
 * Cuts a text to a length, never inside a surrogate pair.
 *
 * @param text - the text
 * @param length - the most characters
 * @returns the text or its beginning
 */
function cut(text: string, length: number): string {
  if (text.length <= length) {
    return text;
  }
  const code = text.charCodeAt(length - 1);
  return text.slice(0, code >= 0xd800 && code <= 0xdbff ? length - 1 : length);
}

/**
 * Returns the display name of an object's properties, as the server reads it: the first non-blank text of
 * {@link OBJECT_DISPLAY_PROPERTIES}, from properties stored as an object or as a list of `{ name, value }` entries
 * whose `type` is absent or `string`.
 *
 * @param properties - the object's properties
 * @returns the display name, or `null`
 */
export function displayNameOf(properties: unknown): string | null {
  for (const wanted of OBJECT_DISPLAY_PROPERTIES) {
    if (Array.isArray(properties)) {
      for (const entry of properties) {
        if (typeof entry !== "object" || entry === null || (entry as Record<string, unknown>).name !== wanted) {
          continue;
        }
        const record = entry as Record<string, unknown>;
        const value = textOf(record.value);
        if (value !== null && (record.type === undefined || record.type === null || record.type === "string")) {
          return value;
        }
      }
    } else if (typeof properties === "object" && properties !== null) {
      const value = textOf((properties as Record<string, unknown>)[wanted]);
      if (value !== null) {
        return value;
      }
    }
  }
  return null;
}

/**
 * Describes a stored object as the server's name index does.
 *
 * @param layer - the layer
 * @param id - the object's id
 * @param object - the stored object
 * @returns the result and its folded search text, or `null` for an object the server cannot read
 */
function describe(layer: string, id: string, object: unknown): { readonly result: ObjectSearchResult; readonly text: string } | null {
  if (id === "" || id.length > MAX_ID || typeof object !== "object" || object === null || Array.isArray(object)) {
    return null;
  }
  const record = object as Record<string, unknown>;
  const { x, y } = record;
  if (typeof x !== "number" || typeof y !== "number" || !Number.isFinite(x) || !Number.isFinite(y)) {
    return null;
  }
  const name = textOf(record.name);
  const type = textOf(record.type);
  const displayName = displayNameOf(record.properties);
  const piece = (text: string | null): string => (text === null ? "" : cut(foldText(text).replaceAll("\n", " "), MAX_PIECE));
  let text = `${piece(name)}\n${piece(type)}\n${piece(displayName)}`;
  if (name !== null && nameInWords(name) !== name) {
    text += `\n${piece(nameInWords(name))}`;
  }
  const max = OBJECT_SEARCH_LIMITS.maxText;
  return {
    result: {
      layer,
      id,
      name: name === null ? null : cut(name, max),
      type: type === null ? null : cut(type, max),
      displayName: displayName === null ? null : cut(displayName, max),
      x,
      y,
    },
    text,
  };
}

/**
 * Tells whether a stored object matches a query, as the server matches: its name, class, name in words or display
 * name contains the query, both folded with {@link foldText}.
 *
 * @param object - the stored object
 * @param query - the text to find, in any case; surrounding white space is ignored
 * @returns `true` when the object matches
 */
export function objectMatches(object: unknown, query: string): boolean {
  const described = describe("layer", "id", object);
  return described !== null && described.text.includes(foldText(query.trim()));
}

/**
 * Compares two texts character by character, as the database's collation orders them.
 *
 * @param left - one text
 * @param right - the other
 * @returns a negative number, zero or a positive number
 */
function compare(left: string, right: string): number {
  return left < right ? -1 : left > right ? 1 : 0;
}

/**
 * Tells whether a part is a grid chunk, an object with the one text field `cells`.
 *
 * @param content - the part's content
 * @returns `true` for a chunk
 */
function isChunk(content: unknown): boolean {
  if (typeof content !== "object" || content === null) {
    return false;
  }
  const keys = Object.keys(content);
  return keys.length === 1 && keys[0] === "cells" && typeof (content as Record<string, unknown>).cells === "string";
}

/**
 * Searches the object buckets among a document's parts as the server does: the same checks, matching, order, limit,
 * `truncated` and `skipped`.
 *
 * @remarks
 * Memory holds no declaration of the type's kinds, so a kind counts as an object kind unless one of its parts is a
 * grid chunk; a grid kind is refused that way, as the server refuses a kind that is no object kind. A kind without
 * parts finds nothing. A bucket that is no object, or holds an object without an id, a JSON object or a numeric
 * anchor, counts as skipped, and such objects are never found.
 *
 * @param parts - the document's parts by key
 * @param request - the search
 * @param version - the document version the answer names
 * @returns the objects found, or a `rejected` problem for a request the server refuses
 */
export function searchStoredObjects(parts: Readonly<Record<string, unknown>>, request: ObjectSearchRequest, version = 0): ObjectSearchOutcome {
  const limit = request.limit ?? OBJECT_SEARCH_LIMITS.defaultLimit;
  const refusal = refusalOf(request, limit);
  if (refusal !== null) {
    return { kind: "problem", problem: "rejected", status: 422, message: refusal };
  }
  const layers = request.layers === undefined ? null : new Set(request.layers);
  const needle = foldText(request.query.trim());
  const found: ObjectSearchResult[] = [];
  let skipped = 0;
  for (const [key, content] of Object.entries(parts)) {
    const segments = key.split("/");
    if (segments[0] !== request.kind) {
      continue;
    }
    if (isChunk(content)) {
      return { kind: "problem", problem: "rejected", status: 422, message: `The kind ${request.kind} is no object kind.` };
    }
    const layer = segments[1];
    if (segments.length !== 3 || layer === undefined || !isLayerId(layer) || (layers !== null && !layers.has(layer))) {
      continue;
    }
    if (typeof content !== "object" || content === null || Array.isArray(content)) {
      skipped += 1;
      continue;
    }
    let unreadable = false;
    for (const [id, object] of Object.entries(content)) {
      const described = describe(layer, id, object);
      if (described === null) {
        unreadable = true;
      } else if (described.text.includes(needle)) {
        found.push(described.result);
      }
    }
    if (unreadable) {
      skipped += 1;
    }
  }
  found.sort((left, right) => compare(left.layer, right.layer) || compare(left.id, right.id));
  return {
    kind: "found",
    found: { results: found.slice(0, limit), truncated: found.length > limit, version, skipped },
  };
}

/**
 * Checks a search as the server does.
 *
 * @param request - the search
 * @param limit - the limit, the default filled in
 * @returns why the server refuses it, or `null`
 */
function refusalOf(request: ObjectSearchRequest, limit: number): string | null {
  if (request.kind.trim() === "") {
    return "The kind is missing.";
  }
  if (request.query.trim() === "") {
    return "The query is missing or blank.";
  }
  if ([...request.query].length > OBJECT_SEARCH_LIMITS.maxQueryLength) {
    return `The query has more than ${String(OBJECT_SEARCH_LIMITS.maxQueryLength)} characters.`;
  }
  if (!Number.isInteger(limit) || limit < 1 || limit > OBJECT_SEARCH_LIMITS.maxLimit) {
    return `The limit must be between 1 and ${String(OBJECT_SEARCH_LIMITS.maxLimit)}.`;
  }
  if (request.layers !== undefined && (request.layers.length > OBJECT_SEARCH_LIMITS.maxLayers || !request.layers.every(isLayerId))) {
    return "A layer is no valid layer id, or there are too many; leave the layers out to search every layer.";
  }
  return null;
}
