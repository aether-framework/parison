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
 * The languages offered when a language is added to a table.
 *
 * @packageDocumentation
 */

import { isValidLocale } from "../table.ts";

/**
 * The language tags offered first: the languages games are most often localized into, with the regional and script
 * variants that differ in practice. Any other well-formed tag can be typed.
 */
export const COMMON_LANGUAGES: readonly string[] = Object.freeze([
  "en", "en-GB", "en-US", "de", "fr", "fr-CA", "es", "es-419", "it", "pt", "pt-BR", "nl", "sv", "da", "nb", "fi",
  "pl", "cs", "sk", "hu", "ro", "bg", "hr", "sr", "sl", "el", "tr", "ru", "uk", "ar", "he", "fa", "hi", "bn", "th",
  "vi", "id", "ms", "fil", "ja", "ko", "zh-Hans", "zh-Hant", "zh-CN", "zh-TW", "zh-HK",
]);

/**
 * Reads a typed text as a language tag, for the language field's free entry.
 *
 * @remarks
 * Blanks around the text are ignored and the language subtag is written in lower case, the way tables store it, so
 * `PT-BR` becomes `pt-BR`. Anything that is still not a valid locale is refused.
 *
 * @example
 * ```ts
 * typedLanguage(" pt-BR "); // "pt-BR"
 * typedLanguage("DE");      // "de"
 * typedLanguage("German");  // null
 * ```
 *
 * @param text - what was typed
 * @returns the tag, or `null` if the text is not one
 */
export function typedLanguage(text: string): string | null {
  const trimmed = text.trim();
  const dash = trimmed.indexOf("-");
  const tag = dash < 0 ? trimmed.toLowerCase() : trimmed.slice(0, dash).toLowerCase() + trimmed.slice(dash);
  return isValidLocale(tag) ? tag : null;
}
