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
 * Reads the problems Glazz2D's dialog box check reports on a text: which language, which text and by how much it
 * does not fit. The check writes English sentences of a fixed shape; a message of any other shape is not read, so
 * nothing is ever guessed. Shown in the character editor and next to a translation.
 *
 * @packageDocumentation
 */

/** The problem code of a text too long for the dialog box. */
export const OVERFLOW = "glazz2d-text-overflow";

/** The problem code of a text with a character the font cannot draw. */
export const GLYPH_MISSING = "glazz2d-glyph-missing";

/** The part of a problem this module reads. */
export interface ProblemLike {
  /** The problem's code. */
  readonly code: string;
  /** The check's English sentence. */
  readonly message: string;
  /** Where in the document the problem sits, such as `values.name`. */
  readonly path: string;
}

/** A dialog box problem, read. */
export type FitProblem =
  | {
      /** A text needs more lines than the box holds. */
      readonly kind: "overflow";
      /** The language, as a BCP 47 tag. */
      readonly language: string;
      /** The text's name, such as `name`, or `null` when the path names none. */
      readonly text: string | null;
      /** The lines the text needs. */
      readonly needed: number;
      /** The lines the box holds. */
      readonly holds: number;
    }
  | {
      /** The font has no glyph for some characters. */
      readonly kind: "glyph";
      /** The language, as a BCP 47 tag. */
      readonly language: string;
      /** The text's name, or `null` when the path names none. */
      readonly text: string | null;
      /** The characters without a glyph, as the check lists them. */
      readonly glyphs: string;
    };

/** The language prefix of a message: a BCP 47 tag, a colon and a space. */
const LANGUAGE = /^([A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*): /;

/** The rest of an overflow message. */
const OVERFLOW_REST = / needs (\d+) lines?, the box holds (\d+)$/;

/** The rest of a missing glyph message. */
const GLYPH_REST = /^the font has no glyph for (.+) in .+$/;

/** A path that names a text: `values.<text>` or `/values/<text>`. */
const TEXT_PATH = /^\/?values[./]([A-Za-z0-9_-]+)$/;

/**
 * Names the text a problem's path points at.
 *
 * @param path - the problem's path
 * @returns the text's name, or `null` when the path names none
 */
export function textOfPath(path: string): string | null {
  return TEXT_PATH.exec(path)?.[1] ?? null;
}

/**
 * Reads a problem of the dialog box check.
 *
 * @param problem - the problem
 * @returns the problem, read, or `null` for another code or a message of another shape
 */
export function readFitProblem(problem: ProblemLike): FitProblem | null {
  if (problem.code !== OVERFLOW && problem.code !== GLYPH_MISSING) {
    return null;
  }
  const head = LANGUAGE.exec(problem.message);
  if (head === null) {
    return null;
  }
  const language = head[1] as string;
  const rest = problem.message.slice(head[0].length);
  const text = textOfPath(problem.path);
  if (problem.code === OVERFLOW) {
    const numbers = OVERFLOW_REST.exec(rest);
    return numbers === null ? null : { kind: "overflow", language, text, needed: Number(numbers[1]), holds: Number(numbers[2]) };
  }
  const glyphs = GLYPH_REST.exec(rest);
  return glyphs === null ? null : { kind: "glyph", language, text, glyphs: glyphs[1] as string };
}

/**
 * Picks the dialog box problems of one text, the given language first and the rest in the check's order.
 *
 * @param problems - the document's problems
 * @param text - the text's name
 * @param language - the language to put first, as a BCP 47 tag
 * @returns the text's problems, read
 */
export function fitProblemsFor(problems: readonly ProblemLike[], text: string, language: string): FitProblem[] {
  const found = problems.map(readFitProblem).filter((problem): problem is FitProblem => problem !== null && problem.text === text);
  return [...found.filter((problem) => problem.language === language), ...found.filter((problem) => problem.language !== language)];
}

/**
 * Names a language in the person's language, such as "German" for `de`.
 *
 * @param tag - the language, as a BCP 47 tag
 * @param uiLanguage - the person's language
 * @returns the name, or the tag when it has none
 */
export function languageName(tag: string, uiLanguage: string): string {
  try {
    return new Intl.DisplayNames([uiLanguage], { type: "language" }).of(tag) ?? tag;
  } catch {
    return tag;
  }
}
