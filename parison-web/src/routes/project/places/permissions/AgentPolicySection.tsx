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
 * The agents section of a project's members place: what every agent in the project is held to, set by its owners.
 *
 * @packageDocumentation
 */

import type { AgentAction } from "@parison/module-sdk";
import { Checkbox, ErrorMessage, Label, Loading, Select, type SelectOption } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Bot } from "lucide-react";
import { useId, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { AGENT_ACTIONS, AGENT_MODES, getAgentPolicy, permissionKeys, setAgentPolicy, type AgentMode, type AgentPolicy } from "@/api/permissions";
import type { Project } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { ReadOnlyNote, Section, useChange } from "@/routes/project/places/parts";

/**
 * The properties of {@link AgentPolicySection}.
 */
export interface AgentPolicySectionProps {
  /** The project. */
  readonly project: Project;
}

/**
 * What agents may do in the project: when their changes wait for a person, which actions they may take, and whether
 * someone other than an agent's person accepts its suggestions.
 *
 * @remarks
 * Every member reads it, as sentences; the project's owners change it. Each choice is saved at once: a change of the
 * mode can be undone from its toast, a box is undone by ticking it back. Reading is always allowed, since an agent has
 * to see what it works on, so its box is ticked and fixed. When the project's agents are switched off, the section
 * says so first; what is set still applies once they are on.
 *
 * @param props - the project
 * @returns the section
 */
export function AgentPolicySection({ project }: AgentPolicySectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const policy = useResource(permissionKeys.agentPolicy(project.id), () => getAgentPolicy(project.id));
  const { change, running, failure } = useChange(permissionKeys.agentPolicy(project.id));
  const owner = project.role === "OWNER";
  const id = useId();
  const verbs = (actions: readonly AgentAction[]): string =>
    new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(
      AGENT_ACTIONS.filter((action) => actions.includes(action)).map((action) => t(`permissions.agentPolicy.verbs.${action}`)),
    );
  const modeLabel = (mode: AgentMode): string => t(`permissions.agentPolicy.modes.${mode}.label`);

  const save = (current: AgentPolicy, next: Partial<Pick<AgentPolicy, "loosestMode" | "actions" | "acceptByOther" | "newWriteTools">>, after?: () => void): void => {
    const body = {
      loosestMode: next.loosestMode ?? current.loosestMode,
      actions: next.actions ?? current.actions,
      acceptByOther: next.acceptByOther ?? current.acceptByOther,
      newWriteTools: next.newWriteTools ?? current.newWriteTools,
    };
    change("policy", () => setAgentPolicy(project.id, body), after);
  };

  let body: ReactElement;
  if (policy.data === undefined) {
    body = policy.status === "error"
      ? <ErrorMessage error={policy.error} onRetry={() => invalidate(permissionKeys.agentPolicy(project.id))} />
      : <Loading />;
  } else if (!owner) {
    const current = policy.data;
    body = (
      <div className="flex flex-col gap-1.5">
        <p className="text-ui text-pretty">
          <span className="font-medium">{modeLabel(current.loosestMode)}.</span>{" "}
          <span className="text-text-secondary">{t(`permissions.agentPolicy.modes.${current.loosestMode}.hint`)}</span>
        </p>
        <p className="text-ui text-pretty">{t("permissions.agentPolicy.mayDo", { actions: verbs(current.actions) })}</p>
        {current.acceptByOther ? <p className="text-ui text-pretty">{t("permissions.agentPolicy.acceptByOtherOn")}</p> : null}
        {current.newWriteTools ? <p className="text-ui text-pretty">{t("permissions.agentPolicy.newWriteToolsOn")}</p> : null}
        <ReadOnlyNote>{t("permissions.agentPolicy.ownersOnly")}</ReadOnlyNote>
      </div>
    );
  } else {
    const current = policy.data;
    const disabled = running !== null;
    const modeOptions: SelectOption[] = AGENT_MODES.map((mode) => ({
      value: mode,
      label: modeLabel(mode),
      description: t(`permissions.agentPolicy.modes.${mode}.hint`),
    }));
    const toggleAction = (action: AgentAction, on: boolean): void => {
      const actions = AGENT_ACTIONS.filter((candidate) => candidate === "READ" || (candidate === action ? on : current.actions.includes(candidate)));
      save(current, { actions });
    };
    body = (
      <div className="flex flex-col gap-5">
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-mode`} className="text-ui font-medium">{t("permissions.agentPolicy.mode")}</Label>
          <Select
            id={`${id}-mode`}
            className="h-9 w-full max-w-sm"
            value={current.loosestMode}
            disabled={disabled}
            aria-describedby={`${id}-mode-hint`}
            onValueChange={(value) => {
              const mode = value as AgentMode;
              if (mode === current.loosestMode) {
                return;
              }
              save(current, { loosestMode: mode }, () =>
                toastStore.show({
                  kind: "info",
                  message: t("permissions.agentPolicy.saved", { project: project.name, mode: modeLabel(mode) }),
                  action: { label: t("permissions.agentPolicy.undo"), run: () => save({ ...current, loosestMode: mode }, { loosestMode: current.loosestMode }) },
                }),
              );
            }}
            options={modeOptions}
          />
          <p id={`${id}-mode-hint`} className="text-ui text-pretty text-text-secondary">{t(`permissions.agentPolicy.modes.${current.loosestMode}.hint`)}</p>
        </div>
        <fieldset className="flex flex-col gap-1">
          <legend className="mb-1 text-ui font-medium">{t("permissions.agentPolicy.actionsTitle")}</legend>
          <ul className="flex flex-col">
            {AGENT_ACTIONS.map((action) => (
              <PolicyBox
                key={action}
                label={t(`permissions.agentPolicy.actions.${action}`)}
                hint={t(`permissions.agentPolicy.actionHints.${action}`)}
                checked={action === "READ" || current.actions.includes(action)}
                disabled={disabled || action === "READ"}
                onChange={(on) => toggleAction(action, on)}
              />
            ))}
          </ul>
        </fieldset>
        <ul className="flex flex-col">
          <PolicyBox
            label={t("permissions.agentPolicy.acceptByOther")}
            hint={t("permissions.agentPolicy.acceptByOtherHint")}
            checked={current.acceptByOther}
            disabled={disabled}
            onChange={(on) => save(current, { acceptByOther: on })}
          />
          <PolicyBox
            label={t("permissions.agentPolicy.newWriteTools")}
            hint={t("permissions.agentPolicy.newWriteToolsHint")}
            checked={current.newWriteTools}
            disabled={disabled}
            onChange={(on) => save(current, { newWriteTools: on })}
          />
        </ul>
        {failure === null ? null : <ErrorMessage error={failure} />}
      </div>
    );
  }

  return (
    <Section title={t("permissions.agentPolicy.title")} mark={<Bot aria-hidden className="size-4 text-text-secondary" />} hint={t("permissions.agentPolicy.hint")}>
      {policy.data !== undefined && !policy.data.agentsAllowed ? (
        <p className="text-ui text-pretty text-text-secondary">{t("permissions.agentPolicy.off")}</p>
      ) : null}
      {body}
    </Section>
  );
}

/**
 * One box of the agent policy, with its label and a line that says what it means.
 *
 * @param props - the label, the line, whether it is ticked or fixed, and what ticking does
 * @returns the box as a list item
 */
function PolicyBox({
  label,
  hint,
  checked,
  disabled,
  onChange,
}: {
  label: string;
  hint: string;
  checked: boolean;
  disabled: boolean;
  onChange: (checked: boolean) => void;
}): ReactElement {
  const id = useId();
  return (
    <li className="flex items-start gap-3 py-1.5">
      <span className="flex h-5 items-center">
        <Checkbox id={id} checked={checked} disabled={disabled} aria-describedby={`${id}-hint`} onCheckedChange={onChange} />
      </span>
      <div className="flex min-w-0 flex-col gap-0.5">
        <label htmlFor={id} className="text-ui">{label}</label>
        <p id={`${id}-hint`} className="text-caption text-pretty text-text-secondary">{hint}</p>
      </div>
    </li>
  );
}
