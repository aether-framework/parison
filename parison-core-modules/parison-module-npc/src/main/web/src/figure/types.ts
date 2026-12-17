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
 * The characters of a project as other modules read and draw them in the browser: the service `core.npc/characters@1`,
 * a figure that moves and a field that picks a character.
 *
 * @packageDocumentation
 */

import type { Loadable, ProvidedComponent } from "@parison/module-sdk";

import type { AssetRefJson, FrameRect } from "../appearance/compose/types.ts";

/** The direction a character faces. */
export type Facing = "NORTH" | "EAST" | "SOUTH" | "WEST";

/** One of a character's expressions, such as happy. */
export interface CharacterExpression {
  /** The expression's stable id, as an `ExpressionRef` holds it. */
  readonly id: string;
  /** What the cast calls it, or `null` for a portrait whose expression the cast does not list, or while the cast cannot be read. */
  readonly name: string | null;
  /** The character's portrait for it, or `null` when it has none; show it with `useAssetBitmap` or `context.assets.bitmap`. */
  readonly portrait: AssetRefJson | null;
}

/** One of a character's outfits: a look it wears instead of its usual one, such as a winter coat. */
export interface CharacterOutfit {
  /** The outfit's stable id, for {@link LookChoice.outfit}. */
  readonly id: string;
  /** What people call it. */
  readonly name: string;
}

/** What other modules may know of a character, with everything it inherits from its archetypes. */
export interface CharacterInfo {
  /** The character document's id. */
  readonly id: string;
  /** The character document's name, as the project explorer shows it; empty when it has none. */
  readonly name: string;
  /**
   * The text that holds the name players read, or `null` for none. Read it with Translation's strings where the
   * player's name matters; without Translation, show {@link name}.
   */
  readonly nameText: { readonly table: { readonly document: string }; readonly entry: string } | null;
  /** The portrait people know it by, or `null` when it has none. */
  readonly face: AssetRefJson | null;
  /** The expressions of the cast in their order, then those only the character still has a portrait for. */
  readonly expressions: readonly CharacterExpression[];
  /** Its outfits in the order of its look; empty when it only has its usual look. */
  readonly outfits: readonly CharacterOutfit[];
}

/** Which of a character's looks to draw. */
export interface LookChoice {
  /**
   * The outfit by id, or `null` for the usual look.
   *
   * @remarks
   * Outfits have conditions, such as a season, which only the server evaluates; name the one your scene wants. An
   * outfit the character does not have draws the usual look, and {@link Figure.outfit} says so.
   *
   * @defaultValue `null`
   */
  readonly outfit?: string | null;
}

/**
 * Why a character that could be read has no picture.
 *
 * - `look`: it has no look yet, and none to inherit.
 * - `rig`: the rig its look follows was deleted or is hidden.
 * - `animation`: its rig has no animation yet.
 * - `pictures`: its look draws nothing, or an image it draws from was deleted or is hidden.
 * - `canvas`: this browser cannot compose pixels.
 */
export type FigureGap = "look" | "rig" | "animation" | "pictures" | "canvas";

/** How large a figure is drawn and which of its points stands on the ground; fits the map painter's `ImageStyle`. */
export interface FigureStyle {
  /** The width in world pixels. */
  readonly width: number;
  /** The height in world pixels. */
  readonly height: number;
  /** The point its feet stand on, as fractions of the width and the height. */
  readonly anchor: {
    /** The fraction across, 0 at the left edge. */
    readonly x: number;
    /** The fraction down, 0 at the top edge. */
    readonly y: number;
  };
}

/** One moment of a figure, ready for a canvas or the map's painter. */
export interface FigureDrawing {
  /** The composed sheet every moment of the figure is cut from, or `null` when there is nothing to draw; see {@link Figure.gap}. Never change it. */
  readonly image: CanvasImageSource | null;
  /** The part of the sheet this moment shows; absent without an image. */
  readonly frame?: FrameRect;
  /** The size and the foot point; absent without an image. */
  readonly style?: FigureStyle;
  /** The key of the animation it shows, or `null` while the figure stands still. */
  readonly animation: string | null;
}

/** An animation a figure can play. */
export interface FigureAnimation {
  /** The key, for the pose of {@link Figure.at}. */
  readonly key: string;
  /** What people call it. */
  readonly name: string;
}

/** What a figure does at a moment. */
export interface FigurePose {
  /** The key of the animation it plays, or `null` to stand still. */
  readonly animation: string | null;
  /** The way it faces. */
  readonly facing: Facing;
}

/** A character in one look, drawable at any moment. */
export interface Figure {
  /** The outfit it wears, or `null` for the usual look; differs from the asked one when the character has no such outfit. */
  readonly outfit: string | null;
  /** Why there is nothing to draw, or `null` when there is. */
  readonly gap: FigureGap | null;
  /** The animations it can play, in the rig's order. */
  readonly animations: readonly FigureAnimation[];
  /**
   * Returns the figure at a moment.
   *
   * @remarks
   * A pure function: the same pose and time always answer the same drawing, so playing, scrubbing and jumping show
   * the same picture. Each frame shows as long as its rig says; a looping animation starts over, any other holds its
   * last frame. An animation the rig does not have stands still, and one that does not face the wanted way faces the
   * first way it has.
   *
   * @param pose - the animation and the way it faces
   * @param ms - the time since the animation began, in milliseconds; before its beginning it shows the first frame
   * @returns the drawing
   */
  readonly at: (pose: FigurePose, ms: number) => FigureDrawing;
}

/**
 * The characters of a project in the browser.
 *
 * @remarks
 * Every answer comes at once and says where it stands, so it can be read in a render and in every frame of a canvas:
 * `missing` is a character that does not exist or is hidden, `unreadable` one that is damaged or of a newer version,
 * and `failed` one nothing is known about, as on a lost connection. An answer is the same object until something
 * changes. Subscribe while you show one; without a listener, answers are not kept current.
 *
 * @example
 * ```tsx
 * const characters = useService("core.npc/characters@1", "^1.0");
 * if (characters === null) return <p>{t("noCharacters")}</p>;
 * const figure = characters.figure(id, { outfit: "winter" }); // and render again when characters.subscribe calls
 * if (figure.state === "missing") return <p>{t("characterGone")}</p>;
 * if (figure.state === "ready") painter.image(figure.value.at({ animation: "walk", facing: "EAST" }, ms).image, …);
 * ```
 */
export interface CharactersService {
  /**
   * Lists the characters the person sees, by name.
   *
   * @remarks
   * Those that cannot be read are left out; ask {@link get} for what became of one.
   *
   * @returns the characters; `ready` and empty only when the project is known to have none
   */
  readonly list: () => Loadable<readonly CharacterInfo[]>;
  /**
   * Returns one character.
   *
   * @param character - the character document's id
   * @returns the character; what it inherits is left out while its archetype cannot be read
   */
  readonly get: (character: string) => Loadable<CharacterInfo>;
  /**
   * Returns a character's drawn figure.
   *
   * @remarks
   * It is `ready` once the look, its rig and every image are there, and stays so while a change to them loads. It is
   * `unreadable` or `failed` also when something its look needs is; a character without a look is `ready` with a
   * {@link Figure.gap}.
   *
   * @param character - the character document's id
   * @param choice - the look to draw; the usual one by default
   * @returns the figure
   */
  readonly figure: (character: string, choice?: LookChoice) => Loadable<Figure>;
  /**
   * Listens for changes of any answer.
   *
   * @param listener - called after a change; ask again then
   * @returns a function that stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
}

/** The properties of `core.npc/figure@1`, a character's figure or portrait for lists, lines and previews. */
export interface CharacterFigureProps {
  /** The character document's id. */
  readonly character: string;
  /**
   * The look, as {@link LookChoice.outfit}.
   *
   * @defaultValue `null`
   */
  readonly outfit?: string | null;
  /**
   * The expression whose portrait is shown instead of the figure, by id; without a portrait for it, the figure shows.
   *
   * @defaultValue none
   */
  readonly expression?: string | null;
  /**
   * The animation it plays; it stands still for people who want less motion.
   *
   * @defaultValue `null`, standing still
   */
  readonly animation?: string | null;
  /**
   * The way it faces.
   *
   * @defaultValue `"SOUTH"`
   */
  readonly facing?: Facing;
  /**
   * The edge of its square box in CSS pixels.
   *
   * @defaultValue `64`
   */
  readonly size?: number;
}

/** The properties of `core.npc/character-field@1`, a form field that picks a character. */
export interface CharacterFieldProps {
  /** The chosen character document's id, or `null` for none. */
  readonly value: string | null;
  /**
   * Hears another choice.
   *
   * @param value - the character document's id, or `null` when the person cleared the field
   */
  readonly onChange: (value: string | null) => void;
  /** The field's label, already translated. */
  readonly label: string;
  /**
   * Whether the field can be changed.
   *
   * @defaultValue `false`
   */
  readonly disabled?: boolean;
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** A character's figure or portrait. */
    "core.npc/figure@1": ProvidedComponent<CharacterFigureProps>;
    /** The field that picks a character. */
    "core.npc/character-field@1": ProvidedComponent<CharacterFieldProps>;
  }

  interface ServiceTypes {
    /** The characters of the project and their figures, version 1.0. */
    "core.npc/characters@1": CharactersService;
  }
}
