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
 * A text of a document, typed in place and saved as the person types.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import type { DocumentHandle, JsonPath } from "@parison/module-sdk";
import { cn, StateIcon, Textarea } from "@parison/ui";
import { useId, useLayoutEffect, useRef, useState } from "react";
import type { ReactElement, RefObject } from "react";

import { messages } from "../messages.ts";
import { TEXT_LIMIT, TEXT_NEARLY_FULL } from "../model/limits.ts";

import { OtherVersion } from "./OtherVersion.tsx";
import { historyState, holdingConflict, missingElement, shownContent, typeText, valueAt } from "./place.ts";

/** The properties of {@link TextPlace}. */
export interface TextPlaceProps<T> {
  /** The document the text is in. */
  readonly document: DocumentHandle<T>;
  /** Where the text is in it. */
  readonly path: JsonPath;
  /** Reads the text. */
  readonly read: (content: T) => string;
  /** Writes the text and leaves everything else. */
  readonly write: (content: T, text: string) => T;
  /** The id of the element that names the field, such as the question it answers. */
  readonly labelledBy: string;
  /** What the change is called in the undo history. */
  readonly changeLabel: string;
  /** The ids of further elements that describe the field, such as a hint. */
  readonly describedBy?: string;
  /** How many lines an empty field has; 3 by default. */
  readonly rows?: number;
  /** Gets the field, to put the keyboard into it. */
  readonly field?: RefObject<HTMLTextAreaElement | null>;
  /** Extra classes of the field, such as a title's size. */
  readonly className?: string;
}

/**
 * Shows a text the person edits in place. Every keystroke goes into the document, which saves itself.
 *
 * @remarks
 * When a colleague saves the same text while the person's own is not saved yet, the field keeps what the person wrote
 * and goes on taking it, and the colleague's text stands under it with the choice between the two. The document's
 * header names the same choice, so it is found also when the field is not on the screen.
 *
 * When a colleague removes what the text is in, such as the note, while the person is in the field, the text stays and
 * goes on taking what is typed, and the choice is whether it comes back with that text. A list must not drop the field
 * meanwhile: show it with {@link TextList}.
 *
 * @typeParam T - the content of the document
 * @param props - the properties
 * @returns the field
 */
export function TextPlace<T>({ document, path, read, write, labelledBy, changeLabel, describedBy, rows = 3, field, className }: TextPlaceProps<T>): ReactElement {
  const t = messages.useT();
  const id = useId();
  const own = useRef<HTMLTextAreaElement | null>(null);
  const element = field ?? own;
  const history = historyState(document.history);
  const gone = missingElement(document.held, path);
  const conflict = holdingConflict(document.conflicts, path);
  // The content as it was while the text was still in it, with the person's own version in it.
  const [seen, setSeen] = useState({ content: document.held, history });
  if (gone === null && (seen.content !== document.held || seen.history !== history)) setSeen({ content: document.held, history });
  const base = shownContent(document, { path, seen: seen.content });
  const text = read(base);
  const removed = conflict === undefined ? gone !== null : conflict.path.length < path.length && conflict.theirs === undefined;
  const theirs = conflict === undefined || removed ? "" : read(document.content);
  const decided = useRef(false);
  useLayoutEffect(() => {
    const area = element.current;
    if (decided.current) {
      decided.current = false;
      area?.focus();
    }
    if (gone !== null && conflict === undefined && history === seen.history && area !== null && area.ownerDocument.activeElement === area) document.hold(gone, valueAt(base, gone));
  });
  const tooLong = text.length > TEXT_LIMIT;
  const nearlyFull = !tooLong && document.canEdit && text.length >= TEXT_NEARLY_FULL;
  const numbers = new Intl.NumberFormat(useLanguage());
  const limit = numbers.format(TEXT_LIMIT);
  const room = Math.abs(TEXT_LIMIT - text.length);
  return (
    <div className="flex flex-col gap-2">
      <Textarea
        ref={element}
        value={text}
        rows={rows}
        readOnly={!document.canEdit}
        aria-labelledby={labelledBy}
        aria-describedby={cn(describedBy, `${id}-status`, `${id}-room`)}
        aria-invalid={tooLong ? true : undefined}
        className={cn("text-reading", className)}
        onChange={(event) => {
          typeText(document, { path, seen: seen.content, write }, event.target.value, { label: changeLabel, coalesce: JSON.stringify(path) });
        }}
      />
      <div id={`${id}-status`} aria-live="polite" className="empty:hidden">
        {tooLong ? (
          <p className="text-ui flex items-start gap-1.5 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t(read(document.content).length > TEXT_LIMIT ? "field.tooLong" : "field.tooLongWaiting")}
          </p>
        ) : nearlyFull ? (
          <p className="text-ui text-foreground">{t("field.nearlyFull", { limit })}</p>
        ) : null}
      </div>
      {/* The number changes with every letter, so it is read with the field and not aloud each time. */}
      <p id={`${id}-room`} className="text-ui figures text-text-secondary empty:hidden">
        {tooLong ? t("field.over", { count: room, figure: numbers.format(room), limit }) : nearlyFull ? t("field.left", { count: room, figure: numbers.format(room) }) : null}
      </p>
      {gone !== null && conflict === undefined ? <p className="text-ui text-text-secondary">{t("field.gone")}</p> : null}
      <OtherVersion
        conflict={conflict}
        theirs={theirs}
        removed={removed}
        canEdit={document.canEdit}
        onDecided={() => {
          decided.current = true;
        }}
      />
    </div>
  );
}
