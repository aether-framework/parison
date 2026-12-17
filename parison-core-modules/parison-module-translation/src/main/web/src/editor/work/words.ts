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
 * The Work view's words for its lists and states, and the class every text block that people read carries.
 *
 * @remarks
 * The kit draws states with generic words; the Translation module names its own ("To translate", "Needs review"),
 * so they come from the module's messages.
 *
 * @packageDocumentation
 */

import type { WorkState } from "@parison/ui";

import type { messages } from "../../messages.ts";
import type { ListId } from "./queues.ts";

/** The module's translate function. */
type T = ReturnType<typeof messages.useT>;

/**
 * The classes of a text people read in full, the source or a translation: the reading size, and the line breaking
 * of its language (strict breaking and phrases for Japanese, hyphenation for German), set by its `lang` attribute.
 */
export const READING =
  "text-reading [overflow-wrap:break-word] [&:lang(ja)]:[line-break:strict] [&:lang(ja)]:[word-break:auto-phrase] [&:lang(de)]:hyphens-auto";

/** The message key of every list's name. */
const NAMES = {
  "to-translate": "work.queue.toTranslate",
  outdated: "work.queue.outdated",
  "needs-review": "work.queue.needsReview",
  problems: "work.queue.problems",
  "to-write": "work.queue.toWrite",
  "made-outdated": "work.queue.madeOutdated",
  "without-note": "work.queue.withoutNote",
  "source-problems": "work.queue.sourceProblems",
  done: "work.queue.done",
  all: "work.queue.all",
} as const satisfies Record<ListId, string>;

/** The message key of every state's word. */
const STATES = {
  missing: "work.state.missing",
  draft: "work.state.draft",
  review: "work.state.review",
  outdated: "work.state.outdated",
  problem: "work.state.problem",
  done: "work.state.done",
  approved: "work.state.approved",
} as const satisfies Record<WorkState, string>;

/**
 * Names a list in the interface language.
 *
 * @param t - the module's translate function
 * @param list - the list
 * @returns the name, such as "To translate"
 */
export function queueName(t: T, list: ListId): string {
  return t(NAMES[list]);
}

/**
 * Names the state of a text in the interface language.
 *
 * @param t - the module's translate function
 * @param state - the state
 * @returns the word, such as "Draft"
 */
export function stateLook(t: T, state: WorkState): string {
  return t(STATES[state]);
}
