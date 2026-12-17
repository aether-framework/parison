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
 * The extension API of the Characters module in the browser, published as the types-only package
 * `@parison-api/core.npc`: the shapes of the references to characters, archetypes, rigs and their elements as they
 * are stored in other modules' documents, of the payload of a map object that places a character, and of the service
 * and components that show a character in another module's views.
 *
 * @remarks
 * A reference to an element of a document holds the document and the element's stable id, never its key, so a
 * rename keeps every reference to it.
 *
 * ```ts
 * import type { CharacterRef, Placement } from "@parison-api/core.npc";
 *
 * const mayor: CharacterRef = { character: { document: characterId } };
 * const standing: Placement = { character: mayor, facing: "SOUTH" };
 * ```
 *
 * @packageDocumentation
 */

import type { Facing } from "./figure/types.ts";

/** A reference to a document, as every module stores it. */
export interface DocumentRefJson {
  /** The document's id. */
  readonly document: string;
}

/** A reference to a character. */
export interface CharacterRef {
  /** The character document. */
  readonly character: DocumentRefJson;
}

/** A reference to an archetype, which characters inherit their values from. */
export interface ArchetypeRef {
  /** The archetype document. */
  readonly archetype: DocumentRefJson;
}

/** A reference to a rig, the frames, bodies, slots and parts characters are dressed from. */
export interface RigRef {
  /** The rig document. */
  readonly rig: DocumentRefJson;
}

/** A reference to a part of a rig, such as a hair style. */
export interface PartRef {
  /** The rig document that declares the part. */
  readonly rig: DocumentRefJson;
  /** The part's stable id. */
  readonly part: string;
}

/** A reference to an activity of the cast, such as fishing. */
export interface ActivityRef {
  /** The cast document that declares the activity. */
  readonly cast: DocumentRefJson;
  /** The activity's stable id. */
  readonly activity: string;
}

/** A reference to an expression of the cast, such as happy. */
export interface ExpressionRef {
  /** The cast document that declares the expression. */
  readonly cast: DocumentRefJson;
  /** The expression's stable id. */
  readonly expression: string;
}

/** A reference to a plan of a character's or an archetype's schedule. */
export interface PlanRef {
  /** The character or archetype document that declares the plan. */
  readonly character: DocumentRefJson;
  /** The plan's stable id. */
  readonly plan: string;
}

/** The payload of a map object that places a character at a fixed spot, of the payload type `core.npc:placement`. */
export interface Placement {
  /** The character. */
  readonly character: CharacterRef;
  /** The direction it faces; absent for its default. */
  readonly facing?: Facing;
}

export type { AspectSectionContribution, AspectSectionProps } from "./editor/aspects/sectionTypes.ts";
export type { AssetRefJson, FrameRect, LayeredJson, LookJson, PartChoiceJson, PartJson, RigJson, RigRefJson, SheetJson } from "./appearance/compose/types.ts";
export type { PreviewFrame } from "./appearance/studio/model/previewTypes.ts";
export type { PreviewLayerContext, PreviewLayerContribution } from "./appearance/studio/slotTypes.ts";
export type {
  CharacterExpression,
  CharacterFieldProps,
  CharacterFigureProps,
  CharacterInfo,
  CharacterOutfit,
  CharactersService,
  Facing,
  Figure,
  FigureAnimation,
  FigureDrawing,
  FigureGap,
  FigurePose,
  FigureStyle,
  LookChoice,
} from "./figure/types.ts";
