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
 * The rows `useKeptEntries` shows: whether the person types in one, and whether a conflict keeps its entry.
 *
 * @packageDocumentation
 */

import { createContext, createElement, useContext, useMemo } from "react";
import type { ReactElement, ReactNode } from "react";

import type { DocumentConflict } from "../contracts/document.ts";
import type { EntryList } from "../contracts/keptEntries.ts";
import { samePath } from "./store/diff.ts";

/**
 * The open drafts of the fields in each entry around, the outermost first and none outside one; {@link useDraft} fills
 * all of them, so typing in an entry inside another one counts for both.
 */
export const EntryDraftsContext = createContext<readonly Set<object>[]>([]);
EntryDraftsContext.displayName = "ParisonEntryDrafts";

/**
 * Wraps the fields of an entry, so that their open drafts count for it and for every entry around it.
 *
 * @param props - the entry's open drafts and its fields
 * @returns the fields
 */
export function EntryScope(props: { readonly drafts: Set<object>; readonly children?: ReactNode }): ReactElement {
  const around = useContext(EntryDraftsContext);
  const value = useMemo(() => [...around, props.drafts], [around, props.drafts]);
  return createElement(EntryDraftsContext, { value }, props.children);
}

/** The drafts of entries the person let go: their fields forget them instead of storing them. */
const LET_GO = new WeakSet<ReadonlySet<object>>();

/**
 * Tells whether a field stands in an entry whose drafts the person let go.
 *
 * @param around - the open drafts of the entries the field is in
 * @returns whether its draft is not to be stored
 */
export function isLetGo(around: readonly ReadonlySet<object>[]): boolean {
  return around.some((drafts) => LET_GO.has(drafts));
}

/** What the page knows about a row. */
export interface Row {
  /** Its element while it is on the page. */
  element: HTMLElement | null;
  /** Its fields' open drafts. */
  drafts: Set<object>;
  /** How often the person let go of typing its fields still held; they start anew with each. */
  round: number;
  /** Sets the element. */
  readonly ref: (element: HTMLElement | null) => void;
}

/** The rows of a list by their React keys, and what was kept of deleted entries since the last render. */
export class Rows<T> {
  /** The rows. */
  private readonly rows = new Map<string, Row>();
  /** What a change of a deleted entry made of the person's version, for a second change before the next render. */
  private changed: { readonly held: T; readonly now: T } | null = null;

  /**
   * Returns the person's version with every change of a deleted entry made since it was rendered.
   *
   * @param held - the person's version as rendered
   * @returns the version now
   */
  heldNow(held: T): T {
    return this.changed?.held === held ? this.changed.now : held;
  }

  /**
   * Remembers what a change of a deleted entry made of the person's version.
   *
   * @param held - the person's version as rendered
   * @param now - the version now
   */
  changeHeld(held: T, now: T): void {
    this.changed = { held, now };
  }

  /**
   * Finds a row, or makes it on first use.
   *
   * @param key - its React key
   * @returns the row
   */
  at(key: string): Row {
    const known = this.rows.get(key);
    if (known !== undefined) {
      return known;
    }
    const row: Row = {
      element: null,
      drafts: new Set(),
      round: 0,
      ref: (element) => {
        row.element = element;
      },
    };
    this.rows.set(key, row);
    return row;
  }

  /**
   * Lets go of what the fields of a row still hold, when the person takes the other version of its entry: a field that
   * could not store its typing would show it over that version, and store it later.
   *
   * @param key - the row's React key
   */
  dropDrafts(key: string): void {
    const row = this.rows.get(key);
    if (row !== undefined && row.drafts.size > 0) {
      LET_GO.add(row.drafts);
      row.drafts = new Set();
      row.round++;
    }
  }

  /**
   * Tells whether the person is typing in a row: the keyboard is in one of its text fields, or a field holds typing
   * the document does not have.
   *
   * @param key - the row's React key
   * @returns whether they are
   */
  isTypedIn(key: string): boolean {
    const row = this.rows.get(key);
    const focused = row?.element?.ownerDocument.activeElement ?? null;
    return row !== undefined && (row.drafts.size > 0 || (focused !== null && row.element?.contains(focused) === true && isTextField(focused)));
  }
}

/** The kinds of input a person does not type in. */
const NO_TEXT = new Set(["button", "checkbox", "color", "file", "hidden", "image", "radio", "range", "reset", "submit"]);

/**
 * Tells whether an element is a field a person types in.
 *
 * @param element - the element
 * @returns whether it is
 */
function isTextField(element: Element): boolean {
  return element.tagName === "TEXTAREA" || (element.tagName === "INPUT" && !NO_TEXT.has((element as HTMLInputElement).type)) || (element as HTMLElement).isContentEditable === true;
}

/** The content a list was last rendered with. */
export interface Seen<T, E> {
  /** The content. */
  readonly content: T;
  /** How many versions of someone else it had taken in. */
  readonly takenIn: number;
  /** The entries that left with a version of someone else, until the next layout effect decides about them. */
  readonly gone: readonly E[];
  /** The content they were last in. */
  readonly from: T;
}

/**
 * Tells whether a conflict holds the person's version of an entry, which the content lacks or has in another version.
 *
 * @param conflict - the conflict
 * @param list - the list the entry is in
 * @param idOf - reads an entry's id
 * @param entry - the entry, in the person's version
 * @returns whether it does, as a conflict about that entry or one about the whole list
 */
export function isAbout<T, E extends object>(conflict: DocumentConflict, list: EntryList<T, E>, idOf: (entry: E) => unknown, entry: E): boolean {
  if (conflict.refused === true || conflict.mine === undefined) {
    return false;
  }
  if (conflict.path.length <= list.path.length) {
    return samePath(conflict.path, list.path.slice(0, conflict.path.length));
  }
  return conflict.path.length === list.path.length + 1 && samePath(conflict.path.slice(0, -1), list.path) && idOf(conflict.mine as E) === idOf(entry);
}
