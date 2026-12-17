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
 * The problems the look section shows next to the look: what the checks found at a character's look and portraits,
 * such as a rig the game cannot use.
 *
 * @packageDocumentation
 */

/** A problem as the checks list it, reduced to what the look section reads. */
export interface LookProblemSource {
  /** The document the problem is in. */
  readonly documentId: string;
  /** The part of the document, or `null` for the document itself. */
  readonly part: string | null;
  /** Where in the document, as a path such as `/values/appearance/look`. */
  readonly path: string;
  /** How bad it is. */
  readonly severity: "error" | "warning" | "info";
  /** The words. */
  readonly message: string;
}

/** A problem as the look section shows it: in words, with how bad it is. */
export interface LookProblem {
  /** `problem` blocks what the look is for; `notice` is worth a look. */
  readonly severity: "problem" | "notice";
  /** The words. */
  readonly text: string;
}

/** The places in a character the look section edits. */
const PLACES: readonly string[] = ["/values/appearance", "/values/portraits"];

/**
 * Picks the problems of one character at its look and portraits, errors as problems and warnings as notices, in the
 * listing's order; hints are left to the problems list.
 *
 * @param problems - the problems the checks listed
 * @param documentId - the character's id
 * @returns the problems to show at the look
 */
export function lookProblems(problems: readonly LookProblemSource[], documentId: string): readonly LookProblem[] {
  return problems
    .filter((each) => each.documentId === documentId && each.part === null && each.severity !== "info")
    .filter((each) => PLACES.some((place) => each.path === place || each.path.startsWith(`${place}/`)))
    .map((each) => ({ severity: each.severity === "error" ? "problem" : "notice", text: each.message }));
}
