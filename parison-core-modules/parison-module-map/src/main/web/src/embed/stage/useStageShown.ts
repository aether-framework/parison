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
 * Tells an embedder when its stage shows what it asked for.
 *
 * @packageDocumentation
 */

import { useEffect, useLayoutEffect, useRef } from "react";

import type { MapStage } from "../../view/canvas/stage.ts";

/**
 * How many frames in a row must have drawn everything. One is not enough: where pictures are prepared on the page's own
 * thread, the first may still show a stand-in for what was prepared right after it.
 */
const FRAMES = 2;

/** What {@link useStageShown} waits for. */
export interface ShownSignals {
  /** Another text for everything else the embedder asks for. */
  readonly key: string;
  /** Whether what was last handed to the stage has all of it: every part, tileset and image that will come is there. */
  readonly ready: boolean;
  /**
   * Tells the same of this moment, for what may have changed since the last render, such as the view.
   *
   * @returns `true` when nothing in view is still read
   */
  readonly live: () => boolean;
  /**
   * Tells whether every overlay has handed over data.
   *
   * @returns `true` when they have
   */
  readonly reported: () => boolean;
}

/**
 * Calls back once the stage drew what was asked for, once for each thing asked for and only for the newest.
 *
 * @remarks
 * It listens to the frames the stage draws and asks for some of its own only while somebody waits for the answer and
 * everything is there, so a stage at rest stays at rest. Use it after the hooks that hand the stage its scene.
 *
 * @param stage - the stage
 * @param signals - what is asked for and what is there
 * @param onShown - the embedder's callback, if any
 */
export function useStageShown(stage: MapStage, signals: ShownSignals, onShown: (() => void) | undefined): void {
  const { key, ready, live, reported } = signals;
  const waits = onShown !== undefined;
  /** What was announced last. */
  const told = useRef<string | null>(null);
  /** How many frames in a row drew everything asked for now. */
  const complete = useRef(0);
  const latest = useRef({ signals, onShown });
  useLayoutEffect(() => {
    latest.current = { signals, onShown };
  });
  useLayoutEffect(() => {
    complete.current = 0;
    if (waits && ready && told.current !== key) {
      stage.request();
    }
  }, [stage, key, ready, live, reported, waits]);
  useEffect(() => {
    const ends = [
      stage.subscribe(() => {
        if (stage.status().drawing) {
          complete.current = 0;
        }
      }),
      stage.subscribeComplete(() => {
        const { signals: now, onShown: callback } = latest.current;
        if (callback === undefined || told.current === now.key) {
          return;
        }
        if (!now.ready || !now.live() || !now.reported()) {
          complete.current = 0;
          return;
        }
        complete.current++;
        if (complete.current < FRAMES) {
          stage.request();
          return;
        }
        told.current = now.key;
        callback();
      }),
    ];
    return () => ends.forEach((end) => end());
  }, [stage]);
}
