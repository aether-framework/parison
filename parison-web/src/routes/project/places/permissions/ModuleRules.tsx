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
 * The pickers that narrow one membership or one team role: per module how far it goes, and for a module with scopes,
 * which values it may change.
 *
 * @packageDocumentation
 */

import type { ModuleAccess } from "@parison/module-sdk";
import { Checkbox, Select, type SelectOption } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { setModuleAccess, setScopeValues, type ProjectRules, type RuleTarget, type ScopeChoice } from "@/api/permissions";
import { hasRole, type Role } from "@/api/types";
import type { ModuleLook } from "@/lib/modules";
import { ModuleTile } from "@/routes/project/places/parts";
import type { ScopeNames } from "@/routes/project/places/permissions/AccessSummary";
import { moduleRuleOf, scopeRulesOf } from "@/routes/project/places/permissions/answer";

/**
 * Runs one change against the server, one at a time, and refreshes what it touched.
 *
 * @param key - names the change while it runs
 * @param action - the change
 * @param after - what follows its success
 */
export type RunChange = (key: string, action: () => Promise<unknown>, after?: () => void) => void;

/**
 * The properties of {@link ModuleRules}.
 */
export interface ModuleRulesProps {
  /** The project id. */
  readonly projectId: string;
  /** Whose rules: the member or the team. */
  readonly target: RuleTarget;
  /** The role of the way the rules narrow: the member's own role, or the team's. */
  readonly role: Role;
  /** The name the labels speak of: the member's or "the team". */
  readonly name: string;
  /** The ids of the modules the project has turned on, in the project's order. */
  readonly modules: readonly string[];
  /** The project's rules. */
  readonly rules: ProjectRules;
  /** The scopes the project's modules declare, with their values. */
  readonly choices: readonly ScopeChoice[];
  /** How each module is shown. */
  readonly look: (module: string) => ModuleLook;
  /** The names of scopes and their values. */
  readonly names: ScopeNames;
  /** Why the pickers cannot be used now, while a change runs; `undefined` when they can. */
  readonly busy: string | undefined;
  /** Runs a change. */
  readonly run: RunChange;
}

/**
 * One row per module of the project, each with how far the way goes in it, and under a module that is changed and
 * declares scopes, the values it may change.
 *
 * @remarks
 * A role that changes documents gets three choices (can change, can only read, can't see); a role that only reads gets
 * two (can see, can't see), since a read-only rule would change nothing for it. "Can change" and "can see" remove the
 * rule, so the role decides alone. A module change is saved at once and can be undone from its toast; the summary
 * beside the pickers then shows the server's new answer.
 *
 * @param props - the way, the project's modules, rules and scopes, and how changes run
 * @returns the rows
 */
export function ModuleRules(props: ModuleRulesProps): ReactElement {
  const { t } = useTranslation();
  const { projectId, target, role, name, modules, rules, look, busy, run } = props;
  const changes = hasRole(role, "EDITOR");
  const options: SelectOption[] = changes
    ? [
        { value: "CHANGE", label: t("permissions.narrow.options.change"), description: t("permissions.narrow.options.changeHint") },
        { value: "READ", label: t("permissions.narrow.options.read"), description: t("permissions.narrow.options.readHint") },
        { value: "NONE", label: t("permissions.narrow.options.none"), description: t("permissions.narrow.options.noneHint") },
      ]
    : [
        { value: "CHANGE", label: t("permissions.narrow.options.see"), description: t("permissions.narrow.options.seeHint") },
        { value: "NONE", label: t("permissions.narrow.options.none"), description: t("permissions.narrow.options.noneHint") },
      ];

  const choose = (module: string, from: ModuleAccess, to: ModuleAccess): void => {
    const moduleName = look(module).name;
    run(`module:${module}`, () => setModuleAccess(projectId, target, module, to), () =>
      toastStore.show({
        kind: "info",
        message: t(`permissions.narrow.changed.${to}`, { name, module: moduleName }),
        action: { label: t("permissions.narrow.undo"), run: () => run(`module:${module}`, () => setModuleAccess(projectId, target, module, from)) },
      }),
    );
  };

  return (
    <ul className="flex flex-col divide-y divide-border/70">
      {modules.map((module) => {
        const shown = look(module);
        const stored = moduleRuleOf(rules, target, module);
        // For a role that only reads, a read-only rule takes nothing away; it shows as "can see".
        const current: ModuleAccess = !changes && stored === "READ" ? "CHANGE" : stored;
        return (
          <li key={module} className="flex flex-col gap-2 py-2">
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
              <div className="flex min-w-0 flex-1 basis-40 items-center gap-2">
                <ModuleTile icon={shown.icon} color={shown.color} />
                <span className="truncate text-ui font-medium">{shown.name}</span>
              </div>
              <Select
                className="h-8 w-44"
                aria-label={t("permissions.narrow.moduleOf", { name, module: shown.name })}
                value={current}
                disabled={busy !== undefined}
                onValueChange={(value) => {
                  if (value !== current) {
                    choose(module, stored, value as ModuleAccess);
                  }
                }}
                options={options}
              />
            </div>
            {changes && current === "CHANGE" ? <ScopeRules {...props} module={module} /> : null}
          </li>
        );
      })}
    </ul>
  );
}

/**
 * The scope pickers of one module: per scope it declares, a box that limits the changes to some values, and the
 * values to choose.
 *
 * @remarks
 * Ticking the limit only opens the values; the first value chosen stores the rule, so opening it never takes anything
 * away by itself. Unticking the limit removes the rule. A value the rule holds that the module no longer offers stays
 * listed, so it can be taken out; so does a rule on a scope the server does not list.
 *
 * @param props - the pickers' properties and the module
 * @returns the scope pickers, or nothing for a module without scopes
 */
function ScopeRules({ projectId, target, name, rules, choices, look, names, busy, run, module }: ModuleRulesProps & { readonly module: string }): ReactElement | null {
  const { t } = useTranslation();
  const stored = scopeRulesOf(rules, target, module);
  // A rule on a scope the module does not list (any more, or not to this server yet) stays visible and can be lifted.
  const declared: ScopeChoice[] = [
    ...choices.filter((choice) => choice.module === module),
    ...Object.keys(stored)
      .filter((scope) => !choices.some((choice) => choice.module === module && choice.scope === scope))
      .map((scope): ScopeChoice => ({ module, scope, title: scope === "language" ? t("permissions.narrow.languages") : scope, values: [] })),
  ];
  if (declared.length === 0) {
    return null;
  }
  return (
    <div className="flex flex-col gap-2 pl-9">
      {declared.map((choice) => (
        <ScopeRule
          key={choice.scope}
          projectId={projectId}
          target={target}
          name={name}
          moduleName={look(module).name}
          choice={choice}
          values={stored[choice.scope] ?? null}
          names={names}
          busy={busy}
          run={run}
        />
      ))}
    </div>
  );
}

/**
 * The limit of one scope: the box, and once ticked, the values.
 *
 * @param props - the way, the scope with its values, the stored values (`null` without a rule) and how changes run
 * @returns the limit
 */
function ScopeRule({
  projectId,
  target,
  name,
  moduleName,
  choice,
  values,
  names,
  busy,
  run,
}: {
  projectId: string;
  target: RuleTarget;
  name: string;
  moduleName: string;
  choice: ScopeChoice;
  values: readonly string[] | null;
  names: ScopeNames;
  busy: string | undefined;
  run: RunChange;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [opened, setOpened] = useState(false);
  const limited = values !== null || opened;
  const chosen = values ?? [];
  const offered = [...choice.values.map((value) => value.id), ...chosen.filter((value) => !choice.values.some((offer) => offer.id === value))];
  const key = `scope:${choice.module}:${choice.scope}`;
  const save = (next: readonly string[] | null): void => run(key, () => setScopeValues(projectId, target, choice.module, choice.scope, next));
  const toggle = (value: string, on: boolean): void => {
    const next = offered.filter((candidate) => (candidate === value ? on : chosen.includes(candidate)));
    save(next);
  };
  const scope = choice.title;
  return (
    <div className="flex flex-col gap-2">
      <div className="flex items-start gap-3">
        <span className="flex h-5 items-center">
          <Checkbox
            id={`${id}-limit`}
            checked={limited}
            disabled={busy !== undefined}
            aria-describedby={`${id}-limit-hint`}
            onCheckedChange={(on) => {
              setOpened(on);
              if (!on && values !== null) {
                save(null);
              }
            }}
          />
        </span>
        <div className="flex min-w-0 flex-col gap-0.5">
          <label htmlFor={`${id}-limit`} className="text-ui">{t("permissions.narrow.limit", { scope })}</label>
          <p id={`${id}-limit-hint`} className="text-caption text-pretty text-text-secondary">{t("permissions.narrow.limitHint", { module: moduleName })}</p>
        </div>
      </div>
      {limited ? (
        <fieldset className="flex flex-col gap-1.5 pl-8">
          <legend className="sr-only">{t("permissions.narrow.values", { scope, name, module: moduleName })}</legend>
          {offered.length === 0 ? (
            <p className="text-ui text-pretty text-text-secondary">{t("permissions.narrow.noValues", { module: moduleName })}</p>
          ) : (
            <ul className="flex flex-wrap gap-x-5 gap-y-1.5">
              {offered.map((value) => (
                <li key={value} className="flex items-center gap-2">
                  <Checkbox
                    id={`${id}-${value}`}
                    checked={chosen.includes(value)}
                    disabled={busy !== undefined}
                    onCheckedChange={(on) => toggle(value, on)}
                  />
                  <label htmlFor={`${id}-${value}`} className="text-ui">{names.value(choice.module, choice.scope, value)}</label>
                </li>
              ))}
            </ul>
          )}
          {values !== null && values.length === 0 ? (
            <p className="text-ui text-pretty text-text-secondary">{t("permissions.narrow.empty", { name, module: moduleName })}</p>
          ) : null}
        </fieldset>
      ) : null}
    </div>
  );
}
