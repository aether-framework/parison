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
 * The colors of threads: a thread stores the key of one, and the screen decides how it looks by day and by night.
 *
 * @packageDocumentation
 */

/** The keys, in the order new threads take them. */
export const THREAD_COLORS = ["coral", "sky", "ochre", "violet", "teal", "rose", "indigo", "stone"] as const;

/** The key of a color of the palette. */
export type ThreadColor = (typeof THREAD_COLORS)[number];

/**
 * Finds the color a thread shows.
 *
 * @param key - what the thread stores; may be empty or of a newer version
 * @returns the key of a color there is; `stone` for any other
 */
export function threadColor(key: string): ThreadColor {
  return THREAD_COLORS.find((color) => color === key) ?? "stone";
}

/**
 * Chooses the color of a new thread: the first nobody has, then the one fewest have.
 *
 * @param used - the keys the threads of the story store
 * @returns the key
 */
export function nextColor(used: readonly string[]): ThreadColor {
  const counts = THREAD_COLORS.map((color) => used.filter((key) => key === color).length);
  return THREAD_COLORS[counts.indexOf(Math.min(...counts))] ?? "stone";
}

/**
 * Returns the class that fills an element with a color; the module's stylesheet has one for each key.
 *
 * @param key - what the thread stores
 * @returns the class
 */
export function threadFill(key: string): string {
  return `story-thread-${threadColor(key)}`;
}
