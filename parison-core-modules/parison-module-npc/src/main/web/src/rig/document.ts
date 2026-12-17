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
 * The rig document type: how its content is read and how two people's changes to it are merged.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { ArrayMatch, DocumentTypeRef, JsonPath } from "@parison/module-sdk";

import type { RigJson } from "../appearance/compose/compose.ts";

/** The lists of a rig whose elements are known by their key. */
const KEYED = new Set(["directions", "animations", "bodyTypes", "slots", "palettes"]);

/**
 * Says how the lists of a rig are matched when two people change it at once: directions, animations, bodies, slots
 * and palettes by their key, so a rename on one side and a new element on the other both stay; everything else by
 * the default rule (parts and rules by their id).
 *
 * @param path - the place of the list
 * @returns how to match it, or `undefined` for the default rule
 */
export function rigMatchArray(path: JsonPath): ArrayMatch | undefined {
  const last = path.at(-1);
  return path.length === 1 && typeof last === "string" && KEYED.has(last) ? { key: "key" } : undefined;
}

/**
 * Reads a rig's content as stored, filling a list that is missing with an empty one and keeping every property it
 * does not know.
 *
 * @param content - the stored content
 * @returns the rig
 * @throws TypeError when the content is not an object
 */
export function parseRig(content: unknown): RigJson {
  if (typeof content !== "object" || content === null || Array.isArray(content)) throw new TypeError("A rig is an object.");
  const raw = content as Record<string, unknown>;
  const list = (name: string): unknown[] => (Array.isArray(raw[name]) ? (raw[name] as unknown[]) : []);
  const number = (name: string, fallback: number): number => (typeof raw[name] === "number" ? (raw[name] as number) : fallback);
  const frameWidth = number("frameWidth", 32);
  const frameHeight = number("frameHeight", 32);
  const foot = typeof raw.foot === "object" && raw.foot !== null ? raw.foot : { x: Math.floor(frameWidth / 2), y: frameHeight - 1, width: 1, height: 1 };
  return {
    ...raw,
    frameWidth,
    frameHeight,
    columns: number("columns", 1),
    foot,
    directions: list("directions"),
    animations: list("animations"),
    bodyTypes: list("bodyTypes"),
    slots: list("slots"),
    parts: list("parts"),
    rules: list("rules"),
    palettes: list("palettes"),
  } as RigJson;
}

/** The rig document: a character's frames, animations and look slots. */
export const RIG_DOCUMENT: DocumentTypeRef<RigJson> = documentType<RigJson>("core.npc", "rig", { parse: parseRig, matchArray: rigMatchArray });
