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
 * The characters' section of the map's inspector: who stands at a placement, and who comes to a place on the world
 * clock's day, and when.
 *
 * @remarks
 * While the section is open, the overlay rings the characters at the place; closing the inspector unmounts the
 * section and takes the ring away. Characters and archetypes are chosen by name; their ids stay out of sight.
 *
 * @packageDocumentation
 */

import type { ObjectInspectorProps } from "@parison-api/core.map";
import { useModuleDocuments } from "@parison/module-sdk";
import { Select, StateLabel } from "@parison/ui";
import type { SelectOption } from "@parison/ui";
import { useEffect, useId, useMemo } from "react";
import type { ReactElement } from "react";

import { ARCHETYPE_DOCUMENT, CHARACTER_DOCUMENT } from "../schedule/data.ts";
import { clockText, MINUTES_PER_DAY } from "../schedule/model/time.ts";
import type { SimulatedDayJson } from "../schedule/model/wire.ts";

import { mapMessages } from "./messages.ts";
import { store } from "./model/store.ts";
import { PLACEMENT_ARCHETYPE, PLACEMENT_CHARACTER, PLACEMENT_KIND } from "./model/whereabouts.ts";
import { useCharacterDay } from "./useCharacterDay.ts";

/** A visit of a character to a place. */
export interface Visit {
  /** The character's document id. */
  readonly character: string;
  /** The minute it arrives. */
  readonly from: number;
  /** The minute it leaves. */
  readonly until: number;
  /** What it does there, as `cast#activity`, or `null`. */
  readonly activity: string | null;
}

/**
 * Lists who stays at a place on a day, in the order they arrive.
 *
 * @param days - the simulated days
 * @param place - the place, as `map#object`
 * @returns the visits
 */
export function visitsOf(days: readonly SimulatedDayJson[], place: string): readonly Visit[] {
  const visits: Visit[] = [];
  for (const day of days) {
    for (const span of day.spans) {
      if (span.walking || span.place !== place) continue;
      visits.push({ character: day.character, from: span.from, until: span.until, activity: span.activity ?? null });
    }
  }
  return visits.sort((a, b) => a.from - b.from || a.character.localeCompare(b.character));
}

/**
 * Lets the person choose who stands at a placement.
 *
 * @param props - the inspector's props
 * @returns the chooser
 */
function WhoStandsHere(props: ObjectInspectorProps): ReactElement {
  const t = mapMessages.useT();
  const id = useId();
  const characters = useModuleDocuments(CHARACTER_DOCUMENT);
  const archetypes = useModuleDocuments(ARCHETYPE_DOCUMENT);
  const character = props.object.properties[PLACEMENT_CHARACTER]?.trim() ?? "";
  const archetype = props.object.properties[PLACEMENT_ARCHETYPE]?.trim() ?? "";
  const value = character !== "" ? `c:${character}` : archetype !== "" ? `a:${archetype}` : "";
  const options = useMemo<readonly SelectOption[]>(() => {
    const byName = <T extends { readonly name: string }>(list: readonly T[]): T[] => [...list].sort((a, b) => a.name.localeCompare(b.name));
    return [
      ...byName(characters.documents).map((document) => ({ value: `c:${document.id}`, label: document.name, description: t("who.character") })),
      ...byName(archetypes.documents).map((document) => ({ value: `a:${document.id}`, label: document.name, description: t("who.archetype") })),
    ];
  }, [characters, archetypes, t]);
  const choose = (chosen: string): void => {
    const target = chosen.slice(2);
    const isCharacter = chosen.startsWith("c:");
    props.actions.updateObject(props.object.ref, {
      fields: { [PLACEMENT_CHARACTER]: isCharacter ? target : "", [PLACEMENT_ARCHETYPE]: isCharacter ? "" : target },
    });
  };
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="text-caption text-text-secondary">
        {t("who.title")}
      </label>
      <Select id={id} value={value} options={options} placeholder={t("who.choose")} onValueChange={choose} />
      {value === "" ? <p className="text-caption text-text-secondary">{t("who.nobody")}</p> : null}
    </div>
  );
}

/**
 * Shows who comes to the place on the world clock's day, and rings them on the map while it is open.
 *
 * @param props - the inspector's props
 * @returns the section
 */
export function PlaceInspector(props: ObjectInspectorProps): ReactElement {
  const t = mapMessages.useT();
  const day = useCharacterDay();
  const place = `${props.map.id}#${props.object.ref.id}`;
  useEffect(() => {
    store.update((state) => ({ ...state, mark: place }));
    return () => store.update((state) => (state.mark === place ? { ...state, mark: null } : state));
  }, [place]);
  const visits = useMemo(() => visitsOf(day.days, place), [day.days, place]);
  const dayNumber = day.moment?.time.day;
  return (
    <div className="flex flex-col gap-3">
      {props.object.kind === PLACEMENT_KIND ? <WhoStandsHere {...props} /> : null}
      <div className="flex flex-col gap-1">
        <h4 className="text-caption text-text-secondary">{t("visits.title")}</h4>
        {dayNumber === undefined ? null : <p className="text-caption text-text-secondary">{t("visits.day", { day: dayNumber + 1 })}</p>}
        {day.status === "checking" && visits.length === 0 ? (
          <p className="text-caption text-text-secondary" role="status">
            {t("visits.checking")}
          </p>
        ) : day.status === "failed" ? (
          <div role="status">
            <StateLabel state="problem" label={t("visits.failed")} />
          </div>
        ) : visits.length === 0 ? (
          <p className="text-caption text-text-secondary">{t("visits.none")}</p>
        ) : (
          <ul className="flex flex-col gap-0.5">
            {visits.map((visit) => {
              const name = day.names.get(visit.character) ?? "";
              const activity = day.activity(visit.activity);
              return (
                <li key={`${visit.character}@${String(visit.from)}`} className="flex items-baseline justify-between gap-2 text-body">
                  <span className="truncate">{activity === null ? name : t("visits.doing", { name, activity })}</span>
                  <span className="shrink-0 text-caption tabular-nums text-text-secondary">
                    {visit.until - visit.from >= MINUTES_PER_DAY
                      ? t("visits.allDay", { from: clockText(visit.from) })
                      : t("visits.span", { from: clockText(visit.from), until: clockText(visit.until) })}
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </div>
  );
}
