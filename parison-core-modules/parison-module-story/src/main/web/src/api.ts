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
 * The extension API of the Story module in the browser, published as the types-only package `@parison-api/core.story`:
 * the content of the story, its points and its arcs as they are stored, and the references other modules store to a
 * point or an arc.
 *
 * @remarks
 * Every type describes what this version knows. A document may hold further fields a newer version wrote, so code that
 * changes one copies it and never builds it anew. The sets of states, roles and meanings are open: an unknown key is
 * carried along, never replaced.
 *
 * ```ts
 * import type { PointRef } from "@parison-api/core.story";
 *
 * const serves: PointRef = { point: { document: pointId } };
 * ```
 *
 * @packageDocumentation
 */

import type { CharacterRef } from "@parison-api/core.npc";
import type { FlagRef } from "@parison-api/core.world";

/** A reference to a document, as every module stores it. */
export interface StoryDocumentRef {
  /** The document's id. */
  readonly document: string;
}

/** A reference to a story point, such as the one a scene brings into the game. */
export interface PointRef {
  /** The point document. */
  readonly point: StoryDocumentRef;
}

/** A reference to the arc of a character. */
export interface ArcRef {
  /** The arc document. */
  readonly arc: StoryDocumentRef;
}

/** A key of an open set: one of the keys this version knows, or one a newer version wrote. */
export type OpenKey<K extends string> = K | (string & {});

/** How the author wants the game to end; empty while undecided. */
export type EndingKey = OpenKey<"" | "well" | "badly" | "open">;

/**
 * What was decided about a slot beside its answer.
 *
 * @remarks
 * A slot with an answer is filled, whatever is stored here: two people, one answering and one putting off, change
 * different fields that way, and neither is asked to choose.
 */
export type SlotStateKey = OpenKey<"open" | "ask-later" | "filled">;

/** How settled a point is. */
export type AgreementKey = OpenKey<"idea" | "drafted" | "agreed">;

/** What a point does with a flag. */
export type FlagMeaningKey = OpenKey<"sets" | "needs">;

/** What a character is to the story. */
export type StoryRoleKey = OpenKey<"lead" | "opposition" | "ally" | "other">;

/** A thread that runs through the story. */
export interface ThreadJson {
  /** The stable id. */
  readonly id: string;
  /** The name people read; may be empty while it is typed. */
  readonly name: string;
  /** The key of a color of the module's palette, never a color value; empty for none. */
  readonly color: string;
  /** The question the thread keeps open, in the author's words; may be empty. */
  readonly question: string;
}

/** A slot of the story's shape with the author's answer. */
export interface SlotJson {
  /** The stable id. */
  readonly id: string;
  /** The key of the slot in the catalog of shapes. Two slots may name the same one; both answers count. */
  readonly shapeSlot: string;
  /** The author's answer; may be empty. */
  readonly answer: string;
  /** What was decided beside the answer. */
  readonly state: SlotStateKey;
}

/** The head of the story, one per project. */
export interface StoryJson {
  /** The story in a sentence or two; may be empty. */
  readonly logline: string;
  /** Where and when it takes place; may be empty. */
  readonly setting: string;
  /** The ending the author aims for; empty while undecided. */
  readonly ending: EndingKey;
  /** The key of the chosen shape; empty while none is chosen. */
  readonly shape: string;
  /** The threads, in the order they are shown. */
  readonly threads: readonly ThreadJson[];
  /** The slots of the chosen shape and of earlier ones. */
  readonly slots: readonly SlotJson[];
  /** The answers to the first questions that have no field of their own, by the key of the question. */
  readonly answers: Readonly<Record<string, string>>;
}

/** A thread a point belongs to. */
export interface PointThreadJson {
  /** The id of the thread in the story. */
  readonly id: string;
}

/** A character who takes part in a point. */
export interface PointPersonJson {
  /** The stable id. */
  readonly id: string;
  /** The character. */
  readonly character: CharacterRef;
}

/** A flag a point sets or needs. */
export interface PointFlagJson {
  /** The stable id. */
  readonly id: string;
  /** The flag. */
  readonly flag: FlagRef;
  /** What the point does with it. */
  readonly meaning: FlagMeaningKey;
}

/** A note on a point. */
export interface NoteJson {
  /** The stable id. */
  readonly id: string;
  /** The text. */
  readonly text: string;
}

/** A document that brings a point into the game. */
export interface PointTargetJson {
  /** The stable id. */
  readonly id: string;
  /** The document. */
  readonly target: StoryDocumentRef;
}

/** A story point: one thing that happens. */
export interface PointJson {
  /** The title people read; may be empty. */
  readonly title: string;
  /** What happens, in the author's words; may be empty. */
  readonly summary: string;
  /** The id of the slot it stands in; empty for a loose point. The slot may be gone. */
  readonly slotId: string;
  /** Its place among the points: digits and ASCII letters, compared by code, not ending in `0`. */
  readonly rank: string;
  /** The threads it belongs to. */
  readonly threads: readonly PointThreadJson[];
  /** The characters who take part. */
  readonly people: readonly PointPersonJson[];
  /** The flags it sets or needs. */
  readonly flags: readonly PointFlagJson[];
  /** How settled it is. */
  readonly state: AgreementKey;
  /** The notes, in the order they are shown. */
  readonly notes: readonly NoteJson[];
  /** The documents that bring it into the game. */
  readonly serves: readonly PointTargetJson[];
}

/** The arc of one character in the story. */
export interface ArcJson {
  /** The character; absent until one is chosen. */
  readonly character?: CharacterRef;
  /** What the character is to the story. */
  readonly role: StoryRoleKey;
  /** What the character wants; may be empty. */
  readonly want: string;
  /** What the character lacks; may be empty. */
  readonly lack: string;
  /** What stands in the character's own way; may be empty. */
  readonly flaw: string;
  /** Who matters to the character; may be empty. */
  readonly matters: string;
  /** How the character speaks; may be empty. */
  readonly voice: string;
  /** What changes in the character; may be empty. */
  readonly change: string;
}
