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
 * Keeps the preview's timeline up to date with the scene on the screen, and makes time pass while it plays.
 *
 * @packageDocumentation
 */

import { useAction } from "@parison/module-sdk";
import { useEffect, useMemo, useRef, useSyncExternalStore } from "react";

import type { Here } from "../../here/here.ts";
import type { SceneContent } from "../../scene/document.ts";
import { textOf, wordsOf } from "../../texts/sceneTexts.ts";
import type { SceneTexts } from "../../texts/sceneTexts.ts";
import { REPLAY, TimelineAsker } from "./asker.ts";
import type { PreviewClock } from "./previewClock.ts";
import { useClock } from "./previewClock.ts";

/**
 * Asks the server for the timeline whenever the scene, its words, the answers or the world as if change.
 *
 * @param clock - the preview's clock, which gets the answers
 * @param scene - the scene as it is on the screen
 * @param texts - the scene's words; lines are read as long as their words take, once the list has them, and the
 *   preview never asks for words of its own
 * @param steps - the ids of all steps, in reading order
 */
export function useReplay(clock: PreviewClock, scene: SceneContent, texts: SceneTexts, steps: readonly string[]): void {
  const { run } = useAction(REPLAY);
  const asker = useMemo(() => new TimelineAsker(clock, run), [clock, run]);
  useEffect(() => () => asker.close(), [asker]);
  const said = useSyncExternalStore(texts.subscribe, () => JSON.stringify(steps.map((step) => (texts.known(textOf(step)) ? wordsOf(texts.read(textOf(step))) : null))));
  const { answers, asIf, pending } = useClock(clock, (state) => state);
  const answered = useRef(pending);
  useEffect(() => {
    const words = JSON.parse(said) as readonly (string | null)[];
    const spoken = Object.fromEntries(steps.flatMap((step, index) => (words[index] ? [[step, words[index]]] : [])));
    const atOnce = pending !== null && pending !== answered.current;
    answered.current = pending;
    asker.ask({ content: scene, answers, places: {}, texts: spoken, ...(asIf === null ? {} : { world: asIf }) }, atOnce);
  }, [asker, scene, said, steps, answers, asIf, pending]);
}

/**
 * Lets time pass on the clock while the scene plays, one tick per frame the browser draws.
 *
 * @param clock - the preview's clock
 * @param here - where the person is, the same the clock was made with
 */
export function usePlaying(clock: PreviewClock, here: Here): void {
  const playing = useSyncExternalStore(here.subscribe, () => here.state().playing);
  useEffect(() => {
    if (!playing) return undefined;
    let last = performance.now();
    let frame = requestAnimationFrame(function turn(now) {
      clock.tick(now - last);
      last = now;
      frame = requestAnimationFrame(turn);
    });
    return () => cancelAnimationFrame(frame);
  }, [clock, playing]);
}
