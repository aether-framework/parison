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
 * One entry of a list of a document, with the question whether to keep it when someone else deleted it.
 *
 * @packageDocumentation
 */

import type { KeptEntry, RemovedEntry } from "@parison/module-sdk";
import { Split } from "lucide-react";
import { useRef } from "react";
import type { ReactElement, ReactNode } from "react";

import { Button } from "../controls/button.tsx";
import { cn } from "../lib/cn.ts";
import { useUiT } from "../lib/messages.ts";

/** What {@link KeptEntryItem} takes: the entry as the SDK's `useKeptEntries` or `useKeptItems` gives it, and its fields. */
export interface KeptEntryItemProps {
  /** The entry's row of the hook. */
  readonly row: Pick<KeptEntry<never, never>, "ref" | "scope" | "removed">;
  /** Whether the document can be edited now; otherwise the entry cannot be brought back. */
  readonly canEdit: boolean;
  /** Called when the person left the entry deleted, so that the view gives the keyboard a place. */
  readonly onGone: () => void;
  /**
   * The element of the entry: `div` for one shown outside a list, such as the content of a tab.
   *
   * @defaultValue `"li"`
   */
  readonly as?: "li" | "div";
  /**
   * Why the entry cannot be kept yet, such as a name another entry has by now; the sentence is shown with the question
   * and "Keep it" waits until it is `null` again, while the rest of the document goes on saving.
   *
   * @defaultValue nothing blocks keeping the entry
   */
  readonly keepBlocked?: string | null | undefined;
  /** The entry's fields. */
  readonly children: ReactNode;
  /** Classes of the list item. */
  readonly className?: string | undefined;
  /** Classes of the element around the fields. */
  readonly fieldsClassName?: string | undefined;
}

/**
 * Shows one entry of `useKeptEntries` or `useKeptItems` as a list item: its fields, and under them the question when
 * someone else deleted it, or brought it back in another version before the person answered.
 *
 * @remarks
 * `KeptEntries` shows a whole list this way; use the item itself for a list that mixes these entries with others. The
 * question is announced and never takes the keyboard. Once the person keeps the entry, the keyboard is back in the
 * field they typed in.
 *
 * @param props - the entry
 * @returns the list item
 */
export function KeptEntryItem({ row, canEdit, onGone, keepBlocked, as: Element = "li", children, className, fieldsClassName }: KeptEntryItemProps): ReactElement {
  const { ref, scope, removed } = row;
  const fields = useRef<HTMLDivElement>(null);
  const typedIn = useRef<HTMLElement | null>(null);
  const toField = (): void => (typedIn.current?.isConnected === true ? typedIn.current : fields.current?.querySelector<HTMLElement>("input, textarea"))?.focus();
  const keep = (): void => {
    removed?.keep();
    toField();
  };
  const letGo = (): void => {
    removed?.letGo();
    // The other version takes the place of the person's in the same fields; a deleted entry takes them along.
    (removed?.returned === true ? toField : onGone)();
    // A field that held typing the person let go of starts anew, so the keyboard goes into its successor.
    if (removed?.returned === true) queueMicrotask(toField);
  };
  return (
    <Element ref={ref} className={className}>
      <div ref={fields} className={fieldsClassName} onFocus={(event) => { typedIn.current = event.target; }}>
        {scope(children)}
      </div>
      <Question removed={removed} canEdit={canEdit} blocked={keepBlocked ?? null} onKeep={keep} onLetGo={letGo} />
    </Element>
  );
}

/**
 * The question, in a place that is always there, so that the sentence coming into it is announced.
 *
 * @param props - who deleted the entry or saved it again, and the answers
 * @returns the place, empty while nothing is asked
 */
function Question(props: {
  readonly removed: RemovedEntry | null;
  readonly canEdit: boolean;
  readonly blocked: string | null;
  readonly onKeep: () => void;
  readonly onLetGo: () => void;
}): ReactElement {
  const t = useUiT();
  const { removed } = props;
  const person = removed?.by?.displayName;
  const returned = removed?.returned === true;
  const said = returned ? (person === undefined ? t("entryReturnedBySomeone") : t("entryReturned", { person })) : person === undefined ? t("entryBySomeone") : t("entryRemoved", { person });
  return (
    <div className={cn(removed !== null && "mt-2 flex flex-col gap-1.5 rounded-[10px] border border-state-outdated-text/40 bg-state-outdated-text/5 px-3 py-2 text-ui")}>
      <div aria-live="polite" className={cn(removed !== null && "flex flex-col gap-1.5")}>
        {removed === null ? null : (
          <>
            <p className="flex items-start gap-2 text-pretty">
              <Split aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-outdated-text" />
              <span className="min-w-0">{said}</span>
            </p>
            <p className="text-caption text-pretty text-text-secondary">{t(returned ? "entryReturnedHint" : "entryRemovedHint")}</p>
            {props.blocked === null ? null : <p className="text-caption text-pretty text-state-problem-text">{props.blocked}</p>}
          </>
        )}
      </div>
      {removed === null ? null : (
        <div className="flex flex-wrap justify-end gap-1.5">
          <Button type="button" variant="tertiary" size="sm" onClick={props.onLetGo}>
            {!returned ? t("entryLetGo") : person === undefined ? t("entryTakeSomeone") : t("entryTake", { person })}
          </Button>
          <Button type="button" variant="secondary" size="sm" disabled={!props.canEdit || props.blocked !== null} onClick={props.onKeep}>
            {t(returned ? "entryKeepMine" : "entryKeep")}
          </Button>
        </div>
      )}
    </div>
  );
}
