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
 * The tests a condition is made of as the editor offers them: the built-in ones of the world, with the parameters a
 * new one starts with, and the ones other modules describe.
 *
 * @packageDocumentation
 */

import type { Field, FieldSchema, FieldType } from "@parison/module-sdk";

import type { ConditionTermId, LocalizedTextJson, TermConditionJson, WorldSettingsJson } from "../api.ts";
import { MINUTES_PER_DAY, onGameDay } from "../model/time.ts";

/** The world's own tests, by id. */
export const BUILT_IN = {
  time: "core.world/time",
  weekday: "core.world/weekday",
  period: "core.world/period",
  periodDay: "core.world/period-day",
  flag: "core.world/flag",
  variable: "core.world/variable",
  at: "core.world/at",
} as const satisfies Record<string, ConditionTermId>;

/** The kind of one of the world's own tests. */
export type BuiltInKind = keyof typeof BUILT_IN;

/** The ids of the world's own tests, for telling them apart from contributed ones. */
const BUILT_IN_IDS: ReadonlySet<string> = new Set(Object.values(BUILT_IN));

/**
 * Returns the kind of one of the world's own tests, or `null` for any other.
 *
 * @param term - the term id
 * @returns the kind, or `null`
 */
export function builtInKind(term: string): BuiltInKind | null {
  if (!BUILT_IN_IDS.has(term)) {
    return null;
  }
  const entry = Object.entries(BUILT_IN).find(([, id]) => id === term);
  return (entry?.[0] as BuiltInKind | undefined) ?? null;
}

/** A test another module describes at `core.world/condition-terms@1`. */
export interface ContributedTerm {
  /** The term id, `<contributor>/<name>`. */
  readonly id: ConditionTermId;
  /** Its name, in every language its module wrote. */
  readonly title: LocalizedTextJson;
  /** The parameters it takes, or `null` when its module describes them in a form this editor cannot read. */
  readonly parameters: FieldSchema | null;
}

/**
 * Returns the value a parameter starts with when its test is added: its default, else for a mandatory one the empty
 * value of its kind, so the stored test names every parameter it needs and its form shows them.
 *
 * @param field - the parameter
 * @returns the value, or `undefined` for a kind that has no empty value
 */
function emptyOf(field: Field): unknown {
  const type: FieldType = field.type;
  switch (type.kind) {
    case "int":
    case "float":
      return field.min ?? 0;
    case "choice":
      return type.options[0];
    case "text":
    case "multiline":
    case "color":
      return "";
    case "bool":
      return false;
    case "flags":
    case "list":
      return [];
    case "group":
      return startParams(type.fields);
    default:
      return undefined;
  }
}

/**
 * Returns the values parameters start with: each default, and an empty value for each mandatory one without a
 * default.
 *
 * @param fields - the parameters
 * @returns the values by parameter id
 */
function startParams(fields: readonly Field[]): Record<string, unknown> {
  const params: Record<string, unknown> = {};
  for (const field of fields) {
    const start = field.defaultValue !== undefined ? field.defaultValue : field.mandatory ? emptyOf(field) : undefined;
    if (start !== undefined) {
      params[field.id] = start;
    }
  }
  return params;
}

/**
 * Returns the test a new row of a contributed kind starts as: every default, and a value for every mandatory
 * parameter, so it is never stored without the parameters it needs.
 *
 * @param term - the contributed kind
 * @param subject - the subject it asks about
 * @returns the term
 */
export function newContributedTerm(term: ContributedTerm, subject: TermConditionJson["subject"]): TermConditionJson {
  return { term: term.id, subject, params: term.parameters === null ? {} : startParams(term.parameters.fields) };
}

/**
 * Returns the text of a localized text in a language: its translation, else its text.
 *
 * @param text - the text
 * @param language - the language tag, such as `de` or `de-AT`
 * @returns the words
 */
export function localized(text: LocalizedTextJson, language: string): string {
  const translations = text.translations ?? {};
  return translations[language] ?? translations[language.split("-")[0] ?? language] ?? text.text;
}

/**
 * Returns the test a new row of a kind starts as.
 *
 * @param kind - the kind
 * @param settings - the world settings
 * @param worldId - the world document's id, or `null` when there is none
 * @param subject - the subject a place test asks about
 * @returns the term
 */
export function newTerm(kind: BuiltInKind, settings: WorldSettingsJson, worldId: string | null, subject: TermConditionJson["subject"]): TermConditionJson {
  const window = settings.calendar.day;
  const term = (params?: Record<string, unknown>): TermConditionJson =>
    params === undefined ? { term: BUILT_IN[kind], subject: "here" } : { term: BUILT_IN[kind], subject: "here", params };
  switch (kind) {
    case "time": {
      const from = onGameDay(window, 18 * 60);
      const to = from < window.end ? window.end : from + 60;
      return term({ from, to: to === from ? (from + 60) % (2 * MINUTES_PER_DAY) : to });
    }
    case "weekday":
      return term({ weekdays: [] });
    case "period":
      return term({ periods: [] });
    case "periodDay":
      return term({ from: 1, to: 1 });
    case "flag": {
      const flag = settings.flags[0];
      return flag === undefined || worldId === null ? term() : term({ flag: { world: { document: worldId }, flag: flag.id } });
    }
    case "variable": {
      const variable = settings.variables[0];
      if (variable === undefined || worldId === null) {
        return term();
      }
      return term({ variable: { world: { document: worldId }, variable: variable.id }, comparison: "equals", value: variable.start });
    }
    case "at":
      return { term: BUILT_IN.at, subject };
  }
}
