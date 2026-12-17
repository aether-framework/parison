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
 * What a play-through shows: the lines said and the answers given so far, in order, with what was assumed on the way.
 *
 * @packageDocumentation
 */

import type { NodeJson } from "../script/document.ts";
import { answerSlot, lineSlot } from "../texts/place.ts";
import type { Pick, Played, PlayNote } from "./wire.ts";

/** One thing the play-through shows. */
export type Beat =
  | {
      /** A line somebody says. */
      readonly is: "line";
      /** The line's node. */
      readonly node: string;
      /** The name of its text. */
      readonly slot: string;
      /** The participant who says it; absent for a narrator. */
      readonly speaker?: string;
    }
  | {
      /** An answer the player gave. */
      readonly is: "answer";
      /** The choice's node. */
      readonly node: string;
      /** The name of the answer's text. */
      readonly slot: string;
    }
  | {
      /** Something that was assumed or passed over. */
      readonly is: "note";
      /** The note. */
      readonly note: PlayNote;
    };

/**
 * Lists what a play-through shows.
 *
 * @remarks
 * A node the conversation no longer has, such as one deleted while the answer was on its way, is passed over.
 *
 * @param played - the server's answer
 * @param nodes - the conversation's nodes as they are on the screen
 * @returns the beats in order
 */
export function beatsOf(played: Played, nodes: readonly NodeJson[]): readonly Beat[] {
  const byId = new Map(nodes.map((node) => [node.id, node]));
  const notes = (step: number): Beat[] => played.notes.filter((note) => note.step === step).map((note) => ({ is: "note", note }));
  const beats: Beat[] = [];
  played.steps.forEach((step, index) => {
    beats.push(...notes(index));
    const node = byId.get(step.node);
    if (node?.kind === "line") {
      const speaker = (node.line as { readonly speaker?: unknown } | undefined)?.speaker;
      beats.push({ is: "line", node: node.id, slot: lineSlot(node.id), ...(typeof speaker === "string" ? { speaker } : {}) });
    } else if (node?.kind === "choice" && step.outcome !== undefined && !step.outcome.startsWith("*")) {
      beats.push({ is: "answer", node: node.id, slot: answerSlot(node.id, step.outcome) });
    }
  });
  beats.push(...notes(played.steps.length));
  return beats;
}

/**
 * Keeps the picks the conversation still has room for; the others no longer fit after it changed.
 *
 * @param picks - the picks sent
 * @param played - the answer to them
 * @returns the picks that fitted, the same array when all did
 */
export function fitting(picks: readonly Pick[], played: Played): readonly Pick[] {
  return played.used >= picks.length ? picks : picks.slice(0, Math.max(0, played.used));
}

/**
 * Returns the part a play starts at when the person stands on a row: the part itself, or the part an answer or a way
 * belongs to.
 *
 * @param at - the key of the row the person stands on; `null` when none
 * @param nodes - the conversation's nodes
 * @returns the part's id; `null` on the end of the conversation, an empty way and a part the conversation lacks
 */
export function startOf(at: string | null, nodes: readonly NodeJson[]): string | null {
  if (at === null || at.endsWith("+")) return null;
  const slash = at.indexOf("/");
  const id = slash < 0 ? at : at.slice(0, slash);
  return nodes.some((node) => node.id === id) ? id : null;
}
