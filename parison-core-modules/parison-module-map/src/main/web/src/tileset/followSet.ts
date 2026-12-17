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
 * Which terrain set of a tileset a person is looking at, kept apart from its position: when another person reorders,
 * adds or removes sets, the editor stays on the same set, and what is typed in its fields stays with it.
 *
 * @remarks
 * Terrain sets have no identity in Tiled's file, so a key remembers what made the set recognizable when it was taken:
 * its name, its terrains, how many sets there were, and whether its name and terrains were unique. The same key finds
 * the set again in the stored document when an edit made in the panel is applied, so an edit never lands on the set
 * that slid into the old position.
 *
 * @packageDocumentation
 */

import { useEffect, useState } from "react";

import { wangSetsOf } from "./edits.ts";
import type { Raw } from "./edits.ts";

/** What a terrain set is recognized by. */
export interface TerrainSetKey {
  /** The set's position when the key was taken. */
  readonly index: number;
  /** Its name when the key was taken. */
  readonly name: string;
  /** Its terrains (names and colors) when the key was taken, as one comparable text. */
  readonly terrains: string;
  /** How many sets the tileset had when the key was taken. */
  readonly size: number;
  /** Whether another set had the same name and terrains when the key was taken. */
  readonly twin: boolean;
  /** Whether no other set had its name when the key was taken. */
  readonly uniqueName: boolean;
  /** Whether no other set had its terrains when the key was taken. */
  readonly uniqueTerrains: boolean;
}

/** A terrain set as the keys see it. */
interface SetLook {
  /** The name. */
  readonly name: string;
  /** The terrains as one comparable text. */
  readonly terrains: string;
}

/**
 * Returns what the keys compare of every terrain set of a stored tileset.
 *
 * @param content - the stored tileset
 * @returns the looks, in the sets' order
 */
function looksOf(content: unknown): readonly SetLook[] {
  return wangSetsOf(content).map((set) => ({
    name: typeof set.name === "string" ? set.name : "",
    terrains: JSON.stringify((Array.isArray(set.colors) ? (set.colors as readonly Raw[]) : []).map((color) => [color.name, color.color])),
  }));
}

/**
 * Takes the key of a terrain set.
 *
 * @param content - the stored tileset
 * @param index - the set's position
 * @returns the key, or `null` when the tileset has no set there
 */
export function terrainSetKeyOf(content: unknown, index: number): TerrainSetKey | null {
  const looks = looksOf(content);
  const look = looks[index];
  if (look === undefined) {
    return null;
  }
  const others = looks.filter((_, at) => at !== index);
  return {
    index,
    name: look.name,
    terrains: look.terrains,
    size: looks.length,
    twin: others.some((other) => other.name === look.name && other.terrains === look.terrains),
    uniqueName: !others.some((other) => other.name === look.name),
    uniqueTerrains: !others.some((other) => other.terrains === look.terrains),
  };
}

/**
 * Finds the terrain set a key means in a tileset as it is now.
 *
 * @remarks
 * - A tileset with as many sets as when the key was taken, and the key's name and terrains at its position, still
 *   has it there.
 * - Otherwise the one set with the key's name and terrains is it, wherever a reorder or a removal moved it. A key
 *   that had a twin, or that now matches several sets, cannot be told apart and is not followed.
 * - In a tileset of the same size, a set at the key's position that kept either its name or its terrains was renamed,
 *   or had its terrains changed, in place.
 * - A set that moved and changed is followed only by a name, or else by terrains, that were unique when the key was
 *   taken and are unique now.
 * - Anything else means the set is gone: an edit made for it does nothing, rather than changing a set the person did
 *   not mean.
 *
 * @param content - the stored tileset
 * @param key - the key
 * @returns the set's position now, or `null` when it is gone or cannot be told apart
 */
export function findTerrainSet(content: unknown, key: TerrainSetKey): number | null {
  const looks = looksOf(content);
  const sameSize = looks.length === key.size;
  const there = looks[key.index];
  if (sameSize && there !== undefined && there.name === key.name && there.terrains === key.terrains) {
    return key.index;
  }
  const indices = looks.map((_, index) => index);
  const exact = indices.filter((index) => looks[index]?.name === key.name && looks[index]?.terrains === key.terrains);
  if (exact.length > 0) {
    return key.twin || exact.length > 1 ? null : (exact[0] as number);
  }
  if (sameSize && there !== undefined && (there.name === key.name || there.terrains === key.terrains)) {
    return key.index;
  }
  if (key.uniqueName) {
    const byName = indices.filter((index) => looks[index]?.name === key.name);
    if (byName.length === 1) {
      return byName[0] as number;
    }
  }
  if (key.uniqueTerrains) {
    const byTerrains = indices.filter((index) => looks[index]?.terrains === key.terrains);
    if (byTerrains.length === 1) {
      return byTerrains[0] as number;
    }
  }
  return null;
}

/** The terrain set a person is looking at. */
export interface FollowedSet {
  /** The set's position now, -1 when the tileset has no set. */
  readonly index: number;
  /** The set's key as it is now, to find it again in the stored document; `null` without a set. */
  readonly key: TerrainSetKey | null;
  /**
   * A number that stays the same for as long as the same set is followed, and changes when the person chooses another
   * set or the followed one is gone: the React key of everything that holds typed text for the set.
   */
  readonly token: number;
}

/** What the hook remembers between renders. */
interface Following extends FollowedSet {
  /** The position the view asked for when this was made. */
  readonly chosen: number;
  /** The sets this was made for, as one comparable text. */
  readonly signature: string;
  /** Whether the position asked for lay past the last set, as right before a new set arrives. */
  readonly past: boolean;
}

/**
 * Follows the chosen terrain set through other people's reorders, additions and removals.
 *
 * @remarks
 * The view remembers the chosen set by its position. This hook keeps the position on the same set: when the sets
 * change under it, it finds the set by its key and moves the remembered position there; when the set is gone, it
 * falls back to the set now at the remembered position and says so through a new token, which ends the fields of the
 * set that is gone.
 *
 * @param content - the stored tileset as the editor shows it
 * @param chosen - the position the view remembers
 * @param choose - sets the position the view remembers
 * @returns the set now
 */
export function useFollowedSet(content: unknown, chosen: number, choose: (index: number) => void): FollowedSet {
  const count = wangSetsOf(content).length;
  const signature = JSON.stringify(looksOf(content));
  const at = (index: number): number => Math.min(Math.max(0, index), count - 1);
  const [following, setFollowing] = useState<Following>(() => ({ chosen, signature, past: chosen >= count, index: at(chosen), key: terrainSetKeyOf(content, at(chosen)), token: 0 }));
  let now = following;
  if (following.signature !== signature || following.chosen !== chosen) {
    const fresh = (index: number): Following => ({ chosen, signature, past: chosen >= count, index, key: terrainSetKeyOf(content, index), token: following.token + 1 });
    if (following.chosen !== chosen && chosen !== following.index) {
      // The person chose another set.
      now = fresh(at(chosen));
    } else if (following.past && chosen < count) {
      // The set the view asked for before it was stored has arrived.
      now = fresh(chosen);
    } else if (following.signature !== signature) {
      const found = following.key === null ? null : findTerrainSet(content, following.key);
      now = found === null ? fresh(at(chosen)) : { ...following, chosen, signature, index: found, key: terrainSetKeyOf(content, found) };
    } else {
      // The remembered position moved to where the followed set went, which was this hook's own doing.
      now = { ...following, chosen, past: false };
    }
    setFollowing(now);
  }
  const index = now.index;
  const waits = now.past;
  useEffect(() => {
    // A position past the last set waits for the set that was just added; it is never pulled back.
    if (!waits && index >= 0 && index !== chosen) {
      choose(index);
    }
  }, [index, chosen, choose, waits]);
  return now;
}
