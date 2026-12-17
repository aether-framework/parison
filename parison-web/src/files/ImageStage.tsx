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
 * The stage of a file's tab: an image at a zoom the person chooses, pixels kept sharp when it is enlarged, and two
 * revisions compared side by side or under a swipe.
 *
 * @packageDocumentation
 */

import { IconButton } from "@parison/ui";
import { Maximize2, ZoomIn, ZoomOut } from "lucide-react";
import { useLayoutEffect, useRef, useState, type CSSProperties, type KeyboardEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

/** The zoom steps, as factors of the image's own pixels. */
export const ZOOM_STEPS: readonly number[] = [0.125, 0.25, 0.5, 0.75, 1, 2, 3, 4, 6, 8, 12, 16, 24, 32];

/** The largest factor "fit" enlarges a small image to. */
const FIT_LIMIT = 16;

/** The room kept around the image inside the stage, in CSS pixels per side. */
const STAGE_PADDING = 24;

/** The room between two images shown side by side, in CSS pixels. */
const SIDE_GAP = 24;

/** One image the stage shows. */
export interface StageImage {
  /** Its address. */
  readonly src: string;
  /** What it is, for its caption and for assistive technology, such as "Revision 2". */
  readonly label: string;
  /** Its width in pixels. */
  readonly width: number;
  /** Its height in pixels. */
  readonly height: number;
}

/** How two images are compared. */
export type CompareMode = "side" | "swipe";

/**
 * Returns the factor that fits an image into a room: below 1 for an image larger than the room, else the largest whole
 * factor up to {@link FIT_LIMIT}, so small pixel art is enlarged without blurring.
 *
 * @example
 * ```ts
 * fitZoom(16, 16, 400, 300); // 16
 * fitZoom(2048, 1024, 800, 600); // 0.390625
 * ```
 *
 * @param width - the image's width
 * @param height - the image's height
 * @param roomWidth - the room's width
 * @param roomHeight - the room's height
 * @returns the factor
 */
export function fitZoom(width: number, height: number, roomWidth: number, roomHeight: number): number {
  if (width <= 0 || height <= 0 || roomWidth <= 0 || roomHeight <= 0) {
    return 1;
  }
  const exact = Math.min(roomWidth / width, roomHeight / height);
  return exact >= 1 ? Math.max(1, Math.min(FIT_LIMIT, Math.floor(exact))) : exact;
}

/**
 * Returns the next zoom step from a factor.
 *
 * @param zoom - the current factor
 * @param direction - `1` to zoom in, `-1` to zoom out
 * @returns the next step, or the last one in that direction
 */
export function nextZoom(zoom: number, direction: 1 | -1): number {
  if (direction > 0) {
    return ZOOM_STEPS.find((step) => step > zoom + 1e-9) ?? ZOOM_STEPS[ZOOM_STEPS.length - 1] ?? zoom;
  }
  return [...ZOOM_STEPS].reverse().find((step) => step < zoom - 1e-9) ?? ZOOM_STEPS[0] ?? zoom;
}

/**
 * Returns how an image is drawn at a factor: sharp pixels when enlarged, the browser's smoothing when reduced.
 *
 * @param zoom - the factor
 * @param width - the image's width
 * @param height - the image's height
 * @returns the style
 */
function imageStyle(zoom: number, width: number, height: number): CSSProperties {
  return { width: width * zoom, height: height * zoom, imageRendering: zoom > 1 ? "pixelated" : "auto", maxWidth: "none" };
}

/** The properties of {@link ImageStage}. */
export interface ImageStageProps {
  /** The image, or the two images to compare: the earlier first. */
  readonly images: readonly [StageImage] | readonly [StageImage, StageImage];
  /** How two images are compared; ignored for one. */
  readonly compare: CompareMode;
  /** The file's name, which names the stage. */
  readonly name: string;
}

/**
 * Shows an image, or two revisions of it, at a zoom the person controls.
 *
 * @remarks
 * The stage opens fitting the image into the room; a small image is enlarged by a whole factor, so pixel art stays
 * sharp. The buttons and the keys `+`, `-`, `0` (fit) and `1` (actual size) on the focused stage change the zoom. An
 * enlarged image is drawn with sharp pixels, a reduced one with the browser's smoothing.
 *
 * Two images stand side by side, each with its caption, or one above the other under a swipe that a slider moves, by
 * pointer or by the arrow keys: the swipe has no drag that a keyboard cannot do. The zoom applies to both.
 *
 * @param props - the images, how to compare them, and the file's name
 * @returns the stage
 */
export function ImageStage({ images, compare, name }: ImageStageProps): ReactElement {
  const { t, i18n } = useTranslation();
  const room = useRef<HTMLDivElement>(null);
  const [size, setSize] = useState<{ readonly width: number; readonly height: number } | null>(null);
  /** The zoom the person chose, for the shape it was chosen for; a new shape fits again. */
  const [choice, setChoice] = useState<{ readonly shape: string; readonly zoom: number } | null>(null);
  const [swipe, setSwipe] = useState(50);
  const [first, second] = images;
  const sideBySide = second !== undefined && compare === "side";
  const width = second === undefined ? first.width : sideBySide ? first.width + second.width : Math.max(first.width, second.width);
  const height = second === undefined ? first.height : Math.max(first.height, second.height);

  useLayoutEffect(() => {
    const element = room.current;
    if (element === null) {
      return undefined;
    }
    const measure = (): void => setSize({ width: element.clientWidth, height: element.clientHeight });
    measure();
    if (typeof ResizeObserver === "undefined") {
      return undefined;
    }
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);
  // A new image or a new way to compare fits again.
  const shape = `${String(width)}x${String(height)}:${compare}:${String(images.length)}`;
  const chosen = choice?.shape === shape ? choice.zoom : null;
  const setChosen = (zoom: number | null): void => setChoice(zoom === null ? null : { shape, zoom });

  const roomWidth = Math.max(0, (size?.width ?? 0) - 2 * STAGE_PADDING - (sideBySide ? SIDE_GAP : 0));
  const roomHeight = Math.max(0, (size?.height ?? 0) - 2 * STAGE_PADDING - (second === undefined ? 0 : 24));
  const fit = fitZoom(width, height, roomWidth, roomHeight);
  const zoom = chosen ?? fit;
  const percent = new Intl.NumberFormat(i18n.language, { maximumFractionDigits: zoom < 1 ? 1 : 0 }).format(zoom * 100);

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {
    if (event.ctrlKey || event.metaKey || event.altKey) {
      return;
    }
    if (event.key === "+" || event.key === "=") {
      setChosen(nextZoom(zoom, 1));
    } else if (event.key === "-") {
      setChosen(nextZoom(zoom, -1));
    } else if (event.key === "0") {
      setChosen(null);
    } else if (event.key === "1") {
      setChosen(1);
    } else {
      return;
    }
    event.preventDefault();
  };

  return (
    <div className="flex min-h-0 min-w-0 flex-1 flex-col">
      <div className="flex h-9 shrink-0 items-center gap-1 border-b border-border/70 px-2">
        <IconButton label={t("files.view.zoomOut")} icon={<ZoomOut />} tooltip onClick={() => setChosen(nextZoom(zoom, -1))} disabled={zoom <= (ZOOM_STEPS[0] ?? 0)} />
        <button
          type="button"
          onClick={() => setChosen(chosen === 1 ? null : 1)}
          title={chosen === 1 ? t("files.view.fit") : t("files.view.actualSize")}
          className="figures h-7 min-w-14 rounded-[7px] px-1.5 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
        >
          <span className="sr-only">{t("files.view.zoomIs")} </span>
          {percent} %
        </button>
        <IconButton label={t("files.view.zoomIn")} icon={<ZoomIn />} tooltip onClick={() => setChosen(nextZoom(zoom, 1))} disabled={zoom >= (ZOOM_STEPS[ZOOM_STEPS.length - 1] ?? Infinity)} />
        <IconButton label={t("files.view.fit")} icon={<Maximize2 />} tooltip onClick={() => setChosen(null)} disabled={chosen === null} />
        <p className="ms-auto hidden truncate text-caption text-muted-foreground sm:block">{t("files.view.zoomKeys")}</p>
      </div>
      <div
        ref={room}
        tabIndex={0}
        role="group"
        aria-label={t("files.view.stage", { name, zoom: `${percent} %` })}
        onKeyDown={onKeyDown}
        data-file-stage=""
        className="file-stage relative min-h-0 flex-1 overflow-auto outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
      >
        <div className="flex min-h-full min-w-full w-max items-center justify-center" style={{ padding: STAGE_PADDING }}>
          {second === undefined ? (
            <img src={first.src} alt={first.label} draggable={false} className="checkered block" style={imageStyle(zoom, first.width, first.height)} />
          ) : sideBySide ? (
            <div className="flex items-start" style={{ gap: SIDE_GAP }}>
              {[first, second].map((image) => (
                <figure key={image.src} className="flex flex-col gap-1.5">
                  <img src={image.src} alt={image.label} draggable={false} className="checkered block" style={imageStyle(zoom, image.width, image.height)} />
                  <figcaption className="text-caption text-text-secondary">{image.label}</figcaption>
                </figure>
              ))}
            </div>
          ) : (
            <figure className="flex flex-col gap-1.5">
              <div className="checkered relative" style={{ width: width * zoom, height: height * zoom }}>
                <img src={second.src} alt={second.label} draggable={false} className="absolute top-0 left-0 block" style={imageStyle(zoom, second.width, second.height)} />
                <img
                  src={first.src}
                  alt={first.label}
                  draggable={false}
                  className="absolute top-0 left-0 block"
                  style={{ ...imageStyle(zoom, first.width, first.height), clipPath: `inset(0 ${String(Math.max(0, 100 - (swipe * width) / Math.max(1, first.width)))}% 0 0)` }}
                />
                <span aria-hidden className="pointer-events-none absolute top-0 bottom-0 w-1 -translate-x-1/2 border-x border-background bg-foreground" style={{ left: `${String(swipe)}%` }} />
              </div>
              <figcaption className="flex justify-between gap-4 text-caption text-text-secondary">
                <span>{first.label}</span>
                <span>{second.label}</span>
              </figcaption>
            </figure>
          )}
        </div>
      </div>
      {second !== undefined && !sideBySide ? (
        <div className="flex h-10 shrink-0 items-center gap-3 border-t border-border/70 px-3">
          <span className="shrink-0 text-caption text-text-secondary">{first.label}</span>
          <input
            type="range"
            min={0}
            max={100}
            step={1}
            value={swipe}
            onChange={(event) => setSwipe(Number(event.currentTarget.value))}
            aria-label={t("files.view.swipe")}
            aria-valuetext={t("files.view.swipeValue", { first: first.label, second: second.label, percent: swipe })}
            className="file-swipe min-w-0 flex-1"
          />
          <span className="shrink-0 text-caption text-text-secondary">{second.label}</span>
        </div>
      ) : null}
    </div>
  );
}
