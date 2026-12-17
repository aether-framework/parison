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
 * The shapes of the problems module checks report about documents and projects, and the fixes they offer.
 *
 * @packageDocumentation
 */

/**
 * How serious a problem is: an error makes the content wrong, a warning likely wrong, an info worth a look.
 *
 * @category Problems
 */
export type ProblemSeverity = "error" | "warning" | "info";

/**
 * The form of a problem code: lower case letters and digits, words joined by single hyphens, at most 48 characters.
 *
 * @category Problems
 */
export const PROBLEM_CODE_PATTERN: RegExp = /^(?=.{1,48}$)[a-z](-?[a-z0-9])*$/;

/**
 * The longest message of a problem, in characters.
 *
 * @category Problems
 */
export const MAX_PROBLEM_MESSAGE_LENGTH = 500;

/**
 * The most fixes one problem offers.
 *
 * @category Problems
 */
export const MAX_PROBLEM_FIXES = 4;

/**
 * Where a problem is: a document and a place inside its content.
 *
 * @category Problems
 */
export interface ProblemPlace {
  /** The id of the document. */
  readonly document: string;
  /** The path inside the document's content, such as `/entries/{019a}/text`; `/` for the document as a whole. */
  readonly path: string;
}

/**
 * A change that removes a problem, offered next to it: an action of the reporting module with its input.
 *
 * @category Problems
 */
export interface ProblemFix {
  /** What the fix does, already translated, at most 64 characters. */
  readonly title: string;
  /** The id of the action that applies the fix. */
  readonly action: string;
  /** The version of the action's input. */
  readonly version: number;
  /** The action's input. */
  readonly input: unknown;
}

/**
 * One problem a check found.
 *
 * @category Problems
 */
export interface Problem {
  /** The problem's code within its module, matching {@link PROBLEM_CODE_PATTERN}. */
  readonly code: string;
  /** How serious the problem is. */
  readonly severity: ProblemSeverity;
  /** What is wrong, for people, already translated. */
  readonly message: string;
  /** Where the problem is. */
  readonly place: ProblemPlace;
  /** The fixes on offer, at most {@link MAX_PROBLEM_FIXES}; empty if none. */
  readonly fixes: readonly ProblemFix[];
}
