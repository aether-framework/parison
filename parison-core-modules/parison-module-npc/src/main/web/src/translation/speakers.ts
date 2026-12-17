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
 * The characters as speakers for Translation's speaker field.
 *
 * @packageDocumentation
 */

import type { SpeakerChoice, SpeakerFieldImplementation } from "@parison-api/core.translation";
import { useMemo } from "react";

import { useRoster } from "./roster.ts";

/**
 * Returns the project's named characters as speakers, with their role to tell two of a name apart.
 *
 * @returns the speakers, the same array while the characters do not change
 */
function useSpeakers(): readonly SpeakerChoice[] {
  const roster = useRoster();
  return useMemo(
    () =>
      roster.list
        .filter((character) => character.name !== "")
        .map((character): SpeakerChoice => (character.role === null ? { id: character.id, name: character.name } : { id: character.id, name: character.name, detail: character.role })),
    [roster],
  );
}

/** The characters as a speaker source. */
export const CHARACTER_SPEAKERS: SpeakerFieldImplementation = { useSpeakers };
