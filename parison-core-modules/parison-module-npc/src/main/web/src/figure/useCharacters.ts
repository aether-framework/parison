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
 * Reads the characters service in the module's own components, current while they are shown.
 *
 * @packageDocumentation
 */

import { useService } from "@parison/module-sdk";
import type { Loadable } from "@parison/module-sdk";
import { useSyncExternalStore } from "react";

import { LOADING, MISSING } from "./source.ts";
import type { CharactersService } from "./types.ts";

/**
 * Stops nothing.
 *
 * @returns nothing
 */
const NOTHING = (): void => undefined;

/**
 * Listens to nothing.
 *
 * @returns a function that stops nothing
 */
const NEVER = (): (() => void) => NOTHING;

/**
 * Returns an answer of the characters service and follows its changes.
 *
 * @param ask - asks the service
 * @returns the answer; loading while the service is not there yet
 */
export function useCharacters<T>(ask: (characters: CharactersService) => Loadable<T>): Loadable<T> {
  const characters = useService("core.npc/characters@1", "^1.0");
  return useSyncExternalStore(characters?.subscribe ?? NEVER, () => (characters === null ? LOADING : ask(characters)));
}

/**
 * Returns one character and follows its changes.
 *
 * @param character - the character document's id, or `null` for none
 * @returns the character; missing without an id
 */
export function useCharacter(character: string | null): ReturnType<CharactersService["get"]> {
  return useCharacters((characters) => (character === null ? MISSING : characters.get(character)));
}
