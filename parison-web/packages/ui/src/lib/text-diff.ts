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
 * A readable difference between two texts: by words for languages that put spaces between words, by grapheme for
 * Japanese, Chinese and Korean.
 *
 * @remarks
 * The texts are cut into pieces with `Intl.Segmenter` (words with the spaces and punctuation between them, or
 * graphemes, so that an emoji or a character with combining marks stays whole), and the longest common run of pieces
 * is kept; the rest is removed or added. The common start and end are taken off before the comparison, so the usual
 * edit of a few words in a line costs almost nothing; texts whose middle parts are both longer than
 * {@link DIFF_PIECE_LIMIT} pieces are shown as one replacement instead of being compared piece by piece.
 *
 * @packageDocumentation
 */

/** What happened to a part of the text. */
export type TextDiffKind = "same" | "removed" | "added";

/**
 * One run of the difference.
 */
export interface TextDiffPart {
  /** What happened to the run. */
  readonly kind: TextDiffKind;
  /** The run's text. */
  readonly text: string;
}

/** The most pieces of each side's changed middle that are compared piece by piece. */
export const DIFF_PIECE_LIMIT = 2000;

/** Languages written without spaces between words, compared by grapheme. */
const BY_GRAPHEME = new Set(["ja", "zh", "ko", "th", "lo", "km", "my"]);

/**
 * Tells whether a language is compared by grapheme rather than by word.
 *
 * @example
 * ```ts
 * diffsByGrapheme("ja-JP"); // true
 * diffsByGrapheme("de");    // false
 * ```
 *
 * @param language - a BCP 47 language tag
 * @returns `true` for Japanese, Chinese, Korean and the other languages without spaces between words
 */
export function diffsByGrapheme(language: string): boolean {
  return BY_GRAPHEME.has(language.toLowerCase().split("-")[0] ?? "");
}

/**
 * Cuts a text into the pieces the difference compares.
 *
 * @param text - the text
 * @param language - its language
 * @returns the pieces, which joined give the text back
 */
export function diffPieces(text: string, language: string): readonly string[] {
  if (text === "") {
    return [];
  }
  const granularity = diffsByGrapheme(language) ? "grapheme" : "word";
  if (typeof Intl.Segmenter === "function") {
    try {
      return Array.from(new Intl.Segmenter(language, { granularity }).segment(text), (part) => part.segment);
    } catch {
      // An unknown language tag: fall through to the plain cut.
    }
  }
  return granularity === "grapheme" ? Array.from(text) : (text.match(/\s+|[\p{L}\p{N}\p{M}'’_-]+|[^\s\p{L}\p{N}\p{M}]/gu) ?? [text]);
}

/**
 * Appends a run, joining it with the previous one when both are of the same kind.
 *
 * @param parts - the runs so far
 * @param kind - the new run's kind
 * @param text - its text
 */
function push(parts: TextDiffPart[], kind: TextDiffKind, text: string): void {
  if (text === "") {
    return;
  }
  const last = parts.at(-1);
  if (last !== undefined && last.kind === kind) {
    parts[parts.length - 1] = { kind, text: last.text + text };
  } else {
    parts.push({ kind, text });
  }
}

/**
 * Compares two texts.
 *
 * @example
 * ```ts
 * diffText("Fire", "Fire!", "en");
 * // [{ kind: "same", text: "Fire" }, { kind: "added", text: "!" }]
 * diffText("火を灯せ！", "灯火を上げろ！", "ja");
 * // removed and added runs of single characters around the kept "火を" and "！"
 * ```
 *
 * @param before - the earlier text
 * @param after - the later text
 * @param language - the texts' language, which decides between words and graphemes
 * @returns the runs in reading order; within a change the removed run comes before the added one
 */
export function diffText(before: string, after: string, language: string): readonly TextDiffPart[] {
  const left = diffPieces(before, language);
  const right = diffPieces(after, language);
  let start = 0;
  while (start < left.length && start < right.length && left[start] === right[start]) {
    start++;
  }
  let endLeft = left.length;
  let endRight = right.length;
  while (endLeft > start && endRight > start && left[endLeft - 1] === right[endRight - 1]) {
    endLeft--;
    endRight--;
  }
  const parts: TextDiffPart[] = [];
  push(parts, "same", left.slice(0, start).join(""));
  const middleLeft = left.slice(start, endLeft);
  const middleRight = right.slice(start, endRight);
  if (middleLeft.length > DIFF_PIECE_LIMIT && middleRight.length > DIFF_PIECE_LIMIT) {
    push(parts, "removed", middleLeft.join(""));
    push(parts, "added", middleRight.join(""));
  } else {
    // The longest common subsequence of the middles, by dynamic programming from the end.
    const rows = middleLeft.length;
    const columns = middleRight.length;
    const lengths = new Uint32Array((rows + 1) * (columns + 1));
    const at = (row: number, column: number): number => lengths[row * (columns + 1) + column] as number;
    for (let row = rows - 1; row >= 0; row--) {
      for (let column = columns - 1; column >= 0; column--) {
        lengths[row * (columns + 1) + column] =
          middleLeft[row] === middleRight[column] ? at(row + 1, column + 1) + 1 : Math.max(at(row + 1, column), at(row, column + 1));
      }
    }
    let row = 0;
    let column = 0;
    let removed = "";
    let added = "";
    const flush = (): void => {
      push(parts, "removed", removed);
      push(parts, "added", added);
      removed = "";
      added = "";
    };
    while (row < rows || column < columns) {
      if (row < rows && column < columns && middleLeft[row] === middleRight[column]) {
        flush();
        push(parts, "same", middleLeft[row] as string);
        row++;
        column++;
      } else if (column < columns && (row === rows || at(row, column + 1) >= at(row + 1, column))) {
        added += middleRight[column] as string;
        column++;
      } else {
        removed += middleLeft[row] as string;
        row++;
      }
    }
    flush();
  }
  push(parts, "same", left.slice(endLeft).join(""));
  return parts;
}

/**
 * Tells whether a difference is too broken up to read well, so that the whole texts serve better.
 *
 * @param parts - the difference
 * @returns `true` when most of the text changed and it changed in more than two places
 */
export function isDenseDiff(parts: readonly TextDiffPart[]): boolean {
  let same = 0;
  let changed = 0;
  let runs = 0;
  for (const part of parts) {
    if (part.kind === "same") {
      same += part.text.length;
    } else {
      changed += part.text.length;
      runs++;
    }
  }
  return runs > 4 && changed > same;
}
