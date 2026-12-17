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
 * A list whose elements hold texts the person types in place: the slots, the notes, the threads.
 *
 * @packageDocumentation
 */

import type { DocumentHandle } from "@parison/module-sdk";
import { cn } from "@parison/ui";
import { useLayoutEffect, useRef, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import { historyState } from "./place.ts";

/** The properties of {@link TextList}. */
export interface TextListProps<T, E extends { readonly id: string }> {
  /** The document the list is in. */
  readonly document: DocumentHandle<T>;
  /** Reads the elements to show, in their order. It gets the person's own version of the content. */
  readonly read: (content: T) => readonly E[];
  /** Shows one element, with a {@link TextPlace} for each of its texts. */
  readonly children: (element: E) => ReactNode;
  /** The id of the element that names the list, such as its heading. */
  readonly labelledBy: string;
  /** Extra classes of the list. */
  readonly className?: string;
}

/** What a list showed when it was last drawn. */
interface Shown<T, E> {
  /** The person's own version of the content at that time. */
  readonly held: T;
  /** The elements. */
  readonly elements: readonly E[];
  /** The state of the undo history at that time. */
  readonly history: string;
}

/**
 * Shows the elements of a list and keeps the one the person types in on the screen when a colleague removes it, at
 * its place, until the person said whether it comes back. {@link TextPlace} asks them.
 *
 * @remarks
 * Use it for every list with a {@link TextPlace} in it. A list drawn from `content` drops the field, and with it the
 * keyboard, the moment the colleague's change arrives. What the person removes or undoes goes at once; the keyboard
 * then goes to the list.
 *
 * ```tsx
 * <TextList document={point} read={(content) => content.notes} labelledBy={heading}>
 *   {(note) => <TextPlace document={point} path={["notes", { id: note.id }, "text"]} … />}
 * </TextList>
 * ```
 *
 * @typeParam T - the content of the document
 * @typeParam E - an element of the list
 * @param props - the properties
 * @returns the list
 */
export function TextList<T, E extends { readonly id: string }>({ document, read, children, labelledBy, className }: TextListProps<T, E>): ReactElement {
  const list = useRef<HTMLUListElement | null>(null);
  const focused = useRef<string | null>(null);
  const [typing, setTyping] = useState<string | null>(null);
  const history = historyState(document.history);
  const now = read(document.held);
  const [before, setBefore] = useState<Shown<T, E>>({ held: document.held, elements: now, history });
  const saved = new Set(read(document.content).map((element) => element.id));
  const elements = arrange(now, before.elements, (id) => (now.some((element) => element.id === id) ? !saved.has(id) : id === typing && history === before.history));
  const moved = elements.length !== before.elements.length || elements.some((element, at) => element.id !== before.elements[at]?.id);
  if (moved || document.held !== before.held || history !== before.history) setBefore({ held: document.held, elements, history });
  useLayoutEffect(() => {
    const page = list.current?.ownerDocument;
    if (focused.current === null || elements.some((element) => element.id === focused.current)) return;
    focused.current = null;
    if (page?.activeElement === page?.body) list.current?.focus();
  });
  return (
    <ul ref={list} tabIndex={-1} aria-labelledby={labelledBy} className={cn("outline-none", className)}>
      {elements.map((element) => (
        <li
          key={element.id}
          onFocus={(event) => {
            focused.current = element.id;
            setTyping(event.target instanceof HTMLTextAreaElement ? element.id : null);
          }}
          onBlur={() => setTyping(null)}
        >
          {children(element)}
        </li>
      ))}
    </ul>
  );
}

/**
 * Puts the elements a colleague removed, and the person still has on the screen, where they stood.
 *
 * @typeParam E - an element of the list
 * @param now - the elements of the person's own version
 * @param before - the elements as they were shown last
 * @param stays - tells whether an element is removed and stays on the screen
 * @returns the elements to show
 */
function arrange<E extends { readonly id: string }>(now: readonly E[], before: readonly E[], stays: (id: string) => boolean): readonly E[] {
  const arranged = now.filter((element) => !stays(element.id) || !before.some((entry) => entry.id === element.id));
  for (const [at, entry] of before.entries()) {
    if (!stays(entry.id)) continue;
    const previous = before[at - 1];
    const after = previous === undefined ? -1 : arranged.findIndex((element) => element.id === previous.id);
    arranged.splice(after === -1 && at > 0 ? arranged.length : after + 1, 0, now.find((element) => element.id === entry.id) ?? entry);
  }
  return arranged;
}
