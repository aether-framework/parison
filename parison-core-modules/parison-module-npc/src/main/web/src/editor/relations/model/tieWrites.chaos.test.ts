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
 * Drives the changes of relations other characters store through seeded random orders of typing, slow and failing
 * documents, refused saves, another person's edits, closed editors and reloads, in one to three browser tabs that share
 * one storage and hear of each other late, and checks after every step:
 *
 * - every text the person typed was stored by its document, or is still kept in the storage, with a reason once it is
 *   stuck, unless they typed over it, removed the relation or discarded it themselves, in whichever tab;
 * - no text is stored a second time, after someone else replaced it, unless the person asked for it;
 * - another person's text is never written over, unless the person saw it or said so;
 * - a change in a document the server refuses never reads as on its way;
 * - once every document can be opened and saved, nothing is left on its way, and every tab shows what is stuck.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { CharacterJson } from "../../inherit/model/inheritance.ts";

import { seenWhole, TieWrites } from "./tieWrites.ts";
import type { HolderPort, TieBackup, TieConflict, TieField } from "./tieWrites.ts";
import { ownRelations } from "./ties.ts";
import type { RelationJson } from "./ties.ts";

/** The seeds of the long run. */
const SEEDS = 600;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 60);

/** Steps per sequence. */
const STEPS = 120;

/** The characters that store a relation with the edited one. */
const HOLDERS = ["tom", "ana"] as const;

/** The kinds a relation can have. */
const KINDS = ["friend", "parent", "child"] as const;

/** A text the person entered and what became of it. */
interface Typed {
  /** The character that stores it. */
  readonly holder: string;
  /** The note. */
  readonly text: string;
}

/**
 * Makes a seeded source of numbers in [0, 1) (mulberry32).
 *
 * @param seed - the seed
 * @returns the source
 */
function prng(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Makes the content of a character with one relation.
 *
 * @param key - the character's key
 * @returns the content
 */
function start(key: string): CharacterJson {
  return { key, values: { relations: [{ id: `r-${key}`, other: { character: { document: "mira" } }, kind: "friend", note: "" }] } };
}

/**
 * Returns a character's only relation.
 *
 * @param content - the character
 * @returns the relation, or `undefined` when it was removed
 */
function tieIn(content: CharacterJson): RelationJson | undefined {
  return ownRelations(content)?.[0];
}

/**
 * Returns a content with its only relation changed or removed.
 *
 * @param content - the content
 * @param tie - the relation, or `undefined` for none
 * @returns the content
 */
function withTie(content: CharacterJson, tie: RelationJson | undefined): CharacterJson {
  return { ...content, values: { relations: (tie === undefined ? [] : [tie]) as never } };
}

/** The server and what it ever stored. */
class Server {
  /** The contents by character; a character not in it was deleted. */
  readonly contents = new Map<string, CharacterJson>(HOLDERS.map((holder) => [holder, start(holder)]));
  /** Every note the server accepted, by character. */
  readonly accepted = new Set<string>();
  /** How often a document's save put a note in place of another, by character and note. */
  readonly puts = new Map<string, number>();
  /** The characters whose saves the server refuses. */
  readonly refuses = new Set<string>();

  /**
   * Stores a content.
   *
   * @param holder - the character
   * @param content - the content
   */
  store(holder: string, content: CharacterJson): void {
    const before = this.contents.get(holder);
    this.contents.set(holder, content);
    const note = tieIn(content)?.note;
    if (note !== undefined && (before === undefined || tieIn(before)?.note !== note))
      this.puts.set(`${holder}|${note}`, (this.puts.get(`${holder}|${note}`) ?? 0) + 1);
    if (note !== undefined) this.accepted.add(`${holder}|${note}`);
  }
}

/** A document opened by a writer: it keeps unsaved changes, merges per field and holds conflicts as the editor does. */
class OpenDocument {
  /** The server. */
  private readonly server: Server;
  /** The character. */
  private readonly holder: string;
  /** What the document was read as. */
  private base: CharacterJson;
  /** What it holds now. */
  private content: CharacterJson;
  /** Whether it takes changes. */
  canEdit = true;
  /** Whether this tab may change the document; one tab at a time does. */
  owned = true;
  /** Whether the last save was given up. */
  private failed = false;
  /** Whether the server refused the content as it is. */
  private review = false;
  /** The field whose change waits beside another person's, with the person's text. */
  private held: { readonly field: TieField; readonly mine: string } | null = null;

  /**
   * Opens the document.
   *
   * @param server - the server
   * @param holder - the character
   */
  constructor(server: Server, holder: string) {
    this.server = server;
    this.holder = holder;
    const read = server.contents.get(holder);
    if (read === undefined) throw new Error("gone");
    this.base = read;
    this.content = read;
  }

  /** Reads the server's content and merges it into the unsaved one. */
  refresh(): void {
    const theirs = this.server.contents.get(this.holder);
    if (theirs === undefined || theirs === this.base) return;
    const was = tieIn(this.base);
    const mine = tieIn(this.content);
    const now = tieIn(theirs);
    let merged = now;
    if (was !== undefined && (mine === undefined || now === undefined)) {
      const changed = JSON.stringify(mine) !== JSON.stringify(was);
      const changedThere = JSON.stringify(now) !== JSON.stringify(was);
      if (changed && changedThere && JSON.stringify(mine) !== JSON.stringify(now)) {
        this.held = mine === undefined ? { field: "remove", mine: "" } : mine.note !== was.note ? { field: "note", mine: mine.note } : { field: "kind", mine: mine.kind };
      } else if (changed) merged = mine;
    } else if (was !== undefined && mine !== undefined && now !== undefined) {
      for (const field of ["note", "kind"] as const) {
        if (mine[field] === was[field] || mine[field] === now[field]) continue;
        if (now[field] === was[field]) merged = { ...(merged ?? now), [field]: mine[field] };
        else this.held = { field, mine: mine[field] };
      }
    }
    this.base = theirs;
    this.content = withTie(theirs, merged);
  }

  /**
   * Saves what is unsaved.
   *
   * @param works - whether the server takes it
   */
  save(works: boolean): void {
    // A refused content is not sent again until it changes.
    if (!this.owned || this.review) return;
    if (works && this.content !== this.base && this.server.refuses.has(this.holder)) {
      this.review = true;
      return;
    }
    this.failed = !works && this.content !== this.base;
    if (!works || !this.canEdit || !this.server.contents.has(this.holder)) return;
    this.refresh();
    if (this.content !== this.base) this.server.store(this.holder, this.content);
    this.base = this.content;
  }

  /**
   * Describes the document as it is now to the store under test.
   *
   * @returns the port
   */
  port(): HolderPort {
    if (!this.owned) return { status: "elsewhere" };
    return {
      status: "ready",
      content: this.content,
      canEdit: this.canEdit,
      saving: this.review || this.failed ? "refused" : this.content === this.base && this.held === null ? "saved" : "due",
      conflict: (_relation, field) => this.conflict(field),
      change: (update) => {
        if (!this.canEdit) return "readOnly";
        const next = update(this.content);
        if (next === this.content) return "unchanged";
        if (this.held !== null) return "locked";
        this.content = next;
        this.review = false;
        this.failed = false;
        return "applied";
      },
      // Saving takes its time: the test decides when it ends and how.
      save: () => undefined,
    };
  }

  /**
   * Returns the conflict at a place.
   *
   * @param field - the place
   * @returns the conflict, or `null`
   */
  private conflict(field: TieField): TieConflict | null {
    const held = this.held;
    if (held === null || (held.field !== field && field !== "remove" && held.field !== "remove")) return null;
    const tie = tieIn(this.content);
    return {
      mine: held.mine,
      theirs: field === "remove" ? (tie === undefined ? "" : seenWhole(tie.kind, tie.note)) : (tie?.[field] ?? ""),
      drop: () => (this.held = null),
    };
  }
}

/** A browser tab: its own store, and the documents it has open. */
interface Tab {
  /** The store under test. */
  store: TieWrites;
  /** The opened documents by character; `null` for one that could not be read. */
  readonly open: Map<string, { readonly writer: object; readonly document: OpenDocument | null }>;
}

/**
 * Makes the storage several tabs share.
 *
 * @returns the backup, and the texts kept in it
 */
function storage(): { readonly backup: TieBackup; readonly kept: ReadonlyMap<string, string> } {
  const kept = new Map<string, string>();
  return {
    kept,
    backup: {
      read: () => new Map(kept),
      write: (id, value) => {
        if (value === null) kept.delete(id);
        else kept.set(id, value);
      },
    },
  };
}

/**
 * Runs one sequence.
 *
 * @param seed - the seed
 * @param count - how many tabs the person has open
 */
function run(seed: number, count: number): void {
  const random = prng(seed);
  const pick = <T>(values: readonly T[]): T => values[Math.floor(random() * values.length)] as T;
  const server = new Server();
  const { backup, kept } = storage();
  let ids = 0;
  const newId = (): string => String((ids += 1)).padStart(8, "0");
  const tabs: Tab[] = Array.from({ length: count }, () => ({ store: new TieWrites(backup, newId), open: new Map() }));
  const typed: Typed[] = [];
  const theirs = new Set<string>();
  const seen = new Set<string>();
  /** Texts whose save may have reached the server without the page hearing of it: those are sent again to be sure. */
  const unsure = new Set<string>();
  /** How often the person asked for a text again. */
  const asked = new Map<string, number>();
  const log: string[] = [];
  let made = 0;

  /**
   * Ends the person's care for the texts of a character a tab shows: they typed over them or removed the relation.
   *
   * @param tab - the tab
   * @param holder - the character
   */
  const letGo = (tab: Tab, holder: string): void => {
    const shown = new Set(
      tab.store
        .list()
        .filter((write) => write.holder === holder && write.field === "note")
        .map((write) => write.value),
    );
    for (let at = typed.length - 1; at >= 0; at -= 1) {
      const each = typed[at];
      if (each?.holder === holder && (shown.has(each.text) || server.accepted.has(`${holder}|${each.text}`))) typed.splice(at, 1);
    }
  };
  /**
   * Shows a character's relation to the person, as the section reads it.
   *
   * @param tab - the tab
   * @param holder - the character
   * @returns the relation
   */
  const look = (tab: Tab, holder: string): RelationJson | undefined => {
    const content = server.contents.get(holder);
    const tie = content === undefined ? undefined : tieIn(tab.store.overlay(holder, content));
    if (tie !== undefined) seen.add(`${holder}|${tie.note}`);
    return tie;
  };
  /**
   * Tells the store how a character's document stands.
   *
   * @param tab - the tab
   * @param holder - the character
   */
  const report = (tab: Tab, holder: string): void => {
    const opened = tab.open.get(holder);
    if (opened?.document == null) return;
    const port = opened.document.port();
    tab.store.report(holder, opened.writer, port);
    if (port.status === "ready" && port.saving === "refused") {
      const after = opened.document.port();
      if (after.status === "ready" && after.saving === "refused") {
        assert.deepEqual(
          tab.store.list().filter((write) => write.holder === holder && write.status === "applied"),
          [],
          `a refused change reads as on its way: ${where("report")}`,
        );
      }
    }
  };
  /**
   * Hands the document of a character to a tab that has it open, once no tab may change it any more.
   *
   * @param holder - the character
   */
  const handOver = (holder: string): void => {
    const all = tabs.flatMap((tab) => [{ tab, document: tab.open.get(holder)?.document }]).filter((each) => each.document != null);
    if (all.some((each) => each.document?.owned === true)) return;
    const next = all[0];
    if (next?.document == null) return;
    next.document.owned = true;
    next.document.refresh();
    report(next.tab, holder);
  };
  /**
   * Notes that the page stops following a document whose save may still arrive.
   *
   * @param tab - the tab
   * @param holder - the character
   */
  const loseSight = (tab: Tab, holder: string): void => {
    const note = tieIn(contentOf(tab, holder) ?? { key: "" })?.note;
    if (note !== undefined) unsure.add(`${holder}|${note}`);
  };
  /**
   * Closes a character's document, which saves it on its way out.
   *
   * @param tab - the tab
   * @param holder - the character
   * @param works - whether that save reaches the server
   */
  const close = (tab: Tab, holder: string, works: boolean): void => {
    const opened = tab.open.get(holder);
    if (opened === undefined) return;
    loseSight(tab, holder);
    tab.open.delete(holder);
    tab.store.leave(holder, opened.writer);
    opened.document?.save(works);
    handOver(holder);
  };
  /**
   * Opens a character's document.
   *
   * @param tab - the tab
   * @param holder - the character
   * @param works - whether it can be read
   */
  const openOne = (tab: Tab, holder: string, works: boolean): void => {
    if (tab.open.has(holder)) return;
    const writer = {};
    if (works && server.contents.has(holder)) {
      const document = new OpenDocument(server, holder);
      document.owned = !tabs.some((each) => each.open.get(holder)?.document?.owned === true);
      tab.open.set(holder, { writer, document });
      report(tab, holder);
      return;
    }
    tab.open.set(holder, { writer, document: null });
    tab.store.report(holder, writer, { status: works ? "missing" : "failed" });
  };
  /**
   * Ends a tab without a word: no document saves on its way out, and a new page starts from the storage.
   *
   * @param tab - the tab
   */
  const reload = (tab: Tab): void => {
    const holders = [...tab.open.keys()];
    for (const holder of holders) loseSight(tab, holder);
    tab.open.clear();
    tab.store = new TieWrites(backup, newId);
    for (const holder of holders) handOver(holder);
  };
  /**
   * Describes the sequence so far.
   *
   * @param context - the step
   * @returns the failure message
   */
  const where = (context: string): string => `seed ${String(seed)}, ${String(count)} tabs, ${context}\n${log.slice(-16).join("\n")}`;
  /**
   * Checks that every text is stored or kept, none is stored twice, and that nothing of the other person was lost unseen.
   *
   * @param context - the step, for the failure message
   */
  const check = (context: string): void => {
    const waiting = [...kept.values()].map((raw) => JSON.parse(raw) as { readonly holder: string; readonly field: string; readonly value: string });
    for (const each of typed) {
      const stays = waiting.some((write) => write.holder === each.holder && write.field === "note" && write.value === each.text);
      assert.ok(server.accepted.has(`${each.holder}|${each.text}`) || stays, `"${each.text}" vanished: ${where(context)}`);
    }
    for (const tab of tabs)
      for (const write of tab.store.list()) {
        assert.ok((write.status === "stuck") === (write.reason !== null), `"${write.value}" is stuck without a reason: ${where(context)}`);
        const decided = ["changed", "gone", "exists", "locked", "review"].includes(write.reason ?? "");
        const opened = tab.store.dueOpenings().some((opening) => opening.holder === write.holder);
        assert.ok(decided || opened, `nothing opens the document "${write.value}" waits for: ${where(context)}`);
      }
    for (const [place, times] of server.puts) {
      if (!place.includes("|mine") || unsure.has(place)) continue;
      assert.ok(times <= 1 + (asked.get(place) ?? 0), `"${place}" was stored ${String(times)} times: ${where(context)}`);
    }
    for (const each of theirs) {
      const [holder = "", note = ""] = each.split("|");
      const content = server.contents.get(holder);
      if (content === undefined || seen.has(each) || tieIn(content)?.note === note) continue;
      assert.fail(`the other person's "${note}" was written over unseen: ${where(context)}`);
    }
  };

  for (let step = 0; step < STEPS; step += 1) {
    const holder = pick(HOLDERS);
    const at = Math.floor(random() * tabs.length);
    const tab = tabs[at] as Tab;
    const name = `tab ${String(at)}:`;
    const roll = random();
    made += 1;
    if (roll < 0.2) {
      const tie = look(tab, holder);
      if (tie === undefined) continue;
      // While the person types, the world may move on: what they saw is fixed before that.
      if (random() < 0.4) otherEdits(holder);
      const text = `mine ${String(made)}`;
      log.push(`${name} type ${holder} ${text} over "${tie.note}"`);
      letGo(tab, holder);
      typed.push({ holder, text });
      tab.store.add({ holder, relation: tie.id, field: "note", value: text, base: tie.note, label: "note" });
    } else if (roll < 0.25) {
      const tie = look(tab, holder);
      if (tie === undefined) continue;
      log.push(`${name} kind ${holder}`);
      tab.store.add({ holder, relation: tie.id, field: "kind", value: pick(KINDS), base: tie.kind, label: "kind" });
    } else if (roll < 0.27) {
      const tie = look(tab, holder);
      if (tie === undefined) continue;
      log.push(`${name} remove ${holder}`);
      letGo(tab, holder);
      tab.store.add({ holder, relation: tie.id, field: "remove", value: "", base: seenWhole(tie.kind, tie.note), label: "remove" });
    } else if (roll < 0.42) {
      const works = random() < 0.8;
      log.push(`${name} open ${holder} ${String(works)}`);
      openOne(tab, holder, works);
    } else if (roll < 0.5) {
      const works = random() < 0.6;
      log.push(`${name} close ${holder} ${String(works)}`);
      close(tab, holder, works);
    } else if (roll < 0.64) {
      const works = random() < 0.75;
      log.push(`${name} save ${holder} ${String(works)}`);
      tab.open.get(holder)?.document?.save(works);
      report(tab, holder);
    } else if (roll < 0.73) {
      otherEdits(holder);
      if (random() < 0.5) {
        tab.open.get(holder)?.document?.refresh();
        report(tab, holder);
      }
    } else if (roll < 0.76) {
      const document = tab.open.get(holder)?.document;
      if (document != null) {
        document.canEdit = !document.canEdit;
        log.push(`${name} may edit ${holder} ${String(document.canEdit)}`);
        report(tab, holder);
      }
    } else if (roll < 0.79) {
      if (!server.refuses.delete(holder)) server.refuses.add(holder);
      log.push(`server refuses ${holder} ${String(server.refuses.has(holder))}`);
    } else if (roll < 0.82) {
      log.push(`${name} reload`);
      reload(tab);
    } else if (roll < 0.89) {
      log.push(`${name} hears of the others`);
      tab.store.sync();
    } else if (roll < 0.95) {
      const stuck = tab.store.list().filter((write) => write.status === "stuck");
      if (stuck.length === 0) continue;
      const write = pick(stuck);
      // The notice says what the document holds before the person decides.
      if (write.theirs !== null && write.field !== "kind")
        seen.add(`${write.holder}|${write.field === "note" ? write.theirs : (JSON.parse(write.theirs) as readonly string[])[1]}`);
      log.push(`${name} retry ${write.holder} ${write.field} ${String(write.reason)}`);
      // Removing after all is the person's word about the note as well.
      if (write.field === "remove") letGo(tab, write.holder);
      const place = `${write.holder}|${write.value}`;
      if (write.field === "note") asked.set(place, (asked.get(place) ?? 0) + 1);
      const attempt = (): number | undefined => tab.store.openings().find((opening) => opening.holder === write.holder)?.attempt;
      const before = attempt();
      tab.store.retry(write.id);
      // A document that could not be read is opened anew.
      const after = attempt();
      if (after !== undefined && after !== before) tab.open.delete(write.holder);
    } else if (roll < 0.98) {
      const stuck = tab.store.list().filter((write) => write.status === "stuck");
      if (stuck.length === 0) continue;
      const write = pick(stuck);
      log.push(`${name} discard ${write.holder} ${write.field} "${write.value}"`);
      const at2 = typed.findIndex((each) => write.field === "note" && each.holder === write.holder && each.text === write.value);
      if (at2 >= 0) typed.splice(at2, 1);
      tab.store.discard(write.id);
    } else {
      log.push(`delete ${holder}`);
      server.contents.delete(holder);
    }
    check(`step ${String(step)}`);
  }

  server.refuses.clear();
  for (const holder of HOLDERS) {
    for (const tab of tabs) close(tab, holder, true);
    const tab = pick(tabs);
    openOne(tab, holder, true);
    // Changes of one place go in one after another, each once the one before is stored.
    for (let round = 0; round < 4; round += 1) {
      tab.open.get(holder)?.document?.save(true);
      report(tab, holder);
      check("the end");
    }
  }
  for (const tab of tabs) tab.store.sync();
  for (const tab of tabs) {
    assert.deepEqual(
      tab.store.list().filter((write) => write.status !== "stuck"),
      [],
      `left on its way: ${where("the end")}`,
    );
    assert.deepEqual(
      tab.store.list().map((write) => write.id),
      [...kept.keys()].sort(),
      `a tab does not show what is kept: ${where("the end")}`,
    );
  }

  /**
   * Returns what the opened document of a character holds.
   *
   * @param tab - the tab
   * @param holder - the character
   * @returns the content, or `undefined` when it is not open
   */
  function contentOf(tab: Tab, holder: string): CharacterJson | undefined {
    const port = tab.open.get(holder)?.document?.port();
    return port?.status === "ready" ? port.content : undefined;
  }

  /**
   * Lets the other person change a character's note on the server, at times back to what the person saw earlier.
   *
   * @param holder - the character
   */
  function otherEdits(holder: string): void {
    const content = server.contents.get(holder);
    const tie = content === undefined ? undefined : tieIn(content);
    if (content === undefined || tie === undefined) return;
    const earlier = [...server.accepted].filter((each) => each.startsWith(`${holder}|`) && seen.has(each)).map((each) => each.slice(holder.length + 1));
    const note = earlier.length > 0 && random() < 0.3 ? pick(earlier) : `theirs ${String(made)}`;
    log.push(`other ${holder} ${note} over "${tie.note}"`);
    // The other person writes over what they see; their own earlier text is theirs to replace.
    theirs.delete(`${holder}|${tie.note}`);
    theirs.add(`${holder}|${note}`);
    const puts = new Map(server.puts);
    server.store(holder, withTie(content, { ...tie, note }));
    for (const [place, times] of puts) server.puts.set(place, times);
  }
}

for (const tabs of [1, 2, 3]) {
  test(`typed relation changes are stored or kept with a reason with ${String(tabs)} ${tabs === 1 ? "tab" : "tabs"} open (${seedsTitle(RUN, SEEDS)})`, () => {
    for (const seed of RUN) run(seed, tabs);
  });
}

test("the list a person reads may lag behind their own saved change", () => {
  const server = new Server();
  const store = new TieWrites();
  const document = new OpenDocument(server, "tom");
  const writer = {};
  store.report("tom", writer, document.port());
  store.add({ holder: "tom", relation: "r-tom", field: "note", value: "one", base: "", label: "note" });
  document.save(true);
  store.report("tom", writer, document.port());
  assert.deepEqual(store.list(), []);
  // The list still shows the note from before, so the next change names it as what the person saw.
  store.add({ holder: "tom", relation: "r-tom", field: "note", value: "two", base: "", label: "note" });
  document.save(true);
  store.report("tom", writer, document.port());
  assert.equal(tieIn(server.contents.get("tom") ?? start("tom"))?.note, "two");
});

test("a report made before a change never counts the change as saved", () => {
  const server = new Server();
  const store = new TieWrites();
  const document = new OpenDocument(server, "tom");
  const writer = {};
  const before = document.port();
  store.report("tom", writer, before);
  store.add({ holder: "tom", relation: "r-tom", field: "note", value: "one", base: "", label: "note" });
  store.report("tom", writer, before);
  assert.equal(store.list()[0]?.status, "applied");
});

/** A typed note about Tom. */
const NOTE = { holder: "tom", relation: "r-tom", field: "note", value: "one", base: "", label: "note" } as const;

test("a tab that only turns to a relation leaves what another tab keeps", () => {
  const { backup, kept } = storage();
  const idle = new TieWrites(backup);
  const typing = new TieWrites(backup);
  typing.add(NOTE);
  idle.prepare("tom");
  assert.equal(kept.size, 1);
  assert.equal(new TieWrites(backup).list()[0]?.value, "one");
});

test("a change discarded in one tab never returns from another", () => {
  const { backup, kept } = storage();
  const first = new TieWrites(backup);
  first.add(NOTE);
  const second = new TieWrites(backup);
  first.discard(first.list()[0]?.id ?? "");
  second.prepare("tom");
  const document = new OpenDocument(new Server(), "tom");
  second.report("tom", {}, document.port());
  assert.deepEqual(second.list(), []);
  assert.equal(kept.size, 0);
  const port = document.port();
  assert.equal(port.status === "ready" ? tieIn(port.content)?.note : undefined, "");
});

test("two tabs that type at the same place unseen keep both texts", () => {
  const { backup } = storage();
  const [first, second] = [new TieWrites(backup), new TieWrites(backup)];
  first.add(NOTE);
  second.add({ ...NOTE, value: "two" });
  assert.deepEqual(
    new TieWrites(backup)
      .list()
      .map((write) => write.value)
      .sort(),
    ["one", "two"],
  );
});

test("a document another tab has open is left to that tab, and taken once it is free", () => {
  const { backup } = storage();
  const store = new TieWrites(backup);
  const writer = {};
  const document = new OpenDocument(new Server(), "tom");
  store.report("tom", writer, { status: "elsewhere" });
  store.add(NOTE);
  assert.equal(store.list()[0]?.status, "waiting");
  store.report("tom", writer, { status: "elsewhere", long: true });
  assert.equal(store.list()[0]?.reason, "otherTab");
  store.report("tom", writer, document.port());
  assert.equal(store.list()[0]?.status, "applied");
});

test("a change that waits for the person's decision keeps no document open by itself", () => {
  const { backup } = storage();
  const store = new TieWrites(backup);
  const server = new Server();
  store.add(NOTE);
  assert.deepEqual(store.dueOpenings(), [{ holder: "tom", attempt: 0 }]);
  const note = tieIn(server.contents.get("tom") as CharacterJson) as RelationJson;
  server.store("tom", withTie(server.contents.get("tom") as CharacterJson, { ...note, note: "someone else's" }));
  store.report("tom", {}, new OpenDocument(server, "tom").port());
  assert.equal(store.list()[0]?.reason, "changed");
  assert.deepEqual(store.dueOpenings(), []);
  assert.deepEqual(store.openings(), [{ holder: "tom", attempt: 0 }]);
});

test("discarding a change the server refuses takes it out of the document as well", () => {
  const server = new Server();
  server.refuses.add("tom");
  const store = new TieWrites(storage().backup);
  const writer = {};
  const document = new OpenDocument(server, "tom");
  store.report("tom", writer, document.port());
  store.add(NOTE);
  document.save(true);
  store.report("tom", writer, document.port());
  assert.equal(store.list()[0]?.reason, "review");
  // Nothing changed, and the server was not asked again: trying again sends it once more.
  store.retry(store.list()[0]?.id ?? "");
  document.save(true);
  store.report("tom", writer, document.port());
  assert.equal(store.list()[0]?.reason, "review");
  store.discard(store.list()[0]?.id ?? "");
  const port = document.port();
  assert.equal(port.status === "ready" ? tieIn(port.content)?.note : undefined, "");
});

test("a change the storage does not take is kept in the page and says so", () => {
  let full = true;
  const { backup, kept } = storage();
  const store = new TieWrites({
    read: () => backup.read(),
    write: (id, value) => {
      if (full && value !== null) throw new Error("full");
      backup.write(id, value);
    },
  });
  store.add(NOTE);
  store.sync();
  assert.equal(store.list().length, 1);
  assert.equal(store.atRisk(), true);
  full = false;
  store.sync();
  assert.equal(kept.size, 1);
  assert.equal(store.atRisk(), false);
});

test("a change discarded without the right to edit leaves the document once the right is back", () => {
  const server = new Server();
  const store = new TieWrites(storage().backup);
  const writer = {};
  const document = new OpenDocument(server, "tom");
  store.report("tom", writer, document.port());
  store.add(NOTE);
  document.canEdit = false;
  store.report("tom", writer, document.port());
  assert.equal(store.list()[0]?.reason, "readOnly");
  store.discard(store.list()[0]?.id ?? "");
  assert.deepEqual(store.list(), []);
  document.canEdit = true;
  store.report("tom", writer, document.port());
  document.save(true);
  assert.equal(tieIn(server.contents.get("tom") ?? start("tom"))?.note, "");
});

test("a text typed after a discard is kept when the discarded one is taken back", () => {
  const server = new Server();
  const store = new TieWrites(storage().backup);
  const writer = {};
  const document = new OpenDocument(server, "tom");
  store.report("tom", writer, document.port());
  store.add(NOTE);
  document.canEdit = false;
  store.report("tom", writer, document.port());
  store.discard(store.list()[0]?.id ?? "");
  store.add({ ...NOTE, value: "two" });
  document.canEdit = true;
  store.report("tom", writer, document.port());
  store.retry(store.list()[0]?.id ?? "");
  document.save(true);
  store.report("tom", writer, document.port());
  assert.deepEqual(store.list(), []);
  assert.equal(tieIn(server.contents.get("tom") ?? start("tom"))?.note, "two");
});

test("trying a refused change again from a tab that does not own the document sends it again", () => {
  const server = new Server();
  server.refuses.add("tom");
  const { backup } = storage();
  const [owner, other] = [new TieWrites(backup), new TieWrites(backup)];
  const [ownerWriter, otherWriter] = [{}, {}];
  const document = new OpenDocument(server, "tom");
  owner.report("tom", ownerWriter, document.port());
  other.report("tom", otherWriter, { status: "elsewhere" });
  owner.add(NOTE);
  document.save(true);
  owner.report("tom", ownerWriter, document.port());
  other.sync();
  assert.equal(other.list()[0]?.reason, "review");
  server.refuses.delete("tom");
  other.retry(other.list()[0]?.id ?? "");
  owner.sync();
  document.save(true);
  owner.report("tom", ownerWriter, document.port());
  assert.equal(tieIn(server.contents.get("tom") ?? start("tom"))?.note, "one");
  assert.deepEqual(owner.list(), []);
});

test("a change that replaces a kept one in a full storage takes its place there", () => {
  const { backup, kept } = storage();
  const store = new TieWrites({
    read: () => backup.read(),
    write: (id, value) => {
      if (value !== null && kept.size > 0 && !kept.has(id)) throw new Error("full");
      backup.write(id, value);
    },
  });
  store.add(NOTE);
  store.add({ ...NOTE, value: "two", base: "one" });
  assert.equal(store.atRisk(), false);
  assert.deepEqual(
    new TieWrites(backup).list().map((write) => write.value),
    ["two"],
  );
});

test("what a backup keeps is taken over only where it is a change", () => {
  for (const raw of ["", "{", "null", "[1, null, {}]", '{"holder":"tom"}']) {
    assert.deepEqual(new TieWrites({ read: () => new Map([["1", raw]]), write: () => undefined }).list(), []);
  }
});
