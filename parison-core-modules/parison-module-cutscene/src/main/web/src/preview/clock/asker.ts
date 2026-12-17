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
 * Asks the server when everything in the scene happens, as the person sees the scene while they type. The newest
 * question wins; a failure keeps the last timeline, so the preview plays on offline.
 *
 * @packageDocumentation
 */

import { actionRef } from "@parison/module-sdk";

import type { Timeline } from "../../timeline/timeline.ts";
import type { PreviewClock } from "./previewClock.ts";

/** How long the scene must stay the same before the server is asked, in milliseconds. */
export const ASK_AFTER = 300;

/** What the server is asked: the scene as it is on the screen, and what the person plays it with. */
export interface ReplayInput {
  /** The scene's content as it is on the screen. */
  readonly content: unknown;
  /** The answer picked for each choice, by the step's id. */
  readonly answers: Readonly<Record<string, string>>;
  /** The world to play in as if, in the shape a memory sets it; left out for the project's world. */
  readonly world?: unknown;
  /** Where to assume the cast, by their ids in the scene. */
  readonly places: Readonly<Record<string, unknown>>;
  /** What is said, by the step that says it, so that the server knows how long people read. */
  readonly texts: Readonly<Record<string, string>>;
}

/** The server's action that times a scene. */
export const REPLAY = actionRef<ReplayInput, Timeline>("core.cutscene.replay", 1);

/**
 * Tells why asking failed: a refusal says the server's words, anything else is taken as being offline.
 *
 * @param error - what the action threw
 * @returns `refused` for an answer with a status from 400 to 499, else `offline`
 */
export function whyFailed(error: unknown): "offline" | "refused" {
  const status = typeof error === "object" && error !== null && "status" in error ? error.status : undefined;
  return typeof status === "number" && status >= 400 && status < 500 ? "refused" : "offline";
}

/** Asks the server for the timeline of one preview and gives each answer to its clock. */
export class TimelineAsker {
  private readonly clock: PreviewClock;
  private readonly run: (input: ReplayInput) => Promise<Timeline>;
  private readonly now: () => number;
  private asked = "";
  private ticket = 0;
  private answering = false;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private closed = false;

  /**
   * Makes the asker.
   *
   * @param clock - the clock that gets the answers
   * @param run - runs the server's action
   * @param now - reads the time, in epoch milliseconds
   */
  constructor(clock: PreviewClock, run: (input: ReplayInput) => Promise<Timeline>, now: () => number = Date.now) {
    this.clock = clock;
    this.run = run;
    this.now = now;
  }

  /**
   * Asks about the scene once it stayed the same for {@link ASK_AFTER}; the same question as the last is not asked again.
   *
   * @param input - the question
   * @param atOnce - asks without waiting, as for a picked answer
   */
  ask(input: ReplayInput, atOnce = false): void {
    if (this.closed) return;
    const question = JSON.stringify(input);
    if (this.timer !== null) clearTimeout(this.timer);
    this.timer = null;
    if (question === this.asked) {
      if (!this.answering) this.clock.settled();
      return;
    }
    this.clock.asking();
    if (atOnce) this.send(input, question);
    else this.timer = setTimeout(() => this.send(input, question), ASK_AFTER);
  }

  /** Lets the asker go: nothing more is asked, and answers still on their way are dropped. */
  close(): void {
    this.closed = true;
    if (this.timer !== null) clearTimeout(this.timer);
  }

  private send(input: ReplayInput, question: string): void {
    this.timer = null;
    this.asked = question;
    const ticket = ++this.ticket;
    this.answering = true;
    this.run(input).then(
      (timeline) => {
        if (this.closed || ticket !== this.ticket) return;
        this.answering = false;
        this.clock.answered(timeline, this.now());
      },
      (error: unknown) => {
        if (this.closed || ticket !== this.ticket) return;
        this.answering = false;
        this.asked = "";
        this.clock.failed(whyFailed(error), error instanceof Error ? error.message : null);
      },
    );
  }
}
