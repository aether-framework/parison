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
 * What every part of the schedule editor shares: the schedule, how to change it, and what it reads besides.
 *
 * @packageDocumentation
 */

import type { ConfirmRequest } from "@parison/module-sdk";
import { createContext, useContext } from "react";

import type { Activities } from "./data.ts";
import { findPlan, stopsOf } from "./model/schedule.ts";
import type { ScheduleAction, ScheduleEnv, ScheduleJson } from "./model/schedule.ts";
import type { PlanOwner } from "./model/targets.ts";
import type { SimulatedDayJson } from "./model/wire.ts";

/** What the places of everything typed in the schedule start with. */
export const SCHEDULE_PLACE = "schedule:";

/**
 * Lists the places of a schedule that keep what is typed there.
 *
 * @param schedule - the schedule, or `undefined` while there is none
 * @returns the places, without {@link SCHEDULE_PLACE}
 */
export function schedulePlaces(schedule: ScheduleJson | undefined): readonly string[] {
  const plans = (schedule?.planSets ?? []).flatMap((set) => set.plans);
  return [
    "newSet",
    ...(schedule?.planSets ?? []).flatMap((set) => [`set:${set.id}:name`, `set:${set.id}:newPlan`]),
    ...plans.flatMap((plan) => [`plan:${plan.id}:name`, `plan:${plan.id}:newStop`, ...stopsOf(plan).map((stop) => `stop:${plan.id}:${stop.id}:time`)]),
  ];
}

/**
 * Answers a change that left the schedule as it was.
 *
 * @param schedule - the schedule
 * @param action - the change
 * @returns `false` when what it changes is gone or a deleted part did not come back, so that what was typed stays;
 *   `true` when there was nothing to change
 */
export function unchanged(schedule: ScheduleJson, action: ScheduleAction): boolean {
  if (action.kind === "restoreSet" || action.kind === "restorePlan" || action.kind === "restoreStop") return false;
  if (action.kind === "changeStop") return stopsOf(findPlan(schedule, action.plan)).some((stop) => stop.id === action.stop.id);
  if ("plan" in action) return findPlan(schedule, action.plan) !== undefined;
  return !("set" in action) || schedule.planSets.some((set) => set.id === action.set);
}

/** The editor's shared state. */
export interface ScheduleContext {
  /** The schedule shown. */
  readonly value: ScheduleJson;
  /**
   * Applies a change; a refused change does nothing.
   *
   * @param action - the change
   * @returns anything; `false`, at once or as a promise, when the change was not stored
   */
  readonly dispatch: (action: ScheduleAction) => unknown;
  /** The environment the model follows reuse through. */
  readonly env: ScheduleEnv;
  /** The project's characters and archetypes with their effective schedules. */
  readonly owners: readonly PlanOwner[];
  /** The cast's activities. */
  readonly activities: Activities;
  /** The edited character's name. */
  readonly name: string;
  /** Whether the schedule is only shown. */
  readonly readOnly: boolean;
  /** The simulated day, or `null` before the first answer. */
  readonly today: SimulatedDayJson | null;
  /** Asks the person before something is lost. */
  readonly confirm: (request: ConfirmRequest) => Promise<boolean>;
  /** The map of the character's main home, or `null`; a stop's place picker opens near it. */
  readonly homeMap: string | null;
}

/** The editor's context; only the editor provides it. */
export const ScheduleEditorContext = createContext<ScheduleContext | null>(null);

/**
 * Reads the editor's shared state.
 *
 * @returns the state
 * @throws Error outside the editor
 */
export function useSchedule(): ScheduleContext {
  const context = useContext(ScheduleEditorContext);
  if (context === null) {
    throw new Error("useSchedule: only inside the schedule editor");
  }
  return context;
}
