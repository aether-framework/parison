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
 * Where a character is at a moment of the day, read from the module's day simulation.
 *
 * @packageDocumentation
 */

import { actionRef } from "@parison/module-sdk";

/** A span of a simulated day as it comes over the wire; absent and `null` both mean none. */
export interface SimulatedSpanJson {
  /** Whether the span is a walk. */
  readonly walking: boolean;
  /** When it begins, on the game day's axis. */
  readonly from: number;
  /** When it ends. */
  readonly until: number;
  /** The stop's id; none for a visit at home. */
  readonly stop?: string | null;
  /** A visit's place as `<map>#<object>`. */
  readonly place?: string | null;
  /** A visit's activity as `<cast>#<activity>`. */
  readonly activity?: string | null;
  /** A walk's lateness in minutes. */
  readonly late?: number;
}

/** Why a character follows no plan. */
export type NoPlanReason = "NO_PLAN_SET" | "NO_PLAN" | "REUSE_CYCLE";

/** A character's simulated day. */
export interface SimulatedDayJson {
  /** The character's id. */
  readonly character: string;
  /** The plan it follows, if any. */
  readonly plan?: string | null;
  /** Why it follows no plan, if it follows none. */
  readonly noPlan?: NoPlanReason | null;
  /** Where it is without a plan. */
  readonly outcome?: "STAY_HOME" | null;
  /** Where it stays and walks, in time order. */
  readonly spans: readonly SimulatedSpanJson[];
}

/** The simulation's answer. */
export interface SimulateResultJson {
  /** The game day. */
  readonly day: number;
  /** The minute the game day starts, on its axis. */
  readonly from: number;
  /** The minute the next game day starts. */
  readonly until: number;
  /** The characters' days. */
  readonly characters: readonly SimulatedDayJson[];
}

/** What the simulation is asked. */
export interface SimulateRequestJson {
  /** The game day. */
  readonly day: number;
  /** Flags that differ from their start values. */
  readonly flags: Readonly<Record<string, boolean>>;
  /** Variables that differ from their start values. */
  readonly variables: Readonly<Record<string, unknown>>;
  /** Chosen situation inputs. */
  readonly inputs: Readonly<Record<string, string>>;
  /** The characters; empty for every character. */
  readonly characters: readonly string[];
}

/** Simulates a day of the project's characters. */
export const SIMULATE = actionRef<SimulateRequestJson, SimulateResultJson>("core.npc.simulate", 1);

/** Where a character is at a moment. */
export type Now =
  | {
      /** At a place. */
      readonly kind: "at";
      /** The id of the place's map, or `null` if unknown. */
      readonly map: string | null;
      /** The id of the activity there, if any. */
      readonly activity: string | null;
      /** Whether the place is the character's home. */
      readonly home: boolean;
    }
  | {
      /** On the way. */
      readonly kind: "walking";
      /** The id of the map it walks to, or `null` if unknown. */
      readonly to: string | null;
      /** How many minutes late it arrives. */
      readonly late: number;
    }
  | {
      /** Without a plan today. */
      readonly kind: "noPlan";
      /** Why. */
      readonly reason: NoPlanReason;
      /** Whether it stays at home. */
      readonly home: boolean;
    }
  | {
      /** Not known. */
      readonly kind: "unknown";
    };

/** Not known. */
const UNKNOWN: Now = Object.freeze({ kind: "unknown" });

/**
 * Places a minute of the clock on the game day's axis: a minute before the day starts belongs to its end.
 *
 * @param minute - the minute of the clock, 0 to 1439
 * @param dayStart - the minute the game day starts
 * @returns the minute on the axis
 */
export function axisMinute(minute: number, dayStart: number): number {
  return minute < dayStart ? minute + 1440 : minute;
}

/**
 * Returns the part of a `<document>#<id>` reference before the `#`.
 *
 * @param ref - the reference
 * @returns the document part, or `null` for none
 */
function documentPart(ref: string | null | undefined): string | null {
  if (ref === null || ref === undefined) return null;
  const at = ref.indexOf("#");
  return at < 0 ? ref : ref.slice(0, at);
}

/**
 * Returns the part of a `<document>#<id>` reference after the `#`.
 *
 * @param ref - the reference
 * @returns the id part, or `null` for none
 */
function idPart(ref: string | null | undefined): string | null {
  if (ref === null || ref === undefined) return null;
  const at = ref.indexOf("#");
  return at < 0 ? null : ref.slice(at + 1);
}

/**
 * Tells where a character is at a moment of its simulated day.
 *
 * @param day - the simulated day
 * @param minute - the moment, on the game day's axis
 * @returns where it is
 */
export function nowOf(day: SimulatedDayJson, minute: number): Now {
  if (day.noPlan !== null && day.noPlan !== undefined) return { kind: "noPlan", reason: day.noPlan, home: day.outcome === "STAY_HOME" };
  const spans = day.spans;
  const at = spans.findIndex((span) => span.from <= minute && minute < span.until);
  const span = at < 0 ? undefined : spans[at];
  if (span === undefined) return UNKNOWN;
  if (span.walking) {
    const next = spans.slice(at + 1).find((candidate) => !candidate.walking);
    return { kind: "walking", to: documentPart(next?.place), late: span.late ?? 0 };
  }
  const home = span.stop === null || span.stop === undefined;
  return { kind: "at", map: documentPart(span.place), activity: idPart(span.activity), home };
}
