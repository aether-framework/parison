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
 * The question before a structural change made by someone whose work it is not: approving a translation without
 * reviewing, renaming a key or creating a string without writing the source.
 *
 * @packageDocumentation
 */

import { useCallback, useMemo } from "react";

import { useConfirm, usePermissions, usePersonActivities } from "@parison/module-sdk";
import type { ProjectRole } from "@parison/module-sdk";

import { messages } from "../messages.ts";

/**
 * A structural change, by the activity whose work it is.
 */
export type StructuralChange = "approve" | "renameKey" | "createString";

/** The activity each structural change belongs to. */
const OWNER: Readonly<Record<StructuralChange, string>> = {
  approve: "review",
  renameKey: "write-source",
  createString: "write-source",
};

/**
 * Tells whether a structural change asks first: when the person said what they do, none of it is the change's
 * activity, and they do not lead the project.
 *
 * @remarks
 * A person who has not said what they do is not asked: every activity counts as theirs until they choose. Owners and
 * administrators lead the project and change its structure as part of that. The question only slows a change down;
 * it is not a permission, which the project's roles decide.
 *
 * @example
 * ```ts
 * asksFirst("approve", ["translate"], "EDITOR"); // true: a translator approves without reviewing
 * asksFirst("approve", ["review"], "EDITOR"); // false
 * asksFirst("createString", null, "EDITOR"); // false: nothing chosen yet
 * asksFirst("renameKey", ["translate"], "OWNER"); // false
 * ```
 *
 * @param change - the change
 * @param activities - the module's activities the person chose, or `null` while they have not chosen
 * @param role - the person's role in the project
 * @returns `true` when the change asks first
 */
export function asksFirst(change: StructuralChange, activities: readonly string[] | null, role: ProjectRole): boolean {
  return activities !== null && !activities.includes(OWNER[change]) && role !== "OWNER" && role !== "ADMIN";
}

/**
 * The questions before structural changes, each resolving to whether to go on.
 */
export interface StructuralQuestions {
  /**
   * Asks before approving translations, if the person does not review.
   *
   * @param count - how many translations are approved at once
   * @param language - the language they are in, by name
   * @returns whether to approve
   */
  readonly approve: (count: number, language: string) => Promise<boolean>;
  /**
   * Asks before renaming a key, if the person does not write the source.
   *
   * @param from - the key now
   * @param to - the new key
   * @returns whether to rename it
   */
  readonly renameKey: (from: string, to: string) => Promise<boolean>;
  /**
   * Asks before starting a new string, if the person does not write the source.
   *
   * @returns whether to start it
   */
  readonly createString: () => Promise<boolean>;
}

/**
 * Returns the questions a view asks before a structural change by someone whose work it is not.
 *
 * @remarks
 * Each question says what the change does to others, in the kit's confirmation dialog, and resolves at once to `true`
 * for a person whose work the change is (see {@link asksFirst}). Approving tells that reviewers will no longer see the
 * text; renaming a key and creating a string tell that the game finds its texts by key, so a developer has to follow.
 *
 * @returns the questions
 */
export function useStructuralQuestions(): StructuralQuestions {
  const t = messages.useT();
  const confirm = useConfirm();
  const { role } = usePermissions();
  const person = usePersonActivities();
  const activities = person.chosen ? person.own : null;

  const asks = useCallback((change: StructuralChange) => asksFirst(change, activities, role), [activities, role]);

  return useMemo(
    (): StructuralQuestions => ({
      approve: (count, language) =>
        asks("approve")
          ? confirm({
              title: t("structural.approve.title", { count, language }),
              description: t("structural.approve.text"),
              consequence: t("structural.approve.consequence", { count }),
              confirmLabel: t("structural.approve.confirm", { count }),
              cancelLabel: t("structural.cancel"),
            })
          : Promise.resolve(true),
      renameKey: (from, to) =>
        asks("renameKey")
          ? confirm({
              title: t("structural.rename.title", { from, to }),
              description: t("structural.rename.text"),
              consequence: t("structural.rename.consequence", { from }),
              confirmLabel: t("structural.rename.confirm"),
              cancelLabel: t("structural.rename.keep"),
            })
          : Promise.resolve(true),
      createString: () =>
        asks("createString")
          ? confirm({
              title: t("structural.create.title"),
              description: t("structural.create.text"),
              consequence: t("structural.create.consequence"),
              confirmLabel: t("structural.create.confirm"),
              cancelLabel: t("structural.cancel"),
            })
          : Promise.resolve(true),
    }),
    [asks, confirm, t],
  );
}
