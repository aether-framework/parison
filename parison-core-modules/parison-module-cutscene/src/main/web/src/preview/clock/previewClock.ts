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
 * The clock of the preview as one store: what the person chose to play with, and the moves of the play bar. Where the
 * playhead stands lives in {@link Here} alone; the clock reads it from there and writes it back when it moves.
 *
 * The picture and the sound read the clock with {@link usePicture} and {@link useClock}; they never move it.
 *
 * @packageDocumentation
 */

import { useCallback, useSyncExternalStore } from "react";

import type { Here } from "../../here/here.ts";
import type { Timeline } from "../../timeline/timeline.ts";
import { goOn, pictureAt, playheadOf, positionOf, stopAt, trackOf } from "./clock.ts";
import type { Picture, Position, Track } from "./clock.ts";
import { nextMark, previousMark, skipTarget } from "./moves.ts";

/** How long a wait without a reading time lasts when the scene goes on by itself, in milliseconds. */
export const FALLBACK_READING = 1500;

/** Whether the server's answer is up to date: `working` while it is asked, `offline` or `refused` when it failed. */
export type ClockStatus = "none" | "working" | "ready" | "offline" | "refused";

/** What the scene waits for at the playhead. */
export type Waiting =
  /** The player picks one of the ways; `taken` is the one this timeline plays. */
  | { readonly kind: "choice"; readonly step: string; readonly taken: string | null }
  /** The player goes on, as after a line. */
  | { readonly kind: "line"; readonly step: string }
  /** The scene is over, or nothing more is known. */
  | { readonly kind: "end" };

/** What the person plays with. */
export interface ClockState {
  /** The last timeline the server worked out, or `null` before the first. */
  readonly timeline: Timeline | null;
  /** When that timeline was worked out, in epoch milliseconds. */
  readonly asOf: number | null;
  /** Whether the timeline is up to date. */
  readonly status: ClockStatus;
  /** The server's words when it refused, else `null`. */
  readonly refusal: string | null;
  /** The answer picked for each choice, by the step's id. */
  readonly answers: Readonly<Record<string, string>>;
  /** Whether waits pass by themselves; choices still wait for an answer. */
  readonly byItself: boolean;
  /** The world the scene plays in as if, in the shape a memory sets it; `null` for the project's world. */
  readonly asIf: unknown;
  /** The choice whose new answer the server still works out, else `null`. */
  readonly pending: string | null;
}

const NONE: ClockState = { timeline: null, asOf: null, status: "none", refusal: null, answers: {}, byItself: false, asIf: null, pending: null };

/** The clock of one preview. */
export class PreviewClock {
  private now: ClockState = NONE;
  private waited = 0;
  private shown: { readonly timeline: Timeline; readonly position: Position; readonly picture: Picture } | null = null;
  private readonly listeners = new Set<() => void>();
  private readonly here: Here;

  /**
   * Makes the clock.
   *
   * @param here - where the person is; its playhead is the clock's position
   */
  constructor(here: Here) {
    this.here = here;
  }

  /**
   * Adds a listener for changes of the clock's state; the playhead's changes come from {@link Here}.
   *
   * @param listener - called after each change
   * @returns a function that removes the listener
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Reads what the person plays with.
   *
   * @returns the state, the same object until it changes
   */
  readonly state = (): ClockState => this.now;

  /**
   * Takes a timeline the server worked out, and goes on past a choice whose answer it waited for.
   *
   * @param timeline - the server's answer
   * @param at - when it came, in epoch milliseconds
   */
  answered(timeline: Timeline, at: number): void {
    const { pending, answers } = this.now;
    const settled = pending !== null && takenOf(timeline, pending) === answers[pending];
    this.set({ timeline, asOf: at, status: "ready", refusal: null, pending: settled ? null : pending });
    if (settled) this.passOn();
  }

  /** Says that the server is asked again. */
  asking(): void {
    this.set({ status: "working" });
  }

  /** Says that the scene is again as the server last worked it out, after it was asked about another one. */
  settled(): void {
    if (this.now.status === "working") this.set({ status: this.now.timeline === null ? "none" : "ready" });
  }

  /**
   * Says that the server could not answer; the last timeline stays.
   *
   * @param why - `offline` when no answer came, `refused` when the server said no
   * @param words - the server's words, for a refusal
   */
  failed(why: "offline" | "refused", words: string | null): void {
    this.set({ status: why, refusal: why === "refused" ? words : null });
  }

  /**
   * Picks an answer for a choice beforehand; the server works out the way it leads.
   *
   * @param step - the id of the choice
   * @param answer - the outcome picked
   */
  answer(step: string, answer: string): void {
    this.set({ answers: { ...this.now.answers, [step]: answer } });
  }

  /**
   * Lets waits pass by themselves, or not; a choice without an answer still waits.
   *
   * @param byItself - whether waits pass by themselves
   */
  setByItself(byItself: boolean): void {
    this.waited = 0;
    this.set({ byItself });
  }

  /**
   * Plays the scene in another world, as if; the server works it out again.
   *
   * @param world - the world in the shape a memory sets it, or `null` for the project's world
   */
  setAsIf(world: unknown): void {
    this.set({ asIf: world });
  }

  /**
   * Plays; at the end it starts from the top. A scene that opens with a wait (a line, a choice) has nothing to play
   * before it, so the playhead goes to that step at once instead of staying before the scene with nothing shown.
   */
  play(): void {
    const at = this.at();
    if (at === null) return;
    if (stopAt(at.track, at.position)?.kind === "end") this.here.moveTo(null, 0);
    const top = this.at();
    if (top !== null && this.here.state().playhead.step === null && stopAt(top.track, top.position) !== null) this.moveTo(top.timeline, top.position);
    this.here.play(true);
  }

  /** Pauses. */
  pause(): void {
    this.here.play(false);
  }

  /**
   * Lets time pass while playing: up to the next wait, where it waits for the person or for its reading time.
   *
   * @param ms - the milliseconds since the last tick
   */
  tick(ms: number): void {
    const at = this.at();
    if (at === null || !this.here.state().playing) return;
    const waiting = this.waiting();
    if (waiting === null) {
      const length = at.track.legs[at.position.leg]?.length ?? 0;
      this.moveTo(at.timeline, { leg: at.position.leg, millis: Math.min(length, at.position.millis + Math.max(0, ms)) });
    } else if (waiting.kind === "end") this.here.play(false);
    else if (this.now.byItself && this.now.pending === null) {
      if (waiting.kind === "choice") {
        if (waiting.taken !== null && this.now.answers[waiting.step] === waiting.taken) this.passOn();
      } else {
        this.waited += Math.max(0, ms);
        if (this.waited >= (at.timeline.steps[waiting.step]?.reading ?? FALLBACK_READING)) this.passOn();
      }
    }
  }

  /**
   * Goes on past the wait at the playhead; with another answer than the timeline's, it first asks the server.
   *
   * @param answer - the outcome picked at a choice, if any
   */
  goOn(answer?: string): void {
    const waiting = this.waiting();
    if (waiting?.kind === "choice" && answer !== undefined) {
      this.answer(waiting.step, answer);
      if (answer !== waiting.taken) {
        this.set({ pending: waiting.step });
        return;
      }
    }
    if (waiting !== null && waiting.kind !== "end") this.passOn();
  }

  /** Skips like a player: on to the next choice or the end. */
  skip(): void {
    const at = this.at();
    if (at === null) return;
    const isChoice = (step: string): boolean => (at.timeline.steps[step]?.ways.length ?? 0) > 0;
    this.moveTo(at.timeline, skipTarget(at.track, at.position, isChoice));
  }

  /** Goes to the beginning of the scene. */
  fromTop(): void {
    this.waited = 0;
    this.here.moveTo(null, 0);
  }

  /** Goes to the next step and pauses. */
  stepForward(): void {
    this.stepTo((track, position) => nextMark(track, position));
  }

  /** Goes to the step before and pauses. */
  stepBack(): void {
    this.stepTo((track, position) => previousMark(track, position));
  }

  /**
   * Plays from the beginning of a step.
   *
   * @param step - the id of the step
   * @returns `false` when the step is not played on the ways taken, or where nothing is known
   */
  fromHere(step: string): boolean {
    const timeline = this.now.timeline;
    const position = timeline === null ? null : positionOf(timeline, { step, millis: 0 });
    if (timeline === null || position === null) return false;
    this.moveTo(timeline, position);
    this.here.play(true);
    return true;
  }

  /**
   * Reads what the scene waits for at the playhead.
   *
   * @returns the wait, or `null` while time passes or without a timeline
   */
  waiting(): Waiting | null {
    const at = this.at();
    const stop = at === null ? null : stopAt(at.track, at.position);
    if (at === null || stop === null) return null;
    if (stop.kind === "end") return { kind: "end" };
    const step = at.timeline.steps[stop.step];
    return (step?.ways.length ?? 0) > 0 ? { kind: "choice", step: stop.step, taken: takenOf(at.timeline, stop.step) } : { kind: "line", step: stop.step };
  }

  /**
   * Reads the picture at the playhead.
   *
   * @returns the picture, the same object while neither timeline nor playhead change; `null` without a timeline
   */
  picture(): Picture | null {
    const at = this.at();
    if (at === null) return null;
    const { shown } = this;
    if (shown?.timeline === at.timeline && shown.position.leg === at.position.leg && shown.position.millis === at.position.millis) return shown.picture;
    this.shown = { timeline: at.timeline, position: at.position, picture: pictureAt(at.timeline, at.position) };
    return this.shown.picture;
  }

  private at(): { readonly timeline: Timeline; readonly track: Track; readonly position: Position } | null {
    const { timeline } = this.now;
    if (timeline === null) return null;
    const track = trackOf(timeline);
    return { timeline, track, position: positionOf(timeline, this.here.state().playhead) ?? { leg: 0, millis: 0 } };
  }

  private passOn(): void {
    const at = this.at();
    const next = at === null ? null : goOn(at.track, at.position);
    if (at === null || next === null) return;
    this.moveTo(at.timeline, next);
  }

  private stepTo(move: (track: Track, position: Position) => Position | null): void {
    const at = this.at();
    const next = at === null ? null : move(at.track, at.position);
    this.here.play(false);
    if (at !== null && next !== null) this.moveTo(at.timeline, next);
  }

  private moveTo(timeline: Timeline, position: Position): void {
    const playhead = playheadOf(timeline, position);
    if (playhead.step !== this.here.state().playhead.step) this.waited = 0;
    this.here.moveTo(playhead.step, playhead.millis);
  }

  private set(change: Partial<ClockState>): void {
    this.now = { ...this.now, ...change };
    for (const listener of [...this.listeners]) listener();
  }
}

/**
 * Reads the outcome a timeline plays at a choice.
 *
 * @param timeline - the timeline
 * @param step - the id of the choice
 * @returns the outcome of the way taken, or `null`
 */
function takenOf(timeline: Timeline, step: string): string | null {
  return timeline.steps[step]?.ways.find((way) => way.taken)?.outcome ?? null;
}

/**
 * Reads the clock's state in a component.
 *
 * @param clock - the clock
 * @param read - picks what the component needs; it must return the same value while the state is the same
 * @returns what `read` picked
 */
export function useClock<T>(clock: PreviewClock, read: (state: ClockState) => T): T {
  return useSyncExternalStore(clock.subscribe, () => read(clock.state()));
}

/**
 * Reads the picture at the playhead in a component; the stage and the sound draw from it.
 *
 * @param clock - the clock
 * @param here - where the person is, the same the clock was made with
 * @returns the picture, or `null` without a timeline
 */
export function usePicture(clock: PreviewClock, here: Here): Picture | null {
  const subscribe = useCallback(
    (listener: () => void): (() => void) => {
      const off = [clock.subscribe(listener), here.subscribe(listener)];
      return () => off.forEach((each) => each());
    },
    [clock, here],
  );
  return useSyncExternalStore(subscribe, () => clock.picture());
}
