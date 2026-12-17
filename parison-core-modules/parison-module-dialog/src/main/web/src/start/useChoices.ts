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
 * Holds who a person chose to talk, for as long as the conversation did not begin.
 *
 * @packageDocumentation
 */

import { useDraft, useLeftDraft } from "@parison/module-sdk";
import { useState } from "react";

import { isNobody, readChoices, writeChoices } from "./choices.ts";
import type { Choices } from "./choices.ts";

/** The place the choices of a conversation that did not begin wait at. */
const START = "start";

/** Who was chosen so far, and what changes it. */
export interface HeldChoices {
  /** Who was chosen so far. */
  readonly choices: Choices;
  /** Changes it. */
  readonly choose: (change: (before: Choices) => Choices) => void;
}

/**
 * Returns who the person chose. It belongs above the editor and what stands there for those who only read, so that a
 * role that changes meanwhile takes nothing away; it also waits with the document when the view is closed.
 *
 * @returns the choices and what changes them
 */
export function useChoices(): HeldChoices {
  const left = useLeftDraft(START);
  const [choices, choose] = useState(() => readChoices(left));
  useDraft(START, isNobody(choices) ? null : { text: writeChoices(choices), flush: () => false });
  return { choices, choose };
}
