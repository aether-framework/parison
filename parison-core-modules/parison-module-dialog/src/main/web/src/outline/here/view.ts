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
 * What a person leaves open in a conversation, kept for them across reloads and devices. Nobody else sees it, and undo
 * never touches it.
 *
 * @packageDocumentation
 */

import { definePreferences, preference, usePreference } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";

import { FRESH_PLAY, readPlay } from "../../play/kept.ts";
import type { KeptPlay } from "../../play/kept.ts";
import { isObject } from "../../script/document.ts";

/** How a person left a conversation. */
export interface DialogViewState {
  /** The way of looking at it that was open, by its id. */
  readonly tab: string;
  /** The parts whose inside is hidden; at most {@link MOST_FOLDED}. */
  readonly folded: readonly string[];
  /** The key of the row the person was on, or `null`. */
  readonly at: string | null;
}

/** The most hidden parts that are kept, the latest ones. */
export const MOST_FOLDED = 200;

/** How a conversation looks for somebody who never opened it. */
export const FRESH_VIEW: DialogViewState = { tab: "outline", folded: [], at: null };

/** The longest key of a row that is kept. */
const MOST_KEY = 140;

/** How long the person has to stay as they are, in milliseconds, before it is kept. */
const CALM = 600;

/**
 * Tells whether something can be kept as a key or an id.
 *
 * @param value - anything
 * @returns whether it is a text of a sensible length
 */
function isKey(value: unknown): value is string {
  return typeof value === "string" && value !== "" && value.length <= MOST_KEY;
}

/**
 * Reads what was kept; whatever it does not understand is as in a new conversation.
 *
 * @param kept - what was kept
 * @returns the state
 */
export function readView(kept: unknown): DialogViewState {
  if (!isObject(kept)) return FRESH_VIEW;
  return {
    tab: isKey(kept.tab) ? kept.tab : FRESH_VIEW.tab,
    folded: (Array.isArray(kept.folded) ? (kept.folded as unknown[]) : []).filter(isKey).slice(-MOST_FOLDED),
    at: isKey(kept.at) ? kept.at : null,
  };
}

/** The module's preferences: how a person left a conversation, and where they left its play-through. */
export const preferences = definePreferences("core.dialog", {
  view: preference.json<DialogViewState | null>((kept) => (kept === null || kept === undefined ? null : readView(kept)), { scope: "document", default: null }),
  play: preference.json<KeptPlay>(readPlay, { scope: "document", default: FRESH_PLAY }),
});

/**
 * Returns how the person left this conversation, and the function that changes it.
 *
 * @remarks
 * A change shows at once and is kept once the person rests, so that walking through the rows is one write. It is also
 * kept when the view closes. The row the person is on is only kept and never drawn from here, so changing it redraws
 * nothing.
 *
 * @returns the state and a function that changes some of it
 */
export function useDialogViewState(): readonly [DialogViewState, (change: Partial<DialogViewState>) => void] {
  const [kept, keep] = usePreference(preferences.view);
  const [own, setOwn] = useState<Partial<DialogViewState>>({});
  const state = { ...(kept ?? FRESH_VIEW), ...own };
  const waiting = useRef<{ state: DialogViewState; changed: boolean; at?: string | null; timer?: ReturnType<typeof setTimeout> }>({ state, changed: false });
  const write = useRef<() => void>(() => undefined);
  useLayoutEffect(() => {
    waiting.current.state = { ...state, at: waiting.current.at === undefined ? state.at : waiting.current.at };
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
  const change = useCallback((next: Partial<DialogViewState>) => {
    const { current } = waiting;
    current.state = { ...current.state, ...next };
    current.changed = true;
    const { at, ...drawn } = next;
    if (at !== undefined) current.at = at;
    if (Object.keys(drawn).length > 0) setOwn((before) => ({ ...before, ...drawn }));
    clearTimeout(current.timer);
    current.timer = setTimeout(() => write.current(), CALM);
  }, []);
  return [state, change];
}
