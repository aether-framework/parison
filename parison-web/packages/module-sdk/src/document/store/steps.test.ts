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
 * Tests of steps the content of a document does not hold, recorded through the handle: they stand in one order with the
 * edits, are left alone where someone else changed what they touched, and never disturb a save that is on its way.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentHandle } from "../../contracts/document.ts";
import type { DocumentStore } from "../../contracts/host.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { seedRange, seedsTitle } from "../../testing/seeds.ts";
import { Rng } from "../chaos/rng.ts";
import { DOCUMENT_STRINGS } from "./strings.ts";
import type { UndoStep } from "./undo.ts";

/** The test document: values by name. */
type Values = Readonly<Record<string, string>>;

/** The names in the test document. */
const NAMES = ["title", "mood", "place"] as const;

/** The slots of the texts that live outside the document. */
const SLOTS = ["line.a", "line.b"] as const;

/** The seeds of the sessions. */
const SEEDS = seedRange(1, 1000, 100);

/** How many things happen in a session before everything is undone. */
const SESSION = 40;

/**
 * An open document and texts outside of it.
 */
interface Desk {
  /** The host. */
  readonly host: FakeHost;
  /** The document's store. */
  readonly store: DocumentStore;
  /** The texts by slot. */
  readonly texts: Map<string, string>;
  /** Returns the current handle. */
  handle(): DocumentHandle<Values>;
  /** Returns the content the server holds. */
  saved(): unknown;
  /** Sets a value of the document. */
  set(name: string, value: string, options?: { readonly label?: string; readonly coalesce?: string }): void;
  /** Writes a text and records it. */
  write(slot: string, text: string, label?: string | null): void;
}

/**
 * Opens a document with empty texts beside it.
 *
 * @returns the desk
 */
function desk(): Desk {
  const host = createFakeHost();
  const content: Values = Object.fromEntries(NAMES.map((name) => [name, `first ${name}`]));
  const read = host.server.add({ id: "d1", module: "acme.notes", type: "values", name: "Values", content });
  const store = createDocumentStoreRegistry(fakeHostBridge(host)).open("project-1", read, documentType<Values>("acme.notes", "values") as never);
  const handle = (): DocumentHandle<Values> => store.getSnapshot().handle as DocumentHandle<Values>;
  const texts = new Map<string, string>(SLOTS.map((slot) => [slot, ""]));
  const replace = (slot: string, from: string, to: string): boolean => {
    if (texts.get(slot) !== from) {
      return false;
    }
    texts.set(slot, to);
    return true;
  };
  return {
    host,
    store,
    texts,
    handle,
    saved: () => host.server.get("d1")?.content,
    set: (name, value, options) => void handle().change((values) => ({ ...values, [name]: value }), options),
    write: (slot, text, label = `Write ${text}`) => {
      const before = texts.get(slot) ?? "";
      texts.set(slot, text);
      handle().history.record({ label, undo: () => replace(slot, text, before), redo: () => replace(slot, before, text) });
    },
  };
}

/**
 * Undoes or redoes one step.
 *
 * @param at - the desk
 * @param direction - which of the two
 * @returns whether something was done
 */
function move(at: Desk, direction: "undo" | "redo"): boolean {
  return (at.handle().history[direction]() as unknown) !== false;
}

describe("steps beside the content", () => {
  test("undo and redo run steps and edits in one order, and name them", () => {
    const at = desk();
    at.set("title", "One", { label: "Title" });
    at.write("line.a", "hello");
    at.set("mood", "calm", { label: "Mood" });
    assert.equal(move(at, "undo"), true);
    assert.equal(at.handle().history.undoLabel, "Write hello");
    assert.equal(move(at, "undo"), true, "a done step counts as undone though the content stays");
    assert.equal(at.texts.get("line.a"), "");
    assert.equal(at.handle().content.title, "One");
    assert.equal(at.handle().history.undoLabel, "Title");
    assert.equal(at.handle().history.redoLabel, "Write hello");
    assert.equal(move(at, "redo"), true);
    assert.equal(at.texts.get("line.a"), "hello");
    assert.equal(at.handle().history.redoLabel, "Mood");
    assert.deepEqual(at.host.toasts, []);
  });

  test("recording tells the views, changes nothing to save, and drops what could be redone", () => {
    const at = desk();
    at.set("title", "One");
    move(at, "undo");
    let told = 0;
    at.store.subscribe(() => told++);
    at.write("line.a", "hello");
    assert.equal(told, 1);
    assert.equal(at.handle().history.canUndo, true);
    assert.equal(at.handle().history.canRedo, false);
    assert.equal(at.handle().dirty, false);
    move(at, "undo");
    assert.equal(told, 2);
    assert.equal(at.handle().dirty, false);
  });

  test("a step someone changed since is left alone and given up, and a toast names it", () => {
    const at = desk();
    at.set("title", "One");
    at.write("line.a", "mine");
    at.texts.set("line.a", "Ada's");
    assert.equal(move(at, "undo"), false, "the shell must not say that it was undone");
    assert.equal(at.texts.get("line.a"), "Ada's");
    assert.deepEqual(at.host.toasts, [{ kind: "info", message: "Couldn’t undo “Write mine”: someone changed it since." }]);
    assert.equal(at.handle().history.canRedo, false);
    assert.equal(move(at, "undo"), true, "the edit before it is next");
    assert.equal(at.handle().content.title, "first title");
  });

  test("a redo someone was faster than is left alone too, and a step without a label is told without one", () => {
    const at = desk();
    at.write("line.a", "mine");
    at.write("line.b", "nameless", null);
    move(at, "undo");
    move(at, "undo");
    at.texts.set("line.a", "Ada's");
    assert.equal(move(at, "redo"), false);
    at.texts.set("line.b", "Ada's");
    assert.equal(move(at, "redo"), false);
    assert.deepEqual(at.host.toasts.map((toast) => toast.message), ["Couldn’t redo “Write mine”: someone changed it since.", "Couldn’t redo the last step: someone changed it since."]);
    at.write("line.b", "again", null);
    at.texts.set("line.b", "Ada's again");
    assert.equal(move(at, "undo"), false);
    assert.equal(at.host.toasts.at(-1)?.message, "Couldn’t undo the last step: someone changed it since.");
    assert.equal(at.handle().history.canUndo, false);
  });

  test("every language has the texts for a step that was left alone", () => {
    for (const [language, texts] of Object.entries(DOCUMENT_STRINGS)) {
      for (const key of ["undoLeftAlone", "redoLeftAlone"]) {
        assert.match(String((texts as Readonly<Record<string, unknown>>)[key]), /\{\{step\}\}/, `${language}: ${key}`);
        assert.ok((texts as Readonly<Record<string, unknown>>)[`${key}Unnamed`], `${language}: ${key}Unnamed`);
      }
    }
  });

  test("a step that throws, or records a step itself, stays to undo later", () => {
    const at = desk();
    let broken = true;
    const step: UndoStep = {
      label: "Fragile",
      undo: () => {
        if (broken) {
          at.write("line.a", "recorded by an undo");
        }
        return true;
      },
      redo: () => true,
    };
    at.handle().history.record(step);
    assert.throws(() => move(at, "undo"), /recorded another step/);
    assert.equal(at.handle().history.undoLabel, "Fragile");
    assert.equal(at.handle().history.canRedo, false);
    broken = false;
    assert.equal(move(at, "undo"), true);
    assert.equal(at.handle().history.redoLabel, "Fragile");
  });

  test("a step waits while the document cannot be edited", () => {
    const at = desk();
    at.write("line.a", "hello");
    at.host.setRole("VIEWER");
    assert.equal(move(at, "undo"), false);
    assert.equal(at.texts.get("line.a"), "hello");
    at.host.setRole("EDITOR");
    assert.equal(move(at, "undo"), true);
    assert.equal(at.texts.get("line.a"), "");
  });

  test("a step recorded while a save is on its way keeps its place, and the save loses nothing", async () => {
    const at = desk();
    const release = at.host.server.hold("save");
    at.set("title", "Sent");
    await at.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(at.handle().saveState.status, "saving");
    at.write("line.a", "meanwhile");
    at.set("mood", "typed after the step");
    assert.equal(move(at, "undo"), true);
    assert.equal(move(at, "undo"), true);
    assert.equal(at.texts.get("line.a"), "");
    assert.equal(at.handle().content.title, "Sent");
    assert.equal(move(at, "redo"), true);
    release();
    await at.handle().flush();
    assert.deepEqual(at.handle().saveState, { status: "saved" });
    assert.equal((at.saved() as Values)["title"], "Sent");
    assert.equal(at.texts.get("line.a"), "meanwhile");
    assert.equal(at.handle().history.redoLabel, null);
    assert.equal(at.handle().history.canRedo, true, "the answer of the save leaves the history as it is");
    assert.equal(move(at, "undo"), true);
    assert.equal(move(at, "undo"), true);
    await at.handle().flush();
    assert.equal((at.saved() as Values)["title"], "first title");
    assert.equal(at.texts.get("line.a"), "");
  });
});

/**
 * What the model remembers of one step: a place in the document or a text, and its value on both sides.
 */
interface Remembered {
  /** Whether it is a text. */
  readonly text: boolean;
  /** The name of the value, or the slot. */
  readonly place: string;
  /** The value before. */
  readonly before: string;
  /** The value after. */
  readonly after: string;
}

/**
 * Plays one session of edits, texts, undo and redo beside a person who changes both, with saves that are held back,
 * and compares every state with a model of one plain history.
 *
 * @param seed - the seed
 * @returns how many steps were undone or redone, and how many of them were left alone
 */
async function session(seed: number): Promise<{ readonly moved: number; readonly left: number; readonly whileSaving: number }> {
  const rng = new Rng(seed);
  const at = desk();
  const model = { values: { ...at.handle().content } as Record<string, string>, texts: new Map(at.texts), undo: [] as Remembered[], redo: [] as Remembered[], told: 0 };
  const count = { moved: 0, left: 0, whileSaving: 0 };
  let release: (() => void) | null = null;
  let number = 0;

  const remember = (text: boolean, place: string, after: string): void => {
    const before = (text ? model.texts.get(place) : model.values[place]) ?? "";
    model.undo.push({ text, place, before, after });
    model.redo.length = 0;
    put(text, place, after);
  };
  const put = (text: boolean, place: string, value: string): void => {
    if (text) {
      model.texts.set(place, value);
    } else {
      model.values[place] = value;
    }
  };
  const write = (): void => {
    const slot = rng.pick(SLOTS);
    const text = `text ${String(number++)}`;
    count.whileSaving += at.handle().saveState.status === "saving" ? 1 : 0;
    at.write(slot, text);
    remember(true, slot, text);
  };
  const step = (direction: "undo" | "redo"): void => {
    const [from, to] = direction === "undo" ? [model.undo, model.redo] : [model.redo, model.undo];
    const entry = from.pop();
    const done = move(at, direction);
    if (entry === undefined) {
      assert.equal(done, false);
      return;
    }
    const [left, right] = direction === "undo" ? [entry.after, entry.before] : [entry.before, entry.after];
    const fits = (entry.text ? model.texts.get(entry.place) : model.values[entry.place]) === left;
    assert.equal(done, fits, `${direction} of ${JSON.stringify(entry)}`);
    count.moved++;
    if (fits) {
      put(entry.text, entry.place, right);
      to.push(entry);
    } else {
      count.left++;
      model.told++;
    }
  };
  const compare = (what: string): void => {
    assert.deepEqual(at.handle().content, model.values, what);
    assert.deepEqual(at.texts, model.texts, what);
    assert.equal(at.handle().history.canUndo, model.undo.length > 0, what);
    assert.equal(at.handle().history.canRedo, model.redo.length > 0, what);
    assert.equal(at.host.toasts.length, model.told, what);
  };
  const actions: Readonly<Record<string, () => void | Promise<void>>> = {
    edit: () => {
      const name = rng.pick(NAMES);
      const value = `value ${String(number++)}`;
      at.set(name, value);
      remember(false, name, value);
    },
    write,
    // Typing joins into one entry, unless a step stands in between.
    typing: () => {
      const name = rng.pick(NAMES);
      const coalesce = `typing ${String(number++)}`;
      const apart = rng.chance(0.5);
      at.set(name, `${coalesce}, begun`, { coalesce });
      if (apart) {
        remember(false, name, `${coalesce}, begun`);
        write();
      }
      at.set(name, `${coalesce}, done`, { coalesce });
      remember(false, name, `${coalesce}, done`);
    },
    undo: () => step("undo"),
    redo: () => step("redo"),
    wait: () => at.host.clock.advance(rng.pick([100, DOCUMENT_TIMING.quietMs, DOCUMENT_TIMING.maxDelayMs])),
    hold: () => {
      release ??= at.host.server.hold("save");
    },
    release: async () => {
      release?.();
      release = null;
      await at.host.clock.advance(0);
    },
    otherText: () => {
      const slot = rng.pick(SLOTS);
      const text = `other ${String(number++)}`;
      at.texts.set(slot, text);
      model.texts.set(slot, text);
    },
    // Only on a saved document and long after the save: two people in one place at once is a conflict, not an undo.
    otherEdit: async () => {
      release?.();
      release = null;
      await at.handle().flush();
      await at.host.clock.advance(DOCUMENT_TIMING.maxDelayMs + DOCUMENT_TIMING.quietMs + 1_000);
      const name = rng.pick(NAMES);
      const value = `other ${String(number++)}`;
      at.host.server.edit("d1", (content) => ({ ...(content as Values), [name]: value }));
      await at.store.refresh();
      model.values[name] = value;
    },
  };
  for (let index = 0; index < SESSION; index++) {
    const name = rng.weighted([[5, "edit"], [5, "write"], [2, "typing"], [6, "undo"], [4, "redo"], [3, "wait"], [2, "hold"], [2, "release"], [1, "otherText"], [1, "otherEdit"]] as const);
    await actions[name]?.();
    compare(`seed ${String(seed)}, step ${String(index + 1)}: ${name}`);
  }
  for (const direction of ["undo", "redo"] as const) {
    while (model[direction].length > 0) {
      step(direction);
      compare(`seed ${String(seed)}, ${direction} of everything`);
    }
  }
  await actions["release"]?.();
  await at.handle().flush();
  assert.deepEqual(at.handle().saveState, { status: "saved" }, `seed ${String(seed)}`);
  assert.deepEqual(at.saved(), model.values, `seed ${String(seed)}: what is stored at the end`);
  return count;
}

describe("steps beside the content, seeded", () => {
  test(`steps and edits behave as one plain history, ${seedsTitle(SEEDS, 1000)}`, async () => {
    const total = { moved: 0, left: 0, whileSaving: 0 };
    for (const seed of SEEDS) {
      const count = await session(seed);
      total.moved += count.moved;
      total.left += count.left;
      total.whileSaving += count.whileSaving;
    }
    assert.ok(total.moved > SEEDS.length && total.left > 0 && total.whileSaving > 0, JSON.stringify(total));
  });
});
