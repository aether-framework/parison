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
 * The shapes of the anchor of comments on maps, `core.map:comment-region` in data version 1: the marks a person drew,
 * the layer, the cells they cover and the view they were drawn in.
 *
 * @remarks
 * Types only, so the Map module's types package carries them to modules that show or write comments on maps with
 * `useComments(documentId, { anchor: { type: "core.map:comment-region", version: 1 } })`.
 *
 * @packageDocumentation
 */

export {};

/** A point in world pixels, `[x, y]`. */
export type RegionPoint = readonly [number, number];

/** A rectangle of cells. */
export interface CellBox {
  /** The first column. */
  readonly x: number;
  /** The first row. */
  readonly y: number;
  /** The columns, at least 1. */
  readonly width: number;
  /** The rows, at least 1. */
  readonly height: number;
}

/** One mark a person drew on the map; cells by column and row, free shapes in world pixels. */
export type RegionMark =
  | ({ readonly kind: "rect" } & CellBox)
  | { readonly kind: "cells"; readonly cells: readonly RegionPoint[] }
  | { readonly kind: "pin"; readonly at: RegionPoint }
  | { readonly kind: "lasso"; readonly points: readonly RegionPoint[] }
  | { readonly kind: "arrow"; readonly from: RegionPoint; readonly to: RegionPoint }
  | { readonly kind: "sketch"; readonly points: readonly RegionPoint[]; readonly color: string; readonly width: number };

/** The view a map was seen in. */
export interface RegionView {
  /** The world x in the middle of the view. */
  readonly x: number;
  /** The world y in the middle of the view. */
  readonly y: number;
  /** Screen pixels per world pixel. */
  readonly zoom: number;
  /** The chosen value per variant dimension. */
  readonly variants: Readonly<Record<string, string>>;
  /** The ids of the layers that showed. */
  readonly layers: readonly string[];
}

/** Where a comment on a map points. */
export interface CommentRegion {
  /** The marks, at least one. */
  readonly marks: readonly RegionMark[];
  /** The id of the layer the person was on. */
  readonly layer?: string;
  /** The cells the marks cover. */
  readonly bounds?: CellBox;
  /** The view the map was seen in. */
  readonly view?: RegionView;
}

/** The kinds of mark a person draws with the comment tool. */
export type MarkKind = "rect" | "cells" | "lasso" | "arrow" | "sketch";
