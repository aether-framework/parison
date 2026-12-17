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
 * Changes of relations another character stores, on their way to that character's document.
 *
 * @remarks
 * A relation is stored once, so a note typed on Mira about Tom may belong to Tom's document, which has to be opened
 * first. Each change waits here, outside every view, until Tom's document took it and saved it: it outlives the
 * section, the open document and, through the backup, the page. A change that cannot be made (the document is gone,
 * cannot be read, may not be changed, or someone else changed the same place meanwhile) stays with its reason until
 * the person tries again or discards it; another person's text is never written over unasked. A note about a relation
 * that was removed meanwhile can bring the relation back.
 *
 * Every browser tab of the person has its own store over one shared backup, which keeps each change by itself. The
 * backup is what counts: a change that is no longer in it was stored, replaced or discarded in some tab and is
 * forgotten in all. Only the tab that may edit a document makes the changes in it, so none is made twice.
 *
 * ```ts
 * writes.add({ holder: "tom", relation: "r1", field: "note", value: "Taught her to sail", base: "Taught her to fish", label });
 * writes.report("tom", token, port);   // the opened document; the change goes into it at once
 * ```
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";

import type { KeptTexts } from "../../../service/keptTexts.ts";
import type { CharacterJson, JsonValue } from "../../inherit/model/inheritance.ts";

import { ownRelations } from "./ties.ts";
import type { RelationJson } from "./ties.ts";

/** What a change is about: a relation's note, its kind as stored, or the relation as a whole, which is removed. */
export type TieField = "note" | "kind" | "remove";

/** A change of one relation in the document that stores it. */
export interface TieChangeInput {
  /** The id of the character that stores the relation. */
  readonly holder: string;
  /** The relation's id. */
  readonly relation: string;
  /** What changes. */
  readonly field: TieField;
  /** The new note or the new kind as the holder stores it; empty for a removal. */
  readonly value: string;
  /** What the person saw before the change: the note or the stored kind; for a removal both, as {@link seenWhole} writes them. */
  readonly base: string;
  /** What people call the change, as its undo step and in messages. */
  readonly label: string;
  /** The relation as the person saw it, to bring it back with a typed note when someone else removed it meanwhile. */
  readonly whole?: RelationJson | undefined;
}

/**
 * Why a change could not be made.
 *
 * - `missing`: the character is gone.
 * - `unreachable`: its document could not be read or saved.
 * - `readOnly`: the person may not change it now.
 * - `changed`: someone else changed the same place meanwhile.
 * - `gone`: the relation was removed meanwhile.
 * - `exists`: the holder has the same relation twice afterwards.
 * - `locked`: the place waits for a decision in the holder's own editor.
 * - `review`: the server refused the document with the change in it.
 * - `otherTab`: another tab has the document open and has not made the change.
 */
export type StuckReason = "missing" | "unreachable" | "readOnly" | "changed" | "gone" | "exists" | "locked" | "review" | "otherTab";

/** Every reason, to read a kept one by. */
const REASONS: readonly StuckReason[] = ["missing", "unreachable", "readOnly", "changed", "gone", "exists", "locked", "review", "otherTab"];

/** A change as it is kept: what it makes, and every text at its place that it may replace. */
interface KeptChange extends Omit<TieChangeInput, "base"> {
  /** What the person saw before the change, and what their own earlier changes of the place made of it. */
  readonly bases: readonly string[];
  /** Whether the person said that a relation removed meanwhile comes back with their note. */
  readonly restore?: boolean | undefined;
}

/** A document a writer is to open. */
export interface TieOpening {
  /** The character. */
  readonly holder: string;
  /** Goes up whenever the document is to be opened anew. */
  readonly attempt: number;
}

/** The reasons that are about the document in one tab, and may not hold in another or once it is opened again. */
const PASSING: ReadonlySet<StuckReason | null> = new Set(["missing", "unreachable", "readOnly", "otherTab"]);

/** A change on its way. */
export interface TieWrite extends KeptChange {
  /** Names the change while it is kept. */
  readonly id: string;
  /** `waiting` for its document, `applied` to it and not saved yet, or `stuck` until the person decides. */
  readonly status: "waiting" | "applied" | "stuck";
  /** Why it is stuck, or `null`. */
  readonly reason: StuckReason | null;
  /** What the holder stores at the place instead, when someone changed it, for a removal as {@link seenWhole} writes it; else `null`. */
  readonly theirs: string | null;
}

/** A change that waits in the holder's document beside someone else's, until one of them is chosen. */
export interface TieConflict {
  /** The person's text. */
  readonly mine: string;
  /** What the document holds. */
  readonly theirs: string;
  /** Takes what the document holds and ends the conflict. */
  readonly drop: () => void;
}

/** The holder's document as a writer has it open. */
export type HolderPort =
  | {
      /** The document is being read, is gone, or could not be read. */
      readonly status: "loading" | "missing" | "failed";
    }
  | {
      /** Another tab has the document open and is the one that may change it. */
      readonly status: "elsewhere";
      /** Whether the changes waited for that tab so long that the person is to know. */
      readonly long?: boolean;
    }
  | {
      /** The document is open. */
      readonly status: "ready";
      /** The content {@link saving} speaks of. */
      readonly content: CharacterJson;
      /** Whether it takes changes. */
      readonly canEdit: boolean;
      /** Where saving stands: everything is on the server, a save is due, or the server refused the content. */
      readonly saving: "saved" | "due" | "refused";
      /**
       * Returns the person's change of a place that waits for a decision beside someone else's, or `null`.
       *
       * @param relation - the relation's id
       * @param field - the place
       * @returns the conflict at exactly the place, or `null` when there is none
       */
      readonly conflict: (relation: string, field: TieField) => TieConflict | null;
      /**
       * Changes the document.
       *
       * @param update - makes the next content from the current one
       * @param label - the undo step's label
       * @returns what became of it
       */
      readonly change: (update: (content: CharacterJson) => CharacterJson, label: string) => "applied" | "unchanged" | "locked" | "readOnly";
      /** Saves now; a failed save is tried again. */
      readonly save: () => void;
    };

/** The opened document of a holder. */
type ReadyPort = HolderPort & { readonly status: "ready" };

/** Where changes are kept across a reload, each by itself; the tabs of a person share it. */
export type TieBackup = KeptTexts;

/** What applying a change to a content comes to. */
type Attempt =
  | { readonly kind: "done"; readonly content: CharacterJson }
  | { readonly kind: "already" }
  | { readonly kind: "stuck"; readonly reason: StuckReason; readonly theirs: string | null };

/**
 * Writes down what a person saw of a relation they remove, its kind and note.
 *
 * @param kind - the kind as stored
 * @param note - the note
 * @returns both as one text
 */
export function seenWhole(kind: string, note: string): string {
  return JSON.stringify([kind, note]);
}

/**
 * Makes a change on a content, unless what it replaces is not what the person saw.
 *
 * @param content - the holder's content
 * @param write - the change
 * @returns the next content, or why there is none
 */
function attempt(content: CharacterJson, write: KeptChange): Attempt {
  const own = ownRelations(content) ?? [];
  const current = own.find((relation) => relation.id === write.relation);
  if (current === undefined && write.restore === true && write.whole !== undefined) {
    const { kind, other } = write.whole;
    if (own.some((each) => each.other.character.document === other.character.document && each.kind === kind)) return { kind: "stuck", reason: "exists", theirs: null };
    return { kind: "done", content: withRelations(content, [...own, { ...write.whole, note: write.value }]) };
  }
  if (current === undefined) return write.field === "remove" ? { kind: "already" } : { kind: "stuck", reason: "gone", theirs: null };
  const now = write.field === "remove" ? seenWhole(current.kind, current.note) : current[write.field];
  if (write.field !== "remove" && now === write.value) return { kind: "already" };
  if (!write.bases.includes(now)) return { kind: "stuck", reason: "changed", theirs: now };
  if (
    write.field === "kind" &&
    own.some((each) => each !== current && each.other.character.document === current.other.character.document && each.kind === write.value)
  ) {
    return { kind: "stuck", reason: "exists", theirs: null };
  }
  return { kind: "done", content: withRelations(content, changed(own, write)) };
}

/**
 * Tells whether a content holds a change.
 *
 * @param content - the holder's content
 * @param write - the change
 * @returns `true` when making it would change nothing
 */
function holds(content: CharacterJson, write: KeptChange): boolean {
  const current = (ownRelations(content) ?? []).find((relation) => relation.id === write.relation);
  return write.field === "remove" ? current === undefined : current?.[write.field] === write.value;
}

/**
 * Makes a change on a list of relations.
 *
 * @param relations - the relations
 * @param write - the change
 * @returns the relations with it
 */
function changed(relations: readonly RelationJson[], write: KeptChange): readonly RelationJson[] {
  if (write.field === "remove") return relations.filter((relation) => relation.id !== write.relation);
  const field = write.field;
  return relations.map((relation) => (relation.id === write.relation ? { ...relation, [field]: write.value } : relation));
}

/**
 * Replaces the own relations of a content.
 *
 * @param content - the content
 * @param relations - the relations
 * @returns the content with them
 */
function withRelations(content: CharacterJson, relations: readonly RelationJson[]): CharacterJson {
  return { ...content, values: { ...(content.values ?? {}), relations: relations as unknown as JsonValue } };
}

/**
 * The changes of relations other characters store, each kept until its document saved it or the person let it go.
 */
export class TieWrites {
  /** The changes by their ids, which is the order they were made in; a new list whenever one changes. */
  private entries: readonly TieWrite[] = [];
  /** The opened documents by holder, then by the writer that opened them. */
  private readonly ports = new Map<string, Map<object, HolderPort>>();
  /** Who listens for changes. */
  private readonly listeners = new Set<() => void>();
  /** Where the changes are kept across a reload and for the other tabs, or `null`. */
  private readonly backup: TieBackup | null;
  /** Makes the ids of changes; a later one sorts after an earlier one. */
  private readonly newId: () => string;
  /** The text the backup keeps of each change, as this store last read or wrote it. */
  private readonly kept = new Map<string, string>();
  /** The changes this store let go, so a backup that could not remove one does not bring it back. */
  private readonly gone = new Set<string>();
  /** The relation each change found in its document, `null` where it brought one back, until it is saved, to take it back by. */
  private readonly priors = new Map<string, RelationJson | null>();
  /** The changes let go while their document refused to give them back; it does once it takes changes again. */
  private readonly owed = new Map<string, TieWrite>();
  /** The character whose document is opened ahead of a change, or `null`. */
  private near: string | null = null;
  /** The last change of each place that left, since a list of documents may still show what it replaced. */
  private readonly settled = new Map<string, KeptChange>();
  /** The documents writers open; the same list until it changes. */
  private wanted: readonly TieOpening[] = [];
  /** The documents to open when nobody is there to decide about stuck changes; the same list until it changes. */
  private due: readonly TieOpening[] = [];
  /** How often each character's document was asked for anew. */
  private readonly attempts = new Map<string, number>();

  /**
   * Creates the store; changes the backup keeps from an earlier page or another tab wait for their documents again.
   *
   * @param backup - where the changes are kept, or `null` for nowhere
   * @param newId - makes ids that never repeat and sort in the order they were made
   */
  constructor(backup: TieBackup | null = null, newId: () => string = stableId) {
    this.backup = backup;
    this.newId = newId;
    this.read();
    this.refreshOpenings();
  }

  /**
   * Listens for changes of the store.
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
   * Returns the changes on their way.
   *
   * @returns the changes, the same list until one changes
   */
  list(): readonly TieWrite[] {
    return this.entries;
  }

  /**
   * Returns the documents to open: those a change waits for, and the one the person is about to change.
   *
   * @returns the documents, the same list until it changes
   */
  openings(): readonly TieOpening[] {
    return this.wanted;
  }

  /**
   * Returns the documents that can go on without the person: those with a change that is on its way, has to be taken
   * back, or may succeed once its document can be used. One that waits for a decision keeps no document open, since
   * that would keep other tabs from editing it.
   *
   * @returns the documents, the same list until it changes
   */
  dueOpenings(): readonly TieOpening[] {
    return this.due;
  }

  /**
   * Tells whether a change is in this page alone, since the storage did not take it: closing the page loses it.
   *
   * @returns `true` while there is such a change
   */
  atRisk(): boolean {
    return this.entries.some((entry) => !this.kept.has(entry.id));
  }

  /** Takes over what the other tabs did to the changes; to be called whenever the backup may have changed. */
  sync(): void {
    const before = this.entries;
    const owed = this.owed.size;
    this.read();
    for (const holder of this.holders()) if (this.portOf(holder)?.status === "ready") this.drive(holder);
    if (this.entries !== before || this.owed.size !== owed || this.atRisk()) this.tell();
  }

  /**
   * Names the character whose relation the person is about to change, so its document is open by the time they are done.
   *
   * @param holder - the character that stores the relation, or `null` for none
   */
  prepare(holder: string | null): void {
    this.sync();
    if (this.near === holder) return;
    this.near = holder;
    this.tell();
  }

  /**
   * Takes a change; it goes into its document at once when that is open. A later change of the same place replaces an
   * earlier one that this store showed and that is still on its way, and a removal replaces them all. One another tab
   * made unseen stays beside it.
   *
   * @param input - the change
   */
  add(input: TieChangeInput): void {
    const shown = new Set(this.entries.filter((each) => overlaps(input, each)).map((each) => each.id));
    this.read();
    const replaced = this.entries.filter((each) => shown.has(each.id));
    const { base, ...change } = input;
    const bases = input.field === "remove" ? this.wholesOf(input, replaced) : this.textsOf(input, input.field, base, replaced);
    const entry: TieWrite = Object.freeze({ ...change, bases, id: this.newId(), status: "waiting" as const, reason: null, theirs: null });
    for (const each of replaced) this.giveBack(each);
    this.entries = [...this.entries.filter((each) => !replaced.includes(each)), entry];
    this.drive(input.holder);
    this.tell();
  }

  /**
   * Returns a holder's content with the changes on their way in it, as the person is to see it. A change of a kind or
   * a removal that is stuck does not show, since the document has not taken it; a typed note always does.
   *
   * @param holder - the character
   * @param content - its content as stored
   * @param writes - the changes to show, those on their way unless given
   * @returns the content with the changes; the same content when there are none
   */
  overlay(holder: string, content: CharacterJson, writes: readonly TieWrite[] = this.entries): CharacterJson {
    const own = ownRelations(content);
    if (own === undefined) return content;
    const open = writes.filter((entry) => entry.holder === holder && (entry.status !== "stuck" || entry.field === "note"));
    if (open.length === 0) return content;
    return withRelations(content, open.reduce(changed, own));
  }

  /**
   * Takes the state of a holder's document from the writer that has it open, and makes the changes that wait for it.
   * What was stuck is judged anew when the document can be used for the first time since it was opened.
   *
   * @param holder - the character
   * @param writer - names the writer
   * @param port - the document
   */
  report(holder: string, writer: object, port: HolderPort): void {
    const before = this.entries;
    const owed = this.owed.size;
    this.read();
    const was = this.portOf(holder)?.status;
    const open = this.ports.get(holder) ?? new Map<object, HolderPort>();
    open.set(writer, port);
    this.ports.set(holder, open);
    const now = this.portOf(holder)?.status;
    if (now !== was && (now === "ready" || ((now === "missing" || now === "failed") && was !== "ready"))) {
      this.alter(holder, (entry) => (entry.status === "stuck" && (now === "ready" || PASSING.has(entry.reason)) ? waiting(entry) : entry));
    }
    if (port.status === "elsewhere" && now === "elsewhere") {
      // Whether the other tab saved it shows once it is gone from the backup.
      this.alter(holder, (entry) =>
        entry.status === "applied" || (entry.status === "waiting" && port.long === true)
          ? port.long === true
            ? stuck(entry, "otherTab")
            : waiting(entry)
          : entry,
      );
    }
    this.drive(holder);
    if (this.entries !== before || this.owed.size !== owed) this.tell();
  }

  /**
   * Forgets a writer whose document closed. A change its document took but had not saved is checked again by the next
   * writer.
   *
   * @param holder - the character
   * @param writer - names the writer
   */
  leave(holder: string, writer: object): void {
    const open = this.ports.get(holder);
    if (open === undefined || !open.delete(writer)) return;
    if (open.size === 0) this.ports.delete(holder);
    if (this.portOf(holder)?.status === "ready") return;
    const before = this.entries;
    this.read();
    this.alter(holder, (entry) => (entry.status === "applied" ? waiting(entry) : entry));
    if (this.entries !== before) this.tell();
  }

  /**
   * Makes a stuck change again, over what the person was told its document holds: they saw the reason and decided. The
   * tab that may edit the document makes it. A note about a relation that was removed brings the relation back.
   *
   * @param id - the change
   */
  retry(id: string): void {
    const shown = this.entries.find((each) => each.id === id);
    const before = this.entries;
    this.read();
    const entry = this.entries.find((each) => each.id === id);
    if (shown?.status !== "stuck" || entry?.status !== "stuck") {
      if (this.entries !== before) this.tell();
      return;
    }
    const bases = shown.theirs === null || entry.bases.includes(shown.theirs) ? entry.bases : [...entry.bases, shown.theirs];
    const port = this.portOf(entry.holder);
    if (port?.status === "missing" || port?.status === "failed") {
      this.ports.delete(entry.holder);
      this.attempts.set(entry.holder, (this.attempts.get(entry.holder) ?? 0) + 1);
    }
    // The server is asked again only about a changed content, so a refused change leaves it and goes in anew.
    if (entry.reason === "review") this.takeBack(entry);
    this.alter(entry.holder, (each) => (each === entry ? waiting({ ...entry, bases, ...(entry.reason === "gone" ? { restore: true } : {}) }) : each));
    this.drive(entry.holder);
    this.tell();
  }

  /**
   * Lets a change go; the relation stays as its document has it without the change.
   *
   * @param id - the change
   */
  discard(id: string): void {
    const before = this.entries;
    this.read();
    const entry = this.entries.find((each) => each.id === id);
    if (entry !== undefined) {
      this.entries = this.entries.filter((each) => each !== entry);
      this.letGo(entry);
      this.drive(entry.holder);
    }
    if (this.entries !== before) this.tell();
  }

  /**
   * Takes over what the backup keeps now: new changes, those another tab decided about, and the end of those that are
   * no longer kept. A change the backup never took stays.
   */
  private read(): void {
    if (this.backup === null) return;
    let kept: ReadonlyMap<string, string>;
    try {
      kept = this.backup.read();
    } catch {
      // A blocked storage says nothing about the changes; they stay in this page.
      return;
    }
    const next: TieWrite[] = [];
    const ended: TieWrite[] = [];
    const again: TieWrite[] = [];
    const known = new Set(this.entries.map((entry) => entry.id));
    for (const entry of this.entries) {
      const raw = kept.get(entry.id);
      if (raw === undefined) {
        if (this.kept.delete(entry.id)) ended.push(entry);
        else next.push(entry);
        continue;
      }
      if (raw === this.kept.get(entry.id)) {
        next.push(entry);
        continue;
      }
      this.kept.set(entry.id, raw);
      const read = parsed(entry.id, raw);
      // The person tries a change the server refused again, in a tab that cannot: the document here sends it anew.
      if (entry.reason === "review" && read?.status === "waiting") again.push(entry);
      // What a document here took is followed here, whatever another tab made of it.
      next.push(read === null || entry.status === "applied" ? entry : this.adopted(read));
    }
    for (const [id, raw] of kept) {
      if (known.has(id) || this.gone.has(id)) continue;
      const read = parsed(id, raw);
      if (read === null) continue;
      this.kept.set(id, raw);
      next.push(this.adopted(read));
    }
    if (next.length === this.entries.length && next.every((entry, at) => entry === this.entries[at])) return;
    this.entries = next.sort((a, b) => (a.id < b.id ? -1 : 1));
    for (const entry of ended) this.letGo(entry);
    for (const entry of again) this.takeBack(entry);
  }

  /**
   * Takes a change from the backup. A reason that was about the document in another tab does not count where the
   * document is open for editing.
   *
   * @param entry - the change
   * @returns the change
   */
  private adopted(entry: TieWrite): TieWrite {
    return PASSING.has(entry.reason) && this.portOf(entry.holder)?.status === "ready" ? waiting(entry) : entry;
  }

  /**
   * Ends a change that was stored, replaced or discarded: a document here that still holds it unsaved gives it back.
   *
   * @param entry - the change, which is no longer in the list
   */
  private letGo(entry: TieWrite): void {
    const port = this.portOf(entry.holder);
    if (port?.status === "ready") dropOwn(entry, port);
    this.giveBack(entry);
    this.settled.set(placeOf(entry), entry);
    if (port?.status === "ready") port.save();
  }

  /**
   * Takes a change that was let go out of its document, as soon as the document takes changes.
   *
   * @param entry - the change, which is no longer in the list
   */
  private giveBack(entry: TieWrite): void {
    this.takeBack(entry);
    if (this.priors.has(entry.id) && this.portOf(entry.holder)?.status === "ready") this.owed.set(entry.id, entry);
  }

  /**
   * Takes a change out of the open document again while it is not saved. Where the document refuses, what the change
   * replaced stays known, so it can be taken out later.
   *
   * @param entry - the change
   */
  private takeBack(entry: TieWrite): void {
    const prior = this.priors.get(entry.id);
    const port = this.portOf(entry.holder);
    if (prior === undefined || port?.status !== "ready") return;
    if (port.saving === "saved" && !holdsIn(port, entry)) {
      this.priors.delete(entry.id);
      return;
    }
    const outcome = port.change((content) => {
      if (!holds(content, entry)) return content;
      const own = ownRelations(content) ?? [];
      if (prior === null) return withRelations(content, own.filter((relation) => relation.id !== entry.relation));
      if (entry.field === "remove") return withRelations(content, [...own, prior]);
      return withRelations(content, changed(own, { ...entry, value: prior[entry.field] }));
    }, entry.label);
    if (outcome === "applied" || outcome === "unchanged") this.priors.delete(entry.id);
    if (outcome === "applied") this.unsaved(entry.holder);
  }

  /**
   * Replaces changes of a holder, keeping the list when none differs.
   *
   * @param holder - the character
   * @param update - returns what becomes of a change
   */
  private alter(holder: string, update: (entry: TieWrite) => TieWrite): void {
    const next = this.entries.map((entry) => (entry.holder === holder ? update(entry) : entry));
    if (next.some((entry, at) => entry !== this.entries[at])) this.entries = next;
  }

  /**
   * Moves every change of a holder as far as its document allows.
   *
   * @param holder - the character
   */
  private drive(holder: string): void {
    const port = this.portOf(holder);
    if (port === undefined || port.status === "loading" || port.status === "elsewhere") return;
    let save = false;
    if (port.status === "ready" && port.canEdit) {
      // The latest goes first, since each goes back to what it found.
      for (const entry of [...this.owed.values()].reverse()) {
        if (entry.holder !== holder) continue;
        this.takeBack(entry);
        if (this.priors.has(entry.id)) continue;
        this.owed.delete(entry.id);
        save = true;
      }
    }
    for (let again = true; again;) {
      again = false;
      for (const entry of this.entries.filter((each) => each.holder === holder)) {
        const moved = this.moved(entry, port);
        if (moved === entry) continue;
        if (moved === null) {
          this.settled.set(placeOf(entry), entry);
          this.priors.delete(entry.id);
          // A change that waited for this one can be judged now.
          again = true;
        } else if (moved.status === "applied") save = true;
        this.entries = this.entries.flatMap((each) => (each !== entry ? [each] : moved === null ? [] : [moved]));
      }
    }
    // Saved without the usual pause: the document is open for these changes alone and closes after them.
    if (save && port.status === "ready") port.save();
  }

  /**
   * Moves one change as far as its document allows.
   *
   * @param entry - the change
   * @param port - the document
   * @returns the change, the same when it did not move; `null` once it is saved
   */
  private moved(entry: TieWrite, port: HolderPort): TieWrite | null {
    if (port.status !== "ready") return entry.status === "stuck" ? entry : stuck(entry, port.status === "missing" ? "missing" : "unreachable");
    if (entry.status === "applied") {
      const followed = follow(entry, port);
      // Someone else's text came in below it: what the document held before is no longer what it goes back to.
      if (followed?.reason === "changed") this.priors.delete(entry.id);
      return followed;
    }
    if (entry.status === "stuck")
      return port.saving === "saved" && port.conflict(entry.relation, entry.field) === null && holds(port.content, entry) ? null : entry;
    // One change of a place at a time: the next is judged by what the document has stored of the one before.
    if (this.entries.some((each) => each !== entry && each.status === "applied" && (overlaps(entry, each) || overlaps(each, entry)))) return entry;
    return this.make(entry, port);
  }

  /**
   * Returns every text a change of a note or kind may replace: what the person saw, and, where their own earlier
   * change of the place is still on its way or was just saved, all that one could replace and what it made.
   *
   * @param input - names the holder and relation
   * @param field - the note or the kind
   * @param base - what the person saw
   * @param replaced - the changes the person sees and replaces
   * @returns the texts
   */
  private textsOf(input: TieChangeInput, field: "note" | "kind", base: string, replaced: readonly TieWrite[]): readonly string[] {
    const texts = new Set([base]);
    const place = placeOf({ ...input, field });
    const open = replaced.filter((entry) => placeOf(entry) === place && (entry.status !== "stuck" || entry.field === "note"));
    const saved = this.settled.get(place);
    if (saved !== undefined && (saved.value === base || saved.bases.includes(base) || open.length > 0))
      for (const text of [...saved.bases, saved.value]) texts.add(text);
    for (const each of open) for (const text of [...each.bases, each.value]) texts.add(text);
    return [...texts];
  }

  /**
   * Returns every state of a relation a removal may take away.
   *
   * @param input - the removal
   * @param replaced - the changes the person sees and replaces
   * @returns the states, as {@link seenWhole} writes them
   */
  private wholesOf(input: TieChangeInput, replaced: readonly TieWrite[]): readonly string[] {
    const [kind, note] = JSON.parse(input.base) as readonly [string, string];
    const notes = this.textsOf(input, "note", note, replaced);
    return this.textsOf(input, "kind", kind, replaced).flatMap((each) => notes.map((text) => seenWhole(each, text)));
  }

  /**
   * Makes a change on an open document.
   *
   * @param entry - the change
   * @param port - the document
   * @returns the change, applied or stuck; `null` when the document holds it already and is saved
   */
  private make(entry: TieWrite, port: ReadyPort): TieWrite | null {
    if (!port.canEdit) return stuck(entry, "readOnly");
    const conflict = port.conflict(entry.relation, entry.field);
    if (conflict !== null) {
      // The change itself waits there beside a text the person knows and chose to replace.
      if (conflict.mine !== entry.value || !entry.bases.includes(conflict.theirs)) return stuck(entry, "changed", conflict.theirs);
      conflict.drop();
    }
    // Judged on the content the document holds at this moment, which a snapshot may lag behind.
    const seen: { result: Attempt; prior: RelationJson | undefined } = { result: { kind: "already" }, prior: undefined };
    const outcome = port.change((content) => {
      seen.result = attempt(content, entry);
      seen.prior = ownRelations(content)?.find((relation) => relation.id === entry.relation);
      return seen.result.kind === "done" ? seen.result.content : content;
    }, entry.label);
    if (outcome === "locked") return stuck(entry, "locked");
    if (outcome === "readOnly") return stuck(entry, "readOnly");
    const result = seen.result;
    if (result.kind === "stuck") return stuck(entry, result.reason, result.theirs);
    if (outcome === "applied") {
      if (seen.prior !== undefined || entry.restore === true) this.priors.set(entry.id, seen.prior ?? null);
      this.unsaved(entry.holder);
    } else if (port.saving === "saved") return null;
    else if (port.saving === "refused") return stuck(entry, "review");
    return Object.freeze({ ...entry, status: "applied" as const, reason: null, theirs: null });
  }

  /**
   * Notes that a holder's document has a change to save, until its writers report again.
   *
   * @param holder - the character
   */
  private unsaved(holder: string): void {
    const open = this.ports.get(holder);
    for (const [writer, port] of open ?? []) if (port.status === "ready") open?.set(writer, { ...port, saving: "due" });
  }

  /**
   * Returns the open document of a holder, a usable one first.
   *
   * @param holder - the character
   * @returns the document, or `undefined` while no writer has it
   */
  private portOf(holder: string): HolderPort | undefined {
    const open = [...(this.ports.get(holder)?.values() ?? [])];
    return open.find((port) => port.status === "ready") ?? open[0];
  }

  /**
   * Returns the characters whose documents have work to do.
   *
   * @returns those a change waits for, and those that still hold one the person let go
   */
  private holders(): ReadonlySet<string> {
    return new Set([...this.entries, ...this.owed.values()].map((entry) => entry.holder));
  }

  /** Brings the lists of documents to open up to date, keeping each when nothing changed. */
  private refreshOpenings(): void {
    const opening = (holder: string): TieOpening => ({ holder, attempt: this.attempts.get(holder) ?? 0 });
    const next = [...new Set([...this.holders(), ...(this.near === null ? [] : [this.near])])].map(opening);
    if (JSON.stringify(next) !== JSON.stringify(this.wanted)) this.wanted = Object.freeze(next);
    const going = this.entries.filter((entry) => entry.status !== "stuck" || PASSING.has(entry.reason));
    const due = [...new Set([...going, ...this.owed.values()].map((entry) => entry.holder))].map(opening);
    if (JSON.stringify(due) !== JSON.stringify(this.due)) this.due = Object.freeze(due);
  }

  /**
   * Writes what changed into the backup, a new change before the one it replaces leaves. Where the storage is full, the
   * room of what left is used for what it did not take before.
   */
  private keep(): void {
    const complete = this.keepOpen();
    const open = new Set(this.entries.map((entry) => entry.id));
    let freed = false;
    for (const id of [...this.kept.keys()]) {
      if (open.has(id)) continue;
      this.kept.delete(id);
      this.gone.add(id);
      try {
        this.backup?.write(id, null);
        freed = true;
      } catch {
        // It is passed over when the backup is read again.
      }
    }
    if (freed && !complete) this.keepOpen();
  }

  /**
   * Writes the changes that differ from what the backup keeps of them.
   *
   * @returns whether the backup took every one
   */
  private keepOpen(): boolean {
    let complete = true;
    for (const entry of this.entries) {
      const raw = this.kept.get(entry.id);
      const text = JSON.stringify({ ...entry, ...(entry.status === "applied" ? { status: "waiting" } : {}) });
      // Another tab's word about a change this one is making is not answered: that would go back and forth.
      if (raw === text || (raw !== undefined && entry.status === "applied")) continue;
      try {
        this.backup?.write(entry.id, text);
        this.kept.set(entry.id, text);
      } catch {
        // A full or blocked storage keeps nothing; the change stays in this page and is offered again.
        complete = false;
      }
    }
    return complete;
  }

  /** Keeps the changes in the backup and tells the listeners. */
  private tell(): void {
    this.refreshOpenings();
    if (this.backup !== null) this.keep();
    for (const listener of [...this.listeners]) listener();
  }
}

/**
 * Names the place a change is about.
 *
 * @param change - the change
 * @returns the name
 */
function placeOf(change: Pick<TieChangeInput, "holder" | "relation" | "field">): string {
  return JSON.stringify([change.holder, change.relation, change.field]);
}

/**
 * Tells whether a change replaces another: it is about the same place, or removes the relation the other is about.
 *
 * @param change - the change
 * @param other - the other change
 * @returns `true` when nothing of the other is left once the change is made
 */
function overlaps(change: Pick<TieChangeInput, "holder" | "relation" | "field">, other: TieWrite): boolean {
  return change.holder === other.holder && change.relation === other.relation && (change.field === other.field || change.field === "remove");
}

/**
 * Ends the conflict that holds a change in its document, if it is this very change; one the person made in the
 * holder's own editor is theirs to decide there.
 *
 * @param entry - the change
 * @param port - the document
 */
function dropOwn(entry: TieWrite, port: ReadyPort): void {
  const conflict = port.conflict(entry.relation, entry.field);
  if (conflict?.mine === entry.value) conflict.drop();
}

/**
 * Puts a change back to waiting for its document.
 *
 * @param entry - the change
 * @returns the change
 */
function waiting(entry: TieWrite): TieWrite {
  return Object.freeze({ ...entry, status: "waiting" as const, reason: null, theirs: null });
}

/**
 * Marks a change as stuck.
 *
 * @param entry - the change
 * @param reason - why
 * @param theirs - what the document holds instead, or `null`
 * @returns the change
 */
function stuck(entry: TieWrite, reason: StuckReason, theirs: string | null = null): TieWrite {
  return Object.freeze({ ...entry, status: "stuck" as const, reason, theirs });
}

/**
 * Tells whether a document that reads as saved holds a change it does not speak of yet: the report was made before
 * the change. A change neither of the two holds was saved and then replaced, or undone by the person.
 *
 * @param port - the document as reported
 * @param entry - the change
 * @returns `true` while the change is newer than the report
 */
function holdsIn(port: ReadyPort, entry: TieWrite): boolean {
  if (holds(port.content, entry)) return false;
  const now: { held: boolean } = { held: false };
  port.change((content) => {
    now.held = holds(content, entry);
    return content;
  }, entry.label);
  return now.held;
}

/**
 * Follows a change its document took until the document saved it.
 *
 * @param entry - the change
 * @param port - the document
 * @returns the change; `null` once it is saved
 */
function follow(entry: TieWrite, port: ReadyPort): TieWrite | null {
  const conflict = port.conflict(entry.relation, entry.field);
  if (conflict !== null) return stuck(entry, "changed", conflict.theirs);
  if (port.saving === "saved") return holdsIn(port, entry) ? entry : null;
  if (!port.canEdit) return stuck(entry, "readOnly");
  return port.saving === "refused" ? stuck(entry, "review") : entry;
}

/**
 * Tells whether a value a backup kept is a relation.
 *
 * @param value - the value
 * @returns whether it is
 */
function isRelation(value: unknown): value is RelationJson {
  const read = value as { readonly [Key in keyof RelationJson]?: unknown } | null | undefined;
  const other = read?.other as { readonly character?: { readonly document?: unknown } } | null | undefined;
  return typeof read?.id === "string" && typeof read.kind === "string" && typeof read.note === "string" && typeof other?.character?.document === "string";
}

/**
 * Reads a change a backup kept.
 *
 * @param id - the change
 * @param raw - the kept text
 * @returns the change, or `null` when the text is not one
 */
function parsed(id: string, raw: string): TieWrite | null {
  let read: unknown;
  try {
    read = JSON.parse(raw);
  } catch {
    return null;
  }
  if (typeof read !== "object" || read === null) return null;
  const entry = read as Partial<Record<keyof TieWrite, unknown>>;
  if (!Array.isArray(entry.bases)) return null;
  const texts = [entry.holder, entry.relation, entry.value, entry.label, ...(entry.bases as readonly unknown[])];
  if (!texts.every((text) => typeof text === "string") || !(entry.field === "note" || entry.field === "kind" || entry.field === "remove")) return null;
  const { holder, relation, field, value, bases, label, whole, restore } = read as KeptChange;
  const change = { id, holder, relation, field, value, bases, label, ...(isRelation(whole) ? { whole, ...(restore === true ? { restore } : {}) } : {}) };
  const reason = REASONS.find((each) => each === entry.reason);
  if (entry.status !== "stuck" || reason === undefined) return Object.freeze({ ...change, status: "waiting" as const, reason: null, theirs: null });
  return Object.freeze({ ...change, status: "stuck" as const, reason, theirs: typeof entry.theirs === "string" ? entry.theirs : null });
}
