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
 * The example scene's words and what a copy sends to the server.
 *
 * @packageDocumentation
 */

import words from "./words.json" with { type: "json" };

/** The words of one thing in the example, by language tag. */
export type ByLanguage = Readonly<Record<string, string>>;

/** One person of the example. */
export interface ExamplePerson {
  /** The id in the example's cast: `mira` or `tom`. */
  readonly id: string;
  /** The name by language. */
  readonly name: ByLanguage;
}

/** One step of the example that has words. */
export interface ExampleStep {
  /** The step's id in the scene. */
  readonly id: string;
  /** `line` or `wait`. */
  readonly type: string;
  /** Who speaks; empty for a wait. */
  readonly who: string;
  /** The words by language. */
  readonly says: ByLanguage;
}

/** The example as the browser reads it. */
export interface ExampleWords {
  /** The scene's name by language. */
  readonly scene: ByLanguage;
  /** The name of the map the scene plays on, by language. */
  readonly map: ByLanguage;
  /** The two people. */
  readonly people: readonly ExamplePerson[];
  /** The steps in order. */
  readonly steps: readonly ExampleStep[];
}

/** The example, from the file the server's copy is made from. */
export const EXAMPLE_WORDS: ExampleWords = words as ExampleWords;

/**
 * Picks the words in a language; one the example is not written in gets English.
 *
 * @param by - the words by language
 * @param language - a language tag such as `de` or `ja-JP`
 * @returns the words
 */
export function inLanguage(by: ByLanguage, language: string): string {
  const base = language.split("-")[0]?.toLowerCase() ?? "en";
  return by[base] ?? by["en"] ?? "";
}

