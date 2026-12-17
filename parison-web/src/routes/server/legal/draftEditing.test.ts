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
 * A seeded model of two people who edit one legal draft while saves fail, answers get lost and pages are loaded
 * again: nothing typed vanishes undecided, and nobody overwrites a text they were not shown.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { AdminVersion } from "@/api/legal";

import {
  carried, changes, contentOf, edit, fieldOf, parseEditing, receive, resolve, saved, savedTexts, seen, sending, start, textsOf, type Conflict, type DraftContent, type DraftField, type Editing,
} from "./draftEditing.ts";

/** The number of seeds. */
const SEEDS = 400;

/** The steps of one seed. */
const STEPS = 80;

/** The places text is typed in. */
const PLACES: readonly (readonly [string, DraftField])[] = [["en", "title"], ["en", "body"], ["de", "body"], ["", "note"]];

/**
 * Makes a draft.
 *
 * @param revision - its revision
 * @param content - what it says
 * @returns the draft
 */
function draft(revision: string, content: DraftContent): AdminVersion {
  return {
    label: "1", state: "DRAFT", current: false, reagree: true, createdAt: "", revision, changeNote: content.note.trim(),
    texts: textsOf(content).map((text) => ({ ...text, sha256: "" })),
  };
}

/**
 * A repeatable source of chance.
 *
 * @param seed - the seed
 * @returns a function that gives a whole number below a bound
 */
function chance(seed: number): (below: number) => number {
  let state = seed * 2_654_435_761 + 1;
  return (below) => {
    state = (Math.imul(state ^ (state >>> 15), 2_246_822_519) + 3_266_489_917) | 0;
    return ((state ^ (state >>> 13)) >>> 0) % below;
  };
}

/** One person at the draft. */
interface Person {
  /** Their editing. */
  state: Editing;
  /** What they typed last per place and neither saved nor gave up. */
  readonly typed: Map<string, string>;
  /** Every saved text they were shown. */
  readonly shown: Set<string>;
  /** Every text they know: their own, those their draft began with, and those they said they saw. */
  readonly known: Set<string>;
  /** Saves whose answer is on its way. */
  readonly answers: { over: string; sent: DraftContent; revision: string }[];
}

/**
 * Notes what a person sees now.
 *
 * @param person - the person
 */
function look(person: Person): void {
  for (const [language, field] of PLACES) person.shown.add(fieldOf(person.state.mine, language, field).trim());
  for (const conflict of person.state.conflicts) for (const text of savedTexts(conflict)) person.shown.add(text.trim());
}

/**
 * Notes that a person knows every text that is on their screen.
 *
 * @param person - the person
 */
function know(person: Person): void {
  for (const [language, field] of PLACES) person.known.add(fieldOf(person.state.mine, language, field).trim());
}

/**
 * Tells whether a person could publish the saved draft now.
 *
 * @param person - the person
 * @param server - the saved draft
 * @returns `true` when nothing keeps them from it
 */
function ready(person: Person, server: AdminVersion): boolean {
  return person.state.revision === server.revision && person.state.conflicts.length === 0 && person.state.news.length === 0
    && changes(person.state).length === 0;
}

/**
 * Plays one seed.
 *
 * @param seed - the seed
 */
function play(seed: number): void {
  const next = chance(seed);
  let count = 0;
  const first: DraftContent = { note: "", texts: { en: { title: "T", summary: "", body: "B" } } };
  let server = draft("r0", first);
  let open = first;
  const ever = new Set<string>(["T", "B", ""]);
  const people: Person[] = [0, 1].map(() => ({ state: start(server), typed: new Map(), shown: new Set<string>(), known: new Set<string>(), answers: [] }));
  people.forEach(look);
  people.forEach(know);
  for (let step = 0; step < STEPS; step += 1) {
    const person = people[next(2)] as Person;
    const action = next(10);
    if (action <= 2) {
      const [language, field] = PLACES[next(PLACES.length)] as (typeof PLACES)[number];
      count += 1;
      person.state = edit(person.state, language, field, `${seed}-${count}`);
      person.typed.set(`${language}/${field}`, `${seed}-${count}`);
      person.known.add(`${seed}-${count}`);
    } else if (action <= 4 && person.state.conflicts.length === 0 && textsOf(person.state.mine).every((text) => text.title !== "")) {
      const over = person.state.revision;
      const sent = person.state.mine;
      person.state = sending(person.state);
      const fate = next(4);
      if (fate === 0) {
        continue; // Never reached the server.
      }
      if (server.revision !== over) {
        if (fate !== 1) person.state = receive(person.state, server, true);
      } else {
        for (const [language, field] of PLACES) {
          const before = fieldOf(contentOf(server), language, field).trim();
          if (before !== fieldOf(sent, language, field).trim()) {
            assert.ok(person.shown.has(before), `seed ${seed} step ${step}: overwrote ${before} unseen`);
          }
        }
        server = draft(`r${step + 1}`, sent);
        for (const [language, field] of PLACES) ever.add(fieldOf(sent, language, field).trim());
        // The answer is lost, late or here.
        if (fate >= 2) person.answers.push({ over, sent, revision: server.revision ?? "" });
        if (fate === 3) person.state = saved(person.state, ...(Object.values(person.answers.pop() ?? {}) as [string, DraftContent, string]));
      }
    } else if (action === 5) {
      person.state = receive(person.state, server);
    } else if (action === 6) {
      const back = parseEditing(JSON.stringify(person.state));
      assert.ok(back !== null);
      person.state = receive(back, server);
      person.answers.length = 0;
    } else if (action === 8) {
      if (person.state.conflicts.length === 0) {
        person.state = seen(person.state);
        know(person);
      }
    } else if (action === 9) {
      // One time in three the draft goes: published by somebody who sees all that is saved, or deleted.
      const fate = next(6);
      if (fate > 1 || (fate === 0 && !ready(person, server))) continue;
      if (fate === 0) {
        open = { ...contentOf(server), note: "" };
      }
      server = draft(`r${step + 1}`, open);
      for (const one of people) {
        const asked = one.state.conflicts;
        one.answers.length = 0;
        if (changes(one.state).length === 0 && asked.length === 0) {
          // Nothing of theirs: they open the new draft as it is.
          one.state = start(server);
          know(one);
          one.typed.clear();
          continue;
        }
        one.state = receive(carried(one.state, fate === 1), server);
        for (const { language, field, theirs } of asked) {
          const now = one.state.conflicts.find((conflict) => conflict.language === language && conflict.field === field);
          const agreed = fieldOf(one.state.mine, language, field).trim() === fieldOf(contentOf(server), language, field).trim();
          assert.ok(fate === 1 ? now?.theirs === theirs : now !== undefined || agreed, `seed ${seed} step ${step}: ${theirs} vanished undecided`);
        }
      }
    } else if (person.answers.length > 0) {
      const answer = person.answers.shift();
      if (answer !== undefined) person.state = saved(person.state, answer.over, answer.sent, answer.revision);
    } else if (person.state.conflicts.length > 0) {
      const conflict = person.state.conflicts[next(person.state.conflicts.length)];
      if (conflict !== undefined) {
        const options = ["mine", "theirs", ...(conflict.later ?? []).map((_, index) => index)] as const;
        const choice = options[next(options.length)] as (typeof options)[number];
        person.state = resolve(person.state, conflict, choice);
        for (const text of savedTexts(conflict)) person.known.add(text.trim());
        if (choice !== "mine") person.typed.delete(`${conflict.language}/${conflict.field}`);
      }
    }
    look(person);
    for (const one of people) {
      for (const [language, field] of ready(one, server) ? PLACES : []) {
        const value = fieldOf(contentOf(server), language, field).trim();
        assert.ok(one.known.has(value), `seed ${seed} step ${step}: could publish ${value} without having been told`);
      }
      for (const [place, value] of one.typed) {
        const [language, field] = place.split("/") as [string, DraftField];
        assert.ok(ever.has(value) || fieldOf(one.state.mine, language, field) === value, `seed ${seed} step ${step}: lost ${value}`);
      }
    }
  }
  // Everybody can still finish: take in the saved draft, decide, save.
  for (const person of people) {
    person.state = receive(person.state, server, true);
    while (person.state.conflicts[0] !== undefined) person.state = resolve(person.state, person.state.conflicts[0], "mine");
    assert.equal(person.state.revision, server.revision, `seed ${seed}: cannot save any more`);
    server = draft(`end${people.indexOf(person)}`, person.state.mine);
    person.state = saved(person.state, person.state.revision, person.state.mine, server.revision ?? "");
    assert.deepEqual(changes(person.state), [], `seed ${seed}: never clean`);
  }
}

describe("two people on one draft", () => {
  it("lose nothing they typed and overwrite nothing they were not shown", () => {
    for (let seed = 1; seed <= SEEDS; seed += 1) play(seed);
  });
});

describe("one draft", () => {
  const base = draft("r1", { note: "", texts: { en: { title: "T", summary: "", body: "one\ntwo" } } });

  it("is unchanged by line ends and white space that saving drops", () => {
    assert.deepEqual(changes(edit(start(base), "en", "body", "one\r\ntwo\n")), []);
  });

  it("keeps an open decision when the other person saves something else", () => {
    const mine = edit(start(base), "en", "body", "mine");
    const asked = receive(mine, draft("r2", { note: "", texts: { en: { title: "T", summary: "", body: "theirs" } } }));
    assert.equal(asked.conflicts.length, 1);
    const still = receive(asked, draft("r3", { note: "note", texts: { en: { title: "T", summary: "", body: "theirs" } } }));
    assert.equal(still.conflicts.length, 1);
    assert.equal(still.mine.note, "note");
  });

  it("does not go back to a replaced revision, unless the server says it is the saved one", () => {
    const second = receive(start(base), draft("r2", { note: "", texts: { en: { title: "T", summary: "", body: "new" } } }));
    assert.equal(receive(second, base), second);
    assert.equal(receive(second, base, true).revision, "r1");
  });

  it("is carried whole to a draft that starts empty", () => {
    const left = carried(edit(start(base), "en", "body", "mine"), true);
    const next = receive(left, draft("n1", { note: "", texts: {} }));
    assert.equal(next.mine.texts.en?.title, "T");
    assert.equal(next.mine.texts.en?.body, "mine");
  });

  const theirs = { note: "", texts: { en: { title: "T", summary: "", body: "theirs" } } };

  it("keeps an open decision when its text goes on in the draft after the published one", () => {
    const asked = receive(edit(start(base), "en", "body", "mine"), draft("r2", theirs));
    const next = receive(carried(asked, false), draft("n1", theirs));
    assert.deepEqual(next.conflicts, [{ language: "en", field: "body", theirs: "theirs" }]);
    assert.equal(next.mine.texts.en?.body, "mine");
  });

  it("keeps the other person's text of an open decision when their draft was deleted", () => {
    const asked = receive(edit(start(base), "en", "body", "mine"), draft("r2", theirs));
    for (const body of ["", "public", "mine"]) {
      const next = receive(carried(asked, true), draft("n1", { note: "", texts: { en: { title: "T", summary: "", body } } }));
      // What the new draft holds is shown beside it, unless it is empty or the person's own text.
      assert.deepEqual(next.conflicts, [{ language: "en", field: "body", theirs: "theirs", ...(body === "public" ? { later: ["public"] } : {}) }]);
    }
  });

  it("shows a text saved into the new draft as well, whatever the open decision already holds", () => {
    const asked = receive(edit(start(base), "en", "body", "mine"), draft("r2", theirs));
    const newest = { note: "", texts: { en: { title: "T", summary: "", body: "newest" } } };
    const next = receive(carried(asked, true), draft("n1", newest));
    assert.deepEqual(next.conflicts, [{ language: "en", field: "body", theirs: "theirs", later: ["newest"] }]);
    assert.equal(next.mine.texts.en?.body, "mine");
    // The same text twice, or the person's own text, adds nothing.
    assert.deepEqual(receive(next, draft("n2", newest)).conflicts, next.conflicts);
    const chosen = resolve(next, next.conflicts[0] as Conflict, 0);
    assert.equal(chosen.mine.texts.en?.body, "newest");
    assert.deepEqual(chosen.conflicts, []);
  });

  it("never replaces the other person's text of an open decision by a later one unseen", () => {
    const asked = receive(edit(start(base), "en", "body", "mine"), draft("r2", theirs));
    let state = receive(asked, draft("r3", { note: "", texts: { en: { title: "T", summary: "", body: "second" } } }));
    state = receive(state, draft("r4", { note: "", texts: { en: { title: "T", summary: "", body: "third" } } }));
    assert.deepEqual(state.conflicts, [{ language: "en", field: "body", theirs: "theirs", later: ["second", "third"] }]);
  });

  it("keeps the other person's text of a carried decision when anything else is saved in the new draft", () => {
    const asked = receive(edit(start(base), "en", "body", "mine"), draft("r2", theirs));
    const blank = { note: "", texts: {} };
    let state = receive(carried(asked, true), draft("n1", blank));
    assert.equal(state.conflicts[0]?.theirs, "theirs");
    state = receive(state, draft("n2", { note: "a note", texts: {} }));
    assert.deepEqual(state.conflicts, [{ language: "en", field: "body", theirs: "theirs" }]);
    assert.equal(state.mine.note, "a note");
  });

  it("names the fields somebody else changed until the person saw them, whatever is saved in between", () => {
    const mine = edit(start(base), "", "note", "mine");
    const told = receive(mine, draft("r2", theirs));
    assert.deepEqual(told.news, [{ language: "en", field: "body" }]);
    const done = saved(sending(told), "r2", told.mine, "r3");
    assert.deepEqual(done.news, [{ language: "en", field: "body" }]);
    const again = receive(done, draft("r4", { ...theirs, note: "other" }));
    assert.deepEqual(again.news, [{ language: "en", field: "body" }, { language: "", field: "note" }]);
    assert.deepEqual(seen(again).news, []);
    assert.deepEqual(parseEditing(JSON.stringify(again))?.news, again.news);
  });

  it("is no news to the person who wrote it, though the answer to their save was lost", () => {
    const mine = edit(start(base), "en", "body", "mine");
    const told = receive(sending(mine), draft("r2", { note: "theirs", texts: { en: { title: "T", summary: "", body: "mine" } } }));
    assert.deepEqual(told.news, [{ language: "", field: "note" }]);
  });

  it("remembers a text that is sent again and again once", () => {
    let state = edit(start(base), "en", "body", "mine");
    for (let time = 0; time < 5; time += 1) state = sending(state);
    assert.equal(state.sent.length, 1);
  });

  it("is not read from something that is no editing", () => {
    for (const kept of [null, "", "{", "null", "1", "{}", '{"revision":"r","base":{"note":"","texts":{"en":{}}},"mine":{"note":"","texts":{}}}']) {
      assert.equal(parseEditing(kept), null);
    }
  });
});
