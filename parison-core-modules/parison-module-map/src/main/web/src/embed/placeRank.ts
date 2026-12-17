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
 * How much an object of a map means as a place a person would pick: a house, a door, a named square leads; a critter
 * zone, a collision box or a light is machinery that the location field hides until the person asks for everything.
 *
 * @remarks
 * A kind another module contributes says so itself: a kind declared as a location is a place, any other contributed
 * kind is machinery of its module. A class of the project's own types (Tiled's custom classes, an engine's object
 * types) carries no such declaration, so it is judged by the words of its name, as its icon is: `house`, `door` and
 * `shop` name places, `zone`, `trigger`, `light` and `critter` name machinery, and a word of machinery wins, so a
 * `critter_home` or a `house_light` stays machinery. An object without a class is judged by the words of its own name,
 * where importers often put what it is (`bld_inn`). What names neither is `other`: listed after the places, never
 * hidden.
 *
 * A place word also tells the family of the place - a building, a way in or out, a room, a place outdoors - which the
 * field uses to group places that have no class.
 *
 * @packageDocumentation
 */

import type { MapObjectInfo } from "../model/objects.ts";
import { classWords } from "../view/inspector/classIcons.ts";
import { kindOfClass } from "../view/inspector/kinds.ts";
import type { ObjectKindInfo } from "../view/inspector/kinds.ts";

/** How much an object means as a place: `place` leads, `other` follows, `machinery` is hidden until asked for. */
export type PlaceRank = "place" | "other" | "machinery";

/** The family of a place: a building, a way in or out, a room, or a named place outdoors. */
export type PlaceFamily = "building" | "door" | "room" | "outdoor";

/** Words of class and object names that name a place a person would pick, by the family of the place. */
const PLACE_WORDS: ReadonlyMap<string, PlaceFamily> = new Map<string, PlaceFamily>([
  // Buildings and homes; `bld` and `bldg` are the abbreviations importers write.
  ...words("building", [
    "house", "home", "building", "bld", "bldg", "hut", "cabin", "cottage", "manor", "mansion", "villa", "apartment",
    "flat", "residence", "shop", "store", "market", "inn", "tavern", "pub", "hotel", "bakery", "bakehouse", "smithy",
    "forge", "workshop", "church", "chapel", "temple", "shrine", "castle", "palace", "tower", "fort", "fortress",
    "farm", "farmhouse", "barn", "stable", "mill", "school", "library", "museum", "hall", "townhall", "station",
    "office", "clinic", "hospital", "lighthouse", "warehouse", "shed", "guild", "bank", "restaurant", "cafe",
    "rectory", "carpenter", "fisher", "haus", "heim", "gebaeude", "gebäude", "huette", "hütte", "laden",
    "geschaeft", "geschäft", "kirche", "hof", "bauernhof", "muehle", "mühle", "schmiede", "baeckerei", "bäckerei",
  ]),
  // Ways in and out.
  ...words("door", [
    "door", "entrance", "entry", "exit", "gate", "doorway", "warp", "portal", "teleport", "stairs", "staircase",
    "passage", "transition", "tuer", "tür", "eingang", "ausgang", "tor",
  ]),
  // Rooms and the spots inside where people live.
  ...words("room", ["room", "bedroom", "bed", "kitchen", "cellar", "attic", "interior", "indoor", "indoors", "zimmer", "raum", "innen"]),
  // Named places outdoors.
  ...words("outdoor", [
    "landmark", "poi", "place", "location", "town", "village", "city", "district", "square", "plaza", "park",
    "garden", "harbor", "dock", "camp", "tent", "bridge", "beach", "cave", "platz", "dorf", "stadt",
    // Spots in a town people meet at.
    "marketplace", "stall", "booth", "pier", "jetty", "wharf", "port",
    "markt", "marktplatz", "marktstand", "hafen", "steg", "brücke", "bruecke",
  ]),
]);

/** Words of class and object names that name machinery: areas, triggers, collisions, lights, effects, critters. */
const MACHINERY_WORDS: ReadonlySet<string> = new Set([
  // Areas and triggers.
  "zone", "area", "region", "trigger", "volume", "bounds", "boundary", "border", "rect", "polygon", "poly", "frontier",
  // Collision and walking.
  "collision", "collider", "collide", "solid", "block", "blocker", "blocking", "hitbox", "wall", "obstacle", "mask",
  "occluder", "occlusion", "nav", "navmesh", "walkable", "unwalkable", "depth", "sort", "sorting", "shadow",
  // Light, sound and effects.
  "light", "lamp", "lantern", "glow", "sound", "audio", "ambient", "ambience", "music", "sfx", "emitter", "particle",
  "fx", "vfx", "effect", "steam", "smoke", "fog", "weather", "chimney", "window",
  // Creatures, spawning and paths.
  "critter", "spawn", "spawner", "spawnpoint", "path", "route", "waypoint", "patrol", "wander", "perch",
  // Cameras and debugging.
  "camera", "cam", "debug", "test", "helper", "dummy",
  // Decoration and gathering.
  "deco", "decor", "decoration", "decal", "foliage", "grass", "bush", "rock", "stone", "flower", "forage", "tree",
  "plant", "crop", "sprite", "pine", "beech", "birch", "fir", "spruce", "hedge", "reed", "fern", "mushroom", "stump", "log",
  "pebble", "shell",
  // Props: what stands in a place rather than being one.
  "object", "prop", "chest", "crate", "barrel", "box", "fence", "sign", "bench", "pot", "cart", "bucket",
  // German words for the same.
  "kollision", "licht", "lampe", "geraeusch", "geräusch", "ton", "bereich", "zonen", "auslöser", "ausloeser",
]);

/**
 * Pairs words with their family.
 *
 * @param family - the family
 * @param list - the words
 * @returns the pairs
 */
function words(family: PlaceFamily, list: readonly string[]): [string, PlaceFamily][] {
  return list.map((word) => [word, family]);
}

/**
 * Returns a word as the lists know it: as written, or without a plural `s`.
 *
 * @param word - the word, in lower case
 * @returns the word the lists hold, or the word unchanged
 */
function known(word: string): string {
  if (PLACE_WORDS.has(word) || MACHINERY_WORDS.has(word) || word.length <= 3 || !word.endsWith("s")) {
    return word;
  }
  const single = word.slice(0, -1);
  return PLACE_WORDS.has(single) || MACHINERY_WORDS.has(single) ? single : word;
}

/**
 * Judges the words of a name.
 *
 * @param list - the words, in lower case
 * @returns `machinery` when a word names machinery, `place` when a word names a place, else `other`
 */
export function rankOfWords(list: readonly string[]): PlaceRank {
  const seen = list.map(known);
  if (seen.some((word) => MACHINERY_WORDS.has(word))) {
    return "machinery";
  }
  return seen.some((word) => PLACE_WORDS.has(word)) ? "place" : "other";
}

/**
 * Returns the family the place words of a name tell: a way in or out wherever its word stands (`exit_inn` is the inn's
 * exit), else the family of the last place word, the noun the others describe (`market_square` is a square).
 *
 * @param list - the words, in lower case
 * @returns the family, or `null` when no word names a place
 */
export function familyOfWords(list: readonly string[]): PlaceFamily | null {
  let last: PlaceFamily | null = null;
  for (const word of list) {
    const family = PLACE_WORDS.get(known(word));
    if (family === "door") {
      return family;
    }
    last = family ?? last;
  }
  return last;
}

/**
 * Returns the words of an object's own name: its parts, in lower case, numbers left out.
 *
 * @param name - the name
 * @returns the words
 */
export function nameWords(name: string): string[] {
  return classWords(name).flatMap((word) => word.split(/[^\p{L}]+/u)).filter((word) => word !== "");
}

/**
 * Tells how much an object means as a place.
 *
 * @example
 * ```ts
 * rankOfPlace(houseObject, []);   // "place": its class is `house`
 * rankOfPlace(critterZone, []);   // "machinery": its class is `critter_zone`
 * rankOfPlace(doorOfWorld, kinds); // "place": the world's passage kind is a location
 * ```
 *
 * @param object - the object
 * @param kinds - the project's contributed kinds
 * @returns its rank
 */
export function rankOfPlace(object: MapObjectInfo, kinds: readonly ObjectKindInfo[]): PlaceRank {
  const className = object.type ?? "";
  const kind = kindOfClass(kinds, className);
  if (kind !== undefined) {
    return kind.location ? "place" : "machinery";
  }
  if (className.trim() !== "") {
    return rankOfWords(classWords(className));
  }
  return rankOfWords(nameWords(object.name ?? ""));
}

/**
 * Tells the family of a place without a class, from the words of its name.
 *
 * @param object - the object
 * @returns the family, or `null` for an object with a class or a name that tells none
 */
export function familyOfPlace(object: MapObjectInfo): PlaceFamily | null {
  return (object.type ?? "").trim() === "" ? familyOfWords(nameWords(object.name ?? "")) : null;
}

/** The prefixes importers put before a building's name, with the separator after them. */
const BUILDING_PREFIX = /^(?:bld|bldg)[_\-.\s]+(?=\S)/iu;

/**
 * Returns an object's name without an importer's building prefix: `bld_inn` becomes `inn`.
 *
 * @param name - the stored name
 * @returns the name without the prefix, or the name unchanged
 */
export function withoutPrefix(name: string): string {
  return name.replace(BUILDING_PREFIX, "");
}

/**
 * Words that mean the same place across the languages people search in: a German author types `haus` for the houses an
 * English map calls `house`. Each set is one meaning.
 */
const SAME_PLACE: readonly (readonly string[])[] = [
  ["house", "home", "haus", "heim", "wohnhaus", "家"],
  ["building", "gebäude", "gebaeude", "建物"],
  ["door", "tür", "tuer", "ドア", "扉"],
  ["entrance", "eingang", "入口"],
  ["exit", "ausgang", "出口"],
  ["gate", "tor", "門"],
  ["room", "zimmer", "raum", "部屋"],
  ["shop", "store", "laden", "geschäft", "geschaeft", "店", "お店"],
  ["market", "marketplace", "markt", "marktplatz", "市場", "マーケット"],
  ["stall", "booth", "stand", "marktstand", "屋台"],
  ["well", "brunnen", "井戸"],
  ["fountain", "springbrunnen", "brunnen", "噴水"],
  ["inn", "tavern", "pub", "gasthaus", "gasthof", "wirtshaus", "taverne", "kneipe", "宿", "宿屋", "酒場"],
  ["hotel", "ホテル"],
  ["church", "kirche", "教会"],
  ["chapel", "kapelle", "礼拝堂"],
  ["temple", "shrine", "tempel", "schrein", "寺", "神社"],
  ["bakery", "bakehouse", "bäckerei", "baeckerei", "パン屋"],
  ["smithy", "forge", "blacksmith", "schmiede", "鍛冶屋"],
  ["farm", "farmhouse", "bauernhof", "hof", "農場"],
  ["barn", "scheune", "納屋"],
  ["stable", "stall", "厩舎"],
  ["mill", "mühle", "muehle", "水車小屋"],
  ["hut", "cabin", "hütte", "huette", "小屋"],
  ["tower", "turm", "塔"],
  ["castle", "palace", "burg", "schloss", "城"],
  ["school", "schule", "学校"],
  ["library", "bibliothek", "bücherei", "buecherei", "図書館"],
  ["town hall", "townhall", "rathaus", "役場"],
  ["square", "plaza", "platz", "広場"],
  ["park", "garden", "garten", "公園", "庭"],
  ["bridge", "brücke", "bruecke", "橋"],
  ["harbor", "port", "hafen", "港"],
  ["dock", "pier", "jetty", "wharf", "anleger", "steg", "桟橋"],
  ["lighthouse", "leuchtturm", "灯台"],
  ["clinic", "hospital", "doctor", "klinik", "krankenhaus", "arzt", "病院"],
  ["workshop", "werkstatt", "工房"],
  ["cave", "höhle", "hoehle", "洞窟"],
];

/**
 * Returns the words that mean the same place as a search word, in the languages the lists know.
 *
 * @remarks
 * A word with several meanings yields all of them: German `Brunnen` is a well and a fountain, `Stall` a market stall
 * and a stable.
 *
 * @example
 * ```ts
 * wordsLike("Haus"); // ["house", "home", "haus", "heim", "wohnhaus", "家"]
 * wordsLike("oak");  // []
 * ```
 *
 * @param word - the search word, as typed
 * @returns the words of its meaning, itself among them, or empty when the lists do not know it
 */
export function wordsLike(word: string): readonly string[] {
  const wanted = word.trim().toLowerCase();
  if (wanted === "") {
    return [];
  }
  const found = new Set<string>();
  for (const meaning of SAME_PLACE) {
    if (meaning.includes(wanted)) {
      for (const word of meaning) {
        found.add(word);
      }
    }
  }
  return [...found];
}
