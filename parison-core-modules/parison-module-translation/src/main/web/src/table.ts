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
 * The content of a translation document and every operation on it: reading the server's JSON, the rules of keys,
 * locales and texts, edits, confirmations, approvals and missing texts.
 *
 * @remarks
 * The model follows the server's translation table rule for rule:
 *
 * - `locales` is not empty, has no duplicates, and every locale is valid by {@link isValidLocale}; its order is the
 *   column order. Language tags do not distinguish case, so two locales that differ only in case, such as `pt-BR` and
 *   `pt-br`, are duplicates;
 * - `sourceLocale` is one of the locales, written exactly as in `locales`;
 * - entry ids are version 7 UUIDs in lower case ({@link isValidEntryId}) and distinct;
 * - entry keys are valid by {@link isValidKey} and distinct;
 * - every text belongs to one of the locales, written exactly as in `locales`, and is a {@link TranslationText};
 * - hashes are valid by {@link isValidHash}, the source text has no `basis`, a speaker is valid by
 *   {@link isValidSpeaker} and a maximum length is a whole number from 1 to {@link MAX_LENGTH_LIMIT}.
 *
 * Content is immutable. Every operation returns a new table that shares every unchanged part with its input, and
 * returns the input itself when nothing changes, which is what the document store's change detection relies on.
 * Operations never produce a table that breaks a rule; they throw a {@link TableRuleError} instead.
 *
 * Content is kept in canonical form: an empty text, note, speaker, reason or list of dismissed warnings is absent,
 * `review` and `draft` are `true` or absent, and an entry keeps exactly the earlier source texts a translation still
 * refers to. A text that is not empty but blank, such as a single space, is kept as written and counts as missing.
 *
 * A translation is outdated when its `basis`, the {@link textHash | hash} of the source text it was written against,
 * differs from the hash of the current source text; nothing else needs to change for that, so a source edited back
 * makes its translations current again. An approval is the hash of the approved text, so any later change voids it.
 * The states themselves are derived in `states.ts`.
 *
 * Properties the model does not know, on the table, on entries and on texts, are kept by {@link parseTable}, by every
 * operation and by {@link serializeTable}, so data written by a newer version of the module survives this editor.
 *
 * @packageDocumentation
 */

import type { ContentProblem, JsonPath } from "@parison/module-sdk";

import { codePointLength, isBlank } from "./checks.ts";
import type { CheckId } from "./checks.ts";
import { isValidHash, textHash } from "./hash.ts";

/**
 * The text of an entry in one locale, with what is known about its state.
 *
 * @example
 * ```ts
 * const text: TranslationText = {
 *   text: "Feuer frei!",
 *   basis: "685d84c2e78e8ec9",     // the hash of the source "Fire!" it was written against
 *   approved: "41a0ce9a2fa6d44b",  // the hash of "Feuer frei!" when it was approved
 * };
 * ```
 */
export interface TranslationText {
  /** The text; never empty, since an empty text means the entry has none in the locale. */
  readonly text: string;
  /**
   * For a translation, the hash of the source text it was written or last kept against. Absent means unknown, which
   * counts as current; the source text never has one.
   */
  readonly basis?: string;
  /** `true` when the text is typed but not confirmed; absent otherwise. */
  readonly draft?: true;
  /** The hash of the text when it was approved; it holds only while it equals the hash of {@link TranslationText.text}. */
  readonly approved?: string;
  /** The ids of the checks whose warnings were dismissed for this text; ids this version does not know are kept. */
  readonly dismissed?: readonly string[];
  /** Why a reviewer sent the text back, shown until the next edit. */
  readonly returned?: string;
  /** Properties a newer version of the module wrote; kept as they are. */
  readonly [unknown: string]: unknown;
}

/**
 * One translation key with its texts.
 *
 * @example
 * ```ts
 * const entry: TranslationEntry = {
 *   id: "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f",
 *   key: "dialogue.shout_fire",
 *   texts: { en: { text: "Fire!" }, de: { text: "Feuer frei!", basis: "685d84c2e78e8ec9" } },
 *   note: "Shouted when the player lights the beacon",
 *   speaker: "Mira",
 *   maxLength: 12,
 * };
 * ```
 */
export interface TranslationEntry {
  /** The immutable id other documents refer to; a version 7 UUID in lower case. */
  readonly id: string;
  /** The key games look the text up by; valid by {@link isValidKey}. */
  readonly key: string;
  /** The text per locale; a locale without a text is absent. */
  readonly texts: Readonly<Record<string, TranslationText>>;
  /** A note for translators, never exported to games; absent rather than empty. */
  readonly note?: string;
  /** Who says the line, for dialogue; valid by {@link isValidSpeaker}, absent rather than empty. */
  readonly speaker?: string;
  /** The maximum length of every text of the entry, in code points, from 1 to {@link MAX_LENGTH_LIMIT}. */
  readonly maxLength?: number;
  /** Earlier source texts by their hash, exactly those a translation's `basis` still names; absent when none. */
  readonly earlierSources?: Readonly<Record<string, string>>;
  /** Properties a newer version of the module wrote; kept as they are. */
  readonly [unknown: string]: unknown;
}

/**
 * The content of a translation document: the locales and the text of every key in them.
 */
export interface TranslationTable {
  /** The locale texts are written in first; one of {@link TranslationTable.locales}. */
  readonly sourceLocale: string;
  /** The locales in column order; never empty. */
  readonly locales: readonly string[];
  /** The entries in display order. */
  readonly entries: readonly TranslationEntry[];
  /** `true` when translations must be approved to count as done; absent otherwise. */
  readonly review?: true;
  /** Properties a newer version of the module wrote; kept as they are. */
  readonly [unknown: string]: unknown;
}

/**
 * Returns the content of a new translation document, as the server creates it: English as the only locale and no
 * entries.
 *
 * @returns an empty table
 */
export function emptyTable(): TranslationTable {
  return { sourceLocale: "en", locales: ["en"], entries: [] };
}

/**
 * The maximum number of characters of a key.
 */
export const MAX_KEY_LENGTH = 200;

/**
 * The maximum number of code points of a speaker.
 */
export const MAX_SPEAKER_LENGTH = 100;

/**
 * The largest maximum length an entry can declare, in code points.
 */
export const MAX_LENGTH_LIMIT = 10_000;

/**
 * Why a key cannot be used.
 *
 * @remarks
 * - `empty`: the key has no characters.
 * - `tooLong`: the key has more than {@link MAX_KEY_LENGTH} characters.
 * - `invalidCharacters`: the key has a character other than ASCII letters, digits and `. _ - : /`.
 * - `duplicate`: another entry already has the key.
 */
export type KeyProblem = "empty" | "tooLong" | "invalidCharacters" | "duplicate";

/**
 * Why a locale cannot be added.
 *
 * @remarks
 * - `invalid`: the text is not a locale by {@link isValidLocale}.
 * - `duplicate`: the table already has the locale, possibly written in other case: `pt-br` is a duplicate of `pt-BR`.
 */
export type LocaleProblem = "invalid" | "duplicate";

/**
 * A rule of translation tables, as {@link TableRuleError} and {@link TableProblem} name it.
 *
 * @remarks
 * - `malformed`: the content does not have the shape of a table, such as a number where a key belongs.
 * - `noLocales`: the table has no locale.
 * - `invalidLocale`, `duplicateLocale`: a locale breaks {@link localeProblem}.
 * - `unknownSourceLocale`: the source locale is not one of the locales.
 * - `invalidId`, `duplicateId`: an entry id is not a valid id, or two entries share it.
 * - `invalidKey`, `duplicateKey`: an entry key breaks {@link keyProblem}.
 * - `unknownTextLocale`: an entry has a text in a locale the table does not have.
 * - `invalidTextObject`: a text is not an object with a string `text`, or one of its known properties has the wrong
 *   type.
 * - `invalidHash`: a `basis`, an approval or the key of an earlier source is not valid by {@link isValidHash}.
 * - `basisOnSource`: the source text has a `basis`.
 * - `invalidMaxLength`: a maximum length is not a whole number from 1 to {@link MAX_LENGTH_LIMIT}.
 * - `invalidSpeaker`: a speaker breaks {@link isValidSpeaker}.
 * - `unknownEntry`: an operation names an entry id the table does not have.
 * - `unknownLocale`: an operation names a locale the table does not have.
 * - `removeSourceLocale`: an operation would remove the source locale.
 * - `ownedRow`: an operation would rename the key of a row another module owns; see {@link ownerOf}.
 */
export type TableRule =
  | "malformed"
  | "noLocales"
  | "invalidLocale"
  | "duplicateLocale"
  | "unknownSourceLocale"
  | "invalidId"
  | "duplicateId"
  | "invalidKey"
  | "duplicateKey"
  | "unknownTextLocale"
  | "invalidTextObject"
  | "invalidHash"
  | "basisOnSource"
  | "invalidMaxLength"
  | "invalidSpeaker"
  | "unknownEntry"
  | "unknownLocale"
  | "removeSourceLocale"
  | "ownedRow";

/**
 * Thrown by {@link parseTable} and by the operations when content or an edit would break a rule of translation tables.
 *
 * @remarks
 * The message is English and meant for logs; a view shows its own translated text for {@link TableRuleError.rule}.
 * Editors check with {@link keyProblem} and {@link localeProblem} before an edit, so the error only surfaces on a
 * programming mistake or on broken content from the server.
 */
export class TableRuleError extends Error {
  /** The rule the content or the edit breaks. */
  readonly rule: TableRule;

  /**
   * Creates the error.
   *
   * @param rule - the rule that is broken
   * @param message - what is wrong, in English
   */
  constructor(rule: TableRule, message: string) {
    super(message);
    this.name = "TableRuleError";
    this.rule = rule;
  }
}

/**
 * One rule a table breaks, as {@link tableProblems} reports it.
 */
export interface TableProblem {
  /** The rule. */
  readonly rule: TableRule;
  /**
   * Where the rule is broken: `["locales", index]`, `["sourceLocale"]`, `["entries", index, "id"]`,
   * `["entries", { id }, "key"]`, `["entries", { id }, "speaker"]`, `["entries", { id }, "maxLength"]`,
   * `["entries", { id }, "earlierSources", hash]`, `["entries", { id }, "texts", locale]` or, for a hash of a text,
   * `["entries", { id }, "texts", locale, "basis" | "approved"]`.
   */
  readonly path: JsonPath;
  /** The value that breaks the rule: the locale, the id, the key, the speaker, the length or the hash. */
  readonly value: string;
  /** For `invalidKey` and `duplicateKey`, why the key cannot be used. */
  readonly keyProblem?: KeyProblem;
}

/**
 * The pattern of a valid locale: a language of two or three lower-case letters, then subtags of two to eight ASCII
 * letters or digits.
 */
const LOCALE_PATTERN = /^[a-z]{2,3}(?:-[A-Za-z0-9]{2,8})*$/;

/** The characters a key may contain. */
const KEY_CHARACTERS = /^[A-Za-z0-9._:/-]*$/;

/** The pattern of an entry id: a version 7 UUID with the RFC 9562 variant, in lower case. */
const ENTRY_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

/** A control character, Unicode category Cc, which a speaker must not contain. */
const CONTROL_CHARACTER = /\p{Cc}/u;

/** The properties of a table the model knows, in the order the server writes them. */
const TABLE_PROPERTIES: ReadonlySet<string> = new Set(["sourceLocale", "locales", "entries", "review"]);

/** The properties of an entry the model knows, in the order the server writes them. */
const ENTRY_PROPERTIES: ReadonlySet<string> = new Set([
  "id",
  "key",
  "texts",
  "note",
  "speaker",
  "maxLength",
  "earlierSources",
]);

/** The properties of a text the model knows, in the order the server writes them. */
const TEXT_PROPERTIES: ReadonlySet<string> = new Set(["text", "basis", "draft", "approved", "dismissed", "returned"]);

/**
 * Tells whether a text is a valid locale.
 *
 * @remarks
 * A locale is a simplified BCP 47 language tag: a language of two or three lower-case letters, followed by any number
 * of subtags of two to eight ASCII letters or digits, each after a hyphen, for example `en`, `pt-BR` or `zh-Hant-TW`.
 * The rule is the server's.
 *
 * @param locale - the text to check
 * @returns `true` if `locale` is a valid locale
 */
export function isValidLocale(locale: string): boolean {
  return LOCALE_PATTERN.test(locale);
}

/**
 * Tells whether a text is a valid translation key.
 *
 * @remarks
 * A key has 1 to {@link MAX_KEY_LENGTH} characters: ASCII letters, digits and `. _ - : /`. Keys are flat: a dot is
 * part of the key, not a level of nesting, so `menu.start` and `menu` can coexist. The rule is the server's.
 *
 * @param key - the text to check
 * @returns `true` if `key` is a valid key
 */
export function isValidKey(key: string): boolean {
  return key.length > 0 && key.length <= MAX_KEY_LENGTH && KEY_CHARACTERS.test(key);
}

/**
 * Tells whether a text is a valid entry id: the lower-case text of a version 7 UUID with the RFC 9562 variant.
 *
 * @remarks
 * The SDK's `stableId()` makes such ids.
 *
 * @param id - the text to check
 * @returns `true` if `id` is a valid entry id
 */
export function isValidEntryId(id: string): boolean {
  return ENTRY_ID_PATTERN.test(id);
}

/**
 * Tells whether a text is a valid speaker: 1 to {@link MAX_SPEAKER_LENGTH} code points and no control character
 * (Unicode category Cc, such as a line feed or a tab). The rule is the server's.
 *
 * @param speaker - the text to check
 * @returns `true` if `speaker` is a valid speaker
 */
export function isValidSpeaker(speaker: string): boolean {
  const length = codePointLength(speaker);
  return length >= 1 && length <= MAX_SPEAKER_LENGTH && !CONTROL_CHARACTER.test(speaker);
}

/**
 * Tells whether a value is a valid maximum length: a whole number from 1 to {@link MAX_LENGTH_LIMIT}.
 *
 * @param value - the value to check
 * @returns `true` if `value` is a valid maximum length
 */
export function isValidMaxLength(value: number): boolean {
  return Number.isInteger(value) && value >= 1 && value <= MAX_LENGTH_LIMIT;
}

/**
 * Tells whether a text counts as missing: absent, empty or blank.
 *
 * @remarks
 * Blank means only white space as the server defines it, so the editor and the server's progress agree. A no-break
 * space (U+00A0, U+2007, U+202F) is not white space in that definition: a text of only no-break spaces is a text.
 *
 * @param text - the text of an entry in one locale, `undefined` when it has none
 * @returns `true` if the text is missing
 */
export function isMissingText(text: string | undefined): boolean {
  return text === undefined || isBlank(text);
}

/**
 * Returns the text of an entry in one locale as a string.
 *
 * @param entry - the entry
 * @param locale - the locale
 * @returns the text, or `undefined` if the entry has none in the locale
 */
export function textOf(entry: TranslationEntry, locale: string): string | undefined {
  return Object.hasOwn(entry.texts, locale) ? entry.texts[locale]?.text : undefined;
}

/**
 * Tells whether a key can be given to an entry of a table, and if not, why.
 *
 * @remarks
 * The checks run in the order of {@link KeyProblem}: a key that is too long is reported as `tooLong` even if it also
 * has invalid characters.
 *
 * @example
 * ```ts
 * keyProblem(table, "menu.start");             // "duplicate" if another entry has that key
 * keyProblem(table, "menu.start", entry.id);   // null when the entry itself already has it
 * ```
 *
 * @param table - the table
 * @param key - the key to check
 * @param exceptId - the id of the entry being renamed, whose own key does not count as a duplicate
 * @returns the problem, or `null` if the key can be used
 */
export function keyProblem(table: TranslationTable, key: string, exceptId?: string): KeyProblem | null {
  const format = keyFormatProblem(key);
  if (format !== null) {
    return format;
  }
  return table.entries.some((entry) => entry.key === key && entry.id !== exceptId) ? "duplicate" : null;
}

/**
 * Tells whether a locale can be added to a table, and if not, why.
 *
 * @remarks
 * A locale that differs from one of the table's locales only in case is a duplicate, because language tags do not
 * distinguish case. Pass `exceptLocale` to check a new name for one of the table's locales, which may differ from its
 * old name only in case, as when `pt-br` is corrected to `pt-BR`.
 *
 * @example
 * ```ts
 * localeProblem(table, "pt-br");            // "duplicate" if the table has pt-BR
 * localeProblem(table, "pt-BR", "pt-br");   // null: renaming pt-br to pt-BR is a correction
 * ```
 *
 * @param table - the table
 * @param locale - the locale to check
 * @param exceptLocale - one of the table's locales that does not count as a duplicate, the one being renamed
 * @returns the problem, or `null` if the locale can be added
 */
export function localeProblem(table: TranslationTable, locale: string, exceptLocale?: string): LocaleProblem | null {
  if (!isValidLocale(locale)) {
    return "invalid";
  }
  const folded = foldCase(locale);
  return table.locales.some((each) => each !== exceptLocale && foldCase(each) === folded) ? "duplicate" : null;
}

/**
 * Lists every rule a table breaks.
 *
 * @remarks
 * Content made by {@link parseTable} and the operations never breaks a rule; this finds what a merge of two people's
 * changes can produce, such as two new entries with the same key. Each duplicate is reported once, at its second and
 * every later occurrence. A text that is not a {@link TranslationText} is reported as `invalidTextObject`, and its
 * other properties are not looked at.
 *
 * @param table - the table to check
 * @returns the problems in the order of the content, empty when the table is valid
 */
export function tableProblems(table: TranslationTable): readonly TableProblem[] {
  const problems = [...localeProblems(table.sourceLocale, table.locales)];
  const locales = new Set(table.locales);
  const ids = new Set<string>();
  const keys = new Set<string>();
  table.entries.forEach((entry, index) => {
    if (!isValidEntryId(entry.id)) {
      problems.push({ rule: "invalidId", path: ["entries", index, "id"], value: entry.id });
    } else if (ids.has(entry.id)) {
      problems.push({ rule: "duplicateId", path: ["entries", index, "id"], value: entry.id });
    }
    ids.add(entry.id);
    const at = (...rest: JsonPath): JsonPath => ["entries", { id: entry.id }, ...rest];
    const format = keyFormatProblem(entry.key);
    if (format !== null) {
      problems.push({ rule: "invalidKey", path: at("key"), value: entry.key, keyProblem: format });
    } else if (keys.has(entry.key)) {
      problems.push({ rule: "duplicateKey", path: at("key"), value: entry.key, keyProblem: "duplicate" });
    }
    keys.add(entry.key);
    for (const [locale, text] of Object.entries(entry.texts)) {
      if (!locales.has(locale)) {
        problems.push({ rule: "unknownTextLocale", path: at("texts", locale), value: locale });
      }
      if (!isTextObject(text)) {
        problems.push({ rule: "invalidTextObject", path: at("texts", locale), value: locale });
        continue;
      }
      for (const field of ["basis", "approved"] as const) {
        const hash = text[field];
        if (hash !== undefined && !isValidHash(hash)) {
          problems.push({ rule: "invalidHash", path: at("texts", locale, field), value: hash });
        }
      }
      if (locale === table.sourceLocale && text.basis !== undefined) {
        problems.push({ rule: "basisOnSource", path: at("texts", locale, "basis"), value: locale });
      }
    }
    if (entry.speaker !== undefined && !isValidSpeaker(entry.speaker)) {
      problems.push({ rule: "invalidSpeaker", path: at("speaker"), value: entry.speaker });
    }
    if (entry.maxLength !== undefined && !isValidMaxLength(entry.maxLength)) {
      problems.push({ rule: "invalidMaxLength", path: at("maxLength"), value: String(entry.maxLength) });
    }
    for (const hash of Object.keys(entry.earlierSources ?? {})) {
      if (!isValidHash(hash)) {
        problems.push({ rule: "invalidHash", path: at("earlierSources", hash), value: hash });
      }
    }
  });
  return problems;
}

/**
 * Checks a table against the rules, for `DocumentOptions.validate`.
 *
 * @remarks
 * Pass a `message` function that translates each problem with the module's strings; without one the messages are
 * English.
 *
 * @example
 * ```ts
 * const validate = (table: TranslationTable) =>
 *   validateTable(table, (problem) => t(`problem.${problem.rule}`, { value: problem.value }));
 * ```
 *
 * @param table - the table to check
 * @param message - turns a problem into the text people read
 * @returns the problems, empty when the table is valid
 */
export function validateTable(
  table: TranslationTable,
  message: (problem: TableProblem) => string = englishMessage,
): readonly ContentProblem[] {
  return tableProblems(table).map((problem) => ({ path: problem.path, message: message(problem) }));
}

/**
 * Describes a problem in English.
 *
 * @param problem - the problem
 * @returns the description
 */
export function englishMessage(problem: TableProblem): string {
  switch (problem.rule) {
    case "malformed":
      return "The content is not a translation table";
    case "noLocales":
      return "A translation table needs at least one locale";
    case "invalidLocale":
      return `"${problem.value}" is not a locale; use a language tag such as en, de or pt-BR`;
    case "duplicateLocale":
      return `The locale ${problem.value} is listed twice`;
    case "unknownSourceLocale":
      return `The source locale ${problem.value} is not one of the locales`;
    case "invalidId":
      return `"${problem.value}" is not a valid entry id`;
    case "duplicateId":
      return `The entry id ${problem.value} is used twice`;
    case "invalidKey":
      return `"${problem.value}" is not a valid key; use 1 to ${MAX_KEY_LENGTH} ASCII letters, digits and . _ - : /`;
    case "duplicateKey":
      return `The key ${problem.value} is used twice`;
    case "unknownTextLocale":
      return `A text is in ${problem.value}, which is not one of the locales`;
    case "invalidTextObject":
      return `The text in ${problem.value} is not a text object`;
    case "invalidHash":
      return `"${problem.value}" is not a valid hash`;
    case "basisOnSource":
      return `The source text in ${problem.value} cannot be written against a source`;
    case "invalidMaxLength":
      return `The maximum length ${problem.value} is not valid; use a whole number from 1 to ${MAX_LENGTH_LIMIT}`;
    case "invalidSpeaker":
      return `"${problem.value}" is not a valid speaker; use 1 to ${MAX_SPEAKER_LENGTH} characters without line breaks`;
    case "unknownEntry":
      return `There is no entry with the id ${problem.value}`;
    case "unknownLocale":
      return `The table has no locale ${problem.value}`;
    case "removeSourceLocale":
      return `The source locale ${problem.value} cannot be removed`;
    case "ownedRow":
      return `The string ${problem.value} belongs to another document; its key stays and it is removed only with that document`;
  }
}

/**
 * Reads a translation table from the server's JSON, for `DocumentOptions.parse`.
 *
 * @remarks
 * Reads what the server's codec reads: a missing `locales`, `entries` or `texts` counts as empty, a missing optional
 * property as absent, and `null` is never a value; `sourceLocale`, `id` and `key` are required, and a list with holes
 * is malformed. A text must be an object with a string `text`; a text of the wrong shape breaks `invalidTextObject`.
 * The result is in canonical form: empty texts, notes, speakers, reasons and lists of dismissed warnings are dropped,
 * a `false` `review` or `draft` is dropped, and earlier source texts no translation refers to are dropped.
 * Properties the model does not know are kept on the table, on every entry and on every text.
 *
 * The checks run in the server's order, so both report the same rule first: the shape of `sourceLocale` and
 * `locales`, then the rules of the locales, then the entries in order.
 *
 * The result shares every part of `content` that is already canonical, so content from the server is mostly returned
 * as it is; do not modify `content` afterwards.
 *
 * @param content - the content as the server sent it
 * @returns the table
 * @throws {@link TableRuleError} if the content does not have the shape of a table or breaks a rule
 */
export function parseTable(content: unknown): TranslationTable {
  if (!isRecord(content)) {
    throw malformed("The content must be an object");
  }
  const sourceLocale = content["sourceLocale"];
  if (typeof sourceLocale !== "string") {
    throw malformed("sourceLocale must be a string");
  }
  const rawLocales: unknown = content["locales"] === undefined ? [] : content["locales"];
  if (!Array.isArray(rawLocales)) {
    throw malformed("locales must be a list of strings");
  }
  // Index loops, not every() or map(), which skip the holes of a sparse array.
  for (let index = 0; index < rawLocales.length; index++) {
    if (typeof rawLocales[index] !== "string") {
      throw malformed("locales must be a list of strings");
    }
  }
  const firstLocaleProblem = localeProblems(sourceLocale, rawLocales as readonly string[])[0];
  if (firstLocaleProblem !== undefined) {
    throw new TableRuleError(firstLocaleProblem.rule, englishMessage(firstLocaleProblem));
  }
  const review = content["review"];
  if (review !== undefined && typeof review !== "boolean") {
    throw malformed("review must be a boolean");
  }
  const rawEntries: unknown = content["entries"] === undefined ? [] : content["entries"];
  if (!Array.isArray(rawEntries)) {
    throw malformed("entries must be a list");
  }
  let entriesChanged = content["entries"] === undefined;
  const entries: TranslationEntry[] = [];
  for (let index = 0; index < rawEntries.length; index++) {
    const raw: unknown = rawEntries[index];
    const entry = parseEntry(raw, index);
    entriesChanged ||= entry !== raw;
    entries.push(entry);
  }
  let table: TranslationTable =
    !entriesChanged && content["locales"] !== undefined && review !== false
      ? (content as TranslationTable)
      : {
          ...content,
          sourceLocale,
          locales: rawLocales as readonly string[],
          entries: entriesChanged ? entries : (rawEntries as TranslationEntry[]),
        };
  if (review === false) {
    table = withoutProperty(table, "review");
  }
  const problem = tableProblems(table)[0];
  if (problem !== undefined) {
    throw new TableRuleError(problem.rule, englishMessage(problem));
  }
  // Pruned only after the checks, so a broken earlier source is reported as the server reports it, not dropped.
  const pruned = mapEntries(table.entries, (entry) => pruneEarlierSources(entry, sourceLocale));
  return pruned === table.entries ? table : { ...table, entries: pruned };
}

/**
 * Turns a table into the JSON the server stores, with the properties in the server's order.
 *
 * @remarks
 * The table's properties come first as `sourceLocale`, `locales`, `entries`, `review`; each entry's as `id`, `key`,
 * `texts`, `note`, `speaker`, `maxLength`, `earlierSources`; each text's as `text`, `basis`, `draft`, `approved`,
 * `dismissed`, `returned`. Unknown properties follow in their own order, and absent and canonically empty values are
 * left out. The result is a fresh tree of plain objects and arrays that `JSON.stringify` writes as the server would,
 * so `parseTable(serializeTable(table))` equals `table`.
 *
 * @param table - the table
 * @returns the JSON value
 */
export function serializeTable(table: TranslationTable): Record<string, unknown> {
  const result: Record<string, unknown> = {
    sourceLocale: table.sourceLocale,
    locales: [...table.locales],
    entries: table.entries.map(serializeEntry),
  };
  if (table.review === true) {
    result["review"] = true;
  }
  copyUnknown(table, TABLE_PROPERTIES, result);
  return result;
}

/**
 * Returns the entry with the given id.
 *
 * @param table - the table
 * @param id - the entry id
 * @returns the entry, or `undefined` if the table has none with that id
 */
export function entryById(table: TranslationTable, id: string): TranslationEntry | undefined {
  return table.entries.find((entry) => entry.id === id);
}

/**
 * Returns the entry with the given key.
 *
 * @param table - the table
 * @param key - the key
 * @returns the entry, or `undefined` if the table has none with that key
 */
export function entryByKey(table: TranslationTable, key: string): TranslationEntry | undefined {
  return table.entries.find((entry) => entry.key === key);
}

/**
 * Returns the hash of an entry's current source text, which a current translation has as its `basis`.
 *
 * @param table - the table
 * @param entry - the entry
 * @returns the hash, or `undefined` if the entry has no source text
 */
export function sourceHash(table: TranslationTable, entry: TranslationEntry): string | undefined {
  const source = textOf(entry, table.sourceLocale);
  return source === undefined ? undefined : textHash(source);
}

/**
 * Tells whether a text is approved as it stands: its approval is the hash of its text.
 *
 * @param text - the text
 * @returns `true` if it is approved
 */
export function isApproved(text: TranslationText): boolean {
  return text.approved !== undefined && text.approved === textHash(text.text);
}

/**
 * Sets the text of an entry in one locale: an edit.
 *
 * @remarks
 * An empty `text` removes the text, so the entry has none in that locale. A blank text is kept as written and counts
 * as missing. A text equal to the current one changes nothing.
 *
 * An edit voids the approval and clears a reviewer's reason; dismissed warnings and unknown properties stay. An
 * edited translation is written against the current source text, so its `basis` becomes that text's hash. An edited
 * source text outdates the translations: a translation of unknown basis is taken as written against the old source
 * text, and the old text is kept in `earlierSources` for the translations still written against it. Editing the
 * source back to the old text makes them current again.
 *
 * @example
 * ```ts
 * document.change((table) => setText(table, entry.id, "de", "Starten"), { label: t("change.text") });
 * document.change((table) => setText(table, entry.id, "ja", "スタ", { draft: true }));
 * ```
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param locale - one of the table's locales
 * @param text - the new text, or the empty string to remove it
 * @param options - `draft: true` to keep the edited text as a draft instead of confirming it
 * @returns the changed table, or `table` itself if the entry already has that text
 * @throws {@link TableRuleError} with `unknownEntry` or `unknownLocale` if the table has no such entry or locale
 */
export function setText(
  table: TranslationTable,
  entryId: string,
  locale: string,
  text: string,
  options: { readonly draft?: boolean } = {},
): TranslationTable {
  requireLocale(table, locale);
  return updateEntry(table, entryId, (entry) => {
    const old = entry.texts[locale];
    if ((old?.text ?? "") === text) {
      return entry;
    }
    const isSource = locale === table.sourceLocale;
    let texts: Record<string, TranslationText>;
    if (text === "") {
      texts = withoutProperty(entry.texts, locale);
    } else {
      const basis = isSource ? undefined : sourceHash(table, entry);
      texts = { ...entry.texts };
      defineProperty(texts, locale, edited(old ?? { text }, text, basis, options.draft === true));
    }
    let earlierSources = entry.earlierSources;
    if (isSource && old !== undefined) {
      const oldHash = textHash(old.text);
      for (const [each, value] of Object.entries(texts)) {
        if (each !== locale && value.basis === undefined) {
          defineProperty(texts, each, { ...value, basis: oldHash });
        }
      }
      earlierSources = { ...earlierSources };
      if (!Object.hasOwn(earlierSources, oldHash)) {
        defineProperty(earlierSources, oldHash, old.text);
      }
    }
    return pruneEarlierSources({ ...entry, texts, ...(earlierSources === undefined ? {} : { earlierSources }) }, table.sourceLocale);
  });
}

/**
 * Confirms a translation as it stands: it is no longer a draft, and it counts as written against the current source
 * text, so an outdated translation becomes current. A reviewer's reason stays until the next edit.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param locale - one of the table's locales
 * @returns the changed table, or `table` itself if the text is missing or already confirmed and current
 * @throws {@link TableRuleError} with `unknownEntry` or `unknownLocale` if the table has no such entry or locale
 */
export function confirmText(table: TranslationTable, entryId: string, locale: string): TranslationTable {
  return updateText(table, entryId, locale, (text, entry) => {
    const basis = locale === table.sourceLocale ? undefined : sourceHash(table, entry);
    if (text.draft !== true && text.basis === (basis ?? text.basis)) {
      return text;
    }
    return withFields(text, { draft: undefined, basis: basis ?? text.basis });
  });
}

/**
 * Approves a text as it stands: its approval becomes the hash of its text, it is confirmed and current, and a
 * reviewer's reason is cleared.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param locale - one of the table's locales
 * @returns the changed table, or `table` itself if the text is missing or already approved, confirmed and current
 * @throws {@link TableRuleError} with `unknownEntry` or `unknownLocale` if the table has no such entry or locale
 */
export function approveText(table: TranslationTable, entryId: string, locale: string): TranslationTable {
  return updateText(table, entryId, locale, (text, entry) => {
    const basis = locale === table.sourceLocale ? undefined : sourceHash(table, entry);
    const approved = textHash(text.text);
    if (text.approved === approved && text.draft !== true && text.returned === undefined
        && text.basis === (basis ?? text.basis)) {
      return text;
    }
    return withFields(text, { approved, draft: undefined, returned: undefined, basis: basis ?? text.basis });
  });
}

/**
 * Sends a translation back with a reason: it becomes a draft again, its approval is voided, and the reason stays
 * until the next edit.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param locale - one of the table's locales
 * @param reason - why the text goes back, shown to the translator; the empty string sends it back without one
 * @returns the changed table, or `table` itself if the text is missing or already sent back for that reason
 * @throws {@link TableRuleError} with `unknownEntry` or `unknownLocale` if the table has no such entry or locale
 */
export function returnText(table: TranslationTable, entryId: string, locale: string, reason: string): TranslationTable {
  return updateText(table, entryId, locale, (text) => {
    const returned = reason === "" ? undefined : reason;
    if (text.draft === true && text.approved === undefined && text.returned === returned) {
      return text;
    }
    return withFields(text, { draft: true, approved: undefined, returned });
  });
}

/**
 * Dismisses a warning for one text, or takes the dismissal back.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param locale - one of the table's locales
 * @param check - the id of the check
 * @param dismissed - `true` to dismiss the warning, `false` to show it again
 * @returns the changed table, or `table` itself if the text is missing or the warning already is as asked
 * @throws {@link TableRuleError} with `unknownEntry` or `unknownLocale` if the table has no such entry or locale
 */
export function dismissCheck(
  table: TranslationTable,
  entryId: string,
  locale: string,
  check: CheckId,
  dismissed = true,
): TranslationTable {
  return updateText(table, entryId, locale, (text) => {
    const current = text.dismissed ?? [];
    if (current.includes(check) === dismissed) {
      return text;
    }
    const next = dismissed ? [...current, check] : current.filter((each) => each !== check);
    return withFields(text, { dismissed: next.length === 0 ? undefined : next });
  });
}

/**
 * Keeps the translations of an entry after a change of its source text that does not change their meaning, such as
 * a typo fix: every translation written against `previousSource` counts as written against the current source text.
 *
 * @example
 * ```ts
 * const before = textOf(entry, table.sourceLocale) ?? "";
 * let next = setText(table, entry.id, table.sourceLocale, "Fire!");
 * next = keepTranslations(next, entry.id, before);   // "That was a typo fix, keep the translations"
 * ```
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param previousSource - the source text before the change
 * @returns the changed table, or `table` itself if no translation was written against `previousSource` or the entry
 *   has no source text
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry
 */
export function keepTranslations(table: TranslationTable, entryId: string, previousSource: string): TranslationTable {
  return updateEntry(table, entryId, (entry) => {
    const current = sourceHash(table, entry);
    const previous = textHash(previousSource);
    if (current === undefined || current === previous) {
      return entry;
    }
    let changed = false;
    const texts: Record<string, TranslationText> = {};
    for (const [locale, text] of Object.entries(entry.texts)) {
      const keep = locale !== table.sourceLocale && text.basis === previous;
      changed ||= keep;
      defineProperty(texts, locale, keep ? { ...text, basis: current } : text);
    }
    return changed ? pruneEarlierSources({ ...entry, texts }, table.sourceLocale) : entry;
  });
}

/**
 * Sets the note of an entry.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param note - the new note, or the empty string to remove it
 * @returns the changed table, or `table` itself if the entry already has that note
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry
 */
export function setNote(table: TranslationTable, entryId: string, note: string): TranslationTable {
  return updateEntry(table, entryId, (entry) => {
    if ((entry.note ?? "") === note) {
      return entry;
    }
    return note === "" ? withoutProperty(entry, "note") : { ...entry, note };
  });
}

/**
 * Sets who says the line of an entry, as a typed name.
 *
 * @remarks
 * A typed name that differs from the one the entry has lets go of the document the entry names as its speaker
 * ({@link speakerRefOf}): the person typed someone else. To make a document the speaker, use {@link setSpeakerRef}.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param speaker - the speaker, or the empty string to remove it
 * @returns the changed table, or `table` itself if the entry already has that speaker
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry, `invalidSpeaker` if the speaker
 *   breaks {@link isValidSpeaker}
 */
export function setSpeaker(table: TranslationTable, entryId: string, speaker: string): TranslationTable {
  return updateEntry(table, entryId, (entry) => {
    if ((entry.speaker ?? "") === speaker) {
      return entry;
    }
    // A typed name is a speaker of its own: the document picked before no longer says the line.
    const released = Object.hasOwn(entry, SPEAKER_REF) ? withoutProperty(entry, SPEAKER_REF) : entry;
    if (speaker === "") {
      return withoutProperty(released, "speaker");
    }
    if (!isValidSpeaker(speaker)) {
      throw new TableRuleError("invalidSpeaker", englishMessage({ rule: "invalidSpeaker", path: [], value: speaker }));
    }
    return { ...released, speaker };
  });
}

/**
 * A document that speaks a line, as {@link setSpeakerRef} takes it.
 */
export interface SpeakerChoiceRef {
  /** The id of the document, such as a character. */
  readonly document: string;
  /** The name the document goes by now; kept beside the reference for wherever no module names the document. */
  readonly name: string;
}

/**
 * Makes a document, such as a character, the speaker of an entry.
 *
 * @example
 * ```ts
 * // The translator picks Mira in the speaker field:
 * document.change((table) => setSpeakerRef(table, entry.id, { document: mira.id, name: mira.name }));
 * ```
 *
 * @remarks
 * Writes the entry's `speakerRef` and refreshes its typed `speaker` with the document's current name, which is shown
 * wherever no module names the document; nothing else of the entry or of the table changes. A name that is not a
 * valid speaker is cut to {@link MAX_SPEAKER_LENGTH} code points with its control characters turned into spaces, and
 * a name left blank keeps the typed speaker as it was, so the reference is always written. `null` lets go of the
 * document and keeps the typed name.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param speaker - the document and its name, or `null` to let go of the document
 * @returns the changed table, or `table` itself if the entry already has that speaker
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry
 */
export function setSpeakerRef(table: TranslationTable, entryId: string, speaker: SpeakerChoiceRef | null): TranslationTable {
  return updateEntry(table, entryId, (entry) => {
    if (speaker === null) {
      return Object.hasOwn(entry, SPEAKER_REF) ? withoutProperty(entry, SPEAKER_REF) : entry;
    }
    const name = keptSpeakerName(speaker.name);
    const sameRef = speakerRefOf(entry) === speaker.document;
    const sameName = name === null || entry.speaker === name;
    if (sameRef && sameName) {
      return entry;
    }
    const withRef = sameRef ? entry : { ...withoutProperty(entry, SPEAKER_REF), [SPEAKER_REF]: { speaker: { document: speaker.document } } };
    return name === null || withRef.speaker === name ? withRef : { ...withRef, speaker: name };
  });
}

/**
 * Turns a document's name into a typed speaker to keep beside its reference.
 *
 * @param name - the name
 * @returns the name as a valid speaker, or `null` when nothing is left of it
 */
function keptSpeakerName(name: string): string | null {
  // Control characters become spaces (the rule is the server's), then the name is cut by code points.
  const cleaned = [...name.replace(/\p{Cc}/gu, " ").trim()].slice(0, MAX_SPEAKER_LENGTH).join("").trim();
  return cleaned === "" ? null : cleaned;
}

/**
 * Sets the maximum length of every text of an entry.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param maxLength - the maximum length in code points, or `undefined` to remove it
 * @returns the changed table, or `table` itself if the entry already has that maximum length
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry, `invalidMaxLength` if the length
 *   breaks {@link isValidMaxLength}
 */
export function setMaxLength(table: TranslationTable, entryId: string, maxLength: number | undefined): TranslationTable {
  return updateEntry(table, entryId, (entry) => {
    if (entry.maxLength === maxLength) {
      return entry;
    }
    if (maxLength === undefined) {
      return withoutProperty(entry, "maxLength");
    }
    if (!isValidMaxLength(maxLength)) {
      throw new TableRuleError("invalidMaxLength", englishMessage({ rule: "invalidMaxLength", path: [],
        value: String(maxLength) }));
    }
    return { ...entry, maxLength };
  });
}

/**
 * Turns reviews on or off: with reviews, translations must be approved to count as done.
 *
 * @param table - the table
 * @param review - whether translations must be approved
 * @returns the changed table, or `table` itself if reviews already are as asked
 */
export function setReview(table: TranslationTable, review: boolean): TranslationTable {
  if ((table.review === true) === review) {
    return table;
  }
  return review ? { ...table, review: true } : withoutProperty(table, "review");
}

/**
 * Renames the key of an entry; its id stays, so references from other documents keep working.
 *
 * @param table - the table
 * @param entryId - the id of the entry
 * @param key - the new key
 * @returns the changed table, or `table` itself if the entry already has that key
 * @throws {@link TableRuleError} with `unknownEntry` if the table has no such entry, `ownedRow` if another module owns
 *   the row ({@link isOwned}), since games look its text up by the key, `invalidKey` or `duplicateKey` if
 *   {@link keyProblem} rejects the key
 */
export function renameKey(table: TranslationTable, entryId: string, key: string): TranslationTable {
  return updateEntry(table, entryId, (entry) => {
    if (entry.key === key) {
      return entry;
    }
    if (isOwned(entry)) {
      throw new TableRuleError("ownedRow", englishMessage({ rule: "ownedRow", path: [], value: entry.key }));
    }
    requireKey(table, key, entryId);
    return { ...entry, key };
  });
}

/**
 * Inserts a new entry without texts.
 *
 * @example
 * ```ts
 * // Ctrl+Enter on the row of `current`:
 * document.change((table) => insertEntry(table, current.id, draftKey, stableId()));
 * ```
 *
 * @param table - the table
 * @param afterId - the id of the entry the new one follows, or `null` to insert it first
 * @param key - the key of the new entry
 * @remarks
 * The caller supplies the id rather than the model making one, so the operation stays a pure function of its
 * arguments: replaying it gives the same table, and the editor knows the new row's id before the change is applied,
 * to focus it or to refer to it.
 *
 * @param id - the id of the new entry, from the SDK's `stableId()`
 * @returns the changed table
 * @throws {@link TableRuleError} with `unknownEntry` if there is no entry `afterId`, `invalidId` or `duplicateId` if
 *   `id` is not a valid id or is taken, `invalidKey` or `duplicateKey` if {@link keyProblem} rejects the key
 */
export function insertEntry(
  table: TranslationTable,
  afterId: string | null,
  key: string,
  id: string,
): TranslationTable {
  if (!isValidEntryId(id)) {
    throw new TableRuleError("invalidId", `"${id}" is not a valid entry id`);
  }
  if (table.entries.some((entry) => entry.id === id)) {
    throw new TableRuleError("duplicateId", `The entry id ${id} is used twice`);
  }
  requireKey(table, key);
  const index = afterId === null ? 0 : indexOfEntry(table, afterId) + 1;
  const entries = [...table.entries];
  entries.splice(index, 0, { id, key, texts: {} });
  return { ...table, entries };
}

/**
 * Removes entries.
 *
 * @remarks
 * Ids the table does not have are ignored, so removing what someone else already removed is not an error. A row
 * another module owns ({@link isOwned}) is never removed: it goes only with its document, so it stays where it is.
 *
 * @param table - the table
 * @param ids - the ids of the entries to remove
 * @returns the changed table, or `table` itself if none of the ids is in it or only owned rows are
 */
export function removeEntries(table: TranslationTable, ids: readonly string[]): TranslationTable {
  const removed = new Set(ids);
  const entries = table.entries.filter((entry) => !removed.has(entry.id) || isOwned(entry));
  return entries.length === table.entries.length ? table : { ...table, entries };
}

/**
 * Adds a locale, without texts.
 *
 * @param table - the table
 * @param locale - the locale to add
 * @param index - where in the column order the locale goes, clamped to the columns; the end when omitted or not a
 *   number
 * @returns the changed table
 * @throws {@link TableRuleError} with `invalidLocale` or `duplicateLocale` if {@link localeProblem} rejects the
 *   locale
 */
export function addLocale(
  table: TranslationTable,
  locale: string,
  index: number = table.locales.length,
): TranslationTable {
  requireNewLocale(table, locale);
  const locales = [...table.locales];
  const at = Number.isNaN(index) ? locales.length : Math.max(0, Math.min(Math.trunc(index), locales.length));
  locales.splice(at, 0, locale);
  return { ...table, locales };
}

/**
 * Removes a locale and every text in it.
 *
 * @remarks
 * Use {@link missingCount} to tell people how many texts they lose: the entries count minus the missing texts of the
 * locale is the number of texts with content. Earlier source texts only the removed texts referred to are dropped.
 *
 * @param table - the table
 * @param locale - the locale to remove
 * @returns the changed table
 * @throws {@link TableRuleError} with `unknownLocale` if the table has no such locale, `removeSourceLocale` if it is
 *   the source locale
 */
export function removeLocale(table: TranslationTable, locale: string): TranslationTable {
  requireLocale(table, locale);
  if (locale === table.sourceLocale) {
    throw new TableRuleError("removeSourceLocale", `The source locale ${locale} cannot be removed`);
  }
  return {
    ...table,
    locales: table.locales.filter((each) => each !== locale),
    entries: mapEntries(table.entries, (entry) =>
      Object.hasOwn(entry.texts, locale)
        ? pruneEarlierSources({ ...entry, texts: withoutProperty(entry.texts, locale) }, table.sourceLocale)
        : entry,
    ),
  };
}

/**
 * Renames a locale, keeping its place in the column order and every text in it.
 *
 * @remarks
 * Renaming the source locale renames the source locale as well. Use it to correct a tag, such as `pt-br` to `pt-BR`:
 * a new name that differs from the old one only in case is allowed, while one that differs only in case from another
 * locale of the table is a duplicate.
 *
 * @param table - the table
 * @param from - the locale to rename
 * @param to - its new name
 * @returns the changed table, or `table` itself if `from` equals `to`
 * @throws {@link TableRuleError} with `unknownLocale` if the table has no locale `from`, `invalidLocale` or
 *   `duplicateLocale` if {@link localeProblem} rejects `to` with `from` excepted
 */
export function renameLocale(table: TranslationTable, from: string, to: string): TranslationTable {
  requireLocale(table, from);
  if (from === to) {
    return table;
  }
  requireNewLocale(table, to, from);
  return {
    ...table,
    sourceLocale: table.sourceLocale === from ? to : table.sourceLocale,
    locales: table.locales.map((each) => (each === from ? to : each)),
    entries: mapEntries(table.entries, (entry) => {
      if (!Object.hasOwn(entry.texts, from)) {
        return entry;
      }
      const texts: Record<string, TranslationText> = {};
      for (const [locale, text] of Object.entries(entry.texts)) {
        defineProperty(texts, locale === from ? to : locale, text);
      }
      return { ...entry, texts };
    }),
  };
}

/**
 * Makes one of the table's locales the source locale.
 *
 * @remarks
 * Translations are written against a source text in another language, so the hashes are rebased: a translation that
 * was current counts as written against the new source text, and so does the old source text, which becomes a
 * translation; one that was outdated stays outdated; the new source text loses its `basis`. Earlier source texts are
 * in the old source language and are dropped.
 *
 * @param table - the table
 * @param locale - one of the table's locales
 * @returns the changed table, or `table` itself if `locale` already is the source locale
 * @throws {@link TableRuleError} with `unknownLocale` if the table has no such locale
 */
export function setSourceLocale(table: TranslationTable, locale: string): TranslationTable {
  requireLocale(table, locale);
  if (locale === table.sourceLocale) {
    return table;
  }
  const next: TranslationTable = { ...table, sourceLocale: locale };
  return {
    ...next,
    entries: mapEntries(table.entries, (entry) => {
      const oldHash = sourceHash(table, entry);
      const newHash = sourceHash(next, entry);
      const texts: Record<string, TranslationText> = {};
      for (const [each, text] of Object.entries(entry.texts)) {
        let value = text;
        if (each === locale) {
          value = withFields(text, { basis: undefined });
        } else if (each === table.sourceLocale || text.basis === undefined || text.basis === oldHash) {
          value = withFields(text, { basis: newHash });
        }
        defineProperty(texts, each, value);
      }
      return { ...withoutProperty(entry, "earlierSources"), texts };
    }),
  };
}

/**
 * Tells whether an entry's text in a locale is missing by {@link isMissingText}.
 *
 * @param entry - the entry
 * @param locale - the locale
 * @returns `true` if the text is missing
 */
export function isMissing(entry: TranslationEntry, locale: string): boolean {
  return isMissingText(textOf(entry, locale));
}

/**
 * Counts missing texts.
 *
 * @remarks
 * With a locale, the number of entries whose text in it is missing. Without one, the number of missing texts in every
 * locale together, the source locale included: an entry without a text in two locales counts twice. The figure per
 * target locale is the count of the `missing` state.
 *
 * @param table - the table
 * @param locale - the locale to count in, one of the table's; every locale when omitted
 * @returns the number of missing texts
 * @throws {@link TableRuleError} with `unknownLocale` if `locale` is given and the table has no such locale
 */
export function missingCount(table: TranslationTable, locale?: string): number {
  if (locale !== undefined) {
    requireLocale(table, locale);
  }
  const locales = locale === undefined ? table.locales : [locale];
  let count = 0;
  for (const entry of table.entries) {
    for (const each of locales) {
      if (isMissing(entry, each)) {
        count++;
      }
    }
  }
  return count;
}

/**
 * Lists the entries with a missing text.
 *
 * @param table - the table
 * @param locale - the locale to look in, one of the table's; with it omitted, an entry counts if its text in any
 *   locale is missing
 * @returns the entries in display order
 * @throws {@link TableRuleError} with `unknownLocale` if `locale` is given and the table has no such locale
 */
export function missingEntries(table: TranslationTable, locale?: string): readonly TranslationEntry[] {
  if (locale !== undefined) {
    requireLocale(table, locale);
  }
  const locales = locale === undefined ? table.locales : [locale];
  return table.entries.filter((entry) => locales.some((each) => isMissing(entry, each)));
}

/**
 * Tells why a key does not have the form of a key, without looking at other entries.
 *
 * @param key - the key
 * @returns the problem, or `null` if the key has the form of a key
 */
function keyFormatProblem(key: string): KeyProblem | null {
  if (key.length === 0) {
    return "empty";
  }
  if (key.length > MAX_KEY_LENGTH) {
    return "tooLong";
  }
  return KEY_CHARACTERS.test(key) ? null : "invalidCharacters";
}

/**
 * Throws unless a key can be given to an entry.
 *
 * @param table - the table
 * @param key - the key
 * @param exceptId - the id of the entry being renamed
 * @throws {@link TableRuleError} with `invalidKey` or `duplicateKey`
 */
function requireKey(table: TranslationTable, key: string, exceptId?: string): void {
  const problem = keyProblem(table, key, exceptId);
  if (problem === "duplicate") {
    throw new TableRuleError("duplicateKey", `The key ${key} is used twice`);
  }
  if (problem !== null) {
    throw new TableRuleError("invalidKey", `"${key}" is not a valid key (${problem})`);
  }
}

/**
 * Throws unless the table has a locale.
 *
 * @param table - the table
 * @param locale - the locale
 * @throws {@link TableRuleError} with `unknownLocale`
 */
function requireLocale(table: TranslationTable, locale: string): void {
  if (!table.locales.includes(locale)) {
    throw new TableRuleError("unknownLocale", `The table has no locale ${locale}`);
  }
}

/**
 * Lists the problems of the locale rules: at least one locale, every locale valid, no two that differ only in case,
 * and the source locale among them.
 *
 * @param sourceLocale - the source locale
 * @param locales - the locales
 * @returns the problems in the order of the locales, the source locale last
 */
function localeProblems(sourceLocale: string, locales: readonly string[]): TableProblem[] {
  const problems: TableProblem[] = [];
  if (locales.length === 0) {
    problems.push({ rule: "noLocales", path: ["locales"], value: "" });
  }
  const folded = new Set<string>();
  for (let index = 0; index < locales.length; index++) {
    const locale = locales[index] as string;
    if (!isValidLocale(locale)) {
      problems.push({ rule: "invalidLocale", path: ["locales", index], value: locale });
    } else if (folded.has(foldCase(locale))) {
      problems.push({ rule: "duplicateLocale", path: ["locales", index], value: locale });
    }
    folded.add(foldCase(locale));
  }
  if (!locales.includes(sourceLocale)) {
    problems.push({ rule: "unknownSourceLocale", path: ["sourceLocale"], value: sourceLocale });
  }
  return problems;
}

/**
 * Folds the case of a locale for comparison: language tags do not distinguish case.
 *
 * @remarks
 * Valid locales are ASCII, so lower-casing them is the same in every locale of the runtime.
 *
 * @param locale - the locale
 * @returns the locale in lower case
 */
function foldCase(locale: string): string {
  return locale.toLowerCase();
}

/**
 * Throws unless a locale can be added.
 *
 * @param table - the table
 * @param locale - the locale
 * @param exceptLocale - one of the table's locales that does not count as a duplicate
 * @throws {@link TableRuleError} with `invalidLocale` or `duplicateLocale`
 */
function requireNewLocale(table: TranslationTable, locale: string, exceptLocale?: string): void {
  const problem = localeProblem(table, locale, exceptLocale);
  if (problem === "invalid") {
    throw new TableRuleError("invalidLocale", `"${locale}" is not a locale`);
  }
  if (problem === "duplicate") {
    throw new TableRuleError("duplicateLocale", `The locale ${locale} is listed twice`);
  }
}

/**
 * Finds the index of an entry.
 *
 * @param table - the table
 * @param id - the entry id
 * @returns the index
 * @throws {@link TableRuleError} with `unknownEntry`
 */
function indexOfEntry(table: TranslationTable, id: string): number {
  const index = table.entries.findIndex((entry) => entry.id === id);
  if (index < 0) {
    throw new TableRuleError("unknownEntry", `There is no entry with the id ${id}`);
  }
  return index;
}

/**
 * Replaces one entry by the result of a function, sharing everything else.
 *
 * @param table - the table
 * @param id - the entry id
 * @param update - computes the new entry; returning its argument changes nothing
 * @returns the changed table, or `table` itself if `update` returned its argument
 * @throws {@link TableRuleError} with `unknownEntry`
 */
function updateEntry(
  table: TranslationTable,
  id: string,
  update: (entry: TranslationEntry) => TranslationEntry,
): TranslationTable {
  const index = indexOfEntry(table, id);
  const entry = table.entries[index] as TranslationEntry;
  const next = update(entry);
  if (next === entry) {
    return table;
  }
  const entries = [...table.entries];
  entries[index] = next;
  return { ...table, entries };
}

/**
 * Replaces one text by the result of a function, sharing everything else; a missing text is left alone.
 *
 * @param table - the table
 * @param entryId - the entry id
 * @param locale - one of the table's locales
 * @param update - computes the new text from the text and its entry; returning its argument changes nothing
 * @returns the changed table, or `table` itself if the text is missing or `update` returned its argument
 * @throws {@link TableRuleError} with `unknownEntry` or `unknownLocale`
 */
function updateText(
  table: TranslationTable,
  entryId: string,
  locale: string,
  update: (text: TranslationText, entry: TranslationEntry) => TranslationText,
): TranslationTable {
  requireLocale(table, locale);
  return updateEntry(table, entryId, (entry) => {
    const text = Object.hasOwn(entry.texts, locale) ? entry.texts[locale] : undefined;
    if (text === undefined) {
      return entry;
    }
    const next = update(text, entry);
    if (next === text) {
      return entry;
    }
    const texts = { ...entry.texts };
    defineProperty(texts, locale, next);
    return pruneEarlierSources({ ...entry, texts }, table.sourceLocale);
  });
}

/**
 * Maps entries, returning the input array itself if no entry changed.
 *
 * @param entries - the entries
 * @param update - computes each new entry; returning its argument keeps it
 * @returns the entries
 */
function mapEntries(
  entries: readonly TranslationEntry[],
  update: (entry: TranslationEntry) => TranslationEntry,
): readonly TranslationEntry[] {
  let changed = false;
  const result = entries.map((entry) => {
    const next = update(entry);
    changed ||= next !== entry;
    return next;
  });
  return changed ? result : entries;
}

/**
 * Returns a text after an edit: the new text, written against a source, a draft or confirmed; the approval and the
 * reason are dropped, dismissed warnings and unknown properties kept.
 *
 * @param old - the text before the edit
 * @param text - the new text, not empty
 * @param basis - the hash of the source it is written against, or `undefined` for a source text or one without source
 * @param draft - whether the new text is a draft
 * @returns the edited text
 */
function edited(old: TranslationText, text: string, basis: string | undefined, draft: boolean): TranslationText {
  return withFields(old, { text, basis, draft: draft ? true : undefined, approved: undefined, returned: undefined });
}

/**
 * Returns a copy of a text with some known properties set or, for `undefined`, removed, in the server's order.
 *
 * @param text - the text
 * @param fields - the properties to change
 * @returns the copy
 */
function withFields(
  text: TranslationText,
  fields: { readonly [name in keyof Omit<TranslationText, number>]?: TranslationText[name] | undefined },
): TranslationText {
  const merged: Record<string, unknown> = { ...text, ...fields };
  const result: Record<string, unknown> = {};
  for (const name of TEXT_PROPERTIES) {
    if (merged[name] !== undefined) {
      result[name] = merged[name];
    }
  }
  copyUnknown(text, TEXT_PROPERTIES, result, false);
  return result as TranslationText;
}

/**
 * Keeps the earlier source texts of an entry that a translation still refers to: the hashes some translation's
 * `basis` names that differ from the hash of the current source text.
 *
 * @param entry - the entry
 * @param sourceLocale - the source locale of the table
 * @returns `entry` itself if nothing is pruned, otherwise a copy with the referenced earlier sources in their order
 */
function pruneEarlierSources(entry: TranslationEntry, sourceLocale: string): TranslationEntry {
  const earlier = entry.earlierSources;
  if (earlier === undefined) {
    return entry;
  }
  const source = textOf(entry, sourceLocale);
  const current = source === undefined ? undefined : textHash(source);
  const referenced = new Set<string>();
  for (const [locale, text] of Object.entries(entry.texts)) {
    if (locale !== sourceLocale && text.basis !== undefined && text.basis !== current) {
      referenced.add(text.basis);
    }
  }
  const kept: Record<string, string> = {};
  let count = 0;
  for (const [hash, text] of Object.entries(earlier)) {
    if (referenced.has(hash)) {
      defineProperty(kept, hash, text);
      count++;
    }
  }
  if (count === Object.keys(earlier).length && count > 0) {
    return entry;
  }
  return count === 0 ? withoutProperty(entry, "earlierSources") : { ...entry, earlierSources: kept };
}

/**
 * Tells whether a value has the shape of a {@link TranslationText}: an object with a string `text` and known
 * properties of the right type.
 *
 * @param value - the value
 * @returns `true` if it is a text object
 */
function isTextObject(value: unknown): value is TranslationText {
  if (!isRecord(value) || typeof value["text"] !== "string") {
    return false;
  }
  for (const name of ["basis", "approved", "returned"]) {
    if (value[name] !== undefined && typeof value[name] !== "string") {
      return false;
    }
  }
  const draft = value["draft"];
  const dismissed = value["dismissed"];
  return (draft === undefined || typeof draft === "boolean") && (dismissed === undefined || isStringList(dismissed));
}

/**
 * Tells whether a value is a list of strings without holes.
 *
 * @param value - the value
 * @returns `true` if it is
 */
function isStringList(value: unknown): value is readonly string[] {
  if (!Array.isArray(value)) {
    return false;
  }
  for (let index = 0; index < value.length; index++) {
    if (typeof value[index] !== "string") {
      return false;
    }
  }
  return true;
}

/**
 * Reads one entry, returning `raw` itself when it already is a canonical entry.
 *
 * @param raw - the entry as the server sent it
 * @param index - its index, for the error message
 * @returns the entry, with its earlier sources not yet pruned
 * @throws {@link TableRuleError} with `malformed` if the entry does not have the shape of an entry,
 *   `invalidTextObject` if a text does not have the shape of a text
 */
function parseEntry(raw: unknown, index: number): TranslationEntry {
  if (!isRecord(raw)) {
    throw malformed(`entries[${index}] must be an object`);
  }
  if (typeof raw["id"] !== "string") {
    throw malformed(`entries[${index}].id must be a string`);
  }
  if (typeof raw["key"] !== "string") {
    throw malformed(`entries[${index}].key must be a string`);
  }
  for (const name of ["note", "speaker"]) {
    if (raw[name] !== undefined && typeof raw[name] !== "string") {
      throw malformed(`entries[${index}].${name} must be a string`);
    }
  }
  if (raw["maxLength"] !== undefined && typeof raw["maxLength"] !== "number") {
    throw malformed(`entries[${index}].maxLength must be a number`);
  }
  const earlier = raw["earlierSources"];
  if (earlier !== undefined && (!isRecord(earlier) || !Object.values(earlier).every((text) => typeof text === "string"))) {
    throw malformed(`entries[${index}].earlierSources must map hashes to texts`);
  }
  const rawTexts = raw["texts"] === undefined ? {} : raw["texts"];
  if (!isRecord(rawTexts)) {
    throw malformed(`entries[${index}].texts must be an object`);
  }
  let changed = raw["texts"] === undefined;
  const texts: Record<string, TranslationText> = {};
  for (const [locale, value] of Object.entries(rawTexts)) {
    const text = parseText(value, index, locale);
    if (text === null) {
      changed = true;
    } else {
      changed ||= text !== value;
      defineProperty(texts, locale, text);
    }
  }
  let entry: TranslationEntry = changed ? ({ ...raw, texts } as TranslationEntry) : (raw as TranslationEntry);
  for (const name of ["note", "speaker"]) {
    if (entry[name] === "") {
      entry = withoutProperty(entry, name);
    }
  }
  if (earlier !== undefined && Object.keys(earlier).length === 0) {
    entry = withoutProperty(entry, "earlierSources");
  }
  return entry;
}

/**
 * Reads one text, returning `raw` itself when it already is a canonical text.
 *
 * @param raw - the text as the server sent it
 * @param index - the index of its entry, for the error message
 * @param locale - its locale, for the error message
 * @returns the text, or `null` for an empty text, which the entry drops
 * @throws {@link TableRuleError} with `invalidTextObject` if the text does not have the shape of a text
 */
function parseText(raw: unknown, index: number, locale: string): TranslationText | null {
  if (!isTextObject(raw)) {
    throw new TableRuleError("invalidTextObject", `entries[${index}].texts.${locale} is not a text object`);
  }
  if (raw.text === "") {
    return null;
  }
  const draft: unknown = raw["draft"];
  const canonical = draft !== false && raw.returned !== "" && (raw.dismissed === undefined || raw.dismissed.length > 0);
  return canonical
    ? raw
    : withFields(raw, {
        draft: draft === true ? true : undefined,
        returned: raw.returned === "" ? undefined : raw.returned,
        dismissed: raw.dismissed?.length === 0 ? undefined : raw.dismissed,
      });
}

/**
 * Turns one entry into the JSON the server stores.
 *
 * @param entry - the entry
 * @returns the JSON value
 */
function serializeEntry(entry: TranslationEntry): Record<string, unknown> {
  const texts: Record<string, unknown> = {};
  for (const [locale, text] of Object.entries(entry.texts)) {
    if (text.text !== "") {
      defineProperty(texts, locale, serializeText(text));
    }
  }
  const result: Record<string, unknown> = { id: entry.id, key: entry.key, texts };
  if (entry.note !== undefined && entry.note !== "") {
    result["note"] = entry.note;
  }
  if (entry.speaker !== undefined && entry.speaker !== "") {
    result["speaker"] = entry.speaker;
  }
  if (entry.maxLength !== undefined) {
    result["maxLength"] = entry.maxLength;
  }
  if (entry.earlierSources !== undefined && Object.keys(entry.earlierSources).length > 0) {
    result["earlierSources"] = copyJson(entry.earlierSources);
  }
  copyUnknown(entry, ENTRY_PROPERTIES, result);
  return result;
}

/**
 * Turns one text into the JSON the server stores.
 *
 * @param text - the text
 * @returns the JSON value
 */
function serializeText(text: TranslationText): Record<string, unknown> {
  const result: Record<string, unknown> = { text: text.text };
  if (text.basis !== undefined) {
    result["basis"] = text.basis;
  }
  if (text.draft === true) {
    result["draft"] = true;
  }
  if (text.approved !== undefined) {
    result["approved"] = text.approved;
  }
  if (text.dismissed !== undefined && text.dismissed.length > 0) {
    result["dismissed"] = [...text.dismissed];
  }
  if (text.returned !== undefined && text.returned !== "") {
    result["returned"] = text.returned;
  }
  copyUnknown(text, TEXT_PROPERTIES, result);
  return result;
}

/**
 * Copies the properties of an object that its owner does not know into a result, after the ones already in it.
 *
 * @param source - the object
 * @param known - the names the owner reads itself
 * @param result - the object to copy into
 * @param deep - whether to copy the values deeply, so the result shares nothing with the model
 */
function copyUnknown(
  source: Readonly<Record<string, unknown>>,
  known: ReadonlySet<string>,
  result: Record<string, unknown>,
  deep = true,
): void {
  for (const [name, value] of Object.entries(source)) {
    if (!known.has(name)) {
      defineProperty(result, name, deep ? copyJson(value) : value);
    }
  }
}

/**
 * Copies a JSON value deeply, so the result shares nothing with the model.
 *
 * @param value - the value
 * @returns the copy
 */
function copyJson(value: unknown): unknown {
  if (Array.isArray(value)) {
    return value.map(copyJson);
  }
  if (isRecord(value)) {
    const copy: Record<string, unknown> = {};
    for (const [name, each] of Object.entries(value)) {
      defineProperty(copy, name, copyJson(each));
    }
    return copy;
  }
  return value;
}

/**
 * Returns a copy of an object without one property.
 *
 * @typeParam T - the object's type
 * @param object - the object
 * @param name - the property to leave out
 * @returns the copy
 */
function withoutProperty<T extends object>(object: T, name: string): T {
  const copy: Record<string, unknown> = {};
  for (const [each, value] of Object.entries(object)) {
    if (each !== name) {
      defineProperty(copy, each, value);
    }
  }
  return copy as T;
}

/**
 * Sets an own property, even one named `__proto__`, which plain assignment would turn into a prototype change.
 *
 * @param object - the object
 * @param name - the property name
 * @param value - the value
 */
function defineProperty(object: Record<string, unknown>, name: string, value: unknown): void {
  Object.defineProperty(object, name, { value, enumerable: true, writable: true, configurable: true });
}

/**
 * Tells whether a value is a plain JSON object: not `null` and not an array.
 *
 * @param value - the value
 * @returns `true` if `value` is an object
 */
function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Makes the error for content that does not have the shape of a table.
 *
 * @param message - what is wrong
 * @returns the error
 */
function malformed(message: string): TableRuleError {
  return new TableRuleError("malformed", message);
}

/**
 * Returns the id of the document that speaks a string, read from the entry's stored `speakerRef`.
 *
 * @param entry - the string
 * @returns the document id, or `null` when the entry has no speaker document or the field is not one
 */
export function speakerRefOf(entry: TranslationEntry): string | null {
  const ref = entry["speakerRef"];
  if (typeof ref !== "object" || ref === null) {
    return null;
  }
  const speaker = (ref as Record<string, unknown>)["speaker"];
  if (typeof speaker !== "object" || speaker === null) {
    return null;
  }
  const document = (speaker as Record<string, unknown>)["document"];
  return typeof document === "string" ? document : null;
}

/**
 * The name of the entry property that names its speaker document.
 */
const SPEAKER_REF = "speakerRef";

/**
 * The module document an entry belongs to, as {@link ownerOf} reads it.
 */
export interface EntryOwner {
  /** The id of the document, such as a character. */
  readonly document: string;
  /** Which text of the document the entry holds, such as `name`; a word of the owning module. */
  readonly slot: string;
  /** The id of the owning module, such as `core.npc`. */
  readonly module: string;
  /** Whether the entry is set aside, for whatever reason: no game, list or count has it until it comes back. */
  readonly retired: boolean;
  /** Why the entry is set aside; empty while it is in use. */
  readonly aside: readonly AsideReason[];
}

/**
 * Why an entry of a module document is set aside.
 *
 * @remarks
 * - `slot-gone`: the document no longer has the text, such as a deleted line; it comes back with the line.
 * - `owner-trashed`: the document is in the trash; the entry comes back with it.
 * - `owner-removed`: the document is gone for good; the entry stays so that its words can still be read.
 */
export type AsideReason = "slot-gone" | "owner-trashed" | "owner-removed";

/**
 * The reasons the editor knows, in the order the server stores them.
 */
const ASIDE_REASONS: readonly AsideReason[] = ["slot-gone", "owner-trashed", "owner-removed"];

/**
 * Returns the module document an entry belongs to, read from the entry's stored `owner`.
 *
 * @remarks
 * A module keeps the player-facing texts of its documents in a table, such as a character's name; the entry is then
 * owned. Its key never changes, it is removed only together with its document, and only its module makes or retires
 * it, so the editor offers neither and the server refuses both. Its texts, note and speaker are written as in any
 * entry.
 *
 * @example
 * ```ts
 * const owner = ownerOf(entry); // { document: "019a…", slot: "name", module: "core.npc", retired: false, aside: [] }
 * ```
 *
 * @param entry - the entry
 * @returns the owner, or `null` when the entry is the table's own or its stored owner cannot be read
 */
export function ownerOf(entry: TranslationEntry): EntryOwner | null {
  const owner = entry["owner"];
  if (typeof owner !== "object" || owner === null) {
    return null;
  }
  const { document, slot, module, aside } = owner as Record<string, unknown>;
  if (typeof document !== "string" || typeof slot !== "string" || typeof module !== "string") {
    return null;
  }
  const stored: readonly unknown[] = Array.isArray(aside) ? aside : [];
  return { document, slot, module, retired: stored.length > 0, aside: ASIDE_REASONS.filter((reason) => stored.includes(reason)) };
}

/**
 * Returns the owner of an entry as a contributed block or cell sees it: the document, its text and its module.
 *
 * @param entry - the entry
 * @returns the owner, or `null` for a translator's own entry
 */
export function ownerView(entry: TranslationEntry): { readonly document: string; readonly slot: string; readonly module: string } | null {
  const owner = ownerOf(entry);
  return owner === null ? null : Object.freeze({ document: owner.document, slot: owner.slot, module: owner.module });
}

/**
 * Tells whether an entry belongs to a module document, so the editor neither renames its key nor removes it.
 *
 * @remarks
 * Any stored `owner` counts, even one {@link ownerOf} cannot read: the server judges such a row by its own rules,
 * and the editor leaves it alone rather than guess.
 *
 * @param entry - the entry
 * @returns `true` if the entry has an owner
 */
export function isOwned(entry: TranslationEntry): boolean {
  const owner = entry["owner"];
  return owner !== undefined && owner !== null;
}
