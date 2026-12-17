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
 * The composed sheets characters are drawn with, on a map and by other modules: each look composed once, as the look studio composes it,
 * and kept while it is used.
 *
 * @remarks
 * A look of parts lays its layers over each other and recolors them; a look drawn from a sheet recolors that sheet.
 * Either way the whole sheet of the rig is composed once, so every animation and direction is ready to draw, and many
 * characters of one look share it. A character whose look cannot be drawn gets a reason instead, which the map shows
 * with the dot it draws in its place and the module's service reports.
 *
 * @packageDocumentation
 */

import type { PaintImage } from "@parison-api/core.map";

import { drawList, sheetSize } from "../../appearance/compose/compose.ts";
import type { AssetRefJson, Layer, LookJson, RigJson } from "../../appearance/compose/compose.ts";
import { composeFrame, cut } from "../../appearance/studio/model/preview.ts";

/** A character's look as it is drawn: a composed sheet of a rig. */
export interface FigureLook {
  /** The composed sheet. */
  readonly image: PaintImage;
  /** The rig the sheet follows. */
  readonly rig: RigJson;
}

/**
 * Why a character is drawn as a dot: it has no look, its rig is gone, its look has no pictures, its rig no
 * animation, a sheet is still loading or could not be read, or the browser cannot compose pixels.
 */
export type FigureMiss = "noLook" | "noRig" | "noPictures" | "noMotion" | "loading" | "failed" | "noCanvas";

/** A character the map wants to draw. */
export interface FigureWant {
  /** The character's document id. */
  readonly character: string;
  /** Its usual look, if it has one. */
  readonly look: LookJson | undefined;
  /**
   * Its look's rig: a key that changes with each version, and the content; `"loading"` while the rigs are still on
   * their way, `undefined` when the rig is not found.
   */
  readonly rig: { readonly key: string; readonly content: RigJson } | "loading" | undefined;
}

/** A character's look, ready to be composed once its sheets are there. */
export interface FigurePlan {
  /** The character's document id. */
  readonly character: string;
  /** The rig's key, which names its version. */
  readonly key: string;
  /** The rig. */
  readonly rig: RigJson;
  /** The layers the look draws, bottom first. */
  readonly layers: readonly Layer[];
}

/** The characters a map can draw and those it cannot, before any sheet is read. */
export interface FigurePlans {
  /** The characters whose looks can be composed. */
  readonly plans: readonly FigurePlan[];
  /** The characters that are drawn as dots, with the reason. */
  readonly misses: ReadonlyMap<string, FigureMiss>;
}

/** A sheet's state as the asset hooks return it; the shape of the SDK's `AssetBitmapState`, over any bitmap. */
export type SheetState<B> =
  | { readonly status: "available"; readonly bitmap: B; readonly revision: number }
  | { readonly status: "loading" }
  | { readonly status: "not-available" }
  | { readonly status: "failed" };

/** How sheets are read and composed sheets made drawable; the browser's canvas, or a test's stand-in. */
export interface SpriteIo<B> {
  /**
   * Reads a sheet's pixels.
   *
   * @param bitmap - the decoded sheet
   * @returns its pixels as `0xAARRGGBB` row by row and its width, or `undefined` where pixels cannot be read
   */
  readonly pixels: (bitmap: B) => { readonly words: Uint32Array; readonly width: number } | undefined;
  /**
   * Makes composed pixels drawable.
   *
   * @param words - the pixels as `0xAARRGGBB`, row by row
   * @param width - the width in pixels
   * @param height - the height in pixels
   * @returns the image, or `null` where nothing can be drawn
   */
  readonly render: (words: Uint32Array, width: number, height: number) => PaintImage;
}

/** The figures of the characters: the looks that can be drawn and the reasons for the dots. */
export interface FigureLooks {
  /** The composed looks, by character. */
  readonly looks: ReadonlyMap<string, FigureLook>;
  /** The characters drawn as dots, with the reason. */
  readonly misses: ReadonlyMap<string, FigureMiss>;
}

/** How many pixels of composed sheets the cache keeps by default: about 32 MB. */
const BUDGET = 8_000_000;

/** One composed sheet in the cache. */
interface Sprite {
  /** The drawable sheet. */
  readonly image: PaintImage;
  /** Its size in pixels. */
  readonly pixels: number;
}

/**
 * The composed sheets, kept by what they show within a budget of pixels; the sheet used longest ago goes first.
 *
 * @remarks
 * A map with many characters composes each distinct look once; a frame after that only looks them up.
 */
export class SpriteCache {
  /** The sheets by key, the one used last at the end. */
  private readonly sprites = new Map<string, Sprite>();

  /** How many pixels of sheets it keeps. */
  private readonly budget: number;

  /** The pixels the kept sheets hold. */
  private held = 0;

  /**
   * Makes an empty cache.
   *
   * @param budget - how many pixels of sheets it keeps
   */
  constructor(budget: number = BUDGET) {
    this.budget = budget;
  }

  /**
   * Counts the pixels the kept sheets hold.
   *
   * @returns the pixels
   */
  get pixels(): number {
    return this.held;
  }

  /**
   * Returns a kept sheet and marks it used.
   *
   * @param key - what the sheet shows
   * @returns the sheet, or `undefined`
   */
  find(key: string): PaintImage | undefined {
    const sprite = this.sprites.get(key);
    if (sprite === undefined) return undefined;
    this.sprites.delete(key);
    this.sprites.set(key, sprite);
    return sprite.image;
  }

  /**
   * Keeps a sheet, dropping those used longest ago until the budget holds; a sheet larger than the whole budget is
   * kept alone.
   *
   * @param key - what the sheet shows
   * @param image - the sheet
   * @param pixels - its size in pixels
   */
  keep(key: string, image: PaintImage, pixels: number): void {
    const old = this.sprites.get(key);
    if (old !== undefined) {
      this.sprites.delete(key);
      this.held -= old.pixels;
    }
    for (const [each, sprite] of this.sprites) {
      if (this.held + pixels <= this.budget) break;
      this.sprites.delete(each);
      this.held -= sprite.pixels;
    }
    this.sprites.set(key, { image, pixels });
    this.held += pixels;
  }
}

/**
 * Names the rig a look follows.
 *
 * @param look - the look
 * @returns the rig document's id
 */
export function rigOf(look: LookJson): string {
  return "sheet" in look ? look.sheet.rig.rig.document : look.layered.rig.rig.document;
}

/**
 * Works out what each character's look draws, and which characters cannot be drawn from a look at all.
 *
 * @param wants - the characters
 * @returns the plans and the misses
 */
export function planLooks(wants: readonly FigureWant[]): FigurePlans {
  const plans: FigurePlan[] = [];
  const misses = new Map<string, FigureMiss>();
  for (const want of wants) {
    if (want.look === undefined) {
      misses.set(want.character, "noLook");
      continue;
    }
    if (want.rig === undefined || want.rig === "loading") {
      misses.set(want.character, want.rig === undefined ? "noRig" : "loading");
      continue;
    }
    const rig = want.rig.content;
    if (rig.animations.length === 0) {
      misses.set(want.character, "noMotion");
      continue;
    }
    const layers = drawList(rig, want.look);
    if (layers.length === 0) {
      misses.set(want.character, "noPictures");
      continue;
    }
    plans.push({ character: want.character, key: want.rig.key, rig, layers });
  }
  return { plans, misses };
}

/**
 * Lists the sheets the plans draw from, each once.
 *
 * @param plans - the plans
 * @returns the sheets
 */
export function sheetsOf(plans: FigurePlans): AssetRefJson[] {
  const seen = new Map<string, AssetRefJson>();
  for (const plan of plans.plans) {
    for (const layer of plan.layers) seen.set(`${layer.sheet.asset}@${layer.sheet.revision ?? ""}`, layer.sheet);
  }
  return [...seen.values()];
}

/**
 * Composes the looks whose sheets are there, from the cache where it can.
 *
 * @remarks
 * A look is composed only once every sheet it draws from has arrived, so no half-dressed figure is ever kept. The
 * key of a composed sheet names the rig's version, the layers with their colors and the revision of each sheet, so
 * an edited rig, look or picture is composed anew.
 *
 * @param plans - the plans
 * @param state - reads a sheet's state
 * @param cache - the composed sheets
 * @param io - reads and draws pixels
 * @returns the looks and the misses
 */
export function resolveLooks<B>(plans: FigurePlans, state: (ref: AssetRefJson) => SheetState<B>, cache: SpriteCache, io: SpriteIo<B>): FigureLooks {
  const looks = new Map<string, FigureLook>();
  const misses = new Map(plans.misses);
  const made = new Map<string, PaintImage | FigureMiss>();
  for (const plan of plans.plans) {
    const sheets = plan.layers.map((layer) => state(layer.sheet));
    const waiting = sheets.find((sheet) => sheet.status !== "available");
    if (waiting !== undefined) {
      misses.set(plan.character, waiting.status === "loading" ? "loading" : "failed");
      continue;
    }
    const revisions = sheets.map((sheet) => (sheet.status === "available" ? sheet.revision : -1));
    const key = JSON.stringify([plan.key, plan.layers, revisions]);
    let image: PaintImage | FigureMiss | undefined = made.get(key) ?? cache.find(key);
    if (image === undefined) {
      image = compose(plan, sheets, io);
      if (typeof image !== "string") {
        const size = sheetSize(plan.rig);
        cache.keep(key, image, size.width * size.height);
      }
    }
    made.set(key, image);
    if (typeof image === "string") misses.set(plan.character, image);
    else looks.set(plan.character, { image, rig: plan.rig });
  }
  return { looks, misses };
}

/**
 * Composes the whole sheet of a look.
 *
 * @param plan - the look
 * @param sheets - the states of its layers' sheets, all available
 * @param io - reads and draws pixels
 * @returns the drawable sheet, or why there is none
 */
function compose<B>(plan: FigurePlan, sheets: readonly SheetState<B>[], io: SpriteIo<B>): PaintImage | FigureMiss {
  const pixels = new Map<Layer, { readonly words: Uint32Array; readonly width: number }>();
  for (const [index, layer] of plan.layers.entries()) {
    const sheet = sheets[index];
    if (sheet?.status !== "available") return "failed";
    const read = io.pixels(sheet.bitmap);
    if (read === undefined) return "noCanvas";
    pixels.set(layer, read);
  }
  const { width, height } = sheetSize(plan.rig);
  const words = composeFrame({ x: 0, y: 0, width, height }, plan.layers, (layer, rect) => {
    const read = pixels.get(layer);
    return read === undefined ? undefined : cut(read.words, read.width, rect);
  });
  return io.render(words, width, height) ?? "noCanvas";
}
