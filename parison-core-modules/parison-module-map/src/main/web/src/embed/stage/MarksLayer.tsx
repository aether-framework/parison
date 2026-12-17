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
 * The marks of an embedded stage: handles over the map, each a button.
 *
 * @packageDocumentation
 */

import { useId, useLayoutEffect, useMemo, useRef, useSyncExternalStore } from "react";
import type { PointerEvent as ReactPointerEvent, ReactElement, RefObject } from "react";

import { messages } from "../../messages.ts";
import type { WorldPoint } from "../../render/geometry.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import type { MapStageMarkProps, StageMark } from "../../stage-api/marks.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import { useNearPlaces } from "../places.ts";
import type { CameraLead } from "./cameraLead.ts";
import { isPoint } from "./cameraShot.ts";
import { useMarksInput } from "./marksInput.ts";
import type { StageRevision } from "./useStageHead.ts";

/** How near the stage's sides a mark's words are set to one side of it, in CSS pixels: half the widest words. */
const SIDE = 92;

/** How near the stage's top a mark's words go below it. */
const TOP = 48;

/** Half the button a finger takes and a little air: how near an edge a mark's words must step back from it. */
const RIM = 24;

/**
 * Takes a mark with a press elsewhere than on its button.
 *
 * @param event - the press
 * @param id - the mark's id
 * @param foot - where the figure stands in the map's pixels, from where the drag measures; the mark's point when omitted
 */
export type TakeMark = (event: ReactPointerEvent<HTMLElement>, id: string, foot?: WorldPoint) => void;

/** The properties of {@link MarksLayer}. */
export interface MarksLayerProps extends Pick<MapStageMarkProps, "onMark" | "places"> {
  /** The stage. */
  readonly stage: MapStage;
  /** Who leads the stage's camera. */
  readonly lead: CameraLead;
  /** The stage's box. */
  readonly boxRef: RefObject<HTMLElement | null>;
  /** The map. */
  readonly map: string;
  /** The revision of the map the stage shows. */
  readonly revision: StageRevision;
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The marks, as {@link usableMarks} returns them. */
  readonly marks: readonly StageMark[];
  /** Gets what takes a mark by the picture of its figure; `null` while there are no marks. */
  readonly takeRef: RefObject<TakeMark | null>;
}

/** No marks, one array for every render. */
const NO_MARKS: readonly StageMark[] = Object.freeze([]);

/**
 * Returns the marks that can be shown: the first of several with one id, and none without a real point.
 *
 * @param marks - the embedder's marks
 * @returns the marks, in the same order
 */
export function usableMarks(marks: readonly StageMark[] | undefined): readonly StageMark[] {
  if (marks === undefined || marks.length === 0) {
    return NO_MARKS;
  }
  const seen = new Set<string>();
  return marks.filter((mark) => {
    const usable = isPoint(mark.at) && !seen.has(mark.id);
    seen.add(mark.id);
    return usable;
  });
}

/**
 * Draws the shape of a mark. The kinds differ in outline, not in color alone.
 *
 * @param props - the kind and whether the mark is selected or held
 * @returns the shape
 */
function MarkShape({ kind, strong }: { readonly kind: NonNullable<StageMark["kind"]>; readonly strong: boolean }): ReactElement {
  const outline = kind === "target" ? <circle cx="12" cy="12" r="7" /> : kind === "via" ? <path d="M12 6.5 17.5 12 12 17.5 6.5 12Z" /> : <path d="M8.5 5.5h7a3 3 0 0 1 3 3v7a3 3 0 0 1-3 3h-7a3 3 0 0 1-3-3v-7a3 3 0 0 1 3-3Z" />;
  return (
    <svg viewBox="0 0 24 24" aria-hidden className="size-6" strokeLinejoin="round">
      <g className="fill-card stroke-card" strokeWidth="5">
        {outline}
      </g>
      <g className={strong ? "fill-primary stroke-primary" : "fill-card stroke-foreground"} strokeWidth="2">
        {outline}
      </g>
      <g className={strong ? "fill-primary-foreground" : "fill-foreground"}>{kind === "target" ? <circle cx="12" cy="12" r="2.5" /> : kind === "start" ? <path d="M10 8.5v7l5.5-3.5Z" /> : null}</g>
    </svg>
  );
}

/**
 * The marks of a stage.
 *
 * @remarks
 * The buttons follow the camera without React: they are set to their place after each render and whenever the camera
 * changes, in the frame that draws the map. A mark out of view keeps its button for the keyboard, which brings it back.
 *
 * @param props - the stage, the map and the marks
 * @returns the layer
 */
export function MarksLayer(props: MarksLayerProps): ReactElement {
  const t = messages.useT();
  const { stage, lead, boxRef, map, revision, geometry, onMark, places, takeRef } = props;
  const heard = onMark !== undefined;
  const marks = useMemo(() => props.marks.map((mark) => ({ ...mark, movable: heard && mark.movable === true })), [props.marks, heard]);
  const layerRef = useRef<HTMLDivElement | null>(null);
  const buttons = useRef(new Map<string, HTMLElement>());
  const keysId = useId();
  const freeId = useId();
  const placesNow = useNearPlaces(stage, map, revision, places, marks.some((mark) => mark.movable && mark.snap === "place"));
  const { hold, said, whereOf, take, handlersOf } = useMarksInput({ stage, lead, boxRef, geometry, marks, buttons, placesNow, onMark });
  const held = useSyncExternalStore(hold.subscribe, hold.held);

  useLayoutEffect(() => {
    takeRef.current = take;
    return () => {
      takeRef.current = null;
    };
  });

  useLayoutEffect(() => {
    const place = (): void => {
      const layer = layerRef.current;
      const { camera, viewSize } = stage;
      if (layer === null) {
        return;
      }
      layer.style.visibility = camera === null ? "hidden" : "";
      if (camera === null) {
        return;
      }
      const now = hold.held();
      for (const mark of marks) {
        const button = buttons.current.get(mark.id);
        if (button !== undefined) {
          const at: WorldPoint = now?.id === mark.id && now.stop !== null ? now.stop.to.at : mark.at;
          const x = Math.round((at.x - camera.x) * camera.zoom);
          const y = Math.round((at.y - camera.y) * camera.zoom);
          const inX = Math.min(viewSize.width, Math.max(0, x));
          const inY = Math.min(viewSize.height, Math.max(0, y));
          button.style.translate = `${String(inX)}px ${String(inY)}px`;
          button.dataset.away = String(Math.hypot(x - inX, y - inY) > 14);
          button.dataset.side = inX < SIDE ? "right" : inX > viewSize.width - SIDE ? "left" : "middle";
          button.style.setProperty("--rim", `${String(Math.max(0, RIM - Math.min(inX, viewSize.width - inX)))}px`);
          button.dataset.words = inY < TOP ? "below" : "above";
        }
      }
    };
    place();
    const stop = stage.subscribeCamera(place);
    const layer = layerRef.current;
    let frame = 0;
    // The stage takes its new size in the same round, so the marks look at it in the next frame.
    const sizes =
      typeof ResizeObserver === "undefined"
        ? null
        : new ResizeObserver(() => {
            cancelAnimationFrame(frame);
            frame = requestAnimationFrame(place);
          });
    if (layer !== null) {
      sizes?.observe(layer);
    }
    return () => {
      stop();
      sizes?.disconnect();
      cancelAnimationFrame(frame);
    };
  }, [stage, hold, marks, held]);

  return (
    <div ref={layerRef} role="application" aria-label={t("extend.stage.marks")} className="pointer-events-none absolute inset-0 overflow-clip" data-stage-marks>
      {marks.map((mark) => {
        const mine = held?.id === mark.id ? held : null;
        const moving = mine !== null && mine.stop !== null;
        const strong = mark.selected === true || moving;
        return (
          <button
            key={mark.id}
            ref={(element) => {
              if (element === null) {
                buttons.current.delete(mark.id);
              } else {
                buttons.current.set(mark.id, element);
              }
            }}
            type="button"
            aria-label={mark.label}
            aria-pressed={mark.selected === true}
            aria-describedby={mark.movable ? (mark.snap === "none" ? freeId : keysId) : undefined}
            data-mark={mark.id}
            data-moving={moving}
            {...handlersOf(mark)}
            className={`group pointer-events-auto absolute -top-3.5 -left-3.5 flex size-7 touch-none items-center justify-center rounded-full outline-none select-none hover:z-20 focus-visible:z-20 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-1 focus-visible:ring-offset-card data-[away=true]:pointer-events-none data-[away=true]:opacity-0 pointer-coarse:-top-5 pointer-coarse:-left-5 pointer-coarse:size-10 ${mark.movable ? (moving ? "cursor-grabbing" : "cursor-grab") : "cursor-pointer"} ${moving ? "z-30" : strong ? "z-10" : ""}`}
          >
            <MarkShape kind={mark.kind ?? "target"} strong={strong} />
            <span
              aria-hidden
              className={`pointer-events-none absolute w-max max-w-44 truncate rounded-md border border-border bg-card px-1.5 py-0.5 text-caption text-foreground group-data-[side=left]:right-(--rim) group-data-[side=middle]:left-1/2 group-data-[side=middle]:-translate-x-1/2 group-data-[side=right]:left-(--rim) group-data-[words=above]:bottom-full group-data-[words=above]:mb-0.5 group-data-[words=below]:top-full group-data-[words=below]:mt-0.5 ${strong ? "" : "hidden group-hover:block group-focus-visible:block"}`}
            >
              {mine === null || mine.stop === null ? mark.label : whereOf(mine.stop, mark)}
            </span>
          </button>
        );
      })}
      <p id={keysId} className="sr-only">
        {t("extend.stage.markKeys")}
      </p>
      <p id={freeId} className="sr-only">
        {t("extend.stage.markKeysFree")}
      </p>
      <div aria-live="polite" className="sr-only">
        {said}
      </div>
    </div>
  );
}
