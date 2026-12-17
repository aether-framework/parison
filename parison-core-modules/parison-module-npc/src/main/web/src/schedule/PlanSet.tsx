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
 * A plan set and its plans: when each applies, in the order they are tried, what each does, by its own stops or by
 * reusing another plan, and what happens when no plan applies.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, useKeptItems, useLanguage } from "@parison/module-sdk";
import { IconButton, Select } from "@parison/ui";
import type { SelectOption } from "@parison/ui";
import { ArrowDown, ArrowUp, CalendarCheck, CircleAlert, Trash2 } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { useFocusLater } from "../service/focus.ts";

import { SCHEDULE_PLACE, useSchedule } from "./context.ts";
import { AddByName, NameField } from "./fields.tsx";
import { KEPT_PLACE, KeptPart } from "./KeptPart.tsx";
import type { TypingScope } from "./KeptPart.tsx";
import { scheduleMessages } from "./messages.ts";
import { expandPlan, findPlan, stopsOf } from "./model/schedule.ts";
import type { NoPlanOutcome, PlanJson, PlanRefJson, PlanSetJson } from "./model/schedule.ts";
import { reusedNames, reusersOf, reuseTargets } from "./model/targets.ts";
import { StopList } from "./StopList.tsx";

/**
 * The key of a plan reference among the reuse choices.
 *
 * @param ref - the reference
 * @returns the key
 */
function refKey(ref: PlanRefJson): string {
  return `${ref.character.document}#${ref.plan}`;
}

/** The properties of {@link ConditionOf}. */
interface ConditionOfProps {
  /** The question the condition answers. */
  readonly question: string;
  /** What it belongs to, such as `"set:" + set.id`: where a test that waits for an answer stays. */
  readonly of: string;
  /** The stored condition. */
  readonly value: unknown;
  /** Stores a changed condition. */
  readonly onChange: (when: unknown) => void;
}

/**
 * When something applies, edited with the world module's condition field, which asks the question as its heading.
 *
 * @param props - the field's properties
 * @returns the field
 */
function ConditionOf(props: ConditionOfProps): ReactElement {
  const context = useSchedule();
  const t = scheduleMessages.useT();
  return (
    <ProvidedOutlet
      slot="core.world/condition-field@1"
      props={{ value: props.value, onChange: props.onChange, question: props.question, readOnly: context.readOnly, subjects: ["this"], place: `${KEPT_PLACE}when:${props.of}` }}
      absent={
        <div className="flex flex-col gap-1.5">
          <span className="text-sm font-medium">{props.question}</span>
          <p className="text-caption text-text-secondary">{t("set.needsWorld")}</p>
        </div>
      }
    />
  );
}

/** The properties of {@link ReuseChoice}. */
interface ReuseChoiceProps {
  /** The plan that reuses. */
  readonly plan: PlanJson;
  /** Leaves the choice without choosing, when nothing is reused yet. */
  readonly onDone: () => void;
}

/**
 * The choice of the plan to reuse. A plan that leads back here is listed but cannot be chosen, and the stops of the
 * plan go only after the person agrees.
 *
 * @param props - the choice's properties
 * @returns the choice
 */
function ReuseChoice(props: ReuseChoiceProps): ReactElement {
  const { plan, onDone } = props;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const targets = reuseTargets(context.value, plan.id, context.name, context.owners, context.env);
  const current = "reuse" in plan.body ? plan.body.reuse : null;
  const names = current === null ? undefined : reusedNames(current, context.value, context.name, context.owners, context.env);
  const failure = current === null ? null : expandPlan(context.value, plan.id, context.env).failure;
  const options: SelectOption[] = targets.map((target) => ({
    value: refKey(target.ref),
    label: t("plan.reuseOf", { plan: target.plan, owner: target.owner }),
    description: target.refusal === "cycle" || target.refusal === "self" ? t("plan.reuseLoop") : undefined,
    disabled: target.refusal !== null,
  }));

  const choose = async (key: string): Promise<void> => {
    const target = targets.find((each) => refKey(each.ref) === key);
    if (target === undefined || target.refusal !== null) return;
    const stops = stopsOf(plan).length;
    if (stops > 0) {
      const agreed = await context.confirm({
        title: t("plan.reuseTitle", { plan: plan.name, target: target.plan }),
        description: t("plan.reuseBody", { plan: plan.name, count: stops }),
        confirmLabel: t("plan.reuseConfirm"),
        destructive: true,
      });
      if (!agreed) return;
    }
    context.dispatch({ kind: "reuse", plan: plan.id, target: target.ref, discardStops: stops > 0 });
    onDone();
  };

  if (targets.length === 0) {
    return <p className="text-caption text-text-secondary">{t("plan.reuseNone")}</p>;
  }
  return (
    <div className="flex flex-col gap-1.5">
      <Select
        aria-label={t("plan.reuseLabel", { plan: plan.name })}
        placeholder={t("plan.reusePick")}
        value={current === null || names === undefined ? "" : refKey(current)}
        options={options}
        disabled={context.readOnly}
        onValueChange={(key) => void choose(key)}
        className="max-w-sm"
      />
      {current !== null && names === undefined && <Note text={t("plan.reuseGone")} />}
      {names !== undefined && failure === "REUSE_CYCLE" && <Note text={t("day.noPlan.REUSE_CYCLE")} />}
    </div>
  );
}

/**
 * A short problem note: icon, words and the problem color.
 *
 * @param props - the note's words
 * @returns the note
 */
function Note(props: { readonly text: string }): ReactElement {
  const { text } = props;
  return (
    <p role="note" className="flex items-center gap-1.5 text-caption text-state-problem-text">
      <CircleAlert aria-hidden className="size-3.5" />
      {text}
    </p>
  );
}

/**
 * Says which plans reuse the ones a person is about to remove, since those plans are left with nothing to follow.
 *
 * @returns a function from the ids of the plans to the sentence, or to `null` when no other plan reuses them
 */
function useDescribeReusers(): (plans: readonly string[]) => string | null {
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const language = useLanguage();
  return (plans) => {
    const reusers = reusersOf(plans, context.value, context.env.self, context.name, context.owners);
    if (reusers.length === 0) return null;
    const names = new Intl.ListFormat(language, { type: "conjunction" }).format(reusers.map((each) => t("plan.reuser", each)));
    return t("plan.reusedBy", { count: reusers.length, names });
  };
}

/** The properties of {@link PlanItem}. */
interface PlanItemProps {
  /** The plan. */
  readonly plan: PlanJson;
  /** Whether someone else deleted the plan and the question about it is open. */
  readonly kept: boolean;
  /** Wraps the plan's fields, so that typing in them keeps the plan. */
  readonly typing: TypingScope;
  /** Whether the plan is first in its set. */
  readonly first: boolean;
  /** Whether the plan is last in its set. */
  readonly last: boolean;
  /** Makes a new stable id. */
  readonly newId: () => string;
}

/**
 * One plan: its name, when it applies, and what it does.
 *
 * @param props - the plan's properties
 * @returns the plan
 */
function PlanItem(props: PlanItemProps): ReactElement {
  const { plan, kept, typing, first, last, newId } = props;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const [choosing, setChoosing] = useState(false);
  const reusing = "reuse" in plan.body;
  const mode = reusing || choosing ? "reuse" : "own";
  const today = context.today?.plan === plan.id;
  const stops = stopsOf(plan);
  const describeReusers = useDescribeReusers();

  const remove = async (): Promise<void> => {
    const reusers = describeReusers([plan.id]);
    if (stops.length > 0 || reusers !== null) {
      const agreed = await context.confirm({
        title: t("plan.removeTitle", { plan: plan.name }),
        description: [stops.length === 0 ? null : t("plan.removeBody", { count: stops.length }), reusers].filter((each) => each !== null).join(" "),
        confirmLabel: t("plan.removeConfirm"),
        destructive: true,
      });
      if (!agreed) return;
    }
    context.dispatch({ kind: "removePlan", plan: plan.id });
  };
  const bodies: SelectOption[] = [
    { value: "own", label: t("plan.own") },
    { value: "reuse", label: t("plan.reuse") },
  ];

  return (
    <>
      <div className="flex flex-wrap items-center gap-2">
        <NameField draftKey={`${SCHEDULE_PLACE}plan:${plan.id}:name`} label={t("plan.name")} value={plan.name} readOnly={context.readOnly} className="w-60 font-medium" onCommit={(name) => context.dispatch({ kind: "renamePlan", plan: plan.id, name })} />
        {today && (
          <span className="flex items-center gap-1.5 text-caption text-foreground">
            <CalendarCheck aria-hidden className="size-3.5 text-primary" />
            {t("plan.today")}
          </span>
        )}
        {!context.readOnly && !kept && (
          <div className="ml-auto flex gap-1">
            <IconButton size="compact" variant="tertiary" label={t("plan.up", { plan: plan.name })} icon={<ArrowUp />} disabled={first} onClick={() => context.dispatch({ kind: "movePlan", plan: plan.id, by: -1 })} />
            <IconButton size="compact" variant="tertiary" label={t("plan.down", { plan: plan.name })} icon={<ArrowDown />} disabled={last} onClick={() => context.dispatch({ kind: "movePlan", plan: plan.id, by: 1 })} />
            <IconButton size="compact" variant="tertiary" label={t("plan.remove", { plan: plan.name })} icon={<Trash2 />} onClick={() => void remove()} />
          </div>
        )}
      </div>
      {typing(<ConditionOf question={t("plan.when", { plan: plan.name })} of={`plan:${plan.id}`} value={plan.when} onChange={(when) => context.dispatch({ kind: "planWhen", plan: plan.id, when })} />)}
      <div className="flex flex-col gap-1.5">
        <span className="text-sm font-medium">{t("plan.body", { plan: plan.name })}</span>
        <Select
          aria-label={t("plan.body", { plan: plan.name })}
          value={mode}
          options={bodies}
          disabled={context.readOnly}
          className="max-w-sm"
          onValueChange={(next) => {
            if (next === "own") {
              setChoosing(false);
              if (reusing) context.dispatch({ kind: "ownStops", plan: plan.id });
            } else {
              setChoosing(true);
            }
          }}
        />
      </div>
      {mode === "reuse" && <ReuseChoice plan={plan} onDone={() => setChoosing(false)} />}
      {(mode === "own" || reusing) && typing(<StopList plan={plan} stops={stops} newId={newId} />)}
    </>
  );
}

/** The properties of {@link PlanSetSection}. */
export interface PlanSetSectionProps {
  /** The plan set. */
  readonly set: PlanSetJson;
  /** Whether someone else deleted the set and the question about it is open. */
  readonly kept: boolean;
  /** Wraps the set's fields, so that typing in them keeps the set. */
  readonly typing: TypingScope;
  /** Whether the set is first. */
  readonly first: boolean;
  /** Whether the set is last. */
  readonly last: boolean;
  /** Makes a new stable id. */
  readonly newId: () => string;
}

/**
 * One plan set: its name, when it applies, its plans in the order they are tried, and what happens when none applies.
 *
 * @param props - the set's properties
 * @returns the set
 */
export function PlanSetSection(props: PlanSetSectionProps): ReactElement {
  const { set, kept, typing, first, last, newId } = props;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const describeReusers = useDescribeReusers();
  const sectionId = useId();
  const focusLater = useFocusLater();
  const keptPlans = useKeptItems(set.plans, {
    place: `${KEPT_PLACE}plans:${set.id}`,
    restore: (plan, at) => context.dispatch({ kind: "restorePlan", set: set.id, plan, at }),
  });
  // A plan that someone else moved is in its new plan set, with what was typed in it.
  const plans = keptPlans.filter((row) => set.plans.some((plan) => plan.id === row.key) || findPlan(context.value, row.key) === undefined);
  const outcomes: SelectOption[] = [
    { value: "STAY_HOME", label: t("set.stayHome", { name: context.name }) },
    { value: "ABSENT", label: t("set.absent", { name: context.name }) },
  ];

  const remove = async (): Promise<void> => {
    if (set.plans.length > 0) {
      const agreed = await context.confirm({
        title: t("set.removeTitle", { set: set.name }),
        description: [t("set.removeBody", { count: set.plans.length }), describeReusers(set.plans.map((plan) => plan.id))].filter((each) => each !== null).join(" "),
        confirmLabel: t("set.removeConfirm"),
        destructive: true,
      });
      if (!agreed) return;
    }
    context.dispatch({ kind: "removeSet", set: set.id });
  };

  return (
    <section id={sectionId} tabIndex={-1} aria-label={set.name} className="flex flex-col gap-4 rounded-xl border border-border p-5 outline-none">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-caption uppercase tracking-wide text-text-secondary">{t("set.label")}</span>
        <NameField draftKey={`${SCHEDULE_PLACE}set:${set.id}:name`} label={t("set.name")} value={set.name} readOnly={context.readOnly} className="w-64 text-heading" onCommit={(name) => context.dispatch({ kind: "renameSet", set: set.id, name })} />
        {!context.readOnly && !kept && (
          <div className="ml-auto flex gap-1">
            <IconButton size="compact" variant="tertiary" label={t("set.up", { set: set.name })} icon={<ArrowUp />} disabled={first} onClick={() => context.dispatch({ kind: "moveSet", set: set.id, by: -1 })} />
            <IconButton size="compact" variant="tertiary" label={t("set.down", { set: set.name })} icon={<ArrowDown />} disabled={last} onClick={() => context.dispatch({ kind: "moveSet", set: set.id, by: 1 })} />
            <IconButton size="compact" variant="tertiary" label={t("set.remove", { set: set.name })} icon={<Trash2 />} onClick={() => void remove()} />
          </div>
        )}
      </div>
      {typing(<ConditionOf question={t("set.when")} of={`set:${set.id}`} value={set.when} onChange={(when) => context.dispatch({ kind: "setWhen", set: set.id, when })} />)}
      {plans.length === 0 ? (
        <p className="text-caption text-text-secondary">{t("set.noPlans")}</p>
      ) : (
        <ol className="flex flex-col">
          {plans.map((row) => (
            <KeptPart
              key={row.key}
              as="li"
              row={row}
              put={{ kind: "restorePlan", set: set.id, plan: row.entry, at: set.plans.length }}
              find={(schedule) => findPlan(schedule, row.key)}
              onGone={() => focusLater(sectionId)}
              className="border-t border-border py-4 first:border-t-0"
              fieldsClassName="flex flex-col gap-3"
            >
              <PlanItem plan={row.entry} kept={row.change !== null} typing={(fields) => typing(row.scope(fields))} first={row.key === set.plans[0]?.id} last={row.key === set.plans.at(-1)?.id} newId={newId} />
            </KeptPart>
          ))}
        </ol>
      )}
      {!context.readOnly && (
        <AddByName draftKey={`${SCHEDULE_PLACE}set:${set.id}:newPlan`} open={t("plan.add")} label={t("plan.newName")} create={t("plan.create")} onAdd={(name) => context.dispatch({ kind: "addPlan", set: set.id, id: newId(), name })} />
      )}
      <div className="flex flex-col gap-1.5">
        <span className="text-sm font-medium">{t("set.none")}</span>
        <Select
          aria-label={t("set.none")}
          value={set.onNoPlan}
          options={outcomes}
          disabled={context.readOnly}
          className="max-w-sm"
          onValueChange={(outcome) => context.dispatch({ kind: "setOnNoPlan", set: set.id, outcome: outcome as NoPlanOutcome })}
        />
      </div>
    </section>
  );
}
