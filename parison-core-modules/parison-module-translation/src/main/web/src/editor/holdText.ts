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
 * Keeping a text the person typed, and the document never had, as their version of a cell.
 *
 * @packageDocumentation
 */

import { conflictsAt } from "@parison/module-sdk";
import type { DocumentConflict, DocumentHandle, JsonPath } from "@parison/module-sdk";

import { TableRuleError, setText, textOf } from "../table.ts";
import type { TranslationEntry, TranslationTable } from "../table.ts";

/**
 * What became of a text handed to {@link holdCellText}: `kept` when it is held, or is what the cell holds anyway;
 * `keptRemoved` when it is held together with its string, which someone removed; `lost` when nothing could keep it,
 * as while the table cannot be changed.
 */
export type HeldText = "kept" | "keptRemoved" | "lost";

/**
 * Returns the conflict that holds the person's version of a text: the one at the text itself, else the one at the
 * text's language entry.
 *
 * @remarks
 * A text can have conflicts at its other fields as well, its draft mark, its basis or its approval (a save the server
 * refused holds every refused field on its own). Those hold no text, and the person's typing must never be put into
 * them: a typed text written into the basis would break the table.
 *
 * @param conflicts - the document's open conflicts
 * @param entryId - the string
 * @param locale - the language of the text
 * @returns the conflict, or `undefined` when none holds the text itself
 */
export function cellTextConflict(conflicts: readonly DocumentConflict[], entryId: string, locale: string): DocumentConflict | undefined {
  const open = conflictsAt(conflicts, ["entries", { id: entryId }, "texts", locale]);
  return open.find((conflict) => conflict.path.length === 5 && conflict.path[4] === "text") ?? open.find((conflict) => conflict.path.length === 4);
}

/**
 * Returns the conflict a view of one text shows: the one that holds the text ({@link cellTextConflict}), else one about
 * the whole string or more that the text is part of.
 *
 * @param conflicts - the document's open conflicts
 * @param entryId - the string
 * @param locale - the language of the text
 * @returns the conflict, or `undefined`
 */
export function textConflict(conflicts: readonly DocumentConflict[], entryId: string, locale: string): DocumentConflict | undefined {
  return (
    cellTextConflict(conflicts, entryId, locale)
    ?? conflictsAt(conflicts, ["entries", { id: entryId }, "texts", locale]).find((conflict) => conflict.path.length < 4)
  );
}

/**
 * Returns every open conflict a decision about one text decides: at the text, at its other fields, at its language
 * entry, and about the string or more around it.
 *
 * @param conflicts - the document's open conflicts
 * @param entryId - the string
 * @param locale - the language of the text
 * @returns the conflicts, in their order
 */
export function conflictsOfText(conflicts: readonly DocumentConflict[], entryId: string, locale: string): readonly DocumentConflict[] {
  return conflictsAt(conflicts, ["entries", { id: entryId }, "texts", locale]);
}

/**
 * Keeps a text of the person's as their version of a cell, without writing it: for a text the document never had,
 * typed on top of a value that another person's save has moved or removed since.
 *
 * @remarks
 * A view with a draft of its own (a cell being typed in, a text an input method still composes) calls this when it
 * can no longer keep the draft and must not write it over a text the person never saw. An open conflict of the cell
 * takes the text as its held one. Otherwise the text is held as a new conflict at the cell, or, when the string is
 * gone, as a conflict about the string as the person last saw it with the text in it, which "Keep mine" brings back.
 * Nothing is decided: the content keeps what it holds.
 *
 * @param handle - the document
 * @param seen - the string as the field last showed it
 * @param locale - the language of the text
 * @param text - the text
 * @returns what became of the text
 */
export function holdCellText(handle: DocumentHandle<TranslationTable>, seen: TranslationEntry, locale: string, text: string): HeldText {
  const place: JsonPath = ["entries", { id: seen.id }];
  const open = conflictsAt(handle.conflicts, [...place, "texts", locale]);
  const atCell = cellTextConflict(handle.conflicts, seen.id, locale);
  if (atCell !== undefined) {
    const mine = atCell.mine as unknown;
    atCell.setMine(atCell.path.length >= 5 ? text : { ...(typeof mine === "object" && mine !== null ? mine : {}), text });
    return "kept";
  }
  const now = handle.content.entries.find((entry) => entry.id === seen.id);
  if (now !== undefined && (textOf(now, locale) ?? "") === text) {
    return "kept";
  }
  // The string with the text in it, as an edit would have left it.
  const atString = open.find((conflict) => conflict.path.length === 2)?.mine as TranslationEntry | undefined;
  const from = now ?? atString ?? seen;
  const written = withText(handle.content, from, locale, text);
  if (now === undefined) {
    return handle.hold(place, written) ? "keptRemoved" : "lost";
  }
  const held =
    now.texts[locale] !== undefined && text !== ""
      ? handle.hold([...place, "texts", locale, "text"], text)
      : handle.hold([...place, "texts", locale], written.texts[locale]);
  return held ? "kept" : "lost";
}

/**
 * Keeps a change of a string's details that someone else's removal of the string overtook: the string is held as a
 * conflict with the change made in it, so "Keep mine" brings it back at its place. Changes of it that are held already
 * stay.
 *
 * @param handle - the document, whose content no longer has the string
 * @param seen - the string as the person last saw it
 * @param seenIn - the table they saw it in
 * @param update - the change, which would have gone to `DocumentHandle.change`
 * @returns `keptRemoved` when the change is held, `lost` when it changes nothing or nothing could keep it
 */
export function holdRemovedChange(
  handle: DocumentHandle<TranslationTable>,
  seen: TranslationEntry,
  seenIn: TranslationTable,
  update: (table: TranslationTable) => TranslationTable,
): HeldText {
  const place: JsonPath = ["entries", { id: seen.id }];
  const held = conflictsAt(handle.conflicts, place).find((conflict) => conflict.path.length === 2)?.mine as TranslationEntry | undefined;
  const from = held ?? seen;
  const content = handle.content;
  const written = update({ ...content, entries: [...content.entries, from] }).entries.find((entry) => entry.id === seen.id);
  return written !== undefined && written !== from && handle.hold(place, written, seenIn) ? "keptRemoved" : "lost";
}

/**
 * Returns a string with a text written into it as a draft, by the table's own rules.
 *
 * @param table - the table the string belongs to, for its source language
 * @param entry - the string
 * @param locale - the language of the text
 * @param text - the text
 * @returns the string with the text, or the string as it is when the rules refuse the text
 */
function withText(table: TranslationTable, entry: TranslationEntry, locale: string, text: string): TranslationEntry {
  const locales = table.locales.includes(locale) ? table.locales : [...table.locales, locale];
  try {
    return setText({ ...table, locales, entries: [entry] }, entry.id, locale, text, { draft: true }).entries[0] ?? entry;
  } catch (error) {
    if (error instanceof TableRuleError) {
      return entry;
    }
    throw error;
  }
}
