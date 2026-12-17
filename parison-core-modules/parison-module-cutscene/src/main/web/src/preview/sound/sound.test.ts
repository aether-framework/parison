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

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../../api.ts";
import type { SceneMoment, TimedStep, Timeline } from "../../timeline/timeline.ts";
import { advance, goOn, stopAt, trackOf } from "../clock/clock.ts";
import type { Position } from "../clock/clock.ts";
import { Mixer } from "./mixer.ts";
import type { Heard, MixerState, SoundOut, SoundOutput } from "./mixer.ts";
import { SOUND_FADE, SOUND_START, SOUND_STOP, soundStepsOf, voicesAt } from "./voices.ts";

/**
 * Makes numbers from a seed, the same for the same seed.
 *
 * @param seed - the seed
 * @returns the next number from 0 to 1 at each call
 */
function randomOf(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

const START: SceneMoment = { people: {}, facts: {}, camera: { zoom: 1 }, sounds: {}, variant: {}, unsure: [] };

/** One step of a test scene: when it starts in which stretch, how long, and what it stores. */
interface Planned {
  readonly id: string;
  readonly stretch: number;
  readonly from: number;
  readonly length: number;
  readonly type: string;
  readonly data?: Record<string, unknown>;
  readonly in?: string;
}

/**
 * Makes a scene and its timeline; every stretch but the last ends in a wait for the player, the step `w<n>`.
 *
 * @param planned - the steps
 * @param lengths - how long each stretch is played
 * @returns the scene's steps and the timeline
 */
function scene(planned: readonly Planned[], lengths: readonly number[]): { readonly stored: SceneStepJson[]; readonly timeline: Timeline } {
  const stored: SceneStepJson[] = [];
  const steps: Record<string, TimedStep> = {};
  const order: string[] = [];
  const all = [...planned];
  lengths.slice(0, -1).forEach((length, stretch) => all.push({ id: `w${String(stretch)}`, stretch, from: length, length: -1, type: "core.cutscene:line" }));
  all.sort((left, right) => left.stretch - right.stretch || left.from - right.from);
  for (const step of all) {
    stored.push({ id: step.id, ...(step.in === undefined ? {} : { in: { step: step.in, outcome: "inside" } }), step: { $payload: step.type, version: 1, data: step.data ?? {} } });
    const waits = step.length < 0;
    const to = waits ? { known: false as const, why: "player", step: step.id, stretch: step.stretch } : { known: true as const, stretch: step.stretch, millis: step.from + step.length };
    steps[step.id] = { from: { known: true, stretch: step.stretch, millis: step.from }, to, length: waits ? to : { known: true, millis: step.length }, reached: true, waitsFor: [], ways: [], before: {}, assumes: [], rests: [] };
    order.push(step.id);
  }
  const stretches = lengths.map((length, index) => ({
    ...(index === 0 ? {} : { opened: { known: false as const, why: "player", step: `w${String(index - 1)}` } }),
    length: index === lengths.length - 1 ? { known: true as const, millis: length } : { known: false as const, why: "player", step: `w${String(index)}` },
    taken: true,
  }));
  return { stored, timeline: { of: "test", steps, order, stretches, end: { known: true, stretch: lengths.length - 1, millis: lengths.at(-1) ?? 0 }, rests: [], start: START, after: {} } };
}

const music = (id: string, stretch: number, from: number, data: Record<string, unknown> = {}): Planned => ({ id, stretch, from, length: Number(data.fade ?? 0), type: SOUND_START, data: { file: { asset: "waltz" }, loops: true, ...data } });

describe("what is heard at a moment", () => {
  test("a sound fades in, plays on, fades out over time and is gone at the end of the fade", () => {
    const { stored, timeline } = scene([music("a", 0, 0, { fade: 1000, volume: 0.8 }), { id: "f", stretch: 0, from: 3000, length: 2000, type: SOUND_FADE, data: { to: 0, over: 2000 } }], [6000]);
    const at = (millis: number) => voicesAt(timeline, soundStepsOf(stored), { leg: 0, millis }, () => 10_000);
    assert.deepEqual(at(500).map((voice) => voice.volume), [0.4]);
    assert.deepEqual(at(2000).map((voice) => voice.volume), [0.8]);
    assert.deepEqual(at(4000).map((voice) => voice.volume), [0.4]);
    assert.deepEqual(at(5000), []);
  });

  test("a new start replaces what played on its channel; a stop silences only its channel", () => {
    const { stored, timeline } = scene([
      music("a", 0, 0),
      { id: "b", stretch: 0, from: 100, length: 0, type: SOUND_START, data: { channel: "noise", file: { asset: "rain" }, loops: true } },
      music("c", 0, 1000, { file: { asset: "march" } }),
      { id: "s", stretch: 0, from: 2000, length: 0, type: SOUND_STOP, data: { channel: "noise" } },
    ], [3000]);
    const at = (millis: number) => voicesAt(timeline, soundStepsOf(stored), { leg: 0, millis }, () => null).map((voice) => `${voice.channel}:${voice.file}`);
    assert.deepEqual(at(500), ["music:waltz", "noise:rain"]);
    assert.deepEqual(at(1500), ["noise:rain", "music:march"]);
    assert.deepEqual(at(2500), ["music:march"]);
  });

  test("a sound that plays once ends with its file and where the scene waits; a loop plays on over the wait", () => {
    const { stored, timeline } = scene([
      { id: "d", stretch: 0, from: 0, length: 0, type: SOUND_START, data: { channel: "door", file: { asset: "slam" } } },
      music("a", 0, 0),
    ], [3000, 1000]);
    const sounds = soundStepsOf(stored);
    assert.deepEqual(voicesAt(timeline, sounds, { leg: 0, millis: 1000 }, () => 2000).map((voice) => voice.channel), ["door", "music"]);
    assert.deepEqual(voicesAt(timeline, sounds, { leg: 0, millis: 2500 }, () => 2000).map((voice) => voice.channel), ["music"]);
    assert.deepEqual(voicesAt(timeline, sounds, { leg: 0, millis: 2500 }, () => null).map((voice) => voice.channel), ["door", "music"]);
    const after = voicesAt(timeline, sounds, { leg: 1, millis: 400 }, () => null);
    assert.deepEqual(after.map((voice) => [voice.channel, voice.offset]), [["music", 3400]]);
  });

  test("the sounds started in a memory stop when it ends", () => {
    const { stored, timeline } = scene([
      { id: "m", stretch: 0, from: 0, length: 2000, type: "core.cutscene:memory" },
      { ...music("a", 0, 0), in: "m" },
      { id: "b", stretch: 0, from: 0, length: 0, type: SOUND_START, data: { channel: "noise", file: { asset: "rain" }, loops: true } },
    ], [4000]);
    const at = (millis: number) => voicesAt(timeline, soundStepsOf(stored), { leg: 0, millis }, () => null).map((voice) => voice.channel);
    assert.deepEqual(at(1999), ["music", "noise"]);
    assert.deepEqual(at(2000), ["noise"]);
  });

  test("a step not reached on the ways taken and a step without a file are never heard", () => {
    const { stored, timeline } = scene([music("a", 0, 0), { id: "e", stretch: 0, from: 0, length: 0, type: SOUND_START, data: { channel: "x" } }], [1000]);
    const unreached: Timeline = { ...timeline, steps: { ...timeline.steps, a: { ...(timeline.steps.a as TimedStep), reached: false } } };
    assert.deepEqual(voicesAt(unreached, soundStepsOf(stored), { leg: 0, millis: 500 }, () => null), []);
  });
});

/** An output that keeps where it is and moves on with the time that passes. */
class FakeOutput implements SoundOutput {
  place = 0;
  loud = 1;
  running = false;
  closed = false;
  readonly url: string;
  readonly loops: boolean;
  readonly length: number;

  constructor(url: string, loops: boolean, length: number) {
    this.url = url;
    this.loops = loops;
    this.length = length;
  }

  seek(ms: number): void {
    this.place = ms;
  }

  volume(volume: number): void {
    this.loud = volume;
  }

  play(): void {
    this.running = true;
  }

  pause(): void {
    this.running = false;
  }

  close(): void {
    this.closed = true;
  }

  pass(ms: number): void {
    if (this.running) this.place = this.loops ? (this.place + ms) % this.length : this.place + ms;
  }
}

/**
 * Makes a place to play that remembers every output.
 *
 * @param lengths - the files' lengths by address
 * @returns the place, the outputs still open, and a way to let time pass for all of them
 */
function fakeOut(lengths: ReadonlyMap<string, number>): { readonly out: SoundOut; readonly open: () => FakeOutput[]; readonly pass: (ms: number) => void } {
  const all: FakeOutput[] = [];
  return {
    out: { open: (url, loops) => {
      const output = new FakeOutput(url, loops, lengths.get(url) ?? 1);
      all.push(output);
      return output;
    } },
    open: () => all.filter((output) => !output.closed),
    pass: (ms) => all.forEach((output) => output.pass(ms)),
  };
}

/**
 * Says what can be heard of the open outputs, rounded, in a stable order.
 *
 * @param outputs - the outputs
 * @returns one line per output
 */
function heardOf(outputs: readonly FakeOutput[]): string[] {
  return outputs.map((output) => `${output.url} at ${String(Math.round(output.place))} vol ${output.loud.toFixed(3)} ${output.running ? "plays" : "paused"}`).sort();
}

/**
 * Makes a random scene with sound steps on a few channels in a few stretches.
 *
 * @param random - the numbers
 * @returns the scene's steps, the timeline and the files' lengths
 */
function randomScene(random: () => number): { readonly stored: SceneStepJson[]; readonly timeline: Timeline; readonly lengths: ReadonlyMap<string, number> } {
  const lengths = new Map(["a", "b", "c", "d"].map((file) => [file, 300 + Math.floor(random() * 5000)]));
  const stretches = Array.from({ length: 1 + Math.floor(random() * 3) }, () => 500 + Math.floor(random() * 6000));
  const planned: Planned[] = [];
  const memory = random() < 0.5 ? { id: "mem", stretch: 0, from: Math.floor(random() * 300), length: Math.floor(random() * (stretches[0] ?? 500)), type: "core.cutscene:memory" } : null;
  if (memory !== null) planned.push(memory);
  for (let index = 0; index < 2 + Math.floor(random() * 10); index++) {
    const stretch = Math.floor(random() * stretches.length);
    const from = Math.floor(random() * (stretches[stretch] ?? 0));
    const channel = ["music", "noise", "voice"][Math.floor(random() * 3)];
    const kind = random();
    const id = `s${String(index)}`;
    const inMemory = memory !== null && stretch === 0 && from >= memory.from && from < memory.from + memory.length && random() < 0.5 ? { in: memory.id } : {};
    if (kind < 0.5) {
      const fade = random() < 0.5 ? 0 : Math.floor(random() * 2000);
      planned.push({ id, stretch, from, length: fade, type: SOUND_START, ...inMemory, data: { channel, file: { asset: "abcd"[Math.floor(random() * 4)] }, loops: random() < 0.6, fade, volume: Math.round(random() * 100) / 100 } });
    } else if (kind < 0.8) {
      const over = Math.floor(random() * 3000);
      planned.push({ id, stretch, from, length: over, type: SOUND_FADE, ...inMemory, data: { channel, to: random() < 0.3 ? 0 : Math.round(random() * 100) / 100, over } });
    } else planned.push({ id, stretch, from, length: 0, type: SOUND_STOP, ...inMemory, data: { channel } });
  }
  return { ...scene(planned, stretches), lengths };
}

describe("the sound after a jump or a scrub is what playing from the top gives", () => {
  const seeds = seedRange(1, 400, 40);

  test(`play with any ticks, scrub now and then, mute and unmute, then compare with a jump there ${seedsTitle(seeds, 400)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const { stored, timeline, lengths } = randomScene(random);
      const sounds = soundStepsOf(stored);
      const track = trackOf(timeline);
      const lengthOf = (file: string): number | null => lengths.get(file) ?? null;
      const heard = (file: string): Heard => ({ url: file, length: lengthOf(file) });
      const played = fakeOut(lengths);
      const mixer = new Mixer(played.out);
      let now: Position | null = { leg: 0, millis: 0 };
      let on = true;
      for (let ticks = 0; now !== null && ticks < 400; ticks++) {
        const said: string = `seed ${String(seed)}, tick ${String(ticks)}, leg ${String(now.leg)} at ${String(now.millis)} ms`;
        let jumped = false;
        if (random() < 0.05) {
          now = { leg: Math.floor(random() * track.legs.length), millis: Math.floor(random() * 7000) };
          jumped = true;
        }
        if (random() < 0.03) on = !on;
        const state: MixerState = { playing: true, jumped, on };
        mixer.sync(voicesAt(timeline, sounds, now, lengthOf), state, heard);
        const fresh = fakeOut(lengths);
        new Mixer(fresh.out).sync(voicesAt(timeline, sounds, now, lengthOf), { ...state, jumped: true }, heard);
        assert.deepEqual(heardOf(played.open()), heardOf(fresh.open()), said);
        const ms = 1 + Math.floor(random() * 400);
        const next: Position | null = stopAt(track, now) === null ? advance(track, now, ms) : goOn(track, now);
        const passed = stopAt(track, now) === null && next !== null ? next.millis - now.millis : 0;
        played.pass(passed);
        now = next;
      }
    }
  });

  test("with sound off nothing is opened; pausing pauses every output", () => {
    const { stored, timeline } = scene([music("a", 0, 0)], [2000]);
    const fake = fakeOut(new Map([["waltz", 1000]]));
    const mixer = new Mixer(fake.out);
    const voices = voicesAt(timeline, soundStepsOf(stored), { leg: 0, millis: 1500 }, () => 1000);
    mixer.sync(voices, { playing: true, jumped: false, on: false }, (file) => ({ url: file, length: 1000 }));
    assert.equal(fake.open().length, 0);
    mixer.sync(voices, { playing: true, jumped: false, on: true }, (file) => ({ url: file, length: 1000 }));
    assert.deepEqual(heardOf(fake.open()), ["waltz at 500 vol 1.000 plays"]);
    mixer.sync(voices, { playing: false, jumped: false, on: true }, (file) => ({ url: file, length: 1000 }));
    assert.deepEqual(heardOf(fake.open()), ["waltz at 500 vol 1.000 paused"]);
    mixer.close();
    assert.equal(fake.open().length, 0);
  });

  test("a file that cannot be heard is left out, and a replaced file is opened anew", () => {
    const { stored, timeline } = scene([music("a", 0, 0)], [2000]);
    const fake = fakeOut(new Map());
    const mixer = new Mixer(fake.out);
    const voices = voicesAt(timeline, soundStepsOf(stored), { leg: 0, millis: 100 }, () => null);
    mixer.sync(voices, { playing: true, jumped: false, on: true }, () => null);
    assert.equal(fake.open().length, 0);
    mixer.sync(voices, { playing: true, jumped: false, on: true }, () => ({ url: "one", length: null }));
    mixer.sync(voices, { playing: true, jumped: false, on: true }, () => ({ url: "two", length: null }));
    assert.deepEqual(fake.open().map((output) => output.url), ["two"]);
  });
});
