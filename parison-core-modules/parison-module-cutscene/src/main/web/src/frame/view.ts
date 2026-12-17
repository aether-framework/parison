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
 * What a person leaves open in a scene, kept for them across reloads and devices. Nobody else sees it, and undo never
 * touches it.
 *
 * @packageDocumentation
 */

import { definePreferences, preference, usePreference } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";

import { isObject } from "../scene/document.ts";

/** How a person left a scene. */
export interface SceneViewState {
  /** The width of the list in pixels. */
  readonly list: number;
  /** The height of the unfolded strip in pixels. */
  readonly strip: number;
  /** Whether the strip is unfolded. */
  readonly time: boolean;
  /** Whether the details of a marked step are open. */
  readonly details: boolean;
  /** How many pixels a second takes in the strip. */
  readonly zoom: number;
  /** The step the person was on, or `null`. */
  readonly step: string | null;
  /** The steps whose ways are hidden; at most {@link MOST_FOLDED}. */
  readonly folded: readonly string[];
}

/** The most hidden steps that are kept, the latest ones. */
export const MOST_FOLDED = 100;

/** The least and the greatest width of the list. */
export const LIST_WIDTH = [320, 720] as const;

/** The least and the greatest height of the strip. */
export const STRIP_HEIGHT = [72, 360] as const;

/** The least and the greatest zoom of the strip. */
export const ZOOM = [10, 400] as const;

/** How a scene looks for somebody who never opened it. */
export const FRESH_VIEW: SceneViewState = { list: 440, strip: 120, time: false, details: false, zoom: 60, step: null, folded: [] };

/** The longest id of a step that is kept. */
const MOST_ID = 64;

/** How long the person has to stay as they are, in milliseconds, before it is kept. */
const CALM = 600;

/**
 * Keeps a number within its limits.
 *
 * @param value - the number, or anything else
 * @param limits - the least and the greatest
 * @param fallback - what stands for anything that is no number
 * @returns the number
 */
export function within(value: unknown, limits: readonly [number, number], fallback: number): number {
  return typeof value === "number" && Number.isFinite(value) ? Math.round(Math.min(limits[1], Math.max(limits[0], value))) : fallback;
}

/**
 * Reads what was kept; whatever it does not understand is as in a new scene.
 *
 * @param kept - what was kept
 * @returns the state
 */
export function readView(kept: unknown): SceneViewState {
  if (!isObject(kept)) return FRESH_VIEW;
  return {
    list: within(kept.list, LIST_WIDTH, FRESH_VIEW.list),
    strip: within(kept.strip, STRIP_HEIGHT, FRESH_VIEW.strip),
    time: kept.time === true,
    details: kept.details === true,
    zoom: within(kept.zoom, ZOOM, FRESH_VIEW.zoom),
    step: typeof kept.step === "string" && kept.step.length <= MOST_ID ? kept.step : null,
    folded: (Array.isArray(kept.folded) ? (kept.folded as unknown[]) : []).filter((id): id is string => typeof id === "string" && id.length <= MOST_ID).slice(-MOST_FOLDED),
  };
}

/** The module's preferences. */
export const preferences = definePreferences("core.cutscene", {
  view: preference.json<SceneViewState | null>((kept) => (kept === null || kept === undefined ? null : readView(kept)), { scope: "document", default: null }),
});

/**
 * Returns how the person left this scene, and the function that changes it.
 *
 * @remarks
 * A change shows at once and is kept once the person rests, so that dragging an edge is one write. It is also kept when
 * the view closes. The step the person is on is only kept and never drawn from here, so changing it redraws nothing.
 *
 * @returns the state and a function that changes some of it
 */
export function useSceneViewState(): readonly [SceneViewState, (change: Partial<SceneViewState>) => void] {
  const [kept, keep] = usePreference(preferences.view);
  const [own, setOwn] = useState<Partial<SceneViewState>>({});
  const waiting = useRef<{ state: SceneViewState; changed: boolean; step?: string | null; timer?: ReturnType<typeof setTimeout> }>({ state: FRESH_VIEW, changed: false });
  const state = { ...(kept ?? FRESH_VIEW), ...own };
  useLayoutEffect(() => {
    waiting.current.state = { ...state, step: waiting.current.step === undefined ? state.step : waiting.current.step };
  });
  const write = useRef<() => void>(() => undefined);
  useLayoutEffect(() => {
    write.current = () => {
      clearTimeout(waiting.current.timer);
      if (waiting.current.changed) keep(waiting.current.state);
      waiting.current.changed = false;
    };
  });
  useEffect(() => {
    const now = (): void => write.current();
    globalThis.addEventListener("pagehide", now);
    return () => {
      globalThis.removeEventListener("pagehide", now);
      now();
    };
  }, []);
  const change = useCallback((next: Partial<SceneViewState>) => {
    const { current } = waiting;
    current.state = { ...current.state, ...next };
    current.changed = true;
    const { step, ...drawn } = next;
    if (step !== undefined) current.step = step;
    if (Object.keys(drawn).length > 0) setOwn((before) => ({ ...before, ...drawn }));
    clearTimeout(current.timer);
    current.timer = setTimeout(() => write.current(), CALM);
  }, []);
  return [state, change];
}
