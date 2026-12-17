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
 * The hooks the world's components share: the project's world settings and the shared clock's moment.
 *
 * @packageDocumentation
 */

import { useModuleDocuments, useService } from "@parison/module-sdk";
import { useMemo, useSyncExternalStore } from "react";

import type { WorldClock, WorldMoment, WorldSettingsJson } from "./api.ts";
import { EMPTY_SETTINGS } from "./model/time.ts";
import { readSettings, WORLD } from "./model/world.ts";

/** The project's world as the components read it. */
export interface WorldView {
  /** Whether the world document has been read; until then the settings are the empty ones. */
  readonly ready: boolean;
  /** The id of the world document, or `null` when the project has none yet. */
  readonly documentId: string | null;
  /** The settings; the empty ones without a world document or while its content cannot be read. */
  readonly settings: WorldSettingsJson;
}

/**
 * Reads the project's world document: the first one, as the server keeps one per project.
 *
 * @returns the world
 */
export function useWorld(): WorldView {
  const documents = useModuleDocuments(WORLD);
  return useMemo(() => {
    const first = documents.documents[0];
    const settings = first === undefined ? null : readSettings(first.content);
    return { ready: documents.status === "ready", documentId: first?.id ?? null, settings: settings ?? EMPTY_SETTINGS };
  }, [documents]);
}

/**
 * Listens to nothing, for the moment no clock is there.
 *
 * @returns a function that stops listening
 */
const NO_LISTENING = (): (() => void) => () => undefined;

/**
 * Follows the project's shared clock.
 *
 * @returns the clock and its moment, or `null` for both when the clock is not there
 */
export function useClock(): { readonly clock: WorldClock | null; readonly moment: WorldMoment | null } {
  const clock = useService("core.world/clock@1", "^1.0");
  const moment = useSyncExternalStore(
    clock === null ? NO_LISTENING : clock.subscribe,
    () => (clock === null ? null : clock.moment()),
  );
  return { clock, moment };
}
