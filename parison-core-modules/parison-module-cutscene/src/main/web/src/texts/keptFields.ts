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
 * Typing of fields whose place somebody else took away while it was typed: the name of somebody new who speaks, and
 * the note of a step. The words of lines and answers are Translation's, which asks about them itself.
 *
 * @packageDocumentation
 */

import { stepOf } from "../edit/place.ts";
import { isObject } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";
import type { TextBackup } from "./backup.ts";

/** Typing of a field whose place went away. It can only be copied. */
export interface LostField {
  /** Tells it apart from the others. */
  readonly key: string;
  /** What was typed: the name of somebody new who speaks, the note of a step, or words an earlier page kept of a line. */
  readonly kind: "speaker" | "note" | "line";
  /** The words. */
  readonly text: string;
  /** The id of the step a note belongs to. */
  readonly id?: string;
}

/** What the names of fields start with in the backup. */
const FIELDS = "field/";

/** What the names of lines started with in the backup of earlier pages. */
const LINES = "line/";

/**
 * Reads what an earlier page kept.
 *
 * @param kept - the typing as the backup holds it
 * @returns the object, or `null` when it is damaged
 */
function readKept(kept: string): (Readonly<Record<string, unknown>> & { readonly text: string }) | null {
  try {
    const value: unknown = JSON.parse(kept);
    return isObject(value) && typeof value.text === "string" ? (value as Readonly<Record<string, unknown>> & { readonly text: string }) : null;
  } catch {
    return null;
  }
}

/**
 * Reads the words an earlier version of the editor kept for one text and could not send: those that differ from the
 * text the person began from, with those typed after them.
 *
 * @param kept - what the backup holds
 * @returns the words; none when they are damaged
 */
function readUnsent(kept: unknown): readonly string[] {
  if (!isObject(kept) || typeof kept.text !== "string" || typeof kept.shown !== "string") return [];
  const later = Array.isArray(kept.later) ? (kept.later as readonly unknown[]).flatMap(readUnsent) : [];
  return [...(kept.text !== kept.shown && kept.text.trim() !== "" ? [kept.text] : []), ...later];
}

/** Typing whose place is gone, kept until the person copies it and lets it go. */
export class KeptFields {
  /** The typing by key. */
  private readonly fields = new Map<string, LostField>();

  /** The typing as last handed out. */
  private all: readonly LostField[] = [];

  /** The note being typed now, or `null`. */
  private noting: { readonly id: string; readonly text: string } | null = null;

  /** Where the typing outlives the page, or `null`. */
  private readonly backup: TextBackup | null;

  /** What the backup holds by name, so that only changes are written. */
  private readonly written = new Map<string, string>();

  /** Who listens. */
  private readonly listeners = new Set<() => void>();

  /**
   * Starts with the typing an earlier page left.
   *
   * @param backup - where the typing outlives the page, or `null`
   * @param older - where an earlier version of the editor kept typed words it could not send, or `null`; they come
   *   back as lines to copy, and are taken over once the backup has them
   */
  constructor(backup: TextBackup | null = null, older: TextBackup | null = null) {
    this.backup = backup;
    for (const [name, kept] of backup?.read() ?? []) {
      for (const each of typeof kept === "string" ? [kept] : kept) {
        const field = readKept(each);
        if (field === null || field.text.trim() === "") continue;
        if (name.startsWith(LINES)) this.add({ kind: "line", text: field.text });
        else if (field.kind === "speaker" || field.kind === "note" || field.kind === "line") this.add({ kind: field.kind, text: field.text, ...(typeof field.id === "string" ? { id: field.id } : {}) });
      }
    }
    if (backup !== null && this.keep()) backup.adopted?.();
    this.adoptOlder(older);
    this.all = [...this.fields.values()];
  }

  /**
   * Takes the typed words an earlier version of the editor could not send, as lines to copy.
   *
   * @param older - where it kept them, or `null`
   */
  private adoptOlder(older: TextBackup | null): void {
    if (older === null) return;
    const names: string[] = [];
    try {
      for (const [name, kept] of older.read()) {
        for (const each of typeof kept === "string" ? [kept] : kept) {
          let value: unknown;
          try {
            value = JSON.parse(each);
          } catch {
            continue;
          }
          if (isObject(value) && typeof value.text === "string") names.push(name);
          for (const text of readUnsent(value)) this.add({ kind: "line", text });
        }
      }
      // Only what this page keeps in the browser too is taken from where they were.
      if (this.backup === null || !this.keep()) return;
      for (const name of names) older.write(name, null);
      older.adopted?.();
    } catch {
      // They stay where they are, for a later page.
    }
  }

  /**
   * Listens for changes.
   *
   * @param listener - called after a change
   * @returns stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Returns the typing whose place is gone.
   *
   * @returns it, the same list until it changes
   */
  readonly read = (): readonly LostField[] => this.all;

  /**
   * Keeps the name of somebody new whose field went away before the name was taken.
   *
   * @param text - what was typed
   */
  readonly keepName = (text: string): void => {
    if (text.trim() === "") return;
    this.add({ kind: "speaker", text: text.trim() });
    this.tell();
  };

  /**
   * Says what somebody writes into the note of a step right now.
   *
   * @param id - the id of the step
   * @param text - the note, or `null` once they left it
   */
  readonly note = (id: string, text: string | null): void => {
    if (text !== null) this.noting = { id, text };
    else if (this.noting?.id === id) this.noting = null;
  };

  /**
   * Says that the person is about to edit the scene: a note whose step they take away themselves goes with it.
   *
   * @param after - the steps after the edit
   */
  readonly edited = (after: SceneContent["steps"]): void => {
    if (this.noting !== null && stepOf(after, this.noting.id) === undefined) this.noting = null;
  };

  /**
   * Follows the scene each time its steps changed: a note whose step went away otherwise, by somebody else or by a
   * step in the undo history, is kept.
   *
   * @param steps - the steps now
   */
  follow(steps: SceneContent["steps"]): void {
    const { noting } = this;
    if (noting !== null && stepOf(steps, noting.id) === undefined) {
      this.noting = null;
      if (noting.text.trim() !== "") this.add({ kind: "note", ...noting });
    }
    for (const { key, id, text } of [...this.fields.values()]) if (id !== undefined && stepOf(steps, id)?.note === text) this.fields.delete(key);
    this.tell();
  }

  /**
   * Lets typing go.
   *
   * @param key - its key
   */
  readonly drop = (key: string): void => {
    if (this.fields.delete(key)) this.tell();
  };

  /**
   * Keeps typing, once.
   *
   * @param field - the typing
   */
  private add(field: Omit<LostField, "key">): void {
    if ([...this.fields.values()].some((each) => each.kind === field.kind && each.id === field.id && each.text === field.text)) return;
    let number = this.fields.size;
    while (this.fields.has(String(number))) number += 1;
    this.fields.set(String(number), { ...field, key: String(number) });
  }

  /**
   * Brings the backup in step.
   *
   * @returns whether the backup took everything; what it cannot take lives as long as the page
   */
  private keep(): boolean {
    const now = new Map([...this.fields].map(([key, field]) => [FIELDS + key, JSON.stringify(field)] as const));
    try {
      for (const name of [...this.written.keys()]) {
        if (now.has(name)) continue;
        this.backup?.write(name, null);
        this.written.delete(name);
      }
      for (const [name, kept] of now) {
        if (this.written.get(name) === kept) continue;
        this.backup?.write(name, kept);
        this.written.set(name, kept);
      }
    } catch {
      return false;
    }
    return true;
  }

  /** Tells everyone who listens, when anything changed. */
  private tell(): void {
    const now = [...this.fields.values()];
    if (now.length === this.all.length && now.every((field, index) => field === this.all[index])) return;
    this.keep();
    this.all = now;
    for (const listener of [...this.listeners]) listener();
  }
}
