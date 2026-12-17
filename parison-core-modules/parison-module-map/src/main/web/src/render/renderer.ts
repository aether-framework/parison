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
 * The map renderer: composes cached image tiles into a canvas, keeps the cache filled and patched, runs tile
 * animations and draws overlays through painters.
 *
 * @remarks
 * The renderer has no user interface of its own; the map view builds on it. Give a {@link MapRenderer} a
 * {@link RenderMap} (the layers in drawing order, groups flattened with `flattenLayers` of `layers/layers.ts`) and
 * the tilesets with their images, call `render` per frame, and use `cellAt` and `objectsAt` for pointer and keyboard
 * input. Overlays draw through a `MapPainter` (`painter.ts`), never on the canvas.
 *
 * @packageDocumentation
 */

import { AnimationClock, cellKey, isDue, nextChangeOf, oldestFirst, scanImage } from "./layers/animation.ts";
import type { ImageScan } from "./layers/animation.ts";
import { bakeChunk, chunkImageSize, ClosedImageError, reachArea, requireOpen, scratchFrom } from "./bake/bake.ts";
import type { BakeInput, BakeLayer, ChunkReader, Scratch } from "./bake/bake.ts";
import { mainThreadBackend, PREFETCH_PRIORITY, workerBackend } from "./bake/bakery.ts";
import type { BakeBackend, BakedImage, BakeJob, WorkerPort } from "./bake/bakery.ts";
import { ChunkCache } from "./bake/cache.ts";
import { drawTinted } from "./bake/tint.ts";
import {
  CHUNK_CELLS,
  IMAGE_SIZE,
  MIP_LEVELS,
  NO_SHIFT,
  chunkKey,
  deviceOrigin,
  deviceRect,
  imageRect,
  imagesOf,
  intersects,
  layerShift,
  mipLevelFor,
  parseChunkKey,
  snapCamera,
  visibleImages,
  worldAt,
} from "./geometry.ts";
import type { Camera, Cell, ChunkRange, MipLevel, ScreenPoint, ViewSize, WorldPoint, WorldRect } from "./geometry.ts";
import { CutOuts } from "./figures/cutouts.ts";
import type { CoverLayer, CutOut } from "./figures/cutouts.ts";
import type { FigureSource, StageFigure } from "./figures/figure.ts";
import { ABOVE_ALL, byLevel, findDepth, NO_HINT, onDevice, sortsFigures } from "./figures/place.ts";
import type { DepthHint, FigurePlace } from "./figures/place.ts";
import { ObjectIndex } from "./hit.ts";
import { compositeOf, isNeutralTint, layerShows, parseTint, planBands } from "./layers/layers.ts";
import type { Band, DrawStep, ImageRenderLayer, ObjectRenderLayer, RenderMap, RenderObject, TileRenderLayer } from "./layers/layers.ts";
import { hitsObject, objectBounds, sortForDrawing } from "./layers/objects.ts";
import { MapGeometry } from "./orientation.ts";
import type { GridShape } from "./orientation.ts";
import {
  LIGHT_THEME,
  MapPainter,
  describeItem,
  drawScreenItems,
  drawWorldItems,
  isWorldSized,
  itemHits,
  placeLabels,
} from "./painter.ts";
import type { MapOverlay, PaintItem, PainterTheme, PlacedLabel } from "./painter.ts";
import { FRAME_WORK_BUDGET, QualityLadder } from "./quality.ts";
import { browserSurfaces, imageSize } from "./surface.ts";
import type { Context2D, DrawableImage, Surface, SurfaceFactory } from "./surface.ts";
import { chooseImage, resolveVariants, TileAtlas, tileBounds } from "./layers/tiles.ts";
import type { AtlasTileset, VariantImage, VariantSelection } from "./layers/tiles.ts";

/** The default memory budget: 192 MiB of decoded pixels for images, shadows, scratch and copies together. */
export const DEFAULT_CACHE_BYTES = 192 * 1024 * 1024;

/** The cache keeps at least this many bytes (or a quarter of a smaller budget), whatever else uses the budget. */
const MIN_CACHE_BYTES = 16 * 1024 * 1024;

/** A chunk with more changed cells than this is baked again instead of patched cell by cell. */
const PATCH_LIMIT = 128;

/** How many far-level images are asked for ahead at a time. */
const PREFETCH_BATCH = 8;

/** An overlay's image tile with at most this many shapes is drawn every frame instead of baked. */
const LIGHT_OVERLAY_ITEMS = 32;

/** The shift of an overlay that belongs to no layer. */
const UNSHIFTED: WorldPoint = Object.freeze({ x: 0, y: 0 });

/** Owns the names of figures without a picture among the labels, and figures among what lies under a point. */
const FIGURES = ":figures";

/** The radius of the dot that stands for a figure without a picture, in screen pixels. */
const DOT_RADIUS = 4;

/** How many label widths are remembered. */
const LABEL_WIDTHS = 4096;

/** How the renderer bakes. */
export type BakingMode = "auto" | "main" | (() => WorkerPort);

/** Something that went wrong while drawing; the frame went on without it. */
export interface RenderProblem {
  /**
   * What failed: baking an image, patching one, stepping an animation, an overlay, an image layer, a tileset image
   * that was closed before the renderer got its replacement, copying images for the worker, tiles too large to follow
   * across images, or figures: their source threw and was switched off, or one of them cannot be drawn as it was given,
   * which is reported once.
   */
  readonly kind: "bake" | "patch" | "animation" | "overlay" | "image-layer" | "tileset-image" | "atlas-copy" | "clipped-tiles" | "figures";
  /** The cache key, overlay id or figure id concerned, when there is one. */
  readonly key?: string;
  /** What was thrown, when something was. */
  readonly error?: unknown;
}

/** What a renderer is made with. */
export interface MapRendererOptions {
  /** The map, in any orientation. */
  readonly map: RenderMap;
  /** The tilesets with their images and image variants. */
  readonly tilesets: readonly AtlasTileset<VariantImage>[];
  /** Makes offscreen surfaces; the browser's by default. */
  readonly surfaces?: SurfaceFactory;
  /**
   * Where images are baked: `auto` (the default) in a worker where the browser has `Worker`, `OffscreenCanvas` and
   * `createImageBitmap`, else on the main thread; `main` always on the main thread; or a function that starts a worker.
   */
  readonly baking?: BakingMode;
  /**
   * The memory budget in bytes; {@link DEFAULT_CACHE_BYTES} by default. Cached images get what the worker's copies of
   * the tileset images, the copies of cells kept for patching, scratch surfaces and tinted copies leave, at least
   * 16 MiB.
   */
  readonly cacheBytes?: number;
  /** Whether the person prefers reduced motion: animations then start paused on their first frame. */
  readonly reducedMotion?: boolean;
  /** The selected variants; none by default. */
  readonly variants?: VariantSelection;
  /** The base value of each variant dimension, shown while none is selected. */
  readonly variantBases?: VariantSelection;
  /** The colors of overlays; the light theme by default. */
  readonly theme?: PainterTheme;
  /** The clock in milliseconds; `performance.now` by default. */
  readonly now?: () => number;
  /** Called when something changed that the next frame shows: an image baked or patched, an overlay invalidated. */
  readonly onInvalidate?: () => void;
  /** Called when an overlay threw and was switched off. */
  readonly onOverlayError?: (id: string, error: unknown) => void;
  /** Called when something else went wrong; the renderer goes on without it and tries again where that helps. */
  readonly onError?: (problem: RenderProblem) => void;
}

/** How a frame is drawn. */
export interface FrameOptions {
  /**
   * Whether overlays of what is not part of the map yet (`MapOverlay.pending`) are drawn: `true` (the default) for
   * the view a person works in, `false` for a picture of the map as it is, such as the overview.
   */
  readonly pending?: boolean;
}

/** What a frame did, for tests and measurements. */
export interface FrameStats {
  /** The main-thread milliseconds the frame took, without {@link FrameStats.embedder}. */
  readonly work: number;
  /** The zoom level drawn. */
  readonly level: MipLevel;
  /** Images drawn. */
  readonly drawn: number;
  /** Visible images with content that were missing, drawn from a stand-in or not at all. */
  readonly missing: number;
  /** Images whose animated tiles were stepped to the current frame. */
  readonly animated: number;
  /** Images whose animated tiles were due but left for a later frame. */
  readonly animationsWaiting: number;
  /** Images shown that hold animated tiles; with `animated`, the rate at which each steps. */
  readonly animatedShown: number;
  /** Figures drawn, those that met the view. */
  readonly figures: number;
  /** Figures put together anew with what stands in front of them; the others behind something were kept. */
  readonly cutOuts: number;
  /** The milliseconds the source of the figures took, which are part of no other number here. */
  readonly embedder: number;
  /** Jobs waiting or running. */
  readonly pendingBakes: number;
  /** The bytes in the cache. */
  readonly cacheBytes: number;
  /** The bytes used beside the cache: shadows, scratch, the worker's copies, tinted copies, cut-outs. */
  readonly otherBytes: number;
  /** The quality step, as `data-quality` shows it. */
  readonly quality: string;
}

/** An object found under a point. */
export interface ObjectHit {
  /** The layer. */
  readonly layerId: string;
  /** The object. */
  readonly object: RenderObject;
}

/** An overlay item found under a point. */
export interface OverlayHit {
  /** The overlay. */
  readonly overlayId: string;
  /** The item's words. */
  readonly description: string;
}

/** A cached image. */
interface Cached {
  /** The image to draw. */
  image: DrawableImage;
  /** The surface, when the image can be drawn into. */
  surface: Surface | null;
  /** The bitmap, when it came from the worker. */
  bitmap: ImageBitmap | null;
  /** Whether its content is outdated and baked again while it is still shown. */
  stale: boolean;
  /** For an image with animated tiles: the animation time of their next frame change, `-Infinity` when due at once. */
  nextChange: number;
  /** For an image with animated tiles: the wall time they were last stepped, `-Infinity` before the first step. */
  drawnAt: number;
  /** The image tile, `x,y`. */
  readonly tile: string;
  /** Rises whenever the content changes, so mosaics know which of their members to copy again. */
  version: number;
  /** For a mosaic: the version of each member image it holds, by image tile. */
  members?: Map<string, number>;
}

/** An image tile a frame shows of a band. */
interface TileRecord {
  /** The image tile's column. */
  readonly ix: number;
  /** The image tile's row. */
  readonly iy: number;
  /** The image at the frame's level, or `undefined` while it is baked. */
  readonly entry: Cached | undefined;
  /** How to draw it or its stand-in on its own, or `undefined` when there is nothing to show. */
  readonly placement: Placement | undefined;
}

/** A figure that meets the view, ready to be drawn. */
interface StandingFigure {
  /** The figure's id. */
  readonly id: string;
  /** Its picture or dot in world pixels. */
  readonly item: PaintItem;
  /** Where it stands, in world pixels. */
  readonly foot: WorldPoint;
  /** The label of a figure without a picture. */
  readonly label: PaintItem | undefined;
  /** Its picture or dot in device pixels. */
  readonly placed: PaintItem;
  /** What it covers, in device pixels. */
  readonly bounds: WorldRect;
  /** The figure with what stands in front of it, or `null` when nothing does. */
  readonly cutOut: CutOut | null;
}

/** An overlay and what it recorded. */
interface OverlayState {
  /** The overlay. */
  readonly overlay: MapOverlay;
  /** The recorded items per image tile. */
  readonly chunks: Map<string, readonly PaintItem[]>;
  /** The items of the last live frame. */
  live: readonly PaintItem[];
  /** Whether it threw and is off. */
  failed: boolean;
}

/** An object layer's index and the objects it was built from. */
interface ObjectLayerState {
  /** The objects the index holds. */
  objects: ReadonlyMap<string, RenderObject>;
  /** The index. */
  readonly index: ObjectIndex;
}

/** A copy of a chunk of cells, to find the cells an edit changed. */
interface Shadow {
  /** The cells when last seen. */
  cells: Uint32Array;
  /** The array the source handed out then; a source that hands out another may hold other cells. */
  seen: Uint32Array | null;
}

/** One image to draw in the frame. */
interface Placement {
  /**
   * The cached image, read when composing: stepping an animation may turn a worker's bitmap into a surface after the
   * frame gathered it, and the bitmap is closed then.
   */
  readonly entry: Cached;
  /** Its key. */
  readonly key: string;
  /** The device rectangle's left. */
  readonly x: number;
  /** The device rectangle's top. */
  readonly y: number;
  /** The device rectangle's width. */
  readonly w: number;
  /** The device rectangle's height. */
  readonly h: number;
}

/** A due animation step. */
interface DueStep {
  /** The image's key. */
  readonly key: string;
  /** The image. */
  readonly entry: Cached;
  /** The band. */
  readonly band: Band;
  /** The image tile's column. */
  readonly ix: number;
  /** The image tile's row. */
  readonly iy: number;
  /** What the image holds. */
  readonly scan: ImageScan;
  /** When it was last stepped. */
  readonly drawnAt: number;
  /** When its tiles change next. */
  readonly nextChange: number;
}

/** A step of a frame with the images it shows. */
interface Pass {
  /** The step. */
  readonly step: DrawStep;
  /** The images in view; none for a step that is no band. */
  readonly tiles: TileRecord[];
  /** The band's shift in world pixels. */
  readonly shift: WorldPoint;
  /** The image tiles in view. */
  readonly range: ChunkRange;
}

/** What a frame asks for while it gathers its images. */
interface Asking {
  /** The time of the animated tiles. */
  readonly time: number;
  /** When the frame started. */
  readonly start: number;
  /** How long an animation step waits at least for the next. */
  readonly interval: number;
  /** Takes the images whose animated tiles are due. */
  readonly due: DueStep[];
}

/** The images a frame shows. */
interface Gathered {
  /** The steps with their images, bottom first. */
  readonly passes: readonly Pass[];
  /** How many images there are to draw, stand-ins included. */
  readonly drawn: number;
  /** How many are not baked yet. */
  readonly missing: number;
  /** How many there will be. */
  readonly total: number;
  /** How many of those there are hold animated tiles. */
  readonly animatedShown: number;
}

/** The division of the layers that is shown until the images of a new one are there. */
interface Interim {
  /** The levels that divided the layers. */
  readonly levels: ReadonlySet<string | null>;
  /** Where figures stood that named no layer. */
  readonly place: FigurePlace;
  /** The steps of that division with the layers as they are now. */
  readonly steps: readonly DrawStep[];
  /** When it is given up at the latest, or `null` until the first frame that shows it. */
  until: number | null;
}

/** How long the division before is shown at most, in milliseconds: an image that cannot be baked must not keep it. */
const INTERIM_MS = 1000;

/**
 * Returns whether figures divide the layers in the same places.
 *
 * @param a - the levels
 * @param b - other levels
 * @returns `true` when both hold the same
 */
function sameLevels(a: ReadonlySet<string | null>, b: ReadonlySet<string | null>): boolean {
  return a.size === b.size && [...a].every((level) => b.has(level));
}

/**
 * The renderer of one map view, in any of Tiled's orientations.
 *
 * @remarks
 * The map is drawn in square image tiles of 512 map pixels, per band of layers and zoom level (1, 1/2, 1/4, 1/8), so
 * no image exceeds 512 by 512 pixels whatever the cell size or orientation. A frame composes the images of the visible
 * tiles at the level nearest above the view's scale; images still being baked show a stand-in from another level or
 * their previous content. Tiles where a band holds nothing are skipped without an image. Images are baked in a worker,
 * or on the main thread within the frame's allowance. Edits reach the cache through the layers' chunk subscriptions
 * and are patched into every cached level.
 *
 * Nothing that goes wrong while drawing stops a frame: a bake, a patch, an animation step or an overlay that throws is
 * dropped, reported through `onError` or `onOverlayError`, and tried again where that can help.
 *
 * Not thread-safe; use it from the main thread. Call {@link MapRenderer.render} from `requestAnimationFrame` while
 * {@link MapRenderer.needsFrame} says so, and whenever `onInvalidate` fires or the camera moves.
 *
 * <h2>Tileset images</h2>
 * The renderer draws with the images it is given and never closes them, but it cannot outlive them: hand it the new
 * images with {@link MapRenderer.setTilesets} before the old ones are released. With `useAssetBitmaps`, call
 * `setTilesets` in a layout effect of the component that holds the bitmaps, which runs before anything else draws. An
 * image that was closed anyway is noticed (`tileset-image`), and the work that met it is done again after the next
 * `setTilesets`.
 *
 * @example
 * ```ts
 * const renderer = new MapRenderer({ map, tilesets, reducedMotion, onInvalidate: () => schedule() });
 * function frame() {
 *   const stats = renderer.render(context, camera, { width: 1200, height: 800, pixelRatio: devicePixelRatio });
 *   canvas.dataset.quality = stats.quality;
 *   if (renderer.needsFrame()) schedule();
 * }
 * ```
 */
export class MapRenderer {
  /** The map. */
  private map: RenderMap;
  /** The map's geometry. */
  private geometry: MapGeometry;
  /** The tilesets as given. */
  private tilesets: readonly AtlasTileset<VariantImage>[];
  /** The atlas for the current variants. */
  private atlas: TileAtlas;
  /** The next atlas version. */
  private atlasVersion = 1;
  /** The selected variants. */
  private variants: VariantSelection;
  /** The base value of each dimension. */
  private bases: VariantSelection;
  /** The highlighted layer, or `null`. */
  private highlight: string | null = null;
  /** Says which figures there are, or `null` without any. */
  private figures: FigureSource | null = null;
  /** Whether the figures' source threw and is off. */
  private figuresFailed = false;
  /** What is known of the layers figures stand among. */
  private hint: DepthHint = NO_HINT;
  /** Where figures stand that name no layer. */
  private figurePlace: FigurePlace = ABOVE_ALL;
  /** The levels that divide the layers. */
  private levels: ReadonlySet<string | null> = new Set();
  /** The division before this one while the images of this one are not there yet. */
  private interim: Interim | null = null;
  /** The level each figure in view was drawn on last. */
  private readonly drawnOn = new Map<string, string | null>();
  /**
   * The layers figures named so far as theirs. A level stays once it was used, so a figure that goes back and forth
   * between two levels bakes nothing anew.
   */
  private readonly usedLayers = new Set<string>();
  /** The figures and layers already reported, so a fault is told once and not with every frame. */
  private readonly toldFigures = new Set<string>();
  /** The world-sized items of the figures the last frame drew, in drawing order. */
  private lastFigures: StandingFigure[] = [];
  /** The drawing plan. */
  private steps: DrawStep[] = [];
  /** The bands each layer is in. */
  private bandsOf = new Map<string, Band[]>();
  /** Surfaces. */
  private readonly surfaces: SurfaceFactory;
  /** Scratch surfaces for main-thread baking and patching. */
  private scratch: Scratch;
  /** The memory budget in all. */
  private budget: number;
  /** Whether live overlays ask for frames. */
  private live = true;
  /** The cache. */
  private readonly cache: ChunkCache<Cached>;
  /** The cache keys by image tile. */
  private readonly keysByTile = new Map<string, Set<string>>();
  /** The last key shown per band slot, tile and level, the stand-in while a band is baked anew. */
  private readonly slots = new Map<string, string>();
  /** Where images are baked. */
  private backend: BakeBackend;
  /** Copies of the cells last seen per layer and chunk. */
  private readonly shadows = new Map<string, Map<string, Shadow>>();
  /** The chunk subscriptions per tile layer, with the source they listen to. */
  private readonly subscriptions = new Map<string, { readonly source: TileRenderLayer["cells"]; readonly stop: () => void }>();
  /** The object indexes per object layer. */
  private readonly objectLayers = new Map<string, ObjectLayerState>();
  /** What each band holds per image tile, by band key and tile. */
  private readonly scans = new Map<string, Map<string, ImageScan>>();
  /** The overlays in drawing order. */
  private readonly overlays = new Map<string, OverlayState>();
  /** The animation clock. */
  private readonly clock: AnimationClock;
  /** The quality ladder. */
  private readonly ladder = new QualityLadder();
  /** The colors of overlays. */
  private theme: PainterTheme;
  /** The clock. */
  private readonly now: () => number;
  /** Called when the next frame has something new. */
  private readonly onInvalidate: () => void;
  /** Called when an overlay fails. */
  private readonly onOverlayError: (id: string, error: unknown) => void;
  /** Called when something else fails. */
  private readonly onError: (problem: RenderProblem) => void;
  /** Tinted copies of image layers' images. */
  private readonly tinted = new Map<string, { readonly source: DrawableImage; readonly tint: string; readonly surface: Surface }>();
  /** Keys that failed: how often, and when they may be tried again. */
  private readonly failures = new Map<string, { count: number; until: number }>();
  /** The keys the current frame asked for. */
  private requested = new Set<string>();
  /** The keys asked for ahead, with the slot they fill. */
  private readonly prefetchKeys = new Map<string, string>();
  /** How far the far-level prefetch got, per band key: the next tile's index. */
  private readonly prefetchCursor = new Map<string, number>();
  /** The bytes of the worker's copies of the tileset images. */
  private workerCopyBytes = 0;
  /** Label widths by size, font and text. */
  private readonly labelWidths = new Map<string, number>();
  /** The labels the last frame placed, with their overlay, in screen pixels. */
  private lastLabels: { readonly overlayId: string; readonly label: PlacedLabel }[] = [];
  /** The recent average main-thread cost of recording one image's animation step, in milliseconds. */
  private stepCost = 0;
  /**
   * How many images a frame may step. A canvas rasterizes what was drawn into it when it is next drawn from, so most
   * of a step's cost lands in the composing of the frame, after the allowance was checked; the limit is therefore
   * steered by the whole frame's time: lowered when a frame with steps went over the budget, raised by one when a
   * frame left images waiting and stayed well under it.
   */
  private stepLimit = 8;
  /** The figures with what stands in front of them. */
  private readonly cutOuts: CutOuts;
  /** The bytes of the cut-outs the cache's budget was last worked out with. */
  private cutOutBytes = 0;
  /** The milliseconds the source of the figures took in the last frame. */
  private embedderTime = 0;
  /** The last content version handed out. */
  private contentVersion = 0;
  /** Whether the last frame showed animated tiles. */
  private showedAnimation = false;
  /** Whether the last frame missed images it asked for. */
  private lastMissing = false;
  /** Whether the last frame left work for later. */
  private deferred = false;
  /** Whether the last frame asked for the next one. */
  private expectFrame = false;
  /** Whether {@link MapRenderer.dispose} ran. */
  private disposed = false;

  /**
   * Makes a renderer.
   *
   * @param options - the map, tilesets and settings
   */
  constructor(options: MapRendererOptions) {
    this.map = options.map;
    this.geometry = new MapGeometry(options.map);
    this.tilesets = options.tilesets;
    this.variants = options.variants ?? new Map();
    this.bases = options.variantBases ?? new Map();
    this.surfaces = options.surfaces ?? browserSurfaces();
    this.scratch = scratchFrom((width, height) => this.surfaces.create(width, height));
    this.cutOuts = new CutOuts(this.surfaces);
    this.now = options.now ?? (() => performance.now());
    this.onInvalidate = options.onInvalidate ?? (() => undefined);
    this.onOverlayError = options.onOverlayError ?? (() => undefined);
    this.onError = options.onError ?? (() => undefined);
    this.theme = options.theme ?? LIGHT_THEME;
    this.budget = options.cacheBytes ?? DEFAULT_CACHE_BYTES;
    this.cache = new ChunkCache<Cached>(this.budget, (key, value) => this.free(key, value));
    this.clock = new AnimationClock(options.reducedMotion !== true, this.now());
    this.clock.subscribe(() => this.invalidate());
    this.atlas = this.makeAtlas();
    this.backend = this.mainBackend();
    this.startWorker(options.baking ?? "auto");
    this.applyMap(null);
  }

  /**
   * Returns the tile animations' controls: whether they run, and play and pause.
   *
   * @returns the controls
   */
  get animation(): { readonly playing: boolean; play(): void; pause(): void } {
    const clock = this.clock;
    const now = this.now;
    return {
      get playing(): boolean {
        return clock.playing;
      },
      play: () => clock.play(now()),
      pause: () => clock.pause(now()),
    };
  }

  /**
   * Returns where images are baked now.
   *
   * @returns `worker` or `main`
   */
  get bakingIn(): "worker" | "main" {
    return this.backend.kind;
  }

  /**
   * Listens for play and pause of the animations, for a pause control's state.
   *
   * @param listener - called after either
   * @returns a function that stops listening
   */
  subscribeAnimation(listener: () => void): () => void {
    return this.clock.subscribe(listener);
  }

  /**
   * Replaces the map: layers, their properties, their cells and objects, its grid. Cached images of bands whose content
   * is unchanged stay; changed objects and cells are patched; a band that changed is baked anew, its old images shown
   * meanwhile. A new grid (cell size, orientation, stagger) starts over.
   *
   * @param map - the map
   */
  setMap(map: RenderMap): void {
    const previous = this.map;
    this.map = map;
    if (gridChanged(previous, map)) {
      this.geometry = new MapGeometry(map);
      this.resetAll();
      this.newAtlas();
      this.applyMap(null);
      return;
    }
    this.applyMap(previous);
  }

  /**
   * Replaces the tilesets, such as when an image loaded, a tileset was edited or a file got a new revision; the map is
   * baked anew, the old images shown meanwhile. Call it before the old images are released (see the class comment).
   *
   * @param tilesets - the tilesets
   */
  setTilesets(tilesets: readonly AtlasTileset<VariantImage>[]): void {
    this.tilesets = tilesets;
    this.newAtlas();
  }

  /**
   * Selects variants: layers bound to variants show or hide, and tileset and image layer images switch.
   *
   * @param variants - the selected value per dimension
   * @param bases - the base value per dimension, which a dimension without a selected value shows; as before when absent
   */
  setVariants(variants: VariantSelection, bases: VariantSelection = this.bases): void {
    this.variants = variants;
    this.bases = bases;
    this.replan();
    this.newAtlas();
  }

  /**
   * Highlights a layer: it is drawn as it is and every other layer dimmed. Changing it bakes the visible images anew
   * once, as their bands split differently.
   *
   * @param layerId - the layer, or `null` for none
   */
  setHighlight(layerId: string | null): void {
    if (this.highlight !== layerId) {
      this.highlight = layerId;
      this.replan();
      this.invalidate();
    }
  }

  /**
   * Draws figures between the layers of the map, each at its depth. Their source is asked once for every frame, and the
   * renderer asks for frames as for an overlay that draws live. The map's cached images stay as they are while figures
   * move; only a level used for the first time splits the images around it once.
   *
   * @param source - says which figures there are, or `null` for none any more
   * @param hint - what is known of the layers they stand among
   */
  setFigures(source: FigureSource | null, hint: DepthHint = NO_HINT): void {
    this.figures = source;
    this.figuresFailed = false;
    this.hint = hint;
    this.toldFigures.clear();
    if (source === null) {
      this.usedLayers.clear();
      this.lastFigures = [];
      this.cutOuts.clear();
    }
    this.replan();
    this.invalidate();
  }

  /**
   * Returns where figures stand that name no layer, and who says so.
   *
   * @returns the place; above every layer while there are no figures
   */
  get depth(): FigurePlace {
    return this.figurePlace;
  }

  /**
   * Sets the colors of overlays; their cached images are drawn anew.
   *
   * @param theme - the theme
   */
  setTheme(theme: PainterTheme): void {
    if (this.theme !== theme) {
      this.theme = theme;
      this.labelWidths.clear();
      this.dropCached((key) => key.startsWith("o:"));
      this.invalidate();
    }
  }

  /**
   * Adds an overlay over the map, above every layer, after the overlays added before it.
   *
   * @param overlay - the overlay
   * @returns a function that removes it
   * @throws Error if an overlay of the same id is on
   */
  addOverlay(overlay: MapOverlay): () => void {
    if (this.overlays.has(overlay.id)) {
      throw new Error(`An overlay with the id "${overlay.id}" is already on the map`);
    }
    const state: OverlayState = { overlay, chunks: new Map(), live: [], failed: false };
    this.overlays.set(overlay.id, state);
    this.invalidate();
    return () => {
      if (this.overlays.get(overlay.id) === state) {
        this.overlays.delete(overlay.id);
        this.dropCached((key) => key.startsWith(`o:${overlay.id}:`));
        this.invalidate();
      }
    };
  }

  /**
   * Tells the renderer that an overlay's static part changed, so it records and bakes the image tiles anew.
   *
   * @param id - the overlay
   * @param chunks - the changed image tiles, or `all`
   */
  invalidateOverlay(id: string, chunks: readonly { readonly chunkX: number; readonly chunkY: number }[] | "all"): void {
    const state = this.overlays.get(id);
    if (state === undefined) {
      return;
    }
    if (chunks === "all") {
      state.chunks.clear();
      this.dropCached((key) => key.startsWith(`o:${id}:`));
    } else {
      for (const { chunkX, chunkY } of chunks) {
        const position = chunkKey(chunkX, chunkY);
        state.chunks.delete(position);
        this.dropCached((key) => key.startsWith(`o:${id}:${position}:`));
      }
    }
    this.invalidate();
  }

  /**
   * Sets whether overlays that draw live ask for a frame after every frame. While they do not, they are still drawn with
   * every frame something else asks for.
   *
   * @param live - whether they ask for frames
   */
  setLive(live: boolean): void {
    if (this.live !== live) {
      this.live = live;
      this.invalidate();
    }
  }

  /**
   * Changes the memory budget, such as when several renderers share one. Images over a smaller budget go at once, but
   * never those the last frame showed.
   *
   * @param bytes - the budget in bytes
   */
  setBudget(bytes: number): void {
    if (this.budget !== bytes) {
      this.budget = bytes;
      this.updateBudget();
    }
  }

  /**
   * Forgets every surface the renderer drew, after the browser took the memory of its canvases: their pixels are gone
   * though the surfaces are still there. The next frames draw all of them anew. What was read of the map stays.
   */
  surfacesLost(): void {
    if (this.disposed) {
      return;
    }
    this.backend.cancel(() => true);
    this.cache.clear();
    this.slots.clear();
    this.prefetchKeys.clear();
    this.prefetchCursor.clear();
    this.tinted.clear();
    this.cutOuts.clear();
    this.failures.clear();
    this.scratch = scratchFrom((width, height) => this.surfaces.create(width, height));
    this.updateBudget();
    this.invalidate();
  }

  /**
   * Returns whether another frame is needed without the camera moving: an animation runs on screen, images the view
   * needs are being baked, figures on a new level divide the layers anew, a frame left work for later, or an overlay draws live or there are figures and
   * {@link MapRenderer.setLive} was not switched off.
   *
   * @returns `true` when another frame should follow
   */
  needsFrame(): boolean {
    return (this.clock.playing && this.showedAnimation) || (this.lastMissing && this.backend.size > 0) || this.deferred || this.interim !== null
      || (this.live && this.figures !== null && !this.figuresFailed)
      || (this.live && [...this.overlays.values()].some((state) => !state.failed && state.overlay.drawLive !== undefined));
  }

  /**
   * Draws a frame.
   *
   * @param context - the view's context, its canvas sized to the view times the pixel ratio
   * @param exact - the camera; the frame is drawn with it moved to whole device pixels, see {@link snapCamera}
   * @param view - the view's size
   * @param options - how the frame is drawn; every overlay by default
   * @returns what the frame did
   * @throws Error if the renderer was disposed
   */
  render(context: Context2D, exact: Camera, view: ViewSize, options: FrameOptions = {}): FrameStats {
    if (this.disposed) {
      throw new Error("The renderer was disposed");
    }
    const start = this.now();
    const camera = snapCamera(exact, view.pixelRatio);
    const figures = this.figuresOf(camera, view, start);
    // What the source of the figures takes is not the renderer's work: it neither shortens the frame's allowance nor
    // lowers the quality of the map.
    const begun = start + this.embedderTime;
    this.cache.nextFrame();
    this.requested = new Set();
    const time = this.clock.time(start);
    const level = mipLevelFor(camera.zoom * view.pixelRatio);
    const allowance = this.ladder.step.allowance;
    const interval = this.ladder.interval(level);
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.globalAlpha = 1;
    context.globalCompositeOperation = "source-over";
    const width = Math.round(view.width * view.pixelRatio);
    const height = Math.round(view.height * view.pixelRatio);
    if (this.map.backgroundColor === null) {
      context.clearRect(0, 0, width, height);
    } else {
      context.fillStyle = this.map.backgroundColor;
      context.fillRect(0, 0, width, height);
    }

    // Gather what each band shows, ask for what is missing, and find the images whose animated tiles are due.
    const due: DueStep[] = [];
    const wanted = this.gather(this.steps, camera, view, level, { time, start, interval, due });
    const { missing, animatedShown } = wanted;
    const before = this.interimPasses(wanted, camera, view, level, start);
    const { passes, drawn } = before ?? wanted;
    this.showedAnimation = animatedShown > 0;

    // Step the due images' animated tiles, the longest waiting first, within the allowance; at least one per frame.
    let animated = 0;
    let waiting = 0;
    for (const item of oldestFirst(due)) {
      // A step is started only when one of average cost still fits and the frame's count allows it; the first of a
      // frame always is.
      const elapsed = this.now() - begun;
      if (animated > 0 && (elapsed + this.stepCost > allowance || animated >= this.stepLimit)) {
        waiting++;
        continue;
      }
      this.drawAnimation(item, level, time, start);
      this.stepCost = this.stepCost * 0.8 + (this.now() - begun - elapsed) * 0.2;
      animated++;
    }

    const standing = this.standFigures(before === null ? figures : this.onEarlierLevels(figures), before === null ? this.figurePlace : before.place, camera, view, level);

    // Compose.
    this.lastFigures = [];
    const names: PaintItem[] = [];
    for (const pass of passes) {
      if (pass.step.kind === "figures") {
        this.drawFigures(context, standing.get(pass.step.level) ?? [], names, camera, view);
        continue;
      }
      if (pass.step.kind === "image") {
        this.drawImageLayer(context, pass.step.layer, pass.step.alpha, camera, view);
        continue;
      }
      context.globalAlpha = pass.step.band.alpha;
      context.globalCompositeOperation = pass.step.band.composite;
      if (level <= 0.25) {
        this.composeMosaics(context, pass.step.band, level, pass.tiles, pass.range, camera, view, pass.shift);
      } else {
        for (const tile of pass.tiles) {
          if (tile.placement !== undefined) {
            this.place(context, tile.placement);
          }
        }
      }
      context.globalAlpha = 1;
      context.globalCompositeOperation = "source-over";
    }

    this.cutOuts.end();

    // Overlays: the static parts baked per image tile, the live parts drawn now, then icons and labels on top.
    const overlays = this.drawOverlays(context, camera, view, level, start, allowance, options.pending !== false, names);

    // Bake on the main thread with what is left of the allowance; drop jobs for images the view no longer shows.
    const left = Math.max(0, allowance - (this.now() - begun));
    if (this.backend.kind === "main" && this.backend.size > 0) {
      this.backend.pump(left, this.now);
    }
    if (this.backend.size > this.requested.size) {
      const requested = this.requested;
      const prefetch = this.prefetchKeys;
      this.backend.cancel((key) => !requested.has(key) && !prefetch.has(key));
    }
    this.prefetchMore();
    this.deferred = waiting > 0 || overlays.deferred;
    this.lastMissing = missing > 0;
    const work = this.now() - begun;
    if (animated > 1 && work > FRAME_WORK_BUDGET) {
      this.stepLimit = Math.max(1, Math.floor(animated * 0.7));
    } else if (waiting > 0 && work < FRAME_WORK_BUDGET * 0.75) {
      this.stepLimit = Math.min(64, this.stepLimit + 1);
    }
    this.ladder.record(start, work, this.expectFrame);
    this.expectFrame = this.needsFrame();
    return {
      work,
      level,
      drawn,
      missing,
      animated,
      animationsWaiting: waiting,
      animatedShown,
      figures: this.lastFigures.length,
      cutOuts: this.cutOuts.composed,
      embedder: this.embedderTime,
      pendingBakes: this.backend.size,
      cacheBytes: this.cache.bytes,
      otherBytes: this.otherBytes(),
      quality: this.ladder.label(),
    };
  }

  /**
   * Gathers the images a view shows of each step.
   *
   * @param steps - the steps, bottom first
   * @param camera - the camera of the frame
   * @param view - the view's size
   * @param level - the zoom level of the images
   * @param asking - asks for missing and old images and takes those whose animated tiles are due; absent for steps that
   *   are on their way out, which show what there is
   * @returns the images by step and how many there are
   */
  private gather(steps: readonly DrawStep[], camera: Camera, view: ViewSize, level: MipLevel, asking?: Asking): Gathered {
    const center = { x: camera.x + view.width / camera.zoom / 2, y: camera.y + view.height / camera.zoom / 2 };
    const passes: Pass[] = [];
    let [drawn, missing, total, animatedShown] = [0, 0, 0, 0];
    for (const step of steps) {
      const band = step.kind === "band" ? step.band : null;
      const shift = layerShift(band?.placement ?? NO_SHIFT, camera, view, this.map.parallaxOriginX, this.map.parallaxOriginY);
      const range = visibleImages(camera, view, shift);
      const pass = { step, tiles: [] as TileRecord[], shift, range };
      passes.push(pass);
      if (band === null) {
        continue;
      }
      const tileCenter = { x: (center.x - shift.x) / IMAGE_SIZE, y: (center.y - shift.y) / IMAGE_SIZE };
      for (let iy = range.y0; iy <= range.y1; iy++) {
        for (let ix = range.x0; ix <= range.x1; ix++) {
          const scan = this.scanOf(band, ix, iy);
          if (scan.empty && !this.hasObjects(band, ix, iy)) {
            continue;
          }
          total++;
          const key = this.bandKey(band, ix, iy, level);
          const entry = this.cache.get(key);
          if (asking !== undefined && (entry === undefined || entry.stale)) {
            this.request(band, ix, iy, level, Math.hypot(ix + 0.5 - tileCenter.x, iy + 0.5 - tileCenter.y), asking.start);
          }
          const shown = entry ?? this.standIn(band, ix, iy, level);
          const rect = deviceRect(imageRect(ix, iy), camera, view.pixelRatio, shift);
          if (entry === undefined) {
            missing++;
          } else if (asking !== undefined) {
            this.slots.set(this.slotKey(band, ix, iy, level), key);
          }
          const placement = shown === undefined ? undefined : { entry: shown, key, x: rect.x, y: rect.y, w: rect.width, h: rect.height };
          pass.tiles.push({ ix, iy, entry, placement });
          if (shown !== undefined) {
            drawn++;
          }
          if (scan.animated !== null && entry !== undefined) {
            animatedShown++;
            if (asking !== undefined && isDue(entry, asking.time, asking.start, asking.interval)) {
              asking.due.push({ key, entry, band, ix, iy, scan, drawnAt: entry.drawnAt, nextChange: entry.nextChange });
            }
          }
        }
      }
    }
    return { passes, drawn, missing, total, animatedShown };
  }

  /**
   * Returns what the view shows while figures on a new level, or their end, divide the layers anew: the images of the
   * division before, until those of the new one are there. Without them a layer would be gone until its image is baked.
   *
   * @param wanted - what the new division shows
   * @param camera - the camera of the frame
   * @param view - the view's size
   * @param level - the zoom level of the images
   * @param now - the time of the frame
   * @returns the images of the division before, or `null` once the new one shows as much of the map or a second is over
   */
  private interimPasses(wanted: Gathered, camera: Camera, view: ViewSize, level: MipLevel, now: number): (Gathered & { readonly place: FigurePlace }) | null {
    const { interim } = this;
    if (interim === null) {
      return null;
    }
    interim.until ??= now + INTERIM_MS;
    if (wanted.missing > 0 && now < interim.until) {
      const before = this.gather(interim.steps, camera, view, level);
      if (before.missing * wanted.total < wanted.missing * before.total) {
        return { ...before, place: interim.place };
      }
    }
    this.interim = null;
    return null;
  }

  /**
   * Puts figures on levels of the division before. One whose level is new stays where it was drawn last, and one that was
   * never drawn waits: it would be in front of layers it belongs behind.
   *
   * @param figures - the figures by level, in drawing order
   * @returns the figures by earlier level, in drawing order
   */
  private onEarlierLevels(figures: ReadonlyMap<string | null, readonly StageFigure[]>): ReadonlyMap<string | null, readonly StageFigure[]> {
    const levels = this.interim?.levels ?? new Set();
    const earlier = new Map<string | null, StageFigure[]>();
    for (const [level, list] of figures) {
      for (const figure of list) {
        const known = levels.has(level) ? level : this.drawnOn.get(figure.id);
        if (known !== undefined && levels.has(known)) {
          const there = earlier.get(known) ?? [];
          there.push(figure);
          earlier.set(known, there);
        }
      }
    }
    for (const list of earlier.values()) {
      list.sort((a, b) => a.foot.y - b.foot.y);
    }
    return earlier;
  }

  /**
   * Returns how far a layer's offset and parallax shift it on the screen, in map pixels, as its content is drawn.
   *
   * @param layerId - the layer; one the map does not have is not shifted
   * @param camera - the camera
   * @param view - the view's size
   * @returns the shift
   */
  layerShiftOf(layerId: string, camera: Camera, view: ViewSize): WorldPoint {
    const layer = this.map.layers.find((candidate) => candidate.id === layerId);
    return layerShift(layer ?? NO_SHIFT, camera, view, this.map.parallaxOriginX, this.map.parallaxOriginY);
  }

  /**
   * Returns the cell under a screen point.
   *
   * @param point - the screen point
   * @param camera - the camera
   * @param view - the view's size
   * @param layerId - the layer whose parallax and offset apply; the map's grid without them when absent
   * @returns the cell, or `null` outside a finite map
   */
  cellAt(point: ScreenPoint, camera: Camera, view: ViewSize, layerId?: string): Cell | null {
    const layer = layerId === undefined ? undefined : this.map.layers.find((candidate) => candidate.id === layerId);
    const shift = layerShift(layer ?? NO_SHIFT, camera, view, this.map.parallaxOriginX, this.map.parallaxOriginY);
    const world = worldAt(point, camera, shift);
    if (!Number.isFinite(world.x) || !Number.isFinite(world.y)) {
      return null;
    }
    const cell = this.geometry.cellAt(world);
    return this.geometry.contains(cell) ? cell : null;
  }

  /**
   * Returns the objects under a screen point, the topmost first, from the visible object layers.
   *
   * @param point - the screen point
   * @param camera - the camera
   * @param view - the view's size
   * @param tolerance - how far from points and lines still hits, in screen pixels; 4 by default
   * @param layerId - only this layer, when given
   * @returns the objects
   */
  objectsAt(point: ScreenPoint, camera: Camera, view: ViewSize, tolerance = 4, layerId?: string): ObjectHit[] {
    const hits: ObjectHit[] = [];
    const matrix = this.geometry.objectMatrix();
    const layers = this.map.layers.filter((layer): layer is ObjectRenderLayer => layer.kind === "objects"
      && (layerId === undefined ? layerShows(layer, this.variants, this.bases) : layer.id === layerId));
    for (const layer of [...layers].reverse()) {
      const state = this.objectLayers.get(layer.id);
      if (state === undefined) {
        continue;
      }
      const shift = layerShift(layer, camera, view, this.map.parallaxOriginX, this.map.parallaxOriginY);
      const world = worldAt(point, camera, shift);
      const near = state.index.near(world, tolerance / camera.zoom)
        .map((id) => state.objects.get(id))
        .filter((object): object is RenderObject => object !== undefined && hitsObject(object, world, this.atlas, tolerance / camera.zoom, matrix));
      for (const object of sortForDrawing(near, layer.drawOrder, this.atlas, matrix).reverse()) {
        hits.push({ layerId: layer.id, object });
      }
    }
    return hits;
  }

  /**
   * Returns the words of the overlay items under a screen point, the topmost first, for the keyboard cursor's
   * announcement and the hover card. Labels count only as the last frame placed them: one hidden by its zoom limit or
   * left out for another is not announced.
   *
   * @param point - the screen point
   * @param camera - the camera
   * @param view - the view's size
   * @param tolerance - how far from lines still hits, in screen pixels; 4 by default
   * @returns the items' words
   */
  describeAt(point: ScreenPoint, camera: Camera, view: ViewSize, tolerance = 4): OverlayHit[] {
    const hits: OverlayHit[] = [];
    const measure = (text: string, size: number): number => text.length * size * 0.6;
    for (const [id, state] of [...this.overlays].reverse()) {
      const shift = state.failed ? null : this.overlayShift(state.overlay, camera, view);
      if (shift === null) {
        continue;
      }
      const world = worldAt(point, camera, shift);
      const tile = { ix: Math.floor(world.x / IMAGE_SIZE), iy: Math.floor(world.y / IMAGE_SIZE) };
      for (const { label } of this.lastLabels.filter((entry) => entry.overlayId === id).reverse()) {
        const box = label.box;
        if (point.x >= box.x && point.x <= box.x + box.width && point.y >= box.y && point.y <= box.y + box.height) {
          hits.push({ overlayId: id, description: describeItem(label.item) });
        }
      }
      const items: PaintItem[] = [...state.live, ...this.recordChunk(state, tile.ix, tile.iy)].filter((item) => item.kind !== "label");
      for (const item of items.reverse()) {
        if (itemHits(item, world, this.atlas, camera.zoom, measure, tolerance / camera.zoom)) {
          hits.push({ overlayId: id, description: describeItem(item) });
        }
      }
    }
    // Figures lie below every overlay. One without a picture is named by its dot, so its label is not told again.
    for (const { item } of this.figuresUnder(point, camera, tolerance)) {
      hits.push({ overlayId: FIGURES, description: describeItem(item) });
    }
    return hits;
  }

  /**
   * Returns the figures whose picture lies under a screen point, as the last frame drew them, the topmost first. A
   * figure behind a roof counts too.
   *
   * @param point - the screen point
   * @param camera - the camera
   * @param tolerance - how far beside a picture still hits, in screen pixels
   * @returns the figures' ids
   */
  figuresAt(point: ScreenPoint, camera: Camera, tolerance = 0): string[] {
    return this.figuresUnder(point, camera, tolerance).map(({ id }) => id);
  }

  /**
   * Returns where a figure stood in the last frame.
   *
   * @param id - the figure's id
   * @returns its foot in world pixels, or `null` when no frame drew it
   */
  figureFoot(id: string): WorldPoint | null {
    return this.lastFigures.find((figure) => figure.id === id)?.foot ?? null;
  }

  /**
   * Finds the drawn figures under a screen point.
   *
   * @param point - the screen point
   * @param camera - the camera
   * @param tolerance - how far beside a picture still hits, in screen pixels
   * @returns the figures, the topmost first
   */
  private figuresUnder(point: ScreenPoint, camera: Camera, tolerance: number): StandingFigure[] {
    const world = worldAt(point, camera);
    return this.lastFigures.filter(({ item }) => !(item.kind === "image" && item.style.opacity === 0) && itemHits(item, world, this.atlas, camera.zoom, (text, size) => text.length * size * 0.6, tolerance / camera.zoom)).reverse();
  }

  /**
   * Ends the renderer: chunk subscriptions stop, the worker ends, cached bitmaps are closed, overlays and listeners
   * are let go. Calling it again does nothing.
   */
  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;
    for (const { stop } of this.subscriptions.values()) {
      stop();
    }
    this.subscriptions.clear();
    this.backend.dispose();
    this.cache.clear();
    this.overlays.clear();
    this.figures = null;
    this.lastFigures = [];
    this.tinted.clear();
    this.cutOuts.clear();
    this.shadows.clear();
    this.scans.clear();
    this.clock.clear();
  }

  // ----- the map -----

  /**
   * Applies the current map: subscriptions, object indexes, the drawing plan.
   *
   * @param previous - the map before, or `null` when everything is new
   */
  private applyMap(previous: RenderMap | null): void {
    const seen = new Set<string>();
    const swapped: TileRenderLayer[] = [];
    for (const layer of this.map.layers) {
      seen.add(layer.id);
      if (layer.kind === "tiles") {
        const current = this.subscriptions.get(layer.id);
        if (current?.source !== layer.cells) {
          current?.stop();
          const id = layer.id;
          const stop = layer.cells.subscribeChunks((chunks) => this.cellsChanged(id, chunks));
          this.subscriptions.set(layer.id, { source: layer.cells, stop });
          if (current !== undefined) {
            swapped.push(layer);
          }
        }
      } else if (layer.kind === "objects") {
        this.syncObjects(layer);
      }
    }
    for (const [id, subscription] of [...this.subscriptions]) {
      if (!seen.has(id) || this.map.layers.find((layer) => layer.id === id)?.kind !== "tiles") {
        subscription.stop();
        this.subscriptions.delete(id);
        this.shadows.delete(id);
      }
    }
    for (const id of [...this.objectLayers.keys()]) {
      if (this.map.layers.find((layer) => layer.id === id)?.kind !== "objects") {
        this.objectLayers.delete(id);
      }
    }
    void previous;
    let dropped = false;
    for (const id of [...this.tinted.keys()]) {
      if (this.map.layers.find((layer) => layer.id === id)?.kind !== "image") {
        this.tinted.delete(id);
        dropped = true;
      }
    }
    if (dropped) {
      this.updateBudget();
    }
    this.replan();
    // A new source may hand out other cells (a reloaded document, another revision): every chunk whose array differs
    // from the one last seen is compared with its copy, and what changed is patched.
    for (const layer of swapped) {
      const changed: string[] = [];
      for (const [key, shadow] of this.shadows.get(layer.id) ?? []) {
        const position = parseChunkKey(key);
        if (position !== null && layer.cells.chunk(position.chunkX, position.chunkY) !== shadow.seen) {
          changed.push(key);
        }
      }
      if (changed.length > 0) {
        this.cellsChanged(layer.id, changed);
      }
    }
    this.invalidate();
  }

  /**
   * Plans the bands anew. When figures divide the layers in other places than before, the division before is kept until
   * the new one can be shown.
   */
  private replan(): void {
    const before = { levels: this.levels, place: this.figurePlace };
    this.figurePlace = this.figures === null ? ABOVE_ALL : findDepth(this.map.layers, this.variants, this.bases, this.hint);
    this.levels = new Set<string | null>(this.figures === null ? [] : [this.figurePlace.after, ...this.usedLayers]);
    const plan = (levels: ReadonlySet<string | null>): DrawStep[] => planBands(this.map.layers, this.variants, this.highlight, this.bases, levels);
    this.steps = plan(this.levels);
    // Of several changes in a row the first division stays, as it is the one that has its images.
    const { levels, place, until } = this.interim ?? { ...before, until: null };
    this.interim = sameLevels(levels, this.levels) ? null : { levels, place, until, steps: plan(levels) };
    this.bandsOf = new Map();
    for (const step of this.steps) {
      if (step.kind === "band") {
        for (const layer of step.band.layers) {
          const list = this.bandsOf.get(layer.id) ?? [];
          list.push(step.band);
          this.bandsOf.set(layer.id, list);
        }
      }
    }
  }

  /**
   * Makes the atlas for the current tilesets, variants and grid.
   *
   * @returns the atlas
   */
  private makeAtlas(): TileAtlas {
    const atlas = new TileAtlas(
      resolveVariants(this.tilesets, this.variants),
      this.geometry.cellWidth,
      this.geometry.cellHeight,
      this.atlasVersion++,
      this.geometry.defaultObjectAlignment(),
    );
    if (atlas.clipsTiles()) {
      this.onError({ kind: "clipped-tiles" });
    }
    return atlas;
  }

  /**
   * Switches to a new atlas: the old images stay as stand-ins until the new ones are baked.
   */
  private newAtlas(): void {
    this.atlas = this.makeAtlas();
    this.backend.cancel(() => true);
    this.prefetchKeys.clear();
    this.backend.setAtlas(this.atlas);
    this.scans.clear();
    this.cutOuts.clear();
    this.failures.clear();
    for (const layer of this.objectLayers.keys()) {
      // Tile objects' bounds depend on the tileset images.
      this.objectLayers.delete(layer);
    }
    for (const layer of this.map.layers) {
      if (layer.kind === "objects") {
        this.syncObjects(layer);
      }
    }
    this.dropCached((key) => key.startsWith("o:"));
    this.updateBudget();
    this.invalidate();
  }

  /**
   * Forgets everything: for another grid.
   */
  private resetAll(): void {
    this.backend.cancel(() => true);
    this.cache.clear();
    this.slots.clear();
    this.interim = null;
    this.cutOuts.clear();
    this.shadows.clear();
    this.scans.clear();
    this.objectLayers.clear();
    this.prefetchKeys.clear();
    this.prefetchCursor.clear();
    this.failures.clear();
    for (const state of this.overlays.values()) {
      state.chunks.clear();
    }
  }

  // ----- the cache -----

  /**
   * Returns the cache key of a band's image tile at a level.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @param level - the level
   * @returns the key
   */
  private bandKey(band: Band, ix: number, iy: number, level: MipLevel): string {
    return `b:${ix},${iy}:${level}:${this.atlas.version}:${band.key}`;
  }

  /**
   * Returns the key of a band slot's tile and level, which remembers the last image shown there.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @param level - the level
   * @returns the key
   */
  private slotKey(band: Band, ix: number, iy: number, level: MipLevel): string {
    return `${band.slot}#${ix},${iy}@${level}`;
  }

  /**
   * Returns what a band holds in an image tile, looked at once.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @returns the scan
   */
  private scanOf(band: Band, ix: number, iy: number): ImageScan {
    let scans = this.scans.get(band.key);
    if (scans === undefined) {
      scans = new Map();
      this.scans.set(band.key, scans);
    }
    const tile = chunkKey(ix, iy);
    let scan = scans.get(tile);
    if (scan === undefined) {
      const readers = band.layers.map((layer): ChunkReader | null => {
        if (layer.kind !== "tiles") {
          return null;
        }
        const source = layer.cells;
        return (x, y) => source.chunk(x, y);
      });
      scan = scanImage(this.atlas, this.geometry, readers, ix, iy);
      scans.set(tile, scan);
    }
    return scan;
  }

  /**
   * Returns whether an object layer of a band has objects in an image tile.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @returns `true` when it has
   */
  private hasObjects(band: Band, ix: number, iy: number): boolean {
    return band.layers.some((layer) => layer.kind === "objects" && (this.objectLayers.get(layer.id)?.index.inChunk(ix, iy).size ?? 0) > 0);
  }

  /**
   * Forgets what bands holding a layer hold in image tiles, so the next frame looks again.
   *
   * @param layerId - the layer
   * @param tiles - the image tiles
   */
  private forgetScans(layerId: string, tiles: ChunkRange): void {
    for (const band of this.bandsOf.get(layerId) ?? []) {
      const scans = this.scans.get(band.key);
      if (scans === undefined) {
        continue;
      }
      for (let iy = tiles.y0; iy <= tiles.y1; iy++) {
        for (let ix = tiles.x0; ix <= tiles.x1; ix++) {
          scans.delete(chunkKey(ix, iy));
        }
      }
    }
  }

  /**
   * Returns an image to show while one is baked: the same band at another level, nearer levels first, or the last
   * image shown in its slot.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @param level - the wanted level
   * @returns the stand-in, or `undefined`
   */
  private standIn(band: Band, ix: number, iy: number, level: MipLevel): Cached | undefined {
    const others = [...MIP_LEVELS].sort((a, b) => Math.abs(Math.log2(a / level)) - Math.abs(Math.log2(b / level)) || b - a);
    for (const other of others) {
      if (other === level) {
        continue;
      }
      const entry = this.cache.get(this.bandKey(band, ix, iy, other));
      if (entry !== undefined) {
        return entry;
      }
    }
    for (const other of [level, ...others]) {
      const previous = this.slots.get(this.slotKey(band, ix, iy, other));
      const entry = previous === undefined ? undefined : this.cache.get(previous);
      if (entry !== undefined) {
        return entry;
      }
    }
    return undefined;
  }

  /**
   * Puts an image into the cache and the index by tile.
   *
   * @param key - the key
   * @param entry - the entry
   */
  private store(key: string, entry: Cached): void {
    const size = imageSize(entry.image);
    // Set first: replacing an entry frees the old one, which takes its key out of the index.
    this.cache.set(key, entry, size.width * size.height * 4);
    let keys = this.keysByTile.get(entry.tile);
    if (keys === undefined) {
      keys = new Set();
      this.keysByTile.set(entry.tile, keys);
    }
    keys.add(key);
  }

  /**
   * Frees an image that left the cache.
   *
   * @param key - its key
   * @param value - the entry
   */
  private free(key: string, value: Cached): void {
    this.keysByTile.get(value.tile)?.delete(key);
    value.bitmap?.close();
    if (value.surface !== null) {
      value.surface.canvas.width = 1;
      value.surface.canvas.height = 1;
    }
  }

  /**
   * Drops cached images whose key a predicate accepts, and the jobs for them.
   *
   * @param predicate - accepts the keys
   */
  private dropCached(predicate: (key: string) => boolean): void {
    this.cache.deleteWhere(predicate);
    this.backend.cancel(predicate);
  }

  /**
   * Returns the bytes used beside the cache.
   *
   * @returns the bytes of shadows, scratch surfaces, the worker's copies, tinted copies and cut-outs
   */
  private otherBytes(): number {
    let shadows = 0;
    for (const layer of this.shadows.values()) {
      shadows += layer.size * CHUNK_CELLS * CHUNK_CELLS * 4 * 2;
    }
    let tinted = 0;
    for (const { surface } of this.tinted.values()) {
      tinted += surface.canvas.width * surface.canvas.height * 4;
    }
    const scratch = 2 * IMAGE_SIZE * IMAGE_SIZE * 4;
    return shadows + tinted + scratch + this.workerCopyBytes + this.cutOuts.bytes;
  }

  /**
   * Gives the cache what the rest leaves of the budget.
   */
  private updateBudget(): void {
    this.cache.setBudget(Math.max(Math.min(MIN_CACHE_BYTES, this.budget / 4), this.budget - this.otherBytes()));
  }

  /**
   * Asks for a band's image tile at a level, unless it failed a moment ago.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @param level - the level
   * @param priority - lower is sooner
   * @param now - the wall time
   */
  private request(band: Band, ix: number, iy: number, level: MipLevel, priority: number, now: number): void {
    const key = this.bandKey(band, ix, iy, level);
    const failure = this.failures.get(key);
    if (failure !== undefined && failure.until > now) {
      return;
    }
    this.requested.add(key);
    if (this.backend.reprioritize(key, priority)) {
      return;
    }
    const input = this.inputFor(band, ix, iy, level);
    if (priority < PREFETCH_PRIORITY) {
      this.takeShadows(band, ix, iy);
    }
    const job: BakeJob = { key, priority, input };
    this.backend.request(job);
  }

  /**
   * Takes copies of the chunks of cells an image tile reads, for finding what edits change.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   */
  private takeShadows(band: Band, ix: number, iy: number): void {
    const cells = this.geometry.cellRange(reachArea(imageRect(ix, iy), this.atlas));
    let added = false;
    for (const layer of band.layers) {
      if (layer.kind !== "tiles") {
        continue;
      }
      for (let cy = Math.floor(cells.y0 / CHUNK_CELLS); cy <= Math.floor(cells.y1 / CHUNK_CELLS); cy++) {
        for (let cx = Math.floor(cells.x0 / CHUNK_CELLS); cx <= Math.floor(cells.x1 / CHUNK_CELLS); cx++) {
          added = this.shadowOf(layer, cx, cy) || added;
        }
      }
    }
    if (added) {
      this.updateBudget();
    }
  }

  /**
   * Asks, in a worker only, for the far level of a finite map's image tiles a few at a time, after everything visible
   * and while the worker is idle, skipping tiles without content, so zooming out finds images. A band done once is not
   * asked for again when the atlas changes; its old images stand in until the tiles come into view.
   */
  private prefetchMore(): void {
    if (this.backend.kind !== "worker" || this.backend.size >= PREFETCH_BATCH) {
      return;
    }
    const bounds = this.geometry.pixelBounds();
    if (bounds === null) {
      return;
    }
    const tiles = imagesOf(bounds);
    const columns = tiles.x1 - tiles.x0 + 1;
    const total = columns * (tiles.y1 - tiles.y0 + 1);
    let asked = 0;
    const level: MipLevel = 0.125;
    for (const step of this.steps) {
      if (step.kind !== "band") {
        continue;
      }
      const band = step.band;
      let next = this.prefetchCursor.get(band.key) ?? 0;
      while (next < total && asked < PREFETCH_BATCH) {
        const ix = tiles.x0 + (next % columns);
        const iy = tiles.y0 + Math.floor(next / columns);
        next++;
        if (this.scanOf(band, ix, iy).empty && !this.hasObjects(band, ix, iy)) {
          continue;
        }
        const key = this.bandKey(band, ix, iy, level);
        if (this.cache.has(key) || this.backend.pending(key)) {
          continue;
        }
        this.prefetchKeys.set(key, this.slotKey(band, ix, iy, level));
        this.backend.request({ key, priority: PREFETCH_PRIORITY + next, input: this.inputFor(band, ix, iy, level) });
        asked++;
      }
      this.prefetchCursor.set(band.key, next);
      if (asked >= PREFETCH_BATCH) {
        return;
      }
    }
  }

  /**
   * Receives a baked image.
   *
   * @param key - the key
   * @param image - the image
   */
  private baked(key: string, image: BakedImage): void {
    if (this.disposed) {
      if (image.kind === "bitmap") {
        image.bitmap.close();
      }
      return;
    }
    this.failures.delete(key);
    const parts = /^b:(-?\d+,-?\d+):/.exec(key);
    const version = ++this.contentVersion;
    const entry: Cached = image.kind === "surface"
      ? { image: image.surface.canvas, surface: image.surface, bitmap: null, stale: false, nextChange: -Infinity, drawnAt: -Infinity, tile: parts?.[1] ?? "", version }
      : { image: image.bitmap, surface: null, bitmap: image.bitmap, stale: false, nextChange: -Infinity, drawnAt: -Infinity, tile: parts?.[1] ?? "", version };
    this.store(key, entry);
    const slot = this.prefetchKeys.get(key);
    if (slot !== undefined) {
      this.prefetchKeys.delete(key);
      this.slots.set(slot, key);
      this.prefetchMore();
    } else {
      this.invalidate();
    }
  }

  /**
   * Notes a job that failed: it is tried again after a pause that grows with each failure; a canvas the browser
   * refused frees half of the cache first.
   *
   * @param key - the key
   * @param error - what was thrown
   */
  private bakeFailed(key: string, error: unknown): void {
    if (this.disposed) {
      return;
    }
    const failure = this.failures.get(key) ?? { count: 0, until: 0 };
    failure.count++;
    failure.until = this.now() + Math.min(30_000, 500 * 2 ** failure.count);
    this.failures.set(key, failure);
    this.prefetchKeys.delete(key);
    if (error instanceof ClosedImageError) {
      this.onError({ kind: "tileset-image", key, error });
      return;
    }
    if (error instanceof Error && /context|canvas|memory/i.test(error.message)) {
      this.cache.trim(this.cache.bytes / 2);
    }
    this.onError({ kind: "bake", key, error });
  }

  /**
   * Builds what baking a band's image tile needs. Animated tiles are drawn as stored; the animation steps them to the
   * current frame once the image is shown.
   *
   * @param band - the band
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @param level - the level
   * @returns the input
   */
  private inputFor(band: Band, ix: number, iy: number, level: MipLevel): BakeInput {
    const matrix = this.geometry.objectMatrix();
    const layers = band.layers.map((layer): BakeLayer => {
      if (layer.kind === "tiles") {
        const source = layer.cells;
        return { kind: "tiles", read: (x, y) => source.chunk(x, y), opacity: layer.opacity, tint: layer.tint };
      }
      const state = this.objectLayers.get(layer.id);
      const objects = state === undefined
        ? []
        : sortForDrawing(
          [...state.index.inChunk(ix, iy)].map((id) => state.objects.get(id)).filter((object): object is RenderObject => object !== undefined),
          layer.drawOrder,
          this.atlas,
          matrix,
          (object) => state.index.boundsOf(object.id),
        );
      return { kind: "objects", objects, opacity: layer.opacity, tint: layer.tint, color: layer.color };
    });
    return { shape: shapeOf(this.map), imageX: ix, imageY: iy, level, layers, skipAnimated: false };
  }

  /**
   * Draws a placement, enlarging sharply and reducing smoothly; an image that can no longer be drawn is dropped and
   * baked again.
   *
   * @param context - the context
   * @param placement - the placement
   */
  private place(context: Context2D, placement: Placement): void {
    const image = placement.entry.image;
    const size = imageSize(image);
    if (placement.w <= 0 || placement.h <= 0) {
      return;
    }
    if (size.width <= 0 || size.height <= 0) {
      this.cache.delete(placement.key);
      return;
    }
    try {
      context.imageSmoothingEnabled = placement.w < size.width;
      context.drawImage(image, 0, 0, size.width, size.height, placement.x, placement.y, placement.w, placement.h);
    } catch (error) {
      this.cache.delete(placement.key);
      this.onError({ kind: "bake", key: placement.key, error });
    }
  }

  /**
   * Composes a band's images at a far level through mosaics: one image of 512 by 512 pixels holds the images of 4 by 4
   * tiles at 1/4, or 8 by 8 at 1/8, copied in whenever a member changed. A frame then draws a few mosaics instead of
   * hundreds of small images, which leaves the allowance to animation. A mosaic with a member still being baked is
   * drawn tile by tile, stand-ins included.
   *
   * @param context - the view's context
   * @param band - the band
   * @param level - the level, 1/4 or 1/8
   * @param tiles - the band's visible tiles
   * @param range - the visible range of image tiles
   * @param camera - the camera
   * @param view - the view's size
   * @param shift - the band's shift
   */
  private composeMosaics(
    context: Context2D,
    band: Band,
    level: MipLevel,
    tiles: readonly TileRecord[],
    range: ChunkRange,
    camera: Camera,
    view: ViewSize,
    shift: { x: number; y: number },
  ): void {
    const span = Math.round(1 / level);
    const groups = new Map<string, TileRecord[]>();
    for (const tile of tiles) {
      const key = `${Math.floor(tile.ix / span)},${Math.floor(tile.iy / span)}`;
      const group = groups.get(key) ?? [];
      group.push(tile);
      groups.set(key, group);
    }
    const side = chunkImageSize(level).width;
    for (const [position, group] of groups) {
      const mosaic = group.every((tile) => tile.entry !== undefined) ? this.mosaicOf(band, level, position, group, range, span, side) : null;
      if (mosaic === null) {
        for (const tile of group) {
          if (tile.placement !== undefined) {
            this.place(context, tile.placement);
          }
        }
        continue;
      }
      const [mx, my] = position.split(",").map(Number) as [number, number];
      const world = { x: mx * span * IMAGE_SIZE, y: my * span * IMAGE_SIZE, width: span * IMAGE_SIZE, height: span * IMAGE_SIZE };
      const rect = deviceRect(world, camera, view.pixelRatio, shift);
      this.place(context, { entry: mosaic.entry, key: mosaic.key, x: rect.x, y: rect.y, w: rect.width, h: rect.height });
    }
  }

  /**
   * Returns a band's mosaic at a far level with its members brought up to date, made when missing.
   *
   * @param band - the band
   * @param level - the level
   * @param position - the mosaic's column and row, `x,y`
   * @param group - the visible members, all with their image
   * @param range - the visible range of image tiles
   * @param span - the image tiles along each side of the mosaic
   * @param side - the side of a member image in pixels
   * @returns the mosaic and its key, or `null` when it cannot be made
   */
  private mosaicOf(
    band: Band,
    level: MipLevel,
    position: string,
    group: readonly TileRecord[],
    range: ChunkRange,
    span: number,
    side: number,
  ): { readonly entry: Cached; readonly key: string } | null {
    const key = `m:${position}:${level}:${this.atlas.version}:${band.key}`;
    let entry = this.cache.get(key);
    try {
      if (entry === undefined) {
        const surface = this.surfaces.create(span * side, span * side);
        entry = { image: surface.canvas, surface, bitmap: null, stale: false, nextChange: 0, drawnAt: 0, tile: "", version: 0, members: new Map() };
        this.store(key, entry);
      }
      const members = entry.members ?? new Map<string, number>();
      const g = (entry.surface as Surface).context;
      const [mx, my] = position.split(",").map(Number) as [number, number];
      const present = new Set<string>();
      for (const tile of group) {
        const member = tile.entry as Cached;
        const name = chunkKey(tile.ix, tile.iy);
        present.add(name);
        if (members.get(name) === member.version) {
          continue;
        }
        const x = (tile.ix - mx * span) * side;
        const y = (tile.iy - my * span) * side;
        g.clearRect(x, y, side, side);
        requireOpen(member.image);
        g.drawImage(member.image, 0, 0, side, side, x, y, side, side);
        members.set(name, member.version);
      }
      // Members that are visible but hold nothing any more are cleared.
      for (const name of [...members.keys()]) {
        const tile = parseChunkKey(name);
        if (tile !== null && !present.has(name) && tile.chunkX >= range.x0 && tile.chunkX <= range.x1 && tile.chunkY >= range.y0 && tile.chunkY <= range.y1) {
          g.clearRect((tile.chunkX - mx * span) * side, (tile.chunkY - my * span) * side, side, side);
          members.delete(name);
        }
      }
      entry.members = members;
      return { entry, key };
    } catch (error) {
      this.cache.delete(key);
      this.onError({ kind: "bake", key, error });
      return null;
    }
  }

  // ----- edits -----

  /**
   * Takes a copy of a layer's chunk if there is none.
   *
   * @param layer - the layer
   * @param cx - the chunk column
   * @param cy - the chunk row
   * @returns `true` when a copy was taken
   */
  private shadowOf(layer: TileRenderLayer, cx: number, cy: number): boolean {
    let shadows = this.shadows.get(layer.id);
    if (shadows === undefined) {
      shadows = new Map();
      this.shadows.set(layer.id, shadows);
    }
    const key = chunkKey(cx, cy);
    if (shadows.has(key)) {
      return false;
    }
    const cells = layer.cells.chunk(cx, cy);
    if (cells === null) {
      return false;
    }
    shadows.set(key, { cells: cells.slice(), seen: cells });
    return true;
  }

  /**
   * Handles changed chunks of a tile layer: patches the changed cells into every cached image, or bakes the images
   * anew when a chunk changed in many cells or was not seen before.
   *
   * @param layerId - the layer
   * @param chunks - the changed chunk keys
   */
  private cellsChanged(layerId: string, chunks: readonly string[]): void {
    const layer = this.map.layers.find((candidate): candidate is TileRenderLayer => candidate.id === layerId && candidate.kind === "tiles");
    if (layer === undefined || this.disposed) {
      return;
    }
    const shadows = this.shadows.get(layerId) ?? new Map<string, Shadow>();
    this.shadows.set(layerId, shadows);
    for (const key of chunks) {
      const position = parseChunkKey(key);
      if (position === null) {
        continue;
      }
      const live = layer.cells.chunk(position.chunkX, position.chunkY);
      const cells = live ?? EMPTY_CHUNK;
      const shadow = shadows.get(key);
      const x0 = position.chunkX * CHUNK_CELLS;
      const y0 = position.chunkY * CHUNK_CELLS;
      if (shadow === undefined) {
        if (live !== null) {
          // Nothing cached was baked from this chunk with a copy; images that read it are baked again.
          this.staleArea(layerId, this.chunkArea(position.chunkX, position.chunkY));
        }
        continue;
      }
      const dirty: WorldRect[] = [];
      let rescan = false;
      for (let index = 0; index < cells.length; index++) {
        const before = shadow.cells[index] ?? 0;
        const after = cells[index] ?? 0;
        if (after !== before) {
          // A cell that was or becomes empty or animated changes what its images hold.
          rescan ||= before === 0 || after === 0 || this.atlas.isAnimated(before) || this.atlas.isAnimated(after);
          dirty.push(this.cellArea(x0 + (index % CHUNK_CELLS), y0 + Math.floor(index / CHUNK_CELLS), before, after));
          if (dirty.length > PATCH_LIMIT) {
            break;
          }
        }
      }
      shadow.cells = cells.slice();
      shadow.seen = live;
      if (dirty.length === 0) {
        continue;
      }
      if (dirty.length > PATCH_LIMIT) {
        this.staleArea(layerId, this.chunkArea(position.chunkX, position.chunkY));
        continue;
      }
      const areas = mergeAreas(dirty);
      if (rescan) {
        for (const area of areas) {
          this.forgetScans(layerId, imagesOf(area));
          this.resetSteps(layerId, imagesOf(area));
        }
      }
      this.patch(layerId, areas);
    }
    this.invalidate();
  }

  /**
   * Returns the world area the tiles of a chunk of cells may cover.
   *
   * @param cx - the chunk column
   * @param cy - the chunk row
   * @returns the area
   */
  private chunkArea(cx: number, cy: number): WorldRect {
    const corners = [
      this.geometry.cellRect(cx * CHUNK_CELLS, cy * CHUNK_CELLS),
      this.geometry.cellRect(cx * CHUNK_CELLS + CHUNK_CELLS - 1, cy * CHUNK_CELLS),
      this.geometry.cellRect(cx * CHUNK_CELLS, cy * CHUNK_CELLS + CHUNK_CELLS - 1),
      this.geometry.cellRect(cx * CHUNK_CELLS + CHUNK_CELLS - 1, cy * CHUNK_CELLS + CHUNK_CELLS - 1),
    ];
    const reach = this.atlas.overhang();
    const x = Math.min(...corners.map((rect) => rect.x)) - reach.left;
    const y = Math.min(...corners.map((rect) => rect.y)) - reach.up;
    const right = Math.max(...corners.map((rect) => rect.x + rect.width)) + reach.right;
    const bottom = Math.max(...corners.map((rect) => rect.y + rect.height)) + reach.down;
    return { x, y, width: right - x, height: bottom - y };
  }

  /**
   * Returns the world area a cell's change touches: the cell and the tiles it held and holds.
   *
   * @param x - the column
   * @param y - the row
   * @param before - the gid before
   * @param after - the gid after
   * @returns the area
   */
  private cellArea(x: number, y: number, before: number, after: number): WorldRect {
    const cell = this.geometry.cellRect(x, y);
    let minX = cell.x;
    let minY = cell.y;
    let maxX = cell.x + cell.width;
    let maxY = cell.y + cell.height;
    for (const gid of [before, after]) {
      const sprite = gid === 0 ? null : this.atlas.sprite(gid);
      if (sprite !== null) {
        const bounds = tileBounds(sprite, gid, cell.x, cell.y + cell.height, this.geometry.orientation === "hexagonal");
        minX = Math.min(minX, bounds.x);
        minY = Math.min(minY, bounds.y);
        maxX = Math.max(maxX, bounds.x + bounds.width);
        maxY = Math.max(maxY, bounds.y + bounds.height);
      }
    }
    return { x: minX, y: minY, width: maxX - minX, height: maxY - minY };
  }

  /**
   * Repaints areas of a layer in every cached image of the bands that hold it, at every level; jobs that were baking
   * from the old cells are dropped and asked for again. A repaint that fails marks its image outdated.
   *
   * @param layerId - the layer
   * @param areas - the world areas
   */
  private patch(layerId: string, areas: readonly WorldRect[]): void {
    const bands = this.bandsOf.get(layerId) ?? [];
    if (bands.length === 0 || areas.length === 0) {
      return;
    }
    const atlas = this.atlas;
    const time = this.clock.time(this.now());
    const frame = (gid: number): number => atlas.frameAt(gid, time);
    const cancelled = new Set<string>();
    const inputs = new Map<string, BakeInput>();
    for (const area of areas) {
      const tiles = imagesOf(area);
      for (let iy = tiles.y0; iy <= tiles.y1; iy++) {
        for (let ix = tiles.x0; ix <= tiles.x1; ix++) {
          const keys = this.keysByTile.get(chunkKey(ix, iy));
          for (const band of bands) {
            for (const level of MIP_LEVELS) {
              const key = this.bandKey(band, ix, iy, level);
              cancelled.add(key);
              const entry = keys?.has(key) === true ? this.cache.peek(key) : undefined;
              if (entry === undefined) {
                continue;
              }
              let input = inputs.get(key);
              if (input === undefined) {
                input = { ...this.inputFor(band, ix, iy, level), frame };
                inputs.set(key, input);
              }
              try {
                bakeChunk(this.writable(key, entry), this.scratch, atlas, input, area);
                entry.version = ++this.contentVersion;
              } catch (error) {
                entry.stale = true;
                this.onError({ kind: error instanceof ClosedImageError ? "tileset-image" : "patch", key, error });
              }
            }
          }
        }
      }
    }
    this.backend.cancel((key) => cancelled.has(key));
  }

  /**
   * Returns the surface of a cached image, copying a worker's bitmap into a surface first.
   *
   * @param key - the key
   * @param entry - the entry
   * @returns the surface
   * @throws Error when the browser refuses the surface
   */
  private writable(key: string, entry: Cached): Surface {
    if (entry.surface !== null) {
      return entry.surface;
    }
    requireOpen(entry.image);
    const size = imageSize(entry.image);
    const surface = this.surfaces.create(size.width, size.height);
    surface.context.drawImage(entry.image, 0, 0);
    entry.bitmap?.close();
    entry.bitmap = null;
    entry.surface = surface;
    entry.image = surface.canvas;
    this.cache.swap(key, entry);
    return surface;
  }

  /**
   * Marks the images of an area outdated in every band that holds a layer; they are baked again while their old
   * images still show.
   *
   * @param layerId - the layer
   * @param area - the world area
   */
  private staleArea(layerId: string, area: WorldRect): void {
    const tiles = imagesOf(area);
    const cancelled = new Set<string>();
    for (const band of this.bandsOf.get(layerId) ?? []) {
      for (let iy = tiles.y0; iy <= tiles.y1; iy++) {
        for (let ix = tiles.x0; ix <= tiles.x1; ix++) {
          for (const level of MIP_LEVELS) {
            const key = this.bandKey(band, ix, iy, level);
            cancelled.add(key);
            const entry = this.cache.peek(key);
            if (entry !== undefined) {
              entry.stale = true;
            }
          }
        }
      }
    }
    this.forgetScans(layerId, tiles);
    this.backend.cancel((key) => cancelled.has(key));
  }

  /**
   * Makes the animation steps of images due at once, after their animated tiles changed.
   *
   * @param layerId - the layer
   * @param tiles - the image tiles
   */
  private resetSteps(layerId: string, tiles: ChunkRange): void {
    for (const band of this.bandsOf.get(layerId) ?? []) {
      for (let iy = tiles.y0; iy <= tiles.y1; iy++) {
        for (let ix = tiles.x0; ix <= tiles.x1; ix++) {
          for (const level of MIP_LEVELS) {
            const entry = this.cache.peek(this.bandKey(band, ix, iy, level));
            if (entry !== undefined) {
              entry.drawnAt = -Infinity;
              entry.nextChange = -Infinity;
            }
          }
        }
      }
    }
  }

  /**
   * Brings an object layer's index up to its objects and patches the images of objects that changed. A layer seen for
   * the first time is only indexed; a layer that had no objects and gets its first is patched like any other.
   *
   * @param layer - the layer
   */
  private syncObjects(layer: ObjectRenderLayer): void {
    let state = this.objectLayers.get(layer.id);
    const fresh = state === undefined;
    if (state === undefined) {
      state = { objects: new Map(), index: new ObjectIndex() };
      this.objectLayers.set(layer.id, state);
    }
    if (state.objects === layer.objects) {
      return;
    }
    const matrix = this.geometry.objectMatrix();
    const dirty: WorldRect[] = [];
    let many = false;
    const note = (rect: WorldRect | undefined): void => {
      if (rect !== undefined && !many) {
        dirty.push(rect);
        many = dirty.length > PATCH_LIMIT;
      }
    };
    for (const [id, object] of layer.objects) {
      if (state.objects.get(id) !== object) {
        note(state.index.remove(id));
        const bounds = objectBounds(object, this.atlas, matrix);
        state.index.set(id, bounds);
        note(bounds);
      }
    }
    for (const id of state.objects.keys()) {
      if (!layer.objects.has(id)) {
        note(state.index.remove(id));
      }
    }
    state.objects = layer.objects;
    if (fresh) {
      return;
    }
    if (many) {
      for (const band of this.bandsOf.get(layer.id) ?? []) {
        const marker = `:${band.key}`;
        for (const key of this.cache.keys()) {
          const entry = key.startsWith("b:") && key.endsWith(marker) ? this.cache.peek(key) : undefined;
          if (entry !== undefined) {
            entry.stale = true;
          }
        }
        this.backend.cancel((key) => key.endsWith(marker));
      }
    } else {
      this.patch(layer.id, dirty);
    }
  }

  // ----- animation -----

  /**
   * Steps an image's animated tiles to the current animation time, in its cached image: the repainted cells are
   * cleared and every layer of the band is drawn again in them alone, so the tiles above an animated one still cover
   * it and nothing is drawn twice. A step that fails waits a second before it is tried again.
   *
   * @param item - the due step
   * @param level - the level
   * @param time - the animation time
   * @param now - the wall time
   */
  private drawAnimation(item: DueStep, level: MipLevel, time: number, now: number): void {
    const area = item.scan.animated;
    if (area === null) {
      return;
    }
    const atlas = this.atlas;
    const frame = (gid: number): number => atlas.frameAt(gid, time);
    const include = (_layer: number, _gid: number, x: number, y: number): boolean => area.affected.has(cellKey(x, y));
    try {
      const surface = this.writable(item.key, item.entry);
      bakeChunk(surface, this.scratch, atlas, { ...this.inputFor(item.band, item.ix, item.iy, level), frame, include, clip: area.rects }, area.bounds);
      item.entry.drawnAt = now;
      item.entry.nextChange = nextChangeOf(atlas, area.gids, time);
      item.entry.version = ++this.contentVersion;
    } catch (error) {
      item.entry.drawnAt = now;
      item.entry.nextChange = time + 1000;
      this.onError({ kind: error instanceof ClosedImageError ? "tileset-image" : "animation", key: item.key, error });
    }
  }

  // ----- image layers and overlays -----

  /**
   * Draws an image layer; a repeating one as a pattern, in one fill whatever the zoom.
   *
   * @param context - the context
   * @param layer - the layer
   * @param alpha - the dimming
   * @param camera - the camera
   * @param view - the view's size
   */
  private drawImageLayer(context: Context2D, layer: ImageRenderLayer, alpha: number, camera: Camera, view: ViewSize): void {
    let image = chooseImage(layer.image, this.variants);
    if (image === null) {
      return;
    }
    try {
      requireOpen(image);
      let layerAlpha = alpha * layer.opacity;
      if (layer.tint !== null && !isNeutralTint(layer.tint)) {
        const tint = parseTint(layer.tint);
        image = this.tintedImage(layer.id, layer.tint, image);
        layerAlpha *= tint.a / 255;
      }
      const size = imageSize(image);
      const shift = layerShift(layer, camera, view, this.map.parallaxOriginX, this.map.parallaxOriginY);
      const scale = camera.zoom * view.pixelRatio;
      context.save();
      context.globalAlpha = layerAlpha;
      context.globalCompositeOperation = compositeOf(layer.blendMode);
      context.imageSmoothingEnabled = scale < 1;
      if (layer.repeatX || layer.repeatY) {
        const repetition = layer.repeatX && layer.repeatY ? "repeat" : layer.repeatX ? "repeat-x" : "repeat-y";
        const pattern = context.createPattern(image, repetition);
        if (pattern !== null) {
          const originX = (shift.x - camera.x) * scale;
          const originY = (shift.y - camera.y) * scale;
          pattern.setTransform({ a: scale, b: 0, c: 0, d: scale, e: originX, f: originY });
          context.fillStyle = pattern;
          const width = view.width * view.pixelRatio;
          const height = view.height * view.pixelRatio;
          const x = layer.repeatX ? 0 : Math.max(0, originX);
          const y = layer.repeatY ? 0 : Math.max(0, originY);
          const right = layer.repeatX ? width : Math.min(width, originX + size.width * scale);
          const bottom = layer.repeatY ? height : Math.min(height, originY + size.height * scale);
          if (right > x && bottom > y) {
            context.fillRect(x, y, right - x, bottom - y);
          }
        }
      } else {
        const rect = deviceRect({ x: 0, y: 0, width: size.width, height: size.height }, camera, view.pixelRatio, shift);
        context.drawImage(image, rect.x, rect.y, rect.width, rect.height);
      }
      context.restore();
    } catch (error) {
      context.globalAlpha = 1;
      this.onError({ kind: error instanceof ClosedImageError ? "tileset-image" : "image-layer", key: layer.id, error });
    }
  }

  /**
   * Returns an image layer's image tinted, made once per image and tint. It does not depend on the tilesets, so a new
   * atlas leaves it; a layer keeps one copy, and a new image or tint replaces it.
   *
   * @param layerId - the layer
   * @param tint - the tint
   * @param image - the image
   * @returns the tinted copy
   */
  private tintedImage(layerId: string, tint: string, image: DrawableImage): DrawableImage {
    const kept = this.tinted.get(layerId);
    if (kept !== undefined && kept.source === image && kept.tint === tint) {
      return kept.surface.canvas;
    }
    const size = imageSize(image);
    const surface = this.surfaces.create(size.width, size.height);
    drawTinted(surface, image, tint, size.width, size.height);
    this.tinted.set(layerId, { source: image, tint, surface });
    this.updateBudget();
    return surface.canvas;
  }

  /**
   * Returns how far an overlay is shifted on the screen: an overlay of a layer by that layer's offset and parallax,
   * every other overlay not at all.
   *
   * @param overlay - the overlay
   * @param camera - the camera
   * @param view - the view's size
   * @returns the shift, or `null` while the overlay's layer does not show (hidden, not in the map, or another variant)
   */
  private overlayShift(overlay: MapOverlay, camera: Camera, view: ViewSize): WorldPoint | null {
    if (overlay.layer === undefined) {
      return UNSHIFTED;
    }
    const layer = this.map.layers.find((candidate) => candidate.id === overlay.layer);
    if (layer === undefined || !layerShows(layer, this.variants, this.bases)) {
      return null;
    }
    return layerShift(layer, camera, view, this.map.parallaxOriginX, this.map.parallaxOriginY);
  }

  /**
   * Asks for the figures of a frame and puts them on their levels. A level used for the first time is planned here, before
   * the frame gathers its images. A source that throws is switched off until another is set.
   *
   * @param camera - the camera of the frame
   * @param view - the view's size
   * @param start - when the frame started
   * @returns the figures by level, in drawing order
   */
  private figuresOf(camera: Camera, view: ViewSize, start: number): ReadonlyMap<string | null, readonly StageFigure[]> {
    this.embedderTime = 0;
    if (this.figures === null || this.figuresFailed) {
      return new Map();
    }
    let given: readonly StageFigure[];
    const asked = this.now();
    try {
      const rect = { x: camera.x, y: camera.y, width: view.width / camera.zoom, height: view.height / camera.zoom };
      // A foot on no finite point has no place in the order either, and would mix up the others.
      given = [...this.figures(rect, start)].filter((figure) => this.stands(figure));
    } catch (error) {
      this.figuresFailed = true;
      this.onError({ kind: "figures", error });
      return new Map();
    } finally {
      this.embedderTime = this.now() - asked;
    }
    let fresh = false;
    for (const { id, layer } of given) {
      if (layer === undefined || this.usedLayers.has(layer)) {
        continue;
      }
      if (this.map.layers.some((candidate) => candidate.id === layer)) {
        this.usedLayers.add(layer);
        fresh = true;
      } else {
        this.tellFigure(`layer ${layer}`, id, new Error(`The map has no layer "${layer}"; the figure "${id}" stands where figures without a layer do`));
      }
    }
    if (fresh) {
      this.replan();
    }
    return byLevel(given, this.map.layers, this.figurePlace);
  }

  /**
   * Returns whether a figure stands on a point of finite numbers, and reports one that does not.
   *
   * @param figure - the figure
   * @returns `true` when it does
   */
  private stands({ id, foot }: StageFigure): boolean {
    const finite = Number.isFinite(foot.x) && Number.isFinite(foot.y);
    if (!finite) {
      this.tellFigure(`figure ${id}`, id, new Error(`A figure stands on a point of finite numbers, not ${foot.x}, ${foot.y}`));
    }
    return finite;
  }

  /**
   * Reports what is wrong with a figure, once.
   *
   * @param what - what is wrong, the same for the same fault
   * @param id - the figure
   * @param error - the reason
   */
  private tellFigure(what: string, id: string, error: unknown): void {
    if (!this.toldFigures.has(what)) {
      this.toldFigures.add(what);
      this.onError({ kind: "figures", key: id, error });
    }
  }

  /**
   * Finds the figures that meet the view and puts those behind something together with it. One that cannot be drawn as it
   * was given, such as without a name, is left out and reported; the others are drawn.
   *
   * @param figures - the figures by level, in drawing order
   * @param depth - where figures stand that name no layer
   * @param camera - the camera of the frame, on whole device pixels
   * @param view - the view's size
   * @param level - the zoom level of the cached images
   * @returns what is drawn, by level and in drawing order
   */
  private standFigures(figures: ReadonlyMap<string | null, readonly StageFigure[]>, depth: FigurePlace, camera: Camera, view: ViewSize, level: MipLevel): ReadonlyMap<string | null, readonly StandingFigure[]> {
    const { pixelRatio } = view;
    const scale = camera.zoom * pixelRatio;
    const origin = deviceOrigin(camera, pixelRatio);
    const canvas = { x: 0, y: 0, width: Math.round(view.width * pixelRatio), height: Math.round(view.height * pixelRatio) };
    this.cutOuts.begin({ camera, pixelRatio, level, canvas, atlas: this.atlas, matrix: this.geometry.objectMatrix(), theme: this.theme, scratch: this.scratch });
    const standing = new Map<string | null, readonly StandingFigure[]>();
    this.drawnOn.clear();
    for (const [place, list] of figures) {
      const covers = this.coversOf(place, depth, camera, view);
      const drawn: StandingFigure[] = [];
      for (const figure of list) {
        const recorded = this.recordFigure(figure, camera);
        const placed = recorded === null ? null : onDevice(recorded.item, scale, origin);
        if (recorded === null || placed === null || !intersects(placed.bounds, canvas)) {
          continue;
        }
        let cutOut: CutOut | null = null;
        try {
          cutOut = this.cutOuts.prepare({ id: figure.id, item: placed.item, bounds: placed.bounds, foot: figure.foot.y }, covers);
        } catch (error) {
          this.coverFailed(error);
        }
        drawn.push({ id: figure.id, foot: figure.foot, item: recorded.item, label: recorded.label, placed: placed.item, bounds: placed.bounds, cutOut });
      }
      standing.set(place, drawn);
      for (const { id } of drawn) {
        this.drawnOn.set(id, place);
      }
    }
    if (this.cutOuts.bytes !== this.cutOutBytes) {
      this.cutOutBytes = this.cutOuts.bytes;
      this.updateBudget();
    }
    return standing;
  }

  /**
   * Returns the layers whose objects may stand in front of the figures of a level.
   *
   * @param level - the level
   * @param depth - where figures stand that name no layer
   * @param camera - the camera of the frame
   * @param view - the view's size
   * @returns the layers, the lowest first
   */
  private coversOf(level: string | null, depth: FigurePlace, camera: Camera, view: ViewSize): CoverLayer[] {
    const ids = level === depth.after ? depth.sorted : [level];
    const covers: CoverLayer[] = [];
    for (const layer of this.map.layers) {
      const state = this.objectLayers.get(layer.id);
      if (state === undefined || !ids.includes(layer.id) || !sortsFigures(layer) || !layerShows(layer, this.variants, this.bases)) {
        continue;
      }
      const shift = layerShift(layer, camera, view, this.map.parallaxOriginX, this.map.parallaxOriginY);
      covers.push({ layer, index: state.index, shift, dim: this.bandsOf.get(layer.id)?.[0]?.alpha ?? 1 });
    }
    return covers;
  }

  /**
   * Records how a figure is drawn: its picture, or a dot and a label without one.
   *
   * @param figure - the figure
   * @param camera - the camera of the frame
   * @returns the picture or dot and the label, or `null` for a figure that cannot be drawn as it was given
   */
  private recordFigure(figure: StageFigure, camera: Camera): { readonly item: PaintItem; readonly label: PaintItem | undefined } | null {
    try {
      const painter = new MapPainter(this.geometry);
      if (figure.image === null) {
        painter.circle(figure.foot, DOT_RADIUS / camera.zoom, { fill: "accent", stroke: "paper", description: figure.name });
        painter.label(figure.name, { x: figure.foot.x, y: figure.foot.y - (DOT_RADIUS + 2) / camera.zoom }, { priority: 1 });
      } else {
        painter.image(figure.image, figure.frame ?? null, figure.foot, { ...figure.style, description: figure.name });
      }
      const [item, label] = painter.items;
      return item === undefined ? null : { item, label };
    } catch (error) {
      this.tellFigure(`figure ${figure.id}`, figure.id, error);
      return null;
    }
  }

  /**
   * Reports that something in front of a figure could not be drawn, once for each set of tileset images. The figure is
   * drawn without it until the view hands in other images.
   *
   * @param error - the reason
   */
  private coverFailed(error: unknown): void {
    const what = `cover ${this.atlas.version}`;
    if (!this.toldFigures.has(what)) {
      this.toldFigures.add(what);
      this.onError({ kind: error instanceof ClosedImageError ? "tileset-image" : "figures", error });
    }
  }

  /**
   * Draws the figures of a level, one after the other.
   *
   * @param context - the context
   * @param figures - the figures, in drawing order
   * @param names - takes the labels of figures without a picture
   * @param camera - the camera of the frame, on whole device pixels
   * @param view - the view's size
   */
  private drawFigures(context: Context2D, figures: readonly StandingFigure[], names: PaintItem[], camera: Camera, view: ViewSize): void {
    for (const figure of figures) {
      context.save();
      try {
        context.setTransform(1, 0, 0, 1, 0, 0);
        if (!this.drawCutOut(context, figure.cutOut)) {
          context.imageSmoothingEnabled = camera.zoom * view.pixelRatio < 1;
          drawWorldItems(context, [figure.placed], this.theme, this.atlas, view.pixelRatio);
        }
      } finally {
        context.restore();
      }
      this.lastFigures.push(figure);
      if (figure.label !== undefined) {
        names.push(figure.label);
      }
    }
  }

  /**
   * Draws a figure together with what stands in front of it.
   *
   * @param context - the context, with an identity transform
   * @param cutOut - the two, or `null` when nothing stands in front
   * @returns `false` when the figure is still to be drawn as it is
   */
  private drawCutOut(context: Context2D, cutOut: CutOut | null): boolean {
    if (cutOut === null) {
      return false;
    }
    try {
      this.cutOuts.draw(context, cutOut);
      return true;
    } catch (error) {
      this.coverFailed(error);
      return false;
    }
  }

  /**
   * Records an overlay's static part of an image tile, once.
   *
   * @param state - the overlay
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @returns the items; none when the overlay failed
   */
  private recordChunk(state: OverlayState, ix: number, iy: number): readonly PaintItem[] {
    const position = chunkKey(ix, iy);
    const recorded = state.chunks.get(position);
    if (recorded !== undefined || state.overlay.drawChunk === undefined || state.failed) {
      return recorded ?? [];
    }
    const painter = new MapPainter(this.geometry);
    try {
      state.overlay.drawChunk(painter, imageRect(ix, iy));
    } catch (error) {
      this.overlayFailed(state, error);
      return [];
    }
    state.chunks.set(position, painter.items);
    return painter.items;
  }

  /**
   * Switches an overlay off after it threw.
   *
   * @param state - the overlay
   * @param error - what it threw
   */
  private overlayFailed(state: OverlayState, error: unknown): void {
    if (state.failed) {
      return;
    }
    state.failed = true;
    state.chunks.clear();
    state.live = [];
    this.dropCached((key) => key.startsWith(`o:${state.overlay.id}:`));
    this.onOverlayError(state.overlay.id, error);
  }

  /**
   * Returns a label's width, measured once per size, font and text.
   *
   * @param context - the context to measure with
   * @param text - the text
   * @param size - the size in screen pixels
   * @returns the width in screen pixels
   */
  private labelWidth(context: Context2D, text: string, size: number): number {
    const key = `${size}|${text}`;
    let width = this.labelWidths.get(key);
    if (width === undefined) {
      if (this.labelWidths.size >= LABEL_WIDTHS) {
        this.labelWidths.clear();
      }
      context.font = `500 ${size}px ${this.theme.font}`;
      width = context.measureText(text).width;
      this.labelWidths.set(key, width);
    }
    return width;
  }

  /**
   * Draws the overlays: each one's static images per image tile, baked when missing within the allowance, then its
   * live items, then every overlay's icons and labels. Overlays marked `front` come after the others' icons, with their
   * own icons after them. An overlay that throws anywhere is switched off.
   *
   * @param context - the context
   * @param frameCamera - the camera of the frame
   * @param view - the view's size
   * @param level - the level
   * @param start - when the frame started
   * @param allowance - the frame's allowance
   * @param pending - whether overlays of what is not part of the map yet are drawn
   * @param names - the names of figures without a picture, placed with the overlays' labels
   * @returns whether some image was left for a later frame
   */
  private drawOverlays(
    context: Context2D,
    frameCamera: Camera,
    view: ViewSize,
    level: MipLevel,
    start: number,
    allowance: number,
    pending: boolean,
    names: readonly PaintItem[],
  ): { readonly deferred: boolean } {
    this.lastLabels = [];
    if (this.overlays.size === 0 && names.length === 0) {
      return { deferred: false };
    }
    const icons = new Map<string, Extract<PaintItem, { kind: "icon" }>[]>();
    const labels: Extract<PaintItem, { kind: "label" }>[] = [];
    const labelOwners = new Map<Extract<PaintItem, { kind: "label" }>, string>();
    let deferred = false;
    let baked = 0;
    const collect = (id: string, items: readonly PaintItem[], shift: WorldPoint): void => {
      const moved = shift.x !== 0 || shift.y !== 0;
      for (const item of items) {
        if (item.kind === "icon") {
          const list = icons.get(id) ?? [];
          list.push(moved ? { ...item, at: { x: item.at.x + shift.x, y: item.at.y + shift.y } } : item);
          icons.set(id, list);
        } else if (item.kind === "label") {
          // Labels are placed against the map's camera, so a layer's overlay hands them over where its layer shows them.
          const placed = moved ? { ...item, at: { x: item.at.x + shift.x, y: item.at.y + shift.y } } : item;
          labels.push(placed);
          labelOwners.set(placed, id);
        }
      }
    };
    collect(FIGURES, names, UNSHIFTED);
    // Overlays in front, such as comments, are drawn after the icons of the others, so no object icon covers them.
    const ordered = [...this.overlays.values()];
    const back = ordered.filter((state) => state.overlay.front !== true);
    const front = ordered.filter((state) => state.overlay.front === true);
    const drawIcons = (): void => {
      context.setTransform(1, 0, 0, 1, 0, 0);
      for (const [id, list] of icons) {
        const state = this.overlays.get(id);
        if (state === undefined || state.failed) {
          continue;
        }
        context.save();
        try {
          for (const icon of list) {
            if ("image" in icon.icon) {
              requireOpen(icon.icon.image);
            }
          }
          drawScreenItems(context, list, [], frameCamera, view.pixelRatio, this.theme);
        } catch (error) {
          this.overlayFailed(state, error);
        } finally {
          context.restore();
        }
      }
      icons.clear();
    };
    for (const state of [...back, ...front]) {
      if (state === front[0]) {
        drawIcons();
      }
      if (state.failed || (!pending && state.overlay.pending === true)) {
        continue;
      }
      const id = state.overlay.id;
      const shift = this.overlayShift(state.overlay, frameCamera, view);
      if (shift === null) {
        continue;
      }
      // An overlay of a layer is drawn as its layer moves: with a camera moved back by the layer's shift, world
      // pixels land where the layer's own content does.
      const camera = shift.x === 0 && shift.y === 0 ? frameCamera : { x: frameCamera.x - shift.x, y: frameCamera.y - shift.y, zoom: frameCamera.zoom };
      const range = visibleImages(camera, view, { x: 0, y: 0 });
      if (state.overlay.drawChunk !== undefined) {
        for (let iy = range.y0; iy <= range.y1 && !state.failed; iy++) {
          for (let ix = range.x0; ix <= range.x1 && !state.failed; ix++) {
            const items = this.recordChunk(state, ix, iy);
            collect(id, items, shift);
            const shapes = items.filter(isWorldSized);
            if (shapes.length === 0) {
              continue;
            }
            if (shapes.length <= LIGHT_OVERLAY_ITEMS) {
              // A few shapes cost less drawn now than a whole image composed every frame.
              const scale = camera.zoom * view.pixelRatio;
              context.save();
              try {
                context.setTransform(scale, 0, 0, scale, -camera.x * scale, -camera.y * scale);
                context.imageSmoothingEnabled = scale < 1;
                // Clipped to the image tile, as a baked image is: a shape recorded by every tile it meets is drawn
                // once, not once per tile on top of itself.
                const tile = imageRect(ix, iy);
                context.beginPath();
                context.rect(tile.x, tile.y, tile.width, tile.height);
                context.clip();
                drawWorldItems(context, shapes, this.theme, this.atlas, 1 / scale, tile);
              } catch (error) {
                this.overlayFailed(state, error);
              } finally {
                context.restore();
              }
              continue;
            }
            const key = `o:${id}:${chunkKey(ix, iy)}:${level}`;
            let entry = this.cache.get(key);
            if (entry === undefined) {
              if (baked > 0 && this.now() - start >= allowance) {
                deferred = true;
                continue;
              }
              try {
                entry = this.bakeOverlayChunk(key, items, ix, iy, level);
              } catch (error) {
                this.overlayFailed(state, error);
                break;
              }
              baked++;
            }
            const rect = deviceRect(imageRect(ix, iy), camera, view.pixelRatio, { x: 0, y: 0 });
            this.place(context, { entry, key, x: rect.x, y: rect.y, w: rect.width, h: rect.height });
          }
        }
      }
      if (state.overlay.drawLive !== undefined && !state.failed) {
        const painter = new MapPainter(this.geometry);
        const scale = camera.zoom * view.pixelRatio;
        context.save();
        try {
          const shown = { x: camera.x, y: camera.y, width: view.width / camera.zoom, height: view.height / camera.zoom };
          state.overlay.drawLive(painter, shown, start);
          state.live = painter.items;
          context.setTransform(scale, 0, 0, scale, -camera.x * scale, -camera.y * scale);
          context.imageSmoothingEnabled = scale < 1;
          // Images outside the view are skipped: a crowd of figures costs what the few in view cost.
          drawWorldItems(context, state.live, this.theme, this.atlas, 1 / scale, shown);
          collect(id, state.live, shift);
        } catch (error) {
          this.overlayFailed(state, error);
        } finally {
          context.restore();
        }
      }
    }
    drawIcons();
    const shown = labels.filter((label) => {
      const owner = labelOwners.get(label) ?? "";
      return owner === FIGURES || this.overlays.get(owner)?.failed === false;
    });
    if (shown.length > 0) {
      const placed = placeLabels(shown, frameCamera, view.width, view.height, (text, size) => this.labelWidth(context, text, size));
      context.save();
      try {
        drawScreenItems(context, [], placed, frameCamera, view.pixelRatio, this.theme);
        this.lastLabels = placed.map((label) => ({ overlayId: labelOwners.get(label.item) ?? "", label }));
      } catch (error) {
        this.onError({ kind: "overlay", error });
      } finally {
        context.restore();
      }
    }
    context.setTransform(1, 0, 0, 1, 0, 0);
    return { deferred };
  }

  /**
   * Bakes an overlay's world-sized items of an image tile at a level.
   *
   * @param key - the cache key
   * @param items - the tile's items
   * @param ix - the image tile's column
   * @param iy - the image tile's row
   * @param level - the level
   * @returns the cached image
   * @throws Error when the browser refuses the surface or an item cannot be drawn
   */
  private bakeOverlayChunk(key: string, items: readonly PaintItem[], ix: number, iy: number, level: MipLevel): Cached {
    const size = chunkImageSize(level);
    const surface = this.surfaces.create(size.width, size.height);
    const g = surface.context;
    const rect = imageRect(ix, iy);
    g.save();
    try {
      g.beginPath();
      g.rect(0, 0, size.width, size.height);
      g.clip();
      g.setTransform(level, 0, 0, level, -rect.x * level, -rect.y * level);
      g.imageSmoothingEnabled = level < 1;
      drawWorldItems(g, items.filter(isWorldSized), this.theme, this.atlas, 1 / level, rect);
    } finally {
      g.restore();
    }
    const entry: Cached = { image: surface.canvas, surface, bitmap: null, stale: false, nextChange: 0, drawnAt: 0, tile: chunkKey(ix, iy), version: ++this.contentVersion };
    this.store(key, entry);
    return entry;
  }

  // ----- baking backends -----

  /**
   * Makes the main thread's backend.
   *
   * @returns the backend
   */
  private mainBackend(): BakeBackend {
    return mainThreadBackend(this.surfaces, this.atlas, (key, image) => this.baked(key, image), (key, error) => this.bakeFailed(key, error));
  }

  /**
   * Starts baking in a worker when asked for and possible; falls back to the main thread if it fails.
   *
   * @param mode - the baking mode
   */
  private startWorker(mode: BakingMode): void {
    if (mode === "main") {
      return;
    }
    const capable = typeof Worker !== "undefined" && typeof OffscreenCanvas !== "undefined" && typeof createImageBitmap !== "undefined";
    if (mode === "auto" && !capable) {
      return;
    }
    const start = (port: WorkerPort): void => {
      if (this.disposed) {
        port.terminate();
        return;
      }
      const main = this.backend;
      main.dispose();
      this.backend = workerBackend(port, this.atlas, (image) => createImageBitmap(image), {
        onBaked: (key, image) => this.baked(key, image),
        onFailed: (key, error) => this.bakeFailed(key, error),
        onFailure: (jobs) => this.workerFailed(jobs),
        onAtlas: (bytes, failures) => {
          this.workerCopyBytes = bytes;
          this.updateBudget();
          if (failures > 0) {
            this.onError({ kind: "atlas-copy", error: new Error(`${failures} tileset images could not be copied for the worker`) });
          }
        },
      });
      this.invalidate();
    };
    const tryStart = (make: () => WorkerPort): void => {
      try {
        start(make());
      } catch (error) {
        this.onError({ kind: "bake", error });
      }
    };
    if (mode === "auto") {
      import("./bake/workerStart.ts").then(({ startBakeWorker }) => tryStart(startBakeWorker), (error: unknown) => this.onError({ kind: "bake", error }));
    } else {
      tryStart(mode);
    }
  }

  /**
   * Goes back to baking on the main thread after the worker failed, taking over the jobs the view wants now; jobs
   * baked ahead are dropped, as the main thread never bakes ahead.
   *
   * @param jobs - the jobs the worker had
   */
  private workerFailed(jobs: readonly BakeJob[]): void {
    this.workerCopyBytes = 0;
    this.backend = this.mainBackend();
    this.prefetchKeys.clear();
    for (const job of jobs) {
      if (job.priority < PREFETCH_PRIORITY) {
        this.backend.request(job);
      }
    }
    this.updateBudget();
    this.invalidate();
  }

  /**
   * Tells the view a new frame has something to show.
   */
  private invalidate(): void {
    if (!this.disposed) {
      this.onInvalidate();
    }
  }
}

/** The cells of a chunk no source holds any more. */
const EMPTY_CHUNK = new Uint32Array(CHUNK_CELLS * CHUNK_CELLS);

/**
 * Returns the grid of a map alone, without its layers, as a plain value that can be sent to a worker.
 *
 * @param map - the map
 * @returns the grid
 */
function shapeOf(map: RenderMap): GridShape {
  return {
    width: map.width,
    height: map.height,
    tileWidth: map.tileWidth,
    tileHeight: map.tileHeight,
    ...(map.orientation === undefined ? {} : { orientation: map.orientation }),
    ...(map.renderOrder === undefined ? {} : { renderOrder: map.renderOrder }),
    ...(map.staggerAxis === undefined ? {} : { staggerAxis: map.staggerAxis }),
    ...(map.staggerIndex === undefined ? {} : { staggerIndex: map.staggerIndex }),
    ...(map.hexSideLength === undefined ? {} : { hexSideLength: map.hexSideLength }),
    ...(map.infinite === undefined ? {} : { infinite: map.infinite }),
  };
}

/**
 * Returns whether two maps have different grids.
 *
 * @param a - one map
 * @param b - the other
 * @returns `true` when the cell size, size, orientation, render order or stagger differ
 */
function gridChanged(a: RenderMap, b: RenderMap): boolean {
  return a.width !== b.width || a.height !== b.height || a.tileWidth !== b.tileWidth || a.tileHeight !== b.tileHeight
    || (a.orientation ?? "orthogonal") !== (b.orientation ?? "orthogonal") || a.renderOrder !== b.renderOrder
    || a.staggerAxis !== b.staggerAxis || a.staggerIndex !== b.staggerIndex || a.hexSideLength !== b.hexSideLength
    || a.infinite !== b.infinite;
}

/**
 * Joins the areas of one edit into their bounding box when that covers little more than they do, as a brush stroke's
 * neighboring cells, so an image is repainted once instead of once per cell.
 *
 * @param areas - the areas
 * @returns the bounding box alone, or the areas as they are
 */
function mergeAreas(areas: readonly WorldRect[]): readonly WorldRect[] {
  if (areas.length < 2) {
    return areas;
  }
  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  let covered = 0;
  for (const area of areas) {
    minX = Math.min(minX, area.x);
    minY = Math.min(minY, area.y);
    maxX = Math.max(maxX, area.x + area.width);
    maxY = Math.max(maxY, area.y + area.height);
    covered += area.width * area.height;
  }
  const box = { x: minX, y: minY, width: maxX - minX, height: maxY - minY };
  return box.width * box.height <= covered * 2 ? [box] : areas;
}
