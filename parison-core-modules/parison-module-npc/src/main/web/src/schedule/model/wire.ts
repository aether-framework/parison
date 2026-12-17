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
 * The browser's side of the Characters module's schedule actions: what `core.npc.simulate` and `core.npc.explain`
 * take and answer, as the server writes them. An empty optional value is left out of the JSON; the types also accept
 * `null` for it.
 *
 * @packageDocumentation
 */

import { actionRef } from "@parison/module-sdk";

import type { VariableValueJson } from "@parison-api/core.world";

/** Why a character follows no plan on a day. */
export type NoPlanReasonJson = "NO_PLAN_SET" | "NO_PLAN" | "REUSE_CYCLE" | "REUSE_MISSING";

/** Where a character is on a day without a plan. */
export type NoPlanOutcomeJson = "STAY_HOME" | "ABSENT";

/** Why a character does not get to a place. */
export type MissReasonJson = "PLACE_MISSING" | "NOT_A_PLACE" | "UNREACHABLE" | "TOO_FAR" | "NO_HOME";

/** A cell of a map. */
export interface CellPointJson {
  /** The column. */
  readonly x: number;
  /** The row. */
  readonly y: number;
}

/** The part of a walk on one map. */
export interface SimulatedStretchJson {
  /** The map document's id. */
  readonly map: string;
  /** The cells in walking order. */
  readonly cells: readonly CellPointJson[];
}

/** A stay or a walk of a simulated day. */
export interface SimulatedSpanJson {
  /** Whether it is a walk. */
  readonly walking: boolean;
  /** When it begins, in minutes on the game day's axis. */
  readonly from: number;
  /** When it ends. */
  readonly until: number;
  /** The stop's id: for a walk the stop walked to, for a visit the stop stayed at; absent for a stay at home. */
  readonly stop?: string | null;
  /** A visit's place as `<map>#<object>`. */
  readonly place?: string | null;
  /** A visit's cell. */
  readonly cell?: CellPointJson | null;
  /** A visit's facing. */
  readonly facing?: string | null;
  /** A visit's activity as `<cast>#<activity>`. */
  readonly activity?: string | null;
  /** A walk's lateness in minutes. */
  readonly late: number;
  /** A walk's length in cells. */
  readonly cost: number;
  /** A walk's way. */
  readonly stretches: readonly SimulatedStretchJson[];
}

/** A place a character does not get to. */
export interface MissJson {
  /** The stop's id; absent for the home. */
  readonly stop?: string | null;
  /** Why. */
  readonly reason: MissReasonJson;
}

/** One character's simulated day. */
export interface SimulatedDayJson {
  /** The character document's id. */
  readonly character: string;
  /** The plan set that applies. */
  readonly planSet?: string | null;
  /** The plan whose condition holds. */
  readonly plan?: string | null;
  /** The plans whose stops the plan takes, as `<document>#<plan>`, in the order followed. */
  readonly reused: readonly string[];
  /** Why there is no plan; absent when there is one. */
  readonly noPlan?: NoPlanReasonJson | null;
  /** Where the character is without a plan. */
  readonly outcome?: NoPlanOutcomeJson | null;
  /** Its stays and walks in time order. */
  readonly spans: readonly SimulatedSpanJson[];
  /** The places it does not get to. */
  readonly misses: readonly MissJson[];
}

/** What the simulation assumes beyond the world's start values, and which day it runs. */
export interface AssumedDayJson {
  /** The game day, counted from 0. */
  readonly day: number;
  /** Flag values that differ from their start, by flag id. */
  readonly flags: Readonly<Record<string, boolean>>;
  /** Variable values that differ from their start, by variable id. */
  readonly variables: Readonly<Record<string, VariableValueJson>>;
  /** Chosen situation inputs, by input id. */
  readonly inputs: Readonly<Record<string, string>>;
}

/** What `core.npc.simulate` takes. */
export interface SimulateInput extends AssumedDayJson {
  /** The character document ids to simulate; empty for all of them. */
  readonly characters: readonly string[];
}

/** What `core.npc.simulate` answers. */
export interface SimulateOutput {
  /** The game day. */
  readonly day: number;
  /** The minute the game day starts. */
  readonly from: number;
  /** The minute the next game day starts. */
  readonly until: number;
  /** The variant values the ways were found under. */
  readonly values: Readonly<Record<string, string>>;
  /** The days of the characters asked for. */
  readonly characters: readonly SimulatedDayJson[];
}

/** What a line of an explanation is about. */
export type ExplainKindJson = "DAY" | "PLAN_SET" | "PLAN" | "CONDITION" | "REUSE" | "OUTCOME" | "VISIT" | "WALK" | "MISS";

/** Whether a condition held. */
export type TruthJson = "TRUE" | "FALSE" | "UNKNOWN";

/** One line of the answer to "why this plan today". */
export interface ExplainLineJson {
  /** How deep it sits: 0 for the day, more for parts of the line before it with a smaller depth. */
  readonly depth: number;
  /** What it is about. */
  readonly kind: ExplainKindJson;
  /** Whether it held, for a plan set, plan or condition. */
  readonly truth?: TruthJson | null;
  /** The line in the asked language. */
  readonly text: string;
}

/** What `core.npc.explain` takes. */
export interface ExplainInput extends AssumedDayJson {
  /** The character document's id. */
  readonly character: string;
  /** The language of the answer: `en`, `de` or `ja`. */
  readonly language: string;
}

/** What `core.npc.explain` answers. */
export interface ExplainOutput {
  /** The lines in reading order. */
  readonly lines: readonly ExplainLineJson[];
}

/** Simulates a game day for characters. */
export const SIMULATE = actionRef<SimulateInput, SimulateOutput>("core.npc.simulate", 1);

/** Explains in words why a character follows its plan on a game day. */
export const EXPLAIN = actionRef<ExplainInput, ExplainOutput>("core.npc.explain", 1);
