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
 * The icon an object's class gives it on the map and in lists, so a point object reads as what it is (an NPC spot, a
 * light, a door) instead of a gray circle.
 *
 * @remarks
 * A class another module contributes as an object kind shows that kind's icon. A class of the project's own types has
 * no icon in Tiled's files, so it is read from the words of its name: `npc_spot` and `villager` read as a person,
 * `lamp_post` as a lamp, `bird_perch` as a tree. A class whose words name nothing known shows a pin, and an object
 * without a class keeps its plain mark.
 *
 * @packageDocumentation
 */

import type { MapObjectInfo } from "../../model/objects.ts";
import { kindOfClass } from "./kinds.ts";
import type { ObjectKindInfo } from "./kinds.ts";
import type { MapIconName } from "../../api.ts";
import { isMapIconName } from "../layers/mapIcons.ts";

/** The icon of a class whose words name nothing known. */
export const DEFAULT_CLASS_ICON: MapIconName = "map-pin";

/** Words of class names and the icon each stands for; the first word of a name that is known decides. */
const WORDS: Readonly<Record<string, MapIconName>> = Object.freeze({
  npc: "user",
  person: "user",
  character: "user",
  villager: "user",
  merchant: "store",
  shop: "store",
  store: "store",
  vendor: "store",
  crowd: "users",
  group: "users",
  spawn: "footprints",
  player: "footprints",
  start: "footprints",
  door: "door-open",
  entrance: "door-open",
  exit: "door-open",
  warp: "door-open",
  portal: "door-open",
  teleport: "door-open",
  house: "house",
  home: "house",
  building: "house",
  camp: "tent",
  tent: "tent",
  castle: "castle",
  light: "lamp",
  lamp: "lamp",
  lantern: "lamp",
  glow: "lightbulb",
  fire: "flame",
  torch: "flame",
  flame: "flame",
  campfire: "flame",
  tree: "tree-pine",
  perch: "tree-pine",
  forest: "trees",
  forage: "sprout",
  plant: "sprout",
  herb: "sprout",
  flower: "sprout",
  crop: "sprout",
  fruit: "apple",
  fish: "fish",
  fishing: "fish",
  dock: "anchor",
  harbor: "anchor",
  boat: "ship",
  ship: "ship",
  enemy: "swords",
  monster: "skull",
  fight: "swords",
  battle: "swords",
  guard: "shield",
  gem: "gem",
  ore: "gem",
  crystal: "gem",
  key: "key-round",
  lock: "lock",
  chest: "package",
  item: "package",
  loot: "package",
  pickup: "package",
  crate: "box",
  box: "box",
  coin: "coins",
  gold: "coins",
  money: "coins",
  quest: "scroll",
  note: "scroll",
  book: "book-open",
  sign: "signpost",
  signpost: "signpost",
  dialog: "message-circle",
  dialogue: "message-circle",
  talk: "message-circle",
  path: "route",
  route: "route",
  waypoint: "milestone",
  marker: "flag",
  poi: "flag",
  landmark: "flag",
  flag: "flag",
  star: "star",
  camera: "camera",
  cutscene: "clapperboard",
  scene: "clapperboard",
  sound: "bell",
  ambient: "bell",
  audio: "bell",
  bell: "bell",
  view: "eye",
  trigger: "target",
  zone: "target",
  area: "target",
  region: "target",
  target: "crosshair",
  effect: "sparkles",
  particle: "sparkles",
  sparkle: "sparkles",
  power: "zap",
  water: "droplets",
  rain: "droplets",
  well: "droplets",
  mountain: "mountain",
  peak: "mountain",
});

/**
 * Returns the words of a class name: split at underscores, hyphens, dots, spaces and lower-to-upper case changes, in
 * lower case, with a plural `s` dropped where the singular is known.
 *
 * @param className - the class
 * @returns the words, in order
 */
export function classWords(className: string): string[] {
  return className
    .replace(/([a-z0-9])([A-Z])/gu, "$1 $2")
    .split(/[\s_.:/-]+/u)
    .map((word) => word.toLowerCase())
    .filter((word) => word !== "")
    .map((word) => (word.length > 3 && word.endsWith("s") && Object.hasOwn(WORDS, word.slice(0, -1)) ? word.slice(0, -1) : word));
}

/**
 * Returns the icon an object of a class shows.
 *
 * @example
 * ```ts
 * classIconOf([], "npc_spot");     // "user"
 * classIconOf([], "LampPost");     // "lamp"
 * classIconOf([], "quest_giver");  // "scroll"
 * classIconOf([], "thing");        // "map-pin"
 * classIconOf([], "");             // null: no class, the plain mark stays
 * ```
 *
 * @param kinds - the object kinds other modules contribute; a kind claiming the class decides
 * @param className - the object's class
 * @returns the icon's name, or `null` for an object without a class
 */
export function classIconOf(kinds: readonly ObjectKindInfo[], className: string | undefined | null): MapIconName | null {
  if (className === undefined || className === null || className.trim() === "") {
    return null;
  }
  const kind = kindOfClass(kinds, className);
  if (kind !== undefined) {
    return isMapIconName(kind.icon) ? kind.icon : DEFAULT_CLASS_ICON;
  }
  for (const word of classWords(className)) {
    const icon = WORDS[word];
    if (icon !== undefined) {
      return icon;
    }
  }
  return DEFAULT_CLASS_ICON;
}

/**
 * Marks the point objects whose class the view draws with an icon.
 *
 * @param objects - the objects by id
 * @param marked - which classes the view marks; nothing is marked without it
 * @returns the objects, the same map when nothing is marked
 */
export function markPoints(
  objects: ReadonlyMap<string, MapObjectInfo>,
  marked: ((className: string | undefined) => boolean) | undefined,
): ReadonlyMap<string, MapObjectInfo> {
  if (marked === undefined) {
    return objects;
  }
  let out: Map<string, MapObjectInfo> | null = null;
  for (const [id, object] of objects) {
    if (object.shape === "point" && object.gid === 0 && marked(object.type)) {
      out ??= new Map(objects);
      out.set(id, { ...object, marked: true });
    }
  }
  return out ?? objects;
}
