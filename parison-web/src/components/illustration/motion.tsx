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
 * One switch for all motion on a page: the scenes of module illustrations and the moving background, with the
 * person's wish for less motion respected first.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { Pause, Play } from "lucide-react";
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

/** The browser storage key under which a pause is remembered. */
const PAUSED_KEY = "parison.motionPaused";

/** The media query of a wish for less motion. */
const REDUCED_QUERY = "(prefers-reduced-motion: reduce)";

/**
 * Whether things on the page may move.
 */
export interface MotionState {
  /** Whether the person paused the motion with the page's control. */
  readonly paused: boolean;
  /** Whether the person asked their system for less motion; nothing moves then and the control is not offered. */
  readonly reducedMotion: boolean;
  /**
   * Pauses or resumes the motion; the choice is remembered in this browser.
   *
   * @param paused - `true` to pause
   */
  readonly setPaused: (paused: boolean) => void;
}

/** Outside a provider nothing is paused and the system's wish is read once. */
const MotionContext = createContext<MotionState | null>(null);

/**
 * Reads whether a pause is remembered.
 *
 * @returns `true` when the person paused the motion before
 */
function rememberedPause(): boolean {
  try {
    return window.localStorage.getItem(PAUSED_KEY) === "true";
  } catch {
    return false;
  }
}

/**
 * Follows the system's wish for less motion.
 *
 * @returns whether less motion is wanted
 */
export function useReducedMotion(): boolean {
  const [reduced, setReduced] = useState(() => typeof window !== "undefined" && typeof window.matchMedia === "function" && window.matchMedia(REDUCED_QUERY).matches);
  useEffect(() => {
    if (typeof window.matchMedia !== "function") {
      return undefined;
    }
    const query = window.matchMedia(REDUCED_QUERY);
    const change = (): void => setReduced(query.matches);
    query.addEventListener("change", change);
    return () => query.removeEventListener("change", change);
  }, []);
  return reduced;
}

/**
 * Gives the page below one shared state of motion, which {@link MotionToggle} switches and every scene and moving
 * background follows.
 *
 * @param props - the page
 * @returns the provider
 */
export function MotionProvider({ children }: { readonly children?: ReactNode }): ReactElement {
  const reducedMotion = useReducedMotion();
  const [paused, setPausedState] = useState(rememberedPause);
  const setPaused = useCallback((next: boolean) => {
    setPausedState(next);
    try {
      window.localStorage.setItem(PAUSED_KEY, String(next));
    } catch {
      // Without storage the pause holds for this page only.
    }
  }, []);
  const value = useMemo(() => ({ paused, reducedMotion, setPaused }), [paused, reducedMotion, setPaused]);
  return <MotionContext.Provider value={value}>{children}</MotionContext.Provider>;
}

/**
 * Returns whether things on the page may move.
 *
 * @returns the state; outside a {@link MotionProvider}, nothing is paused
 */
export function useMotion(): MotionState {
  const reducedMotion = useReducedMotion();
  const context = useContext(MotionContext);
  return context ?? { paused: false, reducedMotion, setPaused: () => undefined };
}

/**
 * The page's one control that pauses and resumes everything that moves on it, for people who find the motion
 * distracting; shown only while something may move.
 *
 * @param props - extra classes
 * @returns the control, or nothing when the person asked for less motion
 */
export function MotionToggle({ className }: { readonly className?: string }): ReactElement | null {
  const { t } = useTranslation();
  const { paused, reducedMotion, setPaused } = useMotion();
  if (reducedMotion) {
    return null;
  }
  // The words say what pressing does, as the icon does.
  return (
    <button
      type="button"
      onClick={() => setPaused(!paused)}
      className={cn(
        "inline-flex h-9 min-w-9 items-center justify-center gap-2 rounded-[10px] px-2.5 sm:px-3 text-ui text-text-secondary outline-none transition-colors",
        "hover:bg-foreground/10 hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring motion-reduce:transition-none",
        className,
      )}
    >
      {paused ? <Play aria-hidden className="size-4" /> : <Pause aria-hidden className="size-4" />}
      <span className="sr-only sm:not-sr-only">{paused ? t("motion.playLabel") : t("motion.pauseLabel")}</span>
    </button>
  );
}
