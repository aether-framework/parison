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
 * Finishes the changes of characters the person made somewhere else than in their editor, wherever the person is.
 *
 * @packageDocumentation
 */

import { usePlaceContext } from "@parison/module-sdk";
import type { ReactElement } from "react";

import { AppTieWriters } from "../editor/relations/TieWriters.tsx";
import { StopMoveWriters } from "../map/StopMoveWriters.tsx";

/**
 * Writes the relations and the moved stops that wait for another character's document.
 *
 * @returns the writers, which show nothing
 */
export function PendingChanges(): ReactElement {
  const project = usePlaceContext().project.id;
  return (
    <>
      <AppTieWriters project={project} />
      <StopMoveWriters project={project} />
    </>
  );
}
