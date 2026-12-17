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
 * What the fields of a step know about the scene around them.
 *
 * @packageDocumentation
 */

import { createContext, useContext } from "react";

import type { SceneStepJson, StepKindJson } from "../../api.ts";
import type { SceneEdit } from "../../edit/edit.ts";
import type { SceneContent } from "../../scene/document.ts";
import type { SpeakerName } from "../../scene/useSpeakers.ts";

/** The scene around a field. */
export interface FormScene {
  /** The scene. */
  readonly scene: SceneContent;
  /** The step the form is about. */
  readonly step: SceneStepJson;
  /** The kinds of steps by type. */
  readonly kinds: ReadonlyMap<string, StepKindJson>;
  /** Names somebody in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /**
   * Puts changes before the next change of the form, as one thing to undo: somebody new joins the cast and is the one
   * who walks.
   */
  readonly first: (edits: readonly SceneEdit[]) => void;
}

/** The scene around the fields below. */
export const FormContext = createContext<FormScene | null>(null);

/**
 * Returns the scene around a field.
 *
 * @returns the scene
 * @throws Error outside of a form
 */
export function useFormScene(): FormScene {
  const form = useContext(FormContext);
  if (form === null) throw new Error("A field of a step stands in the form of the step.");
  return form;
}
