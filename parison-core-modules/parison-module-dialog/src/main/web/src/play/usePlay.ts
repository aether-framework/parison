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
 * Plays the conversation on the screen with the server's walker, and the texts it shows.
 *
 * @packageDocumentation
 */

import { useAction, usePreference, useService } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import { preferences } from "../outline/here/view.ts";
import type { DialogContent } from "../script/document.ts";
import { useShownTexts } from "../texts/shown.ts";
import { FRESH_PLAY, MOST_KEPT_PICKS } from "./kept.ts";
import type { KeptPlay } from "./kept.ts";
import { fitting } from "./transcript.ts";
import type { Pick, Played } from "./wire.ts";
import { PLAY } from "./wire.ts";

/** A play-through and what can be done with it. */
export interface Play {
  /** The last answer of the server; `null` before the first. */
  readonly played: Played | null;
  /** Why the last play failed, in the server's words; `null` when it did not. */
  readonly failure: string | null;
  /** Whether a play is on its way. */
  readonly running: boolean;
  /** The choices made so far that the conversation has room for; kept ones it has no room for now are hidden. */
  readonly picks: readonly Pick[];
  /**
   * Makes a choice.
   *
   * @param pick - the choice
   */
  readonly pick: (pick: Pick) => void;
  /** Takes the last choice back. */
  readonly back: () => void;
  /** Forgets every choice. */
  readonly restart: () => void;
  /** The node the play starts at; the beginning when `undefined`. */
  readonly from: string | undefined;
  /**
   * Starts the play at another node, without the choices made.
   *
   * @param from - the node; the beginning when `undefined`
   */
  readonly startAt: (from: string | undefined) => void;
  /** Whether the play starts in a world that an earlier play-through left, not in the world as it is. */
  readonly goesOn: boolean;
  /** Starts the conversation again in the world as this play-through leaves it, without the choices made. */
  readonly goOn: () => void;
  /** Forgets everything: the choices, the node to start at and the world an earlier play-through left. */
  readonly reset: () => void;
}

/**
 * Gives the kept picks a new choice or taking one back starts from: the shown ones, while they are the start of what
 * is kept.
 *
 * @param now - what is kept
 * @param shown - the picks shown
 * @returns the picks to start from
 */
function visible(now: KeptPlay, shown: readonly Pick[]): readonly Pick[] {
  const fits = shown.length <= now.picks.length && shown.every((each, index) => JSON.stringify(each) === JSON.stringify(now.picks[index]));
  return fits ? now.picks.slice(0, shown.length) : now.picks;
}

/**
 * Plays a conversation as it is on the screen; plays again whenever it, the choices or the start change.
 *
 * <p>The choices, the node to start at and the world to start in are the person's own, kept for each conversation
 * across visits.
 *
 * @param dialog - the conversation, drafts included
 * @returns the play-through
 */
export function usePlay(dialog: DialogContent): Play {
  const { run, pending } = useAction(PLAY);
  const [kept, keep] = usePreference(preferences.play);
  const latest = useRef(kept);
  useLayoutEffect(() => {
    latest.current = kept;
  });
  const change = useCallback(
    (next: (now: KeptPlay) => KeptPlay) => {
      latest.current = next(latest.current);
      keep(latest.current);
    },
    [keep],
  );
  // The preference may hand out a new copy of the same value; the play waits for a real change.
  const picksKey = JSON.stringify(kept.picks);
  const worldKey = kept.world === null ? null : JSON.stringify(kept.world);
  const picks = useMemo(() => JSON.parse(picksKey) as readonly Pick[], [picksKey]);
  const world = useMemo(() => (worldKey === null ? null : (JSON.parse(worldKey) as Readonly<Record<string, unknown>>)), [worldKey]);
  const { from } = kept;
  const [answer, setAnswer] = useState<{ readonly played: Played | null; readonly failure: string | null; readonly picks: string | null }>({
    played: null,
    failure: null,
    picks: null,
  });
  useEffect(() => {
    let live = true;
    run({ content: dialog, picks, ...(from === null ? {} : { from }), ...(world === null ? {} : { world }) }).then(
      (played) => {
        if (live) setAnswer({ played, failure: null, picks: picksKey });
      },
      (error: unknown) => {
        if (live) setAnswer((now) => ({ ...now, failure: error instanceof Error ? error.message : String(error) }));
      },
    );
    return () => {
      live = false;
    };
  }, [run, dialog, picks, picksKey, from, world]);
  // A pick the conversation has no room for is only hidden, never forgotten: a colleague's change or an undo may take
  // its step away for a moment, and the pick fits again once the step is back. A new choice or taking one back starts
  // from what is shown.
  const shown = useMemo(
    () => (answer.played !== null && answer.picks === picksKey ? fitting(picks, answer.played) : picks),
    [answer.played, answer.picks, picks, picksKey],
  );
  const shownRef = useRef(shown);
  useLayoutEffect(() => {
    shownRef.current = shown;
  });
  const start = answer.played?.start;
  const pick = useCallback(
    (next: Pick) => change((now) => ({ ...now, picks: [...visible(now, shownRef.current), next].slice(0, MOST_KEPT_PICKS) })),
    [change],
  );
  const back = useCallback(() => change((now) => ({ ...now, picks: visible(now, shownRef.current).slice(0, -1) })), [change]);
  const restart = useCallback(() => change((now) => ({ ...now, picks: [] })), [change]);
  const startAt = useCallback((at: string | undefined) => change((now) => ({ ...now, picks: [], from: at ?? null })), [change]);
  const goOn = useCallback(() => {
    if (start !== undefined) change((now) => ({ ...now, picks: [], world: start }));
  }, [change, start]);
  const reset = useCallback(() => change(() => FRESH_PLAY), [change]);
  return {
    played: answer.played,
    failure: answer.failure,
    running: pending,
    picks: shown,
    pick,
    back,
    restart,
    from: from ?? undefined,
    startAt,
    goesOn: world !== null,
    goOn,
    reset,
  };
}

/**
 * Reads the stored texts of a conversation from Translation, current while they change.
 *
 * @param document - the conversation's id
 * @returns the texts by name; empty while they load or without Translation
 */
export function useStoredTexts(document: string): Readonly<Record<string, string>> {
  const strings = useService("core.translation/strings@1", "^1.1");
  const [texts, setTexts] = useState<Readonly<Record<string, string>>>({});
  useEffect(() => {
    if (strings === null) return undefined;
    let live = true;
    const read = (): void => {
      strings.ofDocument(document).then(
        (found) => {
          if (!live) return;
          const next: Record<string, string> = {};
          for (const [slot, info] of Object.entries(found)) if (info.source !== null) next[slot] = info.source;
          setTexts(next);
        },
        () => undefined,
      );
    };
    read();
    const stop = strings.subscribe(read);
    return () => {
      live = false;
      stop();
    };
  }, [strings, document]);
  return texts;
}

/**
 * Reads the words of a conversation as a person sees them: what is typed in a field, also before the server has it,
 * and the stored words where no field has read its text yet. Current while either changes.
 *
 * @param document - the conversation's id
 * @returns the words of a text by its name; `undefined` for a missing name and for a text nobody has written
 */
export function usePlayTexts(document: string): (slot: string | undefined) => string | undefined {
  const stored = useStoredTexts(document);
  const shown = useShownTexts();
  // Every change of a typed text counts once and renders again; the handle reads the newest text itself.
  const changes = useRef(0);
  const subscribe = useCallback(
    (listener: () => void) =>
      shown === null
        ? () => undefined
        : shown.subscribe(() => {
            changes.current += 1;
            listener();
          }),
    [shown],
  );
  useSyncExternalStore(subscribe, () => changes.current);
  return (slot) => {
    if (slot === undefined) return undefined;
    const typed = shown?.read(slot) ?? null;
    if (typed !== null) return typed.text === "" ? undefined : typed.text;
    return stored[slot];
  };
}
