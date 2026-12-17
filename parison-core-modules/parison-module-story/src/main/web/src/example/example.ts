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
 * The example story: a short, finished sample for a diving game, built on the backbone shape, that a person can read
 * and copy into their own story. Nothing of it is in a project before they copy it.
 *
 * @packageDocumentation
 */

import type { UiLanguage } from "@parison/module-sdk";

import type { SlotJson } from "../api.ts";
import { shapeOf, textIn } from "../catalog.ts";
import type { CatalogText, Shape } from "../catalog.ts";
import { orderPoints } from "../model/points.ts";
import type { StoryPoint } from "../model/points.ts";
import { rankBetween } from "../model/rank.ts";
import type { PointToCreate } from "../service/actions.ts";

/** One moment of the example. */
export interface ExampleMoment {
  /** The key of its part in the backbone shape. */
  readonly part: string;
  /** What happens, in a short sentence. */
  readonly title: CatalogText;
}

/** The shape the example is built on. */
export const EXAMPLE_SHAPE: Shape = backbone();

/** The moments of the example in their order, one for each part; their summaries are the shape's own examples. */
export const EXAMPLE_MOMENTS: readonly ExampleMoment[] = [
  { part: "spine-before", title: { en: "Tove mends cables alone", de: "Tove flickt allein Kabel", ja: "ひとりでケーブルを直すトーヴェ" } },
  { part: "spine-push", title: { en: "A dead cable sends a signal", de: "Ein totes Kabel sendet ein Signal", ja: "切れたケーブルから信号が届く" } },
  { part: "spine-away", title: { en: "Down into the dark trench", de: "Hinab in den dunklen Graben", ja: "暗い海溝の底へ" } },
  { part: "spine-harder", title: { en: "Her own noise drowns the signal", de: "Der eigene Lärm übertönt das Signal", ja: "自分の音が信号を消してしまう" } },
  { part: "spine-price", title: { en: "She leaves her tools behind", de: "Sie lässt ihr Werkzeug zurück", ja: "工具を置いていく" } },
  { part: "spine-after", title: { en: "Someone answers the radio", de: "Jemand antwortet am Funkgerät", ja: "無線に誰かが答える" } },
];

/**
 * Finds the backbone shape in the catalog.
 *
 * @returns the shape
 * @throws Error if the catalog lacks it
 */
function backbone(): Shape {
  const shape = shapeOf("spine");
  if (shape === null) throw new Error("The catalog has no backbone shape.");
  return shape;
}

/**
 * Reads one moment of the example in a language.
 *
 * @param moment - the moment
 * @param language - the language
 * @returns the name of its part, its title and its summary
 */
export function exampleText(moment: ExampleMoment, language: UiLanguage): { readonly part: string; readonly title: string; readonly summary: string } {
  const slot = EXAMPLE_SHAPE.slots.find((entry) => entry.id === moment.part);
  return {
    part: slot === undefined ? "" : textIn(slot.label, language),
    title: textIn(moment.title, language),
    summary: slot === undefined ? "" : textIn(slot.example, language),
  };
}

/**
 * Makes the moments a copy of the example adds to a story: after its last moment, each in the story's part of the same
 * key if it has one and in none otherwise. Every call makes new ids, so a second copy is a second set of moments.
 *
 * @param points - the moments of the story
 * @param slots - the parts of the story
 * @param language - the language the copy is written in
 * @param make - what makes document ids and the random ends of ranks
 * @returns the moments to create, in the example's order
 */
export function exampleCopy(
  points: readonly StoryPoint[],
  slots: readonly SlotJson[],
  language: UiLanguage,
  make: { readonly newId: () => string; readonly newTail: () => string },
): readonly PointToCreate[] {
  let last = orderPoints(points).at(-1)?.content.rank ?? null;
  return EXAMPLE_MOMENTS.map((moment) => {
    const { title, summary } = exampleText(moment, language);
    const slotId = slots.find((slot) => slot.shapeSlot === moment.part)?.id;
    // Two people who copy at the same time would otherwise choose the same places.
    const rank = rankBetween(last, null) + make.newTail();
    last = rank;
    return { id: make.newId(), title, summary, rank, ...(slotId === undefined ? {} : { slotId }) };
  });
}
