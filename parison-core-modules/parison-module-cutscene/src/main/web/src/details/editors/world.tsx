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
 * The fields the World module lends: what has to hold, what changes, and what is different in a memory.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, useLanguage, useService } from "@parison/module-sdk";
import type { FieldEditorProps } from "@parison/module-sdk";
import { Label, Select } from "@parison/ui";
import type { CalendarJson } from "@parison-api/core.world";
import { useId, useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { without } from "../../edit/without.ts";
import { messages } from "../../messages.ts";
import { isObject } from "../../scene/document.ts";
import { Hint } from "./Hint.tsx";
import { effectsOf, worldOf } from "./worldData.ts";
import type { WorldRefusal } from "./worldData.ts";

/** Nobody a condition of a scene could mean but the player: a scene has no "here" and no "this". */
const SUBJECTS = ["player"] as const;

/** The value of a list that leaves things as they are. */
const AS_BEFORE = "same:";

/** The properties of {@link ConditionEditor}. */
export interface ConditionEditorProps {
  /** The stored condition. */
  readonly value: unknown;
  /** What is asked. */
  readonly question: string;
  /** The id of the control. */
  readonly id?: string;
  /** Whether it can only be read. */
  readonly readOnly: boolean;
  /** Called with another condition. */
  readonly onChange: (value: unknown) => void;
  /** Called when nothing has to hold anymore. */
  readonly onClear: () => void;
}

/**
 * Asks what has to hold, in the words of the World module.
 *
 * @param props - the condition
 * @returns the field
 */
export function ConditionEditor({ value, question, id, readOnly, onChange, onClear }: ConditionEditorProps): ReactElement {
  const t = messages.useT();
  return (
    <ProvidedOutlet
      slot="core.world/condition-field@1"
      props={{ value, onChange, onClear, question, readOnly, subjects: SUBJECTS, ...(id === undefined ? {} : { id }) }}
      absent={<Hint problem={value !== undefined}>{t(value === undefined ? "form.worldAbsent" : "form.worldAbsentKept")}</Hint>}
      loading={<Hint>{t("speaker.loading")}</Hint>}
      fallback={<Hint problem>{t("form.worldFailed")}</Hint>}
    />
  );
}

/**
 * Edits the condition of a step that asks for one.
 *
 * @param props - the field
 * @returns the field
 */
export function ConditionField({ value, onChange, onClear, id, readOnly }: FieldEditorProps): ReactElement {
  const t = messages.useT();
  return <ConditionEditor value={value} question={t("form.whenHolds")} id={id} readOnly={readOnly} onChange={onChange} onClear={onClear} />;
}

/**
 * Edits what a step changes in the game.
 *
 * @param props - the field
 * @returns the field
 */
export function EffectsField({ value, onChange, id, describedBy, readOnly }: FieldEditorProps): ReactElement {
  const t = messages.useT();
  return (
    <ProvidedOutlet
      slot="core.world/effect-field@1"
      props={{ value, onChange, question: t("form.whatChanges"), id, readOnly, ...(describedBy === undefined ? {} : { describedBy }) }}
      absent={<Hint problem={value !== undefined}>{t(value === undefined ? "form.worldAbsent" : "form.worldAbsentKept")}</Hint>}
      loading={<Hint>{t("speaker.loading")}</Hint>}
      fallback={<Hint problem>{t("form.worldFailed")}</Hint>}
    />
  );
}

/** A list of changes that is no world yet. */
interface Pending {
  /** The changes as the person left them. */
  readonly effects: readonly unknown[];
  /** The stored world they were made on. */
  readonly on: string;
  /** What is in the way. */
  readonly why: WorldRefusal;
}

/**
 * Edits what is different inside a memory, or in the world a preview plays in as if: the time, flags, variables and
 * the calendar.
 *
 * @param props - the field; only its value, its changes, its id and whether it is read only are used
 * @returns the fields
 */
export function WorldField({ value, onChange, onClear, id, readOnly }: Pick<FieldEditorProps, "value" | "onChange" | "onClear" | "id" | "readOnly">): ReactElement {
  const t = messages.useT();
  const [pending, setPending] = useState<Pending | null>(null);
  const stored = JSON.stringify(value ?? null);
  const store = (world: Readonly<Record<string, unknown>> | undefined): void => (world === undefined ? onClear() : onChange(world));
  const change = (effects: readonly unknown[]): void => {
    const next = worldOf(value, effects);
    setPending("refused" in next ? { effects, on: stored, why: next.refused } : null);
    if ("world" in next && JSON.stringify(next.world ?? null) !== stored) store(next.world);
  };
  return (
    <div className="flex flex-col gap-3">
      <ProvidedOutlet
        slot="core.world/effect-field@1"
        props={{ value: pending?.effects ?? effectsOf(value), onChange: change, question: t("form.insideDifferent"), id, readOnly }}
        absent={<Hint problem={value !== undefined}>{t(value === undefined ? "form.worldAbsent" : "form.worldAbsentKept")}</Hint>}
        loading={<Hint>{t("speaker.loading")}</Hint>}
        fallback={<Hint problem>{t("form.worldFailed")}</Hint>}
      />
      {pending === null ? null : <Hint problem={pending.why !== "half"}>{t(`form.world_${pending.why}`)}</Hint>}
      {pending === null || pending.on === stored ? null : <Hint problem>{t("form.worldMeanwhile")}</Hint>}
      <CalendarFields value={isObject(value) ? value : {}} readOnly={readOnly} onChange={store} />
    </div>
  );
}

/**
 * Listens to nothing.
 *
 * @returns a function that does nothing
 */
const NEVER = (): (() => void) => () => undefined;

/** The properties of {@link CalendarFields}. */
interface CalendarFieldsProps {
  /** The stored world. */
  readonly value: Readonly<Record<string, unknown>>;
  /** Whether it can only be read. */
  readonly readOnly: boolean;
  /** Called with another world, or `undefined` for one that sets nothing. */
  readonly onChange: (world: Readonly<Record<string, unknown>> | undefined) => void;
}

/**
 * Asks for the part of the year, its day and the weekday inside a memory.
 *
 * @param props - the world
 * @returns the fields, or nothing while there is no calendar
 */
function CalendarFields({ value, readOnly, onChange }: CalendarFieldsProps): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const base = useId();
  const service = useService("core.world/calendar@1", "^1.0");
  const calendar = useSyncExternalStore<CalendarJson | null>(service?.subscribe ?? NEVER, () => service?.calendar() ?? null);
  if (calendar === null) return null;
  const set = (name: string, next: unknown): void => {
    const rest = without(value, name);
    const world = next === undefined ? rest : { ...rest, [name]: next };
    onChange(Object.keys(world).length === 0 ? undefined : world);
  };
  const period = calendar.periods.find((each) => each.key === value.period);
  const days = Math.max(1, ...(period === undefined ? calendar.periods : [period]).map((each) => each.days));
  const fields = [
    { name: "period", options: calendar.periods.map((each) => ({ value: each.key, label: service?.periodName?.(each, language) ?? each.name })) },
    { name: "dayOfPeriod", options: Array.from({ length: days }, (_each, index) => ({ value: String(index + 1), label: String(index + 1) })) },
    { name: "weekday", options: calendar.weekdays.map((each) => ({ value: each.key, label: each.name })) },
  ] as const;
  return (
    <div className="flex flex-wrap gap-3">
      {fields.map(({ name, options }) => {
        const now = value[name] === undefined ? AS_BEFORE : String(value[name]);
        const known = now === AS_BEFORE || options.some((each) => each.value === now);
        return (
          <div key={name} className="flex min-w-28 flex-1 flex-col gap-1">
            <Label htmlFor={`${base}-${name}`}>{t(`form.calendar.${name}`)}</Label>
            <Select
              id={`${base}-${name}`}
              disabled={readOnly}
              value={now}
              options={[{ value: AS_BEFORE, label: t("form.calendar.same") }, ...(known ? [] : [{ value: now, label: now }]), ...options]}
              onValueChange={(picked) => set(name, picked === AS_BEFORE ? undefined : name === "dayOfPeriod" ? Number(picked) : picked)}
            />
          </div>
        );
      })}
    </div>
  );
}
