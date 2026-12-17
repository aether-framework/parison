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
 * The shapes of the appearance studio's preview layers that other modules contribute. Types only, so other modules can
 * name them through the Characters module's API without pulling in its code.
 *
 * @packageDocumentation
 */

import type { LookJson, RigJson } from "../compose/types.ts";

import type { PreviewFrame } from "./model/previewTypes.ts";

/** What a contributed preview layer draws on. */
export interface PreviewLayerContext {
  /** The canvas, one canvas pixel per sheet pixel, the size of one frame; drawing outside it is cut off. */
  readonly context: CanvasRenderingContext2D;
  /** The rig of the look. */
  readonly rig: RigJson;
  /** The look being previewed, with a variant already laid over the usual look. */
  readonly look: LookJson;
  /** The animation's key. */
  readonly animation: string;
  /** The direction's key. */
  readonly direction: string;
  /** The frame shown. */
  readonly frame: PreviewFrame;
  /**
   * The character's aspects as they apply to it, own or inherited, by payload type, such as the values a game engine
   * places the foot box or the emote by. Only the aspects of switched-on modules stored in the version their module
   * speaks are present; absent where the preview shows a look without a character.
   */
  readonly aspects?: Readonly<Record<string, unknown>>;
}

/**
 * A layer another module adds to the studio's preview.
 *
 * @example
 * ```ts
 * contribute("core.npc/preview-layers@1", "shadow", {
 *   title: "preview.shadow",
 *   place: "below",
 *   draw: ({ context, rig }) => {
 *     context.fillStyle = "rgb(0 0 0 / 0.3)";
 *     context.fillRect(rig.foot.x - 3, rig.foot.y - 1, 6, 2);
 *   },
 * });
 * ```
 */
export interface PreviewLayerContribution {
  /** The key of the layer's name in the contributing module's strings, shown on its switch. */
  readonly title: string;
  /** Whether it is drawn under the character or over it. */
  readonly place: "below" | "above";
  /**
   * Whether it is on before the person turns it on or off.
   *
   * @defaultValue false
   */
  readonly on?: boolean;
  /**
   * Draws the layer for one frame; called on every frame shown, so it must be quick and must not keep the context.
   *
   * @param layer - what to draw on and for what
   */
  readonly draw: (layer: PreviewLayerContext) => void;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** Layers other modules draw under or over a character in the appearance studio's preview. */
    "core.npc/preview-layers@1": PreviewLayerContribution;
  }
}
