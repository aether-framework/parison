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
 * How the shell names a language a person works or reads in, the same wherever it is chosen: in the onboarding, when
 * a project is created, and when a language is suggested for someone added to a project.
 *
 * @packageDocumentation
 */

/**
 * Names a language in a language, falling back to its tag where the browser cannot name it, as the kit's
 * `languageName` does; repeated here so the rules can be tested without the kit's components.
 *
 * @param tag - the language tag
 * @param language - the language to name it in
 * @returns the name, or `tag`
 */
function nameIn(tag: string, language: string): string {
  try {
    return new Intl.DisplayNames([language], { type: "language", fallback: "code" }).of(tag) ?? tag;
  } catch {
    return tag;
  }
}

/**
 * A language's names: its own, which the people who speak it recognize at a glance, and the interface's when that
 * differs.
 */
export interface LanguageNames {
  /** The language's name in itself, such as "Deutsch" or "日本語"; mark it with the language's tag. */
  readonly own: string;
  /** The name in the interface's language, such as "German"; `undefined` when it is the same as {@link own}. */
  readonly local: string | undefined;
}

/**
 * Names a language as the shell shows it where someone picks it: its own name first, the interface's name after it.
 *
 * @example
 * ```ts
 * languageNames("de", "en"); // { own: "Deutsch", local: "German" }
 * languageNames("en", "en"); // { own: "English", local: undefined }
 * ```
 *
 * @param tag - the language tag
 * @param ui - the interface language
 * @returns the names
 */
export function languageNames(tag: string, ui: string): LanguageNames {
  const own = nameIn(tag, tag);
  const local = nameIn(tag, ui);
  return { own, local: local === own ? undefined : local };
}

/**
 * Names a language in one line, for a list that holds only text: its own name, and the interface's in brackets when it
 * differs, in the brackets of the interface's script.
 *
 * @example
 * ```ts
 * languageLabel("de", "en"); // "Deutsch (German)"
 * languageLabel("de", "ja"); // "Deutsch（ドイツ語）"
 * languageLabel("en", "en"); // "English"
 * ```
 *
 * @param tag - the language tag
 * @param ui - the interface language
 * @returns the line
 */
export function languageLabel(tag: string, ui: string): string {
  const { own, local } = languageNames(tag, ui);
  if (local === undefined) {
    return own;
  }
  return /^(ja|zh|ko)\b/.test(ui) ? `${own}（${local}）` : `${own} (${local})`;
}
