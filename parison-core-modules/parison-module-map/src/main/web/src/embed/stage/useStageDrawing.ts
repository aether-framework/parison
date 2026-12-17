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
 * Draws an embedder's own things and the overlays it names over an embedded stage, and runs or stops its time.
 *
 * @packageDocumentation
 */

import { useTheme } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef } from "react";
import type { ReactNode } from "react";

import type { MapInfo, MapStageProps } from "../../api.ts";
import { useContributedOverlays } from "../../extend/overlays.tsx";
import { summaryOf } from "../../service/answers.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import { useSortedLayers } from "./layerRoles.ts";
import type { StageRevision } from "./useStageHead.ts";
import type { StageAsked, StageShows } from "./useStageState.ts";

/** What draws on a stage beside the map. */
export interface StageDrawing {
  /** What must be rendered for the overlays to get their data. */
  readonly sources: ReactNode;
  /**
   * Tells whether every overlay has handed over data; another function whenever another overlay is on.
   *
   * @returns `true` when they have
   */
  readonly reported: () => boolean;
}

/**
 * Tells whether two values made of plain data are the same.
 *
 * @param a - one value
 * @param b - the other
 * @returns `true` when they are
 */
function same(a: unknown, b: unknown): boolean {
  return JSON.stringify(a) === JSON.stringify(b);
}

/** No settings, for a module that contributes none. */
const NO_VALUES: MapInfo["settings"] = Object.freeze({});

/**
 * Draws what an embedder adds to a stage.
 *
 * @param stage - the stage
 * @param mapId - the map
 * @param shown - the shown revision of the map
 * @param shows - the variants and settings it is shown with
 * @param asked - what the embedder asks for, with the moment
 * @param props - the overlays to show, the embedder's figures and drawing, and whether time runs
 * @returns what must be rendered, and whether it all has data
 */
export function useStageDrawing(
  stage: MapStage,
  mapId: string,
  shown: StageRevision,
  shows: StageShows,
  asked: StageAsked,
  props: Pick<MapStageProps, "overlays" | "figures" | "depth" | "drawLive" | "playing">,
): StageDrawing {
  const { overlays, figures, drawLive, playing = true } = props;
  const { name, head } = shown;
  useLayoutEffect(() => {
    stage.setRunning(playing);
  }, [stage, playing]);

  // Overlays the embedder names, all of them on, whatever the person switched on in the map view.
  const summary = useMemo(() => summaryOf(mapId, name, head), [mapId, name, head]);
  const { look, settings } = shows;
  const variant = useMemo<MapInfo["variant"]>(() => Object.freeze(Object.fromEntries(look.selection)), [look.selection]);
  const moment = asked.state.moment;
  const infos = useRef(new Map<string, MapInfo>());
  const infoOf = useCallback(
    (moduleId: string): MapInfo => {
      const known = infos.current.get(moduleId);
      const own = settings.get(moduleId) ?? NO_VALUES;
      if (known !== undefined && known.id === summary.id && known.layers === summary.layers && known.name === summary.name && same(known.variant, variant) && same(known.settings, own) && same(known.moment, moment)) {
        return known;
      }
      const made: MapInfo = Object.freeze({ ...summary, canEdit: false, settings: own, variant, ...(moment === undefined ? {} : { moment }) });
      infos.current.set(moduleId, made);
      return made;
    },
    [summary, settings, variant, moment],
  );
  const contributed = useContributedOverlays({ stage, infoOf, only: overlays ?? [] });

  // The embedder's figures, the newest function every frame. One that threw is off until another one is given.
  const { reducedMotion } = useTheme();
  const { sorted: roles, loading } = useSortedLayers(head);
  const callerKey = JSON.stringify(props.depth?.sorted ?? []);
  const standing = useRef({ figures, reducedMotion });
  const failed = useRef(false);
  const stands = figures !== undefined;
  const stand = useCallback(() => {
    failed.current = false;
    stage.setFigures(
      (view, time) => {
        try {
          const { figures: newest, reducedMotion: less } = standing.current;
          return newest?.({ view, time, reducedMotion: less }) ?? [];
        } catch (error) {
          failed.current = true;
          throw error;
        }
      },
      { caller: JSON.parse(callerKey) as string[], roles },
      !loading || callerKey !== "[]",
    );
  }, [stage, callerKey, roles, loading]);
  useLayoutEffect(() => {
    standing.current = { figures, reducedMotion };
    if (failed.current && stands) {
      stand();
    } else {
      stage.request();
    }
    // Only another function or motion setting draws anew; the layers are followed below.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stage, figures, reducedMotion]);
  useLayoutEffect(() => {
    if (stands) {
      stand();
    }
  }, [stand, stands]);
  useLayoutEffect(() => (stands ? () => stage.setFigures(null) : undefined), [stage, stands]);

  // The embedder's live drawing, the newest function every frame.
  const drawing = useRef(drawLive);
  useEffect(() => {
    drawing.current = drawLive;
    // A new function draws something new: the stage draws it at once, not at its next change of view.
    stage.request();
  }, [drawLive, stage]);
  useEffect(() => {
    if (drawLive === undefined) {
      return undefined;
    }
    return stage.setOverlay({ id: "embedder", drawLive: (painter, view, time) => drawing.current?.(painter, view, time) });
    // The overlay calls the newest function; it is added once and removed when the embedder stops drawing.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stage, drawLive === undefined]);
  return { sources: contributed.sources, reported: contributed.reported };
}
