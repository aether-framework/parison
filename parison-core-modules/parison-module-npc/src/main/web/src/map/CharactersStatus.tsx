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
 * The characters' item in the map's status bar: how many characters stand on the open map at the clock's minute,
 * and, out of sight, what takes the stops the person moved on the map on their way to the characters' documents.
 *
 * @remarks
 * The item stays mounted while the map is open, so it takes the moves from the map's tools; the module's background
 * work writes them, or the item itself where there is none, see `StopMoveWriters`.
 *
 * @packageDocumentation
 */

import type { MapStatusProps } from "@parison-api/core.map";
import { useEditorContext } from "@parison/module-sdk";
import type { ReactElement } from "react";

import { TieWriters } from "../editor/relations/TieWriters.tsx";

import { mapMessages } from "./messages.ts";
import { figuresOn } from "./model/whereabouts.ts";
import { StopMoveInbox } from "./StopMoveWriters.tsx";
import { useCharacterDay } from "./useCharacterDay.ts";

/**
 * Shows how many characters stand on the map now, and queues the stop moves.
 *
 * @param props - the map and the cell under the cursor
 * @returns the item
 */
export function CharactersStatus(props: MapStatusProps): ReactElement | null {
  const day = useCharacterDay();
  const project = useEditorContext().project.id;
  const t = mapMessages.useT();
  const count = figuresOn(day.days, props.map.id, day.minute).length;
  return (
    <>
      <StopMoveInbox project={project} />
      <TieWriters tell="toast" />
      {count === 0 ? null : <span>{t("status.count", { count })}</span>}
    </>
  );
}
