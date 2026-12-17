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
 * Where the schedule editor finds other schedules: the plans a plan may reuse, and the environment the model follows
 * reuse through.
 *
 * @packageDocumentation
 */

import type { PlanRefJson, ReuseRefusal, ScheduleEnv, ScheduleJson } from "./schedule.ts";
import { reuseRefusal } from "./schedule.ts";

/** A character or archetype whose effective schedule other plans may reuse. */
export interface PlanOwner {
  /** The document's id. */
  readonly id: string;
  /** The document's name, as people know it. */
  readonly name: string;
  /** The schedule after inheritance, or `undefined` when it has none. */
  readonly schedule: ScheduleJson | undefined;
}

/** A plan offered for reuse, with the reason it cannot be chosen, if any. */
export interface ReuseTarget {
  /** The stored reference to the plan. */
  readonly ref: PlanRefJson;
  /** The plan's name. */
  readonly plan: string;
  /** The name of the character or archetype the plan belongs to. */
  readonly owner: string;
  /** Why the plan cannot be reused here, or `null` when it can. */
  readonly refusal: ReuseRefusal | null;
}

/**
 * Reads a stored value as a schedule, refusing anything without plan sets.
 *
 * @param value - the stored value
 * @returns the schedule, or `undefined` when the value is no schedule
 */
export function asSchedule(value: unknown): ScheduleJson | undefined {
  if (typeof value !== "object" || value === null || !("planSets" in value)) {
    return undefined;
  }
  return Array.isArray((value as { planSets: unknown }).planSets) ? (value as ScheduleJson) : undefined;
}

/**
 * Builds the environment that follows reuse through the project's schedules, the edited one replaced by its draft.
 *
 * @param self - the id of the edited document
 * @param owners - the project's characters and archetypes with their effective schedules
 * @returns the environment
 */
export function scheduleEnv(self: string, owners: readonly PlanOwner[]): ScheduleEnv {
  const byId = new Map(owners.map((owner) => [owner.id, owner.schedule]));
  return {
    self,
    schedules: (draft) => (document) => (document === self ? draft : byId.get(document)),
  };
}

/**
 * Lists the plans a plan may reuse: the edited schedule's own first, then every other owner's in the given order,
 * each with the reason it is refused. The plan itself is left out.
 *
 * @param schedule - the edited schedule
 * @param plan - the id of the plan that would reuse
 * @param selfName - the edited document's name
 * @param owners - the other characters and archetypes; the edited one among them is skipped
 * @param env - the environment that follows reuse
 * @returns the targets
 */
export function reuseTargets(
  schedule: ScheduleJson,
  plan: string,
  selfName: string,
  owners: readonly PlanOwner[],
  env: ScheduleEnv,
): readonly ReuseTarget[] {
  const targets: ReuseTarget[] = [];
  const offer = (document: string, owner: string, source: ScheduleJson | undefined): void => {
    for (const set of source?.planSets ?? []) {
      for (const candidate of set.plans) {
        if (document === env.self && candidate.id === plan) {
          continue;
        }
        const ref: PlanRefJson = { character: { document }, plan: candidate.id };
        targets.push({ ref, plan: candidate.name, owner, refusal: reuseRefusal(schedule, plan, ref, env) });
      }
    }
  };
  offer(env.self, selfName, schedule);
  for (const owner of owners) {
    if (owner.id !== env.self) {
      offer(owner.id, owner.name, owner.schedule);
    }
  }
  return targets;
}

/**
 * Finds the plans that reuse any of the given plans of the edited schedule, so removing those can name whom it
 * concerns. The given plans themselves are left out.
 *
 * @param plans - the ids of the plans about to go
 * @param schedule - the edited schedule
 * @param self - the id of the edited document
 * @param selfName - the edited document's name
 * @param owners - the other characters and archetypes; the edited one among them is skipped
 * @returns each reusing plan's name with its owner's name, the edited schedule's own first
 */
export function reusersOf(
  plans: readonly string[],
  schedule: ScheduleJson,
  self: string,
  selfName: string,
  owners: readonly PlanOwner[],
): readonly { readonly plan: string; readonly owner: string }[] {
  const going = new Set(plans);
  const reusing = (owner: string, source: ScheduleJson | undefined, own: boolean): { readonly plan: string; readonly owner: string }[] =>
    (source?.planSets ?? [])
      .flatMap((set) => set.plans)
      .filter((plan) => !(own && going.has(plan.id)) && "reuse" in plan.body && plan.body.reuse.character.document === self && going.has(plan.body.reuse.plan))
      .map((plan) => ({ plan: plan.name, owner }));
  return [...reusing(selfName, schedule, true), ...owners.filter((owner) => owner.id !== self).flatMap((owner) => reusing(owner.name, owner.schedule, false))];
}

/**
 * Finds the names of a reused plan and its owner.
 *
 * @param ref - the reference
 * @param schedule - the edited schedule
 * @param selfName - the edited document's name
 * @param owners - the other characters and archetypes
 * @param env - the environment that follows reuse
 * @returns the names, or `undefined` when the plan no longer exists
 */
export function reusedNames(
  ref: PlanRefJson,
  schedule: ScheduleJson,
  selfName: string,
  owners: readonly PlanOwner[],
  env: ScheduleEnv,
): { readonly plan: string; readonly owner: string } | undefined {
  const document = ref.character.document;
  const source = env.schedules(schedule)(document);
  const found = source?.planSets.flatMap((set) => set.plans).find((candidate) => candidate.id === ref.plan);
  if (found === undefined) {
    return undefined;
  }
  const owner = document === env.self ? selfName : (owners.find((candidate) => candidate.id === document)?.name ?? "");
  return { plan: found.name, owner };
}
