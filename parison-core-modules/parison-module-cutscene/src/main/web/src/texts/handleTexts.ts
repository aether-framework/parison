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
 * The texts of a scene over what Translation hands the editor: the words of every line as its field shows them.
 *
 * @packageDocumentation
 */

import type { OwnedNewText, OwnedTexts, OwnedTextView } from "@parison-api/core.translation";

import type { TextBackup } from "./backup.ts";
import { placeOf } from "./sceneTexts.ts";
import type { CopiedText, SceneText, SceneTexts, TextCopy } from "./sceneTexts.ts";

/** How long {@link HandleTexts.gather} waits for the texts to be read, in milliseconds. */
const GATHER_MS = 15_000;

/** A text that is still being read. */
const LOADING: SceneText = { state: "loading" };

/** A text nobody wrote. */
const EMPTY: SceneText = { state: "empty" };

/** A text that cannot be read here. */
const ELSEWHERE: SceneText = { state: "elsewhere" };

/**
 * Reads first words an earlier page kept.
 *
 * @param kept - the words as the backup holds them
 * @returns them, or `null` when they are damaged
 */
function readEarly(kept: string): OwnedNewText | null {
  try {
    const value: unknown = JSON.parse(kept);
    if (typeof value !== "object" || value === null) return null;
    const text = value as Partial<Record<keyof OwnedNewText, unknown>>;
    return typeof text.slot === "string" && typeof text.text === "string" && Array.isArray(text.place) && typeof text.label === "string" ? (value as OwnedNewText) : null;
  } catch {
    return null;
  }
}

/**
 * Says what a text is now in the editor's words.
 *
 * @param view - the text as its field shows it
 * @returns the text
 */
function textOfView(view: OwnedTextView): SceneText {
  switch (view.stage) {
    case "stored":
      return view.text === "" ? EMPTY : { state: "stored", text: view.text };
    case "waiting":
      return { state: "sending", text: view.text };
    case "failed":
      return { state: "waiting", text: view.text, why: "failed", said: view.refusal ?? "" };
    case "asked":
      return { state: "waiting", text: view.text, why: "changed", said: "", theirs: view.other ?? "" };
  }
}

/**
 * The texts of one scene, over the handle of `core.translation/owned-texts@1`.
 *
 * @remarks
 * Until the handle is there the texts are loading, and first words of new lines wait here, kept in the browser so that
 * they outlive the page until a later one hands them over; without Translation they cannot be read, and the first
 * words stay in sight. The handle keeps what is typed in the browser until the server has it, so nothing waits here
 * once it is connected.
 */
export class HandleTexts implements SceneTexts {
  /** The handle, `null` while there is none. */
  private handle: OwnedTexts | null = null;

  /** Whether Translation is missing here, so that its texts cannot be read. */
  private absent = false;

  /** Stops listening to the handle. */
  private stop: (() => void) | null = null;

  /** First words of new lines that came before the handle, in their order. */
  private readonly early = new Map<string, OwnedNewText>();
  /** What each early text reads as, made once so that a view reading it twice sees the same object. */
  private readonly earlyShown = new WeakMap<OwnedNewText, SceneText>();

  /** The last text returned by name, with the view it was made from, so that the same object comes back. */
  private readonly made = new Map<string, { readonly view: OwnedTextView; readonly text: SceneText }>();

  /** Who listens. */
  private readonly listeners = new Set<() => void>();

  /** Names the line or the answer of a text, already translated. */
  private label: (name: string) => string;

  /** Where first words outlive the page until the handle has them, or `null`. */
  private readonly backup: TextBackup | null;

  /**
   * Creates the texts of a scene, with the first words an earlier page kept for the handle.
   *
   * @param label - names the line or the answer of a text, already translated; said when somebody deletes it
   * @param backup - where first words outlive the page until the handle has them, or `null`
   */
  constructor(label: (name: string) => string, backup: TextBackup | null = null) {
    this.label = label;
    this.backup = backup;
    if (backup === null) return;
    try {
      for (const kept of backup.read().values()) {
        const text = (typeof kept === "string" ? [kept] : kept).map(readEarly).find((each) => each !== null);
        if (text !== undefined && text !== null) this.early.set(text.slot, text);
      }
      for (const text of this.early.values()) backup.write(text.slot, JSON.stringify(text));
      backup.adopted?.();
    } catch {
      // Kept where they are: a later page takes them over.
    }
  }

  /**
   * Tells whether first words wait for the handle, which nothing stores yet.
   *
   * @returns whether any do
   */
  readonly waiting = (): boolean => this.early.size > 0;

  /**
   * Takes the newest way to name a line or an answer, as when the language changed.
   *
   * @param label - names the line or the answer of a text, already translated
   */
  readonly relabel = (label: (name: string) => string): void => {
    this.label = label;
  };

  /**
   * Takes the handle, or lets it go. First words that waited for it are handed over now.
   *
   * @param handle - the handle, `null` when it went away
   */
  readonly connect = (handle: OwnedTexts | null): void => {
    if (handle === this.handle) return;
    this.stop?.();
    this.stop = null;
    this.handle = handle;
    this.made.clear();
    if (handle !== null) {
      this.stop = handle.subscribe(() => this.changed());
      if (this.early.size > 0) {
        const early = [...this.early.values()];
        this.early.clear();
        handle.begin(early);
        // The handle keeps them in the browser now.
        for (const text of early) this.keep(text.slot, null);
      }
    }
    this.changed();
  };

  /**
   * Says whether Translation is missing here.
   *
   * @param absent - whether it is
   */
  readonly setAbsent = (absent: boolean): void => {
    if (absent === this.absent) return;
    this.absent = absent;
    this.changed();
  };

  /**
   * Reads a text.
   *
   * @param name - the name of the text
   * @returns where it stands, the same object until it changes
   */
  readonly read = (name: string): SceneText => {
    const early = this.early.get(name);
    if (early !== undefined) {
      if (early.text === "") return EMPTY;
      const shown = this.earlyShown.get(early) ?? { state: "sending", text: early.text };
      this.earlyShown.set(early, shown);
      return shown;
    }
    if (this.handle === null) return this.absent ? ELSEWHERE : LOADING;
    const view = this.handle.read(name);
    if (view === null) return LOADING;
    const before = this.made.get(name);
    if (before?.view === view) return before.text;
    const text = textOfView(view);
    this.made.set(name, { view, text });
    return text;
  };

  /**
   * Gives a new line its first words.
   *
   * @param name - the name of the text
   * @param text - the words
   * @returns nothing
   */
  readonly begin = (name: string, text: string): void => this.copy([{ to: name, text: { text } }]);

  /**
   * Takes a text for the clipboard, with the row it stands in when it is stored.
   *
   * @param name - the name of the text
   * @returns the text, or `null` when it has no words
   */
  readonly clip = (name: string): CopiedText | null => {
    const early = this.early.get(name)?.text;
    const text = early ?? this.handle?.read(name)?.text ?? "";
    if (text === "") return null;
    const row = early === undefined ? (this.handle?.rowOf(name) ?? null) : null;
    return row === null ? { text } : { text, row: { table: { document: row.table }, entry: row.entry } };
  };

  /**
   * Tells whether a text is read already.
   *
   * @param name - the name of the text
   * @returns whether it is known
   */
  readonly known = (name: string): boolean => this.early.has(name) || (this.handle?.read(name) ?? null) !== null;

  /**
   * Waits until texts are read, for a while.
   *
   * @param names - the names of the texts
   * @returns whether all of them are known in the end
   */
  readonly gather = async (names: readonly string[]): Promise<boolean> => {
    const all = (): boolean => names.every((name) => this.known(name));
    if (all()) return true;
    return new Promise<boolean>((resolve) => {
      const end = (known: boolean): void => {
        clearTimeout(late);
        stop();
        resolve(known);
      };
      const stop = this.subscribe(() => {
        if (all()) end(true);
        else if (this.absent) end(false);
      });
      const late = setTimeout(() => end(all()), GATHER_MS);
      if (this.absent) end(false);
    });
  };

  /**
   * Gives new lines words, copied ones with the row they stand in, so that their translations come along.
   *
   * @param copies - the words and where they go
   */
  readonly copy = (copies: readonly TextCopy[]): void => {
    const texts = copies.map(({ to, text }): OwnedNewText => ({
      slot: to,
      text: text.text,
      place: placeOf(to),
      label: this.label(to),
      copyOf: text.row === undefined ? null : { table: text.row.table.document, entry: text.row.entry },
    }));
    if (texts.length === 0) return;
    if (this.handle !== null) this.handle.begin(texts);
    else {
      for (const text of texts) {
        this.early.set(text.slot, text);
        this.keep(text.slot, text);
      }
      this.changed();
    }
  };

  /**
   * Sends the texts again that are not stored yet.
   *
   * @returns nothing
   */
  readonly retry = (): void => this.handle?.retry();

  /**
   * Listens to changes of the texts.
   *
   * @param listener - called on every change
   * @returns stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Keeps first words in the browser, or lets them go there; where it keeps nothing they stay on the page.
   *
   * @param slot - the slot
   * @param text - the words, or `null` to let them go
   */
  private keep(slot: string, text: OwnedNewText | null): void {
    try {
      this.backup?.write(slot, text === null ? null : JSON.stringify(text));
    } catch {
      // The storage is full or forbidden: the page still shows them and asks before it closes.
    }
  }

  /** Tells every listener. */
  private changed(): void {
    for (const listener of [...this.listeners]) listener();
  }
}
