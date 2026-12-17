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
 * Property tests of the undo history over random documents, random edits of one person and random changes of
 * another that arrive in between: an undo or a redo changes only what its own change changed, never removes or
 * brings back another person's value, and undo and redo take each other back exactly.
 *
 * @remarks
 * Every property runs over fixed seeds; a failure names the seeds and the smallest case found. Each kind of failure
 * the properties found also has a test of its own with that smallest case, under "found by the properties".
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { attempt, check, report, seedList, type Failure, type Property } from "../../testing/property/check.ts";
import { seedShare } from "../../testing/seeds.ts";
import {
  canon,
  clone,
  countToken,
  deepFreeze,
  genDocument,
  genFocusedTriple,
  hasRepeatedKey,
  mutate,
  mutateTimes,
  nonJson,
  showTriple,
  shrinkTriple,
  testMatchArray,
  tokenPlaces,
  tokensOf,
  type Triple,
} from "../../testing/property/json.ts";
import { Rng } from "../chaos/rng.ts";
import { shrink } from "../chaos/shrink.ts";
import { merge } from "./merge.ts";
import { UndoHistory } from "./undo.ts";

/** The seeds of the properties of one change: seeds 1 to 4000 in the long run, the first 1000 of them in the gate. */
const SEEDS = seedShare(seedList(4000), 1000);

/** The seeds of the properties of whole sessions: seeds 1 to 600 in the long run, the first 150 of them in the gate. */
const SESSION_SEEDS = seedShare(seedList(600), 150);

/** How many steps a session has. */
const SESSION_STEPS = 14;

/**
 * Builds a failure.
 *
 * @param label - what broke
 * @param detail - the details
 * @returns the failure
 */
function fail(label: string, detail: string): Failure {
  return { label, detail };
}

/**
 * Checks what an undo or a redo did to the values of a content: every value that left is one the step's change had
 * added, every value that came is one the change had removed, and none that came is one another person removed.
 *
 * @remarks
 * A value that occurs more than once says nothing by being there or not, and is passed over. A value the change
 * itself moved to another place is passed over as well, unless `checkMoved` is set: going back at one of its two
 * places and not at the other is right for an array matched by position, and is the defect to find for an element
 * whose key the change changed. So even with `checkMoved`, a value the change moved from or to a place named by a
 * position is passed over.
 *
 * @param name - `undo` or `redo`
 * @param from - the side of the change the step leaves
 * @param to - the side of the change the step goes to
 * @param current - the content before the step
 * @param result - the content after the step
 * @param removedByOthers - the values another person's changes took out of the content
 * @param checkMoved - whether values the change moved are checked too
 * @returns the failure, or `null`
 */
function bounded(name: string, from: unknown, to: unknown, current: unknown, result: unknown, removedByOthers: ReadonlySet<string>, checkMoved: boolean): Failure | null {
  const broken = nonJson(result);
  if (broken !== null) {
    return fail(`the content after ${name} is not JSON`, `at ${JSON.stringify(broken)}: ${JSON.stringify(result)}`);
  }
  const leaving = tokensOf(from);
  const coming = tokensOf(to);
  const before = tokensOf(current);
  const after = tokensOf(result);
  const fromPlaces = tokenPlaces(from);
  const toPlaces = tokenPlaces(to);
  const byPosition = (place: string | undefined): boolean => place !== undefined && /\/[0-9]+(\/|$)/.test(place);
  const passedOver = (value: string): boolean =>
    [from, to, current, result].some((content) => countToken(content, value) > 1) ||
    (leaving.has(value) && coming.has(value) && fromPlaces.get(value) !== toPlaces.get(value) && (!checkMoved || byPosition(fromPlaces.get(value)) || byPosition(toPlaces.get(value))));
  const shown = `${name} of ${JSON.stringify(from)} -> ${JSON.stringify(to)} on ${JSON.stringify(current)} gives ${JSON.stringify(result)}`;
  for (const value of before) {
    if (!after.has(value) && !(leaving.has(value) && !coming.has(value)) && !passedOver(value)) {
      return fail(`${name} removes a value its change did not add${value.startsWith("t") ? ", another person's" : ""}`, `${value}: ${shown}`);
    }
  }
  for (const value of after) {
    if (before.has(value) || passedOver(value)) {
      continue;
    }
    if (removedByOthers.has(value)) {
      return fail(`${name} brings back a value another person removed or replaced`, `${value}: ${shown}`);
    }
    if (!(coming.has(value) && !leaving.has(value))) {
      return fail(`${name} brings in a value its change did not remove`, `${value}: ${shown}`);
    }
  }
  return null;
}

/**
 * One change and what happened since: the base is the content before my change, mine the content after it, theirs
 * the current content. Undo goes back without touching what others changed, redo takes the undo back exactly, and
 * undo takes the redo back exactly. Without changes of others, undo gives the content before the change. An undo that
 * changes nothing leaves nothing to redo.
 *
 * @param change - the case
 * @returns the failure, or `null`
 */
const oneChange: Property<Triple> = ({ base, mine, theirs }) => {
  const history = new UndoHistory(800, testMatchArray);
  history.record(base, mine, null, null, 0);
  const alone = new UndoHistory(800, testMatchArray);
  alone.record(base, mine, null, null, 0);
  const plain = alone.undo(mine);
  if (plain === null || canon(plain.content) !== canon(base) || plain.skipped.length > 0) {
    return fail("undo right after a change does not give the content before it", JSON.stringify(plain));
  }
  const again = alone.redo(plain.content);
  if (canon(base) === canon(mine)) {
    // A change that changed nothing is undone without a change, which leaves nothing to redo.
    if (again !== null) {
      return fail("an undo that changed nothing leaves something to redo", JSON.stringify(again));
    }
  } else if (again === null || canon(again.content) !== canon(mine) || again.skipped.length > 0) {
    return fail("redo right after an undo does not give the content after the change", JSON.stringify(again));
  }
  const undone = history.undo(theirs);
  if (undone === null) {
    return fail("undo does nothing though a change is recorded", "");
  }
  const kept = tokensOf(theirs);
  const removedByOthers = new Set([...tokensOf(mine)].filter((value) => !kept.has(value)));
  const undoFailure = bounded("undo", mine, base, theirs, undone.content, removedByOthers, false);
  if (undoFailure !== null) {
    return undoFailure;
  }
  if (canon(undone.content) === canon(theirs)) {
    // Others changed everything the step touched: nothing was undone, and there is nothing to redo.
    const nothing = history.redo(undone.content);
    return nothing === null ? null : fail("an undo that changed nothing leaves something to redo", JSON.stringify(nothing));
  }
  const redone = history.redo(undone.content);
  if (redone === null || canon(redone.content) !== canon(theirs)) {
    return fail("redo after an undo does not give the content before the undo", `undo gave ${JSON.stringify(undone.content)}, redo gave ${JSON.stringify(redone?.content)}`);
  }
  const back = history.undo(redone.content);
  if (back === null || canon(back.content) !== canon(undone.content)) {
    return fail("undo after a redo does not give the content before the redo", `first undo gave ${JSON.stringify(undone.content)}, the second ${JSON.stringify(back?.content)}`);
  }
  return null;
};

/**
 * Generates a change of mine and a current content: the base, my edit of it, and my version after one to three
 * edits of others (or none), which often is a copy without shared identity. No edit changes the key of an element:
 * a key is what an element is, and a change that gives an element another key is a removal and an addition.
 *
 * @param rng - the random choices
 * @returns the triple, frozen
 */
function genChange(rng: Rng): Triple {
  const keepKeys = true;
  if (rng.chance(0.2)) {
    const focused = genFocusedTriple(rng, keepKeys);
    // The current content must derive from my version: take the other side's edits as edits of mine.
    const current = merge(focused.base, focused.mine, focused.theirs, { prefer: "theirs", removalWins: false, matchArray: testMatchArray }).value;
    return { base: focused.base, mine: focused.mine, theirs: deepFreeze(clone(current)) };
  }
  const counter = { value: 0 };
  const base = genDocument(rng, { counter, prefix: "b" });
  const mine = mutateTimes(rng, base, { counter, prefix: "m", keepKeys }, 1 + rng.int(2));
  let current = mutateTimes(rng, mine, { counter, prefix: "t", keepKeys }, rng.int(4));
  if (rng.chance(0.6)) {
    current = clone(current);
  }
  return { base: deepFreeze(base), mine: deepFreeze(mine), theirs: deepFreeze(current) };
}

/**
 * A step of a session.
 *
 * @remarks
 * - `own`: an edit of mine, recorded in the history.
 * - `foreign`: another person saves an edit; it is merged into my content as a store merges a read. With `saved`, my
 *   content was saved first, so the other person edits what I have.
 * - `undo`, `redo`: a step in the history.
 */
interface Step {
  /** What happens. */
  readonly kind: "own" | "foreign" | "undo" | "redo";
  /** The step's number, which seeds its edit and numbers its values, so a step replays the same without the others. */
  readonly id: number;
  /** For `foreign`: whether my content was saved before the other person's edit. */
  readonly saved: boolean;
}

/**
 * Generates the steps of a session.
 *
 * @param rng - the random choices
 * @returns the steps
 */
function genSteps(rng: Rng): Step[] {
  return Array.from({ length: SESSION_STEPS }, (_unused, index) => {
    const roll = rng.next();
    const kind = roll < 0.35 ? "own" : roll < 0.6 ? "foreign" : roll < 0.85 ? "undo" : "redo";
    return { kind, id: index + 1, saved: rng.chance(0.6) };
  });
}

/**
 * Replays a session and checks every undo and redo.
 *
 * @param seed - the seed of the document
 * @param steps - the steps
 * @returns the first failure, with the contents after every step in its details, or `null`
 */
function replay(seed: number, steps: readonly Step[]): Failure | null {
  const history = new UndoHistory(800, testMatchArray);
  // The history's stacks, kept alongside to know which change a step is about.
  const undoable: { before: unknown; after: unknown }[] = [];
  const redoable: { before: unknown; after: unknown }[] = [];
  const removedByOthers = new Set<string>();
  let content = deepFreeze(genDocument(new Rng(seed), { counter: { value: 0 }, prefix: "b" }));
  let server = content;
  let previous: { readonly kind: string; readonly content: unknown } | null = null;
  const trace: string[] = [`start ${JSON.stringify(content)}`];
  for (const step of steps) {
    const rng = new Rng(seed * 1009 + step.id);
    const writer = { counter: { value: step.id * 100 }, prefix: step.kind === "foreign" ? "t" : "m", keepKeys: true };
    const before = content;
    if (step.kind === "own") {
      const next = deepFreeze(mutate(rng, content, writer));
      if (canon(next) !== canon(content)) {
        history.record(content, next, null, null, step.id);
        undoable.push({ before: content, after: next });
        redoable.length = 0;
        content = next;
      }
    } else if (step.kind === "foreign") {
      if (step.saved) {
        server = content;
      }
      const theirs = deepFreeze(clone(mutateTimes(rng, server, writer, 1 + rng.int(2))));
      const merged = merge(server, content, theirs, { prefer: "theirs", removalWins: false, matchArray: testMatchArray }).value;
      const kept = tokensOf(merged);
      tokensOf(content).forEach((value) => {
        if (!kept.has(value)) {
          removedByOthers.add(value);
        }
      });
      server = theirs;
      content = deepFreeze(merged);
    } else {
      const undoing = step.kind === "undo";
      const entry = undoing ? undoable.pop() : redoable.pop();
      const outcome = undoing ? history.undo(content) : history.redo(content);
      if ((entry === undefined) !== (outcome === null)) {
        return fail(`${step.kind} acts though nothing is recorded, or does nothing though something is`, trace.join("\n    "));
      }
      if (entry !== undefined && outcome !== null) {
        // A step that changed nothing leaves nothing to take back.
        if (canon(outcome.content) !== canon(content)) {
          (undoing ? redoable : undoable).push(undoing ? { before: outcome.content, after: content } : { before: content, after: outcome.content });
        }
        const failure = undoing
          ? bounded("undo", entry.after, entry.before, content, outcome.content, removedByOthers, false)
          : bounded("redo", entry.before, entry.after, content, outcome.content, removedByOthers, false);
        if (failure !== null) {
          return fail(failure.label, `${failure.detail}\n    ${trace.join("\n    ")}`);
        }
        if (previous !== null && previous.kind === (undoing ? "redo" : "undo") && canon(outcome.content) !== canon(previous.content)) {
          return fail(`${step.kind} right after ${previous.kind} does not give the content before the ${previous.kind}`, `${JSON.stringify(previous.content)} against ${JSON.stringify(outcome.content)}\n    ${trace.join("\n    ")}`);
        }
        content = deepFreeze(outcome.content);
      }
      // A step that changed nothing is nothing the next one could take back.
      previous = entry === undefined || outcome === null || canon(outcome.content) === canon(before) ? null : { kind: step.kind, content: before };
    }
    if (step.kind === "own" || step.kind === "foreign") {
      previous = null;
    }
    trace.push(`${step.kind}${step.kind === "foreign" && step.saved ? " after my save" : ""} ${JSON.stringify(content)}`);
  }
  return null;
}

describe("undo, over random documents and edits", () => {
  test("an undo changes only what its change changed, and undo and redo take each other back", () => {
    // Repeated keys are a class of their own: their failures are told apart, so they hide no other.
    const labeled: Property<Triple> = (change) => {
      const failure = attempt(oneChange, change);
      const repeated = hasRepeatedKey(change.base) || hasRepeatedKey(change.mine) || hasRepeatedKey(change.theirs);
      return failure === null ? null : { label: `${failure.label}${repeated ? " [a key repeats]" : ""}`, detail: failure.detail };
    };
    const findings = check({ seeds: SEEDS, generate: genChange, property: labeled, shrink: shrinkTriple });
    assert.ok(findings.length === 0, `\n${report(findings, SEEDS.length, showTriple)}`);
  });

  test("in sessions of edits, others' saves, undo and redo, no step removes or brings back another person's value", async () => {
    const found = new Map<string, { seeds: number[]; steps: readonly Step[] }>();
    for (const seed of SESSION_SEEDS) {
      const steps = genSteps(new Rng(seed));
      const failure = replay(seed, steps);
      if (failure !== null) {
        const known = found.get(failure.label);
        if (known === undefined) {
          found.set(failure.label, { seeds: [seed], steps });
        } else {
          known.seeds.push(seed);
        }
      }
    }
    const messages: string[] = [];
    for (const [label, { seeds, steps }] of found) {
      const seed = seeds[0] as number;
      const minimal = await shrink(steps, (candidate) => Promise.resolve(replay(seed, candidate)?.label === label));
      messages.push(
        `${label}\n  ${String(seeds.length)} of ${String(SESSION_SEEDS.length)} seeds fail (seed ${seeds.slice(0, 8).join(", ")}); smallest steps of seed ${String(seed)}: ${JSON.stringify(minimal)}\n    ${replay(seed, minimal)?.detail ?? ""}`,
      );
    }
    assert.ok(messages.length === 0, `\n${messages.join("\n\n")}`);
  });
});

describe("undo, found by the properties", () => {
  test("a key is what an element is: undo of a change that gave an element another key takes back a removal and an addition", () => {
    const before = { ids: [{ id: "speed", v: "fast" }, { id: "x" }] };
    const after = { ids: [{ id: "velocity", v: "fast" }, { id: "x" }] };
    const history = new UndoHistory(800);
    history.record(before, after, null, null, 0);
    const current = { ids: [{ id: "x", w: "theirs" }, { id: "velocity", v: "fast", note: "theirs" }] };
    const undone = history.undo(current);
    // The element I removed comes back; the one I added stays, since another person changed it, and the step says so.
    assert.deepEqual(undone, {
      content: { ids: [{ id: "speed", v: "fast" }, { id: "x", w: "theirs" }, { id: "velocity", v: "fast", note: "theirs" }] },
      skipped: [["ids", { id: "velocity" }]],
      merged: true,
    });
    assert.deepEqual(history.redo(undone?.content)?.content, current);
  });

  test("undo of a change that gave an element another key and edited it brings the old element back whole", () => {
    const before = { ids: [{ id: 3, v: "old", n: 1 }] };
    const after = { ids: [{ id: 4, v: "new", n: 1 }] };
    const history = new UndoHistory(800);
    history.record(before, after, null, null, 0);
    // Another person removed the new element: the old one, which I removed, comes back.
    assert.deepEqual(history.undo({ ids: [] }), { content: before, skipped: [], merged: false });
    history.record(before, after, null, null, 1);
    // Another person changed a field of the new element: it stays as they left it, beside the old one.
    assert.deepEqual(history.undo({ ids: [{ id: 4, v: "new", n: 2 }] }), {
      content: { ids: [{ id: 3, v: "old", n: 1 }, { id: 4, v: "new", n: 2 }] },
      skipped: [["ids", { id: 4 }]],
      merged: true,
    });
  });

  test("undo of a removal and an addition of two unrelated elements stays two steps of its own", () => {
    const before = { ids: [{ id: 1, v: "a" }] };
    const after = { ids: [{ id: 2, w: "b" }] };
    const history = new UndoHistory(800);
    history.record(before, after, null, null, 0);
    // Another person removed my new element; the one I removed still comes back, since nobody else removed it.
    assert.deepEqual(history.undo({ ids: [] })?.content, before);
  });

  test("undo never adds a second copy to an array that can renumber, when the element is back under its key", () => {
    const tile = (x: number): unknown => ({ tiles: [{ id: 2, shapes: [{ k: 1, x }] }] });
    const matchArray = (path: readonly unknown[]): { key: string; renumber: (element: unknown) => unknown } | undefined =>
      path.at(-1) === "shapes" ? { key: "k", renumber: (element) => ({ ...(element as object), k: 99 }) } : undefined;
    const history = new UndoHistory(800, matchArray);
    // I removed the tile; then took the other person's version of it, in which the shape had moved.
    history.record(tile(0), { tiles: [] }, null, null, 0);
    const outcome = history.undo(tile(1031));
    assert.deepEqual(outcome?.content, tile(1031));
    assert.deepEqual(outcome?.skipped, [["tiles", { id: 2 }]]);
  });

  test("undo of a change that gave an element another key brings back the element I removed, though another person removed the new one (seed 315)", () => {
    const before = { ids: [{ id: "speed", v: "fast" }] };
    const after = { ids: [{ id: "velocity", v: "fast" }] };
    const history = new UndoHistory(800);
    history.record(before, after, null, null, 0);
    // They removed "velocity", which I added; "speed" is the element I removed, and my undo takes that back.
    assert.deepEqual(history.undo({ ids: [] })?.content, before);
  });

  test("undo of a change that gave an element another key leaves the old key to another person who took it, and redo brings mine back (seed 95)", () => {
    const before = { ids: [{ id: 2, v: "mine" }] };
    const after = { ids: [{ id: 3, v: "mine" }] };
    const history = new UndoHistory(800);
    history.record(before, after, null, null, 0);
    const outcome = history.undo({ ids: [{ id: 3, v: "mine" }, { id: 2 }] });
    // The other person's element under the old key stays, and the step says it was skipped there.
    assert.deepEqual(outcome, { content: { ids: [{ id: 2 }] }, skipped: [["ids", { id: 2 }]], merged: true });
    // My value is not gone: it waits on the redo stack.
    assert.deepEqual(history.redo(outcome?.content)?.content, { ids: [{ id: 3, v: "mine" }, { id: 2 }] });
  });

  test("redo of a change that gave an element another key adds my element again and keeps what another person put under the old key (seed 105)", () => {
    const before = { ids: [{ id: 1, v: "old" }] };
    const after = { ids: [{ id: 6, v: "old" }] };
    const history = new UndoHistory(800);
    history.record(before, after, null, null, 0);
    const undone = history.undo(after);
    assert.deepEqual(undone?.content, before);
    const outcome = history.redo({ ids: [{ id: 1, v: "theirs" }] });
    assert.deepEqual(outcome, { content: { ids: [{ id: 6, v: "old" }, { id: 1, v: "theirs" }] }, skipped: [["ids", { id: 1 }]], merged: true });
  });

  test("an undo that changes nothing leaves nothing to redo, and a redo that changes nothing nothing to undo", () => {
    const history = new UndoHistory(800);
    history.record({ v: "a" }, { v: "b" }, null, null, 0);
    // Another person replaced my value since: the undo is skipped there and changes nothing.
    const undone = history.undo({ v: "theirs" });
    assert.deepEqual(undone, { content: { v: "theirs" }, skipped: [["v"]], merged: false });
    assert.equal(history.redo({ v: "theirs" }), null);
    history.record({ v: "a" }, { v: "b" }, null, null, 1);
    assert.deepEqual(history.undo({ v: "b" })?.content, { v: "a" });
    const redone = history.redo({ v: "theirs" });
    assert.deepEqual(redone, { content: { v: "theirs" }, skipped: [["v"]], merged: false });
    assert.equal(history.undo({ v: "theirs" }), null);
  });
});
