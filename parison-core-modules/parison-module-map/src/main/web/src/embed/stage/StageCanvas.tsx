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
 * The canvas of an embedded stage with everything on it, once the map's head is read.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useId, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { MapStageProps } from "../../api.ts";
import { messages } from "../../messages.ts";
import { BROWSER_STAGE, MapStage } from "../../view/canvas/stage.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { TilesetSource } from "../../view/sources.tsx";
import type { PartsProgress } from "../partsLoader.ts";
import { CameraControls, CameraPlate } from "./CameraControls.tsx";
import { MarksLayer, usableMarks } from "./MarksLayer.tsx";
import { StageNote } from "./StageNote.tsx";
import { useFigureHandles } from "./useFigureHandles.ts";
import { useStageCamera } from "./useStageCamera.ts";
import { useStageDrawing } from "./useStageDrawing.ts";
import type { StageRevision } from "./useStageHead.ts";
import { useStageInput } from "./useStageInput.ts";
import { useStageLife } from "./useStageLife.ts";
import { useStageParts } from "./useStageParts.ts";
import { useStageScene } from "./useStageScene.ts";
import { useStageShown } from "./useStageShown.ts";
import { useStageAsked, useStageShows } from "./useStageState.ts";

/** The properties of {@link StageCanvas}. */
export interface StageCanvasProps {
  /** The newest revision of the map. */
  readonly revision: StageRevision;
  /** The embedder's properties; the map stays the same for as long as the component lives. */
  readonly props: MapStageProps;
}

/**
 * Tells whether everything in view that will come is there; what can't be read never will.
 *
 * @param progress - how far the parts are
 * @returns `true` when nothing is waited for
 */
function isThere(progress: PartsProgress): boolean {
  return progress === "read" || progress === "unreadable";
}

/**
 * The stage's canvas, once the head is read.
 *
 * @param props - the map's newest revision and the embedder's properties
 * @returns the canvas
 */
export function StageCanvas(props: StageCanvasProps): ReactElement {
  const t = messages.useT();
  const { map, label, interactive = "pan" } = props.props;
  const asked = useStageAsked(props.props.layers, props.props.state);
  const env = useContext(StageEnvironmentContext) ?? BROWSER_STAGE;
  const [stage] = useState(() => new MapStage(env));
  const boxRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const marksRef = useRef<SVGSVGElement | null>(null);
  const keysId = useId();
  const parts = useStageParts(stage, map, props.revision, asked);
  const shows = useStageShows(parts, asked);
  const scene = useStageScene(stage, parts, shows.look);
  const { sources, reported } = useStageDrawing(stage, map, parts.shown, shows, asked, props.props);
  const { lead, less, plays, setPlays } = useStageCamera(stage, boxRef, props.props, scene);
  const lost = useStageLife(stage, { box: boxRef, canvas: canvasRef, marks: marksRef });
  const { said, handlers } = useStageInput(stage, lead, boxRef, scene.geometry, parts.content, props.props);

  const { progress, progressNow, shown, incoming } = parts;
  const live = useCallback(() => isThere(progressNow()), [progressNow]);
  // What this revision lacks may be in the one on its way.
  const whole = shown === incoming || shows.look.problems.length === 0;
  useStageShown(stage, { key: asked.key, ready: isThere(progress) && scene.ready && whole, live, reported }, props.props.onShown);

  const active = interactive !== "none";
  const marks = useMemo(() => usableMarks(props.props.marks), [props.props.marks]);
  const { takeRef, over, press, hover, onMouseDown } = useFigureHandles(stage, boxRef, marks, props.props.onMark !== undefined);
  return (
    <>
      <div
        ref={boxRef}
        role={active ? "application" : marks.length > 0 ? "group" : "img"}
        aria-roledescription={t("extend.stage.roleDescription")}
        aria-label={label}
        aria-describedby={active ? keysId : undefined}
        tabIndex={active ? 0 : undefined}
        onContextMenu={(event) => event.preventDefault()}
        {...handlers}
        onMouseDown={onMouseDown}
        onPointerDown={(event) => {
          if (!press(event)) {
            handlers.onPointerDown(event);
          }
        }}
        onPointerMove={(event) => {
          hover(event);
          handlers.onPointerMove(event);
        }}
        className="absolute inset-0 touch-none outline-none select-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
        style={{ cursor: over === "movable" ? "grab" : over === "selectable" ? "pointer" : interactive === "pick" ? "pointer" : interactive === "pan" ? "grab" : "default" }}
      >
        {scene.tilesetIds.map((id) => (
          <TilesetSource key={id} documentId={id} onTileset={scene.onTileset} />
        ))}
        {sources}
        <canvas ref={canvasRef} aria-hidden className="absolute inset-0 block size-full" />
        {props.props.shot === undefined ? null : <CameraPlate lead={lead} />}
        <svg ref={marksRef} aria-hidden className="pointer-events-none absolute inset-0 size-full overflow-visible" />
        {marks.length > 0 ? (
          <MarksLayer stage={stage} lead={lead} boxRef={boxRef} map={map} revision={parts.shown} geometry={scene.geometry} marks={marks} takeRef={takeRef} onMark={props.props.onMark} places={props.props.places} />
        ) : null}
        <div role="status" className={lost ? "absolute inset-0 flex items-center justify-center bg-muted px-4 text-center text-ui text-text-secondary" : "sr-only"}>
          {lost ? t("extend.stage.lost") : null}
        </div>
        {active ? (
          <p id={keysId} className="sr-only">
            {interactive === "pick" ? t("extend.stage.pickKeys") : t("extend.stage.keys")}
          </p>
        ) : null}
        <div aria-live="polite" className="sr-only">
          {said}
        </div>
      </div>
      <StageNote progress={progress} />
      {props.props.shot === undefined ? null : (
        <CameraControls lead={lead} label={props.props.shotLabel} less={less} plays={plays} onPlays={setPlays} onReturned={() => boxRef.current?.focus({ preventScroll: true })} />
      )}
    </>
  );
}
