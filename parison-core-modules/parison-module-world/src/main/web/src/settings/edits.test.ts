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
 * Tests the changes of the world settings against a model: changes made from an old view of the settings never undo
 * what others did meanwhile, and no sequence of them makes settings the server refuses.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { WorldSettingsJson } from "../api.ts";
import { EMPTY_SETTINGS } from "../model/time.ts";
import { matchWorldArray, worldProblems } from "../model/world.ts";
import * as edits from "./edits.ts";

const SEEDS = seedRange(1, 300, 60);

test(seedsTitle(SEEDS, 300) + ": changes made from an old view leave everything else and stay storable", () => {
  for (const seed of SEEDS) {
    let state = seed * 7919;
    const below = (limit: number): number => {
      state = (Math.imul(state, 1103515245) + 12345) >>> 0;
      return (state >>> 8) % limit;
    };
    const pick = <I>(items: readonly I[]): I | undefined => items[below(Math.max(items.length, 1))];
    const name = (): string => `n${String(below(5))}`;
    let world: WorldSettingsJson = EMPTY_SETTINGS;
    const seen: WorldSettingsJson[] = [world];
    for (let step = 0; step < 60; step++) {
      const old = pick(seen.slice(-6)) ?? world;
      const day = pick(old.calendar.weekdays)?.key ?? "";
      const period = pick(old.calendar.periods)?.key ?? "";
      const flag = pick(old.flags)?.id ?? "";
      const variant = pick(old.bindings)?.dimension ?? "";
      const before = world;
      const kind = below(14);
      let touched = "";
      if (kind === 0) world = edits.addWeekday(world, edits.newKey("day-"), name());
      else if (kind === 1) world = edits.renameWeekday(world, (touched = day), name());
      else if (kind === 2) world = edits.removeWeekday(world, (touched = day));
      else if (kind === 3) world = edits.addPeriod(world, { key: edits.newKey("season-"), name: name(), days: 28 });
      else if (kind === 4) world = edits.changePeriod(world, (touched = period), { days: 1 + below(90) });
      else if (kind === 5) world = edits.removePeriod(world, (touched = period));
      else if (kind === 6) world = edits.changeDay(world, { start: below(1600) });
      else if (kind === 7) world = edits.changeDay(world, { end: below(3000) });
      else if (kind === 8) world = { ...world, flags: [...world.flags, { id: `f${String(step)}`, key: edits.newKey("flag_"), description: "", start: false }] };
      else if (kind === 9) world = edits.changeFlag(world, (touched = flag), { key: name() });
      else if (kind === 10) world = edits.addBinding(world, edits.newKey("variant-"));
      else if (kind === 11) world = edits.renameBinding(world, (touched = variant), name());
      else if (kind === 12) world = edits.followBinding(world, (touched = variant), { source: "WEEKDAY" });
      else world = edits.removeBinding(world, (touched = variant));
      assert.deepEqual(worldProblems(world, { language: "en" }), [], `seed ${String(seed)}, step ${String(step)}`);
      const others = (settings: WorldSettingsJson): Map<string, unknown> =>
        new Map<string, unknown>(
          [
            ...settings.calendar.weekdays.map((each) => [each.key, each] as const),
            ...settings.calendar.periods.map((each) => [each.key, each] as const),
            ...settings.flags.map((each) => [each.id, each] as const),
            ...settings.bindings.map((each) => [each.dimension, each] as const),
          ].filter(([id]) => id !== touched),
        );
      const after = others(world);
      for (const [id, each] of others(before)) {
        assert.deepEqual(after.get(id), each, `seed ${String(seed)}, step ${String(step)}: ${id} stays`);
      }
      seen.push(world);
    }
  }
});

test("settings the server refuses are named in the person's language", () => {
  const flag = { id: "a", key: "met", description: "", start: false };
  const shared = { ...EMPTY_SETTINGS, flags: [flag, { ...flag, id: "b" }], bindings: [{ dimension: "town", source: "PERIOD" }, { dimension: "town", source: "WEEKDAY" }] };
  for (const language of ["en", "de", "ja"] as const) {
    const problems = worldProblems(shared, { language });
    assert.equal(problems.length, 2);
    assert.ok(problems[0]?.message.includes("met"));
    assert.ok(problems[1]?.message.includes("town"));
  }
  assert.equal(worldProblems({ ...EMPTY_SETTINGS, calendar: { ...EMPTY_SETTINGS.calendar, weekdays: [], day: { start: 600, end: 500 } } }, { language: "en" }).length, 2);
});

test("a start value that does not fit its type is named in the person's language, whatever it holds", () => {
  const variable = { id: "v", key: "coins", type: "TEXT", description: "", start: { text: "" } };
  const of = (start: unknown) => ({ ...EMPTY_SETTINGS, variables: [{ ...variable, start }] });
  for (const language of ["en", "de", "ja"] as const) {
    for (const start of [{ integer: 5 }, { text: "", integer: 5 }, {}, { text: 5 }]) {
      const problems = worldProblems(of(start), { language });
      assert.equal(problems.length, 1, JSON.stringify(start));
      assert.deepEqual(problems[0]?.path, ["variables", { id: "v" }, "start"]);
      assert.ok(problems[0]?.message.includes("coins"));
    }
    assert.deepEqual(worldProblems(of({ text: "" }), { language }), []);
  }
  assert.deepEqual(worldProblems({ unknown: true }, { language: "en" }), []);
});

test("weekdays, periods and variants are matched by name, but two removals never leave a week without a day", () => {
  const [a, b] = [{ key: "a" }, { key: "b" }];
  assert.deepEqual(matchWorldArray(["calendar", "weekdays"], { base: [a, b], mine: [a], theirs: [a, b] }), { key: "key" });
  assert.equal(matchWorldArray(["calendar", "weekdays"], { base: [a, b], mine: [a], theirs: [b] }), "whole");
  assert.deepEqual(matchWorldArray(["calendar", "weekdays"], { base: [a, b], mine: [a, { key: "c" }], theirs: [b] }), { key: "key" });
  assert.deepEqual(matchWorldArray(["calendar", "periods"], { base: [], mine: [], theirs: [] }), { key: "key" });
  assert.deepEqual(matchWorldArray(["bindings"], { base: [], mine: [], theirs: [] }), { key: "dimension", together: [["source", "name"]] });
  assert.deepEqual(matchWorldArray(["variables"], { base: [], mine: [], theirs: [] }), { key: "id", together: [["type", "start"]] });
  assert.equal(matchWorldArray(["flags"], { base: [], mine: [], theirs: [] }), undefined);
});

test("two people who add a variant at the same moment get two variants", () => {
  const [mine, theirs] = [edits.newKey("variant-"), edits.newKey("variant-")];
  assert.notEqual(mine, theirs);
  assert.match(mine, /^[A-Za-z][A-Za-z0-9_-]{0,63}$/u);
  const both = edits.addBinding(edits.addBinding(EMPTY_SETTINGS, mine), theirs);
  assert.deepEqual(both.bindings.slice(-2).map((binding) => binding.dimension), [mine, theirs]);
  assert.equal(edits.addBinding(both, mine), both);
});
