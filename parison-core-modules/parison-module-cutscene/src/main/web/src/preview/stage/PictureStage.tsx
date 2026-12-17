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
 * The picture of the preview: the scene's map with its people where the playhead has them, the camera where the scene
 * points it, and a band while the moment is a memory.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, useService } from "@parison/module-sdk";
import { cn } from "@parison/ui";
import type { MapStageProps, StageMarkEvent, StageShot } from "@parison-api/core.map";
import { Hourglass } from "lucide-react";
import { useEffect, useMemo, useReducer, useState } from "react";
import type { ReactElement } from "react";

import { isObject } from "../../scene/document.ts";
import type { PlaceProps } from "../../frame/places.ts";
import { useHere } from "../../here/here.ts";
import { messages } from "../../messages.ts";
import { useClock, usePicture } from "../clock/previewClock.ts";
import { useMotion } from "./motion.ts";
import { stagePicture } from "./scenePicture.ts";
import type { StageCamera } from "./scenePicture.ts";
import { figuresOf } from "./stageFigures.ts";
import type { FigureLookup } from "./stageFigures.ts";
import { marksOf, spotOf } from "./stageMarks.ts";
import { overlayOf } from "./stageOverlay.ts";
import type { OverlayWord } from "./stageOverlay.ts";
import { OverlayLayer } from "./OverlayLayer.tsx";

/** How much of the map a game shows at the usual zoom, in map pixels, until the project says what its game shows. */
export const GAME_PICTURE = { width: 480, height: 270 } as const;

/** The strings that tell what lies over the picture, by what is told. */
const TOLD = { faded: "stage.toldFaded", bars: "stage.toldBars", flash: "stage.toldFlash", flashSoft: "stage.toldFlashSoft", flashSlowed: "stage.toldFlashSlowed" } as const satisfies Record<OverlayWord, string>;

/** The lowest height of the map, in CSS pixels. */
const LOWEST = 160;

/**
 * Follows the height of an element. The element comes and goes with the picture, so the ref is a callback that starts
 * watching whichever element is put there.
 *
 * @returns the ref to put on it, and its height in CSS pixels
 */
function useHeight(): readonly [(element: HTMLDivElement | null) => void, number] {
  const [element, setElement] = useState<HTMLDivElement | null>(null);
  const [height, setHeight] = useState(LOWEST);
  useEffect(() => {
    if (element === null || typeof ResizeObserver === "undefined") return undefined;
    const watch = new ResizeObserver(() => setHeight(Math.max(LOWEST, Math.floor(element.clientHeight))));
    watch.observe(element);
    return () => watch.disconnect();
  }, [element]);
  return [setElement, height];
}

/**
 * Looks up the characters' figures, and draws again when one arrives or changes.
 *
 * @returns the lookup, a new function after each change
 */
function useFigures(): FigureLookup {
  const characters = useService("core.npc/characters@1", "^1.0");
  const [version, bump] = useReducer((count: number) => count + 1, 0);
  useEffect(() => characters?.subscribe(bump), [characters]);
  return useMemo(() => {
    void version;
    return (character, look) => {
      const found = characters?.figure(character, { outfit: look ?? null });
      return found?.state === "ready" ? found.value : null;
    };
  }, [characters, version]);
}

/**
 * Shows the picture at the playhead; nothing while the timing is not worked out yet.
 *
 * @param props - the scene
 * @returns the picture, or `null`
 */
export function PictureStage(props: PlaceProps): ReactElement | null {
  const t = messages.useT();
  const { clock, here, scene, canEdit, edit, nameOf } = props;
  const picture = usePicture(clock, here);
  const timeline = useClock(clock, (state) => state.timeline);
  const at = useHere(here, (state) => state.playhead.step);
  const playing = useHere(here, (state) => state.playing);
  const marked = useHere(here, (state) => (state.steps.length === 1 ? (state.steps[0] ?? null) : null));
  const motion = useMotion();
  const lookup = useFigures();
  const [box, height] = useHeight();
  const shown = useMemo(() => (timeline === null || picture === null ? null : stagePicture(timeline, picture, scene.steps, motion, at)), [timeline, picture, scene.steps, motion, at]);
  const overlay = useMemo(() => (timeline === null || picture === null ? null : overlayOf(timeline, picture, scene.steps, motion, at)), [timeline, picture, scene.steps, motion, at]);
  const figures = useMemo(() => (shown === null ? [] : figuresOf(shown, scene.cast, lookup, (id) => nameOf(id).text)), [shown, scene.cast, lookup, nameOf]);
  const marks = useMemo(
    () => (timeline === null || playing || marked === null ? [] : marksOf(timeline, scene.steps, marked, canEdit, { walks: (name) => t("stage.walksHere", { name }), camera: t("stage.cameraHere") }, (id) => nameOf(id).text)),
    [timeline, playing, marked, scene.steps, canEdit, t, nameOf],
  );
  if (shown === null) return null;
  const memory = shown.memory;
  const memoryName = memory === null ? "" : isObject(memory.step?.data) && typeof memory.step.data.name === "string" ? memory.step.data.name.trim() : "";
  const shotOf = (camera: StageCamera | null): StageShot | null =>
    camera === null ? null : { center: camera.at, frame: { width: GAME_PICTURE.width / camera.zoom, height: GAME_PICTURE.height / camera.zoom }, ...(shown.shake === null ? {} : { shake: shown.shake }) };
  const [moving, cut] = [shotOf(shown.camera), shotOf(shown.cut)];
  const onMark = (event: StageMarkEvent): void => {
    if (event.type !== "drop" || marked === null || shown.map === null) return;
    edit(spotOf(marked, event.to, shown.map));
  };
  const stage: MapStageProps | null =
    shown.map === null
      ? null
      : { map: shown.map, label: t("stage.picture"), height, playing, state: { variant: shown.variant }, figures: () => figures, shot: (frame) => (frame.reducedMotion ? cut : moving), shotLabel: t("stage.backToScene"), marks, onMark };
  const empty = (words: string): ReactElement => (
    <div className="flex h-full items-center justify-center bg-muted px-6 text-center">
      <p className="text-ui max-w-prose text-text-secondary">{words}</p>
    </div>
  );
  return (
    <div className={cn("flex flex-[2] flex-col gap-2", props.size === "narrow" ? "px-3 pt-2" : "px-4 pt-3")}>
      <div
        className={cn("relative flex flex-1 flex-col", props.size === "narrow" ? "min-h-28" : "min-h-40", "overflow-hidden rounded-md border border-border", memory === null ? null : "m-1 outline outline-1 outline-offset-[3px] outline-border")}
        role="group"
        aria-label={t("stage.picture")}
      >
        {memory === null ? null : (
          <p className="text-caption flex shrink-0 items-center gap-2 border-b border-border bg-card px-3 py-1.5 text-foreground">
            <Hourglass aria-hidden className="size-4 shrink-0 text-text-secondary" />
            {memoryName === "" ? t("stage.memory") : t("stage.memoryNamed", { name: memoryName })}
          </p>
        )}
        <div ref={box} className="relative min-h-0 flex-1">
          {stage === null ? empty(t("stage.noMap")) : <ProvidedOutlet slot="core.map/stage@1" props={stage} absent={empty(t("stage.mapOff"))} />}
          {overlay === null ? null : <OverlayLayer overlay={overlay} />}
        </div>
        <p aria-live="polite" className="sr-only">
          {(overlay?.told ?? []).map((word) => t(TOLD[word])).join(" ")}
        </p>
      </div>
    </div>
  );
}
