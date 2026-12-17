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
 * The texts a person types into a character's profile, its name and description, on their way to Translation.
 *
 * @remarks
 * A character holds only a reference to each of its texts; the text itself is a row of a translation table, written
 * through the module's `character_text` action. This store keeps what the person typed until the server holds it:
 * a refused write leaves the typed text as the person's value with the reason beside it, never the old text, and the
 * person retries or drops it. Writes of one field go out one at a time, so a later text never races an earlier one;
 * Esc ends only the edit it is pressed in and brings back what the field showed when that edit began.
 *
 * Every draft remembers the text it was typed over. Each write carries that text, so a text someone else stored
 * meanwhile makes the server refuse instead of being written over; only {@link TextEdits.retry} takes the newest one.
 *
 * @packageDocumentation
 */

/** A text of a character: its name or its description. */
export type TextSlot = "name" | "description";

/** The input of the `character_text` action. */
export interface WriteInput {
  /** The id of the character or archetype. */
  readonly character: string;
  /** The text's slot. */
  readonly slot: TextSlot;
  /** The text the person typed. */
  readonly text: string;
  /** The text the person's editor showed, empty for none; absent to write over any text. */
  readonly base?: string;
}

/** The output of the `character_text` action. */
export interface WrittenText {
  /** The row's key, which never changes. */
  readonly key: string;
  /** The text the row holds now. */
  readonly text: string;
  /** Whether the character links the row only from now on. */
  readonly linked: boolean;
}

/** The server side the store writes through: the module's text actions. */
export interface TextActions {
  /**
   * Writes a text.
   *
   * @param input - the text and where it goes
   * @returns the row as written; rejects with the reason, which quotes the typed text
   */
  write(input: WriteInput): Promise<WrittenText>;
  /**
   * Takes the trash mark from the texts of a character that is back from the trash.
   *
   * @param character - the id of the character or archetype
   * @returns how many texts were marked; rejects when the character is not back
   */
  restoreTexts(character: string): Promise<{ readonly texts: number }>;
}

/** One text field as the store sees it. */
export interface TextField {
  /** The text the server holds, as last seen; `null` while there is none or it is not known yet. */
  readonly stored: string | null;
  /** What the person typed and the server does not hold yet; `null` when the field shows the stored text. */
  readonly draft: string | null;
  /** Whether the person is typing in the field. */
  readonly editing: boolean;
  /** The text on its way to the server, or `null`. */
  readonly sending: string | null;
  /** Why the last write was refused, as the server said it, or `null`. */
  readonly refusal: string | null;
}

/** A field's state inside the store. */
interface FieldState extends TextField {
  /** The draft when the running edit began. */
  readonly editStart: string | null;
  /** The text the draft was typed over, empty for none; without a draft it means nothing. */
  readonly base: string;
  /** Whether a newer text waits for the write on its way. */
  readonly queued: boolean;
}

/**
 * Where a store keeps the texts the server does not hold yet, so that a reload or a closed tab brings them back.
 */
export interface TextDraftBackup {
  /**
   * Reads what was kept.
   *
   * @returns the kept text, or `null` when nothing is kept
   */
  read(): string | null;
  /**
   * Keeps a text in place of the one before.
   *
   * @param value - the text, or `null` to keep nothing
   */
  write(value: string | null): void;
}

/** A kept draft: the typed text and the text the editor showed when the person typed it. */
interface KeptText {
  /** The typed text. */
  readonly text: string;
  /** The text it was typed over, empty for none. */
  readonly base: string;
}

/** A field nobody touched. */
const BLANK: FieldState = Object.freeze({
  stored: null,
  draft: null,
  editing: false,
  sending: null,
  refusal: null,
  editStart: null,
  base: "",
  queued: false,
});

/**
 * Returns the message of a failure.
 *
 * @param error - what was thrown
 * @returns its message
 */
function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}

/**
 * The texts of the characters a person edits, with every typed text kept until the server holds it.
 *
 * @example
 * ```ts
 * const edits = new TextEdits({ write: (input) => run(input), restoreTexts: (id) => restore({ character: id }) });
 * edits.type(id, "name", "Mira");
 * edits.commit(id, "name"); // writes; a refusal keeps "Mira" as the field's value
 * ```
 */
export class TextEdits {
  /** The fields by `<owner>/<slot>`. */
  private readonly fields = new Map<string, FieldState>();
  /** Who listens for changes. */
  private readonly listeners = new Set<() => void>();
  /** The actions writes go through. */
  private actions: TextActions | null;
  /** Where unsent drafts are kept across a reload, or `null`. */
  private readonly backup: TextDraftBackup | null;
  /** The fields a reload brought back, whose drafts go out once the store is connected. */
  private readonly restored = new Set<string>();
  /** The fields whose last write was refused because the person was not signed in. */
  private readonly unheard = new Set<string>();
  /** How often the person came back, so that a refusal that arrives late knows that they did. */
  private returns = 0;

  /**
   * Creates a store; drafts the backup kept from an earlier page come back as the fields' drafts.
   *
   * @param actions - the actions writes go through; set later with {@link TextEdits.connect}
   * @param backup - where drafts the server does not hold yet are kept across a reload, or `null` for nowhere
   */
  constructor(actions: TextActions | null = null, backup: TextDraftBackup | null = null) {
    this.actions = actions;
    this.backup = backup;
    for (const [key, kept] of readKept(backup)) {
      this.fields.set(key, Object.freeze({ ...BLANK, stored: kept.base === "" ? null : kept.base, draft: kept.text, base: kept.base }));
      this.restored.add(key);
    }
  }

  /**
   * Sets the actions writes go through from now on, and sends the drafts a reload brought back: the person typed them
   * and the page went away before they reached the server.
   *
   * @param actions - the actions
   */
  connect(actions: TextActions): void {
    this.actions = actions;
    for (const key of [...this.restored]) {
      this.restored.delete(key);
      const cut = key.lastIndexOf("/");
      const owner = key.slice(0, cut);
      const slot = key.slice(cut + 1);
      if (slot !== "name" && slot !== "description") continue;
      const field = this.state(owner, slot);
      if (field.draft === null || field.editing || field.sending !== null) continue;
      this.flush(owner, slot);
    }
  }

  /**
   * Sends every draft again that was refused because the person was not signed in; a draft they edit right now goes out
   * with the end of that edit. Call it when they are back.
   */
  comeBack(): void {
    this.returns += 1;
    for (const key of [...this.unheard]) {
      this.unheard.delete(key);
      const cut = key.lastIndexOf("/");
      this.sendAgain(key.slice(0, cut), key.slice(cut + 1) as TextSlot);
    }
  }

  /**
   * Sends a draft the session refused, over the text it was typed over.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   */
  private sendAgain(owner: string, slot: TextSlot): void {
    const field = this.state(owner, slot);
    if (field.draft === null || field.sending !== null) return;
    this.put(owner, slot, { ...field, refusal: null });
    this.flush(owner, slot);
  }

  /**
   * Listens for changes of any field.
   *
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  /**
   * Returns a field.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @returns the field, the same object until it changes
   */
  field(owner: string, slot: TextSlot): TextField {
    return this.fields.get(`${owner}/${slot}`) ?? BLANK;
  }

  /**
   * Returns the text a field shows: the person's draft, else the stored text.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @returns the text; empty when there is none
   */
  shown(owner: string, slot: TextSlot): string {
    const field = this.field(owner, slot);
    return field.draft ?? field.stored ?? "";
  }

  /**
   * Returns whether any field of a character holds text the server does not hold yet.
   *
   * @param owner - the id of the character or archetype
   * @returns whether a draft waits
   */
  hasDrafts(owner: string): boolean {
    return (["name", "description"] as const).some((slot) => this.field(owner, slot).draft !== null);
  }

  /**
   * Starts an edit of a field; nothing happens while one runs.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   */
  begin(owner: string, slot: TextSlot): void {
    const field = this.state(owner, slot);
    if (field.editing) return;
    this.put(owner, slot, { ...field, editing: true, editStart: field.draft });
  }

  /**
   * Takes what the person typed as the field's draft, starting an edit when none runs. The first text of a draft
   * freezes the stored text the field showed as the one the draft was typed over.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @param text - the whole text of the field
   */
  type(owner: string, slot: TextSlot, text: string): void {
    this.begin(owner, slot);
    const field = this.state(owner, slot);
    this.put(owner, slot, { ...field, draft: text, base: field.draft === null ? (field.stored ?? "") : field.base });
  }

  /**
   * Ends the running edit without keeping it: the field shows what it showed when the edit began.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   */
  cancel(owner: string, slot: TextSlot): void {
    const field = this.state(owner, slot);
    if (!field.editing) return;
    this.put(owner, slot, { ...field, editing: false, draft: field.editStart, editStart: null });
    // The text the edit began with was committed before; unless it was refused, it still has to reach the server.
    if (field.editStart !== null && field.refusal === null) this.flush(owner, slot);
  }

  /**
   * Ends the running edit and writes the draft; a refused draft the edit left as it was waits for {@link TextEdits.retry}.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   */
  commit(owner: string, slot: TextSlot): void {
    const field = this.state(owner, slot);
    this.put(owner, slot, { ...field, editing: false, editStart: null });
    // A refused text the person only looked at waits for their retry; a text they changed goes out.
    if (field.refusal !== null && field.draft === field.editStart) return;
    this.flush(owner, slot);
  }

  /**
   * Writes a refused draft again, over the newest text known: the person saw the reason and asked for it.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   */
  retry(owner: string, slot: TextSlot): void {
    const field = this.state(owner, slot);
    if (field.sending !== null || field.draft === null || field.editing) return;
    this.put(owner, slot, { ...field, base: field.stored ?? "" });
    this.send(owner, slot, field.draft);
  }

  /**
   * Keeps a text that was refused outside the field, such as the name typed for a new character, as the field's
   * refused draft, so the person finds it there with the reason and can write it again. A draft already there stays.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @param text - the typed text
   * @param error - why it was refused
   */
  keepRefused(owner: string, slot: TextSlot, text: string, error: unknown): void {
    const field = this.state(owner, slot);
    if (field.draft !== null || field.sending !== null) return;
    this.put(owner, slot, { ...field, draft: text, base: "", refusal: messageOf(error) });
  }

  /**
   * Drops a refused draft, so the field shows the stored text again; nothing happens while a write is on its way.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   */
  discard(owner: string, slot: TextSlot): void {
    const field = this.state(owner, slot);
    if (field.sending !== null) return;
    this.unheard.delete(`${owner}/${slot}`);
    this.put(owner, slot, { ...field, draft: null, refusal: null, editing: false, editStart: null, queued: false });
  }

  /**
   * Takes the text the server holds, as read from Translation; a draft equal to it is done.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @param text - the stored text, or `null` for none
   */
  stored(owner: string, slot: TextSlot, text: string | null): void {
    const field = this.state(owner, slot);
    const done = text !== null && field.draft === text && !field.editing && field.sending === null;
    if (field.stored === text && !done) return;
    this.put(owner, slot, { ...field, stored: text, ...(done ? { draft: null, refusal: null } : {}) });
  }

  /**
   * Sends the draft, or queues it behind the write on its way. A draft equal to the stored text is sent as well: the
   * stored text may be stale, and only the server can say whether it still holds it.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   */
  private flush(owner: string, slot: TextSlot): void {
    const field = this.state(owner, slot);
    if (field.draft === null || field.editing) return;
    if (field.sending !== null) {
      this.put(owner, slot, { ...field, queued: true });
      return;
    }
    this.send(owner, slot, field.draft);
  }

  /**
   * Writes a text through the action; a refusal first tries to bring the character's texts back from the trash.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @param text - the text
   * @param restored - whether the texts were brought back for this text already
   */
  private send(owner: string, slot: TextSlot, text: string, restored = false): void {
    const actions = this.actions;
    const { returns } = this;
    const field = this.state(owner, slot);
    this.unheard.delete(`${owner}/${slot}`);
    if (actions === null) {
      this.put(owner, slot, { ...field, refusal: "Texts cannot be written here; nothing was changed." });
      return;
    }
    this.put(owner, slot, { ...field, sending: text, refusal: null });
    let written: Promise<WrittenText>;
    try {
      written = actions.write({ character: owner, slot, text, base: field.base });
    } catch (thrown: unknown) {
      written = Promise.reject(thrown instanceof Error ? thrown : new Error(String(thrown)));
    }
    written.then(
      (answer) => this.written(owner, slot, answer.text),
      (error: unknown) => {
        if ((error as { readonly status?: unknown } | null)?.status === 401) {
          this.refused(owner, slot, text, error);
          // The person may have come back while the refusal was on its way.
          if (returns === this.returns) this.unheard.add(`${owner}/${slot}`);
          else this.sendAgain(owner, slot);
          return;
        }
        if (restored) {
          this.refused(owner, slot, text, error);
          return;
        }
        let back: Promise<{ readonly texts: number }>;
        try {
          back = actions.restoreTexts(owner);
        } catch (thrown: unknown) {
          back = Promise.reject(thrown instanceof Error ? thrown : new Error(String(thrown)));
        }
        back.then(
          (marked) => (marked.texts > 0 ? this.send(owner, slot, text, true) : this.refused(owner, slot, text, error)),
          () => this.refused(owner, slot, text, error),
        );
      },
    );
  }

  /**
   * Takes a stored text: a draft equal to it is done, a queued newer one goes out next, typed over the person's own.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @param text - the text the server holds now
   */
  private written(owner: string, slot: TextSlot, text: string): void {
    const field = this.state(owner, slot);
    const done = field.draft === text && !field.editing;
    this.put(owner, slot, { ...field, stored: text, base: text, sending: null, refusal: null, queued: false, ...(done ? { draft: null } : {}) });
    if (field.queued) this.flush(owner, slot);
  }

  /**
   * Takes a refusal: the typed text stays the field's value, with the reason beside it.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @param text - the text that was refused
   * @param error - the reason
   */
  private refused(owner: string, slot: TextSlot, text: string, error: unknown): void {
    const field = this.state(owner, slot);
    this.put(owner, slot, { ...field, sending: null, queued: false, refusal: messageOf(error), draft: field.draft ?? text });
  }

  /**
   * Returns a field's state.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @returns the state
   */
  private state(owner: string, slot: TextSlot): FieldState {
    return this.fields.get(`${owner}/${slot}`) ?? BLANK;
  }

  /**
   * Stores a field's state and tells the listeners.
   *
   * @param owner - the id of the character or archetype
   * @param slot - the slot
   * @param next - the state
   */
  private put(owner: string, slot: TextSlot, next: FieldState): void {
    this.fields.set(`${owner}/${slot}`, Object.freeze(next));
    this.keep();
    for (const listener of [...this.listeners]) listener();
  }

  /**
   * Writes every draft the server does not hold yet to the backup, so a reload brings it back.
   */
  private keep(): void {
    if (this.backup === null) return;
    const kept: Record<string, KeptText> = {};
    for (const [key, field] of this.fields) {
      if (field.draft !== null) kept[key] = { text: field.draft, base: field.base };
    }
    try {
      this.backup.write(Object.keys(kept).length === 0 ? null : JSON.stringify(kept));
    } catch {
      // A full or blocked storage keeps nothing; the drafts stay in this page and count as unsaved there.
    }
  }
}

/**
 * Reads the drafts a backup kept; anything that is not a kept draft is passed over.
 *
 * @param backup - the backup, or `null`
 * @returns the drafts by `<owner>/<slot>`
 */
function readKept(backup: TextDraftBackup | null): [string, KeptText][] {
  let parsed: unknown;
  try {
    const raw = backup?.read() ?? null;
    parsed = raw === null ? null : JSON.parse(raw);
  } catch {
    return [];
  }
  if (typeof parsed !== "object" || parsed === null) return [];
  const kept: [string, KeptText][] = [];
  for (const [key, value] of Object.entries(parsed as Record<string, unknown>)) {
    const entry = value as Partial<KeptText> | null;
    const slot = key.slice(key.lastIndexOf("/") + 1);
    if ((slot !== "name" && slot !== "description") || typeof entry?.text !== "string") continue;
    kept.push([key, { text: entry.text, base: typeof entry.base === "string" ? entry.base : "" }]);
  }
  return kept;
}
