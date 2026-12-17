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
 * Everybody a step or the scene can name: the cast, the player, the characters of the project and somebody new.
 *
 * @packageDocumentation
 */

import { stableId, useService } from "@parison/module-sdk";
import type { Loadable } from "@parison/module-sdk";
import type { ComboboxOption } from "@parison/ui";
import type { CharacterInfo, CharactersService } from "@parison-api/core.npc";
import { useCallback, useMemo, useSyncExternalStore } from "react";

import type { SceneEdit } from "../edit/edit.ts";
import { addToCast } from "../edit/scene.ts";
import { castFor, playerIn } from "../list/speaker.ts";
import { messages } from "../messages.ts";
import type { SceneContent } from "../scene/document.ts";
import { isObject } from "../scene/document.ts";
import type { SpeakerName } from "../scene/useSpeakers.ts";
import { characterOf } from "./cast.ts";

/** The answer while nobody is there to ask. */
const NOBODY = { state: "absent" } as const;

/** The characters of a project, or that the Characters module is turned off. */
export type CharactersFound = Loadable<readonly CharacterInfo[]> | typeof NOBODY;

/**
 * Listens to nothing.
 *
 * @returns a function that does nothing
 */
const NEVER = (): (() => void) => () => undefined;

/**
 * Returns the characters of the project and follows them.
 *
 * @returns the service, or `null` while the module is turned off, and where its list stands
 */
export function useCharacters(): { readonly service: CharactersService | null; readonly found: CharactersFound } {
  const service = useService("core.npc/characters@1", "^1.0");
  const found = useSyncExternalStore<CharactersFound>(service?.subscribe ?? NEVER, () => service?.list() ?? NOBODY);
  return { service, found };
}

/** Where one character stands; `null` when nobody was asked for. */
export type CharacterFound = Loadable<CharacterInfo> | typeof NOBODY | null;

/**
 * Returns one character and follows it.
 *
 * @param id - the character document's id, or `null` for nobody
 * @returns where it stands, or `null` for nobody
 */
export function useCharacter(id: string | null): CharacterFound {
  const service = useService("core.npc/characters@1", "^1.0");
  return useSyncExternalStore<CharacterFound>(service?.subscribe ?? NEVER, () => (id === null ? null : (service?.get(id) ?? NOBODY)));
}

/** Somebody picked: their id in the cast, and the changes that bring them there first. */
export interface Taken {
  /** The id in the cast. */
  readonly id: string;
  /** What adds them to the cast; empty for somebody who is there already. */
  readonly edits: readonly SceneEdit[];
}

/** The choice of somebody. */
export interface Who {
  /** The cast first, then who could join it. */
  readonly options: readonly ComboboxOption[];
  /** Turns a typed name into a value, for `acceptTyped` of the field. */
  readonly typed: (text: string) => string | null;
  /** Turns a picked value into somebody of the cast. */
  readonly take: (value: string) => Taken;
  /** Whether the characters of the project are still being read or could not be read, which the field says. */
  readonly characters: CharactersFound["state"];
}

/** What stands before the id of a character who would join. */
const JOINS = "character:";

/** What stands before the name of somebody new. */
const NEW = "new:";

/** The value that brings the player into the cast. */
const PLAYER = "player:";

/**
 * Offers everybody a step can name.
 *
 * @param scene - the scene
 * @param nameOf - names somebody in the cast
 * @returns the choice
 */
export function useWho(scene: SceneContent, nameOf: (member: unknown) => SpeakerName): Who {
  const t = messages.useT();
  const { found } = useCharacters();
  const options = useMemo(() => {
    const cast = scene.cast.filter((member) => isObject(member) && typeof member.id === "string");
    const there = new Set(cast.map(characterOf));
    const others = found.state === "ready" ? found.value.filter((each) => !there.has(each.id)) : [];
    return [
      ...cast.map((member) => ({ value: member.id, label: nameOf(member.id).text })),
      ...(playerIn(scene) === undefined ? [{ value: PLAYER, label: t("speaker.player"), description: t("cast.joins") }] : []),
      ...others.map((each) => ({ value: `${JOINS}${each.id}`, label: each.name === "" ? t("speaker.unnamed") : each.name, description: t("cast.joins") })),
    ];
  }, [found, nameOf, scene, t]);
  const typed = useCallback((text: string) => (text.trim() === "" ? null : `${NEW}${text.trim()}`), []);
  const take = useCallback((value: string) => takeWho(scene, value), [scene]);
  return { options, typed, take, characters: found.state };
}

/**
 * Turns a picked value into somebody of the cast.
 *
 * @param scene - the scene
 * @param value - the value of an option, or of a typed name
 * @returns their id, and what adds them to the cast first
 */
export function takeWho(scene: SceneContent, value: string): Taken {
  if (value.startsWith(JOINS)) {
    const document = value.slice(JOINS.length);
    const known = scene.cast.find((member) => characterOf(member) === document)?.id;
    if (known !== undefined) return { id: known, edits: [] };
    const id = stableId();
    return { id, edits: [addToCast({ id, who: { character: { document } } })] };
  }
  const taken = value === PLAYER ? castFor(scene, { is: "player" }, stableId) : value.startsWith(NEW) ? castFor(scene, { is: "named", name: value.slice(NEW.length) }, stableId) : { id: value, edits: [] };
  return { id: taken.id ?? value, edits: taken.edits };
}
