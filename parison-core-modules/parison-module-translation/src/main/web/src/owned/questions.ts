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
 * The open questions about deleted lines, as the browser keeps them over a reload.
 *
 * @remarks
 * The text of a deleted line may already be on the server, so no waiting text would tell the next page that the person
 * was asked something. Every page of the same person reads the same questions; one that answers takes it away for all
 * pages opened later.
 *
 * @packageDocumentation
 */

import { keysOf } from "./outbox.ts";
import type { LostLine } from "./session.ts";

/** The format of the stored questions; one in another format is left where it is. */
const FORMAT = 1;

/** The start of the keys in the person's storage. */
const QUESTIONS = "parison.translation.deleted/";

/**
 * The stored questions of one person about one document.
 */
export class KeptQuestions {
  /** The browser's storage, or `null` when there is none; the questions then live as long as the page. */
  private readonly storage: Storage | null;
  /** The start of the keys of this document. */
  private readonly prefix: string;
  /** The questions as last stored by this page, by slot. */
  private stored: ReadonlyMap<string, LostLine> = new Map();
  /** The slots whose question is in a format this page cannot read; theirs is never written over. */
  private readonly foreign = new Set<string>();

  /**
   * Creates the store.
   *
   * @param storage - the browser's storage, or `null`
   * @param scope - names the project and the document
   */
  constructor(storage: Storage | null, scope: string) {
    this.storage = storage;
    this.prefix = `${QUESTIONS}${scope}/`;
  }

  /**
   * Reads the questions an earlier page left.
   *
   * @returns the lines by slot, none with the cursor in them
   */
  read(): Map<string, LostLine> {
    const found = new Map<string, LostLine>();
    this.attempt((storage) => {
      for (const key of keysOf(storage, this.prefix)) {
        const slot = key.slice(this.prefix.length);
        const line = readQuestion(storage.getItem(key), slot);
        if (line === null) {
          this.foreign.add(slot);
        } else {
          found.set(slot, line);
        }
      }
    });
    this.stored = new Map(found);
    return found;
  }

  /**
   * Brings the storage in step with the open questions.
   *
   * @param lines - the open questions by slot
   */
  keep(lines: ReadonlyMap<string, LostLine>): void {
    for (const slot of this.stored.keys()) {
      if (!lines.has(slot) && !this.foreign.has(slot)) {
        this.attempt((storage) => storage.removeItem(this.prefix + slot));
      }
    }
    for (const [slot, line] of lines) {
      if (this.stored.get(slot) !== line && !this.foreign.has(slot)) {
        this.attempt((storage) => storage.setItem(this.prefix + slot, JSON.stringify({ v: FORMAT, ...line })));
      }
    }
    this.stored = new Map(lines);
  }

  /**
   * Reads or changes the storage. One that is full or forbidden leaves the questions to this page.
   *
   * @param change - what to do
   */
  private attempt(change: (storage: Storage) => void): void {
    try {
      if (this.storage !== null) {
        change(this.storage);
      }
    } catch {
      // The questions are still on this page.
    }
  }
}

/**
 * Reads back one question.
 *
 * @param json - what the storage had
 * @param slot - the slot its key names
 * @returns the line, or `null` when it is none
 */
function readQuestion(json: string | null, slot: string): LostLine | null {
  let line: (Partial<LostLine> & { readonly v?: unknown }) | null;
  try {
    line = JSON.parse(json ?? "null") as typeof line;
  } catch {
    return null;
  }
  return typeof line === "object" && line !== null && line.v === FORMAT && Array.isArray(line.place) && typeof line.label === "string"
    ? {
        slot,
        place: line.place,
        label: line.label,
        memory: line.memory ?? null,
        typing: false,
        caret: null,
        unsure: line.unsure === true,
        began: line.began === true,
      }
    : null;
}
