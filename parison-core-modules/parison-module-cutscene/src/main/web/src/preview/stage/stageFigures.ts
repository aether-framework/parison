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
 * The people of the stage as the map's figures, drawn with the characters' own pictures.
 *
 * @remarks
 * Nobody on the stage is ever left out: somebody without a picture (the player until a stand-in is chosen, an extra, a
 * character that is gone, hidden or has no look yet, or the Characters module turned off) is drawn as a dot with the
 * name, so the scene can still be followed.
 *
 * @packageDocumentation
 */

import type { StageFigure } from "@parison-api/core.map";
import type { Facing, Figure } from "@parison-api/core.npc";

import type { CastMemberJson } from "../../scene/document.ts";
import type { StagePicture } from "./scenePicture.ts";

/** The ways a figure can face. */
const FACINGS: ReadonlySet<string> = new Set<Facing>(["NORTH", "EAST", "SOUTH", "WEST"]);

/** How faint somebody is drawn of whom only the last place is known. */
const UNSURE = 0.5;

/**
 * Looks up the figure of a character in a look.
 *
 * @param character - the character's document id
 * @param look - the outfit, or `undefined` for the usual look
 * @returns the figure, or `null` while there is none to draw
 */
export type FigureLookup = (character: string, look: string | undefined) => Figure | null;

/**
 * Returns the character a cast member is, if any.
 *
 * @param member - the cast member
 * @returns the character's document id, or `null` for the player, an extra or something unknown
 */
export function characterOf(member: CastMemberJson | undefined): string | null {
  const who = member?.who as { readonly character?: { readonly document?: unknown } | null } | null | undefined;
  const id = who?.character?.document;
  return typeof id === "string" ? id : null;
}

/**
 * Finds the animation of a figure that is a walk.
 *
 * @param figure - the figure
 * @returns its key, or `null` when it has none
 */
function walkOf(figure: Figure): string | null {
  return figure.animations.find((animation) => /walk/i.test(animation.key) || /walk/i.test(animation.name))?.key ?? null;
}

/**
 * Turns the people of the stage into figures.
 *
 * @param shown - what the stage shows
 * @param cast - the scene's cast
 * @param lookup - finds a character's figure
 * @param nameOf - names somebody by their id in the cast
 * @returns one figure for each person on the stage, in the same order
 */
export function figuresOf(shown: StagePicture, cast: readonly CastMemberJson[], lookup: FigureLookup, nameOf: (id: string) => string): readonly StageFigure[] {
  const members = new Map(cast.map((member) => [member.id, member]));
  return shown.people.map((person) => {
    const named = nameOf(person.id);
    const base = { id: person.id, foot: person.at, name: named === "" ? person.id : named, ...(person.unsure ? { style: { opacity: UNSURE } } : {}) };
    const character = characterOf(members.get(person.id));
    const figure = character === null ? null : lookup(character, person.look);
    if (figure === null || figure.gap !== null) return { ...base, image: null };
    try {
      const facing = (person.facing !== undefined && FACINGS.has(person.facing) ? person.facing : "SOUTH") as Facing;
      const drawing = figure.at({ animation: person.walking === null ? null : walkOf(figure), facing }, person.walking ?? 0);
      if (drawing.image === null) return { ...base, image: null };
      return {
        ...base,
        image: drawing.image,
        ...(drawing.frame === undefined ? {} : { frame: drawing.frame }),
        ...(drawing.style === undefined && !person.unsure ? {} : { style: { ...drawing.style, ...(person.unsure ? { opacity: UNSURE } : {}) } }),
      };
    } catch {
      return { ...base, image: null };
    }
  });
}
