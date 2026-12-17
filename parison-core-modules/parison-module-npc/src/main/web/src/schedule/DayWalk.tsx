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
 * The simulated day on the map: the character walks its way on an embedded stage as the shared clock plays, beside the
 * day's steps, with a time the person can drag or click. The stage only shows: nothing is written, whatever the person
 * does on it.
 *
 * @packageDocumentation
 */

import type { MapPainter, StageCameraState, MapSummary, StageFigure, StageFrame, StageShot } from "@parison-api/core.map";
import { ProvidedOutlet, useModuleDocuments, useService, useTheme } from "@parison/module-sdk";
import { cn } from "@parison/ui";
import { Footprints, MapPin } from "lucide-react";
import { useCallback, useEffect, useId, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import { stageFigure } from "../map/model/figures.ts";
import { footOf, footPoint, mapAt, movingAt } from "../map/model/whereabouts.ts";
import type { MapGrid, Whereabout } from "../map/model/whereabouts.ts";
import { useFigureLooks } from "../map/useFigureLooks.ts";
import { mapMessages } from "../map/messages.ts";

import { readAgain } from "../service/readAgain.ts";
import { useSchedule } from "./context.ts";
import { CHARACTER_DOCUMENT, useWorldMoment } from "./data.ts";
import { scheduleMessages } from "./messages.ts";
import { routeOn, staysOn, stepAt, stepsOf, windowOf } from "./model/dayWalk.ts";
import type { WalkStep } from "./model/dayWalk.ts";
import { clockText } from "./model/time.ts";
import type { SimulatedDayJson } from "./model/wire.ts";

/** The stage's height in CSS pixels: room for a street, short enough to keep the steps in view. */
const STAGE_HEIGHT = 240;

/** The zoom the stage opens with on the character; after that the zoom is the person's. */
const FOLLOW_ZOOM = 2;

/** The game minutes between two ticks of the shared clock when none has been seen yet. */
const FIRST_GAP = 4;

/** Properties of {@link DayWalk}. */
export interface DayWalkProps {
  /** The simulated day. */
  readonly day: SimulatedDayJson;
}

/**
 * Reads the summaries of maps by id, and again whenever the maps change.
 *
 * @param ids - the map ids
 * @returns the summaries by id, of the maps that exist
 */
function useMapSummaries(ids: readonly string[]): ReadonlyMap<string, MapSummary> {
  const maps = useService("core.map/maps@1", "^1.0");
  const [found, setFound] = useState<ReadonlyMap<string, MapSummary>>(() => new Map());
  const wanted = [...new Set(ids)].sort().join("|");
  useEffect(() => {
    if (maps === null || wanted === "") return undefined;
    let live = true;
    const read = (): void => {
      Promise.all(wanted.split("|").map(async (id) => await maps.map(id))).then(
        (summaries) => {
          if (!live) return;
          const next = new Map<string, MapSummary>();
          for (const summary of summaries) if (summary !== null) next.set(summary.id, summary);
          setFound(next);
        },
        // Not read is not empty: keep the maps shown and ask again after a pause.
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
  return found;
}

/**
 * Names the activity of a stay.
 *
 * @param activity - the activity as `cast#activity`
 * @param list - the cast's activities
 * @returns its name, or `null` when the cast no longer has it
 */
function activityName(activity: string | null, list: readonly { readonly id: string; readonly name: string }[]): string | null {
  if (activity === null) return null;
  const own = activity.slice(activity.indexOf("#") + 1);
  return list.find((each) => each.id === own || each.id === activity)?.name ?? null;
}

/**
 * Shows the day on the map. The stage's shot follows the character, close at first, until the person moves the map;
 * the stage then offers the way back. The wheel only zooms and keeps the following. Time runs on the stage while the
 * shared clock plays. Without the shared clock the time is the view's own.
 *
 * @param props - the walk's properties
 * @returns the walk
 */
export function DayWalk(props: DayWalkProps): ReactElement {
  const { day } = props;
  const moment = useWorldMoment();
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const mapT = mapMessages.useT();
  const theme = useTheme();
  const clock = useService("core.world/clock@1", "^1.0");
  const id = useId();
  const span = windowOf(day) ?? { start: 0, end: 0 };
  const [ownMinute, setOwnMinute] = useState(span.start);
  const minute = moment === null ? ownMinute : moment.time.minute;
  const playing = moment?.playing === true;
  const steps = useMemo(() => stepsOf(day), [day]);
  const current = stepAt(day, minute);
  const stageMap = mapAt(day, minute);
  const allMaps = useMemo(() => [...new Set(steps.flatMap((step) => step.maps))], [steps]);
  const summaries = useMapSummaries(allMaps);
  const summary = stageMap === null ? undefined : summaries.get(stageMap);
  const grid = useMemo<MapGrid | null>(
    () => (summary === undefined ? null : { id: summary.id, orientation: summary.orientation, tileWidth: summary.tileWidth, tileHeight: summary.tileHeight }),
    [summary],
  );
  const characters = useModuleDocuments(CHARACTER_DOCUMENT);
  const own = useMemo(() => {
    const content = characters.documents.find((document) => document.id === day.character)?.content;
    return content === undefined ? new Map<string, CharacterJson>() : new Map([[day.character, content]]);
  }, [characters.documents, day.character]);
  const { looks, misses } = useFigureLooks(own);
  const look = looks.get(day.character);
  const miss = misses.get(day.character);

  // The shot opens close on the character; once the stage shows that, the zoom is left to the person's wheel.
  const [opened, setOpened] = useState(false);

  // The clock ticks in whole minutes; between two ticks the figure walks on at the clock's speed, so the walk reads as
  // a walk. The tick's time and the gap to the one before bound how far it may run ahead.
  const tick = useRef({ minute, at: 0, gap: FIRST_GAP });
  useEffect(() => {
    const before = tick.current;
    const gap = minute > before.minute && minute - before.minute <= 60 ? minute - before.minute : before.gap;
    tick.current = { minute, at: performance.now(), gap };
  }, [minute]);
  const smooth = playing && !theme.reducedMotion;
  const speed = moment?.speed ?? 0;

  /**
   * Finds where the character is at a wall time on the map the stage shows: between two ticks of a playing clock it
   * walks on at the clock's speed, at most one tick's gap ahead.
   */
  const whereAt = useCallback(
    (time: number): { readonly where: Whereabout; readonly foot: { readonly x: number; readonly y: number } } | null => {
      if (grid === null) return null;
      // A tick not yet taken note of is where the time stands.
      const run = tick.current.minute === minute ? tick.current : { minute, at: time, gap: tick.current.gap };
      const ahead = smooth ? Math.min(((time - run.at) * speed) / 1000, run.gap) : 0;
      const moving = movingAt(day, run.minute + Math.max(0, ahead), smooth);
      if (moving === null || moving.where.map !== grid.id) return null;
      const foot = footOf(moving, grid);
      return foot === null ? null : { where: moving.where, foot };
    },
    [grid, day, minute, smooth, speed],
  );

  const drawLive = useCallback(
    (painter: MapPainter): void => {
      if (grid === null) return;
      for (const stretch of routeOn(day, grid.id)) {
        const points = stretch.map((cell) => footPoint(cell, grid)).filter((point) => point !== null);
        if (points.length > 1) painter.path(points, { stroke: "accent", lineWidth: 2, dashed: true, opacity: 0.7, description: t("day.walk.route", { name: context.name }) });
      }
      for (const stay of staysOn(day, grid.id)) {
        const name = activityName(stay.activity, context.activities.list);
        const description = name === null ? t("day.walk.stop", { name: context.name }) : t("day.walk.place", { activity: name });
        const point = footPoint(stay.cell, grid);
        if (point !== null) painter.circle(point, Math.min(grid.tileWidth, grid.tileHeight) / 4, { stroke: "accent", fill: "paper", lineWidth: 1.5, description });
      }
    },
    [grid, day, context.name, context.activities.list, t],
  );

  const figures = useCallback(
    (frame: StageFrame): readonly StageFigure[] => {
      const found = whereAt(frame.time);
      return found === null ? [] : [stageFigure(day.character, context.name, found, look, frame.time)];
    },
    [whereAt, day.character, context.name, look],
  );

  const shot = useCallback(
    (frame: StageFrame): StageShot | null => {
      const found = whereAt(frame.time);
      return found === null ? null : { center: found.foot, zoom: opened ? "keep" : FOLLOW_ZOOM };
    },
    [whereAt, opened],
  );

  const onCamera = useCallback((camera: StageCameraState): void => {
    if (camera.by === "shot" && camera.zoom === FOLLOW_ZOOM) setOpened(true);
  }, []);

  const setMinute = (next: number): void => {
    if (clock !== null && moment !== null) clock.setTime({ day: moment.time.day, minute: next });
    else setOwnMinute(next);
  };

  return (
    <section aria-labelledby={id} className="flex flex-col gap-3">
      <div className="flex min-h-8 items-center justify-between gap-2">
        <h4 id={id} className="text-body font-medium text-foreground">
          {t("day.walk.heading", { name: context.name })}
        </h4>
      </div>
      {stageMap === null ? (
        <p className="text-caption text-text-secondary">{t("day.walk.nowhere")}</p>
      ) : (
        <div className="overflow-hidden rounded-lg border border-border">
          <ProvidedOutlet
            slot="core.map/stage@1"
            props={{
              map: stageMap,
              label: t("day.walk.stage", { name: context.name }),
              camera: { fit: "map" },
              interactive: "pan",
              height: STAGE_HEIGHT,
              playing,
              drawLive,
              figures,
              shot,
              shotLabel: t("day.walk.follow", { name: context.name }),
              onCamera,
            }}
            absent={<p className="p-3 text-caption text-text-secondary">{t("day.walk.noMap", { name: context.name })}</p>}
          />
        </div>
      )}
      {miss !== undefined && stageMap !== null && <p className="text-caption text-text-secondary">{mapT(`overlay.miss.${miss}`, { name: context.name })}</p>}
      <label className="flex flex-col gap-1">
        <span className="flex justify-between text-caption text-text-secondary">
          <span>{t("day.walk.scrub")}</span>
          <span className="tabular-nums text-foreground">{clockText(minute)}</span>
        </span>
        <input
          type="range"
          min={span.start}
          max={span.end}
          step={1}
          value={Math.min(span.end, Math.max(span.start, minute))}
          aria-valuetext={clockText(minute)}
          onChange={(event) => setMinute(Number(event.target.value))}
          className="w-full accent-accent"
        />
      </label>
      <ol aria-label={t("day.walk.steps")} className="flex flex-col">
        {steps.map((step, index) => (
          <StepRow
            key={`${step.from}-${index}`}
            step={step}
            current={index === current}
            names={summaries}
            activity={activityName(step.activity, context.activities.list)}
            onPick={() => setMinute(step.from)}
          />
        ))}
      </ol>
    </section>
  );
}

/**
 * Shows one step of the day as a button that sets the time to its start.
 *
 * @param props - the row's properties: the step, whether the time lies in it, the maps' summaries, its activity's
 *   name and what a click does
 * @returns the row
 */
function StepRow(props: {
  readonly step: WalkStep;
  readonly current: boolean;
  readonly names: ReadonlyMap<string, MapSummary>;
  readonly activity: string | null;
  readonly onPick: () => void;
}): ReactElement {
  const { step, current, names } = props;
  const t = scheduleMessages.useT();
  const mapNames = step.maps.map((map) => names.get(map)?.name).filter((name): name is string => name !== undefined);
  const where = mapNames.length > 1 ? t("day.walk.maps", { from: mapNames[0] ?? "", to: mapNames.at(-1) ?? "" }) : (mapNames[0] ?? "");
  const what = step.walking ? t("day.walk.walking") : (props.activity ?? t("day.walk.stays"));
  const Icon = step.walking ? Footprints : MapPin;
  return (
    <li>
      <button
        type="button"
        aria-current={current ? "step" : undefined}
        onClick={props.onPick}
        className={cn(
          "flex min-h-9 w-full items-center gap-3 rounded-md border px-2 text-left focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none",
          current ? "border-accent text-foreground" : "border-transparent text-text-secondary hover:bg-glass-hover",
        )}
      >
        <span className="w-24 shrink-0 text-caption tabular-nums">
          {clockText(step.from)}–{clockText(step.until)}
        </span>
        <Icon aria-hidden className={cn("size-4 shrink-0", current ? "text-accent-text" : undefined)} />
        <span className="min-w-0 flex-1 truncate text-body">{what}</span>
        {where !== "" && <span className="truncate text-caption text-text-secondary">{where}</span>}
        {current && <span className="text-caption text-accent-text">{t("day.walk.now")}</span>}
      </button>
    </li>
  );
}
