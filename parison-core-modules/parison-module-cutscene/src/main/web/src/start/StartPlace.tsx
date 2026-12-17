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
 * The questions before and after the steps: where the scene plays, who is in it, what starts it, and what is different
 * once it is over.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import type { StartPlaceProps } from "../frame/places.ts";
import { Afterward } from "./Afterward.tsx";
import { CastQuestion } from "./CastQuestion.tsx";
import { MapQuestion } from "./MapQuestion.tsx";
import { TriggerQuestion } from "./TriggerQuestion.tsx";

/**
 * Shows the questions before or after the steps. An empty scene asks only where and who.
 *
 * @param props - the scene and which part
 * @returns the questions
 */
export function StartPlace(props: StartPlaceProps): ReactElement {
  if (props.part === "afterward") return <Afterward {...props} />;
  const first = props.scene.steps.length === 0;
  return (
    <div className="flex flex-col py-1">
      <MapQuestion {...props} first={first} />
      <CastQuestion {...props} first={first} />
      {first ? null : <TriggerQuestion {...props} />}
    </div>
  );
}
