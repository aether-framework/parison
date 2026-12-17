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
 * What a step does, in words.
 *
 * @packageDocumentation
 */

import type { SceneStepJson, StepKindJson } from "../api.ts";
import { isObject } from "./document.ts";

/**
 * Picks the words of a language.
 *
 * @param words - the text by language tag
 * @param language - the tag
 * @returns the words, in English when the language has none
 */
export function inLanguage(words: Readonly<Record<string, string>>, language: string): string {
  return words[language] ?? words[language.split("-")[0] ?? ""] ?? words.en ?? "";
}

/**
 * Returns the sentence of a step with its fields filled in. When a field cannot be said in a word, such as a place on a
 * map, it returns the kind's name with whoever does it.
 *
 * @param step - the step
 * @param kind - its kind
 * @param language - the language people read
 * @param nameOf - names a member of the cast by its id, or the narrator for nobody
 * @returns the sentence
 */
export function sentenceOf(step: SceneStepJson, kind: StepKindJson, language: string, nameOf: (member: unknown) => string): string {
  const data = isObject(step.step?.data) ? step.step.data : {};
  const fields = isObject(kind.schema) && Array.isArray(kind.schema.fields) ? (kind.schema.fields as unknown[]).filter(isObject) : [];
  const members = new Set(fields.filter((field) => JSON.stringify(field.type).includes("core.cutscene/cast-member")).map((field) => field.id));
  let said = true;
  const sentence = inLanguage(kind.sentence, language).replaceAll(/\{([^{}]+)\}/gu, (_match, name: string) => {
    const value = data[name];
    if (members.has(name)) return nameOf(value);
    if (typeof value === "number") return new Intl.NumberFormat(language).format(value);
    said = false;
    return "";
  });
  if (said) return sentence;
  const title = inLanguage(kind.title, language);
  const who = [...members].map((name) => data[String(name)]).filter((member) => member !== undefined);
  return who.length === 0 ? title : `${who.map(nameOf).join(", ")}: ${title}`;
}
