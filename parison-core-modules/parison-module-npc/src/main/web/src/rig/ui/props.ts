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
 * What every section of the rig editor is given.
 *
 * @packageDocumentation
 */

import type { DocumentHandle } from "@parison/module-sdk";

import type { RigJson } from "../../appearance/compose/compose.ts";
import type { RigPlace } from "../model/problems.ts";
import type { RigChange } from "../useRigChange.ts";

import type { ShownProblem } from "./fields.tsx";

/** The properties of a section of the rig editor. */
export interface RigSectionProps {
  /** The rig's document id. */
  readonly rigId: string;
  /** The rig's document, whose entries a section keeps while someone types in them. */
  readonly handle: DocumentHandle<RigJson>;
  /** The rig as it is now. */
  readonly rig: RigJson;
  /** Changes the rig through the guard. */
  readonly change: RigChange;
  /** Whether the person may only look. */
  readonly readOnly: boolean;
  /**
   * Returns the problems to show at a place, from the editor's own check and the server's.
   *
   * @param place - the place
   * @returns the problems there
   */
  readonly problemsAt: (place: RigPlace) => readonly ShownProblem[];
}
