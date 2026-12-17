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
 * What a deletion takes along that the person did not mark, so that they are asked once before it goes.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { CHOICE } from "../edit/answers.ts";
import { stepOf, withInner } from "../edit/place.ts";

/**
 * What goes along with a deletion, as the question names it.
 *
 * @remarks
 * `kind` says what was marked: one choice, one "if", one memory, one other step with steps in it, or `many` for
 * several marked steps. `count` is the number of steps inside that go along, or for `many` every step that goes.
 */
export interface Loss {
  /** What was marked. */
  readonly kind: "choice" | "if" | "memory" | "other" | "many";
  /** How many steps go. */
  readonly count: number;
}

/** The kinds a single marked step is named by. */
const NAMED: Readonly<Record<string, Loss["kind"]>> = { [CHOICE]: "choice", "core.cutscene:if": "if", "core.cutscene:memory": "memory" };

/**
 * Tells what a deletion takes along besides the marked steps.
 *
 * @param steps - the steps of the scene
 * @param ids - the marked steps
 * @returns what goes along, or `null` when only what was marked goes and no question is needed
 */
export function lossOf(steps: readonly SceneStepJson[], ids: readonly string[]): Loss | null {
  const marked = [...new Set(ids)].filter((id) => stepOf(steps, id) !== undefined);
  const gone = withInner(steps, marked);
  const inside = gone.size - marked.length;
  if (inside <= 0) return null;
  if (marked.length > 1) return { kind: "many", count: gone.size };
  const type = stepOf(steps, marked[0] ?? "")?.step?.$payload ?? "";
  return { kind: NAMED[type] ?? "other", count: inside };
}
