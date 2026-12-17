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
 * The editor's way of changing a character: every edit passes the safety net, and an edit that would take away a
 * value the person entered asks first, naming what goes. The edit is applied to the document as it is when it is
 * stored, not as the person saw it; if by then it would take away more than the person agreed to, it is dropped.
 *
 * @packageDocumentation
 */

import { useConfirm } from "@parison/module-sdk";
import type { ChangeOutcome, DocumentHandle } from "@parison/module-sdk";
import { useCallback } from "react";

import type { CharacterJson } from "../model/inheritance.ts";

import { sectionMessages } from "./messages.ts";
import { commit } from "./model/guard.ts";
import type { Place } from "./model/guard.ts";

/** How an edit is applied. */
export interface GuardedOptions {
  /** The label of the undo step. */
  readonly label: string;
  /** The places the edit removes on purpose, without a question. */
  readonly removes?: ReadonlySet<Place>;
  /**
   * Names a place for the question, in words the person knows, such as "the relation with Mara".
   *
   * @param place - the place that would go
   * @returns its name
   */
  readonly describe: (place: Place) => string;
}

/**
 * Changes a character document through the safety net.
 *
 * @param handle - the document to change; the open one, or another character's that stores a relation
 * @param edit - the edit, applied to the content as it is at that moment
 * @param options - the undo label, the intended removals and how to name what would go
 * @returns whether the edit was applied
 */
export type GuardedChange = (handle: DocumentHandle<CharacterJson>, edit: (content: CharacterJson) => CharacterJson, options: GuardedOptions) => Promise<boolean>;

/** No place removed on purpose. */
const NONE: ReadonlySet<Place> = new Set();

/**
 * Changes a character document at once, for a field that has to know whether its value was taken. It never asks, so it
 * is for edits that take nothing away; one that would is not made.
 *
 * @param handle - the document to change
 * @param edit - the edit, applied to the content as it is at that moment; `null` when the document cannot take it now
 * @param label - the label of the undo step
 * @returns `false` when the value was not taken and is still the person's to store
 */
export function changeNow(handle: DocumentHandle<CharacterJson>, edit: (content: CharacterJson) => CharacterJson | null, label: string): boolean {
  let refused = false;
  const outcome = handle.change(
    (current) => {
      const next = edit(current);
      const judged = next === null ? null : commit(current, next, NONE, false);
      refused = judged === null || judged.kind === "ask";
      return judged?.kind === "done" ? judged.content : current;
    },
    { label },
  );
  return !refused && took(outcome);
}

/**
 * Tells whether a document dealt with a change, rather than refusing it whole because it is locked or read-only.
 *
 * @param outcome - what became of the change
 * @returns whether nothing is left to store
 */
export function took(outcome: ChangeOutcome): boolean {
  return outcome === "applied" || outcome === "unchanged";
}

/**
 * Returns the guarded change of the editor.
 *
 * @returns the function that applies an edit after the person agreed to every loss
 */
export function useGuardedChange(): GuardedChange {
  const confirm = useConfirm();
  const t = sectionMessages.useT();
  return useCallback<GuardedChange>(
    async (handle, edit, options) => {
      const removes = options.removes ?? NONE;
      const first = commit(handle.content, edit(handle.content), removes, false);
      if (first.kind === "unchanged") return false;
      let confirmed: ReadonlySet<Place> | false = false;
      if (first.kind === "ask") {
        const what = [...new Set(first.lost.map(options.describe))].join(", ");
        const agreed = await confirm({
          title: t("inherit.confirmTitle"),
          description: t("inherit.confirmBody", { what }),
          consequence: t("inherit.confirmConsequence"),
          confirmLabel: t("inherit.confirmLabel"),
          destructive: true,
        });
        if (!agreed) return false;
        confirmed = new Set(first.lost);
      }
      let applied = false;
      const became = handle.change(
        (current) => {
          const outcome = commit(current, edit(current), removes, confirmed);
          applied = outcome.kind === "done";
          return outcome.kind === "done" ? outcome.content : current;
        },
        { label: options.label },
      );
      // A place two people changed is locked until the person decides: the document then refuses the edit whole.
      return applied && took(became);
    },
    [confirm, t],
  );
}
