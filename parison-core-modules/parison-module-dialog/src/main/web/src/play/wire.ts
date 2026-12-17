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
 * What the server's play action takes and answers. It plays from the start again with every pick so far, so the
 * browser keeps nothing but the picks, and the conversation it sends is the one on the screen, drafts included.
 *
 * @packageDocumentation
 */

import { actionRef } from "@parison/module-sdk";
import type { ExplanationJson, LocalizedTextJson } from "@parison-api/core.world";

/** One choice the person made: an answer, a way of a condition, or "go on". */
export interface Pick {
  /** The node the choice was made at. */
  readonly node: string;
  /** The way taken, as an option of the stop names it. */
  readonly outcome: string;
}

/** What the play action is asked. */
export interface PlayRequest {
  /** The conversation as it is on the screen; it counts instead of the stored one. */
  readonly content: unknown;
  /** The node to start at; the beginning when missing. */
  readonly from?: string;
  /** What the person chose, in order. */
  readonly picks: readonly Pick[];
  /** What to assume about the world at the start, as a {@link Played.start} gave it; the world as it is when missing. */
  readonly world?: Readonly<Record<string, unknown>>;
}

/** Something that can be chosen where the play stopped. */
export interface PlayOption {
  /** The way, sent back as the outcome of the pick. */
  readonly outcome: string;
  /** Whether it can be taken: `offered`, `maybe` (cannot be decided), `not-now`, `taken` (only once, already). */
  readonly state: "offered" | "maybe" | "not-now" | "taken";
  /** The name of its text, for an answer or a way of another module's node. */
  readonly text?: string;
  /** Why it is offered or not; missing without a condition. */
  readonly explanation?: ExplanationJson;
}

/** Where and why the play stopped. */
export interface PlayStop {
  /** Why: `choice`, `ask`, `call`, `end`, `over`, `nowhere`, `loop`, `too-long`, or a code a later version adds. */
  readonly why: string;
  /** The node it stands at; missing only when the conversation is over. */
  readonly node?: string;
  /** What can be chosen. */
  readonly options: readonly PlayOption[];
}

/** Something the play assumed or passed over. */
export interface PlayNote {
  /** The index of the step it happened at. */
  readonly step: number;
  /** The node. */
  readonly node: string;
  /** What happened, as a code. */
  readonly why: string;
  /** The words of the module the node belongs to, by language. */
  readonly reason?: LocalizedTextJson;
}

/** A value the game remembers. */
export type PlayValue = boolean | number | string | null | Readonly<Record<string, unknown>>;

/** What the play action answers. */
export interface Played {
  /** How many picks fitted; the rest no longer fit the conversation. */
  readonly used: number;
  /** Every node passed, in order, with the way it was left. */
  readonly steps: readonly { readonly node: string; readonly outcome?: string }[];
  /** Where it stopped. */
  readonly stop: PlayStop;
  /** What was assumed or passed over. */
  readonly notes: readonly PlayNote[];
  /** The answers that can be given only once and were given. */
  readonly taken: readonly Pick[];
  /** Whether everything that is known is sure. */
  readonly sure: boolean;
  /** What is true where it stopped, by key such as `flag:met`. */
  readonly now: Readonly<Record<string, PlayValue>>;
  /** The values at the start of the keys that changed; a missing one was new. */
  readonly before: Readonly<Record<string, PlayValue>>;
  /** The keys that are different now. */
  readonly changed: readonly string[];
  /** What to assume about the world to go on from where it stands still, sent back as {@link PlayRequest.world}. */
  readonly start: Readonly<Record<string, unknown>>;
}

/** Plays a conversation from the start with the picks so far. */
export const PLAY = actionRef<PlayRequest, Played>("core.dialog.play", 1);

/** What the ways action is asked. */
export interface WaysRequest {
  /** The conversation as it is on the screen; it counts instead of the stored one. */
  readonly content: unknown;
}

/** A way through a part of another module, as the module reads it from the part's own data. */
export interface ToldWay {
  /** The id the parts inside name the way by. */
  readonly outcome: string;
  /** What stands above the parts inside; missing when the module names none. */
  readonly title?: LocalizedTextJson;
  /** The name of its text; missing without one. */
  readonly text?: string;
}

/** What the server knows of the ways through one part of another module. */
export interface ToldNode {
  /**
   * `known` when `ways` are all of them; `module-off`, `unreadable` or `too-many` when they are not known, or a code a
   * later version adds, which counts the same.
   */
  readonly state: string;
  /** The ways; empty unless they are known. */
  readonly ways: readonly ToldWay[];
}

/** What the ways action answers. */
export interface ToldWays {
  /** Every part of another module in the conversation, by its id. */
  readonly nodes: Readonly<Record<string, ToldNode>>;
}

/** Asks which ways the parts of other modules have, as their modules read them from the parts' own data. */
export const WAYS = actionRef<WaysRequest, ToldWays>("core.dialog.ways", 1);
