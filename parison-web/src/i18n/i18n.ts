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
 * The translation setup of the shell: English, German and Japanese, all complete from the start.
 *
 * @remarks
 * The language is the one the user chose before, else the first of the browser's preferred languages Parison
 * speaks, else English. The choice is remembered in the browser and written to the `lang` attribute of the page, so
 * screen readers and line breaking follow it.
 *
 * @packageDocumentation
 */

import i18next from "i18next";
import { initReactI18next } from "react-i18next";

import { de } from "@/i18n/locales/de";
import { en } from "@/i18n/locales/en";
import { ja } from "@/i18n/locales/ja";

/**
 * A language the shell speaks.
 */
export interface Language {
  /** The BCP 47 code, for example `de`. */
  code: string;
  /** The name of the language in that language, for example `Deutsch`. */
  name: string;
  /**
   * Whether a native speaker has reviewed the texts of this language.
   *
   * @remarks
   * A language that is not reviewed was translated by machine. Every interface language picker then marks it as
   * machine-translated and explains what that means, and the language menu shows the mark beside the current language
   * while it is chosen. Set it to `true` once a native speaker has gone through the catalog, and the mark goes away
   * everywhere.
   */
  readonly reviewed: boolean;
}

/**
 * The languages the shell speaks, in the order the language menu lists them.
 */
export const LANGUAGES: readonly Language[] = [
  { code: "en", name: "English", reviewed: true },
  { code: "de", name: "Deutsch", reviewed: true },
  { code: "ja", name: "日本語", reviewed: false },
];

/**
 * Tells whether a language of the shell was translated by machine and not yet reviewed by a native speaker.
 *
 * @param code - the BCP 47 code of the language
 * @returns `true` for a language in {@link LANGUAGES} whose {@link Language.reviewed} flag is `false`, else `false`
 */
export function isMachineTranslated(code: string | undefined): boolean {
  return LANGUAGES.some((language) => language.code === code && !language.reviewed);
}

/** The browser storage key of the chosen language. */
const STORAGE_KEY = "parison.language";

/**
 * Picks the language to start with.
 *
 * @returns the code of a language in {@link LANGUAGES}
 */
function initialLanguage(): string {
  const known = new Set(LANGUAGES.map((language) => language.code));
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    if (stored !== null && known.has(stored)) {
      return stored;
    }
  } catch {
    // Storage can be blocked; the browser's preference decides then.
  }
  for (const preferred of navigator.languages) {
    const base = preferred.toLowerCase().split("-")[0] ?? "";
    if (known.has(base)) {
      return base;
    }
  }
  return "en";
}

/**
 * Switches the language of the shell and remembers the choice.
 *
 * @param code - the code of a language in {@link LANGUAGES}
 * @returns when the texts are switched
 */
export async function changeLanguage(code: string): Promise<void> {
  try {
    window.localStorage.setItem(STORAGE_KEY, code);
  } catch {
    // Without storage the choice lasts until the page is reloaded.
  }
  await i18next.changeLanguage(code);
}

i18next.on("languageChanged", (code) => {
  document.documentElement.lang = code;
});

// The catalogs are bundled, so initialization completes synchronously and no screen renders without texts.
void i18next.use(initReactI18next).init({
  resources: { en: { translation: en }, de: { translation: de }, ja: { translation: ja } },
  lng: initialLanguage(),
  fallbackLng: "en",
  interpolation: { escapeValue: false },
  returnNull: false,
});
document.documentElement.lang = i18next.language;

export default i18next;
