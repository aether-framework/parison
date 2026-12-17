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
 * What an edit of a conversation is: a pure function over the document, its name in the undo history and the parts to
 * mark afterward.
 *
 * @packageDocumentation
 */

import type { DialogContent, NodeJson } from "../script/document.ts";

/** The place inside a node: the node, and which way through it. */
export type Inside = NonNullable<NodeJson["in"]>;

/**
 * A place for a node. It names neighbors and not numbers, so it still means the same when a colleague adds a line above
 * in the meantime.
 */
export interface Spot {
  /** The node and the way through it; absent for the top of the conversation. */
  readonly in?: Inside | undefined;
  /** The node before it in the same place; `null` for the first place, absent for the last. */
  readonly after?: string | null;
}

/**
 * Why an edit is not done.
 *
 * @remarks
 * - `gone`: a part it means is no longer there.
 * - `into-itself`: a part would lie in itself.
 * - `too-deep`, `too-many-nodes`, `too-many-answers`: the conversation would pass a limit.
 * - `nothing`: there is nothing to do, such as a part that already stands there.
 */
export type Refusal = "gone" | "into-itself" | "too-deep" | "too-many-nodes" | "too-many-answers" | "nothing";

/** What an edit is called in the undo history: a key below `edit.` in the module's strings. */
export type EditName =
  | "start"
  | "add"
  | "addLine"
  | "change"
  | "speaker"
  | "name"
  | "move"
  | "remove"
  | "dissolve"
  | "bringBack"
  | "addAnswer"
  | "removeAnswer"
  | "moveAnswer"
  | "cast"
  | "paste";

/** An edit. The editor applies it in one change, so it is one entry of the undo history. */
export interface DialogEdit {
  /** Its name. */
  readonly name: EditName;
  /** How many parts it means; the name says "3 parts" for more than one. */
  readonly count?: number;
  /** Edits with the same text that follow one another within a moment are undone together, such as typing in a field. */
  readonly coalesce?: string;
  /** The node to go to afterward; absent to stay. */
  readonly mark?: string;
  /**
   * Tells whether it can be done.
   *
   * @param dialog - the conversation as it is now
   * @returns why not, or `null`
   */
  readonly refused: (dialog: DialogContent) => Refusal | null;
  /**
   * Does it. Calling it again with the same conversation gives the same result: new ids are made before.
   *
   * @param dialog - the conversation as it is now; not changed
   * @returns the new conversation, or the same object when it is refused
   */
  readonly apply: (dialog: DialogContent) => DialogContent;
}

/** The deepest a node can lie: so many nodes around it. The server counts the top level as the first of eight levels. */
export const MOST_DEPTH = 7;

/** The most nodes of a conversation. */
export const MOST_NODES = 2_000;

/** The most answers of a choice. */
export const MOST_ANSWERS = 8;

/** The most answers players take in at a glance; more are possible and the editor says so. */
export const EASY_ANSWERS = 4;

/**
 * Makes an edit from a function that either does it or says why not.
 *
 * @param about - the name and what belongs to it
 * @param work - returns the new conversation or the reason
 * @returns the edit
 */
export function edit(about: Omit<DialogEdit, "refused" | "apply">, work: (dialog: DialogContent) => DialogContent | Refusal): DialogEdit {
  return {
    ...about,
    refused: (dialog) => {
      const done = work(dialog);
      return typeof done === "string" ? done : done === dialog ? "nothing" : null;
    },
    apply: (dialog) => {
      const done = work(dialog);
      return typeof done === "string" ? dialog : done;
    },
  };
}

/**
 * Joins edits into one, which is undone at once, such as a new speaker and their first line.
 *
 * @param edits - the edits in order; the last names the whole and marks
 * @returns the edit; when one of them is refused for a reason, none is done
 */
export function joined(edits: readonly [...DialogEdit[], DialogEdit]): DialogEdit {
  const last = edits.at(-1) as DialogEdit;
  return edit({ name: last.name, ...(last.mark === undefined ? {} : { mark: last.mark }) }, (dialog) => {
    let now = dialog;
    for (const each of edits) {
      const refused = each.refused(now);
      if (refused !== null && refused !== "nothing") return refused;
      now = each.apply(now);
    }
    return now;
  });
}
