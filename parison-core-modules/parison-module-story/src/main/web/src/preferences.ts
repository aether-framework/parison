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
 * What a person likes to see when they open the story's graph.
 *
 * @packageDocumentation
 */

import { definePreferences, preference } from "@parison/module-sdk";

/** Where a person left the graph's picture: how far it is moved and how large it is. */
export interface RememberedCamera {
  /** How far the picture is moved to the right, in pixels. */
  readonly x: number;
  /** How far the picture is moved down, in pixels. */
  readonly y: number;
  /** How large it is; 1 is its own size. */
  readonly zoom: number;
}

/**
 * Reads where a person left the picture, as stored.
 *
 * @param raw - the stored value
 * @returns the place, `null` for none, or `undefined` for a value that is no place
 */
export function readCamera(raw: unknown): RememberedCamera | null | undefined {
  if (raw === null) return null;
  if (typeof raw !== "object" || Array.isArray(raw)) return undefined;
  const { x, y, zoom } = raw as Record<string, unknown>;
  const fine = (value: unknown, bound: number): value is number => typeof value === "number" && Number.isFinite(value) && Math.abs(value) <= bound;
  return fine(x, 1e6) && fine(y, 1e6) && fine(zoom, 2) && zoom >= 0.2 ? { x, y, zoom } : undefined;
}

/** The preferences of the Story module. */
export const preferences = definePreferences("core.story", {
  graphRows: preference.choice(["threads", "people"], { scope: "person", default: "threads", control: "none" }),
  graphShape: preference.choice(["picture", "list"], { scope: "person", default: "picture", control: "none" }),
  graphView: preference.json<RememberedCamera | null>(readCamera, { scope: "document", default: null }),
});
