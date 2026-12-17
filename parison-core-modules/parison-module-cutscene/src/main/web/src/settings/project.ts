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
 * What every scene of a project shares, in the one settings document of the project: the size of the game's picture
 * and the character who stands in for the player in the preview.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { DescribedContribution, DocumentTypeRef } from "@parison/module-sdk";

import { without } from "../edit/without.ts";
import { isObject } from "../scene/document.ts";

/** The size of the game's picture in pixels, before it is scaled to a screen. */
export interface PictureSize {
  /** The width, a whole number from 1. */
  readonly width: number;
  /** The height, a whole number from 1. */
  readonly height: number;
}

/** The settings as they are stored; what this version does not name is kept. */
export interface ProjectSettingsJson {
  /** The picture size, `{ width, height }`. */
  readonly picture?: unknown;
  /** The character who stands in for the player, `{ document }`. */
  readonly player?: unknown;
  /** Everything else. */
  readonly [field: string]: unknown;
}

/** An engine an add-on exports to, as its format describes it. */
export interface EngineOffer {
  /** The name of the format. */
  readonly format: string;
  /** The engine's name by language tag, always with `en`. */
  readonly title: Readonly<Record<string, string>>;
  /** The size of its picture, if it says. */
  readonly picture?: PictureSize;
}

/** Where the size scenes are framed with comes from. */
export type PictureFound =
  | { readonly size: PictureSize; readonly from: "person" }
  | { readonly size: PictureSize; readonly from: "engine"; readonly offer: EngineOffer }
  | { readonly size: PictureSize; readonly from: "assumed"; readonly offers: readonly EngineOffer[] };

/** The size assumed while neither a person nor an engine said one: 16:9. */
export const ASSUMED_PICTURE: PictureSize = { width: 480, height: 270 };

/** The largest side a person can type. */
export const LARGEST_SIDE = 16384;

/** The settings document, one per project. Picture and player each change as one value. */
export const PROJECT_SETTINGS: DocumentTypeRef<ProjectSettingsJson> = documentType<ProjectSettingsJson>("core.cutscene", "settings", {
  parse: (content) => (isObject(content) ? content : {}),
  isOneValue: (path) => path.length === 1 && (path[0] === "picture" || path[0] === "player"),
});

/**
 * Reads a size.
 *
 * @param value - what is stored
 * @returns the size, or `undefined` if it is none
 */
function sizeOf(value: unknown): PictureSize | undefined {
  if (!isObject(value)) return undefined;
  const { width, height } = value;
  const side = (each: unknown): each is number => typeof each === "number" && Number.isInteger(each) && each >= 1;
  return side(width) && side(height) ? { width, height } : undefined;
}

/**
 * Returns the size a person chose for the project.
 *
 * @param settings - the settings
 * @returns the size, or `undefined` while none is chosen or it cannot be read
 */
export function pictureIn(settings: ProjectSettingsJson): PictureSize | undefined {
  return sizeOf(settings.picture);
}

/**
 * Returns the character who stands in for the player.
 *
 * @param settings - the settings
 * @returns its document id, or `undefined` while nobody is chosen
 */
export function playerIn(settings: ProjectSettingsJson): string | undefined {
  const document = isObject(settings.player) ? settings.player.document : undefined;
  return typeof document === "string" && document !== "" ? document : undefined;
}

/**
 * Sets or forgets the picture size, keeping everything else.
 *
 * @param settings - the settings
 * @param size - the size, or `undefined` to follow an engine again
 * @returns the new settings
 */
export function withPicture(settings: ProjectSettingsJson, size: PictureSize | undefined): ProjectSettingsJson {
  return size === undefined ? without(settings, "picture") : { ...settings, picture: { width: size.width, height: size.height } };
}

/**
 * Sets or forgets the player's stand-in, keeping everything else.
 *
 * @param settings - the settings
 * @param document - the character's document, or `undefined` for nobody
 * @returns the new settings; the same object when nothing changes
 */
export function withPlayer(settings: ProjectSettingsJson, document: string | undefined): ProjectSettingsJson {
  if (playerIn(settings) === document) return settings;
  return document === undefined ? without(settings, "player") : { ...settings, player: { document } };
}

/**
 * Reads the engines from the descriptions of `core.cutscene/formats@1`; one that cannot be read is left out.
 *
 * @param items - the descriptions
 * @returns the engines
 */
export function offersFrom(items: readonly DescribedContribution[]): readonly EngineOffer[] {
  return items.flatMap(({ data }) => {
    if (!isObject(data) || typeof data.format !== "string" || !isObject(data.title) || typeof data.title.en !== "string") return [];
    const title = Object.fromEntries(Object.entries(data.title).filter((entry): entry is [string, string] => typeof entry[1] === "string"));
    const picture = sizeOf(data.picture);
    return [picture === undefined ? { format: data.format, title } : { format: data.format, title, picture }];
  });
}

/**
 * Finds the size scenes are framed with: the person's, else the one all engines agree on, else 16:9.
 *
 * @param settings - the settings
 * @param offers - the engines
 * @returns the size and where it comes from
 */
export function pictureFor(settings: ProjectSettingsJson, offers: readonly EngineOffer[]): PictureFound {
  const chosen = pictureIn(settings);
  if (chosen !== undefined) return { size: chosen, from: "person" };
  const sized = offers.filter((offer) => offer.picture !== undefined);
  const first = sized[0];
  const agree = sized.every((offer) => offer.picture?.width === first?.picture?.width && offer.picture?.height === first?.picture?.height);
  if (first?.picture !== undefined && agree) return { size: first.picture, from: "engine", offer: first };
  return { size: ASSUMED_PICTURE, from: "assumed", offers: sized };
}

/**
 * Reads a typed size.
 *
 * @param width - the typed width
 * @param height - the typed height
 * @returns the size, or `undefined` unless both are whole numbers from 1 to {@link LARGEST_SIDE}
 */
export function sizeFrom(width: string, height: string): PictureSize | undefined {
  const side = (text: string): number | undefined => (/^\d+$/u.test(text.trim()) ? Number(text.trim()) : undefined);
  const size = sizeOf({ width: side(width), height: side(height) });
  return size !== undefined && size.width <= LARGEST_SIDE && size.height <= LARGEST_SIDE ? size : undefined;
}
