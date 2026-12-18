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
 * Tests that typed text is kept per person, survives a storage that refuses it, and is forgotten only when told.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { beforeEach, describe, it } from "node:test";

import { patience } from "@parison/module-sdk/testing";

import {
  forgetText, forgetTexts, keepText, keepTextFor, keptNames, keptText, reminderName, unsavedTexts,
} from "./keptText.ts";

/** The browser's entries. */
let entries: Map<string, string>;

/** Whether the storage refuses to write. */
let full: boolean;

beforeEach(() => {
  entries = new Map();
  full = false;
  const sessionStorage = {
    get length() {
      return entries.size;
    },
    key: (index: number) => [...entries.keys()][index] ?? null,
    getItem: (key: string) => entries.get(key) ?? null,
    setItem: (key: string, value: string) => {
      if (full) throw new Error("quota");
      entries.set(key, value);
    },
    removeItem: (key: string) => void entries.delete(key),
  };
  Object.assign(globalThis, { window: { sessionStorage } });
  keepTextFor("mara");
});

describe("kept text", () => {
  it("is given back to the person who typed it and to nobody else", () => {
    keepText("draft/a", "typed");
    keepTextFor("ben");
    assert.equal(keptText("draft/a"), null);
    assert.deepEqual(keptNames("draft/"), []);
    forgetText("draft/a");
    keepTextFor("mara");
    assert.equal(keptText("draft/a"), "typed");
  });

  it("keeps two people apart whose names share a beginning", () => {
    keepTextFor("mara/draft");
    keepText("a", "other");
    keepTextFor("mara");
    assert.deepEqual(keptNames(""), []);
  });

  it("gives the newest text back when the storage stops taking it, and forgets both", () => {
    keepText("draft/a", "old");
    full = true;
    keepText("draft/a", "new");
    assert.equal(keptText("draft/a"), "new");
    assert.deepEqual(keptNames("draft/"), ["draft/a"]);
    forgetText("draft/a");
    assert.equal(keptText("draft/a"), null);
  });

  it("says when only the open page has a text, and when the storage has it again", () => {
    assert.equal(keepText("draft/a", "old"), true);
    full = true;
    assert.equal(keepText("draft/a", "new"), false);
    full = false;
    assert.equal(keepText("draft/a", "newer"), true);
    assert.equal(entries.size, 1);
  });

  it("counts unsaved texts without reminders, and forgets everything of one person only", () => {
    keepTextFor("ben");
    keepText("draft/a", "ben's");
    keepTextFor("mara");
    keepText("draft/a", "typed");
    keepText(reminderName("draft/b"), "unseen");
    full = true;
    keepText("draft/c", "typed in memory");
    assert.equal(unsavedTexts(), 2);
    forgetTexts();
    assert.equal(unsavedTexts(), 0);
    assert.deepEqual(keptNames(""), []);
    keepTextFor("ben");
    assert.equal(keptText("draft/a"), "ben's");
  });
});

/** One browser tab: its own copy of the module with its own page storage. */
interface Tab {
  /** The module as this tab runs it. */
  text: typeof import("./keptText.ts");
  /** What the tab's page storage holds. */
  entries: Map<string, string>;
  /** What the storage all tabs share holds. */
  shared: Map<string, string>;
  /** Runs something as this tab. */
  as<R>(action: () => R): R;
  /** Lets the tab hear of what the others wrote since. */
  hear(): void;
  /** Tells the tab that its page shows again, as after the Back button. */
  show(): void;
  /** Who the tab was told signed out elsewhere. */
  left: string[];
}

/**
 * Makes a storage over a map.
 *
 * @param held - the entries
 * @param wrote - told each key written with its value, or `null` once it is removed
 * @returns the storage
 */
function storageOver(held: Map<string, string>, wrote?: (key: string, value: string | null) => void): Storage {
  return {
    get length() {
      return held.size;
    },
    key: (index: number) => [...held.keys()][index] ?? null,
    getItem: (key: string) => held.get(key) ?? null,
    setItem: (key: string, value: string) => {
      held.set(key, value);
      wrote?.(key, value);
    },
    removeItem: (key: string) => {
      if (held.delete(key)) {
        wrote?.(key, null);
      }
    },
    clear: () => held.clear(),
  };
}

/** The number of tabs opened, which gives each its own copy of the module. */
let opened = 0;

/**
 * Opens a browser whose tabs share one storage.
 *
 * @returns opens a tab, with the page storage it starts with
 */
function browser(): (start?: Map<string, string>) => Promise<Tab> {
  const shared = new Map<string, string>();
  const tabs: { unheard: [string, string | null][] }[] = [];
  return async (start = new Map<string, string>()) => {
    const listeners = new Map<string, ((event: unknown) => void)[]>();
    const state = { unheard: [] as [string, string | null][] };
    tabs.push(state);
    const localStorage = storageOver(shared, (key, value) => {
      tabs.filter((other) => other !== state).forEach((other) => other.unheard.push([key, value]));
    });
    const window = {
      sessionStorage: storageOver(start),
      localStorage,
      addEventListener: (type: string, listener: (event: unknown) => void) => listeners.set(type, [...(listeners.get(type) ?? []), listener]),
      removeEventListener: (type: string, listener: (event: unknown) => void) =>
        listeners.set(type, (listeners.get(type) ?? []).filter((one) => one !== listener)),
    };
    opened += 1;
    const url = `./keptText.ts?tab=${opened}`;
    const text = await import(url) as Tab["text"];
    const tab: Tab = {
      text,
      entries: start,
      shared,
      left: [],
      as(action) {
        Object.assign(globalThis, { window });
        return action();
      },
      hear() {
        tab.as(() => {
          for (const [key, newValue] of state.unheard.splice(0)) {
            listeners.get("storage")?.forEach((listener) => listener({ storageArea: localStorage, key, newValue }));
          }
        });
      },
      show() {
        tab.as(() => listeners.get("pageshow")?.forEach((listener) => listener({})));
      },
    };
    return tab;
  };
}

describe("kept text in several tabs", () => {
  it("is removed from every tab once the person signed out, and nothing of it comes back", async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    const stop = two.as(() => two.text.followOtherTabs((username) => two.left.push(username)));
    one.as(() => one.text.keepTextFor("mara"));
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "secret");
    });
    one.as(() => one.text.forgetTexts());
    two.hear();
    two.as(() => two.text.keepText("draft/a", "secret, typed by a page that is closing"));
    assert.deepEqual(two.left, ["mara"]);
    assert.deepEqual([...two.entries.values()].filter((value) => value.includes("secret")), []);
    stop();
  });

  it("of a tab that sleeps is asked about at the sign-out and then gone, also when somebody else signs in there", { timeout: patience(5000) }, async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "secret");
      two.text.keepText(reminderName("draft/a"), "unseen");
    });
    // The second tab answers nothing from here on.
    one.as(() => one.text.keepTextFor("mara"));
    assert.equal(await one.as(() => one.text.unsavedTextsInAllTabs()), 1);
    assert.deepEqual([...one.shared.values()].filter((value) => value.includes("secret")), [], "only the name is shared");
    one.as(() => one.text.forgetTexts());
    one.as(() => one.text.keepTextFor("mara"));
    assert.equal(await one.as(() => one.text.unsavedTextsInAllTabs()), 0, "asked once, not again");
    const again = await open(two.entries);
    again.as(() => again.text.keepTextFor("ben"));
    assert.deepEqual([...again.entries.values()].filter((value) => value.includes("secret")), []);
  });

  it("of a sleeping tab is no longer asked about once it was saved there, also after a reload", { timeout: patience(5000) }, async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    one.as(() => one.text.keepTextFor("mara"));
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "typed");
    });
    const reloaded = await open(two.entries);
    reloaded.as(() => reloaded.text.keepTextFor("mara"));
    assert.equal(await one.as(() => one.text.unsavedTextsInAllTabs()), 1);
    reloaded.as(() => reloaded.text.forgetText("draft/a"));
    assert.equal(await one.as(() => one.text.unsavedTextsInAllTabs()), 0);
  });

  it("of a tab stays counted when a copy of the tab saves its own", { timeout: patience(5000) }, async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    one.as(() => one.text.keepTextFor("mara"));
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "typed");
    });
    const stop = two.as(() => two.text.followOtherTabs(() => undefined));
    const copy = await open(new Map(two.entries));
    copy.as(() => copy.text.keepTextFor("mara"));
    two.hear();
    stop();
    copy.as(() => copy.text.forgetText("draft/a"));
    assert.equal(await one.as(() => one.text.unsavedTextsInAllTabs()), 1);
  });

  it("is removed as soon as a page begins to follow the other tabs, before anyone signs in", async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "secret");
    });
    one.as(() => {
      one.text.keepTextFor("mara");
      one.text.forgetTexts();
    });
    const again = await open(two.entries);
    again.as(() => again.text.followOtherTabs(() => undefined))();
    assert.deepEqual([...again.entries.values()].filter((value) => value.includes("secret")), []);
  });

  it("typed while the tab's storage is full is no longer asked about once it is saved", { timeout: patience(5000) }, async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    one.as(() => one.text.keepTextFor("mara"));
    two.as(() => {
      two.text.keepTextFor("mara");
      window.sessionStorage.setItem = () => {
        throw new Error("quota");
      };
      assert.equal(two.text.keepText("draft/a", "typed"), false);
    });
    assert.equal(await one.as(() => one.text.unsavedTextsInAllTabs()), 1);
    two.as(() => two.text.forgetText("draft/a"));
    assert.equal(await one.as(() => one.text.unsavedTextsInAllTabs()), 0);
  });

  it("leaves the screen of a page the Back button brings back after the person signed out", async (test) => {
    const open = browser();
    const one = await open();
    const two = await open();
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "secret");
    });
    const stop = two.as(() => two.text.followOtherTabs((username) => two.left.push(username)));
    test.after(stop);
    two.show();
    assert.deepEqual(two.left, [], "the session lasts");
    one.as(() => {
      one.text.keepTextFor("mara");
      one.text.forgetTexts();
    });
    // A page that rested in the browser's memory heard of nothing; it only learns that it shows again.
    two.show();
    two.as(() => two.text.keepText("draft/a", "secret, typed before the sign-in shows"));
    assert.deepEqual(two.left, ["mara"]);
    assert.deepEqual([...two.entries.values()].filter((value) => value.includes("secret")), []);
  });

  it("survives a session that ran out, reloads and the sign-outs of others, in every tab", async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    const stop = two.as(() => two.text.followOtherTabs(() => undefined));
    one.as(() => {
      one.text.keepTextFor("mara");
      one.text.forgetTexts();
      one.text.keepTextFor("mara");
    });
    two.hear();
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "typed");
    });
    one.as(() => {
      one.text.keepTextFor("ben");
      one.text.forgetTexts();
    });
    two.hear();
    two.as(() => two.text.keepTextFor("mara"));
    assert.equal(two.as(() => two.text.keptText("draft/a")), "typed");
    const reloaded = await open(two.entries);
    reloaded.as(() => reloaded.text.keepTextFor("mara"));
    assert.equal(reloaded.as(() => reloaded.text.keptText("draft/a")), "typed");
    stop();
  });

  it("is counted over all tabs before the person signs out, each text once and no reminder", { timeout: patience(5000) }, async () => {
    const open = browser();
    const one = await open();
    const two = await open();
    two.as(() => {
      two.text.keepTextFor("mara");
      two.text.keepText("draft/a", "typed here");
      two.text.keepText("draft/b", "in both");
      two.text.keepText(reminderName("draft/c"), "unseen");
      two.text.keepTextFor("ben");
      two.text.keepText("draft/d", "ben's");
      two.text.keepTextFor("mara");
    });
    const stop = two.as(() => two.text.followOtherTabs(() => undefined));
    one.as(() => {
      one.text.keepTextFor("mara");
      one.text.keepText("draft/b", "in both");
    });
    const counting = one.as(() => one.text.unsavedTextsInAllTabs());
    two.as(() => undefined);
    assert.equal(await counting, 2);
    stop();
  });

  it("never loses what a person typed in a session that lasts, whatever the tabs do", async () => {
    for (let seed = 1; seed <= 200; seed += 1) {
      let state = seed;
      const pick = (bound: number): number => {
        state = (state * 48271) % 2147483647;
        return state % bound;
      };
      const open = browser();
      const tabs = [await open(), await open()];
      const stops = tabs.map((tab) => tab.as(() => tab.text.followOtherTabs(() => undefined)));
      const expected = tabs.map(() => new Map<string, string>());
      let person = "mara";
      const everyone = (): void => tabs.forEach((tab) => {
        tab.hear();
        tab.as(() => tab.text.keepTextFor(person));
      });
      everyone();
      for (let step = 0; step < 30; step += 1) {
        const at = pick(2);
        const tab = tabs[at] as Tab;
        const name = `draft/${pick(3)}`;
        switch (pick(5)) {
          case 0:
          case 1:
            tab.as(() => tab.text.keepText(name, `${person} ${step}`));
            expected[at]?.set(`${person}/${name}`, `${person} ${step}`);
            break;
          case 2:
            // Signs out for good, then someone signs in.
            tab.as(() => tab.text.forgetTexts());
            expected.forEach((held) => [...held.keys()].filter((key) => key.startsWith(`${person}/`)).forEach((key) => held.delete(key)));
            person = pick(2) === 0 ? "mara" : "ben";
            everyone();
            break;
          case 3:
            // The session runs out, then someone signs in.
            person = pick(2) === 0 ? "mara" : "ben";
            everyone();
            break;
          default: {
            // A reload.
            stops[at]?.();
            const again = await open(tab.entries);
            again.as(() => again.text.keepTextFor(person));
            tabs[at] = again;
            stops[at] = again.as(() => again.text.followOtherTabs(() => undefined));
          }
        }
        tabs.forEach((one, index) => {
          const held = new Map([...one.entries].filter(([key]) => key.startsWith("parison.kept."))
            .map(([key, value]) => [key.slice("parison.kept.".length), value]));
          assert.deepEqual(new Map([...held].sort()), new Map([...(expected[index] ?? [])].sort()), `seed ${seed}, step ${step}, tab ${index}`);
        });
      }
      stops.forEach((stop) => stop());
    }
  });
});
