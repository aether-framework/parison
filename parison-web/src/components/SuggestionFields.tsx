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
 * The fields that suggest what a person will do: activities of modules, and a language for an activity done in one
 * language. The Members place, the Add person dialog under Server and a team's page use the same fields.
 *
 * @packageDocumentation
 */

import { Checkbox, Label, Select } from "@parison/ui";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { pickLocalized, type ModuleInfo } from "@/api/types";
import { languageLabel } from "@/lib/languageNames";
import { moduleName } from "@/routes/project/places/parts";

/** The select value that suggests no language. */
const NO_LANGUAGE = "-";

/**
 * An activity a person can be suggested.
 */
export interface SuggestibleActivity {
  /** The answer it is stored as, `<module id>:<activity id>`. */
  readonly value: string;
  /** The activity's name in the interface language. */
  readonly label: string;
  /** The name of its module, to tell activities of several modules apart. */
  readonly module: string;
  /** Whether a person does it in one language at a time, so a language can be suggested with it. */
  readonly perLanguage: boolean;
}

/**
 * Lists the activities of active modules, in module order, for a suggestion.
 *
 * @param modules - the installed modules, once known
 * @param enabled - the ids of the modules to offer, such as those a project turned on; `null` for every active one
 * @param language - the interface language
 * @returns the activities
 */
export function suggestibleActivities(modules: readonly ModuleInfo[] | undefined, enabled: readonly string[] | null, language: string): SuggestibleActivity[] {
  return (modules ?? [])
    .filter((module) => module.id !== null && module.state === "ACTIVE" && (enabled === null || enabled.includes(module.id)))
    .flatMap((module) =>
      (module.activities ?? []).map((activity) => ({
        value: `${module.id ?? ""}:${activity.id}`,
        label: pickLocalized(activity.displayName, language),
        module: moduleName(module, language),
        perLanguage: activity.perLanguage,
      })),
    );
}

/**
 * A suggestion as the fields hold it.
 */
export interface SuggestionValue {
  /** The suggested activities, each `<module id>:<activity id>`. */
  readonly activities: readonly string[];
  /** The suggested language, or `""` for none. */
  readonly language: string;
}

/**
 * The properties of {@link SuggestionFields}.
 */
export interface SuggestionFieldsProps {
  /** The id the fieldset gets, and the prefix of its controls' ids. */
  readonly id: string;
  /** The activities to offer. */
  readonly activities: readonly SuggestibleActivity[];
  /** The languages a language may be suggested from; without any, no language is offered. */
  readonly languages: readonly string[];
  /** The suggestion. */
  readonly value: SuggestionValue;
  /**
   * Called with the changed suggestion.
   *
   * @param next - the suggestion
   */
  readonly onChange: (next: SuggestionValue) => void;
  /**
   * The line that says what a suggestion is, replacing the Members place's.
   *
   * @defaultValue that the person sees it when they start in the project and may change it
   */
  readonly hint?: string;
}

/**
 * Tells whether a suggestion asks for a language: one of its activities is done in one language and there are
 * languages to choose from.
 *
 * @param activities - the activities offered
 * @param languages - the languages offered
 * @param chosen - the suggested activities
 * @returns whether the language select shows
 */
export function suggestionAsksLanguage(activities: readonly SuggestibleActivity[], languages: readonly string[], chosen: readonly string[]): boolean {
  return languages.length > 0 && activities.some((activity) => activity.perLanguage && chosen.includes(activity.value));
}

/**
 * The activities as check boxes and, for an activity done in one language, the language as a select.
 *
 * @param props - the activities, the languages, the suggestion and what changing it does
 * @returns the fieldset
 */
export function SuggestionFields(props: SuggestionFieldsProps): ReactElement {
  const { t, i18n } = useTranslation();
  const { id, activities, languages, value, onChange } = props;
  const severalModules = new Set(activities.map((activity) => activity.module)).size > 1;
  const asksLanguage = suggestionAsksLanguage(activities, languages, value.activities);
  return (
    <fieldset id={id} className="flex flex-col gap-2 rounded-[8px] bg-foreground/[0.04] px-3 py-2.5">
      <legend className="sr-only">{t("members.suggestLegend")}</legend>
      <p className="text-ui text-pretty text-text-secondary">{props.hint ?? t("members.suggestHint")}</p>
      <ul className="flex flex-col gap-1.5">
        {activities.map((activity) => {
          const boxId = `${id}-${activity.value}`;
          return (
            <li key={activity.value} className="flex min-h-6 items-center gap-2">
              <Checkbox
                id={boxId}
                checked={value.activities.includes(activity.value)}
                onCheckedChange={(checked) =>
                  onChange({
                    ...value,
                    activities: checked ? [...value.activities, activity.value] : value.activities.filter((each) => each !== activity.value),
                  })
                }
              />
              <Label htmlFor={boxId} className="text-ui">
                {activity.label}
                {severalModules ? <span className="ms-1.5 text-caption text-muted-foreground">{activity.module}</span> : null}
              </Label>
            </li>
          );
        })}
      </ul>
      {asksLanguage ? (
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-language`} className="text-ui font-medium">
            {t("members.suggestLanguage")}
          </Label>
          <Select
            id={`${id}-language`}
            className="h-9 min-w-48 self-start"
            value={value.language === "" ? NO_LANGUAGE : value.language}
            onValueChange={(next) => onChange({ ...value, language: next === NO_LANGUAGE ? "" : next })}
            options={[
              { value: NO_LANGUAGE, label: t("members.noLanguage") },
              ...languages.map((tag) => ({ value: tag, label: languageLabel(tag, i18n.language) })),
            ]}
          />
        </div>
      ) : null}
    </fieldset>
  );
}
