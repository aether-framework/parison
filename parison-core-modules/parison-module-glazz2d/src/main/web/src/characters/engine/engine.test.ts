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
 * Tests of the engine values model: typed text is read or refused, never clamped; a change touches only its own
 * field and keeps every other key, also ones this version does not know; a seeded model walks random edits.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { random } from "../../chaos.test-support.ts";
import { engineValues, FIELDS, formatNumber, parseField, readEngine, ruleOf, withField, withoutField } from "./engine.ts";
import type { EngineField } from "./engine.ts";

describe("parseField", () => {
  test("reads a speed with a point or a comma", () => {
    assert.deepEqual(parseField(ruleOf("walk_speed"), " 75 "), { ok: true, value: 75 });
    assert.deepEqual(parseField(ruleOf("walk_speed"), "72.5"), { ok: true, value: 72.5 });
    assert.deepEqual(parseField(ruleOf("walk_speed"), "72,5"), { ok: true, value: 72.5 });
  });

  test("refuses out-of-range values instead of clamping them", () => {
    assert.deepEqual(parseField(ruleOf("walk_speed"), "1200"), { ok: false, reason: "range", text: "1200" });
    assert.deepEqual(parseField(ruleOf("walk_speed"), "0"), { ok: false, reason: "range", text: "0" });
    assert.deepEqual(parseField(ruleOf("foot_width"), "257"), { ok: false, reason: "range", text: "257" });
    assert.deepEqual(parseField(ruleOf("emote_y"), "-257"), { ok: false, reason: "range", text: "-257" });
    assert.deepEqual(parseField(ruleOf("emote_y"), "-256"), { ok: true, value: -256 });
  });

  test("refuses fractions where whole pixels are needed", () => {
    assert.deepEqual(parseField(ruleOf("foot_height"), "4.5"), { ok: false, reason: "notWhole", text: "4.5" });
  });

  test("refuses text that is no number, and empty text", () => {
    for (const text of ["fast", "1e3", "1.2.3", "1,000.5", "0x10", "Infinity", "--4", "4-"]) {
      assert.equal(parseField(ruleOf("walk_speed"), text).ok, false, text);
    }
    assert.deepEqual(parseField(ruleOf("walk_speed"), "  "), { ok: false, reason: "empty", text: "  " });
  });
});

describe("readEngine", () => {
  test("tells own values, engine values and stored values the engine does not use apart", () => {
    const view = readEngine({ walk_speed: 75, foot_width: 999, emote_x: 3.5, extra: true });
    assert.equal(view.readable, true);
    assert.deepEqual(view.fields.walk_speed, { kind: "own", value: 75 });
    assert.deepEqual(view.fields.run_speed, { kind: "engine", value: 120 });
    assert.deepEqual(view.fields.foot_width, { kind: "unfit", raw: 999, value: 10 });
    assert.deepEqual(view.fields.emote_x, { kind: "unfit", raw: 3.5, value: null });
    assert.deepEqual(view.fields.emote_y, { kind: "engine", value: null });
  });

  test("an absent aspect reads as the engine's values, anything else that is not an object as unreadable", () => {
    assert.equal(readEngine(null).readable, true);
    assert.equal(readEngine(undefined).readable, true);
    assert.equal(readEngine([1]).readable, false);
    assert.equal(readEngine("fast").readable, false);
  });

  test("engineValues falls back to the engine for what is unset or unfit, as the export does", () => {
    assert.deepEqual(engineValues({ foot_width: 12, foot_height: 0, emote_y: -40 }), {
      walkSpeed: 60,
      runSpeed: 120,
      footWidth: 12,
      footHeight: 4,
      emoteX: null,
      emoteY: -40,
    });
  });
});

describe("withField and withoutField", () => {
  test("change one field and keep every other key", () => {
    const before = Object.freeze({ walk_speed: 70, later_field: { nested: [1, 2] } });
    assert.deepEqual(withField(before, "run_speed", 150), { walk_speed: 70, later_field: { nested: [1, 2] }, run_speed: 150 });
    assert.deepEqual(withoutField(before, "walk_speed"), { later_field: { nested: [1, 2] } });
  });

  test("start an object where nothing is stored, and never replace data they cannot read", () => {
    assert.deepEqual(withField(null, "foot_width", 12), { foot_width: 12 });
    const odd = ["kept"];
    assert.equal(withField(odd, "foot_width", 12), odd);
    assert.equal(withoutField(odd, "foot_width"), odd);
  });

  test("leave the data as it is when there is nothing to remove", () => {
    const data = { walk_speed: 70 };
    assert.equal(withoutField(data, "run_speed"), data);
  });
});

test("formatNumber writes the decimal sign of the language and no grouping", () => {
  assert.equal(formatNumber(1234.5, "en"), "1234.5");
  assert.equal(formatNumber(1234.5, "de"), "1234,5");
  assert.equal(parseField(ruleOf("walk_speed"), formatNumber(72.25, "de")).ok, true);
});

/** The seeds of the model walk. */
const SEEDS = seedRange(1, 400, 40);

/** Texts a person might type, valid or not. */
const TEXTS = ["60", "75", "72,5", "0", "961", "1200", "-3", "4.5", "12", "-256", "256", "257", "", "fast", "1e2", " 48 "];

test(`a seeded walk of edits never loses a key and never stores a value out of range, ${seedsTitle(SEEDS, 400)}`, () => {
  const names = FIELDS.map((rule) => rule.field);
  for (const seed of SEEDS) {
    const rng = random(seed);
    let data: unknown = { unknown_later: "keep", walk_speed: 70 };
    const model = new Map<string, unknown>(Object.entries(data as object));
    for (let step = 0; step < 120; step++) {
      const field = rng.pick(names) as EngineField;
      const choice = rng.below(3);
      const where = `seed ${String(seed)}, step ${String(step)}`;
      if (choice === 0) {
        const text = rng.pick(TEXTS);
        const parsed = parseField(ruleOf(field), text);
        if (parsed.ok) {
          data = withField(data, field, parsed.value);
          model.set(field, parsed.value);
          const rule = ruleOf(field);
          assert.ok(parsed.value >= rule.min && parsed.value <= rule.max, `${where}: stored ${String(parsed.value)} out of range`);
        }
      } else if (choice === 1) {
        data = withoutField(data, field);
        model.delete(field);
      } else {
        // Someone else stores a key this version does not know.
        const key = `other_${String(rng.below(3))}`;
        data = { ...(data as object), [key]: step };
        model.set(key, step);
      }
      assert.deepEqual(data, Object.fromEntries(model), where);
      assert.equal((data as Record<string, unknown>).unknown_later, "keep", where);
    }
  }
});
