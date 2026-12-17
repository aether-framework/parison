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
 * A list of a document whose entries a person types in: an entry someone else deletes meanwhile stays until the
 * person has chosen.
 *
 * @packageDocumentation
 */

import { useKeptEntries, type DocumentHandle, type EntryList, type KeptEntry } from "@parison/module-sdk";
import { useRef } from "react";
import type { ReactElement, ReactNode } from "react";

import { KeptEntryItem } from "./kept-entry.tsx";

/**
 * What {@link KeptEntries} takes: the list of the document, and how an entry looks.
 *
 * @typeParam T - the content of the document
 * @typeParam E - an entry of the list
 */
export interface KeptEntriesProps<T, E extends object> extends EntryList<T, E> {
  /** The document. */
  readonly document: DocumentHandle<T>;
  /**
   * Renders an entry's fields. Every change of them goes through `change`, with the same update that would go to
   * `DocumentHandle.change`; the index counts the entries as shown.
   */
  readonly children: (entry: E, change: KeptEntry<T, E>["change"], index: number) => ReactNode;
  /**
   * Whether the order of the entries means something, so the list is an `ol`.
   *
   * @defaultValue `false`
   */
  readonly ordered?: boolean;
  /**
   * Tells why a deleted entry cannot be kept as it is, such as a name another entry has by now: the question then says
   * so and waits, and the person changes the entry meanwhile.
   *
   * @defaultValue every entry can be kept
   */
  readonly keepBlocked?: (entry: E) => string | null;
  /** Classes of the list. */
  readonly className?: string;
  /** Classes of the element around an entry's fields. */
  readonly entryClassName?: string;
}

/**
 * Shows the entries of a list of a document, and loses nothing a person types in one when someone else deletes it:
 * the entry stays where it is, says who deleted it, goes on taking what the person types, and asks whether to keep it
 * or to leave it deleted.
 *
 * @remarks
 * Use it for every list whose entries have text fields and can be deleted. It is `useKeptEntries` of the SDK with the
 * question drawn; the rules for what stays are there. An entry kept comes back at its place with all its values. The
 * question is announced and never takes the keyboard; after the choice the keyboard is back in the field the person
 * typed in, or on the list.
 *
 * @example
 * ```tsx
 * <KeptEntries document={document} path={["flags"]} read={(world) => world.flags} className="flex flex-col gap-3">
 *   {(flag, change) => (
 *     <Input
 *       aria-label="Name"
 *       value={flag.name}
 *       onChange={(event) => change((world) => renameFlag(world, flag.id, event.target.value), { label: "Name", coalesce: flag.id })}
 *     />
 *   )}
 * </KeptEntries>
 * ```
 *
 * @typeParam T - the content of the document
 * @typeParam E - an entry of the list
 * @param props - the document, the list and the look of an entry
 * @returns the list, also while it is empty
 */
export function KeptEntries<T, E extends object>(props: KeptEntriesProps<T, E>): ReactElement {
  const rows = useKeptEntries(props.document, props);
  const focusRest = useRef<HTMLDivElement>(null);
  const entries = rows.map((row, index) => (
    <KeptEntryItem key={row.key} row={row} canEdit={props.document.canEdit} keepBlocked={row.removed === null ? null : (props.keepBlocked?.(row.entry) ?? null)} fieldsClassName={props.entryClassName} onGone={() => focusRest.current?.focus()}>
      {props.children(row.entry, row.change, index)}
    </KeptEntryItem>
  ));
  return (
    <div ref={focusRest} tabIndex={-1} className="outline-none">
      {props.ordered === true ? <ol className={props.className}>{entries}</ol> : <ul className={props.className}>{entries}</ul>}
    </div>
  );
}
