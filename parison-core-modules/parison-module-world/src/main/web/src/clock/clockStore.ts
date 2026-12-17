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
 * The store behind the shared clock of a project: one moment, moved by people and by the running clock.
 *
 * @remarks
 * The time is kept as an absolute minute and shown through the calendar's day window, so changing the window (a team
 * switching to a 05:00 to 29:00 day) moves no moment, and a running clock carries the fraction of a minute it has not
 * spent yet from one step to the next. Values that are not what the clock takes change nothing: the clock is a
 * service other modules call, and a call that throws counts against the World module.
 *
 * @packageDocumentation
 */

import type { DayWindowJson, GameTimeJson, VariableValueJson, WorldClock, WorldMoment } from "../api.ts";
import { absoluteMinute, dayWindowProblem, isGameTime, timeAt } from "../model/time.ts";

/** The fastest the clock runs: a game day in a second. */
export const MAX_SPEED = 1440;

/** How fast the clock runs at first: an hour of the game in four seconds. */
export const DEFAULT_SPEED = 15;

/** How often the running clock steps, in milliseconds. */
export const STEP_MILLIS = 250;

/** What drives the running clock: the time and a repeating timer. */
export interface ClockScheduler {
  /**
   * Returns the time.
   *
   * @returns milliseconds on a steady scale
   */
  now(): number;
  /**
   * Calls a step again and again until cancelled.
   *
   * @param step - the step
   * @returns cancels it
   */
  every(step: () => void): () => void;
}

/** The scheduler of the browser: `performance.now` and an interval. */
export const BROWSER_SCHEDULER: ClockScheduler = {
  now: () => performance.now(),
  every: (step) => {
    const handle = setInterval(step, STEP_MILLIS);
    return () => clearInterval(handle);
  },
};

/** The store of a shared clock: the clock other modules see, plus what its owner sets. */
export interface ClockStore extends WorldClock {
  /**
   * Sets the calendar's day window the time is shown in; the moment stays the same minute.
   *
   * @param window - the day window; one that is not valid is ignored
   */
  readonly setWindow: (window: DayWindowJson) => void;
  /** Stops the timer and every listener. */
  readonly dispose: () => void;
}

/**
 * Returns a copy of a record with one entry set or removed.
 *
 * @typeParam V - the values
 * @param record - the record
 * @param key - the key
 * @param value - the value, or `null` to remove it
 * @returns the new record, or the same one when nothing changes
 */
function withEntry<V>(record: Readonly<Record<string, V>>, key: string, value: V | null): Readonly<Record<string, V>> {
  if (value === null) {
    if (!Object.hasOwn(record, key)) {
      return record;
    }
    return Object.fromEntries(Object.entries(record).filter(([each]) => each !== key));
  }
  if (Object.hasOwn(record, key) && JSON.stringify(record[key]) === JSON.stringify(value)) {
    return record;
  }
  return { ...record, [key]: value };
}

/**
 * Tells whether a value is a variable value.
 *
 * @param value - the value
 * @returns `true` for `{integer}`, `{decimal}` or `{text}`
 */
function isVariableValue(value: unknown): value is VariableValueJson {
  if (typeof value !== "object" || value === null || Object.keys(value).length !== 1) {
    return false;
  }
  const entry = value as Record<string, unknown>;
  return Number.isSafeInteger(entry.integer) || Number.isFinite(entry.decimal) || typeof entry.text === "string";
}

/**
 * Creates a clock at the start of day 0, stopped, in the plain day window.
 *
 * @param scheduler - what drives it while it runs
 * @returns the store
 */
export function createClockStore(scheduler: ClockScheduler = BROWSER_SCHEDULER): ClockStore {
  let window: DayWindowJson = { start: 0, end: 1440 };
  let absolute = 0;
  let fraction = 0;
  let lastStep = 0;
  let cancel: (() => void) | null = null;
  let moment: WorldMoment = { time: { day: 0, minute: 0 }, playing: false, speed: DEFAULT_SPEED, flags: {}, variables: {}, inputs: {} };
  const listeners = new Set<() => void>();

  /**
   * Publishes a new moment when it differs from the current one.
   *
   * @param next - the new moment's parts
   */
  const publish = (next: Partial<WorldMoment>): void => {
    // The clock never runs before the start of the first game day: a game has no day before it.
    if (absolute < window.start) {
      absolute = window.start;
      fraction = 0;
    }
    const time: GameTimeJson = timeAt(window, absolute);
    const candidate: WorldMoment = { ...moment, ...next, time: time.day === moment.time.day && time.minute === moment.time.minute ? moment.time : time };
    const changed = (Object.keys(candidate) as (keyof WorldMoment)[]).some((key) => candidate[key] !== moment[key]);
    if (!changed) {
      return;
    }
    moment = candidate;
    for (const listener of [...listeners]) {
      try {
        listener();
      } catch (error) {
        console.error("core.world/clock@1: a listener failed", error);
      }
    }
  };

  /** Spends the time since the last step at the current speed. */
  const step = (): void => {
    const now = scheduler.now();
    const passed = fraction + (moment.speed * (now - lastStep)) / 1000;
    lastStep = now;
    const whole = Math.floor(passed);
    fraction = passed - whole;
    absolute += whole;
    publish({});
  };

  return {
    moment: () => moment,
    subscribe: (listener) => {
      const own = (): void => listener();
      listeners.add(own);
      return () => {
        listeners.delete(own);
      };
    },
    setTime: (time) => {
      if (!isGameTime(time)) {
        return;
      }
      absolute = absoluteMinute(time);
      fraction = 0;
      lastStep = scheduler.now();
      publish({});
    },
    advance: (minutes) => {
      if (!Number.isSafeInteger(minutes)) {
        return;
      }
      absolute += minutes;
      publish({});
    },
    setPlaying: (playing) => {
      if (typeof playing !== "boolean" || playing === moment.playing) {
        return;
      }
      fraction = 0;
      lastStep = scheduler.now();
      cancel?.();
      cancel = playing ? scheduler.every(step) : null;
      publish({ playing });
    },
    setSpeed: (speed) => {
      if (typeof speed !== "number" || !Number.isFinite(speed)) {
        return;
      }
      if (moment.playing) {
        step();
      }
      publish({ speed: Math.min(MAX_SPEED, Math.max(1, Math.round(speed))) });
    },
    setFlag: (id, value) => {
      if (typeof id !== "string" || (value !== null && typeof value !== "boolean")) {
        return;
      }
      publish({ flags: withEntry(moment.flags, id, value) });
    },
    setVariable: (id, value) => {
      if (typeof id !== "string" || (value !== null && !isVariableValue(value))) {
        return;
      }
      publish({ variables: withEntry(moment.variables, id, value) });
    },
    setInput: (id, value) => {
      if (typeof id !== "string" || (value !== null && typeof value !== "string")) {
        return;
      }
      publish({ inputs: withEntry(moment.inputs, id, value) });
    },
    setWindow: (next) => {
      if (typeof next !== "object" || next === null || dayWindowProblem(next) !== null) {
        return;
      }
      window = { start: next.start, end: next.end };
      publish({});
    },
    dispose: () => {
      cancel?.();
      cancel = null;
      listeners.clear();
    },
  };
}
