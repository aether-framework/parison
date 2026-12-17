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
 * The reference model of the chaos tests: what every person typed, saw and decided, and the invariants that follow.
 *
 * @remarks
 * Test-only. The model knows nothing of merging. It works on documents read as places (see `docs.ts`), in which every
 * value a person types is unique, and keeps:
 *
 * - per person, a claim for every place they typed at: the value they put there, held until they themselves end it
 *   (another edit, an undo, "take theirs", a discard);
 * - per person, a claim for every pair of elements of a keyed array whose order they turned round by moving one;
 * - per value written, what its writer saw at the place before (the value shown when they typed, the other value of
 *   a conflict open there, or the other value of a conflict they decided with "keep mine");
 * - per place on the server, whose save put its value there;
 * - per tab of a person, which shown values that tab's own actions put there.
 *
 * From these:
 *
 * - I1: a claimed value is shown to its person in one of their tabs (in their own version, which includes the values
 *   of open conflicts, at the place or under the key the place had when they typed), or is the other side of a
 *   conflict of theirs, in a backup of theirs, or on the server while the tab has not read the server's newest
 *   version, unless the value now shown descends from it through people who saw what they overwrote. A claimed order of
 *   two elements holds while both are there, unless someone who had the person's order before them turned the two
 *   round since.
 * - I2: a save that changes a place another person saved carries a value whose writer saw that person's value.
 * - I4: an applied edit shows in the person's version; a refused one changes nothing.
 * - I6: an undo or redo changes only places whose shown value the tab's own action put there.
 * - I7: at rest, a place only one person ever changed holds what that person's last edit, undo or redo left there. A
 *   value they took back never returns, also when the save of it was stored without their knowing.
 *
 * I3 and I5 are checked by the harness when it drives everyone to rest.
 *
 * @packageDocumentation
 */

import { ABSENT, covers, type DocumentView, type Flat } from "./docs.ts";

/**
 * A broken invariant.
 */
export interface Violation {
  /** The invariant: `I1` to `I7`, or `fault` for an error thrown inside the store. */
  readonly invariant: "I1" | "I2" | "I3" | "I4" | "I5" | "I6" | "I7" | "fault";
  /** The person it happened to. */
  readonly client: string;
  /** The place, or an empty text when it has none. */
  readonly place: string;
  /** What happened. */
  readonly detail: string;
}

/**
 * Reads a place of a flattened document.
 *
 * @param flat - the document
 * @param place - the place
 * @returns the value, or {@link ABSENT}
 */
function at(flat: Flat, place: string): string {
  return flat.get(place) ?? ABSENT;
}

/**
 * Lists the places at which two flattened documents differ.
 *
 * @param before - one document
 * @param after - the other
 * @returns the places
 */
export function changed(before: Flat, after: Flat): string[] {
  const places: string[] = [];
  for (const [place, value] of before) {
    if (after.get(place) !== value) {
      places.push(place);
    }
  }
  for (const place of after.keys()) {
    if (!before.has(place)) {
      places.push(place);
    }
  }
  return places;
}

/**
 * A value a person put at a place.
 */
interface Claim {
  /** The value. */
  readonly value: string;
  /** The place under the store's key at the time, where a conflict about that key shows the value; or `null`. */
  readonly alias: string | null;
}

/**
 * The orders a person gave pairs of elements of one array.
 */
interface OrderClaim {
  /** The pairs, each as the element that comes first, a line break, and the element that comes after it. */
  readonly pairs: Set<string>;
  /** The people who had these pairs in this order before them since. */
  readonly seenBy: Set<string>;
  /**
   * For each pair, the elements right before its first and right after its second in the person's order when they
   * made it: where the person put an element between two others, these are the two sides of the place they chose.
   */
  readonly around?: Map<string, { readonly before: string | undefined; readonly after: string | undefined }>;
}

/**
 * Tells whether the order now keeps a person's claimed pair: the pair stands, or, where the person put an element
 * between two others that someone else has since turned round, the element stands on one of the two sides of that
 * place (see {@link otherSideHolds}). A place that cannot be kept whole may keep either side, never neither.
 *
 * @param pair - the claimed pair, first before second
 * @param around - what stood right before the first and right after the second when the pair was claimed
 * @param order - the order now
 * @returns `true` when the claim is kept
 */
export function claimKept(pair: string, around: { readonly before: string | undefined; readonly after: string | undefined } | undefined, order: readonly string[]): boolean {
  return stands(pair, order) === true || otherSideHolds(pair, around, order);
}

/**
 * Tells whether a claimed pair that does not stand is one of two sides of a place nobody can give any more: the person
 * put an element right after one element and before another, someone else has since put the other before the one, and
 * the element stands on the first side. Either side may then hold, never neither.
 *
 * @param pair - the claimed pair, first before second
 * @param around - what stood right before the first and right after the second when the pair was claimed
 * @param order - the order now
 * @returns `true` when the pair's place is contradicted by the order now and the element stands on its other side
 */
function otherSideHolds(pair: string, around: { readonly before: string | undefined; readonly after: string | undefined } | undefined, order: readonly string[]): boolean {
  if (around === undefined) {
    return false;
  }
  const [first, second] = pair.split("\n") as [string, string];
  const at = (element: string | undefined): number => (element === undefined ? -1 : order.indexOf(element));
  // The first was put right after `before` and before the second; now the second stands before `before`.
  const before = at(around.before);
  if (before >= 0 && around.before !== second && at(second) < before && before < at(first)) {
    return true;
  }
  // The second was put right before `after` and after the first; now `after` stands before the first.
  const after = at(around.after);
  return after >= 0 && around.after !== first && after < at(first) && at(second) < after;
}

/**
 * Lists the pairs of elements that stand the other way round in a second order.
 *
 * @param before - one order
 * @param after - the other
 * @returns the pairs in the second order's direction, each as first, line break, second
 */
function turned(before: readonly string[], after: readonly string[]): string[] {
  const was = new Map(before.map((each, index) => [each, index] as const));
  const shared = after.filter((each) => was.has(each));
  const pairs: string[] = [];
  for (let first = 0; first < shared.length; first++) {
    for (let second = first + 1; second < shared.length; second++) {
      if ((was.get(shared[first] as string) as number) > (was.get(shared[second] as string) as number)) {
        pairs.push(`${shared[first] as string}\n${shared[second] as string}`);
      }
    }
  }
  return pairs;
}

/**
 * Tells how a pair stands in an order.
 *
 * @param pair - the pair, as first, line break, second
 * @param order - the order
 * @returns `true` when the first comes before the second, `false` when after, `null` when one of them is not there
 */
function stands(pair: string, order: readonly string[]): boolean | null {
  const [first, second] = pair.split("\n") as [string, string];
  const one = order.indexOf(first);
  const other = order.indexOf(second);
  return one < 0 || other < 0 ? null : one < other;
}

/**
 * What the model keeps per person.
 */
interface Person {
  /** The value the person put at each place and has not given up. */
  readonly claims: Map<string, Claim>;
  /** The order the person gave each array and has not given up. */
  readonly orders: Map<string, OrderClaim>;
}

/**
 * What the model keeps per tab.
 */
interface Tab {
  /** The person the tab belongs to. */
  readonly person: string;
  /** The places whose shown value the tab's own action put there. */
  readonly own: Set<string>;
  /** The tab's version as last seen. */
  shown: DocumentView;
}

/**
 * The reference model.
 */
export class Model {
  /** The first violation found, or `null`. */
  violation: Violation | null = null;
  /** The people by name. */
  private readonly people = new Map<string, Person>();
  /** The tabs by name. */
  private readonly tabs = new Map<string, Tab>();
  /** What the writers of a value at a place saw there before, by place and value, then by writer. */
  private readonly writes = new Map<string, Map<string, Set<string>>>();
  /** Whose save put the current value at each place of the server; absent for the first content. */
  private readonly serverAuthor = new Map<string, string>();
  /** Per place, the only person who changed it and what they left there; `null` when I7 says nothing about it. */
  private readonly last = new Map<string, { readonly person: string; readonly value: string | undefined } | null>();
  /** The beginnings of the places a conflict was decided at. */
  private readonly decided = new Set<string>();

  /**
   * Starts the model.
   *
   * @param tabs - every tab's name with its person's name
   * @param initial - the first content
   */
  constructor(tabs: readonly { readonly tab: string; readonly person: string }[], initial: DocumentView) {
    for (const { tab, person } of tabs) {
      this.tabs.set(tab, { person, own: new Set(), shown: initial });
      if (!this.people.has(person)) {
        this.people.set(person, { claims: new Map(), orders: new Map() });
      }
    }
  }

  /**
   * Records what a person's edit, undo or redo left at the places it changed.
   *
   * @param name - the person's tab
   * @param before - the person's version before
   * @param after - the person's version after
   * @param offered - whether a backup of the person waits to be restored: restoring it later puts its older values
   *   back, so nothing is expected of these places any more
   */
  worked(name: string, before: DocumentView, after: DocumentView, offered: boolean): void {
    const person = this.tab(name).person;
    for (const place of new Set([...before.flat.keys(), ...after.flat.keys()])) {
      if (before.flat.get(place) !== after.flat.get(place)) {
        const last = this.last.get(place);
        this.last.set(place, !offered && (last === undefined || last?.person === person) ? { person, value: after.flat.get(place) } : null);
      }
    }
  }

  /**
   * Records that a person decided something else than their last edit about some places, which I7 then says nothing
   * about any more.
   *
   * @param name - the person's tab
   * @param prefix - the beginning of the places' names, or `null` for every place of this person
   */
  settled(name: string, prefix: string | null): void {
    const person = this.tab(name).person;
    if (prefix !== null) {
      this.decided.add(prefix);
    }
    for (const [place, last] of this.last) {
      if (prefix === null && last?.person === person) {
        this.last.set(place, null);
      }
    }
  }

  /**
   * Checks, with everyone at rest, that nothing a person took back returned (I7).
   *
   * @param server - the server's content
   */
  ended(server: DocumentView): void {
    for (const [place, last] of this.last) {
      if (last !== null && server.flat.get(place) !== last.value && ![...this.decided].some((prefix) => place.startsWith(prefix) || prefix.startsWith(place))) {
        this.report({ invariant: "I7", client: last.person, place, detail: `the person left ${last.value ?? "<absent>"} there and nobody else changed it, but at rest the server holds ${server.flat.get(place) ?? "<absent>"}` });
      }
    }
  }

  /**
   * Records a violation unless one is recorded already.
   *
   * @param violation - the violation
   */
  report(violation: Violation): void {
    this.violation ??= violation;
  }

  /**
   * Returns a tab's record.
   *
   * @param tab - the tab
   * @returns the record
   */
  private tab(tab: string): Tab {
    return this.tabs.get(tab) as Tab;
  }

  /**
   * Returns the record of a tab's person.
   *
   * @param tab - the tab
   * @returns the person's record
   */
  private personOf(tab: string): Person {
    return this.people.get(this.tab(tab).person) as Person;
  }

  /**
   * Records that a person put a value at a place having seen another there.
   *
   * @param client - the writer
   * @param place - the place
   * @param value - the value written
   * @param saw - the value seen
   */
  private wrote(client: string, place: string, value: string, saw: string): void {
    const key = `${place}\n${value}`;
    let writers = this.writes.get(key);
    if (writers === undefined) {
      writers = new Map();
      this.writes.set(key, writers);
    }
    let seen = writers.get(client);
    if (seen === undefined) {
      seen = new Set();
      writers.set(client, seen);
    }
    seen.add(saw);
  }

  /**
   * Tells whether the value now at a place descends from an earlier one: its writer saw the earlier value, or saw a
   * value that descends from it.
   *
   * @param place - the place
   * @param earlier - the earlier value
   * @param now - the value now
   * @param only - the one writer whose writes count, or `null` for everyone's
   * @returns `true` when a chain of writers who saw what they overwrote leads from `earlier` to `now`
   */
  private descends(place: string, earlier: string, now: string, only: string | null): boolean {
    const visited = new Set<string>([now]);
    const frontier = [now];
    for (let value = frontier.pop(); value !== undefined; value = frontier.pop()) {
      for (const [writer, seen] of this.writes.get(`${place}\n${value}`) ?? []) {
        if (only !== null && writer !== only) {
          continue;
        }
        if (seen.has(earlier)) {
          return true;
        }
        for (const each of seen) {
          if (!visited.has(each)) {
            visited.add(each);
            frontier.push(each);
          }
        }
      }
    }
    return false;
  }

  /**
   * Takes a save the server stored and checks I2.
   *
   * @param by - who saved
   * @param before - the server's content before
   * @param after - the server's content after
   */
  serverSaved(by: string, before: Flat, after: Flat): void {
    for (const place of changed(before, after)) {
      const author = this.serverAuthor.get(place);
      const old = at(before, place);
      const next = at(after, place);
      if (author !== undefined && author !== by && !this.descends(place, old, next, by)) {
        this.report({ invariant: "I2", client: author, place, detail: `${by}'s save wrote ${next} over ${old}, which ${author} had saved and ${by} never saw at an edit or decided at a conflict` });
      }
      this.serverAuthor.set(place, by);
    }
  }

  /**
   * Takes the elements a stored save removed out of everyone's claimed orders: where one of them comes back, someone
   * placed it anew.
   *
   * @param before - the server's content before
   * @param after - the server's content after
   */
  serverRemoved(before: DocumentView, after: DocumentView): void {
    for (const [array, order] of before.orders) {
      const left = new Set(after.orders.get(array) ?? []);
      const gone = order.filter((each) => !left.has(each));
      for (const record of this.people.values()) {
        for (const pair of [...(record.orders.get(array)?.pairs ?? [])]) {
          if (pair.split("\n").some((each) => gone.includes(each))) {
            record.orders.get(array)?.pairs.delete(pair);
          }
        }
      }
    }
  }

  /**
   * Follows what an action of a tab's person did to the orders of the arrays: the pairs it turned round are the
   * person's claim (unless the action takes a move back), pairs of the person it turned back are given up, and it
   * ends the claims of others on those pairs when the person had their order before them.
   *
   * @param name - the tab
   * @param before - the tab's version before
   * @param after - the tab's version after
   * @param claims - whether the action is a move of the person's, as opposed to taking one back
   * @param server - the server's content, when only pairs of elements it holds count: where a new element that
   *   nobody else has seen ends up beside elements another person moved is for the merge to say
   * @param decided - whether the action decides a conflict over `before`, so the person had every order in it
   *   before them
   */
  private reordered(name: string, before: DocumentView, after: DocumentView, claims: boolean, server?: DocumentView, decided = false): void {
    const client = this.tab(name).person;
    const held = new Map([...this.personOf(name).orders].map(([array, claim]) => [array, new Set(claim.pairs)] as const));
    for (const [array, order] of after.orders) {
      // An element the person's own action removed takes their claims on it along, in whichever tab they made them:
      // where it comes back, someone placed it anew.
      const left = new Set(order);
      const gone = new Set((before.orders.get(array) ?? []).filter((each) => !left.has(each)));
      const mine = this.personOf(name).orders.get(array);
      for (const pair of [...(mine?.pairs ?? [])]) {
        if (pair.split("\n").some((each) => gone.has(each))) {
          mine?.pairs.delete(pair);
          held.get(array)?.delete(pair);
        }
      }
      const pairs = turned(before.orders.get(array) ?? [], order);
      if (pairs.length === 0) {
        continue;
      }
      for (const [other, person] of this.people) {
        const claim = person.orders.get(array);
        if (claim !== undefined && (other === client || decided || claim.seenBy.has(client))) {
          for (const pair of [...claim.pairs]) {
            if (stands(pair, order) === false) {
              claim.pairs.delete(pair);
            }
          }
        }
      }
      if (claims) {
        const own = this.personOf(name).orders.get(array);
        const known = server?.orders.get(array);
        // A pair the person turned back to where it was before their own move is no change of theirs any more.
        const fresh = pairs.filter((pair) => {
          const [first, second] = pair.split("\n") as [string, string];
          return held.get(array)?.has(`${second}\n${first}`) !== true && (known === undefined || (known.includes(first) && known.includes(second)));
        });
        const around = new Map(own?.around ?? []);
        for (const pair of fresh) {
          const [first, second] = pair.split("\n") as [string, string];
          around.set(pair, { before: order[order.indexOf(first) - 1], after: order[order.indexOf(second) + 1] });
        }
        this.personOf(name).orders.set(array, { pairs: new Set([...(own?.pairs ?? []), ...fresh]), seenBy: new Set(), around });
      }
    }
  }

  /**
   * Takes an edit and checks I4.
   *
   * @param name - the tab
   * @param applied - whether the store said it took the edit
   * @param given - what the store handed to the edit
   * @param expected - what the edit made of it
   * @param before - the tab's version before
   * @param after - the tab's version after
   * @param other - the saved content before: at an open conflict it holds the other value, which the person sees
   *   beside their own
   * @param server - the server's content
   */
  edited(name: string, applied: boolean, given: DocumentView, expected: DocumentView, before: DocumentView, after: DocumentView, other: DocumentView, server: DocumentView): void {
    const tab = this.tab(name);
    const person = this.personOf(name);
    const client = tab.person;
    if (!applied) {
      const moved = changed(before.flat, after.flat)[0];
      if (moved !== undefined) {
        this.report({ invariant: "I4", client, place: moved, detail: `a refused edit changed the place from ${at(before.flat, moved)} to ${at(after.flat, moved)}` });
      }
      if ([...after.orders].some(([array, order]) => turned(before.orders.get(array) ?? [], order).length > 0)) {
        this.report({ invariant: "I4", client, place: "(order)", detail: "a refused edit changed the order of an array" });
      }
      return;
    }
    for (const place of changed(given.flat, expected.flat)) {
      const value = at(expected.flat, place);
      if (at(after.flat, place) !== value) {
        this.report({ invariant: "I4", client, place, detail: `the store took an edit that writes ${value}, but the person's version shows ${at(after.flat, place)} and nothing told them` });
        continue;
      }
      this.wrote(client, place, value, at(before.flat, place));
      this.wrote(client, place, value, at(other.flat, place));
      person.claims.set(place, { value, alias: after.alias.get(place) ?? before.alias.get(place) ?? null });
      tab.own.add(place);
      if (place.endsWith("/@") && value === ABSENT) {
        // Removing an element is the person's decision about everything in it, also about a value of theirs that
        // waits in an offered backup and is not shown, and about the other value of a conflict open inside it.
        const inside = place.slice(0, -1);
        for (const [covered, seen] of other.flat) {
          if (covered.startsWith(inside)) {
            this.wrote(client, covered, ABSENT, seen);
          }
        }
        for (const claimed of [...person.claims.keys()]) {
          if (claimed.startsWith(inside) && !expected.flat.has(claimed)) {
            person.claims.set(claimed, { value: ABSENT, alias: null });
          }
        }
      }
    }
    for (const [array, order] of expected.orders) {
      if (turned(given.orders.get(array) ?? [], order).some((pair) => stands(pair, after.orders.get(array) ?? []) === false)) {
        this.report({ invariant: "I4", client, place: `${array}/(order)`, detail: "the store took an edit that reorders the array, but the person's version shows another order and nothing told them" });
      }
    }
    this.reordered(name, before, after, true, server);
    this.sideEffects(name, before, after);
  }

  /**
   * Takes an undo or a redo and checks I6.
   *
   * @param name - the tab
   * @param what - `undo` or `redo`
   * @param before - the tab's version before
   * @param after - the tab's version after
   * @param other - the saved content before
   */
  history(name: string, what: "undo" | "redo", before: DocumentView, after: DocumentView, other: DocumentView): void {
    const tab = this.tab(name);
    const person = this.personOf(name);
    for (const place of changed(before.flat, after.flat)) {
      if (!tab.own.has(place)) {
        this.report({ invariant: "I6", client: tab.person, place, detail: `${what} changed the place from ${at(before.flat, place)}, which another person's save had put there, to ${at(after.flat, place)}` });
      }
      this.wrote(tab.person, place, at(after.flat, place), at(before.flat, place));
      this.wrote(tab.person, place, at(after.flat, place), at(other.flat, place));
      person.claims.set(place, { value: at(after.flat, place), alias: after.alias.get(place) ?? null });
      tab.own.add(place);
    }
    // Taking a move back gives the order up; the order that returns is nobody's claim.
    this.reordered(name, before, after, what === "redo");
    tab.shown = after;
  }

  /**
   * Takes a "keep mine": the person saw the other value at every place the decision wrote over.
   *
   * @param name - the tab
   * @param contentBefore - the saved content before
   * @param contentAfter - the saved content after
   * @param prefix - the beginning of the names of the places the conflict covers
   * @param before - the tab's version before
   * @param after - the tab's version after
   */
  keptMine(name: string, contentBefore: DocumentView, contentAfter: DocumentView, prefix: string, before: DocumentView, after: DocumentView): void {
    const tab = this.tab(name);
    const person = this.personOf(name);
    for (const place of changed(contentBefore.flat, contentAfter.flat)) {
      const value = at(contentAfter.flat, place);
      if (covers(place, prefix) && value !== at(before.flat, place)) {
        this.report({ invariant: "I4", client: tab.person, place, detail: `"keep mine" wrote ${value} where the person's version showed ${at(before.flat, place)}` });
      }
      this.wrote(tab.person, place, value, at(contentBefore.flat, place));
      if (covers(place, prefix) || !person.claims.has(place)) {
        person.claims.set(place, { value, alias: contentAfter.alias.get(place) ?? null });
      }
      tab.own.add(place);
    }
    // Keeping one's order at a conflict about it is a move made with the other order before one's eyes.
    this.reordered(name, contentBefore, contentAfter, true, undefined, true);
    this.sideEffects(name, before, after);
  }

  /**
   * Takes a "take theirs": the person gave up their values, and their order, at the places the decision covers.
   *
   * @param name - the tab
   * @param prefix - the beginning of the covered places' names; empty for everything
   * @param before - the tab's version before
   * @param after - the tab's version after
   */
  tookTheirs(name: string, prefix: string, before: DocumentView, after: DocumentView): void {
    const person = this.personOf(name);
    for (const place of changed(before.flat, after.flat)) {
      if (covers(place, prefix)) {
        person.claims.delete(place);
      }
    }
    this.reordered(name, before, after, false);
    this.sideEffects(name, before, after);
  }

  /**
   * Takes a value typed into the field at a conflict's place: the person's held value changed, nothing else.
   *
   * @param name - the tab
   * @param before - the tab's version before
   * @param after - the tab's version after
   * @param contentBefore - the saved content before
   * @param contentAfter - the saved content after
   */
  heldSet(name: string, before: DocumentView, after: DocumentView, contentBefore: DocumentView, contentAfter: DocumentView): void {
    const tab = this.tab(name);
    const person = this.personOf(name);
    const moved = changed(contentBefore.flat, contentAfter.flat)[0];
    if (moved !== undefined) {
      this.report({ invariant: "I4", client: tab.person, place: moved, detail: `typing into the field of a conflict changed the saved content from ${at(contentBefore.flat, moved)} to ${at(contentAfter.flat, moved)} without a decision` });
    }
    for (const place of changed(before.flat, after.flat)) {
      this.wrote(tab.person, place, at(after.flat, place), at(before.flat, place));
      this.wrote(tab.person, place, at(after.flat, place), at(contentBefore.flat, place));
      person.claims.set(place, { value: at(after.flat, place), alias: after.alias.get(place) ?? null });
      tab.own.add(place);
    }
    tab.shown = after;
  }

  /**
   * Takes a revert: the person discarded everything unsaved of theirs.
   *
   * @param name - the tab
   */
  discarded(name: string): void {
    const person = this.personOf(name);
    person.claims.clear();
    person.orders.clear();
    this.tab(name).own.clear();
  }

  /**
   * Takes a discarded backup: the person gave up what it held, also where their other tab still shows it, and nothing
   * else. What that tab holds beyond the backup stays theirs.
   *
   * @param name - the tab
   * @param discarded - what the backup held when it was offered
   * @param kept - where the person's values stay safe all the same: the tab itself, their other backups, the server
   */
  discardedBackup(name: string, discarded: readonly DocumentView[], kept: readonly DocumentView[]): void {
    const person = this.personOf(name);
    for (const [place, claim] of [...person.claims]) {
      if (discarded.some((view) => this.shows(view, place, claim)) && !kept.some((view) => this.shows(view, place, claim))) {
        person.claims.delete(place);
      }
    }
    for (const [array, claim] of person.orders) {
      const holds = (views: readonly DocumentView[], pair: string): boolean => views.some((view) => stands(pair, view.orders.get(array) ?? []) === true);
      for (const pair of [...claim.pairs]) {
        if (holds(discarded, pair) && !holds(kept, pair)) {
          claim.pairs.delete(pair);
        }
      }
    }
  }

  /**
   * Marks the places an action of the person changed beyond what it was meant to as no longer their own.
   *
   * @param name - the tab
   * @param before - the tab's version before
   * @param after - the tab's version after
   */
  private sideEffects(name: string, before: DocumentView, after: DocumentView): void {
    const tab = this.tab(name);
    const person = this.personOf(name);
    for (const place of changed(before.flat, after.flat)) {
      if (person.claims.get(place)?.value !== at(after.flat, place)) {
        tab.own.delete(place);
      }
    }
    tab.shown = after;
  }

  /**
   * Takes a reload: the undo history is gone, so no shown value is the tab's own action any more.
   *
   * @param name - the tab
   * @param shown - the tab's version in the new store
   */
  reloaded(name: string, shown: DocumentView): void {
    const tab = this.tab(name);
    tab.own.clear();
    tab.shown = shown;
  }

  /**
   * Tells whether a content shows a claimed value: at the place, or under the key the place had when it was typed.
   *
   * @param view - the content
   * @param place - the place
   * @param claim - the claim
   * @returns `true` when the value is there
   */
  private shows(view: DocumentView, place: string, claim: Claim): boolean {
    return at(view.flat, place) === claim.value || (claim.alias !== null && at(view.keyed, claim.alias) === claim.value);
  }

  /**
   * Looks at a tab after a step and checks I1.
   *
   * @param name - the tab
   * @param shown - the tab's version
   * @param server - the server's content
   * @param safe - where else a value of the person is safe and in their reach: the saved content of the tab (the
   *   other side of a conflict), their other tabs, their backups, and the server's content while the tab has not read
   *   its newest version
   * @param restored - the backups that were offered before, when one was restored since the last look, which is the
   *   person's own action for the values it brought; otherwise `null`
   */
  observe(name: string, shown: DocumentView, server: DocumentView, safe: readonly DocumentView[], restored: readonly DocumentView[] | null): void {
    const tab = this.tab(name);
    const person = this.personOf(name);
    for (const place of changed(tab.shown.flat, shown.flat)) {
      if (restored !== null && restored.some((backup) => at(backup.flat, place) === at(shown.flat, place))) {
        tab.own.add(place);
      } else {
        tab.own.delete(place);
      }
    }
    tab.shown = shown;
    for (const [place, claim] of [...person.claims]) {
      if (this.shows(shown, place, claim) || safe.some((view) => this.shows(view, place, claim))) {
        continue;
      }
      person.claims.delete(place);
      const now = at(shown.flat, place);
      // A store that is behind the server shows an older value for a while; what counts then is what the server holds.
      if (!this.descends(place, claim.value, now, null) && !this.descends(place, claim.value, at(server.flat, place), null)) {
        this.report({ invariant: "I1", client: tab.person, place, detail: `${tab.person} put ${claim.value} there and never gave it up; the place now shows ${now}, which nobody wrote having seen ${claim.value}, and neither a conflict, a backup nor the server holds it` });
      }
    }
    for (const [array, claim] of person.orders) {
      const order = shown.orders.get(array) ?? [];
      const saved = safe[0]?.orders.get(array) ?? order;
      for (const pair of [...claim.pairs]) {
        // A pair with an element that left the person's sight or the saved content says nothing any more: wherever
        // the element comes back, someone placed it anew.
        const here = stands(pair, order);
        if (here === null || stands(pair, saved) === null) {
          claim.pairs.delete(pair);
          continue;
        }
        if (claimKept(pair, claim.around?.get(pair), order) || safe.some((view) => stands(pair, view.orders.get(array) ?? []) === true)) {
          continue;
        }
        claim.pairs.delete(pair);
        if (restored === null) {
          const [first, second] = pair.split("\n") as [string, string];
          this.report({
            invariant: "I1",
            client: tab.person,
            place: `${array}/(order)`,
            detail: `${tab.person} moved ${first} before ${second} and never took it back; the array now stands as ${order.join(", ")}, nobody who had that order before them turned the two round, and neither a conflict, a backup nor the server holds it`,
          });
        }
      }
    }
    // Whoever has another person's pairs before them in that order, in their version or as the other side of a
    // conflict, saw it.
    for (const [other, record] of this.people) {
      if (other === tab.person) {
        continue;
      }
      for (const [array, claim] of record.orders) {
        const views = [shown, ...safe.slice(0, 1)].map((view) => view.orders.get(array) ?? []);
        if (claim.pairs.size > 0 && views.some((order) => [...claim.pairs].every((pair) => stands(pair, order) !== false) && [...claim.pairs].some((pair) => stands(pair, order) === true))) {
          claim.seenBy.add(tab.person);
        }
      }
    }
  }
}
