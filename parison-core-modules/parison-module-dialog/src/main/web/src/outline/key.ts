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
 * The key a game knows a conversation by.
 *
 * @packageDocumentation
 */

/** The longest key a conversation is given by its name. */
const MOST_KEY = 60;

/**
 * Makes the key of a conversation from its name.
 *
 * @param name - the name
 * @returns the key; empty when the name has no letter
 */
export function keyOf(name: string): string {
  return name
    .toLocaleLowerCase("en")
    .replace(/[^\p{L}\p{N}]+/gu, "_")
    .replace(/^_|_$/g, "")
    .slice(0, MOST_KEY);
}
