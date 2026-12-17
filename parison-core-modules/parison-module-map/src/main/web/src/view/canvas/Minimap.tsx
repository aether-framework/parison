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
 * The overview of a map: a small plate over the canvas with the map's outline, what the view has shown of it, and a
 * frame where the view is now.
 *
 * @remarks
 * The overview is the whole map, drawn by the view's own renderer from the far level it bakes in the background (the
 * cells of a map of usual size are loaded whole for it), at most about once a second while something changes and
 * never during a pan. It costs one small frame, never a second renderer, which would double the work of a browser
 * without a graphics card. The plate is opaque, never blurred glass over a canvas that redraws, and steps aside while
 * the whole map is in view.
 *
 * @packageDocumentation
 */

import { useViewState } from "@parison/module-sdk";
import { IconButton } from "@parison/ui";
import { Map as MapIcon, Minimize2 } from "lucide-react";
import { useEffect, useMemo, useRef } from "react";
import type { PointerEvent as ReactPointerEvent, ReactElement } from "react";

import { messages } from "../../messages.ts";
import type { Context2D } from "../../render/surface.ts";
import { pointIn } from "./pointer.ts";
import { useMapView } from "../context.ts";

/** The widest the plate gets, in CSS pixels. */
const PLATE_WIDTH = 184;

/** The tallest the plate gets. */
const PLATE_HEIGHT = 132;

/** How often the plate draws the whole map at most, in milliseconds. */
const OVERVIEW_EVERY = 1200;

/**
 * The overview plate.
 *
 * @returns the plate, or nothing for an infinite map
 */
export function Minimap(): ReactElement | null {
  const t = messages.useT();
  const { stage, head, geometry, content } = useMapView();
  const [open, setOpen] = useViewState("minimap", true);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const frameRef = useRef<HTMLDivElement | null>(null);
  const bounds = useMemo(() => geometry.pixelBounds(), [geometry]);
  const size = useMemo(() => {
    if (bounds === null || bounds.width <= 0 || bounds.height <= 0) {
      return null;
    }
    const scale = Math.min(PLATE_WIDTH / bounds.width, PLATE_HEIGHT / bounds.height);
    return { width: Math.max(24, Math.round(bounds.width * scale)), height: Math.max(24, Math.round(bounds.height * scale)), scale };
  }, [bounds]);

  // The frame of the view follows the camera without React.
  useEffect(() => {
    const frame = frameRef.current;
    if (frame === null || size === null || bounds === null || !open) {
      return undefined;
    }
    const place = (): void => {
      const rect = stage.visibleRect();
      if (rect === null) {
        return;
      }
      const left = Math.max(0, (rect.x - bounds.x) * size.scale);
      const top = Math.max(0, (rect.y - bounds.y) * size.scale);
      const right = Math.min(size.width, (rect.x + rect.width - bounds.x) * size.scale);
      const bottom = Math.min(size.height, (rect.y + rect.height - bounds.y) * size.scale);
      frame.style.transform = `translate(${String(left)}px, ${String(top)}px)`;
      frame.style.width = `${String(Math.max(2, right - left))}px`;
      frame.style.height = `${String(Math.max(2, bottom - top))}px`;
      // While the whole map is in view the overview would only repeat it; the plate steps aside, still copying.
      const whole = rect.x <= bounds.x && rect.y <= bounds.y && rect.x + rect.width >= bounds.x + bounds.width && rect.y + rect.height >= bounds.y + bounds.height;
      const plate = frame.closest<HTMLElement>("[data-minimap]");
      if (plate !== null) {
        plate.style.visibility = whole ? "hidden" : "";
      }
    };
    place();
    return stage.subscribeCamera(place);
  }, [stage, size, bounds, open]);

  // The plate draws the whole map from the renderer's far level while the view rests: again until every image of it
  // was there, then after the view's content changed, at most every OVERVIEW_EVERY milliseconds.
  useEffect(() => {
    const canvas = canvasRef.current;
    if (canvas === null || size === null || bounds === null || !open) {
      return undefined;
    }
    const ratio = window.devicePixelRatio || 1;
    canvas.width = Math.round(size.width * ratio);
    canvas.height = Math.round(size.height * ratio);
    const context = canvas.getContext("2d");
    if (context === null) {
      return undefined;
    }
    let complete = false;
    let timer: ReturnType<typeof setTimeout> | null = null;
    const draw = (): void => {
      timer = null;
      complete = stage.drawOverview(context as unknown as Context2D, { width: size.width, height: size.height }, ratio);
      if (!complete) {
        schedule();
      }
    };
    const schedule = (): void => {
      if (timer === null) {
        timer = setTimeout(draw, OVERVIEW_EVERY);
      }
    };
    schedule();
    const stop = stage.subscribeComplete(() => {
      if (!complete) {
        schedule();
      }
    });
    const stopContent = content.subscribe(() => {
      complete = false;
      schedule();
    });
    return () => {
      stop();
      stopContent();
      if (timer !== null) {
        clearTimeout(timer);
      }
    };
  }, [stage, content, size, bounds, open]);

  if (size === null || head.infinite) {
    return null;
  }

  const moveTo = (event: ReactPointerEvent<HTMLDivElement>): void => {
    const point = pointIn(event.currentTarget, event.clientX, event.clientY);
    stage.centerOn({ x: (bounds?.x ?? 0) + point.x / size.scale, y: (bounds?.y ?? 0) + point.y / size.scale });
  };

  if (!open) {
    return (
      <div className="absolute end-3 bottom-3 rounded-[10px] border border-border bg-card shadow-[0_8px_20px_-12px_rgb(0_0_0/0.5)]">
        <IconButton label={t("minimap.show")} icon={<MapIcon />} tooltip onClick={() => setOpen(true)} />
      </div>
    );
  }

  return (
    <div
      role="group"
      data-minimap=""
      aria-label={t("minimap.label")}
      className="absolute end-3 bottom-3 flex flex-col gap-1 rounded-[10px] border border-border bg-card p-1.5 shadow-[0_8px_20px_-12px_rgb(0_0_0/0.5)]"
    >
      <div className="flex items-center justify-between gap-2 ps-1">
        <span className="text-caption text-text-secondary">{t("minimap.label")}</span>
        <IconButton label={t("minimap.hide")} icon={<Minimize2 />} tooltip className="size-6" onClick={() => setOpen(false)} />
      </div>
      <div
        title={t("minimap.hint")}
        className="relative cursor-crosshair overflow-hidden rounded-[6px] bg-muted touch-none"
        style={{ width: size.width, height: size.height }}
        onPointerDown={(event) => {
          event.currentTarget.setPointerCapture?.(event.pointerId);
          moveTo(event);
        }}
        onPointerMove={(event) => {
          if (event.buttons === 1) {
            moveTo(event);
          }
        }}
      >
        <canvas ref={canvasRef} aria-hidden className="absolute inset-0 block size-full" />
        <div ref={frameRef} aria-hidden className="pointer-events-none absolute top-0 left-0 rounded-[2px] border-2 border-primary shadow-[0_0_0_1px_var(--background)]" />
      </div>
    </div>
  );
}
