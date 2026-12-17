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
 * The story catalog as the UI reads it: the first questions, the endings and the shapes, straight from the one resource
 * the server reads as well, so a wording is changed in one place.
 *
 * @packageDocumentation
 */

import type { UiLanguage } from "@parison/module-sdk";

import type { EndingKey } from "./api.ts";
import catalog from "../../resources/de/splatgames/parison/story/catalog/catalog.json" with { type: "json" };

/** A text in every language of the UI. */
export type CatalogText = Readonly<Record<UiLanguage, string>>;

/** How a first question is answered: with a text, with a character in words, or by choosing an ending. */
export type AnswerKind = "text" | "character" | "ending";

/** One of the first questions of a story. */
export interface StarterQuestion {
  /** The stable key, the one its answer is stored under. */
  readonly id: string;
  /** How it is answered. */
  readonly kind: AnswerKind;
  /** The question. */
  readonly question: CatalogText;
  /** What takes the weight off the answer. */
  readonly hint: CatalogText;
  /** An example from another kind of game. */
  readonly example: CatalogText;
}

/** An ending to choose, with the shape it suggests. */
export interface Ending {
  /** The stored key; empty for "I do not know yet". */
  readonly id: EndingKey;
  /** The key of the shape it suggests, never sets. */
  readonly shape: string;
  /** What people read. */
  readonly label: CatalogText;
}

/** A slot of a shape. */
export interface ShapeSlot {
  /** The stable key, unique among all shapes. */
  readonly id: string;
  /** The short name. */
  readonly label: CatalogText;
  /** The question its answer answers. */
  readonly question: CatalogText;
  /** An example. */
  readonly example: CatalogText;
}

/** A shape a story can take. */
export interface Shape {
  /** The stable key. */
  readonly id: string;
  /** Its name. */
  readonly name: CatalogText;
  /** What kind of game it suits. */
  readonly fits: CatalogText;
  /** An example of such a game. */
  readonly exampleGame: CatalogText;
  /** Its slots, in order. */
  readonly slots: readonly ShapeSlot[];
}

/** The first questions, in the order they are asked. */
export const QUESTIONS: readonly StarterQuestion[] = catalog.questions as readonly StarterQuestion[];

/** The endings, in the order they are offered. */
export const ENDINGS: readonly Ending[] = catalog.endings;

/** The shapes, in the order they are offered. */
export const SHAPES: readonly Shape[] = catalog.shapes;

/**
 * Reads a text of the catalog in a language.
 *
 * @param text - the text
 * @param language - the language of the UI
 * @returns the text, in English where the language has none
 */
export function textIn(text: CatalogText, language: UiLanguage): string {
  return text[language] ?? text["en"] ?? "";
}

/**
 * Finds a shape.
 *
 * @param id - its key, as a story stores it
 * @returns the shape, or `null` for none and for one this version does not know
 */
export function shapeOf(id: string): Shape | null {
  return SHAPES.find((shape) => shape.id === id) ?? null;
}

/**
 * Finds the shape an ending suggests, for a picker to mark; nothing is chosen by it.
 *
 * @param ending - the stored ending
 * @returns the shape; for an ending this version does not know, the one of "I do not know yet"
 */
export function suggestedShape(ending: EndingKey): Shape | null {
  const chosen = ENDINGS.find((entry) => entry.id === ending) ?? ENDINGS.find((entry) => entry.id === "");
  return chosen === undefined ? null : shapeOf(chosen.shape);
}
