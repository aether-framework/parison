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
 * The one way the rig editor changes its rig: through the guard, asking before work goes.
 *
 * @packageDocumentation
 */

import { useConfirm, useToast } from "@parison/module-sdk";
import type { DocumentHandle, KeptEntry } from "@parison/module-sdk";
import { useMemo } from "react";

import type { RigJson } from "../appearance/compose/compose.ts";

import { rigMessages } from "./messages.ts";
import { commitRig } from "./model/guard.ts";
import type { RigLoss } from "./model/guard.ts";

/** How a change is made. */
export interface RigChangeOptions {
  /** The label of the undo step. */
  readonly label: string;
  /** The places the person aimed the change at; they go without a question. */
  readonly intended?: ReadonlySet<RigLoss>;
  /** How many characters wear a part the change takes away, when the caller knows. */
  readonly wornBy?: number;
}

/** Changes the rig: called, it asks first when the change would take work away; {@link RigChange.now} never asks. */
export interface RigChange {
  /**
   * Changes the rig, asking first when the change would take work away.
   *
   * @param edit - makes the next rig from the current one; called again on the rig as it is when the change applies
   * @param options - the label and what the change aims at
   * @returns whether the change was made
   */
  (edit: (rig: RigJson) => RigJson, options: RigChangeOptions): Promise<boolean>;
  /**
   * Changes the rig at once without asking anything, for a change the person did not trigger just now (typing stored
   * because the page goes away or the field unmounts). A change that would take work away is not made, since nobody is
   * there to agree to it.
   *
   * @param edit - makes the next rig from the current one
   * @param options - the label of the undo step
   * @returns whether the change was made
   */
  readonly now: (edit: (rig: RigJson) => RigJson, options: RigChangeOptions) => boolean;
}

/** No place aimed at. */
const NONE: ReadonlySet<RigLoss> = new Set();

/** Translates a rig editor string. */
type Translate = ReturnType<typeof rigMessages.useT>;

/**
 * Names the places a change would take away, in words, leaving out what goes with something already named: an
 * animation's directions, a slot's parts and rules.
 *
 * @param rig - the rig before the change
 * @param lost - the places
 * @param t - translates
 * @returns the names, joined for a sentence
 */
export function describeLosses(rig: RigJson, lost: readonly RigLoss[], t: Translate): string {
  const set = new Set(lost);
  const nameOf = <T extends { readonly name: string }>(items: readonly T[], match: (each: T) => boolean, fallback: string): string => items.find(match)?.name ?? fallback;
  const directionName = (key: string): string => nameOf(rig.directions, (each) => each.key === key, key);
  const words: string[] = [];
  for (const place of lost) {
    const at = place.indexOf(":");
    const kind = place.slice(0, at);
    const subject = place.slice(at + 1);
    if (kind === "direction") words.push(t("confirm.direction", { name: directionName(subject) }));
    else if (kind === "animation") words.push(t("confirm.animation", { name: nameOf(rig.animations, (each) => each.key === subject, subject) }));
    else if (kind === "facing") {
      const [animation = "", direction = ""] = subject.split("@");
      if (set.has(`animation:${animation}`) || set.has(`direction:${direction}`)) continue;
      words.push(t("confirm.facing", { animation: nameOf(rig.animations, (each) => each.key === animation, animation), direction: directionName(direction) }));
    } else if (kind === "slot") words.push(t("confirm.slot", { name: nameOf(rig.slots, (each) => each.key === subject, subject) }));
    else if (kind === "part") {
      const part = rig.parts.find((each) => each.id === subject);
      if (part !== undefined && set.has(`slot:${part.slot}`)) continue;
      words.push(t("confirm.part", { name: part?.name ?? subject }));
    } else {
      const rule = rig.rules.find((each) => each.id === subject);
      if (rule !== undefined && set.has(`slot:${rule.slot}`)) continue;
      words.push(t("confirm.rule", { name: rule?.name ?? subject }));
    }
  }
  return words.join(", ");
}

/**
 * Returns the guarded change of a rig: a change that would take away work asks first, and is dropped with a notice
 * when the rig has changed meanwhile so that it would take more than the person agreed to.
 *
 * @param handle - the rig's document
 * @returns the change
 */
export function useRigChange(handle: DocumentHandle<RigJson>): RigChange {
  const confirm = useConfirm();
  const toast = useToast();
  const t = rigMessages.useT();
  return useMemo<RigChange>(() => {
    /**
     * Applies the edit to the rig as it is then, with the losses agreed to.
     *
     * @param edit - the edit
     * @param options - the label and what the change aims at
     * @param confirmed - the losses the person agreed to, or `false` when none
     * @returns whether the change was made
     */
    const apply = (edit: (rig: RigJson) => RigJson, options: RigChangeOptions, confirmed: ReadonlySet<RigLoss> | false): boolean => {
      const intended = options.intended ?? NONE;
      let applied = false;
      let dropped = false;
      handle.change(
        (current) => {
          const outcome = commitRig(current, edit(current), intended, confirmed);
          applied = outcome.kind === "done";
          dropped = outcome.kind === "unchanged" && confirmed !== false;
          return outcome.kind === "done" ? outcome.content : current;
        },
        { label: options.label },
      );
      if (dropped) toast({ kind: "error", message: t("confirm.dropped") });
      return applied;
    };
    const change = async (edit: (rig: RigJson) => RigJson, options: RigChangeOptions): Promise<boolean> => {
      const intended = options.intended ?? NONE;
      const before = handle.content;
      const first = commitRig(before, edit(before), intended, false);
      if (first.kind === "unchanged") return false;
      let confirmed: ReadonlySet<RigLoss> | false = false;
      if (first.kind === "ask") {
        const worn = options.wornBy === undefined || options.wornBy === 0 ? "" : `${t("confirm.wornBy", { count: options.wornBy })} `;
        const agreed = await confirm({
          title: t("confirm.title"),
          description: t("confirm.body", { what: describeLosses(before, first.lost, t) }),
          consequence: `${worn}${t("confirm.consequence")}`,
          confirmLabel: t("confirm.label"),
          destructive: true,
        });
        if (!agreed) return false;
        confirmed = new Set(first.lost);
      }
      return apply(edit, options, confirmed);
    };
    const now = (edit: (rig: RigJson) => RigJson, options: RigChangeOptions): boolean => {
      const before = handle.content;
      const first = commitRig(before, edit(before), options.intended ?? NONE, false);
      return first.kind === "done" && apply(edit, options, false);
    };
    return Object.assign(change, { now });
  }, [confirm, handle, t, toast]);
}

/**
 * Returns how the fields of one entry of the rig change it: through the guard as everything else, or, for an entry
 * someone else deleted while it was typed in, in what the person keeps of it. Such a change asks nothing; one that
 * would take work away is not made.
 *
 * @param row - the entry, as `useKeptEntries` gives it
 * @param change - the guarded change of the rig
 * @returns the change for the entry's fields
 */
export function changeOfEntry(row: Pick<KeptEntry<RigJson, never>, "removed" | "change">, change: RigChange): RigChange {
  if (row.removed === null) return change;
  const now: RigChange["now"] = (edit, options) => {
    let done = false;
    const outcome = row.change(
      (current) => {
        const commit = commitRig(current, edit(current), options.intended ?? NONE, false);
        done = commit.kind === "done";
        return commit.kind === "done" ? commit.content : current;
      },
      { label: options.label },
    );
    return done && outcome === "applied";
  };
  return Object.assign((edit: (rig: RigJson) => RigJson, options: RigChangeOptions) => Promise.resolve(now(edit, options)), { now });
}
