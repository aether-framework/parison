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
 * Maps with figures for the tests of depth: made from a seed, changed step by step, drawn by the renderer and held
 * against the reference, pixel by pixel.
 *
 * @packageDocumentation
 */

import { seeded } from "../../chaos.test-support.ts";
import type { Failure } from "../../chaos.test-support.ts";
import { fakeClock, MemoryCells } from "../fake.test-support.ts";
import type { Camera, ViewSize } from "../geometry.ts";
import type { ObjectRenderLayer, RenderLayer, RenderObject } from "../layers/layers.ts";
import type { AtlasTileset, VariantImage } from "../layers/tiles.ts";
import { MapRenderer } from "../renderer.ts";
import type { FrameStats, RenderProblem } from "../renderer.ts";
import type { StageFigure } from "./figure.ts";
import { CLEAR, picture, pixelSurfaces } from "./pixels.test-support.ts";
import type { Color, PixelContext, PixelSurfaces } from "./pixels.test-support.ts";
import { inFrontOf, reference } from "./reference.test-support.ts";
import type { Stage } from "./reference.test-support.ts";

/** The view's size in device pixels: small, as the reference looks at every pixel on its own. */
const VIEW = { width: 72, height: 56 };

/** The middle of what the stages show: where four cached images meet. */
const MIDDLE = 512;

/** How far two colors may be apart in a channel: what numbers of 32 bits lose. */
const NEAR = 2e-3;

/** The first tile of the objects' sheet. */
export const TREES = 101;

/** What a layer has that a test does not change. */
const PLAIN = { visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 };

/**
 * Mixes numbers into a color that differs from its neighbors'.
 *
 * @param alpha - the opacity
 * @param numbers - whole numbers
 * @returns the color
 */
function shade(alpha: number, ...numbers: readonly number[]): Color {
  const random = seeded(numbers.reduce((sum, number) => Math.imul(sum, 31) + number, 7));
  return [random(), random(), random(), alpha];
}

/**
 * Makes the tilesets: tiles half a cell higher than a cell, the later four with holes and half transparent parts, with
 * a winter sheet; and trees of 16 by 24 pixels with clear corners, the second half with a half transparent shadow.
 *
 * @param cellWidth - the width of a cell
 * @param cellHeight - the height of a cell
 * @returns the tilesets
 */
export function tilesets(cellWidth = 16, cellHeight = 16): readonly AtlasTileset<VariantImage>[] {
  const tall = cellHeight + cellHeight / 2;
  const ground = (season: number): ReturnType<typeof picture> =>
    picture(cellWidth * 4, tall * 2, (x, y) => {
      const alpha = y < tall ? 1 : [0, 0.5, 1, 1][(x + y) % 4] ?? 1;
      return alpha === 0 ? CLEAR : shade(alpha, season, x >> 2, y >> 2);
    });
  const trees = picture(64, 48, (x, y) => {
    const [tx, ty] = [x % 16, y % 24];
    const corner = ty < 6 && (tx < 4 || tx > 11);
    return corner ? CLEAR : shade(y >= 24 && ty > 15 ? 0.5 : 1, 3, x >> 1, y >> 1);
  });
  const common = { columns: 4, tileCount: 8, margin: 0, spacing: 0, offsetX: 0, offsetY: 0 };
  return [
    { ...common, firstGid: 1, tileWidth: cellWidth, tileHeight: tall, image: { base: ground(1), variants: [{ dimension: "season", value: "winter", image: ground(2) }] }, tiles: new Map() },
    {
      ...common, firstGid: TREES, tileWidth: 16, tileHeight: 24, image: { base: trees },
      // An object rests on its tile also when the tile moves.
      tiles: new Map([[3, { animation: [{ tileId: 0, duration: 100 }, { tileId: 1, duration: 100 }] }]]),
    },
  ];
}

/** The picture figures are cut from: two frames of 12 by 20 pixels with clear corners. */
export const ACTOR = picture(24, 20, (x, y) => (y < 4 && (x % 12 < 3 || x % 12 > 8) ? CLEAR : shade(1, 9, x >> 1, y >> 1)));

/**
 * Makes a tile layer.
 *
 * @param id - its id
 * @param cells - its cells as `[x, y, gid]`
 * @param fields - fields to change
 * @returns the layer
 */
export function tiles(id: string, cells: readonly (readonly [number, number, number])[], fields: Partial<RenderLayer> = {}): RenderLayer {
  const grid = new MemoryCells();
  for (const [x, y, gid] of cells) {
    grid.put(x, y, gid);
  }
  return { ...PLAIN, ...fields, kind: "tiles", id, cells: grid } as RenderLayer;
}

/**
 * Makes a tree: an object with a tile.
 *
 * @param id - its id
 * @param x - its left edge, in an orthogonal map
 * @param y - its lower edge
 * @param fields - fields to change
 * @returns the tree
 */
export function tree(id: string, x: number, y: number, fields: Partial<RenderObject> = {}): RenderObject {
  return { id, x, y, width: 16, height: 24, rotation: 0, shape: "rectangle", gid: TREES, visible: true, opacity: 1, ...fields };
}

/**
 * Makes an object layer whose objects are ordered by their feet.
 *
 * @param id - its id
 * @param objects - its objects
 * @param fields - fields to change
 * @returns the layer
 */
export function objects(id: string, objects: readonly RenderObject[], fields: Partial<ObjectRenderLayer> = {}): RenderLayer {
  return { ...PLAIN, color: null, drawOrder: "topdown", ...fields, kind: "objects", id, objects: new Map(objects.map((object) => [object.id, object])) };
}

/**
 * Makes a figure.
 *
 * @param id - its id and name
 * @param x - its feet across
 * @param y - its feet down
 * @param fields - fields to change
 * @returns the figure
 */
export function figure(id: string, x: number, y: number, fields: Partial<StageFigure> = {}): StageFigure {
  return { id, name: id, foot: { x, y }, image: ACTOR, frame: { x: 0, y: 0, width: 12, height: 20 }, ...fields };
}

/**
 * Makes an orthogonal stage of 64 by 64 cells of 16 pixels.
 *
 * @param layers - its layers, bottom first
 * @param figures - its figures
 * @param fields - fields to change
 * @returns the stage
 */
export function stage(layers: readonly RenderLayer[], figures: readonly StageFigure[], fields: Partial<Stage> = {}): Stage {
  return {
    map: { width: 64, height: 64, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: "#203040", layers },
    tilesets: tilesets(),
    variants: new Map(),
    bases: new Map([["season", "summer"]]),
    hint: { caller: [], roles: ["trees", "lamps"] },
    figures,
    ...fields,
  };
}

/** The ground around the middle, every cell with a tile. */
export const GROUND: readonly (readonly [number, number, number])[] = Array.from({ length: 144 }, (_, index) => [26 + (index % 12), 26 + Math.floor(index / 12), 1 + (index % 4)] as const);

/** A stage with how it is looked at. */
export interface Shown {
  /** The map and all its figures. */
  readonly stage: Stage;
  /** The camera. */
  readonly camera: Camera;
  /** The view's size. */
  readonly view: ViewSize;
}

/**
 * Looks at the middle of a stage.
 *
 * @param made - the stage
 * @param zoom - the zoom
 * @param pixelRatio - device pixels per CSS pixel
 * @returns the stage with its camera
 */
export function lookedAt(made: Stage, zoom = 1, pixelRatio = 1): Shown {
  const view = { width: VIEW.width / pixelRatio, height: VIEW.height / pixelRatio, pixelRatio };
  return { stage: made, view, camera: { x: MIDDLE - view.width / zoom / 2, y: MIDDLE - view.height / zoom / 2, zoom } };
}

/** What a step changes. */
export type StepKind = "walk" | "still" | "pan" | "zoom" | "object" | "layer" | "season" | "time";

/** A step, which does the same wherever it stands in a sequence. */
export interface Step {
  /** What it changes. */
  readonly kind: StepKind;
  /** The seed of how. */
  readonly seed: number;
}

/**
 * Picks one of several.
 *
 * @typeParam T - what is picked
 * @param random - the generator
 * @param from - what to pick from, at least one
 * @returns the one
 */
function pick<T>(random: () => number, from: readonly T[]): T {
  return from[Math.floor(random() * from.length)] as T;
}

/**
 * Makes figures around the middle.
 *
 * @param random - the generator
 * @param layers - the ids of the map's layers
 * @returns the figures
 */
function someFigures(random: () => number, layers: readonly string[]): StageFigure[] {
  return Array.from({ length: 1 + Math.floor(random() * 5) }, (_, index) => {
    // Whole even feet meet those of trees; others lie between the pixels.
    const between = random() < 0.3 ? random() : 0;
    const x = MIDDLE + 2 * Math.round(random() * 36 - 18) + between;
    const y = MIDDLE + 2 * Math.round(random() * 36 - 12) + between;
    const level = random();
    return figure(`f${index}`, x, y, {
      frame: { x: random() < 0.5 ? 0 : 12, y: 0, width: 12, height: 20 },
      style: {
        flipX: random() < 0.3,
        opacity: random() < 0.15 ? 0.5 : 1,
        ...(random() < 0.2 ? { anchor: { x: 0.4, y: 0.9 } } : {}),
        ...(random() < 0.2 ? { width: 24, height: 40 } : {}),
      },
      ...(level < 0.25 ? { layer: pick(random, layers) } : level < 0.3 ? { layer: "gone" } : {}),
    });
  });
}

/**
 * Makes a stage from a seed: orthogonal or isometric; ground, sorted layers with trees, flat layers between and above
 * them, with opacity, tint, shift, seasons and a blend mode here and there; trees mirrored, turned, scaled and half
 * transparent.
 *
 * @param seed - the seed
 * @returns the stage with its camera
 */
export function stageOf(seed: number): Shown {
  const random = seeded(seed);
  const isometric = random() < 0.3;
  // Edges that lie across the pixels look different in a cached image that is enlarged, so they are not enlarged here.
  const askew = random() < 0.2;
  const [tileWidth, tileHeight] = isometric ? [32, 16] : [16, 16];
  const sometimes = (): Partial<RenderLayer> => ({
    ...(random() < 0.25 ? { opacity: 0.5 } : {}),
    ...(random() < 0.2 ? { tint: pick(random, ["#8090ff", "#80ffc080"]) } : {}),
    ...(random() < 0.25 ? { offsetX: 2 * Math.round(random() * 8 - 4), offsetY: 2 * Math.round(random() * 8 - 4) } : {}),
    ...(random() < 0.1 ? { parallaxX: 0.9871, parallaxY: 0.9913 } : {}),
    ...(random() < 0.1 ? { visible: false } : {}),
  });
  const cells = (share: number, first: number): (readonly [number, number, number])[] => {
    const found: (readonly [number, number, number])[] = [];
    for (let row = 0; row < 12; row++) {
      for (let column = 0; column < 12; column++) {
        if (random() < share) {
          const flips = random() < 0.2 ? 0x80000000 : random() < 0.2 ? 0x40000000 : 0;
          found.push([(isometric ? 10 : 26) + column, (isometric ? 42 : 26) + row, first + Math.floor(random() * 4) + flips]);
        }
      }
    }
    return found;
  };
  const trees = (name: string): RenderObject[] =>
    Array.from({ length: 2 + Math.floor(random() * 8) }, (_, index) => {
      const rotation = random() < 0.75 ? 0 : askew ? 30 : pick(random, [90, 180, 270]);
      const across = random() < 0.15;
      const size = random() < 0.2 ? 2 : 1;
      const at = { x: MIDDLE + 2 * Math.round(random() * 40 - 24), y: MIDDLE + 2 * Math.round(random() * 40 - 12) + (rotation === 0 ? 0 : 1) };
      const place = isometric ? { x: at.y + (at.x - 1024) / 2, y: at.y - (at.x - 1024) / 2 } : at;
      const flips = (random() < 0.2 ? 0x80000000 : 0) + (random() < 0.2 ? 0x40000000 : 0) + (across ? 0x20000000 : 0);
      return tree(`${name}${index}`, place.x, place.y, {
        width: size * (across ? 24 : 16),
        height: size * (across ? 16 : 24),
        rotation,
        gid: TREES + Math.floor(random() * 8) + flips,
        opacity: random() < 0.15 ? 0.5 : 1,
        visible: random() > 0.1,
        order: String(Math.floor(random() * 4)),
      });
    });
  const pond = picture(48, 40, (x, y) => shade(x < 24 ? 1 : 0.5, 5, x >> 3, y >> 3));
  const layers: RenderLayer[] = [tiles("ground", cells(0.9, 1))];
  if (random() < 0.2) {
    layers.push({ ...PLAIN, kind: "image", id: "pond", image: { base: pond }, repeatX: false, repeatY: false, offsetX: 490, offsetY: 500 });
  }
  if (random() < 0.3) {
    layers.push(objects("marks", trees("m"), { ...(sometimes() as Partial<ObjectRenderLayer>), drawOrder: "index" }));
  }
  layers.push(objects("trees", trees("t"), sometimes() as Partial<ObjectRenderLayer>));
  if (random() < 0.3) {
    layers.push(tiles("bridge", cells(0.2, 5), sometimes()));
  }
  if (random() < 0.4) {
    layers.push(objects("lamps", trees("l"), { ...(sometimes() as Partial<ObjectRenderLayer>), ...(random() < 0.2 ? { blendMode: "multiply" } : {}) }));
  }
  if (random() < 0.4) {
    layers.push(objects("snow", trees("s"), { ...(sometimes() as Partial<ObjectRenderLayer>), variant: { dimension: "season", value: "winter" } }));
  }
  layers.push(tiles("roofs", cells(0.25, 5), sometimes()));
  if (random() < 0.3) {
    layers.push(tiles("sky", cells(0.2, 5), { ...sometimes(), blendMode: "multiply" }));
  }
  const known = random();
  const pixelRatio = !askew && random() < 0.3 ? 2 : 1;
  return lookedAt(
    stage(layers, someFigures(random, layers.map((layer) => layer.id)), {
      map: {
        width: 64, height: 64, tileWidth, tileHeight, parallaxOriginX: 0, parallaxOriginY: 0, layers,
        backgroundColor: random() < 0.5 ? "#203040" : null, ...(isometric ? { orientation: "isometric" as const } : {}),
      },
      tilesets: tilesets(tileWidth, tileHeight),
      hint: known < 0.2 ? { caller: [], roles: [] } : known < 0.35 ? { caller: ["trees", "bridge"], roles: [] } : { caller: [], roles: ["trees", "lamps", "snow"] },
    }),
    askew ? pick(random, [0.5, 1]) : pick(random, [0.5, 1, 1.5, 2]),
    pixelRatio,
  );
}

/**
 * Takes a step.
 *
 * @param shown - the stage as it was
 * @param step - the step; one that lets time pass changes nothing here
 * @returns the stage after it
 */
export function taken(shown: Shown, step: Step): Shown {
  const random = seeded(step.seed);
  const { camera } = shown;
  const { map } = shown.stage;
  const changed = (fields: Partial<Stage>): Shown => ({ ...shown, stage: { ...shown.stage, ...fields } });
  const withLayer = (id: string, change: (layer: RenderLayer) => RenderLayer): Shown => changed({ map: { ...map, layers: map.layers.map((layer) => (layer.id === id ? change(layer) : layer)) } });
  switch (step.kind) {
    case "walk":
      return changed({ figures: someFigures(random, map.layers.map((layer) => layer.id)) });
    case "pan":
      return { ...shown, camera: { ...camera, x: camera.x + random() * 12 - 6, y: camera.y + random() * 12 - 6 } };
    case "zoom": {
      // Trees that stand askew are not enlarged, see stageOf.
      const askew = map.layers.some((layer) => layer.kind === "objects" && [...layer.objects.values()].some((object) => object.rotation % 90 !== 0));
      return lookedAt(shown.stage, pick(random, askew ? [0.5, 1] : [0.5, 1, 1.5, 2]), shown.view.pixelRatio);
    }
    case "object": {
      const layer = pick(random, map.layers.filter((candidate) => candidate.kind === "objects"));
      const object = layer.kind === "objects" ? pick(random, [...layer.objects.values()]) : undefined;
      if (object === undefined) {
        return shown;
      }
      const next = pick<Partial<RenderObject>>(random, [{ x: object.x + 4, y: object.y + 4 }, { visible: !object.visible }, { opacity: 1.5 - object.opacity }, { gid: TREES + Math.floor(random() * 8) }]);
      return withLayer(layer.id, (found) => (found.kind === "objects" ? { ...found, objects: new Map(found.objects).set(object.id, { ...object, ...next, ...("gid" in next ? { width: 16, height: 24 } : {}) }) } : found));
    }
    case "layer":
      return withLayer(pick(random, map.layers).id, (layer) => ({ ...layer, ...pick<Partial<RenderLayer>>(random, [{ visible: !layer.visible }, { opacity: 1.5 - layer.opacity }, { tint: layer.tint === null ? "#ffb080" : null }, { offsetX: layer.offsetX + 4 }]) }) as RenderLayer);
    case "season":
      return changed({ variants: shown.stage.variants.size === 0 ? new Map([["season", "winter"]]) : new Map() });
    default:
      return shown;
  }
}

/**
 * Leaves out the figures something stands in front of.
 *
 * @param shown - the stage
 * @returns the stage with the others
 */
export function uncovered(shown: Shown): Shown {
  return { ...shown, stage: { ...shown.stage, figures: shown.stage.figures.filter((one) => inFrontOf(shown.stage, shown.camera, shown.view, one).length === 0) } };
}

/** A drawn frame. */
export interface Drawn {
  /** The canvas it was drawn on. */
  readonly pixels: PixelContext;
  /** What the renderer says of it. */
  readonly stats: FrameStats;
  /** The images drawn for it, on every canvas. */
  readonly images: number;
}

/** A renderer that shows a stage. */
export interface Theater {
  /** The renderer. */
  readonly renderer: MapRenderer;
  /** Its surfaces. */
  readonly surfaces: PixelSurfaces;
  /** What it reported, without figures that name a layer the map does not have. */
  readonly problems: RenderProblem[];
  /** The cached images that became ready so far. */
  readonly baked: () => number;
  /**
   * Shows another state of the stage.
   *
   * @param shown - the stage
   */
  readonly show: (shown: Shown) => void;
  /**
   * Draws one frame.
   *
   * @returns the frame
   */
  readonly frame: () => Drawn;
  /**
   * Draws frames until no cached image is missing or old, and then one more.
   *
   * @returns the last frame
   */
  readonly settled: () => Drawn;
  /**
   * Lets time pass.
   *
   * @param millis - how much
   */
  readonly wait: (millis: number) => void;
}

/**
 * Starts a renderer with a stage.
 *
 * @param first - the stage
 * @param paints - `false` for tests that count and look at no pixel
 * @returns the renderer and what a test does with it
 */
export function theater(first: Shown, paints = true): Theater {
  let shown = first;
  let baked = 0;
  const surfaces = pixelSurfaces(paints);
  const clock = fakeClock();
  const problems: RenderProblem[] = [];
  const renderer = new MapRenderer({
    map: first.stage.map,
    tilesets: first.stage.tilesets,
    variants: first.stage.variants,
    variantBases: first.stage.bases,
    surfaces,
    baking: "main",
    now: clock.now,
    onInvalidate: () => baked++,
    onError: (problem) => {
      if (!(problem.kind === "figures" && /has no layer "gone"/.test(String(problem.error)))) {
        problems.push(problem);
      }
    },
  });
  renderer.setFigures(() => shown.stage.figures, first.stage.hint);
  const frame = (): Drawn => {
    const { pixels, context } = surfaces.view(shown.view.width * shown.view.pixelRatio, shown.view.height * shown.view.pixelRatio);
    const before = surfaces.tally.images;
    const stats = renderer.render(context, shown.camera, shown.view);
    return { pixels, stats, images: surfaces.tally.images - before };
  };
  return {
    renderer,
    surfaces,
    problems,
    baked: () => baked,
    show: (next) => {
      if (next.stage.map !== shown.stage.map) {
        renderer.setMap(next.stage.map);
      }
      if (next.stage.variants !== shown.stage.variants) {
        renderer.setVariants(next.stage.variants, next.stage.bases);
      }
      shown = next;
    },
    frame,
    settled: () => {
      for (let count = 0; count < 30; count++) {
        const { stats } = frame();
        if (stats.missing === 0 && stats.pendingBakes === 0) {
          return frame();
        }
      }
      throw new Error("The cached images are not complete after 30 frames");
    },
    wait: (millis) => clock.advance(millis),
  };
}

/** Where a picture is wrong. */
export interface Difference {
  /** How many pixels are wrong. */
  readonly wrong: number;
  /** How many of them show what is seen while nothing is put in front of figures. */
  readonly uncut: number;
  /** The first wrong pixel in words. */
  readonly message: string;
}

/**
 * Holds a drawn frame against the reference.
 *
 * @param pixels - the canvas
 * @param shown - the stage
 * @returns where it is wrong, or `null` when every pixel is right
 */
export function difference(pixels: PixelContext, shown: Shown): Difference | null {
  const right = reference(shown.stage, shown.camera, shown.view);
  const flat = reference(shown.stage, shown.camera, shown.view, false);
  let wrong = 0;
  let uncut = 0;
  let message = "";
  for (let y = 0; y < pixels.canvas.height; y++) {
    for (let x = 0; x < pixels.canvas.width; x++) {
      const { color, by } = right(x, y);
      const seen = pixels.canvas.at(x, y);
      if (near(seen, color)) {
        continue;
      }
      const without = flat(x, y);
      wrong++;
      uncut += near(seen, without.color) ? 1 : 0;
      message ||= `pixel ${x},${y} is ${words(seen)} and must be ${words(color)}, from the bottom up: ${by.join(", ")}`;
    }
  }
  return wrong === 0 ? null : { wrong, uncut, message: `${wrong} pixels are wrong, ${uncut} of them as if nothing stood in front of figures; ${message}` };
}

/**
 * Returns whether two colors look the same.
 *
 * @param a - one color
 * @param b - the other
 * @returns `true` when they do
 */
function near(a: Color, b: Color): boolean {
  return Math.abs(a[3] - b[3]) < NEAR && [0, 1, 2].every((index) => Math.abs((a[index] ?? 0) * a[3] - (b[index] ?? 0) * b[3]) < NEAR);
}

/**
 * Writes a color.
 *
 * @param color - the color
 * @returns its channels with two digits
 */
function words(color: Color): string {
  return `(${color.map((channel) => channel.toFixed(2)).join(" ")})`;
}

/**
 * Plays steps on a stage and holds the picture against the reference after each.
 *
 * @param seed - the seed of the stage
 * @param steps - the steps
 * @param change - changes each state before it is shown, such as {@link uncovered}
 * @returns the first failure, or `null`
 */
export function played(seed: number, steps: readonly Step[], change: (shown: Shown) => Shown = (shown) => shown): Failure | null {
  let state = stageOf(seed);
  const used = new Set<string>();
  /**
   * Returns whether a figure names a layer none has named yet, which splits the cached images there.
   *
   * @param shown - the stage
   * @returns `true` when one does
   */
  const splits = (shown: Shown): boolean => {
    const before = used.size;
    shown.stage.figures.forEach(({ layer }) => layer !== undefined && layer !== "gone" && used.add(layer));
    return used.size > before;
  };
  const made = theater(change(state));
  splits(change(state));
  made.settled();
  for (const [index, step] of steps.entries()) {
    state = taken(state, step);
    const shown = change(state);
    made.show(shown);
    if (step.kind === "time") {
      made.wait(130);
    }
    // What changes no cached image is right in its first frame; the first figure on a layer is right once the images split there.
    const at = !splits(shown) && (step.kind === "walk" || step.kind === "still") ? made.frame() : made.settled();
    const found = difference(at.pixels, shown);
    if (found !== null) {
      return { rule: found.wrong === found.uncut ? "cut-out" : "picture", step: index, message: found.message };
    }
    if (made.problems.length > 0) {
      return { rule: "problem", step: index, message: String(made.problems[0]?.error) };
    }
  }
  made.renderer.dispose();
  return null;
}
