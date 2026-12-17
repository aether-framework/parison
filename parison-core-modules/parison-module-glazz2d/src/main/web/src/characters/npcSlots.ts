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
 * The Characters module's slots as Glazz2D fills them: the section for its aspect in the character editor and the
 * layers it draws in the appearance studio's preview.
 *
 * @remarks
 * Structural copies of the shapes the Characters module documents, with the slot types declared for the SDK, so this
 * bundle builds without the Characters module's API package; a module that is not installed simply never shows the
 * contributions. The file holds types only.
 *
 * @packageDocumentation
 */

import type { ListedProblem } from "@parison/module-sdk";
import type { ComponentType } from "react";

/**
 * What the character editor hands the section of a module's aspect. The editor shows the section only while the stored
 * data is in the version this module declares, and stamps that version on every write, so the section always reads
 * and writes its current shape. Text that waits while the section is gone belongs at the draft key
 * `aspect:<payload type>`: the editor lets it go when the person resets or removes the aspect. While `inherited`
 * is set because someone else took the archetype's values, the section still shows it and lets the person discard it.
 */
export interface AspectSectionProps {
  /** The character or archetype the section shows. */
  readonly character: {
    /** The document's id. */
    readonly id: string;
    /** The name shown for it. */
    readonly name: string;
    /** Whether it is an archetype. */
    readonly archetype: boolean;
  };
  /** The module's data on the character: its own, or the one it inherits. */
  readonly aspect: {
    /** The data version it is stored in. */
    readonly version: number;
    /** The data. */
    readonly data: unknown;
  };
  /** Set when the data is inherited: the name of the archetype it comes from; inherited data is shown, not changed. */
  readonly inherited: { readonly from: string } | null;
  /** Whether the section may change the data. */
  readonly canEdit: boolean;
  /** The character's open problems placed on its module data; the section shows those whose code it knows. */
  readonly problems: readonly ListedProblem[];
  /**
   * Replaces the data; one step of the person's undo.
   *
   * @param data - the new data
   * @param label - the undo step's label, already translated
   * @returns whether the change was applied
   */
  readonly setData: (data: unknown, label: string) => Promise<boolean>;
  /**
   * Changes the data from its stored form at the moment of the change; one step of the person's undo.
   *
   * @param update - answers the new data from the current data
   * @param label - the undo step's label, already translated
   * @returns whether the change was applied
   */
  readonly changeData: (update: (current: unknown) => unknown, label: string) => Promise<boolean>;
}

/** A section for a module's aspect in the character editor. */
export interface AspectSectionContribution {
  /** The payload type of the aspect the section shows. */
  readonly payload: string;
  /**
   * Loads the section's component.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<AspectSectionProps>>;
}

/** Where a character stands in its frame, in sheet pixels. */
export interface RigFoot {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/** What a preview layer is given for one frame; only the parts Glazz2D reads. */
export interface PreviewLayerContext {
  /** The canvas, one canvas pixel per sheet pixel, the size of one frame. */
  readonly context: CanvasRenderingContext2D;
  /** The rig of the look. */
  readonly rig: {
    /** The width of a frame in pixels. */
    readonly frameWidth: number;
    /** The height of a frame in pixels. */
    readonly frameHeight: number;
    /** Where a character stands in its frame. */
    readonly foot: RigFoot;
  };
  /** The animation's key. */
  readonly animation: string;
  /** The direction's key. */
  readonly direction: string;
  /**
   * The character's aspects as they apply to it, own or inherited, by payload type; absent where the studio does not
   * pass them.
   */
  readonly aspects?: Readonly<Record<string, unknown>>;
}

/** A layer drawn under or over a character in the appearance studio's preview. */
export interface PreviewLayerContribution {
  /** The key of the layer's name in the contributing module's strings, shown on its switch. */
  readonly title: string;
  /** Whether it is drawn under the character or over it. */
  readonly place: "below" | "above";
  /** Whether it is on before the person turns it on or off. */
  readonly on?: boolean;
  /**
   * Draws the layer for one frame.
   *
   * @param layer - what to draw on and for what
   */
  readonly draw: (layer: PreviewLayerContext) => void;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** Sections modules add to the character editor for the data they keep on characters. */
    "core.npc/sections@1": AspectSectionContribution;
    /** Layers other modules draw under or over a character in the appearance studio's preview. */
    "core.npc/preview-layers@1": PreviewLayerContribution;
  }
}
