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
 * The order in which a scene is read: every step below the one it lies in.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { isObject } from "./document.ts";

/** A step in the outline. */
export interface OutlineStep {
  /** The step. */
  readonly step: SceneStepJson;
  /** Its place in the stored list, which also tells two steps with one id apart. */
  readonly index: number;
  /** Its number, counted from 1 in reading order. */
  readonly number: number;
  /** The ways through it, each with what lies there; empty for most steps. */
  readonly ways: readonly OutlineWay[];
}

/** One way through a step, such as an answer. */
export interface OutlineWay {
  /** The outcome: the id of an answer, `then`, `else`, `inside` or one of another module. */
  readonly outcome: string;
  /** The number of the answer, counted from 1; absent when the step is no choice. */
  readonly answer?: number;
  /** The steps there. */
  readonly steps: readonly OutlineStep[];
}

/** A scene in reading order. */
export interface Outline {
  /** The steps at the top of the scene. */
  readonly steps: readonly OutlineStep[];
  /** The steps that lie in a step or an answer that no longer exists, or in one another. */
  readonly loose: readonly OutlineStep[];
}

/** The ways through the kinds of steps Parison brings. */
const WAYS: Readonly<Record<string, readonly string[]>> = { "core.cutscene:if": ["then", "else"], "core.cutscene:memory": ["inside"] };

/**
 * Returns the ways through a step.
 *
 * @param step - the step
 * @returns the outcomes in order, or `null` when only the step's module knows them
 */
export function waysOf(step: SceneStepJson): readonly string[] | null {
  const kind = step.step?.$payload;
  if (kind === "core.cutscene:choice") {
    const data = step.step?.data;
    const answers = isObject(data) && Array.isArray(data.answers) ? (data.answers as unknown[]) : [];
    return answers.filter(isObject).map((answer) => String(answer.id));
  }
  if (typeof kind === "string" && WAYS[kind] !== undefined) return WAYS[kind];
  return null;
}

/**
 * Puts the steps of a scene in reading order. Every stored step appears exactly once, whatever it lies in.
 *
 * @param stored - the stored steps
 * @returns the outline
 */
export function outlineOf(stored: readonly SceneStepJson[]): Outline {
  const steps = stored.filter(isObject) as readonly SceneStepJson[];
  const byId = new Map<string, SceneStepJson>();
  for (const step of steps) if (!byId.has(step.id)) byId.set(step.id, step);
  const inside = new Map<SceneStepJson, Map<string, SceneStepJson[]>>();
  const tops: SceneStepJson[] = [];
  const lost: SceneStepJson[] = [];
  for (const step of steps) {
    const holder = isObject(step.in) ? byId.get(step.in.step) : undefined;
    if (step.in === undefined) tops.push(step);
    else if (holder === undefined || !(waysOf(holder)?.includes(step.in.outcome) ?? true)) lost.push(step);
    else {
      const ways = inside.get(holder) ?? new Map<string, SceneStepJson[]>();
      ways.set(step.in.outcome, [...(ways.get(step.in.outcome) ?? []), step]);
      inside.set(holder, ways);
    }
  }
  const seen = new Set<SceneStepJson>();
  const places = new Map(stored.map((step, index) => [step, index] as const));
  const row = (step: SceneStepJson): OutlineStep => {
    seen.add(step);
    const number = seen.size;
    const held = inside.get(step) ?? new Map<string, SceneStepJson[]>();
    const choice = step.step?.$payload === "core.cutscene:choice";
    const ways = waysOf(step) ?? [...held.keys()];
    return {
      step,
      index: places.get(step) ?? 0,
      number,
      ways: ways.map((outcome, at) => ({ outcome, ...(choice ? { answer: at + 1 } : {}), steps: rows(held.get(outcome) ?? []) })),
    };
  };
  const rows = (list: readonly SceneStepJson[]): OutlineStep[] => list.filter((step) => !seen.has(step)).map(row);
  const top = rows(tops);
  const loose = rows(lost);
  // What is left lies in itself, through however many others.
  for (const step of steps) if (!seen.has(step)) loose.push(row(step));
  return { steps: top, loose };
}
