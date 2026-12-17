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
 * The world view (`core.map:world`), read only: the world's maps laid out at their places, with the same maps as a
 * list beside them.
 *
 * @remarks
 * The layout moves like a map: dragging pans, the wheel zooms about the pointer, the arrow keys, `+`, `−` and `0` do
 * the same from the keyboard. A click that did not move opens the map under it; a drag never does. Only the maps in
 * view are laid out, at screen positions, so a world with far-flung coordinates never asks for a huge page.
 *
 * A map's size comes from the world file when it writes one, as Starely's does; otherwise from the map's head, read
 * with the page's shared reads of the module's documents (heads only, never cells). A map whose document is not in
 * the project is named and cannot be opened.
 *
 * @packageDocumentation
 */

import { openDocument, useDocument, useModuleDocuments, useProjectWork, useViewState } from "@parison/module-sdk";
import { IconButton } from "@parison/ui";
import { Maximize, Minus, Plus } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import { MAP, MODULE_ID, WORLD } from "../documents.ts";
import { readHead, readWorld } from "../model/head.ts";
import { humanize } from "../model/objects.ts";
import { gridShapeOf } from "../model/scene.ts";
import type { WorldMapJson } from "../model/head.ts";
import { messages } from "../messages.ts";
import { MapGeometry } from "../render/orientation.ts";
import { clampZoom, stepZoom, wheelStep, wheelZoom, zoomPercent } from "../view/canvas/camera.ts";
import "../module.css";

/** A map of the world with its size. */
interface PlacedMap {
  /** The map as the world places it. */
  readonly map: WorldMapJson;
  /** The name people read: the file's name without folder and extension. */
  readonly name: string;
  /** The width in pixels, 0 while unknown. */
  readonly width: number;
  /** The height in pixels, 0 while unknown. */
  readonly height: number;
}

/** The size a map of unknown size is drawn with until its head is read. */
const UNKNOWN_SIZE = 256;

/**
 * Returns the name of a map file without its folders and extension.
 *
 * @param fileName - the path as the world writes it
 * @returns the name
 */
export function mapName(fileName: string): string {
  return (fileName.split("/").pop() ?? fileName).replace(/\.tmx$/i, "");
}

/**
 * Returns the part of each name that tells maps apart in a small tile: the names without the prefix they share up to
 * a separator, so the chunks of a world named `town_0_0`, `town_0_1` read `0_0` and `0_1`. A name the prefix would
 * empty keeps its whole text.
 *
 * @param names - the names
 * @returns the short names, in the same order
 */
export function shortNames(names: readonly string[]): string[] {
  if (names.length < 2) {
    return [...names];
  }
  let prefix = names[0] ?? "";
  for (const name of names) {
    while (!name.startsWith(prefix)) {
      prefix = prefix.slice(0, -1);
    }
  }
  const cut = Math.max(prefix.lastIndexOf("_"), prefix.lastIndexOf("-"), prefix.lastIndexOf(" "), prefix.lastIndexOf("."));
  const shared = cut < 0 ? "" : prefix.slice(0, cut + 1);
  return names.map((name) => (shared !== "" && name.length > shared.length ? name.slice(shared.length) : name));
}

/**
 * Returns the size of each map document the project has, read from the maps' heads alone and shared with every other
 * reader of the page, or nothing while the reads run.
 *
 * @param needed - whether any map of the world lacks a size in the world file
 * @returns the sizes by document id
 */
function useHeadSizes(needed: boolean): ReadonlyMap<string, { readonly width: number; readonly height: number }> {
  const maps = useModuleDocuments(MAP);
  return useMemo(() => {
    const out = new Map<string, { width: number; height: number }>();
    if (!needed) {
      return out;
    }
    for (const entry of maps.documents) {
      const head = readHead(typeof entry.content === "object" && entry.content !== null ? (entry.content as { head?: unknown }).head : undefined);
      const bounds = head === null ? null : new MapGeometry(gridShapeOf(head)).pixelBounds();
      if (bounds !== null) {
        out.set(entry.id, { width: bounds.width, height: bounds.height });
      }
    }
    return out;
  }, [maps.documents, needed]);
}

/** How far a pointer moves before a press counts as a drag, in CSS pixels. */
const DRAG_SLOP = 4;

/** The view of the world: where its middle lies and how many screen pixels a world pixel takes. */
interface WorldCamera {
  /** The world x at the view's middle. */
  readonly x: number;
  /** The world y at the view's middle. */
  readonly y: number;
  /** The zoom. */
  readonly zoom: number;
}

/**
 * The world view.
 *
 * @returns the view
 */
export function WorldView(): ReactElement {
  const t = messages.useT();
  const document = useDocument(WORLD);
  const world = useMemo(() => readWorld(document.content), [document.content]);
  const work = useProjectWork();
  const needsSizes = world.maps.some((map) => map.document !== null && (map.width <= 0 || map.height <= 0));
  const sizes = useHeadSizes(needsSizes);
  const [cameraChoice, setCamera] = useViewState<WorldCamera | null>("camera", null);
  const [box, setBox] = useState({ width: 800, height: 600 });
  const boxRef = useRef<HTMLDivElement | null>(null);
  const press = useRef<{ x: number; y: number; moved: boolean; camera: WorldCamera } | null>(null);

  useEffect(() => {
    const element = boxRef.current;
    if (element === null || typeof ResizeObserver === "undefined") {
      return undefined;
    }
    const observer = new ResizeObserver(() => setBox({ width: element.clientWidth, height: element.clientHeight }));
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  // A map whose document is gone from the project (or was never there) is named and cannot be opened.
  const existing = useMemo(
    () => (work.status === "ready" ? new Set(work.documents.filter((entry) => entry.module === MODULE_ID && entry.type === MAP.name).map((entry) => entry.id)) : null),
    [work],
  );
  const placed = useMemo<PlacedMap[]>(
    () =>
      world.maps.map((map) => {
        const read = map.document === null ? undefined : sizes.get(map.document);
        return { map, name: mapName(map.fileName), width: map.width > 0 ? map.width : (read?.width ?? 0), height: map.height > 0 ? map.height : (read?.height ?? 0) };
      }),
    [world.maps, sizes],
  );
  const bounds = useMemo(() => {
    if (placed.length === 0) {
      return { x: 0, y: 0, width: 1, height: 1 };
    }
    const left = Math.min(...placed.map((entry) => entry.map.x));
    const top = Math.min(...placed.map((entry) => entry.map.y));
    const right = Math.max(...placed.map((entry) => entry.map.x + (entry.width || UNKNOWN_SIZE)));
    const bottom = Math.max(...placed.map((entry) => entry.map.y + (entry.height || UNKNOWN_SIZE)));
    return { x: left, y: top, width: Math.max(1, right - left), height: Math.max(1, bottom - top) };
  }, [placed]);
  const fit = useMemo<WorldCamera>(
    () => ({
      x: bounds.x + bounds.width / 2,
      y: bounds.y + bounds.height / 2,
      zoom: clampZoom(Math.min((box.width - 48) / bounds.width, (box.height - 48) / bounds.height)),
    }),
    [bounds, box],
  );
  const camera = cameraChoice ?? fit;
  const labels = shortNames(placed.map((entry) => entry.name));

  // The wheel works as on the map: it zooms about the pointer, a pinch faster, and a sideways swipe moves the layout.
  useEffect(() => {
    const element = boxRef.current;
    if (element === null) {
      return undefined;
    }
    const onWheel = (event: WheelEvent): void => {
      event.preventDefault();
      const rect = element.getBoundingClientRect();
      const px = event.clientX - rect.left - rect.width / 2;
      const py = event.clientY - rect.top - rect.height / 2;
      const step = wheelStep(event, rect.height);
      setCamera((current) => {
        const from = current ?? fit;
        if (step.kind === "pan") {
          return { ...from, x: from.x - step.dx / from.zoom, y: from.y - step.dy / from.zoom };
        }
        const zoom = clampZoom(wheelZoom(from.zoom, step.delta));
        const wx = from.x + px / from.zoom;
        const wy = from.y + py / from.zoom;
        return { x: wx - px / zoom, y: wy - py / zoom, zoom };
      });
    };
    element.addEventListener("wheel", onWheel, { passive: false });
    return () => element.removeEventListener("wheel", onWheel);
  }, [fit, setCamera]);

  if (world.maps.length === 0) {
    return <p className="px-6 py-8 text-ui text-text-secondary">{t("world.none")}</p>;
  }

  const zoomBy = (direction: 1 | -1): void => setCamera({ ...camera, zoom: stepZoom(camera.zoom, direction) });
  const opensAt = (entry: PlacedMap): string | null => (entry.map.document !== null && (existing === null || existing.has(entry.map.document)) ? entry.map.document : null);
  const screen = (x: number, y: number): { left: number; top: number } => ({
    left: (x - camera.x) * camera.zoom + box.width / 2,
    top: (y - camera.y) * camera.zoom + box.height / 2,
  });

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex min-h-10 shrink-0 items-center gap-2 border-b border-border/70 px-3 py-1">
        <p className="min-w-0 flex-1 truncate text-ui text-text-secondary">{t("world.summary", { count: world.maps.length })}</p>
        <IconButton label={t("world.zoomOut")} icon={<Minus />} tooltip onClick={() => zoomBy(-1)} />
        <span className="figures w-14 text-center text-caption text-foreground">{t("tileset.zoom", { percent: zoomPercent(camera.zoom) })}</span>
        <IconButton label={t("world.zoomIn")} icon={<Plus />} tooltip onClick={() => zoomBy(1)} />
        <IconButton label={t("world.fit")} icon={<Maximize />} tooltip onClick={() => setCamera(null)} />
      </div>
      <div className="flex min-h-0 flex-1 flex-col md:flex-row">
        <div
          ref={boxRef}
          role="group"
          aria-label={t("world.layout")}
          tabIndex={0}
          onKeyDown={(event) => {
            const step = 64 / camera.zoom;
            const moves: Readonly<Record<string, readonly [number, number]>> = { ArrowLeft: [-step, 0], ArrowRight: [step, 0], ArrowUp: [0, -step], ArrowDown: [0, step] };
            const move = moves[event.key];
            if (move !== undefined) {
              event.preventDefault();
              setCamera({ ...camera, x: camera.x + move[0], y: camera.y + move[1] });
            } else if (event.key === "+" || event.key === "=") {
              event.preventDefault();
              zoomBy(1);
            } else if (event.key === "-") {
              event.preventDefault();
              zoomBy(-1);
            } else if (event.key === "0") {
              event.preventDefault();
              setCamera(null);
            }
          }}
          onPointerDown={(event) => {
            press.current = { x: event.clientX, y: event.clientY, moved: false, camera };
          }}
          onPointerMove={(event) => {
            const start = press.current;
            if (start === null || event.buttons === 0) {
              return;
            }
            const dx = event.clientX - start.x;
            const dy = event.clientY - start.y;
            if (!start.moved && Math.hypot(dx, dy) >= DRAG_SLOP) {
              start.moved = true;
              event.currentTarget.setPointerCapture?.(event.pointerId);
            }
            if (start.moved) {
              setCamera({ ...start.camera, x: start.camera.x - dx / start.camera.zoom, y: start.camera.y - dy / start.camera.zoom });
            }
          }}
          onPointerUp={() => {
            // A drag moved the world; only a press that stayed put opens the map under it (see onClick).
            window.setTimeout(() => {
              press.current = null;
            }, 0);
          }}
          className="relative min-h-[40%] min-w-0 flex-1 touch-none overflow-hidden bg-muted outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
        >
          {placed.map((entry, index) => {
            const at = screen(entry.map.x, entry.map.y);
            const width = (entry.width || UNKNOWN_SIZE) * camera.zoom;
            const height = (entry.height || UNKNOWN_SIZE) * camera.zoom;
            // Maps outside the view are left out, so a world with far-flung coordinates never lays out huge boxes.
            if (at.left > box.width || at.top > box.height || at.left + width < 0 || at.top + height < 0) {
              return null;
            }
            const target = opensAt(entry);
            const label = target === null ? t("world.missing", { file: entry.map.fileName }) : t("world.open", { name: humanize(entry.name) });
            return (
              <button
                key={index}
                type="button"
                tabIndex={-1}
                disabled={target === null}
                title={label}
                aria-label={label}
                onClick={() => {
                  if (target !== null && press.current?.moved !== true) {
                    openDocument(target);
                  }
                }}
                className="absolute flex items-start overflow-hidden rounded-[2px] border border-border bg-card text-start outline-none hover:z-10 hover:border-primary hover:bg-glass-hover disabled:border-dashed disabled:bg-transparent"
                style={{ left: Math.max(-2, at.left), top: Math.max(-2, at.top), width: Math.min(width, box.width + 4), height: Math.min(height, box.height + 4) }}
              >
                {width >= 40 && height >= 20 ? <span className="figures truncate px-1 py-0.5 text-caption text-text-secondary">{labels[index]}</span> : null}
              </button>
            );
          })}
        </div>
        <aside aria-label={t("world.list")} className="flex max-h-[45%] w-full shrink-0 flex-col border-t border-border/70 bg-card md:max-h-none md:w-72 md:border-s md:border-t-0">
          <h2 className="border-b border-border/70 px-3 py-2 text-caption font-medium text-text-secondary">{t("world.list")}</h2>
          <ul className="relative min-h-0 flex-1 overflow-y-auto p-1">
            {placed.map((entry, index) => {
              const target = opensAt(entry);
              return (
                <li key={index}>
                  <button
                    type="button"
                    disabled={target === null}
                    onClick={() => target !== null && openDocument(target)}
                    onFocus={() => setCamera({ x: entry.map.x + (entry.width || UNKNOWN_SIZE) / 2, y: entry.map.y + (entry.height || UNKNOWN_SIZE) / 2, zoom: camera.zoom })}
                    className="flex w-full min-w-0 flex-col items-start rounded-[7px] px-2 py-1.5 text-start outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60"
                  >
                    <span className="max-w-full truncate text-ui text-foreground">{humanize(entry.name)}</span>
                    <span className="figures max-w-full truncate text-caption text-text-secondary">
                      {target === null ? t("world.missing", { file: entry.map.fileName }) : entry.name}
                    </span>
                  </button>
                </li>
              );
            })}
          </ul>
        </aside>
      </div>
    </div>
  );
}
