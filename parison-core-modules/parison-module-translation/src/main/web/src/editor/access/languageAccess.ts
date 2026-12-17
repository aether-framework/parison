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
 * Which languages of a table the signed-in person may change now, and how the view says why the others are read-only.
 *
 * @packageDocumentation
 */

import { useMemo } from "react";

import { mayChange, useEffectiveAccess } from "@parison/module-sdk";

import { messages } from "../../messages.ts";
import { MODULE_ID, displayLanguage } from "../document.ts";
import { LANGUAGE_SCOPE } from "./scopes.ts";

/**
 * What the person may change in the table's languages, as the view asks it per column and per text.
 */
export interface LanguageAccess {
  /**
   * Tells whether the person may change the texts of a language now: the document can be edited, the module is not
   * narrowed to reading, and a rule about languages, if any, lists this one.
   *
   * @param locale - the language's tag
   * @returns `true` when the server would accept a change of its texts
   */
  readonly mayChange: (locale: string) => boolean;
  /** The languages a rule lets the person change, or `null` when no rule narrows them. */
  readonly allowed: readonly string[] | null;
}

/**
 * Returns which languages the signed-in person may change in the view's table; the component re-renders when a rule
 * changes.
 *
 * @remarks
 * Scopes narrow changes, never reading: every language stays visible, those the person may not change are shown
 * read-only with {@link scopeReason}. A text the server refused anyway (the rule changed while the person typed) is held
 * as a refused conflict by the document and is not part of this answer.
 *
 * @param canEdit - whether the document can be edited at all, `useDocument(...).canEdit`
 * @returns the access
 */
export function useLanguageAccess(canEdit: boolean): LanguageAccess {
  const access = useEffectiveAccess();
  return useMemo((): LanguageAccess => {
    const module = access.modules[MODULE_ID];
    const allowed = module?.access === "CHANGE" ? (module.scopes[LANGUAGE_SCOPE] ?? null) : null;
    return {
      mayChange: (locale) => mayChange(access, canEdit, MODULE_ID, { [LANGUAGE_SCOPE]: [locale] }),
      allowed,
    };
  }, [access, canEdit]);
}

/**
 * Says in one sentence why a language is read-only for the person and what to do about it.
 *
 * @param t - the module's translate function
 * @param allowed - the languages the person may change, as {@link LanguageAccess.allowed} names them
 * @param uiLanguage - the interface language
 * @returns the sentence, such as "You may change only Japanese in this table. To change more, ask a project owner."
 */
export function scopeReason(t: ReturnType<typeof messages.useT>, allowed: readonly string[], uiLanguage: string): string {
  if (allowed.length === 0) {
    return t("agents.scope.reasonNone");
  }
  const names = allowed.map((tag) => displayLanguage(tag, uiLanguage));
  const languages = typeof Intl.ListFormat === "function" ? new Intl.ListFormat(uiLanguage, { type: "conjunction" }).format(names) : names.join(", ");
  return t("agents.scope.reason", { languages, count: allowed.length });
}
