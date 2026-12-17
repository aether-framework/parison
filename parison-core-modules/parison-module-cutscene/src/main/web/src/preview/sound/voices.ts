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
 * What is to be heard at a position of the preview, worked out from the timeline alone.
 *
 * @remarks
 * Like the picture, the sound at a position depends on nothing but the timeline, the steps and the position, so it is
 * the same played from the top, jumped to or scrubbed. Time is counted along the track, where a wait for the player
 * takes no time: a sound begun before a wait is as far along after it as if the person had gone on at once.
 *
 * Each channel plays one sound at a time; a new start on a channel replaces what played there. A sound that plays once
 * ends with its file, and at the latest where the scene waits for the player, since how long the person waits is not
 * known. A sound that loops plays on until a step stops it or fades it out, or until the memory it was started in
 * ends, which stops the sounds started inside it.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../../api.ts";
import { isObject } from "../../scene/document.ts";
import type { SceneTime, Timeline } from "../../timeline/timeline.ts";
import { held, trackOf } from "../clock/clock.ts";
import type { Position } from "../clock/clock.ts";

/** The type of a step that starts a sound. */
export const SOUND_START = "core.cutscene:sound-start";
/** The type of a step that makes a sound louder or quieter. */
export const SOUND_FADE = "core.cutscene:sound-fade";
/** The type of a step that stops a sound. */
export const SOUND_STOP = "core.cutscene:sound-stop";

/** The type of a step whose steps inside are a memory. */
const MEMORY = "core.cutscene:memory";

/** The channel a sound step names when it names none. */
const MUSIC = "music";

/** A sound that is to be heard at a moment. */
export interface Voice {
  /** The channel it plays on; one sound per channel. */
  readonly channel: string;
  /** The id of the sound's file. */
  readonly file: string;
  /** The step that started it. */
  readonly step: string;
  /** Milliseconds of the track since it started; for a looping sound beyond the file's length. */
  readonly offset: number;
  /** How loud it is now, from 0 to 1. */
  readonly volume: number;
  /** Whether it plays again and again. */
  readonly loops: boolean;
}

/** A change of the volume over time. */
interface Ramp {
  /** The volume at its start. */
  readonly from: number;
  /** The volume at its end. */
  readonly to: number;
  /** Track milliseconds of its start. */
  readonly begin: number;
  /** How long it takes. */
  readonly over: number;
}

/** A sound while the steps are walked. */
interface Playing {
  /** The sound so far. */
  readonly voice: Omit<Voice, "offset" | "volume">;
  /** Track milliseconds of its start. */
  readonly begin: number;
  /** The leg it started in. */
  readonly leg: number;
  /** The order of the step that started it. */
  readonly index: number;
  /** How its volume goes. */
  readonly ramp: Ramp;
}

/**
 * Reads a number field of a step.
 *
 * @param data - the step's data
 * @param name - the field
 * @param fallback - the value when it is missing or no finite number
 * @returns the number
 */
function numberOf(data: Readonly<Record<string, unknown>>, name: string, fallback: number): number {
  const value = data[name];
  return typeof value === "number" && Number.isFinite(value) ? value : fallback;
}

/**
 * Reads the volume of a ramp at a time.
 *
 * @param ramp - the ramp
 * @param at - track milliseconds
 * @returns the volume
 */
function volumeAt(ramp: Ramp, at: number): number {
  if (ramp.over <= 0 || at >= ramp.begin + ramp.over) return ramp.to;
  return ramp.from + ((ramp.to - ramp.from) * Math.max(0, at - ramp.begin)) / ramp.over;
}

/** The sound steps of a scene, read once for every moment. */
export interface SoundSteps {
  /** The sound steps by id; of two steps with one id the first counts. */
  readonly steps: ReadonlyMap<string, SceneStepJson>;
  /** The memories each sound step lies in, by the sound step's id; a sound stops when one of them ends. */
  readonly memories: ReadonlyMap<string, readonly string[]>;
}

/**
 * Finds the sound steps of a scene and the memories they lie in.
 *
 * @param stored - the scene's stored steps
 * @returns them
 */
export function soundStepsOf(stored: readonly unknown[]): SoundSteps {
  const all = new Map<string, SceneStepJson>();
  for (const step of stored) {
    if (isObject(step) && typeof step.id === "string" && !all.has(step.id)) all.set(step.id, step as SceneStepJson);
  }
  const steps = new Map<string, SceneStepJson>();
  const memories = new Map<string, readonly string[]>();
  for (const [id, step] of all) {
    const type = step.step?.$payload;
    if (type !== SOUND_START && type !== SOUND_FADE && type !== SOUND_STOP) continue;
    steps.set(id, step);
    const around: string[] = [];
    // A step that lies in itself, or in a circle, is loose; the walk stops at a step seen before.
    for (let holder = all.get(step.in?.step ?? ""); holder !== undefined && !around.includes(holder.id) && holder.id !== id; holder = all.get(holder.in?.step ?? "")) {
      if (holder.step?.$payload === MEMORY) around.push(holder.id);
      if (around.length > all.size) break;
    }
    memories.set(id, around);
  }
  return { steps, memories };
}

/**
 * Works out what is to be heard at a position.
 *
 * @param timeline - the timeline
 * @param sounds - the sound steps, from {@link soundStepsOf}
 * @param position - the position; held to the track
 * @param lengthOf - the length of a file in milliseconds, or `null` while it is not known
 * @returns the sounds, by channel in the order they began; the same for the same arguments, however the clock got there
 */
export function voicesAt(
  timeline: Timeline,
  sounds: SoundSteps,
  position: Position,
  lengthOf: (file: string) => number | null,
): readonly Voice[] {
  const track = trackOf(timeline);
  const now = held(track, position);
  const legOf = new Map(track.legs.map((leg, index) => [leg.stretch, index]));
  const time = (track.legs[now.leg]?.start ?? 0) + now.millis;
  const { steps } = sounds;
  const trackTime = (at: SceneTime | undefined): number | null => {
    const leg = at?.known === true ? legOf.get(at.stretch) : undefined;
    return at?.known === true && leg !== undefined ? (track.legs[leg]?.start ?? 0) + Math.min(at.millis, track.legs[leg]?.length ?? 0) : null;
  };
  const events: { readonly id: string; readonly at: number; readonly leg: number; readonly index: number }[] = [];
  timeline.order.forEach((id, index) => {
    const timed = timeline.steps[id];
    const leg = timed?.reached === true && timed.from.known ? legOf.get(timed.from.stretch) : undefined;
    const at = trackTime(timed?.from);
    if (!steps.has(id) || leg === undefined || at === null || leg > now.leg) return;
    if (leg < now.leg || (timed?.from.known === true && timed.from.millis <= now.millis)) events.push({ id, at, leg, index });
  });
  events.sort((left, right) => left.at - right.at || left.index - right.index);
  const channels = new Map<string, Playing>();
  for (const event of events) {
    const step = steps.get(event.id);
    const data = isObject(step?.step?.data) ? step.step.data : {};
    const channel = typeof data.channel === "string" ? data.channel : MUSIC;
    const type = step?.step?.$payload;
    if (type === SOUND_START) {
      const told = timeline.steps[event.id]?.sound;
      const file = told?.file ?? (isObject(data.file) && typeof data.file.asset === "string" ? data.file.asset : null);
      const volume = told?.volume ?? numberOf(data, "volume", 1);
      channels.delete(told?.channel ?? channel);
      if (file === null) continue;
      const voice = { channel: told?.channel ?? channel, file, step: event.id, loops: told?.loops ?? data.loops === true };
      const fade = Math.max(0, numberOf(data, "fade", 0));
      channels.set(voice.channel, { voice, begin: event.at, leg: event.leg, index: event.index, ramp: { from: fade > 0 ? 0 : volume, to: volume, begin: event.at, over: fade } });
    } else if (type === SOUND_FADE) {
      const playing = channels.get(channel);
      if (playing === undefined) continue;
      const ramp = { from: volumeAt(playing.ramp, event.at), to: numberOf(data, "to", 0), begin: event.at, over: Math.max(0, numberOf(data, "over", 1000)) };
      channels.set(channel, { ...playing, ramp });
    } else channels.delete(channel);
  }
  const voices: Voice[] = [];
  for (const playing of [...channels.values()].sort((left, right) => left.begin - right.begin || left.index - right.index)) {
    const { voice, ramp } = playing;
    const offset = time - playing.begin;
    const length = lengthOf(voice.file);
    if (!voice.loops && (playing.leg < now.leg || (length !== null && offset >= length))) continue;
    if (ramp.to <= 0 && time >= ramp.begin + ramp.over) continue;
    const ended = (sounds.memories.get(voice.step) ?? []).some((memory) => (trackTime(timeline.steps[memory]?.to) ?? Number.POSITIVE_INFINITY) <= time);
    if (ended) continue;
    voices.push({ ...voice, offset, volume: Math.min(1, Math.max(0, volumeAt(ramp, time))) });
  }
  return voices;
}
