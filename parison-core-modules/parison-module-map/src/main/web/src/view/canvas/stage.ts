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
 * The stage of a map view: the renderer, the canvas it draws on, the camera and the frame loop, without React.
 *
 * @remarks
 * React re-renders the view when the map, the panels or the status change, never per frame: the camera lives here, a
 * frame is drawn on demand (a camera move, a loaded image, a running animation), and the status bar reads a snapshot
 * that changes only when something it shows changed. The marks that follow the pointer and the keyboard (the hovered
 * cell, the keyboard cursor, the selected object) are drawn into an SVG plate over the canvas, so they never make the
 * renderer draw a frame of its own; the overlays that belong to the map (the chunk grid, data layers) are drawn through
 * its painter and baked with the map.
 *
 * @packageDocumentation
 */

import { ABOVE_ALL, NO_HINT } from "../../render/figures/place.ts";
import { IMAGE_SIZE, snapCamera } from "../../render/geometry.ts";
import { MapGeometry } from "../../render/orientation.ts";
import { DARK_THEME, LIGHT_THEME } from "../../render/painter.ts";
import { MapRenderer } from "../../render/renderer.ts";
import type { FigureSource } from "../../render/figures/figure.ts";
import type { DepthHint, FigurePlace } from "../../render/figures/place.ts";
import type { Camera, Cell, ChunkRect, WorldPoint, WorldRect } from "../../render/geometry.ts";
import type { RenderMap, RenderObject } from "../../render/layers/layers.ts";
import type { AtlasTileset, VariantImage, VariantSelection } from "../../render/layers/tiles.ts";
import type { MapOverlay, PainterTheme } from "../../render/painter.ts";
import type { MapRendererOptions, ObjectHit, OverlayHit } from "../../render/renderer.ts";
import type { Context2D } from "../../render/surface.ts";
import { centerCamera, fitCamera, holdMap, keepInView, stepZoom, viewRect, zoomAbout } from "./camera.ts";
import type { Size } from "./camera.ts";
import { EditPlate } from "./editPlate.ts";

/** What the stage needs from its surroundings; tests give a fake one. */
export interface StageEnvironment {
  /**
   * Makes the renderer.
   *
   * @param options - the renderer's options
   * @returns the renderer
   */
  readonly renderer: (options: MapRendererOptions) => MapRenderer;
  /**
   * Returns the 2D context of the canvas.
   *
   * @param canvas - the canvas
   * @returns the context, or `null` where there is none
   */
  readonly context: (canvas: HTMLCanvasElement) => Context2D | null;
  /**
   * Asks for a call before the next paint.
   *
   * @param callback - the call
   * @returns a handle
   */
  readonly frame: (callback: () => void) => number;
  /**
   * Withdraws a call asked for with {@link StageEnvironment.frame}.
   *
   * @param handle - the handle
   */
  readonly cancel: (handle: number) => void;
  /**
   * Measures the canvas's box.
   *
   * @param element - the box
   * @returns its size in CSS pixels
   */
  readonly measure: (element: HTMLElement) => Size;
}

/**
 * Tells whether a view grew or shrank at its top or left side only, as when a pane beside it is hidden or shown: its
 * corner moved while its bottom right corner stayed where it was, give or take a pixel of rounding.
 *
 * @param from - the corner before
 * @param before - the size before
 * @param origin - the corner now
 * @param size - the size now
 * @returns `true` when only the top or left side moved
 */
function sideMoved(from: { readonly x: number; readonly y: number }, before: Size, origin: { readonly x: number; readonly y: number }, size: Size): boolean {
  const moved = Math.abs(origin.x - from.x) >= 1 || Math.abs(origin.y - from.y) >= 1;
  const farStayed = Math.abs(origin.x + size.width - (from.x + before.width)) < 1 && Math.abs(origin.y + size.height - (from.y + before.height)) < 1;
  return moved && farStayed;
}

/** The browser's environment. */
export const BROWSER_STAGE: StageEnvironment = {
  renderer: (options) => new MapRenderer(options),
  context: (canvas) => canvas.getContext("2d") as Context2D | null,
  frame: (callback) => requestAnimationFrame(callback),
  cancel: (handle) => cancelAnimationFrame(handle),
  measure: (element) => {
    // The layout size, not the drawn one: a view shown scaled, as a live demo's frame is, keeps its own pixels, and
    // pointer positions are read in the same layout pixels.
    if (element.offsetWidth > 0 && element.offsetHeight > 0) {
      return { width: element.offsetWidth, height: element.offsetHeight };
    }
    const rect = element.getBoundingClientRect();
    return { width: Math.round(rect.width), height: Math.round(rect.height) };
  },
};

/** What the status bar shows, a new object whenever one of its values changes. */
export interface StageStatus {
  /** The zoom. */
  readonly zoom: number;
  /** The renderer's quality step, as its frames report it. */
  readonly quality: string;
  /** Whether tile animations play. */
  readonly playing: boolean;
  /** Whether the shown map has animated tiles in view. */
  readonly animated: boolean;
  /** The cell under the pointer, or `null`. */
  readonly hover: Cell | null;
  /** The keyboard cursor's cell, or `null`. */
  readonly cursor: Cell | null;
  /** Whether images of the view are still being drawn. */
  readonly drawing: boolean;
  /** Whether the browser took the canvas's memory and has not given it back; nothing is drawn meanwhile. */
  readonly lost: boolean;
}

/** A static overlay the view adds, by id. */
export interface StageOverlay extends MapOverlay {
  /** Called with the changed image tiles when the overlay's data changed, after it was added. */
  readonly subscribe?: (changed: (tiles: readonly { readonly chunkX: number; readonly chunkY: number }[] | "all") => void) => () => void;
  /**
   * Hears that the overlay threw while drawing and was switched off; the console hears of it otherwise.
   *
   * @param error - what it threw
   */
  readonly onError?: (error: unknown) => void;
}

/** What a director says of the frame about to be drawn. */
export interface DirectedFrame {
  /** How far the drawn picture is moved, in world pixels; the camera, the marks and every point asked for stay. */
  readonly shake: WorldPoint | null;
  /** Whether another frame is wanted after this one, whatever the renderer needs. */
  readonly again: boolean;
}

/** Leads the camera of a stage frame by frame, so that the camera and what is drawn belong to the same moment. */
export interface StageDirector {
  /**
   * Called before a frame is drawn; what it moves the camera to with {@link MapStage.setCamera} is what the frame shows.
   *
   * @returns what it says of the frame
   */
  readonly before: () => DirectedFrame;
  /** Called after the frame was drawn. */
  readonly after: () => void;
}

/**
 * The stage of one map view.
 */
export class MapStage {
  /** The environment. */
  private readonly env: StageEnvironment;
  /** The renderer, once a scene was set. */
  private renderer: MapRenderer | null = null;
  /** The map. */
  private map: RenderMap | null = null;
  /** The map's geometry. */
  private geometry: MapGeometry | null = null;
  /** The tilesets. */
  private tilesets: readonly AtlasTileset<VariantImage>[] = [];
  /** The selected variants. */
  private variants: VariantSelection = new Map();
  /** The base value of each dimension. */
  private bases: VariantSelection = new Map();
  /** The highlighted layer. */
  private highlight: string | null = null;
  /** The figures between the layers and what is known of the layers they stand among, or `null` without figures. */
  private figures: { readonly source: FigureSource; readonly hint: DepthHint; readonly known: boolean } | null = null;
  /** The overlay theme. */
  private theme: PainterTheme = LIGHT_THEME;
  /** Whether the person asks for less motion. */
  private reducedMotion = false;
  /** Whether the person chose to play or to pause the animations, or `null` while the motion setting decides. */
  private chosen: boolean | null = null;
  /** Whether the stage runs: animations play and live overlays draw frame after frame. */
  private running = true;
  /** The memory budget in bytes, or `null` for the renderer's own. */
  private budget: number | null = null;
  /** The overlays by id, with their removers. */
  private readonly overlays = new Map<string, { readonly overlay: StageOverlay; remove: (() => void) | null; unsubscribe: (() => void) | null }>();
  /** The canvas. */
  private canvas: HTMLCanvasElement | null = null;
  /** The canvas whose loss is heard, which stays while the stage is detached, or `null` before the first. */
  private heard: HTMLCanvasElement | null = null;
  /** The SVG plate of marks. */
  private marks: SVGSVGElement | null = null;
  /** The view's size. */
  private size: Size = { width: 0, height: 0 };

  /** Where the view's top left corner was on the page at the last resize, in layout pixels, if it was told. */
  private origin: { readonly x: number; readonly y: number } | null = null;
  /** The device pixel ratio. */
  private pixelRatio = 1;
  /** The camera, or `null` until the first fit. */
  private cam: Camera | null = null;
  /** The camera to start with once the view has a size. */
  private pending: Camera | "open" | "fit" | null = null;
  /** Who leads the camera frame by frame, or `null` while nobody does. */
  private director: StageDirector | null = null;
  /** Whether the director is being asked, for a frame that is drawn right after. */
  private directing = false;
  /** The scheduled frame. */
  private scheduled: number | null = null;
  /** The status. */
  private snapshot: StageStatus = { zoom: 1, quality: "", playing: true, animated: false, hover: null, cursor: null, drawing: false, lost: false };
  /** The status listeners. */
  private readonly statusListeners = new Set<() => void>();
  /** The camera listeners. */
  private readonly cameraListeners = new Set<(camera: Camera) => void>();
  /** Called after a frame that drew every image the view asks for. */
  private readonly completeListeners = new Set<(canvas: HTMLCanvasElement) => void>();
  /** The selected object, outlined. */
  private selected: { readonly layerId: string; readonly object: RenderObject } | null = null;
  /** The object under the pointer with its words, outlined thinly and named beside it. */
  private hovered: { readonly object: RenderObject; readonly label: string } | null = null;
  /** The object just shown from a list, ringed for a moment so the eye finds it. */
  private flash: { readonly object: RenderObject; readonly until: number; readonly still: boolean } | null = null;
  /** Ends the flash. */
  private flashTimer: ReturnType<typeof setTimeout> | null = null;
  /** Whether the map is cut to its rectangle, which a map with parallax or repeating layers is not. */
  private clipToMap = true;
  /** Ends the animation subscription. */
  private unsubscribeAnimation: (() => void) | null = null;
  /** Whether {@link MapStage.dispose} ran. */
  private disposed = false;
  /** The pending end after {@link MapStage.release}, or `null`. */
  private releasing: ReturnType<typeof setTimeout> | null = null;
  /** The words of the marks. */
  private words: { cursor: string; hover: string; selected: string } = { cursor: "", hover: "", selected: "" };
  /** The plate of previews and the selection, over the map and under the marks. */
  readonly plate: EditPlate;
  /** The others on the map, drawn with the marks. */
  private peers: readonly PeerMark[] = [];
  /** Draws the marks of the object tools: the selection, its handles, the preview and the others' selections. */
  private objectMarks: ObjectMarkBuilder | null = null;

  /**
   * Makes a stage.
   *
   * @param env - the environment
   */
  constructor(env: StageEnvironment = BROWSER_STAGE) {
    this.env = env;
    this.plate = new EditPlate(env.context, env.frame);
  }

  /**
   * Sets what draws the marks of the object tools into the SVG plate, under the cursor, every time the marks are
   * drawn; the builder places points of a layer on the screen with the projector it is given.
   *
   * @param builder - the builder, or `null` for none
   */
  setObjectMarks(builder: ObjectMarkBuilder | null): void {
    this.objectMarks = builder;
    this.drawMarks();
  }

  /**
   * Returns the point of a layer's map pixels under a screen point, with the layer's offset and parallax.
   *
   * @param point - the point in CSS pixels from the canvas's top left
   * @param layerId - the layer
   * @returns the point in map pixels, or `null` before the map is shown
   */
  layerPointAt(point: { readonly x: number; readonly y: number }, layerId: string): WorldPoint | null {
    if (this.renderer === null || this.cam === null) {
      return null;
    }
    const shift = this.renderer.layerShiftOf(layerId, this.cam, { ...this.size, pixelRatio: this.pixelRatio });
    return { x: point.x / this.cam.zoom + this.cam.x - shift.x, y: point.y / this.cam.zoom + this.cam.y - shift.y };
  }

  /**
   * Returns where a point of a layer's map pixels shows on the screen, with the layer's offset and parallax.
   *
   * @param world - the point in map pixels
   * @param layerId - the layer
   * @returns the point in CSS pixels from the canvas's top left, or `null` before the map is shown
   */
  screenOfLayer(world: WorldPoint, layerId: string): { readonly x: number; readonly y: number } | null {
    if (this.renderer === null || this.cam === null) {
      return null;
    }
    const shift = this.renderer.layerShiftOf(layerId, this.cam, { ...this.size, pixelRatio: this.pixelRatio });
    return { x: (world.x + shift.x - this.cam.x) * this.cam.zoom, y: (world.y + shift.y - this.cam.y) * this.cam.zoom };
  }

  /**
   * Shows where the others on the map are: their cursors with their names, and their brushes.
   *
   * @param peers - the others
   */
  setPeers(peers: readonly PeerMark[]): void {
    this.peers = peers;
    this.drawMarks();
  }

  /** Whether the hovered cell is outlined; a painting tool's preview outlines its footprint instead. */
  private hoverMark = true;

  /**
   * Shows or hides the outline of the hovered cell; the status still names the cell.
   *
   * @param show - whether it is outlined
   */
  setHoverMark(show: boolean): void {
    if (show !== this.hoverMark) {
      this.hoverMark = show;
      this.drawMarks();
    }
  }

  /**
   * Hands the plate the current view.
   */
  private syncPlate(): void {
    if (this.cam !== null && this.geometry !== null) {
      // The map is drawn with this camera, so a preview lies exactly on the cells it is of.
      this.plate.setView(snapCamera(this.cam, this.pixelRatio), this.size, this.pixelRatio, this.geometry);
    }
  }

  /**
   * Returns the status snapshot.
   *
   * @returns the snapshot, the same object until something in it changes
   */
  readonly status = (): StageStatus => this.snapshot;

  /**
   * Listens for status changes.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.statusListeners.add(listener);
    return () => this.statusListeners.delete(listener);
  };

  /**
   * Listens for camera moves.
   *
   * @param listener - called with the new camera
   * @returns a function that stops listening
   */
  subscribeCamera(listener: (camera: Camera) => void): () => void {
    this.cameraListeners.add(listener);
    return () => this.cameraListeners.delete(listener);
  }

  /**
   * Listens for frames that drew everything the view asks for, the moment a minimap copies the view.
   *
   * @param listener - called with the canvas
   * @returns a function that stops listening
   */
  subscribeComplete(listener: (canvas: HTMLCanvasElement) => void): () => void {
    this.completeListeners.add(listener);
    return () => this.completeListeners.delete(listener);
  }

  /**
   * Sets the words of the marks, for their SVG titles.
   *
   * @param words - the words of the cursor, the hovered cell and the selected object
   */
  setWords(words: { cursor: string; hover: string; selected: string }): void {
    this.words = words;
  }

  /**
   * Attaches the canvas and the SVG plate of marks, or detaches them with `null`. A canvas attached after the view
   * learned its size takes that size at once.
   *
   * @param canvas - the canvas
   * @param marks - the SVG plate over it
   * @param plate - the canvas of the editing plate, between the two; `null` for a view that does not edit
   */
  attach(canvas: HTMLCanvasElement | null, marks: SVGSVGElement | null, plate: HTMLCanvasElement | null = null): void {
    this.canvas = canvas;
    if (canvas !== null && canvas !== this.heard) {
      this.hear(canvas);
    }
    // A view may learn its size before its canvas comes: the canvas takes that size now, or it would keep the
    // browser's 300 by 150 and show the picture stretched and cut.
    if (canvas !== null && this.size.width > 0 && this.size.height > 0) {
      const width = Math.max(1, Math.round(this.size.width * this.pixelRatio));
      const height = Math.max(1, Math.round(this.size.height * this.pixelRatio));
      if (canvas.width !== width || canvas.height !== height) {
        canvas.width = width;
        canvas.height = height;
      }
    }
    this.marks = marks;
    this.plate.attach(plate);
    this.syncPlate();
    this.request();
  }

  /**
   * Hears from now on when the browser takes the memory of a canvas and gives it back, and no longer of the one before.
   *
   * @param canvas - the canvas, or `null` for none
   */
  private hear(canvas: HTMLCanvasElement | null): void {
    this.heard?.removeEventListener("contextlost", this.onLost);
    this.heard?.removeEventListener("contextrestored", this.onRestored);
    this.heard = this.disposed ? null : canvas;
    this.heard?.addEventListener("contextlost", this.onLost);
    this.heard?.addEventListener("contextrestored", this.onRestored);
    if (this.snapshot.lost && !this.disposed) {
      this.onRestored();
    }
  }

  /**
   * Stops drawing after the browser took the canvas's memory. The event is not canceled: a canceled loss of a 2D canvas
   * is never restored.
   */
  private readonly onLost = (): void => {
    this.publish({ lost: true });
  };

  /**
   * Draws again after the browser gave the canvas's memory back. Images drawn before are drawn anew, as their canvases
   * were taken with it.
   */
  private readonly onRestored = (): void => {
    this.publish({ lost: false });
    this.renderer?.surfacesLost();
    this.request();
  };

  /**
   * Returns the attached canvas, for a picture of the view as it is drawn now.
   *
   * @returns the canvas, or `null` while none is attached
   */
  get attachedCanvas(): HTMLCanvasElement | null {
    return this.canvas;
  }

  /**
   * Returns the map's geometry.
   *
   * @returns the geometry, or `null` before a scene was set
   */
  get mapGeometry(): MapGeometry | null {
    return this.geometry;
  }

  /**
   * Measures the canvas's box through the environment.
   *
   * @param element - the box
   * @returns its size in CSS pixels
   */
  measure(element: HTMLElement): Size {
    return this.env.measure(element);
  }

  /**
   * Returns the map as last set.
   *
   * @returns the map, or `null` before a scene was set
   */
  get mapShape(): RenderMap | null {
    return this.map;
  }

  /**
   * Returns the camera.
   *
   * @returns the camera, or `null` before the view has a size
   */
  get camera(): Camera | null {
    return this.cam;
  }

  /**
   * Returns the view's size in CSS pixels.
   *
   * @returns the size
   */
  get viewSize(): Size {
    return this.size;
  }

  /**
   * Returns the map's rectangle in world pixels.
   *
   * @returns the rectangle, or `null` for an infinite map or before a scene was set
   */
  get bounds(): WorldRect | null {
    return this.geometry?.pixelBounds() ?? null;
  }

  /**
   * Sets the map and its tilesets; the first call makes the renderer.
   *
   * @param map - the map
   * @param tilesets - the tilesets
   * @param options - whether the person asks for less motion; a change pauses or plays the animations, but one the
   *   person paused stays paused
   */
  setScene(map: RenderMap, tilesets: readonly AtlasTileset<VariantImage>[], options: { readonly reducedMotion: boolean }): void {
    if (this.disposed) {
      return;
    }
    this.clipToMap = map.layers.every((layer) => layer.parallaxX === 1 && layer.parallaxY === 1 && (layer.kind !== "image" || (!layer.repeatX && !layer.repeatY)));
    const gridChanged = this.map === null || this.map.width !== map.width || this.map.height !== map.height
      || this.map.tileWidth !== map.tileWidth || this.map.tileHeight !== map.tileHeight || this.map.orientation !== map.orientation
      || this.map.staggerAxis !== map.staggerAxis || this.map.staggerIndex !== map.staggerIndex || this.map.hexSideLength !== map.hexSideLength;
    this.map = map;
    if (gridChanged) {
      this.geometry = new MapGeometry(map);
    }
    if (this.renderer === null) {
      this.reducedMotion = options.reducedMotion;
      this.tilesets = tilesets;
      this.renderer = this.env.renderer({
        map,
        tilesets,
        reducedMotion: this.reducedMotion,
        variants: this.variants,
        variantBases: this.bases,
        theme: this.theme,
        ...(this.budget === null ? {} : { cacheBytes: this.budget }),
        onInvalidate: () => this.request(),
        // A frame goes on without what failed; the console keeps the reason for whoever looks into it.
        onError: (problem) => {
          // Tiles that reach further than the renderer draws across image edges are cut there; that is a note, not a fault.
          if (problem.kind !== "clipped-tiles") {
            console.warn(`The map renderer dropped work (${problem.kind}${problem.key === undefined ? "" : ` ${problem.key}`})`, problem.error);
          }
        },
        onOverlayError: (id, error) => {
          const onError = this.overlays.get(id)?.overlay.onError;
          if (onError === undefined) {
            console.warn(`The map overlay ${id} failed and was switched off`, error);
          } else {
            onError(error);
          }
        },
      });
      this.renderer.setHighlight(this.highlight);
      if (this.figures !== null) {
        this.renderer.setFigures(this.figures.source, this.figures.hint);
      }
      this.unsubscribeAnimation = this.renderer.subscribeAnimation(() => this.publish({ playing: this.renderer?.animation.playing ?? false }));
      for (const [id, entry] of this.overlays) {
        this.mountOverlay(id, entry);
      }
      this.applyMotion();
      this.publish({ playing: this.renderer.animation.playing });
    } else {
      if (options.reducedMotion !== this.reducedMotion) {
        this.reducedMotion = options.reducedMotion;
        // Who asks for less motion gets it at once, whatever was chosen before; a pause that was chosen stays.
        if (this.reducedMotion && this.chosen === true) {
          this.chosen = null;
        }
        this.applyMotion();
      }
      this.renderer.setMap(map);
      if (tilesets !== this.tilesets) {
        this.tilesets = tilesets;
        this.renderer.setTilesets(tilesets);
      }
    }
    this.plate.setTilesets(this.tilesets, this.variants);
    this.startCamera();
    this.syncPlate();
    this.request();
  }

  /**
   * Hands the renderer new tileset images; call it in a layout effect of the component that holds the bitmaps.
   *
   * @param tilesets - the tilesets
   */
  setTilesets(tilesets: readonly AtlasTileset<VariantImage>[]): void {
    if (tilesets === this.tilesets) {
      return;
    }
    this.tilesets = tilesets;
    this.renderer?.setTilesets(tilesets);
    this.plate.setTilesets(tilesets, this.variants);
    this.request();
  }

  /**
   * Selects variants.
   *
   * @param variants - the selected value per dimension
   * @param bases - the base value per dimension
   */
  setVariants(variants: VariantSelection, bases: VariantSelection): void {
    const same = (a: VariantSelection, b: VariantSelection): boolean => a.size === b.size && [...a].every(([key, value]) => b.get(key) === value);
    if (same(variants, this.variants) && same(bases, this.bases)) {
      return;
    }
    this.variants = variants;
    this.bases = bases;
    this.renderer?.setVariants(variants, bases);
    this.plate.setTilesets(this.tilesets, variants);
    this.request();
  }

  /**
   * Highlights a layer, dimming the others.
   *
   * @param layerId - the layer, or `null`
   */
  setHighlight(layerId: string | null): void {
    this.highlight = layerId;
    this.renderer?.setHighlight(layerId);
  }

  /**
   * Sets the theme of overlays.
   *
   * @param dark - whether the interface is dark
   */
  setDark(dark: boolean): void {
    this.theme = dark ? DARK_THEME : LIGHT_THEME;
    this.plate.refreshColors();
    this.renderer?.setTheme(this.theme);
  }

  /**
   * Draws figures between the layers of the map, each at its depth. They are asked for with every frame while the stage
   * runs, and otherwise with every frame something else asks for.
   *
   * @param source - says which figures there are, or `null` for none any more
   * @param hint - what is known of the layers they stand among
   * @param known - whether `hint` is all there is to know, and not what is known while the layers' roles are still read
   */
  setFigures(source: FigureSource | null, hint: DepthHint = NO_HINT, known = true): void {
    this.figures = source === null ? null : { source, hint, known };
    this.renderer?.setFigures(source, hint);
  }

  /**
   * Returns where figures stand that name no layer, and who says so.
   *
   * @returns the place; above every layer while there are no figures or no map
   */
  depth(): FigurePlace {
    return this.renderer?.depth ?? ABOVE_ALL;
  }

  /**
   * Tells whether {@link MapStage.depth} is worked out: figures stand on a shown map and what says where they stand
   * is read.
   *
   * @returns `true` once there is a map and figures, and the layers' roles are read or the caller named the layers
   */
  get depthKnown(): boolean {
    return this.renderer !== null && this.figures !== null && this.figures.known;
  }

  /**
   * Returns the figures whose picture lies under a point, as the last frame drew them, the topmost first.
   *
   * @param point - the point in CSS pixels from the stage's top left
   * @returns the figures' ids
   */
  figuresAt(point: WorldPoint): readonly string[] {
    return this.renderer === null || this.cam === null ? [] : this.renderer.figuresAt(point, this.cam);
  }

  /**
   * Returns where a figure stood in the last frame.
   *
   * @param id - the figure's id
   * @returns its foot in world pixels, or `null` when the last frame did not draw it
   */
  figureFoot(id: string): WorldPoint | null {
    return this.renderer === null ? null : this.renderer.figureFoot(id);
  }

  /**
   * Adds or replaces an overlay of the map.
   *
   * @param overlay - the overlay
   * @returns a function that removes it
   */
  setOverlay(overlay: StageOverlay): () => void {
    this.removeOverlay(overlay.id);
    const entry = { overlay, remove: null as (() => void) | null, unsubscribe: null as (() => void) | null };
    this.overlays.set(overlay.id, entry);
    this.mountOverlay(overlay.id, entry);
    return () => {
      if (this.overlays.get(overlay.id) === entry) {
        this.removeOverlay(overlay.id);
      }
    };
  }

  /**
   * Adds an overlay to the renderer, once there is one.
   *
   * @param id - the id
   * @param entry - the overlay's entry
   */
  private mountOverlay(id: string, entry: { readonly overlay: StageOverlay; remove: (() => void) | null; unsubscribe: (() => void) | null }): void {
    const renderer = this.renderer;
    if (renderer === null) {
      return;
    }
    entry.remove = renderer.addOverlay(entry.overlay);
    entry.unsubscribe = entry.overlay.subscribe?.((tiles) => renderer.invalidateOverlay(id, tiles)) ?? null;
  }

  /**
   * Removes an overlay.
   *
   * @param id - the id
   */
  private removeOverlay(id: string): void {
    const entry = this.overlays.get(id);
    if (entry !== undefined) {
      entry.unsubscribe?.();
      entry.remove?.();
      this.overlays.delete(id);
    }
  }

  /**
   * Sets the view's size, from the element's box.
   *
   * @remarks
   * When the view grew or shrank at its top or left side only, as when a pane beside it is hidden or shown, the map
   * stays where it was on the screen and the view only shows more or less of it at that side; otherwise, as when the
   * window is resized, the middle of the map stays the middle of the view. The zoom is kept either way.
   *
   * @param size - the size in CSS pixels
   * @param pixelRatio - the device pixel ratio
   * @param origin - where the view's top left corner is on the page, in the same pixels; absent when unknown
   */
  resize(size: Size, pixelRatio: number, origin?: { readonly x: number; readonly y: number }): void {
    const from = this.origin;
    if (origin !== undefined) {
      this.origin = origin;
    }
    if (size.width === this.size.width && size.height === this.size.height && pixelRatio === this.pixelRatio) {
      return;
    }
    const before = this.size;
    this.size = size;
    this.pixelRatio = pixelRatio;
    if (this.canvas !== null) {
      this.canvas.width = Math.max(1, Math.round(size.width * pixelRatio));
      this.canvas.height = Math.max(1, Math.round(size.height * pixelRatio));
    }
    if (this.cam === null) {
      this.startCamera();
    } else if (before.width > 0 && before.height > 0 && origin !== undefined && from !== null && sideMoved(from, before, origin, size)) {
      // The map stays on the screen where it was; what was under each pixel is still under it.
      this.setCamera({ ...this.cam, x: this.cam.x + (origin.x - from.x) / this.cam.zoom, y: this.cam.y + (origin.y - from.y) / this.cam.zoom });
    } else if (before.width > 0 && before.height > 0) {
      // The middle of the map stays the middle of the view.
      const middle = { x: this.cam.x + before.width / 2 / this.cam.zoom, y: this.cam.y + before.height / 2 / this.cam.zoom };
      this.setCamera(centerCamera(middle, this.cam.zoom, size));
    }
    this.syncPlate();
    this.request();
  }

  /**
   * Sets the camera to start with once the view has a size and a map: one kept from before, `open` for the opening
   * view of the map (see {@link openingCamera}), or `fit` for the whole map in view.
   *
   * @param camera - the camera, `open` or `fit`
   */
  startAt(camera: Camera | "open" | "fit"): void {
    if (this.cam !== null) {
      return;
    }
    this.pending = camera;
    this.startCamera();
  }

  /**
   * Places the first camera when the view has a size and a map.
   */
  private startCamera(): void {
    if (this.cam !== null || this.size.width <= 0 || this.size.height <= 0 || this.pending === null) {
      return;
    }
    if (this.pending === "open" || this.pending === "fit") {
      if (this.geometry === null) {
        return;
      }
      // A map without bounds (an infinite one) has no whole to fit and opens as usual.
      const bounds = this.bounds;
      this.setCamera(this.pending === "fit" && bounds !== null ? fitCamera(bounds, this.size) : openingCamera(bounds, this.size));
    } else {
      this.setCamera(this.pending);
    }
    this.pending = null;
  }

  /**
   * Returns the camera that shows the whole map, or the map's start at 1:1 for an infinite one.
   *
   * @returns the camera
   */
  private fitCameraOf(): Camera {
    const bounds = this.bounds;
    if (bounds === null) {
      return centerCamera({ x: 0, y: 0 }, 1, this.size);
    }
    return fitCamera(bounds, this.size);
  }

  /**
   * Moves the camera.
   *
   * @param camera - the new camera; part of a finite map always stays in view
   */
  setCamera(camera: Camera): void {
    const next = holdMap(camera, this.bounds, this.size);
    if (this.cam !== null && next.x === this.cam.x && next.y === this.cam.y && next.zoom === this.cam.zoom) {
      return;
    }
    this.cam = next;
    for (const listener of [...this.cameraListeners]) {
      listener(next);
    }
    if (this.snapshot.zoom !== next.zoom) {
      this.publish({ zoom: next.zoom });
    }
    this.drawMarks();
    this.syncPlate();
    if (!this.directing) {
      this.request();
    }
  }

  /**
   * Sets who leads the camera frame by frame.
   *
   * @param director - the director, or `null` for nobody
   */
  setDirector(director: StageDirector | null): void {
    this.director = director;
    this.request();
  }

  /** Shows the whole map. */
  fit(): void {
    if (this.size.width > 0) {
      this.setCamera(this.fitCameraOf());
    }
  }

  /**
   * Zooms to a zoom, about a screen point or the view's middle.
   *
   * @param zoom - the zoom
   * @param at - the screen point that stays put; the middle when absent
   */
  zoomTo(zoom: number, at?: { readonly x: number; readonly y: number }): void {
    if (this.cam === null) {
      return;
    }
    this.setCamera(zoomAbout(this.cam, zoom, at ?? { x: this.size.width / 2, y: this.size.height / 2 }));
  }

  /**
   * Zooms one step in or out.
   *
   * @param direction - 1 in, -1 out
   * @param at - the screen point that stays put; the keyboard cursor or the middle when absent
   */
  zoomStep(direction: 1 | -1, at?: { readonly x: number; readonly y: number }): void {
    if (this.cam === null) {
      return;
    }
    this.zoomTo(stepZoom(this.cam.zoom, direction), at ?? this.cursorOnScreen() ?? undefined);
  }

  /**
   * Returns the middle of the keyboard cursor's cell on screen, when it is in view.
   *
   * @returns the point, or `null`
   */
  private cursorOnScreen(): { x: number; y: number } | null {
    const cursor = this.snapshot.cursor;
    if (cursor === null || this.cam === null || this.geometry === null) {
      return null;
    }
    const rect = this.geometry.cellRect(cursor.x, cursor.y);
    const x = (rect.x + rect.width / 2 - this.cam.x) * this.cam.zoom;
    const y = (rect.y + rect.height / 2 - this.cam.y) * this.cam.zoom;
    return x >= 0 && y >= 0 && x <= this.size.width && y <= this.size.height ? { x, y } : null;
  }

  /**
   * Centers a world point at a zoom.
   *
   * @param point - the world point
   * @param zoom - the zoom; the current one when absent
   */
  centerOn(point: WorldPoint, zoom?: number): void {
    this.setCamera(centerCamera(point, zoom ?? this.cam?.zoom ?? 1, this.size));
  }

  /**
   * Brings a world rectangle into view: centered, and zoomed in to at least 100 % or as far as a margin of the
   * rectangle's own size around it still fits, so a small area is seen and a large one is not cut.
   *
   * @param box - the rectangle
   */
  frame(box: WorldRect): void {
    if (this.size.width <= 0) {
      return;
    }
    const fits = fitCamera({ x: box.x - box.width, y: box.y - box.height, width: box.width * 3, height: box.height * 3 }, this.size, 24).zoom;
    const zoom = Math.min(fits, Math.max(this.cam?.zoom ?? 1, 1));
    this.centerOn({ x: box.x + box.width / 2, y: box.y + box.height / 2 }, zoom);
  }

  /**
   * Returns the world rectangle the view shows.
   *
   * @returns the rectangle, or `null` before the view has a camera
   */
  visibleRect(): WorldRect | null {
    return this.cam === null ? null : viewRect(this.cam, this.size);
  }

  /**
   * Returns the words of the overlay items at a point of the map, the topmost first, from what the overlays drew.
   *
   * @param world - the point in world pixels
   * @returns the items' words with their overlays
   */
  overlayWordsAt(world: WorldPoint): OverlayHit[] {
    if (this.renderer === null || this.cam === null) {
      return [];
    }
    const screen = { x: (world.x - this.cam.x) * this.cam.zoom, y: (world.y - this.cam.y) * this.cam.zoom };
    return this.renderer.describeAt(screen, this.cam, { ...this.size, pixelRatio: this.pixelRatio });
  }

  /**
   * Returns the cell under a screen point.
   *
   * @param point - the point in CSS pixels from the canvas's top left
   * @returns the cell, or `null` outside a finite map
   */
  cellAt(point: { readonly x: number; readonly y: number }): Cell | null {
    if (this.renderer === null || this.cam === null) {
      return null;
    }
    return this.renderer.cellAt(point, this.cam, { ...this.size, pixelRatio: this.pixelRatio });
  }

  /**
   * Returns the objects under a screen point, the topmost first.
   *
   * @param point - the point in CSS pixels
   * @param layerId - only this layer, when given, shown or not
   * @returns the objects
   */
  objectsAt(point: { readonly x: number; readonly y: number }, layerId?: string): ObjectHit[] {
    if (this.renderer === null || this.cam === null) {
      return [];
    }
    return this.renderer.objectsAt(point, this.cam, { ...this.size, pixelRatio: this.pixelRatio }, 4, layerId);
  }

  /**
   * Returns the objects in a cell of the grid, the topmost first.
   *
   * @param cell - the cell
   * @returns the objects whose shape meets the cell's middle
   */
  objectsInCell(cell: Cell): ObjectHit[] {
    if (this.geometry === null || this.cam === null) {
      return [];
    }
    const rect = this.geometry.cellRect(cell.x, cell.y);
    const point = { x: (rect.x + rect.width / 2 - this.cam.x) * this.cam.zoom, y: (rect.y + rect.height / 2 - this.cam.y) * this.cam.zoom };
    return this.objectsAt(point);
  }

  /**
   * Sets the hovered cell.
   *
   * @param cell - the cell, or `null`
   */
  setHover(cell: Cell | null): void {
    if (sameCell(cell, this.snapshot.hover)) {
      return;
    }
    this.publish({ hover: cell });
    this.drawMarks();
  }

  /**
   * Sets the keyboard cursor and keeps it in view.
   *
   * @param cell - the cell, or `null`
   */
  setCursor(cell: Cell | null): void {
    if (!sameCell(cell, this.snapshot.cursor)) {
      this.publish({ cursor: cell });
    }
    if (cell !== null && this.cam !== null && this.geometry !== null) {
      const next = keepInView(this.cam, this.geometry.cellRect(cell.x, cell.y), this.size);
      if (next !== this.cam) {
        this.setCamera(next);
      }
    }
    this.drawMarks();
  }

  /**
   * Sets the object under the pointer, outlined thinly and named beside it, so a shape reads as an object.
   *
   * @param hovered - the object and its words, or `null`
   */
  setHoveredObject(hovered: { readonly object: RenderObject; readonly label: string } | null): void {
    if (hovered?.object === this.hovered?.object && hovered?.label === this.hovered?.label) {
      return;
    }
    this.hovered = hovered;
    this.drawMarks();
  }

  /**
   * Moves the view to an object so it can be seen: centered, at 100 % or closer when the view was farther out, and
   * farther out when the object would not fit; then rings it for two seconds, without motion under reduced motion.
   *
   * @param object - the object
   * @param still - whether motion is reduced
   */
  showObject(object: RenderObject, still: boolean): void {
    const geometry = this.geometry;
    if (geometry === null || this.size.width <= 0) {
      return;
    }
    const outline = objectOutline(geometry, object);
    const xs = outline.map((point) => point.x);
    const ys = outline.map((point) => point.y);
    const box = { x: Math.min(...xs), y: Math.min(...ys), width: Math.max(...xs) - Math.min(...xs), height: Math.max(...ys) - Math.min(...ys) };
    const fits = fitCamera({ x: box.x - box.width, y: box.y - box.height, width: box.width * 3, height: box.height * 3 }, this.size, 24).zoom;
    const zoom = Math.min(fits, Math.max(this.cam?.zoom ?? 1, 1));
    this.centerOn({ x: box.x + box.width / 2, y: box.y + box.height / 2 }, zoom);
    this.flash = { object, until: Date.now() + 2000, still };
    if (this.disposed) {
      return;
    }
    if (this.flashTimer !== null) {
      clearTimeout(this.flashTimer);
    }
    this.flashTimer = setTimeout(() => {
      this.flash = null;
      this.flashTimer = null;
      if (this.disposed) {
        return;
      }
      this.drawMarks();
    }, 2000);
    this.drawMarks();
  }

  /**
   * Sets the object to outline.
   *
   * @param selected - the object with its layer, or `null`
   */
  setSelected(selected: { readonly layerId: string; readonly object: RenderObject } | null): void {
    this.selected = selected;
    this.drawMarks();
  }

  /**
   * Plays or pauses tile animations, as the person chose.
   *
   * @param playing - whether they play
   */
  setPlaying(playing: boolean): void {
    if (this.renderer === null) {
      return;
    }
    this.chosen = playing;
    this.applyMotion();
    this.request();
  }

  /**
   * Sets whether the stage runs. One that does not run draws only when something changes: its tile animations stand and
   * overlays that draw live are drawn with the next frame, not frame after frame.
   *
   * @param running - whether it runs
   */
  setRunning(running: boolean): void {
    if (this.running !== running) {
      this.running = running;
      this.applyMotion();
      this.request();
    }
  }

  /**
   * Sets the memory the renderer may use, such as this stage's part of what several share.
   *
   * @param bytes - the budget in bytes
   */
  setBudget(bytes: number): void {
    this.budget = bytes;
    this.renderer?.setBudget(bytes);
  }

  /**
   * Plays or pauses the renderer's animations by whether the stage runs, what the person chose and the motion setting.
   */
  private applyMotion(): void {
    const renderer = this.renderer;
    if (renderer === null) {
      return;
    }
    renderer.setLive(this.running);
    if (this.running && (this.chosen ?? !this.reducedMotion)) {
      renderer.animation.play();
    } else {
      renderer.animation.pause();
    }
  }

  /**
   * Holds the stage for a mounted view; a release that has not ended it yet is withdrawn.
   */
  hold(): void {
    if (this.releasing !== null) {
      clearTimeout(this.releasing);
      this.releasing = null;
    }
  }

  /**
   * Lets the stage go when its view unmounts: it ends after the current task unless the view holds it again at once,
   * as React's strict mode does when it mounts a component twice.
   */
  release(): void {
    if (this.releasing === null && !this.disposed) {
      this.releasing = setTimeout(() => {
        this.releasing = null;
        this.dispose();
      }, 0);
    }
  }

  /**
   * Draws the whole map into another canvas, for the overview: the renderer composes the far level it bakes in the
   * background, so the overview costs one small frame and never a second renderer.
   *
   * @param context - the overview's context
   * @param size - the overview's size in CSS pixels
   * @param pixelRatio - its device pixel ratio
   * @returns `true` when every image the overview needs was there, `false` while some are still baked
   */
  drawOverview(context: Context2D, size: Size, pixelRatio: number): boolean {
    const bounds = this.bounds;
    if (this.renderer === null || bounds === null || size.width <= 0 || size.height <= 0) {
      return false;
    }
    // The overview shows the map as it is: proposals waiting for a decision stay in the view.
    const stats = this.renderer.render(context, fitCamera(bounds, size, 0), { ...size, pixelRatio }, { pending: false });
    // The overview's frame asked the renderer for other images than the view's; the view asks again.
    this.request();
    return stats.missing === 0;
  }

  /**
   * Ends the stage: the renderer and its worker end.
   */
  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;
    this.director = null;
    this.hear(null);
    if (this.scheduled !== null) {
      this.env.cancel(this.scheduled);
      this.scheduled = null;
    }
    for (const id of [...this.overlays.keys()]) {
      this.removeOverlay(id);
    }
    this.unsubscribeAnimation?.();
    if (this.flashTimer !== null) {
      clearTimeout(this.flashTimer);
      this.flashTimer = null;
    }
    this.renderer?.dispose();
    this.renderer = null;
    this.statusListeners.clear();
    this.cameraListeners.clear();
    this.completeListeners.clear();
  }

  /**
   * Asks for a frame, once.
   */
  request(): void {
    if (this.scheduled !== null || this.disposed) {
      return;
    }
    this.scheduled = this.env.frame(() => {
      this.scheduled = null;
      // A frame that still arrives after the stage ended draws nothing and tells nobody: the page may be gone.
      if (!this.disposed) {
        this.draw();
      }
    });
  }

  /**
   * Draws a frame and asks for the next one when the renderer needs it.
   */
  private draw(): void {
    const renderer = this.renderer;
    const canvas = this.canvas;
    if (renderer === null || canvas === null || this.snapshot.lost || this.size.width <= 0) {
      return;
    }
    const context = this.env.context(canvas);
    if (context === null) {
      return;
    }
    const director = this.director;
    const directed = director === null ? null : this.direct(director);
    if (this.cam === null) {
      return;
    }
    const shake = directed?.shake ?? null;
    const camera = shake === null ? this.cam : { x: this.cam.x - shake.x, y: this.cam.y - shake.y, zoom: this.cam.zoom };
    const stats = renderer.render(context, camera, { ...this.size, pixelRatio: this.pixelRatio });
    this.clearOutside(context, camera);
    canvas.dataset.quality = stats.quality;
    const drawing = stats.missing > 0 || stats.pendingBakes > 0;
    const animated = stats.animatedShown > 0 || stats.animated > 0;
    if (stats.quality !== this.snapshot.quality || drawing !== this.snapshot.drawing || animated !== this.snapshot.animated) {
      this.publish({ quality: stats.quality, drawing, animated });
    }
    if (!drawing) {
      for (const listener of [...this.completeListeners]) {
        listener(canvas);
      }
    }
    director?.after();
    if (renderer.needsFrame() || directed?.again === true) {
      this.request();
    }
  }

  /**
   * Asks the director for the frame that is drawn next; the camera it sets asks for no frame of its own.
   *
   * @param director - the director
   * @returns what it says of the frame
   */
  private direct(director: StageDirector): DirectedFrame {
    this.directing = true;
    try {
      return director.before();
    } finally {
      this.directing = false;
    }
  }

  /**
   * Clears what was drawn outside a finite map's rectangle, such as objects placed past its edge, so the map reads as
   * a map; a map with parallax or repeating layers keeps what those draw around it.
   *
   * @param context - the view's context
   * @param exact - the camera the frame was drawn with, before it is moved to whole device pixels
   */
  private clearOutside(context: Context2D, exact: Camera): void {
    const bounds = this.bounds;
    if (!this.clipToMap || bounds === null) {
      return;
    }
    const camera = snapCamera(exact, this.pixelRatio);
    const ratio = this.pixelRatio;
    const width = Math.round(this.size.width * ratio);
    const height = Math.round(this.size.height * ratio);
    const left = Math.round((bounds.x - camera.x) * camera.zoom * ratio);
    const top = Math.round((bounds.y - camera.y) * camera.zoom * ratio);
    const right = Math.round((bounds.x + bounds.width - camera.x) * camera.zoom * ratio);
    const bottom = Math.round((bounds.y + bounds.height - camera.y) * camera.zoom * ratio);
    context.setTransform(1, 0, 0, 1, 0, 0);
    if (top > 0) {
      context.clearRect(0, 0, width, top);
    }
    if (bottom < height) {
      context.clearRect(0, bottom, width, height - bottom);
    }
    if (left > 0) {
      context.clearRect(0, Math.max(0, top), left, Math.min(height, bottom) - Math.max(0, top));
    }
    if (right < width) {
      context.clearRect(right, Math.max(0, top), width - right, Math.min(height, bottom) - Math.max(0, top));
    }
  }

  /**
   * Replaces values of the status and tells the listeners.
   *
   * @param change - the changed values
   */
  private publish(change: Partial<StageStatus>): void {
    if (this.disposed) {
      return;
    }
    this.snapshot = { ...this.snapshot, ...change };
    for (const listener of [...this.statusListeners]) {
      listener();
    }
  }

  /**
   * Draws the marks that follow the pointer and the keyboard into the SVG plate, in screen pixels.
   */
  private drawMarks(): void {
    const svg = this.marks;
    if (svg === null || this.disposed) {
      return;
    }
    const geometry = this.geometry;
    const camera = this.cam;
    const shapes: string[] = [];
    if (geometry !== null && camera !== null) {
      const screen = (point: WorldPoint): string => `${round((point.x - camera.x) * camera.zoom)},${round((point.y - camera.y) * camera.zoom)}`;
      const cellPoints = (cell: Cell): string => cellOutline(geometry, cell).map(screen).join(" ");
      const hover = this.snapshot.hover;
      if (hover !== null && this.hoverMark && !sameCell(hover, this.snapshot.cursor)) {
        shapes.push(`<polygon style="${MARK.hover}" points="${cellPoints(hover)}"><title>${escapeXml(this.words.hover)}</title></polygon>`);
      }
      if (this.hovered !== null && this.hovered.object !== this.selected?.object) {
        const corners = objectOutline(geometry, this.hovered.object);
        shapes.push(`<polygon style="${MARK.hoverObject}" points="${corners.map(screen).join(" ")}"/>`);
        const top = corners.reduce((best, point) => (point.y < best.y ? point : best), corners[0] ?? { x: 0, y: 0 });
        const x = round((top.x - camera.x) * camera.zoom);
        const y = round((top.y - camera.y) * camera.zoom - 6);
        shapes.push(`<text x="${String(x)}" y="${String(y)}" style="${MARK.label}">${escapeXml(this.hovered.label)}</text>`);
      }
      if (this.flash !== null) {
        const corners = objectOutline(geometry, this.flash.object);
        const cx = corners.reduce((sum, point) => sum + point.x, 0) / Math.max(1, corners.length);
        const cy = corners.reduce((sum, point) => sum + point.y, 0) / Math.max(1, corners.length);
        const [sx, sy] = screen({ x: cx, y: cy }).split(",");
        shapes.push(
          this.flash.still
            ? `<circle cx="${sx ?? "0"}" cy="${sy ?? "0"}" r="18" style="${MARK.flash}"/>`
            : `<circle cx="${sx ?? "0"}" cy="${sy ?? "0"}" r="12" style="${MARK.flash}"><animate attributeName="r" values="10;30;10" dur="1s" repeatCount="2"/><animate attributeName="opacity" values="1;0.3;1" dur="1s" repeatCount="2"/></circle>`,
        );
      }
      if (this.selected !== null) {
        const outline = objectOutline(geometry, this.selected.object).map(screen).join(" ");
        shapes.push(`<polygon style="${MARK.halo}" points="${outline}"/>`);
        shapes.push(`<polygon style="${MARK.selected}" points="${outline}"><title>${escapeXml(this.words.selected)}</title></polygon>`);
      }
      // The others: their brush's footprint, their cell, and a tag with their name and what they do, never color
      // alone.
      for (const peer of this.peers) {
        if (peer.cell === null) {
          continue;
        }
        const width = Math.max(1, Math.min(8, peer.footprint.width));
        const height = Math.max(1, Math.min(8, peer.footprint.height));
        const left = peer.cell.x - Math.floor((width - 1) / 2);
        const top = peer.cell.y - Math.floor((height - 1) / 2);
        for (let y = top; y < top + height; y++) {
          for (let x = left; x < left + width; x++) {
            shapes.push(`<polygon style="${MARK.peerBrush}" points="${cellPoints({ x, y })}"/>`);
          }
        }
        const points = cellOutline(geometry, peer.cell);
        shapes.push(`<polygon style="${MARK.halo}" points="${points.map(screen).join(" ")}"/>`);
        shapes.push(`<polygon style="${MARK.peer}" points="${points.map(screen).join(" ")}"/>`);
        const top0 = points.reduce((best, point) => (point.y < best.y ? point : best), points[0] ?? { x: 0, y: 0 });
        const tx = round((top0.x - camera.x) * camera.zoom);
        const ty = round((top0.y - camera.y) * camera.zoom - 6);
        shapes.push(`<text x="${String(tx)}" y="${String(ty)}" style="${MARK.peerLabel}">${escapeXml(peer.label)}</text>`);
      }
      if (this.objectMarks !== null && this.renderer !== null) {
        const renderer = this.renderer;
        const view = { ...this.size, pixelRatio: this.pixelRatio };
        const shifts = new Map<string, WorldPoint>();
        shapes.push(
          this.objectMarks((layerId, world) => {
            let shift = shifts.get(layerId);
            if (shift === undefined) {
              shift = renderer.layerShiftOf(layerId, camera, view);
              shifts.set(layerId, shift);
            }
            return { x: round((world.x + shift.x - camera.x) * camera.zoom), y: round((world.y + shift.y - camera.y) * camera.zoom) };
          }),
        );
      }
      const cursor = this.snapshot.cursor;
      if (cursor !== null) {
        const points = cellPoints(cursor);
        shapes.push(`<polygon style="${MARK.halo}" points="${points}"/>`);
        shapes.push(`<polygon style="${MARK.cursor}" points="${points}"><title>${escapeXml(this.words.cursor)}</title></polygon>`);
      }
    }
    const markup = shapes.join("");
    if (svg.dataset.marks !== markup) {
      svg.dataset.marks = markup;
      svg.innerHTML = markup;
    }
  }
}

/**
 * Returns the camera a map opens with the first time: the whole map, so the person sees where everything is; an
 * infinite map opens at its origin at 1:1. A large map stays cheap at this zoom: its cells are loaded in the
 * background anyway and its objects only near the middle (see `regions.ts`).
 *
 * @param bounds - the map's rectangle, or `null` for an infinite map
 * @param size - the view's size
 * @returns the camera
 */
export function openingCamera(bounds: WorldRect | null, size: Size): Camera {
  if (bounds === null) {
    return centerCamera({ x: 0, y: 0 }, 1, size);
  }
  return fitCamera(bounds, size);
}

/**
 * How the marks are drawn, from the interface's colors: the cursor and the selection in the accent with a halo in the
 * ground's color, so they keep their contrast over any tile; the hovered cell in a thin line of the text color.
 */
const MARK = {
  hover: "fill:none;stroke:var(--foreground);stroke-opacity:0.6;stroke-width:1",
  halo: "fill:none;stroke:var(--background);stroke-width:5;stroke-linejoin:round",
  cursor: "fill:none;stroke:var(--primary);stroke-width:2.5;stroke-linejoin:round",
  selected: "fill:none;stroke:var(--primary);stroke-width:2;stroke-dasharray:6 4;stroke-linejoin:round",
  hoverObject: "fill:none;stroke:var(--foreground);stroke-opacity:0.75;stroke-width:1;stroke-linejoin:round",
  label: "font:500 12px var(--font-sans, system-ui);fill:var(--foreground);paint-order:stroke;stroke:var(--background);stroke-width:4px;stroke-linejoin:round",
  flash: "fill:none;stroke:var(--primary);stroke-width:3",
  peer: "fill:none;stroke:var(--live);stroke-width:2;stroke-linejoin:round",
  peerBrush: "fill:var(--live);fill-opacity:0.12;stroke:var(--live);stroke-opacity:0.6;stroke-width:1;stroke-dasharray:3 3",
  peerLabel: "font:500 12px var(--font-sans, system-ui);fill:var(--foreground);paint-order:stroke;stroke:var(--background);stroke-width:4px;stroke-linejoin:round",
} as const;

/**
 * Draws the marks of the object tools as SVG markup, placing points of a layer's map pixels on the screen with the
 * projector it is given.
 */
export type ObjectMarkBuilder = (project: (layerId: string, world: WorldPoint) => { readonly x: number; readonly y: number }) => string;

/** Someone else on the map, as the marks show them. */
export interface PeerMark {
  /** Tells peers apart: their connection. */
  readonly key: string;
  /** The tag: their name, with their tool and layer when they paint. */
  readonly label: string;
  /** The cell under their pointer or cursor, or `null` while they are elsewhere. */
  readonly cell: Cell | null;
  /** The size of their brush in cells; 1 by 1 for one cell. */
  readonly footprint: { readonly width: number; readonly height: number };
}

/**
 * Rounds a screen coordinate to a tenth of a pixel, which keeps the SVG text short.
 *
 * @param value - the coordinate
 * @returns the rounded coordinate
 */
function round(value: number): number {
  return Math.round(value * 10) / 10;
}

/**
 * Escapes text for XML.
 *
 * @param value - the text
 * @returns the escaped text
 */
function escapeXml(value: string): string {
  return value.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

/**
 * Tells whether two cells are the same.
 *
 * @param a - one cell, or `null`
 * @param b - the other, or `null`
 * @returns `true` when both are `null` or name the same cell
 */
export function sameCell(a: Cell | null, b: Cell | null): boolean {
  return a === b || (a !== null && b !== null && a.x === b.x && a.y === b.y);
}

/**
 * Returns a cell's outline in world pixels: a rectangle, a diamond or a hexagon.
 *
 * @param geometry - the map's geometry
 * @param cell - the cell
 * @returns the corners
 */
export function cellOutline(geometry: MapGeometry, cell: Cell): WorldPoint[] {
  if (geometry.orientation === "orthogonal") {
    const rect = geometry.cellRect(cell.x, cell.y);
    return [
      { x: rect.x, y: rect.y },
      { x: rect.x + rect.width, y: rect.y },
      { x: rect.x + rect.width, y: rect.y + rect.height },
      { x: rect.x, y: rect.y + rect.height },
    ];
  }
  return geometry.cellPolygon(cell.x, cell.y);
}

/**
 * Returns an object's outline in world pixels: its box, turned by its rotation, and projected on maps whose objects
 * live in Tiled's projected space.
 *
 * @param geometry - the map's geometry
 * @param object - the object
 * @returns the corners
 */
export function objectOutline(geometry: MapGeometry, object: RenderObject): WorldPoint[] {
  let box: WorldRect;
  if (object.points !== undefined && object.points.length > 0 && (object.shape === "polygon" || object.shape === "polyline")) {
    const xs = object.points.map((point) => point.x);
    const ys = object.points.map((point) => point.y);
    const minX = Math.min(...xs);
    const minY = Math.min(...ys);
    box = { x: minX, y: minY, width: Math.max(...xs) - minX, height: Math.max(...ys) - minY };
  } else if (object.gid !== 0) {
    const width = object.width > 0 ? object.width : geometry.cellWidth;
    const height = object.height > 0 ? object.height : geometry.cellHeight;
    box = { x: 0, y: -height, width, height };
  } else if (object.shape === "point" || (object.width === 0 && object.height === 0)) {
    box = { x: -4, y: -4, width: 8, height: 8 };
  } else {
    box = { x: 0, y: 0, width: object.width, height: object.height };
  }
  const angle = (object.rotation * Math.PI) / 180;
  const cos = Math.cos(angle);
  const sin = Math.sin(angle);
  const corners = [
    { x: box.x, y: box.y },
    { x: box.x + box.width, y: box.y },
    { x: box.x + box.width, y: box.y + box.height },
    { x: box.x, y: box.y + box.height },
  ].map((corner) => ({ x: object.x + corner.x * cos - corner.y * sin, y: object.y + corner.x * sin + corner.y * cos }));
  const [a, b, c, d, e, f] = geometry.objectMatrix();
  return corners.map((point) => ({ x: a * point.x + c * point.y + e, y: b * point.x + d * point.y + f }));
}

/**
 * Returns the image tiles of the renderer that a rectangle of cells meets, for invalidating an overlay.
 *
 * @param geometry - the map's geometry
 * @param x0 - the first column
 * @param y0 - the first row
 * @param x1 - the last column, inclusive
 * @param y1 - the last row, inclusive
 * @returns the image tiles
 */
export function imageTilesOfCells(geometry: MapGeometry, x0: number, y0: number, x1: number, y1: number): { chunkX: number; chunkY: number }[] {
  const a = geometry.cellRect(x0, y0);
  const b = geometry.cellRect(x1, y1);
  const left = Math.min(a.x, b.x);
  const top = Math.min(a.y, b.y);
  const right = Math.max(a.x + a.width, b.x + b.width);
  const bottom = Math.max(a.y + a.height, b.y + b.height);
  const out: { chunkX: number; chunkY: number }[] = [];
  for (let iy = Math.floor(top / IMAGE_SIZE); iy <= Math.floor((bottom - 1) / IMAGE_SIZE); iy++) {
    for (let ix = Math.floor(left / IMAGE_SIZE); ix <= Math.floor((right - 1) / IMAGE_SIZE); ix++) {
      out.push({ chunkX: ix, chunkY: iy });
    }
  }
  return out;
}

/** The rectangle of an image tile, for overlays that draw per tile. */
export type ImageTile = ChunkRect;
