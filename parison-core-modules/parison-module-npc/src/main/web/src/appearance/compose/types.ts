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
 * The shapes of a rig, a look and the frames they draw, as stored and as the composer reads them. Types only, so other
 * modules can name them through the Characters module's API without pulling in its code.
 *
 * @packageDocumentation
 */

/** A reference to a document, as stored. */
export interface DocumentRefJson {
  /** The document's id. */
  readonly document: string;
}

/** A reference to an asset, as stored. */
export interface AssetRefJson {
  /** The asset's id. */
  readonly asset: string;
  /** The pinned revision, if any. */
  readonly revision?: number;
}

/** A reference to a rig, as stored. */
export interface RigRefJson {
  /** The rig's document. */
  readonly rig: DocumentRefJson;
}

/** The choice of a rig part, as stored. */
export interface PartChoiceJson {
  /** The part: its rig and its id. */
  readonly part: { readonly rig: DocumentRefJson; readonly part: string };
}

/** A look dressed from a rig's parts, as stored. */
export interface LayeredJson {
  /** The rig. */
  readonly rig: RigRefJson;
  /**
   * The key of the body; left out while the look names none, as on a rig that has no bodies yet. Never empty: the
   * server refuses a key that is not a lower-case letter followed by lower-case letters, digits and underscores.
   */
  readonly bodyType?: string;
  /** The chosen part per slot key. */
  readonly parts: Readonly<Record<string, PartChoiceJson>>;
  /** Whether the look keeps its body, parts and recolors against a variant. */
  readonly locked: boolean;
  /** The ramp key per palette key. */
  readonly recolors: Readonly<Record<string, string>>;
}

/** A hand-drawn sheet look, as stored. */
export interface SheetJson {
  /** The rig whose frame layout the sheet follows. */
  readonly rig: RigRefJson;
  /** The sheet image. */
  readonly sheet: AssetRefJson;
  /** The ramp key per palette key. */
  readonly recolors: Readonly<Record<string, string>>;
}

/** A look, as stored: dressed from parts or a hand-drawn sheet. */
export type LookJson = { readonly layered: LayeredJson } | { readonly sheet: SheetJson };

/** A variant, reduced to what the pick reads. */
export interface VariantPick {
  /** The variant's stable id. */
  readonly id: string;
  /** Higher precedence wins over lower. */
  readonly precedence: number;
  /** The share among variants of the same precedence, at least 1. */
  readonly weight: number;
}

/** A part of a rig, as stored. */
export interface PartJson {
  /** The part's stable id. */
  readonly id: string;
  /** The key of its slot. */
  readonly slot: string;
  /** Its name. */
  readonly name: string;
  /** Its sheet. */
  readonly sheet: AssetRefJson;
  /** The bodies it fits; empty for every body. */
  readonly bodyTypes: readonly string[];
  /** The palettes it is drawn in. */
  readonly palettes: readonly string[];
  /** Its license, if any. */
  readonly license?: string;
  /** Who made it, if stated. */
  readonly credits?: string;
}

/** A rig, as stored. */
export interface RigJson {
  /** The width of a frame in pixels. */
  readonly frameWidth: number;
  /** The height of a frame in pixels. */
  readonly frameHeight: number;
  /** The frames in one row of a sheet. */
  readonly columns: number;
  /** Where a character stands in its frame. */
  readonly foot: { readonly x: number; readonly y: number; readonly width: number; readonly height: number };
  /** The directions, in sheet order. */
  readonly directions: readonly { readonly key: string; readonly name: string }[];
  /** The animations. */
  readonly animations: readonly {
    readonly key: string;
    readonly name: string;
    readonly first: number;
    readonly frames: number;
    readonly durations: readonly number[];
    readonly directions: readonly string[];
    readonly loop: boolean;
  }[];
  /** The bodies. */
  readonly bodyTypes: readonly { readonly key: string; readonly name: string; readonly drawOrder: readonly string[] }[];
  /** The slots, bottom first. */
  readonly slots: readonly { readonly key: string; readonly name: string; readonly required: boolean }[];
  /** The parts. */
  readonly parts: readonly PartJson[];
  /** The drawing rules. */
  readonly rules: readonly {
    readonly id: string;
    readonly name: string;
    readonly slot: string;
    readonly parts: readonly string[];
    readonly hides: readonly string[];
    readonly swaps: Readonly<Record<string, string>>;
  }[];
  /** The palettes. */
  readonly palettes: readonly {
    readonly key: string;
    readonly name: string;
    readonly source: readonly string[];
    readonly ramps: readonly { readonly key: string; readonly name: string; readonly colors: readonly string[] }[];
  }[];
}

/** One sheet of a draw list. */
export interface Layer {
  /** The slot the layer fills; absent for a hand-drawn sheet. */
  readonly slot?: string;
  /** The part drawn, after the rig's swaps; absent for a hand-drawn sheet. */
  readonly part?: string;
  /** The sheet image. */
  readonly sheet: AssetRefJson;
  /** Source color to new color, both `#rrggbb` in lower case. */
  readonly recolor: Readonly<Record<string, string>>;
}

/** A frame's rectangle on a sheet, in pixels. */
export interface FrameRect {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}
