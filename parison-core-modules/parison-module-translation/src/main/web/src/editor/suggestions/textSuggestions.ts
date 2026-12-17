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
 * Agents' suggestions read as texts of the table: which string and language each proposes a text for, what it
 * proposes, and whether the text has moved on since.
 *
 * @remarks
 * Kept free of React and the UI kit, so the Node tests can load it.
 *
 * @packageDocumentation
 */

import { parseHistoryPath } from "@parison/module-sdk";
import type { JsonPath, LiveJson, PathSuggestion, Suggestion } from "@parison/module-sdk";

import { textOf } from "../../table.ts";
import type { TranslationTable } from "../../table.ts";

/**
 * An agent's suggestion for one text of the table.
 */
export interface TextSuggestion {
  /** The suggestion as the server holds it. */
  readonly suggestion: PathSuggestion;
  /** The id of the string. */
  readonly entryId: string;
  /** The language of the text. */
  readonly locale: string;
  /** The text the agent proposes, or `null` when it proposes to remove the text. */
  readonly proposed: string | null;
  /** The text the agent saw, or `null` when there was none. */
  readonly base: string | null;
  /**
   * Whether the suggestion no longer fits: the server marked it stale, or the text is neither what the agent saw nor
   * what it proposes, or the string is gone. Accepting it would be refused; it can only be dismissed.
   */
  readonly outdated: boolean;
}

/** The suggestions per string, then per language, oldest first. */
export type TextSuggestions = ReadonlyMap<string, ReadonlyMap<string, readonly TextSuggestion[]>>;

/** No suggestions. */
export const NO_TEXT_SUGGESTIONS: TextSuggestions = new Map();

/**
 * Reads a value at a text or at a language's entry as a text.
 *
 * @param value - the value, absent when there is none
 * @param atText - whether the value is the text itself rather than the language's entry
 * @returns the text, or `null` for none (or a value that is no text)
 */
function textValue(value: LiveJson | undefined, atText: boolean): string | null {
  if (value === undefined || value === null) {
    return null;
  }
  if (atText) {
    return typeof value === "string" && value !== "" ? value : null;
  }
  if (typeof value === "object" && !Array.isArray(value)) {
    const text = (value as { readonly [key: string]: LiveJson }).text;
    return typeof text === "string" && text !== "" ? text : null;
  }
  return null;
}

/**
 * Reads the place of a suggestion as a text of the table.
 *
 * @param path - the suggestion's history path
 * @returns the string, the language and whether the path ends at the text itself, or `null` for any other place
 */
function textPlace(path: string): { readonly entryId: string; readonly locale: string; readonly atText: boolean } | null {
  let segments: JsonPath;
  try {
    segments = parseHistoryPath(path);
  } catch {
    return null;
  }
  const [area, entry, texts, locale, text] = segments;
  if (area !== "entries" || typeof entry !== "object" || texts !== "texts" || typeof locale !== "string") {
    return null;
  }
  if (segments.length === 4 || (segments.length === 5 && text === "text")) {
    return { entryId: String(entry.id), locale, atText: segments.length === 5 };
  }
  return null;
}

/**
 * Reads the suggestions of a document that propose a text of the table, by string and language.
 *
 * @remarks
 * Suggestions for anything else (a key, a note, a whole string, the languages) are left out; the shell lists them. A
 * text with suggestions of several agents keeps them all, the oldest first.
 *
 * @example
 * ```ts
 * const byCell = textSuggestions([...view.open, ...view.stale], table);
 * byCell.get(entryId)?.get("ja")?.[0]?.proposed; // "はじめる"
 * ```
 *
 * @param suggestions - the open and stale suggestions of the document
 * @param table - the content as the person sees it now
 * @returns the suggestions by string and language
 */
export function textSuggestions(suggestions: readonly Suggestion[], table: TranslationTable): TextSuggestions {
  if (suggestions.length === 0) {
    return NO_TEXT_SUGGESTIONS;
  }
  const entries = new Map(table.entries.map((entry) => [entry.id, entry]));
  const byEntry = new Map<string, Map<string, TextSuggestion[]>>();
  const ordered = [...suggestions].sort((left, right) => left.created.localeCompare(right.created));
  for (const suggestion of ordered) {
    if (suggestion.kind !== "PATH" || (suggestion.status !== "OPEN" && suggestion.status !== "STALE")) {
      continue;
    }
    const place = textPlace(suggestion.target.path);
    if (place === null) {
      continue;
    }
    const proposed = textValue(suggestion.proposed, place.atText);
    const base = textValue(suggestion.base, place.atText);
    const entry = entries.get(place.entryId);
    const now = entry === undefined ? undefined : (textOf(entry, place.locale) ?? null);
    const outdated = suggestion.status === "STALE" || now === undefined || (now !== base && now !== proposed);
    const byLocale = byEntry.get(place.entryId) ?? new Map<string, TextSuggestion[]>();
    const list = byLocale.get(place.locale) ?? [];
    list.push({ suggestion, entryId: place.entryId, locale: place.locale, proposed, base, outdated });
    byLocale.set(place.locale, list);
    byEntry.set(place.entryId, byLocale);
  }
  return byEntry;
}

/**
 * Returns the suggestion a text shows first: the oldest that still fits, else the oldest outdated one.
 *
 * @param list - the suggestions of the text
 * @returns the suggestion, or `undefined` when there is none
 */
export function firstSuggestion(list: readonly TextSuggestion[] | undefined): TextSuggestion | undefined {
  return list?.find((each) => !each.outdated) ?? list?.[0];
}
