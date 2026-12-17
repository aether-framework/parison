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
 * Plays the preview's sounds in the browser.
 *
 * @packageDocumentation
 */

import type { SoundOut } from "./mixer.ts";

/**
 * Plays sounds with `<audio>` elements, which read a file in pieces as it plays.
 *
 * @returns the place to play
 */
export function audioOut(): SoundOut {
  return {
    open(url, loops) {
      const audio = new Audio(url);
      audio.loop = loops;
      audio.preload = "auto";
      let wanted: number | null = null;
      audio.addEventListener("loadedmetadata", () => {
        if (wanted !== null) audio.currentTime = wanted / 1000;
        wanted = null;
      });
      return {
        seek(ms) {
          if (audio.readyState >= HTMLMediaElement.HAVE_METADATA) audio.currentTime = ms / 1000;
          else wanted = ms;
        },
        volume(volume) {
          audio.volume = Math.min(1, Math.max(0, volume));
        },
        play() {
          // The browser may refuse until the person pressed something; the next Play brings the sound.
          Promise.resolve()
            .then(() => audio.play())
            .catch(() => undefined);
        },
        pause() {
          audio.pause();
        },
        close() {
          audio.pause();
          audio.removeAttribute("src");
          audio.load();
        },
      };
    },
  };
}
