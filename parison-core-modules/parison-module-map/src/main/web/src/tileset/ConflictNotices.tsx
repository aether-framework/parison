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
 * The conflicts of the place a person works on in the tileset editor, each with its two choices.
 *
 * @packageDocumentation
 */

import type { DocumentConflict } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { Split } from "lucide-react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";

/**
 * Says a value of a conflict in a few words, or `null` for one only the tileset's own words can say.
 *
 * @param value - the value
 * @param removed - the word for a removed place
 * @returns the words, or `null` for an object or an array
 */
function valueWords(value: unknown, removed: string): string | null {
  if (value === undefined || value === null) {
    return removed;
  }
  if (typeof value === "string") {
    return `“${value}”`;
  }
  return typeof value === "object" ? null : String(value);
}

/**
 * Shows conflicts where the person works: who changed which place while they were changing it, both values where
 * they are short, what keeping theirs does where the place is one value as a whole (a set of terrains, an animation, a
 * mask), and the two choices.
 *
 * @remarks
 * The panel already shows the other person's version, since the content holds it; the person's own waits in the
 * conflict until they choose. The document header lists the same conflicts, so one decided here is gone there too.
 *
 * @param props - the conflicts to show; nothing renders without any
 * @returns the notices, or nothing
 */
export function ConflictNotices(props: { readonly conflicts: readonly DocumentConflict[] }): ReactElement | null {
  const t = messages.useT();
  if (props.conflicts.length === 0) {
    return null;
  }
  return (
    <ul className="flex flex-col gap-2">
      {props.conflicts.map((conflict) => {
        const person = conflict.by?.displayName ?? t("tilesetEdit.conflict.someone");
        const values = { person, place: conflict.place };
        const said = conflict.theirs === undefined
          ? t("tilesetEdit.conflict.removedByThem", values)
          : conflict.mine === undefined
            ? t("tilesetEdit.conflict.removedByYou", values)
            : t("tilesetEdit.conflict.changed", values);
        const removed = t("tilesetEdit.conflict.removed");
        const theirs = valueWords(conflict.theirs, removed);
        const mine = valueWords(conflict.mine, removed);
        return (
          <li key={conflict.id} className="flex flex-col gap-1.5 rounded-[10px] border border-state-outdated-text/40 bg-state-outdated-text/5 px-3 py-2 text-ui">
            <p className="flex items-start gap-2 text-pretty">
              <Split aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-outdated-text" />
              <span className="min-w-0">{said}</span>
            </p>
            {theirs === null || mine === null || conflict.keepMineEffect !== undefined ? null : <p className="figures text-caption text-text-secondary">{t("tilesetEdit.conflict.values", { theirs, mine })}</p>}
            {conflict.keepMineEffect === undefined ? null : (
              <p className="text-caption text-pretty text-text-secondary">{t("tilesetEdit.conflict.keepEffect", { effect: conflict.keepMineEffect })}</p>
            )}
            <div className="flex flex-wrap justify-end gap-1.5">
              <Button variant="tertiary" size="sm" onClick={conflict.takeTheirs}>
                {conflict.by === null ? t("tilesetEdit.conflict.takeSomeone") : t("tilesetEdit.conflict.take", { person })}
              </Button>
              <Button variant="secondary" size="sm" onClick={conflict.keepMine}>
                {t("tilesetEdit.conflict.keep")}
              </Button>
            </div>
          </li>
        );
      })}
    </ul>
  );
}
