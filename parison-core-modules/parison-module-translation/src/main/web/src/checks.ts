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
 * The checks of a translated text against its source text, computed exactly as the server computes them.
 *
 * @remarks
 * Checks are never stored. An error keeps a text from being confirmed, never from being saved; a warning can be
 * dismissed per text. Lengths count code points, so `"𠮷"` is one character. The checks, in the order findings are
 * reported:
 *
 * - `maxLength` (error): the text has more code points than the entry's maximum length. For a source text it is a
 *   warning.
 * - `placeholderMissing`, `placeholderExtra` (errors): the placeholders differ, counted with repetition.
 * - `tags` (error): the tags differ, counted with repetition, or the translation nests them wrongly while the source
 *   nests them correctly.
 * - `whitespace` (warning): the leading or trailing white space differs.
 * - `punctuation` (warning): the punctuation at the end differs; `.` and `。`, `!` and `！`, `?` and `？`, `…` and `...`
 *   count as equal, and so do the full-width forms of `. : ; ,` and the ideographic comma `、` with `,`.
 * - `doubleSpace` (warning): two spaces in a row where the source has none.
 * - `lineBreaks` (warning): a different number of line breaks; `\r\n`, `\r` and `\n` each count as one.
 *
 * When the source text is missing, only the length is checked.
 *
 * Placeholders and tags are found by scanning from the start; at each position the first of these that matches is
 * taken: `%%` (an escaped percent sign, no placeholder), `{{name}}`, `{name}` or `{0}`, printf `%s %d %f %i` with an
 * optional position and width such as `%1$s` or `%.2f`, and tags `<name>`, `</name>` and `<name/>`, with optional
 * attributes after a space or `=` such as `<color=#ff0000>`. Two of them are the same when they are written the same.
 *
 * @packageDocumentation
 */

/**
 * The id of a check, as {@link TranslationText.dismissed} stores it.
 */
export type CheckId =
  | "maxLength"
  | "placeholderMissing"
  | "placeholderExtra"
  | "tags"
  | "whitespace"
  | "punctuation"
  | "doubleSpace"
  | "lineBreaks";

/**
 * How serious a failed check is: an `error` keeps a text from being confirmed, a `warning` can be dismissed.
 */
export type Severity = "error" | "warning";

/**
 * One failed check of a text.
 */
export interface CheckFinding {
  /** The check. */
  readonly id: CheckId;
  /** How serious it is: the check's own severity, except for the length of a source text, which is a warning. */
  readonly severity: Severity;
}

/**
 * Every check with its severity for a translated text, in the order findings are reported.
 */
export const CHECKS: readonly CheckFinding[] = [
  { id: "maxLength", severity: "error" },
  { id: "placeholderMissing", severity: "error" },
  { id: "placeholderExtra", severity: "error" },
  { id: "tags", severity: "error" },
  { id: "whitespace", severity: "warning" },
  { id: "punctuation", severity: "warning" },
  { id: "doubleSpace", severity: "warning" },
  { id: "lineBreaks", severity: "warning" },
];

/**
 * A placeholder or a tag of a text, as {@link tokens} finds it.
 */
export interface Token {
  /** Whether it is a placeholder, such as `{name}` or `%s`, or a tag, such as `<b>`. */
  readonly kind: "placeholder" | "tag";
  /** The token as written. */
  readonly text: string;
  /** Where it starts in the text, in UTF-16 code units. */
  readonly start: number;
}

/** An escaped percent sign. */
const PERCENT = /%%/y;

/** A placeholder in double braces. */
const DOUBLE_BRACES = /\{\{[A-Za-z_][A-Za-z0-9_.]*\}\}/y;

/** A placeholder in single braces, named or numbered. */
const BRACES = /\{(?:[A-Za-z_][A-Za-z0-9_.]*|[0-9]+)\}/y;

/** A printf placeholder. */
const PRINTF = /%(?:[1-9][0-9]*\$)?[0-9]*(?:\.[0-9]+)?[sdfi]/y;

/** A tag: opening, closing or self-closing. */
const TAG = /<\/?[A-Za-z][A-Za-z0-9_-]*(?:[ =][^<>]*)?\/?>/y;

/** The name of a tag, after its `<` or `</`. */
const TAG_NAME = /[A-Za-z][A-Za-z0-9_-]*/y;

/** Ending punctuation in the form it is compared in, by character. */
const PUNCTUATION: ReadonlyMap<string, string> = new Map([
  [".", "."],
  ["。", "."],
  ["．", "."],
  ["!", "!"],
  ["！", "!"],
  ["?", "?"],
  ["？", "?"],
  ["…", "..."],
  [":", ":"],
  ["：", ":"],
  [";", ";"],
  ["；", ";"],
  [",", ","],
  ["，", ","],
  ["、", ","],
]);

/**
 * Tells whether a UTF-16 code unit is white space the way the server decides it: Java's `Character.isWhitespace`.
 *
 * @remarks
 * Unlike `String.prototype.trim`, it excludes the no-break spaces U+00A0, U+2007 and U+202F and U+FEFF. Every such
 * character is in the Basic Multilingual Plane, so code units suffice.
 *
 * @param code - the code unit
 * @returns `true` if it is white space
 */
export function isWhitespace(code: number): boolean {
  return (
    (code >= 0x09 && code <= 0x0d) ||
    (code >= 0x1c && code <= 0x20) ||
    code === 0x1680 ||
    (code >= 0x2000 && code <= 0x2006) ||
    (code >= 0x2008 && code <= 0x200a) ||
    code === 0x2028 ||
    code === 0x2029 ||
    code === 0x205f ||
    code === 0x3000
  );
}

/**
 * Tells whether a text is empty or only white space by {@link isWhitespace}.
 *
 * @param text - the text
 * @returns `true` if the text is blank
 */
export function isBlank(text: string): boolean {
  for (let index = 0; index < text.length; index++) {
    if (!isWhitespace(text.charCodeAt(index))) {
      return false;
    }
  }
  return true;
}

/**
 * Counts the code points of a text, the unit of maximum lengths; a lone surrogate counts as one.
 *
 * @param text - the text
 * @returns the number of code points
 */
export function codePointLength(text: string): number {
  let length = 0;
  for (let index = 0; index < text.length; index++) {
    const code = text.charCodeAt(index);
    if (code >= 0xd800 && code <= 0xdbff && index + 1 < text.length) {
      const next = text.charCodeAt(index + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        index++;
      }
    }
    length++;
  }
  return length;
}

/**
 * Finds the placeholders and tags of a text, in text order.
 *
 * @example
 * ```ts
 * tokens("Hi <b>{player}</b>, 100%%").map((token) => token.text); // ["<b>", "{player}", "</b>"]
 * ```
 *
 * @param text - the text
 * @returns the tokens; escaped percent signs are not among them
 */
export function tokens(text: string): readonly Token[] {
  const found: Token[] = [];
  let index = 0;
  while (index < text.length) {
    const character = text[index];
    const escape = character === "%" ? at(PERCENT, text, index) : null;
    if (escape !== null) {
      index += escape.length;
      continue;
    }
    let match: string | null = null;
    let kind: Token["kind"] = "placeholder";
    if (character === "{") {
      match = at(DOUBLE_BRACES, text, index) ?? at(BRACES, text, index);
    } else if (character === "%") {
      match = at(PRINTF, text, index);
    } else if (character === "<") {
      match = at(TAG, text, index);
      kind = "tag";
    }
    if (match === null) {
      index++;
    } else {
      found.push({ kind, text: match, start: index });
      index += match.length;
    }
  }
  return found;
}

/**
 * Lists the placeholders of a text, in text order, for the placeholder row and the insert keys of an editor.
 *
 * @param text - the text
 * @returns the placeholders as written, with repetition
 */
export function placeholders(text: string): readonly string[] {
  return tokens(text)
    .filter((token) => token.kind === "placeholder")
    .map((token) => token.text);
}

/**
 * Checks a translated text against its source text.
 *
 * @example
 * ```ts
 * checkTarget("Hello {player}!", "Hallo"); // [{ id: "placeholderMissing", ... }, { id: "punctuation", ... }]
 * ```
 *
 * @param source - the source text, `undefined` when the entry has none; a blank source counts as none
 * @param text - the translated text, not blank
 * @param maxLength - the entry's maximum length in code points, if it has one
 * @returns the failed checks in the order of {@link CHECKS}, empty when every check passes
 */
export function checkTarget(source: string | undefined, text: string, maxLength?: number): readonly CheckFinding[] {
  const findings: CheckFinding[] = [];
  if (maxLength !== undefined && codePointLength(text) > maxLength) {
    findings.push({ id: "maxLength", severity: "error" });
  }
  if (source === undefined || isBlank(source)) {
    return findings;
  }
  const sourceTokens = tokens(source);
  const textTokens = tokens(text);
  const sourcePlaceholders = ofKind(sourceTokens, "placeholder");
  const textPlaceholders = ofKind(textTokens, "placeholder");
  if (!containsAll(textPlaceholders, sourcePlaceholders)) {
    findings.push({ id: "placeholderMissing", severity: "error" });
  }
  if (!containsAll(sourcePlaceholders, textPlaceholders)) {
    findings.push({ id: "placeholderExtra", severity: "error" });
  }
  const sourceTags = ofKind(sourceTokens, "tag");
  const textTags = ofKind(textTokens, "tag");
  if (!sameMultiset(sourceTags, textTags) || (balanced(sourceTags) && !balanced(textTags))) {
    findings.push({ id: "tags", severity: "error" });
  }
  if (leadingWhitespace(source) !== leadingWhitespace(text) || trailingWhitespace(source) !== trailingWhitespace(text)) {
    findings.push({ id: "whitespace", severity: "warning" });
  }
  if (endingPunctuation(source) !== endingPunctuation(text)) {
    findings.push({ id: "punctuation", severity: "warning" });
  }
  if (text.includes("  ") && !source.includes("  ")) {
    findings.push({ id: "doubleSpace", severity: "warning" });
  }
  if (lineBreaks(source) !== lineBreaks(text)) {
    findings.push({ id: "lineBreaks", severity: "warning" });
  }
  return findings;
}

/**
 * Checks a source text: only its length, as a warning.
 *
 * @param text - the source text, not blank
 * @param maxLength - the entry's maximum length in code points, if it has one
 * @returns `maxLength` as a warning if the text is too long, otherwise empty
 */
export function checkSource(text: string, maxLength?: number): readonly CheckFinding[] {
  return maxLength !== undefined && codePointLength(text) > maxLength ? [{ id: "maxLength", severity: "warning" }] : [];
}

/**
 * Repairs a text for a check that has a mechanical repair: `whitespace` takes the source's leading and trailing white
 * space, `doubleSpace` turns every run of spaces inside the text into one.
 *
 * @example
 * ```ts
 * fixText("whitespace", "Name: ", " Name:");   // "Name: "
 * fixText("doubleSpace", "a b", "a  b   c");    // "a b c"
 * ```
 *
 * @param id - the check
 * @param source - the source text
 * @param text - the translated text
 * @returns the repaired text, or `null` if the check has no mechanical repair
 */
export function fixText(id: CheckId, source: string, text: string): string | null {
  if (id === "whitespace") {
    const core = text.slice(leadingWhitespace(text).length, text.length - trailingWhitespace(text).length);
    return leadingWhitespace(source) + core + trailingWhitespace(source);
  }
  if (id === "doubleSpace") {
    const leading = leadingWhitespace(text);
    const trailing = trailingWhitespace(text);
    const core = text.slice(leading.length, text.length - trailing.length).replace(/ {2,}/g, " ");
    return leading + core + trailing;
  }
  return null;
}

/**
 * Matches a sticky pattern at a position.
 *
 * @param pattern - the pattern, with the `y` flag
 * @param text - the text
 * @param index - the position
 * @returns the match starting exactly at `index`, or `null`
 */
function at(pattern: RegExp, text: string, index: number): string | null {
  pattern.lastIndex = index;
  const match = pattern.exec(text);
  return match === null ? null : match[0];
}

/**
 * Returns the texts of the tokens of one kind.
 *
 * @param found - the tokens
 * @param kind - the kind
 * @returns their texts in order
 */
function ofKind(found: readonly Token[], kind: Token["kind"]): string[] {
  return found.filter((token) => token.kind === kind).map((token) => token.text);
}

/**
 * Tells whether one list holds every element of another as often as the other does.
 *
 * @param container - the list that must hold the elements
 * @param required - the elements, with repetition
 * @returns `true` if every element of `required` is in `container` at least as often
 */
function containsAll(container: readonly string[], required: readonly string[]): boolean {
  const remaining = [...container];
  for (const token of required) {
    const index = remaining.indexOf(token);
    if (index < 0) {
      return false;
    }
    remaining.splice(index, 1);
  }
  return true;
}

/**
 * Tells whether two lists hold the same elements with repetition, in any order.
 *
 * @param first - one list
 * @param second - the other
 * @returns `true` if they are equal as multisets
 */
function sameMultiset(first: readonly string[], second: readonly string[]): boolean {
  return first.length === second.length && containsAll(first, second);
}

/**
 * Tells whether tags nest correctly: every opening tag is closed by a closing tag of the same name, innermost first.
 *
 * @param tags - the tags in text order
 * @returns `true` if they nest correctly
 */
function balanced(tags: readonly string[]): boolean {
  const open: string[] = [];
  for (const tag of tags) {
    if (tag.endsWith("/>")) {
      continue;
    }
    const closing = tag.startsWith("</");
    const name = at(TAG_NAME, tag, closing ? 2 : 1) ?? "";
    if (!closing) {
      open.push(name);
    } else if (open.pop() !== name) {
      return false;
    }
  }
  return open.length === 0;
}

/**
 * Returns the white space a text starts with.
 *
 * @param text - the text
 * @returns the leading white space, possibly empty
 */
function leadingWhitespace(text: string): string {
  let end = 0;
  while (end < text.length && isWhitespace(text.charCodeAt(end))) {
    end++;
  }
  return text.slice(0, end);
}

/**
 * Returns the white space a text ends with.
 *
 * @param text - the text
 * @returns the trailing white space, possibly empty
 */
function trailingWhitespace(text: string): string {
  let start = text.length;
  while (start > 0 && isWhitespace(text.charCodeAt(start - 1))) {
    start--;
  }
  return text.slice(start);
}

/**
 * Returns the punctuation a text ends with, before its trailing white space, with equivalent marks written alike.
 *
 * @param text - the text
 * @returns the normalized ending punctuation, possibly empty
 */
function endingPunctuation(text: string): string {
  const trimmed = text.slice(0, text.length - trailingWhitespace(text).length);
  let ending = "";
  for (let index = trimmed.length - 1; index >= 0; index--) {
    const normalized = PUNCTUATION.get(trimmed.charAt(index));
    if (normalized === undefined) {
      break;
    }
    ending = normalized + ending;
  }
  return ending;
}

/**
 * Counts the line breaks of a text.
 *
 * @param text - the text
 * @returns the number of `\r\n`, lone `\r` and lone `\n`
 */
function lineBreaks(text: string): number {
  let count = 0;
  for (let index = 0; index < text.length; index++) {
    const character = text.charCodeAt(index);
    if (character === 0x0a) {
      count++;
    } else if (character === 0x0d) {
      count++;
      if (text.charCodeAt(index + 1) === 0x0a) {
        index++;
      }
    }
  }
  return count;
}
