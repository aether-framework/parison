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
 * When everything in a scene happens: what the server works out once, and the strip, the picture and the checks read.
 *
 * @remarks
 * A scene has no clock that runs through: wherever it waits for the player, nobody knows how long. So a time is told
 * from the start of its **stretch**, the part between two such waits, and a time nobody can know is a value of its own
 * with the reason beside it. It has no number, so code that forgets to ask does not compile instead of drawing a block
 * of no length.
 *
 * @packageDocumentation
 */

/**
 * Why a time is unknown.
 *
 * @remarks
 * - `player`: the scene waits until the player answers or presses on.
 * - `module-off`: the step belongs to a module that is turned off or missing.
 * - `not-set`: something is still to be picked, such as the place to walk to.
 * - `no-way`: somebody is to walk where no way leads.
 * - `no-map`: the map or the place is gone, or the person may not see it.
 * - `cannot-tell`: the kind of step does not say how long it takes, or a condition cannot be read.
 * - `map-shape`: the map is there, but nobody can walk its grid yet, such as a hexagonal or staggered one.
 * - `map-size`: the map is too large to look for yet another way on it.
 * - `too-long`: it would take more than a day, such as a walk at next to no pace.
 *
 * A newer server may name a reason this version does not know; it is shown as "cannot be told".
 */
export type UnknownReason =
  | "player"
  | "module-off"
  | "not-set"
  | "no-way"
  | "no-map"
  | "cannot-tell"
  | "map-shape"
  | "map-size"
  | "too-long"
  | (string & {});

/** Something nobody can know, with the step it depends on. */
export interface Unknown {
  /** Tells it apart from what is known. */
  readonly known: false;
  /** Why. */
  readonly why: UnknownReason;
  /** The id of the step to look at. */
  readonly step: string;
  /** The stretch a time lies in although nobody knows the millisecond; absent for a length. */
  readonly stretch?: number;
}

/** A time that is known. */
export interface KnownTime {
  /** Tells it apart from {@link Unknown}. */
  readonly known: true;
  /** The stretch it lies in, an index of {@link Timeline.stretches}. */
  readonly stretch: number;
  /** Milliseconds since the stretch began. Two times of different stretches cannot be subtracted. */
  readonly millis: number;
}

/** A time in a scene. */
export type SceneTime = KnownTime | Unknown;

/** A length that is known. */
export interface KnownLength {
  /** Tells it apart from {@link Unknown}. */
  readonly known: true;
  /** The length in milliseconds; 0 for what happens at once. */
  readonly millis: number;
}

/** How long something takes. */
export type SceneLength = KnownLength | Unknown;

/** A place on the map of the moment, in the map's own pixels. */
export interface ScenePoint {
  /** From left to right. */
  readonly x: number;
  /** From top to bottom. */
  readonly y: number;
}

/**
 * Where somebody is at a moment.
 *
 * @remarks
 * Whether they can be seen is said by `where` and never by a missing place: somebody is `here` without a place when the
 * person may not see the map, and `unknown` with the last place that was known.
 */
export interface PersonMoment {
  /** Whether they are on the map, not to be seen, wherever the game has them, or where nobody can tell. */
  readonly where: "here" | "away" | "anywhere" | "unknown";
  /** The id of the document of the map they are on; absent without one the person may see. */
  readonly map?: string;
  /** The place; with `unknown` the last one that was known. */
  readonly at?: ScenePoint;
  /** The direction they look in, as the character's figure names it; absent when nothing turned them. */
  readonly facing?: string;
  /** How they look now: the look a memory gives them, or their own in the cast; absent for the character's usual look. */
  readonly look?: string;
}

/** What the camera shows. */
export interface CameraMoment {
  /** The middle of the picture; absent while it stays with the player or nobody knows. */
  readonly at?: ScenePoint;
  /** How close it is, 1 for the usual size. */
  readonly zoom: number;
}

/** A sound that goes on until it is stopped. */
export interface SoundMoment {
  /** The id of the sound's file. */
  readonly file: string;
  /** How loud it is, from 0 to 1. */
  readonly volume: number;
  /** `false` after a step nobody can tell the effect of; the last thing known is still said. */
  readonly known: boolean;
}

/** The world at a moment of the scene. Only {@link Timeline.start} comes whole; every other one is made with {@link applied}. */
export interface SceneMoment {
  /** The id of the map's document; absent while the scene has none the person may see. */
  readonly map?: string;
  /** The people by their id in the cast. */
  readonly people: Readonly<Record<string, PersonMoment>>;
  /**
   * What the game knows, as far as the scene asks or changes it, by `flag:<id>` (1 or 0), `variable:<id>`, `input:<id>`
   * or `fact:<kind> <subject>`. A value names its type, such as `{"integer": 3}`. What is missing is not known, or not
   * for the person to see.
   */
  readonly facts: Readonly<Record<string, unknown>>;
  /** What the camera shows. */
  readonly camera: CameraMoment;
  /** The sounds that go on until something stops them, by channel. */
  readonly sounds: Readonly<Record<string, SoundMoment>>;
  /** Which variant of the maps is to be seen, by dimension, from the world and from a memory. */
  readonly variant: Readonly<Record<string, string>>;
  /**
   * The parts of which only the last thing known is said: `map`, `camera`, `sounds` (others may play too) or
   * `variant`.
   */
  readonly unsure: readonly string[];
}

/** What is different from an earlier moment. Applied with {@link applied}. */
export interface MomentChange {
  /** The step whose {@link TimedStep.before} it builds on, always one earlier in the order; absent for {@link Timeline.start}. */
  readonly since?: string;
  /** The map from now on; replaces the one before. */
  readonly map?: string;
  /** The camera from now on; replaces the one before. */
  readonly camera?: CameraMoment;
  /** What is unsure from now on; replaces the list before. */
  readonly unsure?: readonly string[];
  /** Where people are now, merged by id into those before. */
  readonly people?: SceneMoment["people"];
  /** What the game knows now, merged by key. */
  readonly facts?: SceneMoment["facts"];
  /** The sounds now, merged by channel. */
  readonly sounds?: SceneMoment["sounds"];
  /** The variants now, merged by dimension. */
  readonly variant?: SceneMoment["variant"];
  /**
   * What is not there any more, taken away before the rest is put in: a whole part such as `map` or `facts`, or one
   * entry such as `facts:flag:paid` or `sounds:music`.
   */
  readonly gone?: readonly string[];
}

/** A sound that a step starts and that is not over when the step is. */
export interface StartedSound {
  /** The channel it plays on. */
  readonly channel: string;
  /** The id of the sound's file. */
  readonly file: string;
  /** How loud it is, from 0 to 1. */
  readonly volume: number;
  /**
   * `true`: it plays until something stops it, and is in {@link SceneMoment.sounds} from then on. `false`: once,
   * until the file ends, which only the file knows; it is never in {@link SceneMoment.sounds}.
   */
  readonly loops: boolean;
}

/**
 * What was taken for granted so that the scene goes on.
 *
 * @remarks
 * - `plays`: nobody can tell whether the step's condition holds, so it is played.
 * - `way`: nobody can tell which way an "if" goes.
 * - `answer`: a choice has no answer yet, so the first one counts.
 * - `pace`: somebody without a pace walks as fast as people usually do.
 *
 * A newer server may name one this version does not know; it is shown as "assumed".
 */
export type Assumption = "plays" | "way" | "answer" | "pace" | (string & {});

/** One way through a step, such as an answer. Every way has its times, the ones not taken as if they were. */
export interface TimedWay {
  /** The outcome, as {@link SceneStepJson.in} names it: the id of an answer, `then`, `else` or `inside`. */
  readonly outcome: string;
  /** Whether what follows the step was worked out along this way. At most one way of a step is taken. */
  readonly taken: boolean;
  /** The ids of the steps directly in it, in order. */
  readonly steps: readonly string[];
  /** When its first step can start. */
  readonly from: SceneTime;
  /** When the scene goes on after it. */
  readonly to: SceneTime;
  /** What its end rests on, with everything inside it. */
  readonly rests: readonly Assumption[];
}

/** When a step happens. */
export interface TimedStep {
  /** When it starts. */
  readonly from: SceneTime;
  /** When it ends. */
  readonly to: SceneTime;
  /** How long it takes; known for a step whose start is not. */
  readonly length: SceneLength;
  /** Whether the scene comes by it on the ways taken. */
  readonly reached: boolean;
  /** The ids of the steps it waits for. */
  readonly waitsFor: readonly string[];
  /** The ways through it, in the order of the document; empty for most steps. */
  readonly ways: readonly TimedWay[];
  /** The world just before it, as a change of the moment before the step one earlier in the order. */
  readonly before: MomentChange;
  /** The way somebody walks; absent for a step in which nobody does. */
  readonly route?: readonly ScenePoint[];
  /** Where the way ends although it should go on. */
  readonly blocked?: ScenePoint;
  /** What was taken for granted at this step; empty when nothing was. */
  readonly assumes: readonly Assumption[];
  /**
   * What was taken for granted before it, each once. Empty: whether it is reached, the world before it and its start
   * are certain; only `pace`: only its start is assumed.
   */
  readonly rests: readonly Assumption[];
  /** The sound it starts that is not over when it is. */
  readonly sound?: StartedSound;
  /** Milliseconds people need to read what is said, a guess for playing on by itself and never the length. */
  readonly reading?: number;
}

/** A part of a scene between two waits. */
export interface Stretch {
  /** Why it is a new one; absent for the first, which begins with the scene. */
  readonly opened?: Unknown;
  /**
   * How long it is played, from its start; unknown when it ends in a wait. The last one ends with the scene. Steps
   * that are not played never count, so a step that is not reached may lie behind its end.
   */
  readonly length: SceneLength;
  /** Whether it lies on the ways taken. Those come first. */
  readonly taken: boolean;
}

/** When everything in a scene happens, along one choice of answers. */
export interface Timeline {
  /** Which content, answers and assumptions it was worked out for; equal exactly when those are. */
  readonly of: string;
  /** The steps by id, each step of the document exactly once, whatever way it lies in. */
  readonly steps: Readonly<Record<string, TimedStep>>;
  /** The ids of the steps in reading order. */
  readonly order: readonly string[];
  /** The stretches in order, at least one. */
  readonly stretches: readonly Stretch[];
  /** When the game goes on; unknown with its reason, never a guess. */
  readonly end: SceneTime;
  /** What {@link Timeline.end} and {@link Timeline.after} rest on. */
  readonly rests: readonly Assumption[];
  /** The world before the scene, whole. */
  readonly start: SceneMoment;
  /** The world after it, along the ways taken, as a change of the moment before the last step. */
  readonly after: MomentChange;
}

/** The parts of a moment that are merged by key; the others are replaced. */
const KEYED: ReadonlySet<string> = new Set(["people", "facts", "sounds", "variant"]);

/**
 * Applies a change to a moment.
 *
 * @remarks
 * One pass over {@link Timeline.order} is enough: `start`, then each step's `before`, and `after` last. A part this
 * version does not know is kept as it came.
 *
 * @param base - {@link Timeline.start}, or the moment of the step the change names in `since`
 * @param change - the change
 * @returns the moment after it; `base` is not changed
 */
export function applied(base: SceneMoment, change: MomentChange): SceneMoment {
  const gone = change.gone ?? [];
  const whole = new Set(gone.filter((entry) => !entry.includes(":")));
  const next = new Map<string, unknown>(Object.entries(base).filter(([part]) => !whole.has(part) || KEYED.has(part)));
  for (const part of whole) if (KEYED.has(part)) next.set(part, {});
  for (const entry of gone) {
    const colon = entry.indexOf(":");
    if (colon < 0) continue;
    const part = entry.slice(0, colon);
    const key = entry.slice(colon + 1);
    next.set(part, Object.fromEntries(Object.entries((next.get(part) ?? {}) as object).filter(([name]) => name !== key)));
  }
  for (const [part, value] of Object.entries(change)) {
    if (part === "since" || part === "gone") continue;
    next.set(part, KEYED.has(part) ? { ...(next.get(part) as object), ...(value as object) } : value);
  }
  return Object.fromEntries(next) as unknown as SceneMoment;
}

/**
 * Returns the time a length after another.
 *
 * @param time - the time
 * @param length - the length
 * @returns the later time in the same stretch, or the reason of whichever is unknown, the time first
 */
export function later(time: SceneTime, length: SceneLength): SceneTime {
  if (!time.known) return time;
  return length.known ? { known: true, stretch: time.stretch, millis: time.millis + length.millis } : length;
}

/**
 * Returns the time between two times.
 *
 * @param from - the earlier time
 * @param to - the later one
 * @returns the length, or `null` when one is unknown or a wait lies between them
 */
export function between(from: SceneTime, to: SceneTime): number | null {
  return from.known && to.known && from.stretch === to.stretch ? to.millis - from.millis : null;
}
