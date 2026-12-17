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
 * The rule for showing a problem's message in the person's language.
 *
 * @packageDocumentation
 */

/**
 * Picks the message that fits a language best: the translation for the tag as given, ignoring case, then for the tag
 * with its last subtag removed, down to the bare language, and the source's own message when nothing fits.
 *
 * @example
 * ```ts
 * messageIn("Points to Mira.", { de: "Verweist auf Mira." }, "de-AT"); // "Verweist auf Mira."
 * ```
 *
 * @param message - the message as its source wrote it, usually in English
 * @param translations - the message in other languages, by BCP 47 tag; absent when it is not translated
 * @param language - the tag of the language the person chose, such as `de`
 * @returns the message to show
 */
export function messageIn(message: string, translations: Readonly<Record<string, string>> | null | undefined, language: string): string {
  if (translations === null || translations === undefined) {
    return message;
  }
  const entries = Object.entries(translations);
  let candidate = language.toLowerCase();
  while (candidate !== "") {
    const found = entries.find(([tag]) => tag.toLowerCase() === candidate);
    if (found !== undefined) {
      return found[1];
    }
    const cut = candidate.lastIndexOf("-");
    candidate = cut < 0 ? "" : candidate.slice(0, cut);
  }
  return message;
}
