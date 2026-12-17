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
 * Tests of taking over what a module kept under keys of its own: every text ends under its new key or
 * stays where it is, and no other person's entry is touched.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, it, vi } from "vitest";

import { openPersonalStorage } from "../host/personalStorage.ts";
import { seedRange, seedsTitle } from "../testing/seeds.ts";

import { takeOverEntries } from "./earlierEntries.ts";

/** Entries of one person: the old key, and the new one. */
const KINDS: readonly (readonly [string, string])[] = ["a", "b", "tom/t1", "x:y"].map((id) => [
  `acme.notes:anna:p1:${id}`, `parison.personal.anna/waiting/acme.notes/notes/p1/${id}`,
]);

/**
 * Takes the entries of Anna over, as a module does when it opens.
 *
 * @param open - whether she is still there
 */
function takeOver(open = true): void {
  const storage = openPersonalStorage(localStorage, "anna", "acme.notes", () => open);
  takeOverEntries(storage, "acme.notes:anna:p1:", (id) => (id === "" ? null : `notes/p1/${id}`));
}

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe("what an earlier version kept", () => {
  it.each(KINDS)("moves %s to its new place", (old, next) => {
    localStorage.setItem(old, "kept");
    takeOver();
    expect({ ...localStorage }).toEqual({ [next]: "kept" });
  });

  it("touches nobody else's, and nothing the module leaves alone", () => {
    const others = ["acme.notes:annabel:p1:a", "acme.notes:ann:p1:a", "acme.notes:anna:p1:", "acme.notes:anna:p2:a", "acme.other:anna:p1:a", "acme.notes:ben:p1:a"];
    others.forEach((key) => localStorage.setItem(key, key));
    takeOver();
    expect({ ...localStorage }).toEqual(Object.fromEntries(others.map((key) => [key, key])));
  });

  it("keeps both texts when the new place is taken, and moves the old one once it is free", () => {
    const [old, next] = KINDS[0] ?? ["", ""];
    localStorage.setItem(old, "older");
    localStorage.setItem(next, "newer");
    takeOver();
    expect({ ...localStorage }).toEqual({ [old]: "older", [next]: "newer" });
    localStorage.removeItem(next);
    takeOver();
    expect({ ...localStorage }).toEqual({ [next]: "older" });
  });

  it("leaves everything where it is once the person is gone, and where the browser keeps nothing", () => {
    const [old] = KINDS[0] ?? [""];
    localStorage.setItem(old, "kept");
    takeOver(false);
    takeOverEntries(null, "acme.notes:anna:p1:", (id) => id);
    expect({ ...localStorage }).toEqual({ [old]: "kept" });
  });

  it("is done with an old entry whose text is already in the new place", () => {
    const [old, next] = KINDS[0] ?? ["", ""];
    localStorage.setItem(old, "same");
    localStorage.setItem(next, "same");
    takeOver();
    expect({ ...localStorage }).toEqual({ [next]: "same" });
  });

  const SEEDS = seedRange(1, 1000, 100);

  it(`loses no text whatever the browser refuses (${seedsTitle(SEEDS, 1000)})`, () => {
    for (const seed of SEEDS) {
      localStorage.clear();
      let state = seed * 2_654_435_761;
      const chance = (part: number): boolean => {
        state = Math.imul(state ^ (state >>> 15), 2_246_822_519) + 1;
        return ((state >>> 8) & 0xff) / 256 < part;
      };
      const texts = new Set<string>();
      KINDS.forEach(([old, next], index) => {
        if (chance(0.8)) {
          localStorage.setItem(old, `old-${String(index)}`);
          texts.add(`old-${String(index)}`);
        }
        if (chance(0.3)) {
          localStorage.setItem(next, `new-${String(index)}`);
          texts.add(`new-${String(index)}`);
        }
      });
      const real = { getItem: Storage.prototype.getItem, setItem: Storage.prototype.setItem, removeItem: Storage.prototype.removeItem };
      const refused = new Set<string>();
      for (const name of ["getItem", "setItem", "removeItem"] as const) {
        vi.spyOn(Storage.prototype, name).mockImplementation(function broken(this: Storage, ...given: string[]): never {
          if (chance(0.3)) {
            refused.add(given[0] ?? "");
            throw new DOMException("No", "QuotaExceededError");
          }
          return (real[name] as (...sent: string[]) => never).apply(this, given);
        });
      }
      takeOver();
      vi.restoreAllMocks();
      const left = { ...localStorage } as Record<string, string>;
      expect(new Set(Object.values(left)), `seed ${String(seed)}`).toEqual(texts);
      for (const [old, next] of KINDS) {
        if (!refused.has(old) && !refused.has(next) && left[next]?.startsWith("new") !== true) {
          expect(left[old], `seed ${String(seed)}: a broken entry stops no other`).toBeUndefined();
        }
      }
    }
  });
});
