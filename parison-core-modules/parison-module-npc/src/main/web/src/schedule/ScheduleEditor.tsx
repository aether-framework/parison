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
 * The schedule editor of a character or an archetype: plan sets and plans in the order they are tried, stops that
 * leave at or arrive by a time, reuse of other plans, what happens when no plan applies, and the day it all adds up
 * to.
 *
 * @packageDocumentation
 */

import { stableId, useConfirm, useDraftPlaces, useKeptItems, useLeftPlaces } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { useCallback, useId, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import { LeftTyping } from "../editor/inherit/ui/CommitInput.tsx";
import { useFocusLater } from "../service/focus.ts";

import { SCHEDULE_PLACE, ScheduleEditorContext, schedulePlaces, unchanged } from "./context.ts";
import type { ScheduleContext } from "./context.ts";
import { useActivities, usePlanOwners, useWorldMoment } from "./data.ts";
import { DayPreview } from "./DayPreview.tsx";
import { AddByName } from "./fields.tsx";
import { KEPT_PLACE, KeptPart } from "./KeptPart.tsx";
import { scheduleMessages } from "./messages.ts";
import { applySchedule } from "./model/schedule.ts";
import type { ScheduleAction, ScheduleJson } from "./model/schedule.ts";
import { scheduleEnv } from "./model/targets.ts";
import { PlanSetSection } from "./PlanSet.tsx";
import { useDaySimulation } from "./simulation.ts";

/** The properties of {@link ScheduleEditor}. */
export interface ScheduleEditorProps {
  /** The schedule, or `undefined` while the character has none. */
  readonly value: ScheduleJson | undefined;
  /**
   * Stores a changed schedule; called once per change the model accepts, never for a refused one. It may answer
   * whether the change was stored, at once or as a promise, such as when the person is asked first: on `false` the
   * editor forgets the change, so the next one starts from the stored schedule and never carries the declined one.
   *
   * @param value - the new schedule
   * @param rename - given when only a name changed: gives the name to the schedule as it is when it is stored, so what
   *   someone else changed meanwhile stays; the same schedule when the plan or plan set is gone, which is not stored
   * @returns anything; `false`, at once or as a promise, says the change was not stored
   */
  readonly onChange: (value: ScheduleJson, rename?: (stored: ScheduleJson) => ScheduleJson) => unknown;
  /** The character's or archetype's name, as people know it. */
  readonly characterName: string;
  /** The edited document's id; the day is worked out for it, and reuse loops are found through it. */
  readonly documentId: string;
  /**
   * Whether the schedule is only shown.
   *
   * @defaultValue false
   */
  readonly readOnly?: boolean;
  /**
   * The map of the character's main home; a stop's place picker opens there while the stop has no place and no stop
   * before it has one.
   *
   * @defaultValue none: the picker opens on the map a place was last picked on
   */
  readonly homeMap?: string;
}

/**
 * Edits a schedule. Plans keep the order the person gives them and are never sorted; a stop's other time is worked out
 * from the day's walk; a reuse that would go in a circle cannot be chosen; and stops go away only after the person
 * agrees. A plan set, plan or stop that someone else deletes while the person types in it stays, with the question
 * whether to keep it.
 *
 * @example
 * ```tsx
 * <ScheduleEditor
 *   value={values.schedule}
 *   onChange={(schedule) => change({ schedule })}
 *   characterName={name}
 *   documentId={documentId}
 * />
 * ```
 *
 * @param props - the editor's properties
 * @returns the editor
 */
export function ScheduleEditor(props: ScheduleEditorProps): ReactElement {
  const { value, onChange, characterName, documentId, readOnly = false, homeMap = null } = props;
  const t = scheduleMessages.useT();
  const owners = usePlanOwners();
  const activities = useActivities();
  const moment = useWorldMoment();
  const confirm = useConfirm();
  const simulation = useDaySimulation(documentId, value, moment);
  const headingId = useId();
  const env = useMemo(() => scheduleEnv(documentId, owners), [documentId, owners]);
  const latest = useRef<ScheduleJson | undefined>(value);
  useLayoutEffect(() => {
    latest.current = value;
  }, [value]);

  const focusLater = useFocusLater();
  // What the person took away here goes with the names typed into it; whatever else takes a name's field away asks.
  const [removedHere, setRemovedHere] = useState<readonly string[]>([]);

  const dispatch = useCallback(
    (action: ScheduleAction): unknown => {
      // A plan set can come back even when the whole schedule went.
      const schedule = latest.current ?? (action.kind === "restoreSet" ? { planSets: [] } : undefined);
      if (schedule === undefined || readOnly) return false;
      const next = applySchedule(schedule, action, env);
      if (next === schedule) return unchanged(schedule, action);
      latest.current = next;
      const forget = (stored: unknown): void => {
        if (stored !== false) {
          const kept = schedulePlaces(next);
          const gone = schedulePlaces(schedule).filter((place) => !kept.includes(place));
          if (gone.length > 0) setRemovedHere((now) => [...now, ...gone]);
        } else if (latest.current === next) latest.current = schedule;
      };
      const renames = action.kind === "renamePlan" || action.kind === "renameSet";
      const answered = renames ? onChange(next, (stored) => applySchedule(stored, action, env)) : onChange(next);
      if (answered instanceof Promise) void answered.then(forget, () => forget(false));
      else forget(answered);
      return answered;
    },
    [env, onChange, readOnly],
  );

  const rows = useKeptItems(value?.planSets ?? [], {
    place: `${KEPT_PLACE}sets`,
    restore: (set, at) => dispatch({ kind: "restoreSet", set, at }),
  });
  const shownSets = rows.map((row) => row.entry);
  const places = schedulePlaces({ planSets: shownSets });
  // The lists of a plan set or plan that is gone for good wait for nothing any more.
  useDraftPlaces(KEPT_PLACE, readOnly ? null : ["sets", ...shownSets.flatMap((set) => [`plans:${set.id}`, `when:set:${set.id}`, ...set.plans.flatMap((plan) => [`stops:${plan.id}`, `when:plan:${plan.id}`])])]);
  if (removedHere.some((place) => places.includes(place))) setRemovedHere(removedHere.filter((place) => !places.includes(place)));
  // A name left by a field that goes away in this very render is not listed yet, so every name shown here is kept.
  const [shown, setShown] = useState<readonly string[]>([]);
  const fresh = places.filter((place) => place.endsWith(":name") && !shown.includes(place));
  if (fresh.length > 0) setShown([...shown, ...fresh]);
  const names = useLeftPlaces(SCHEDULE_PLACE).filter((place) => place.endsWith(":name") && !places.includes(place));

  useDraftPlaces(SCHEDULE_PLACE, readOnly ? null : [...places, ...shown, ...names]);
  const left = names.map((place) => (
    <LeftTyping key={place} place={`${SCHEDULE_PLACE}${place}`} settled={() => removedHere.includes(place)} onStore={null} onAnswered={() => focusLater(headingId)}>
      {(typed) => t("nameLeft", { name: typed.base, mine: typed.text.trim() })}
    </LeftTyping>
  ));

  if (value === undefined && rows.length === 0) {
    return (
      <section className="flex max-w-prose flex-col gap-3 rounded-xl border border-border p-6">
        <h2 id={headingId} tabIndex={-1} className="text-heading text-foreground outline-none">
          {t("empty.title", { name: characterName })}
        </h2>
        {left}
        <p className="text-ui text-text-secondary">{t("empty.body", { name: characterName })}</p>
        {!readOnly && (
          <Button
            variant="primary"
            className="self-start"
            onClick={() => onChange(applySchedule({ planSets: [] }, { kind: "addSet", id: stableId(), name: t("empty.firstSet") }, env))}
          >
            {t("empty.start")}
          </Button>
        )}
      </section>
    );
  }

  const context: ScheduleContext = { value: value ?? { planSets: [] }, dispatch, env, owners, activities, name: characterName, readOnly, today: simulation.day, confirm, homeMap };
  const sets = value?.planSets ?? [];
  return (
    <ScheduleEditorContext.Provider value={context}>
      <section aria-labelledby={headingId} className="flex flex-col gap-5">
        <div className="flex max-w-prose flex-col gap-1">
          <h2 id={headingId} tabIndex={-1} className="text-title text-foreground outline-none">
            {t("question", { name: characterName })}
          </h2>
          <p className="text-ui text-text-secondary">{t("order")}</p>
          {left}
        </div>
        <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(18rem,24rem)]">
          <div className="flex min-w-0 flex-col gap-4">
            {rows.map((row) => (
              <KeptPart
                key={row.key}
                as="div"
                row={row}
                put={{ kind: "restoreSet", set: row.entry, at: sets.length }}
                find={(schedule) => schedule.planSets.find((set) => set.id === row.key)}
                onGone={() => {
                  setRemovedHere((now) => [...now, ...schedulePlaces({ planSets: [row.entry] })]);
                  focusLater(headingId);
                }}
              >
                <PlanSetSection set={row.entry} kept={row.change !== null} typing={row.scope} first={row.key === sets[0]?.id} last={row.key === sets.at(-1)?.id} newId={stableId} />
              </KeptPart>
            ))}
            {!readOnly && (
              <AddByName draftKey={`${SCHEDULE_PLACE}newSet`} open={t("set.add")} label={t("set.newName")} create={t("set.create")} onAdd={(name) => dispatch({ kind: "addSet", id: stableId(), name })} />
            )}
          </div>
          <div className="xl:sticky xl:top-4">
            <DayPreview simulation={simulation} clock={moment !== null} />
          </div>
        </div>
      </section>
    </ScheduleEditorContext.Provider>
  );
}
