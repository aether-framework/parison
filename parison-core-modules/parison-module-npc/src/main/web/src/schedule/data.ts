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
 * What the schedule editor reads besides the edited schedule: the project's characters and archetypes with their
 * effective schedules, the activities of the cast, and the moment of the shared clock.
 *
 * @packageDocumentation
 */

import type { WorldMoment } from "@parison-api/core.world";
import { documentType, useModuleDocuments, useService } from "@parison/module-sdk";
import { useMemo, useSyncExternalStore } from "react";

import { resolve } from "../editor/inherit/model/inheritance.ts";
import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";

import { asSchedule } from "./model/targets.ts";
import type { PlanOwner } from "./model/targets.ts";

/** The character documents of the Characters module. */
export const CHARACTER_DOCUMENT = documentType<CharacterJson>("core.npc", "character");

/** The archetype documents of the Characters module. */
export const ARCHETYPE_DOCUMENT = documentType<CharacterJson>("core.npc", "archetype");

/** The part of the cast document the editor reads: the activities a stop may name. */
export interface CastActivitiesJson {
  /** The project's activities, in their order. */
  readonly activities?: readonly { readonly id: string; readonly key: string; readonly name: string }[];
}

/** The cast document of the Characters module, once per project. */
export const ACTIVITY_CAST_DOCUMENT = documentType<CastActivitiesJson>("core.npc", "cast");

/** The activities of the cast, with the cast's id the stored references name. */
export interface Activities {
  /** The cast document's id, or `null` while there is no cast. */
  readonly cast: string | null;
  /** The activities, in the cast's order. */
  readonly list: readonly { readonly id: string; readonly name: string }[];
}

/**
 * Reads the project's characters and archetypes with their schedules after inheritance.
 *
 * @returns the owners, characters first, each kind in the project's order
 */
export function usePlanOwners(): readonly PlanOwner[] {
  const characters = useModuleDocuments(CHARACTER_DOCUMENT);
  const archetypes = useModuleDocuments(ARCHETYPE_DOCUMENT);
  return useMemo(() => {
    const byId = new Map(archetypes.documents.map((document) => [document.id, document.content]));
    const find = (id: string): CharacterJson | undefined => byId.get(id);
    return [...characters.documents, ...archetypes.documents].map((document) => ({
      id: document.id,
      name: document.name,
      schedule: asSchedule(resolve(document.id, document.content, find).values.schedule),
    }));
  }, [characters, archetypes]);
}

/**
 * Reads the cast's activities.
 *
 * @returns the activities; empty while there is no cast
 */
export function useActivities(): Activities {
  const documents = useModuleDocuments(ACTIVITY_CAST_DOCUMENT);
  return useMemo(() => {
    const cast = documents.documents[0];
    return { cast: cast?.id ?? null, list: cast?.content.activities ?? [] };
  }, [documents]);
}

/**
 * Subscribes nobody; the stand-in while the clock is not there.
 *
 * @returns a function that does nothing
 */
function NO_LISTENING(): () => void {
  return () => undefined;
}

/**
 * Follows the moment of the project's shared clock.
 *
 * @returns the moment, or `null` while the world module is not on
 */
export function useWorldMoment(): WorldMoment | null {
  const clock = useService("core.world/clock@1", "^1.0");
  return useSyncExternalStore(clock === null ? NO_LISTENING : clock.subscribe, () => (clock === null ? null : clock.moment()));
}
