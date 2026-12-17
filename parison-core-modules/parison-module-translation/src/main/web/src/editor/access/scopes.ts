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
 * Which languages a change of a translation table touches, the browser's side of the module's `language` scope: a
 * project can let a person (or an agent) change only some languages, and the view shows the others read-only before
 * the server would refuse a change there.
 *
 * @remarks
 * Kept free of React and the UI kit, so the document type and the Node tests can load it.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "@parison/module-sdk";

/**
 * The id of the scope a project narrows translation tables by: the languages a person may change.
 */
export const LANGUAGE_SCOPE = "language";

/**
 * The value that stands for the scope as a whole: no rule lists it, so a change that touches it is allowed only to
 * someone no rule about languages narrows, even one that lists every language of the table.
 */
export const WHOLE_LANGUAGE_SCOPE = "*";

/** Touches the languages as a whole. */
const WHOLE: Readonly<Record<string, readonly string[]>> = Object.freeze({ [LANGUAGE_SCOPE]: Object.freeze([WHOLE_LANGUAGE_SCOPE]) });

/** Touches no language. */
const NONE: Readonly<Record<string, readonly string[]>> = Object.freeze({});

/**
 * Names the languages a change at a place of a table touches; `DocumentOptions.scopes` of the table type, the mirror of
 * the module's scope resolver on the server.
 *
 * @remarks
 * A text, and every field of it, touches its language alone. The earlier source texts touch none: they follow the
 * source's texts. Everything else belongs to every language of a string or of the table and touches the languages as
 * a whole ({@link WHOLE_LANGUAGE_SCOPE}): a string added or removed, its key, note, speaker or maximum length, all of
 * its texts at once, the list of languages, the source language and the table. Only someone no language rule narrows
 * may change those, because a key renamed or a length limit set changes the game in every language.
 *
 * @example
 * ```ts
 * tableScopes(["entries", { id }, "texts", "ja", "text"]); // { language: ["ja"] }
 * tableScopes(["entries", { id }, "key"]);                 // { language: ["*"] }
 * tableScopes(["entries", { id }, "earlierSources"]);      // {}
 * ```
 *
 * @param path - the place, with `{ id }` segments into the strings
 * @returns the languages per scope id
 */
export function tableScopes(path: JsonPath): Readonly<Record<string, readonly string[]>> {
  const [first, second, third, fourth] = path;
  if (first === "entries" && second !== undefined && third === "texts" && typeof fourth === "string") {
    return { [LANGUAGE_SCOPE]: [fourth] };
  }
  if (first === "entries" && second !== undefined && third === "earlierSources") {
    return NONE;
  }
  return WHOLE;
}
