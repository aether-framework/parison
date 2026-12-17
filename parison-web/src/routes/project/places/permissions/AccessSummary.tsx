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
 * The plain-language answer to "what can this person do here?": the role, then the project's modules grouped by what
 * the person does with them.
 *
 * @packageDocumentation
 */

import { languageName } from "@parison/ui";
import { Eye, EyeOff, Pencil, type LucideIcon } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { ScopeChoice } from "@/api/permissions";
import type { ModuleLook } from "@/lib/modules";
import { ModuleTile } from "@/routes/project/places/parts";
import type { AccessAnswer, ModuleAnswer, ScopeLimit } from "@/routes/project/places/permissions/answer";

/**
 * The groups of the summary, from the most to the least someone may do; a module changed only in part stands with
 * the modules changed in full, its limit beside its name.
 */
const GROUPS = ["change", "read", "none"] as const;

/**
 * One group of the summary.
 */
export type SummaryGroup = (typeof GROUPS)[number];

/**
 * The mark of each group: a drawn icon, never a color, since none of these is a state of the work.
 */
const MARKS: Readonly<Record<SummaryGroup, LucideIcon>> = { change: Pencil, read: Eye, none: EyeOff };

/**
 * The group a module's answer stands in.
 *
 * @param answer - the module's answer
 * @returns the group
 */
export function groupOf(answer: ModuleAnswer): SummaryGroup {
  return answer.kind === "changeSome" ? "change" : answer.kind;
}

/**
 * Names the values of a scope and the scope itself as people know them.
 */
export interface ScopeNames {
  /**
   * Names a scope.
   *
   * @param module - the module id
   * @param scope - the scope id
   * @returns the scope's title
   */
  readonly scope: (module: string, scope: string) => string;
  /**
   * Names a value of a scope.
   *
   * @param module - the module id
   * @param scope - the scope id
   * @param value - the value
   * @returns the value's name
   */
  readonly value: (module: string, scope: string, value: string) => string;
}

/**
 * Builds the names of scopes and values from the scopes the project's modules declare.
 *
 * @remarks
 * A value the module no longer offers, such as a language taken out of the project, keeps a name: a language tag is
 * named as a language, anything else by its id.
 *
 * @param choices - the scopes with their values, as the server lists them
 * @param language - the interface language, as a BCP 47 tag
 * @returns the names
 */
export function scopeNames(choices: readonly ScopeChoice[], language: string): ScopeNames {
  const find = (module: string, scope: string): ScopeChoice | undefined =>
    choices.find((choice) => choice.module === module && choice.scope === scope);
  return {
    scope: (module, scope) => find(module, scope)?.title ?? scope,
    value: (module, scope, value) =>
      find(module, scope)?.values.find((choice) => choice.id === value)?.displayName
        ?? (scope === "language" ? languageName(value, language) : value),
  };
}

/**
 * The properties of {@link AccessSummary}.
 */
export interface AccessSummaryProps {
  /** The answer, read from the server's. */
  readonly answer: AccessAnswer;
  /** The sentence that names the role, already translated. */
  readonly lead: string;
  /** How each module is shown. */
  readonly look: (module: string) => ModuleLook;
  /** The names of scopes and their values. */
  readonly names: ScopeNames;
}

/**
 * Says what someone may do in the project, module by module, as the server answered it.
 *
 * @remarks
 * The modules stand in three groups, each a drawn mark and a verb: changes, only reads, does not see. A module changed only for some values carries them beside its name ("Translation, only Japanese and German").
 * Owners and administrators get one sentence instead, since no rule narrows them. The summary is a live region, so a
 * rule changed beside it is heard as the new answer once the server has given it.
 *
 * @param props - the answer, its lead sentence, the modules' looks and the scope names
 * @returns the summary
 */
export function AccessSummary({ answer, lead, look, names }: AccessSummaryProps): ReactElement {
  const { t, i18n } = useTranslation();
  const list = (values: readonly string[]): string => new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(values);
  const limitText = (module: string, limits: readonly ScopeLimit[]): string =>
    limits.map((limit) => {
      const values = list(limit.values.map((value) => names.value(module, limit.scope, value)));
      return limits.length === 1 ? t("permissions.can.only", { values }) : t("permissions.can.onlyScope", { scope: names.scope(module, limit.scope), values });
    }).join("; ");
  return (
    <div className="flex flex-col gap-3" aria-live="polite">
      <p className="text-ui text-pretty">{lead}</p>
      {answer.modules.length === 0 ? <p className="text-ui text-pretty text-text-secondary">{t("permissions.can.noModules")}</p> : null}
      {answer.exempt || answer.modules.length === 0 ? null : (
        <dl className="flex flex-col gap-2">
          {GROUPS.map((group) => {
            const members = answer.modules.filter((module) => groupOf(module) === group);
            if (members.length === 0) {
              return null;
            }
            const Mark = MARKS[group];
            return (
              <div key={group} data-group={group} className="flex flex-wrap items-baseline gap-x-4 gap-y-1">
                <dt className="flex w-44 shrink-0 items-center gap-2 text-ui text-text-secondary">
                  <Mark aria-hidden className="size-3.5 shrink-0 translate-y-px" />
                  {t(`permissions.can.kinds.${group}`)}
                </dt>
                <dd className="min-w-0 flex-1 basis-56">
                  <ul className="flex flex-wrap gap-x-4 gap-y-1.5">
                    {members.map((module) => {
                      const shown = look(module.module);
                      return (
                        <li key={module.module} data-module={module.module} className="flex min-w-0 items-center gap-2">
                          <ModuleTile icon={shown.icon} color={shown.color} />
                          <span className="text-ui font-medium">{shown.name}</span>
                          {module.limits.length === 0 ? null : (
                            <span className="text-ui text-pretty text-text-secondary">{limitText(module.module, module.limits)}</span>
                          )}
                        </li>
                      );
                    })}
                  </ul>
                </dd>
              </div>
            );
          })}
        </dl>
      )}
    </div>
  );
}
