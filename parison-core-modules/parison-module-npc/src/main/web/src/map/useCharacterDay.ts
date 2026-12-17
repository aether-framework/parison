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
 * The simulated day of every character at the world clock's day, shared by the overlay and the inspector section.
 *
 * @packageDocumentation
 */

import type { WorldMoment } from "@parison-api/core.world";
import { useAction, useModuleDocuments } from "@parison/module-sdk";
import { useEffect, useMemo, useState, useSyncExternalStore } from "react";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import { CHARACTER_DOCUMENT, useActivities, usePlanOwners, useWorldMoment } from "../schedule/data.ts";
import type { PlanOwner } from "../schedule/model/targets.ts";
import { SIMULATE } from "../schedule/model/wire.ts";
import type { AssumedDayJson, SimulatedDayJson } from "../schedule/model/wire.ts";
import { assumedDay, SIMULATION_DELAY } from "../schedule/simulation.ts";

import { store } from "./model/store.ts";
import type { MapCharactersState } from "./model/store.ts";

/** The minute shown while no world clock runs: noon. */
export const NOON = 720;

/** The day of every character. */
export interface CharacterDay {
  /** Whether the days are being worked out, are known, or could not be. */
  readonly status: "checking" | "ready" | "failed";
  /** The clock's moment, or `null` without a world clock. */
  readonly moment: WorldMoment | null;
  /** What the day assumes. */
  readonly assumed: AssumedDayJson;
  /** The clock's minute of the day. */
  readonly minute: number;
  /** The simulated days, one per character with a schedule. */
  readonly days: readonly SimulatedDayJson[];
  /** The characters and archetypes with their effective schedules. */
  readonly owners: readonly PlanOwner[];
  /** The characters' own stored content by document id. */
  readonly characters: ReadonlyMap<string, CharacterJson>;
  /** The names of characters and archetypes by document id. */
  readonly names: ReadonlyMap<string, string>;
  /**
   * Names an activity of a span.
   *
   * @param activity - the span's activity, as `cast#activity`
   * @returns its name, or `null` when the cast does not list it
   */
  readonly activity: (activity: string | null) => string | null;
}

/**
 * Works out the day of every character at the clock's day, again when the day, what it assumes or a character
 * changes.
 *
 * @returns the day
 */
export function useCharacterDay(): CharacterDay {
  const moment = useWorldMoment();
  const owners = usePlanOwners();
  const stored = useModuleDocuments(CHARACTER_DOCUMENT);
  const activities = useActivities();
  const { run } = useAction(SIMULATE);
  const assumedKey = JSON.stringify(assumedDay(moment));
  const assumed = useMemo(() => JSON.parse(assumedKey) as AssumedDayJson, [assumedKey]);
  const versions = stored.documents.map((document) => `${document.id}@${String(document.version)}`).join(",");
  const key = `${assumedKey}|${versions}`;
  const [answer, setAnswer] = useState<{ readonly key: string; readonly failed: boolean; readonly days: readonly SimulatedDayJson[] }>({ key: "", failed: false, days: [] });

  useEffect(() => {
    let current = true;
    const timer = setTimeout(() => {
      run({ ...assumed, characters: [] }).then(
        (output) => {
          if (current) setAnswer({ key, failed: false, days: output.characters });
        },
        () => {
          if (current) setAnswer((previous) => ({ key, failed: true, days: previous.days }));
        },
      );
    }, SIMULATION_DELAY);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [assumed, run, key]);
  const status: CharacterDay["status"] = answer.key !== key ? "checking" : answer.failed ? "failed" : "ready";

  const characters = useMemo(() => new Map(stored.documents.map((document) => [document.id, document.content])), [stored]);
  const names = useMemo(() => new Map(owners.map((owner) => [owner.id, owner.name])), [owners]);
  const activity = useMemo(() => {
    const byId = new Map(activities.list.map((each) => [each.id, each.name]));
    return (ref: string | null): string | null => (ref === null ? null : (byId.get(ref.slice(ref.indexOf("#") + 1)) ?? null));
  }, [activities]);
  return { status, days: answer.days, moment, assumed, minute: moment?.time.minute ?? NOON, owners, characters, names, activity };
}

/**
 * Reads the shared state of the map's character contributions.
 *
 * @returns the state, again after each change
 */
export function useMapCharacters(): MapCharactersState {
  return useSyncExternalStore(store.subscribe, store.get);
}
