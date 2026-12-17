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
 * Small pieces the agent screens share: a labeled field, a box to tick with its explanation, and the choice of how
 * an agent's changes land.
 *
 * @packageDocumentation
 */

import { Checkbox, Label } from "@parison/ui";
import { CircleCheckBig, Layers, MessageSquareDashed, ShieldHalf } from "lucide-react";
import type { ReactElement, ReactNode } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { AGENT_MODES, type AgentMode } from "@/api/agents";
import { ChoiceCards, type Choice } from "@/routes/account/security/parts";

/**
 * A labeled field with an optional hint below, the hint describing the control.
 *
 * @param props - the control's id, its label, the hint and the control
 * @returns the field
 */
export function Field({ id, label, hint, children }: { id: string; label: string; hint?: string; children: ReactNode }): ReactElement {
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id} className="text-ui font-medium">{label}</Label>
      {children}
      {hint === undefined ? null : <p id={`${id}-hint`} className="text-caption text-pretty text-text-secondary">{hint}</p>}
    </div>
  );
}

/**
 * A box to tick with its label and, below the label, what ticking it means.
 *
 * @param props - the box's id, its label, its explanation, whether it is ticked and what ticking does
 * @returns the row
 */
export function TickRow({ id, label, hint, checked, disabled = false, onChange }: {
  id: string;
  label: string;
  hint?: string;
  checked: boolean;
  disabled?: boolean;
  onChange: (checked: boolean) => void;
}): ReactElement {
  return (
    <div className="flex items-start gap-2.5">
      <Checkbox id={id} className="mt-0.5" checked={checked} disabled={disabled} onCheckedChange={(value) => onChange(value === true)}
        {...(hint === undefined ? {} : { "aria-describedby": `${id}-hint` })} />
      <div className="flex min-w-0 flex-col gap-0.5">
        <Label htmlFor={id} className="text-ui">{label}</Label>
        {hint === undefined ? null : <p id={`${id}-hint`} className="text-caption text-pretty text-text-secondary">{hint}</p>}
      </div>
    </div>
  );
}

/** The icon of each mode: from landing at once to waiting for everything. */
const MODE_ICONS = {
  ACCEPT_ALL: CircleCheckBig,
  SUGGEST_PER_AREA: Layers,
  SUGGEST_DELICATE: ShieldHalf,
  SUGGEST_FIRST: MessageSquareDashed,
} as const;

/**
 * The four ways an agent's changes land, each with a plain sentence on what it means, as cards of which one is
 * chosen; the arrow keys move between them.
 *
 * @param props - the chosen mode and what choosing does
 * @returns the choice with the note that a project may be stricter
 */
export function ModeChoice({ value, onChange }: { value: AgentMode; onChange: (mode: AgentMode) => void }): ReactElement {
  const { t } = useTranslation();
  const choices: Choice<AgentMode>[] = AGENT_MODES.map((mode) => ({
    value: mode,
    icon: MODE_ICONS[mode],
    name: t(`agents.mode.${mode}.name`),
    text: t(`agents.mode.${mode}.text`),
  }));
  return (
    <div className="flex flex-col gap-2">
      <ChoiceCards label={t("agents.mode.title")} choices={choices} value={value} onChange={onChange} />
      <p className="text-caption text-pretty text-text-secondary">{t("agents.mode.note")}</p>
    </div>
  );
}

/**
 * Names how an agent appears to others, with or without its own participant.
 *
 * @param t - translates
 * @param name - the agent's name
 * @param person - its person's name
 * @param ownParticipant - whether it appears as its own participant
 * @returns the sentence
 */
export function appearance(t: TFunction, name: string, person: string, ownParticipant: boolean): string {
  return t(ownParticipant ? "agents.row.appearsOwn" : "agents.row.appearsBadge", { name, person });
}
