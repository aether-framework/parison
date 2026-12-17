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
 * How the player befriends a character, as stored: its birthday, whether it can be courted, and how it takes gifts.
 *
 * @remarks
 * The social value is inherited whole: while it comes from an archetype it is shown and not changed; Customize makes
 * it the character's own. Every edit here works on the own value only and answers the same content when there is
 * none, so an edit made on a stale view never replaces an inherited value without the person's Customize.
 *
 * @packageDocumentation
 */

import type { CharacterJson, JsonValue } from "../../inherit/model/inheritance.ts";
import { changeSlot } from "../../inherit/ui/model/slots.ts";

/** How a character takes a gift, from best to worst. */
export const REACTIONS = ["LOVE", "LIKE", "NEUTRAL", "DISLIKE", "HATE"] as const;

/** How a character takes a gift. */
export type Reaction = (typeof REACTIONS)[number];

/** A gift a character reacts to. */
export interface GiftJson {
  /** The preference's stable id. */
  readonly id: string;
  /** The item's key, as the game names it. */
  readonly item: string;
  /** How the character takes it. */
  readonly reaction: Reaction;
}

/** A birthday on the world calendar. */
export interface BirthdayJson {
  /** The key of the season or month. */
  readonly period: string;
  /** The day within it, from 1. */
  readonly day: number;
}

/** The social value. */
export interface SocialJson {
  /** The birthday, if any. */
  readonly birthday?: BirthdayJson;
  /** Whether the player can court the character. */
  readonly romanceable: boolean;
  /** The gifts, in the order they are shown. */
  readonly gifts: readonly GiftJson[];
}

/** The social value a character starts with: no birthday, not courted, no gifts. */
export const EMPTY_SOCIAL: SocialJson = { romanceable: false, gifts: [] };

/**
 * Reads a stored social value, keeping what it holds.
 *
 * @param value - the stored value
 * @returns the value with its defaults filled in
 */
export function readSocial(value: JsonValue | undefined): SocialJson {
  if (typeof value !== "object" || value === null || Array.isArray(value)) return EMPTY_SOCIAL;
  const raw = value as { readonly [key: string]: JsonValue };
  return {
    ...(raw as unknown as Partial<SocialJson>),
    romanceable: raw.romanceable === true,
    gifts: Array.isArray(raw.gifts) ? (raw.gifts as unknown as readonly GiftJson[]) : [],
  };
}

/**
 * Changes the own social value.
 *
 * @param content - the document
 * @param update - makes the next social value from the own one
 * @returns the content with the next value; the same content when the social value is not its own
 */
function changeSocial(content: CharacterJson, update: (social: SocialJson) => SocialJson): CharacterJson {
  return changeSlot(content, "social", (own) => {
    const before = readSocial(own);
    const next = update(before);
    return next === before ? own : (next as unknown as JsonValue);
  });
}

/**
 * Sets or clears the birthday.
 *
 * @param content - the document
 * @param birthday - the birthday, or `null` for none
 * @returns the next content
 */
export function setBirthday(content: CharacterJson, birthday: BirthdayJson | null): CharacterJson {
  return changeSocial(content, (social) => {
    if (birthday === null) {
      if (social.birthday === undefined) return social;
      return { romanceable: social.romanceable, gifts: social.gifts, ...Object.fromEntries(Object.entries(social).filter(([key]) => key !== "birthday")) } as SocialJson;
    }
    return { ...social, birthday };
  });
}

/**
 * Sets whether the player can court the character.
 *
 * @param content - the document
 * @param romanceable - whether
 * @returns the next content
 */
export function setRomanceable(content: CharacterJson, romanceable: boolean): CharacterJson {
  return changeSocial(content, (social) => (social.romanceable === romanceable ? social : { ...social, romanceable }));
}

/**
 * Adds a gift preference; an item already listed is not listed twice.
 *
 * @param content - the document
 * @param gift - the preference
 * @returns the next content
 */
export function addGift(content: CharacterJson, gift: GiftJson): CharacterJson {
  return changeSocial(content, (social) =>
    social.gifts.some((known) => known.id === gift.id || known.item === gift.item) ? social : { ...social, gifts: [...social.gifts, gift] },
  );
}

/** A change of a gift preference. */
export interface GiftChange {
  /** The new item key, if it changes. */
  readonly item?: string;
  /** The new reaction, if it changes. */
  readonly reaction?: Reaction;
}

/**
 * Changes a gift preference's item or reaction; a preference removed meanwhile stays removed, and an item another
 * preference names is refused.
 *
 * @param content - the document
 * @param id - the preference's id
 * @param change - the new item, reaction or both
 * @returns the next content
 */
export function changeGift(content: CharacterJson, id: string, change: GiftChange): CharacterJson {
  return changeSocial(content, (social) => {
    const index = social.gifts.findIndex((gift) => gift.id === id);
    const current = social.gifts[index];
    if (current === undefined) return social;
    const next: GiftJson = { ...current, item: change.item ?? current.item, reaction: change.reaction ?? current.reaction };
    if (next.item === current.item && next.reaction === current.reaction) return social;
    if (social.gifts.some((gift, at) => at !== index && gift.item === next.item)) return social;
    return { ...social, gifts: social.gifts.map((gift, at) => (at === index ? next : gift)) };
  });
}

/**
 * Removes a gift preference; the person confirms first.
 *
 * @param content - the document
 * @param id - the preference's id
 * @returns the next content
 */
export function removeGift(content: CharacterJson, id: string): CharacterJson {
  return changeSocial(content, (social) => (social.gifts.some((gift) => gift.id === id) ? { ...social, gifts: social.gifts.filter((gift) => gift.id !== id) } : social));
}
