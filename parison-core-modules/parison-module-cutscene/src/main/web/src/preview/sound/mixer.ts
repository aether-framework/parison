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
 * Makes the browser play what is to be heard.
 *
 * @remarks
 * The {@link Mixer} keeps one output per sound and brings them in line with the voices of each moment: it opens what is
 * new, closes what is over, sets the volume and plays or pauses with the clock. While time runs on its own the outputs
 * play on; only a jump or a scrub moves them to the place the voices name, so playing sounds smooth and jumping lands
 * exactly where playing from the top would be.
 *
 * @packageDocumentation
 */

import type { Voice } from "./voices.ts";

/** One sound the browser plays. */
export interface SoundOutput {
  /**
   * Moves to a place in the file.
   *
   * @param ms - milliseconds from the file's start, within its length
   */
  seek(ms: number): void;
  /**
   * Sets how loud it is.
   *
   * @param volume - from 0 to 1
   */
  volume(volume: number): void;
  /** Plays from where it is. */
  play(): void;
  /** Stops where it is. */
  pause(): void;
  /** Stops for good and gives the file free. */
  close(): void;
}

/** Where sounds are played. */
export interface SoundOut {
  /**
   * Opens a sound, paused at its start.
   *
   * @param url - the address of the file
   * @param loops - whether it begins again at its end
   * @returns the output
   */
  open(url: string, loops: boolean): SoundOutput;
}

/** A file as it can be heard. */
export interface Heard {
  /** The address to play it from. */
  readonly url: string;
  /** Its length in milliseconds, or `null` while it is not known. */
  readonly length: number | null;
}

/** How the clock stands when the mixer catches up. */
export interface MixerState {
  /** Whether time runs. */
  readonly playing: boolean;
  /** Whether the position moved other than by time passing, as by a jump or a scrub. */
  readonly jumped: boolean;
  /** Whether sound is on; when off, nothing is opened. */
  readonly on: boolean;
}

/** An output the mixer keeps. */
interface Kept {
  /** The output. */
  readonly output: SoundOutput;
  /** The address it plays. */
  readonly url: string;
  /** Whether it plays now. */
  playing: boolean;
}

/**
 * Tells where in its file a voice is.
 *
 * @param voice - the voice
 * @param length - the file's length, or `null`
 * @returns milliseconds from the file's start
 */
function placeOf(voice: Voice, length: number | null): number {
  return voice.loops && length !== null && length > 0 ? voice.offset % length : voice.offset;
}

/** Brings the browser's sounds in line with the voices of each moment. */
export class Mixer {
  private readonly out: SoundOut;
  private readonly kept = new Map<string, Kept>();

  /**
   * Makes a mixer.
   *
   * @param out - where to play
   */
  constructor(out: SoundOut) {
    this.out = out;
  }

  /**
   * Catches up with a moment.
   *
   * @param voices - what is to be heard
   * @param state - how the clock stands
   * @param heard - the file of a voice, or `null` while it cannot be heard, as when it is missing or still loading
   */
  sync(voices: readonly Voice[], state: MixerState, heard: (file: string) => Heard | null): void {
    const wanted = new Set<string>();
    for (const voice of state.on ? voices : []) {
      const file = heard(voice.file);
      if (file === null) continue;
      const key = `${voice.channel}\u0000${voice.step}`;
      let kept = this.kept.get(key);
      if (kept !== undefined && kept.url !== file.url) {
        kept.output.close();
        kept = undefined;
      }
      wanted.add(key);
      if (kept === undefined) {
        kept = { output: this.out.open(file.url, voice.loops), url: file.url, playing: false };
        this.kept.set(key, kept);
        kept.output.seek(placeOf(voice, file.length));
      } else if (state.jumped) kept.output.seek(placeOf(voice, file.length));
      kept.output.volume(voice.volume);
      if (state.playing !== kept.playing) {
        if (state.playing) kept.output.play();
        else kept.output.pause();
        kept.playing = state.playing;
      }
    }
    for (const [key, kept] of this.kept) {
      if (wanted.has(key)) continue;
      kept.output.close();
      this.kept.delete(key);
    }
  }

  /** Closes every output. */
  close(): void {
    for (const kept of this.kept.values()) kept.output.close();
    this.kept.clear();
  }
}
