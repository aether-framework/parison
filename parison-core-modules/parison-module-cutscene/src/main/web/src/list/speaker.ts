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
 * Who speaks a line, as a person picks it.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { addToCast } from "../edit/scene.ts";
import { isObject } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";

/**
 * Who speaks.
 *
 * @remarks
 * - `member`: somebody in the cast, by the id there
 * - `player`: the player
 * - `named`: somebody who only has a name so far
 * - `narrator`: nobody on the screen
 */
export type Speaker = { readonly is: "member"; readonly id: string } | { readonly is: "player" } | { readonly is: "named"; readonly name: string } | { readonly is: "narrator" };

/** The narrator. */
export const NARRATOR: Speaker = { is: "narrator" };

/**
 * Returns who speaks a line.
 *
 * @param step - the line
 * @returns who speaks
 */
export function speakerOf(step: SceneStepJson): Speaker {
  const id = isObject(step.step?.data) ? step.step.data.speaker : undefined;
  return typeof id === "string" ? { is: "member", id } : NARRATOR;
}

/**
 * Returns the id of the player in the cast.
 *
 * @param scene - the scene
 * @returns the id, or `undefined` when the player is not in the scene
 */
export function playerIn(scene: SceneContent): string | undefined {
  return scene.cast.find((member) => isObject(member) && isObject(member.who) && member.who.player === true)?.id;
}

/**
 * Finds the one a line names, or takes them into the scene.
 *
 * @param scene - the scene
 * @param speaker - who speaks
 * @param newId - makes an id
 * @returns the id in the cast, absent for the narrator, and the edits that take somebody in
 */
export function castFor(scene: SceneContent, speaker: Speaker, newId: () => string): { readonly id?: string; readonly edits: readonly SceneEdit[] } {
  if (speaker.is === "narrator") return { edits: [] };
  if (speaker.is === "member") return { id: speaker.id, edits: [] };
  const who = speaker.is === "player" ? { player: true } : { extra: speaker.name };
  const known = speaker.is === "player" ? playerIn(scene) : scene.cast.find((member) => isObject(member) && isObject(member.who) && member.who.extra === speaker.name)?.id;
  if (known !== undefined) return { id: known, edits: [] };
  const id = newId();
  return { id, edits: [addToCast({ id, who })] };
}

/**
 * Reads "Mira: Who wrote this?". Only names somebody in the scene has are read as names; every other colon is part of
 * what is said.
 *
 * @param text - what was typed
 * @param names - the names that can stand in front
 * @returns who speaks, when that is named, and what is said
 */
export function readLine(text: string, names: ReadonlyMap<string, Speaker>): { readonly speaker?: Speaker; readonly words: string } {
  const at = text.search(/[:：]/u);
  const speaker = at === -1 ? undefined : names.get(text.slice(0, at).trim().toLocaleLowerCase());
  const words = text.slice(at + 1).trim();
  return speaker === undefined || words === "" ? { words: text.trim() } : { speaker, words };
}

/**
 * Returns who spoke the last lines of a scene, the latest first, each once. Only people still in the cast count.
 *
 * @param scene - the scene
 * @param most - how many at most
 * @returns who spoke
 */
export function recentSpeakers(scene: SceneContent, most = 2): readonly Speaker[] {
  const cast = new Set(scene.cast.filter(isObject).map((member) => member.id));
  const found: string[] = [];
  for (const step of scene.steps.toReversed()) {
    const speaker = isObject(step) && step.step?.$payload === "core.cutscene:line" ? speakerOf(step) : NARRATOR;
    if (speaker.is === "member" && cast.has(speaker.id) && !found.includes(speaker.id)) found.push(speaker.id);
    if (found.length === most) break;
  }
  return found.map((id) => ({ is: "member", id }));
}
