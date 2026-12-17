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
 * Adds the name of a character to an answer without taking anything from it.
 *
 * @packageDocumentation
 */

import { names } from "../cast/people.ts";

/**
 * Adds a name to an answer.
 *
 * @param text - the answer so far
 * @param name - the name
 * @returns the answer with the name on a line of its own; the same text if it names them already
 */
export function withName(text: string, name: string): string {
  if (names(text, name)) return text;
  return text.trim() === "" ? name : `${text.trimEnd()}\n${name}`;
}
