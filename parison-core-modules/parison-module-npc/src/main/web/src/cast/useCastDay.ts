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
 * Follows the world clock and simulates the day it shows, so the cast view can say where everyone is right now.
 *
 * @packageDocumentation
 */

import { useAction, useService } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";

import { readAgain } from "../service/readAgain.ts";
import { SIMULATE } from "./today.ts";
import type { SimulateResultJson } from "./today.ts";

/** The moment of the world clock. */
export interface ClockNow {
  /** The game day. */
  readonly day: number;
  /** The minute of the day, 0 to 1439. */
  readonly minute: number;
  /** The flags, variables and inputs the world stands at. */
  readonly flags: Readonly<Record<string, boolean>>;
  /** The variables. */
  readonly variables: Readonly<Record<string, unknown>>;
  /** The situation inputs. */
  readonly inputs: Readonly<Record<string, string>>;
}

/**
 * Follows the world clock.
 *
 * @returns the moment, or `null` while the world module is not there
 */
export function useClockNow(): ClockNow | null {
  const clock = useService("core.world/clock@1", "^1.0");
  const subscribe = useCallback((listener: () => void) => (clock === null ? () => undefined : clock.subscribe(listener)), [clock]);
  const snapshot = useCallback((): string => {
    if (clock === null) return "";
    const moment = clock.moment();
    return JSON.stringify({ day: moment.time.day, minute: moment.time.minute, flags: moment.flags, variables: moment.variables, inputs: moment.inputs });
  }, [clock]);
  const text = useSyncExternalStore(subscribe, snapshot);
  return useMemo(() => (text === "" ? null : (JSON.parse(text) as ClockNow)), [text]);
}

/** The simulated day of the cast. */
export interface CastDay {
  /** The answer for the day asked last, or `null` while there is none. */
  readonly result: SimulateResultJson | null;
  /** Why the simulation failed, or `null`. */
  readonly failure: string | null;
  /** Whether an answer is on its way. */
  readonly working: boolean;
}

/**
 * Simulates the day of the clock again whenever the day, the world's state or a character changes.
 *
 * @param now - the clock's moment, or `null` for none
 * @param revision - changes whenever a character changes
 * @returns the simulated day
 */
export function useCastDay(now: ClockNow | null, revision: string): CastDay {
  const simulate = useAction(SIMULATE);
  const run = useRef(simulate.run);
  useEffect(() => {
    run.current = simulate.run;
  });
  const [answer, setAnswer] = useState<Answer | null>(null);
  const asked = now === null ? null : JSON.stringify([now.day, now.flags, now.variables, now.inputs, revision]);
  useEffect(() => {
    if (asked === null || now === null) return undefined;
    let live = true;
    run
      .current({ day: now.day, flags: now.flags, variables: now.variables, inputs: now.inputs, characters: [] })
      .then(
        (result) => {
          if (live) setAnswer({ asked, result, failure: null });
        },
        (error: unknown) => {
          if (live) setAnswer({ asked, result: null, failure: error instanceof Error ? error.message : String(error) });
        },
      );
    return () => {
      live = false;
    };
    // The request is asked again only when what it asks changes, which `asked` captures.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [asked]);
  return { result: answer?.result ?? null, failure: answer?.failure ?? null, working: asked !== null && answer?.asked !== asked };
}

/** The last answer of the simulation, with the question it answers. */
interface Answer {
  /** What was asked, as {@link useCastDay} keys it. */
  readonly asked: string;
  /** The answer, or `null` when it failed. */
  readonly result: SimulateResultJson | null;
  /** Why it failed, or `null`. */
  readonly failure: string | null;
}

/**
 * Reads the names of maps by id.
 *
 * @param ids - the map ids
 * @returns the names by id, of the maps that exist
 */
export function useMapNames(ids: readonly string[]): ReadonlyMap<string, string> {
  const maps = useService("core.map/maps@1", "^1.0");
  const [names, setNames] = useState<ReadonlyMap<string, string>>(() => new Map());
  const wanted = [...new Set(ids)].sort().join("|");
  useEffect(() => {
    if (maps === null || wanted === "") return undefined;
    let live = true;
    const read = (): void => {
      Promise.all(wanted.split("|").map(async (id) => [id, (await maps.map(id))?.name ?? null] as const)).then(
        (found) => {
          if (!live) return;
          const next = new Map<string, string>();
          for (const [id, name] of found) if (name !== null) next.set(id, name);
          setNames(next);
        },
        // Not read is not empty: keep the names shown and ask again after a pause.
        () => {
          if (live) again.later();
        },
      );
    };
    const again = readAgain(read);
    read();
    const stop = maps.subscribe(read);
    return () => {
      live = false;
      again.stop();
      stop();
    };
  }, [maps, wanted]);
  return names;
}
