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
 * Tests of the shader preview's look: which veils each setting gives, from the map's properties and without them,
 * that night stays readable, and that the particles stay in view and are the same for the same time.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { lookAt, lookOf, NIGHT_CAP, particlesOf } from "./shader.ts";

/** Starely's map properties that the look reads. */
const STARELY: Readonly<Record<string, string>> = {
  "env.tod.stops": "0.27,0.5,0.77,1.0",
  "env.tod.names": "morning,noon,evening,night",
  "env.daylight.sun_lo": "-0.3",
  "env.daylight.sun_hi": "0.35",
  "env.night.tint": "0.30,0.36,0.60",
  "env.night.lift": "0.010,0.014,0.035",
  "env.dusk.tint": "1.10,0.90,0.74",
  "env.dusk.strength": "0.55",
  "env.dusk.width": "0.5",
  "env.dusk.center": "0.05",
  "env.grade.winter.mul": "0.96,0.99,1.04",
  "env.grade.summer.mul": "1.02,1.00,0.97",
  "weather.rain.overcast": "1.0",
  "weather.snow.overcast": "0.65",
  "weather.overcast.mix": "0.85",
  "weather.overcast.tint": "0.82,0.85,0.90",
};

describe("lookOf", () => {
  test("nothing chosen draws nothing", () => {
    assert.deepEqual(lookOf(STARELY, "off", "clear", null), { veils: [], particles: null, particleColor: "#b4c8eb" });
    assert.equal(lookOf({ "weather.snow.colors": "#fafcff,#ffffff" }, "off", "snow", null).particleColor, "#fafcff");
    assert.deepEqual(lookOf({ "env.grade.fall.mul": "0,-1,0" }, "off", "clear", "fall").veils, []);
  });

  test("noon is day: no night and no dusk", () => {
    assert.deepEqual(lookOf(STARELY, "noon", "clear", null).veils, []);
  });

  test("night darkens with a blue veil, capped so the map stays readable", () => {
    const night = lookOf(STARELY, "night", "clear", null).veils;
    assert.equal(night.length, 1);
    assert.equal(night[0]?.effect, "night");
    assert.equal(night[0]?.css, "rgb(29 36 62)");
    assert.ok((night[0]?.opacity ?? 0) > 0.5 && (night[0]?.opacity ?? 1) <= NIGHT_CAP);
  });

  test("evening glows warm and begins to darken", () => {
    const evening = lookOf(STARELY, "evening", "clear", null).veils.map((veil) => veil.effect);
    assert.deepEqual(evening, ["dusk", "night"]);
  });

  test("weather veils the map in cloud gray, rain more than snow, and lets its particles fall", () => {
    const rain = lookOf(STARELY, "off", "rain", null);
    const snow = lookOf(STARELY, "off", "snow", null);
    assert.equal(rain.particles, "rain");
    assert.equal(snow.particles, "snow");
    assert.ok((rain.veils[0]?.opacity ?? 0) > (snow.veils[0]?.opacity ?? 1));
    assert.equal(lookOf(STARELY, "off", "overcast", null).particles, null);
  });

  test("a season's grading tints lightly, toward blue in winter", () => {
    const winter = lookOf(STARELY, "off", "clear", "winter").veils;
    assert.equal(winter[0]?.effect, "grading");
    assert.equal(winter[0]?.css, "rgb(235 243 255)");
    assert.ok((winter[0]?.opacity ?? 1) <= 0.14);
  });

  test("a map without the properties falls back to the game's defaults", () => {
    assert.deepEqual(lookOf({}, "night", "clear", null), lookOf(STARELY, "night", "clear", null));
  });
});

describe("particlesOf", () => {
  test("particles stay in view, at most the given number, the same for the same time", () => {
    const area = { x: 100, y: 200, width: 300, height: 150 };
    const first = particlesOf("rain", area, 1234, 40);
    assert.equal(first.length, 40);
    assert.ok(first.every((particle) => particle.from.x >= 100 && particle.from.x < 400 && particle.from.y >= 200 && particle.from.y < 350));
    assert.deepEqual(particlesOf("rain", area, 1234, 40), first);
    assert.notDeepEqual(particlesOf("rain", area, 1300, 40), first);
    assert.deepEqual(particlesOf("snow", { x: 0, y: 0, width: 0, height: 10 }, 0), []);
    const long = particlesOf("rain", area, 1234, 1, 3)[0];
    assert.equal(Math.round(((long?.to.y ?? 0) - (long?.from.y ?? 0)) * 10) / 10, 15);
  });
});

describe("lookAt", () => {
  test("a named time looks the same as its moment of the day", () => {
    for (const properties of [STARELY, {}]) {
      for (const [time, at] of [["morning", 0.27], ["noon", 0.5], ["evening", 0.77], ["night", 1]] as const) {
        const stops = (properties["env.tod.stops"] ?? "").split(",").map(Number);
        const names = (properties["env.tod.names"] ?? "morning,noon,evening,night").split(",").map((name) => name.trim());
        const index = names.indexOf(time);
        const moment = index >= 0 && Number.isFinite(stops[index]) ? (stops[index] as number) : at;
        assert.deepEqual(lookAt(properties, moment, "rain", "winter"), lookOf(properties, time, "rain", "winter"), time);
      }
    }
  });

  test("no moment draws no light of the day, and the light changes smoothly through the day", () => {
    assert.deepEqual(lookAt(STARELY, null, "clear", null).veils, []);
    let previous = -1;
    let largest = 0;
    for (let minute = 0; minute <= 1440; minute += 10) {
      const night = lookAt(STARELY, minute / 1440, "clear", null).veils.find((veil) => veil.effect === "night")?.opacity ?? 0;
      if (previous >= 0) {
        largest = Math.max(largest, Math.abs(night - previous));
      }
      previous = night;
    }
    assert.ok(largest < 0.1, `largest step ${String(largest)}`);
  });
});
