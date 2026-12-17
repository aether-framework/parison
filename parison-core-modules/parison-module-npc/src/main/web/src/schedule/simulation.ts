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
 * Works out the day the editor shows: the simulated day of the edited character and the explanation of how its plan
 * was chosen, for the day of the shared clock, again whenever the schedule or the assumed day changes.
 *
 * @packageDocumentation
 */

import type { WorldMoment } from "@parison-api/core.world";
import { useAction, useLanguage, useModuleDocuments } from "@parison/module-sdk";
import { useEffect, useMemo, useState } from "react";

import { ARCHETYPE_DOCUMENT, CHARACTER_DOCUMENT } from "./data.ts";
import type { ScheduleJson } from "./model/schedule.ts";
import { EXPLAIN, SIMULATE } from "./model/wire.ts";
import type { AssumedDayJson, ExplainLineJson, SimulatedDayJson } from "./model/wire.ts";

/** How long the editor waits after the last change before it works out the day again, in milliseconds. */
export const SIMULATION_DELAY = 150;

/** The worked-out day. */
export interface DaySimulation {
  /** `checking` until the first answer, then `ready`, or `failed` when the last attempt failed. */
  readonly status: "checking" | "ready" | "failed";
  /** The day assumed. */
  readonly assumed: AssumedDayJson;
  /** The simulated day of the edited character, or `null` before the first answer. */
  readonly day: SimulatedDayJson | null;
  /** The explanation, line by line. */
  readonly lines: readonly ExplainLineJson[];
  /** The failure's message, when the last attempt failed. */
  readonly error: string | null;
}

/**
 * Reads the day the clock assumes, without its minute, so that a playing clock does not rerun the simulation.
 *
 * @param moment - the moment of the shared clock, or `null` while there is none
 * @returns the assumed day; day 0 with nothing set while there is no clock
 */
export function assumedDay(moment: WorldMoment | null): AssumedDayJson {
  if (moment === null) {
    return { day: 0, flags: {}, variables: {}, inputs: {} };
  }
  return { day: moment.time.day, flags: moment.flags, variables: moment.variables, inputs: moment.inputs };
}

/**
 * Works out the edited character's day.
 *
 * @param character - the edited document's id
 * @param schedule - the edited schedule; a change reruns the work
 * @param moment - the moment of the shared clock, or `null` while there is none
 * @returns the worked-out day
 *
 * @remarks
 * The server works the day out from the stored documents, so the work also reruns whenever a stored character or
 * archetype changes: an edit that is saved after the last run, a home, or a plan another document lends. Without that
 * the preview would keep showing the day as it was before the save.
 */
export function useDaySimulation(character: string, schedule: ScheduleJson | undefined, moment: WorldMoment | null): DaySimulation {
  const simulate = useAction(SIMULATE);
  const explain = useAction(EXPLAIN);
  const language = useLanguage();
  const assumedKey = JSON.stringify(assumedDay(moment));
  const assumed = useMemo(() => JSON.parse(assumedKey) as AssumedDayJson, [assumedKey]);
  const characters = useModuleDocuments(CHARACTER_DOCUMENT).documents;
  const archetypes = useModuleDocuments(ARCHETYPE_DOCUMENT).documents;
  const stored = [...characters, ...archetypes].map((document) => `${document.id}@${String(document.version)}`).join(",");
  const [state, setState] = useState<Omit<DaySimulation, "assumed">>({ status: "checking", day: null, lines: [], error: null });
  const { run: runSimulate } = simulate;
  const { run: runExplain } = explain;

  useEffect(() => {
    let current = true;
    const timer = setTimeout(() => {
      Promise.all([runSimulate({ ...assumed, characters: [character] }), runExplain({ ...assumed, character, language })]).then(
        ([simulated, explained]) => {
          if (!current) return;
          const day = simulated.characters.find((each) => each.character === character) ?? null;
          setState({ status: "ready", day, lines: explained.lines, error: null });
        },
        (error: unknown) => {
          if (!current) return;
          setState((previous) => ({ ...previous, status: "failed", error: error instanceof Error ? error.message : String(error) }));
        },
      );
    }, SIMULATION_DELAY);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [assumed, character, language, runExplain, runSimulate, schedule, stored]);

  return { ...state, assumed };
}
