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
 * Who is in a story: the characters with an arc, the ones the first answers name, and the ones who appear in a moment.
 *
 * @packageDocumentation
 */

import type { ArcJson, PointJson, StoryJson, StoryRoleKey } from "../api.ts";
import { ARC_QUESTIONS } from "../model/arcs.ts";
import { answerOf } from "../model/story.ts";

/** A document with what its content says. */
export interface Held<T> {
  /** The document id. */
  readonly id: string;
  /** The name people see. */
  readonly name: string;
  /** What it says. */
  readonly content: T;
}

/** A character as the cast shows them. */
export interface CastMember {
  /** The document id of the character; `null` for an arc that belongs to nobody yet. */
  readonly character: string | null;
  /** The name: the character's, or the arc's if the character is not there to ask. */
  readonly name: string | null;
  /** Whether the character was found. */
  readonly found: boolean;
  /** Their arc, or `null` if none was found. */
  readonly arc: Held<ArcJson> | null;
  /** What they are to the story: what the arc says, else what the first answers make of them, else `null`. */
  readonly role: StoryRoleKey | null;
  /** How many questions of the arc have an answer. */
  readonly answered: number;
  /** In how many moments they appear. */
  readonly moments: number;
}

/** What the cast is read from. */
export interface CastSources {
  /** The names of the project's characters by document id. */
  readonly characters: ReadonlyMap<string, string>;
  /** The arcs. */
  readonly arcs: readonly Held<ArcJson>[];
  /** The moments. */
  readonly points: readonly { readonly content: PointJson }[];
  /** The story. */
  readonly story: StoryJson;
}

/** The first questions that ask for somebody, each with what the one named there is to the story. */
const ASKED: readonly { readonly question: string; readonly role: StoryRoleKey }[] = [
  { question: "lead", role: "lead" },
  { question: "opposition", role: "opposition" },
];

/** The roles in the order the cast shows them. */
export const ROLES = ["lead", "opposition", "ally", "other"] as const;

/** Scripts whose words are written without spaces between them. */
const UNSPACED = /[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}]/u;

/**
 * Tells whether a text names somebody. "Ana" is not in "Banana", but 灯 is in 灯台.
 *
 * @param text - the text
 * @param name - the name
 * @returns whether the name is in it as a word of its own
 */
export function names(text: string, name: string): boolean {
  const word = name.trim().toLocaleLowerCase();
  if (word === "") return false;
  const inside = text.toLocaleLowerCase();
  if (UNSPACED.test(word)) return inside.includes(word);
  for (let at = inside.indexOf(word); at !== -1; at = inside.indexOf(word, at + 1)) {
    const before = /[\p{L}\p{N}]$/u.test(inside.slice(0, at));
    const after = /^[\p{L}\p{N}]/u.test(inside.slice(at + word.length));
    if (!before && !after) return true;
  }
  return false;
}

/**
 * Finds what the first answers make of a character.
 *
 * @param story - the story
 * @param name - the character's name
 * @returns the role, or `null` if no answer names them
 */
export function roleAnswered(story: StoryJson, name: string): StoryRoleKey | null {
  return ASKED.find(({ question }) => names(answerOf(story, question), name))?.role ?? null;
}

/**
 * Counts the answers of an arc.
 *
 * @param arc - the arc
 * @returns how many questions have one
 */
export function answersOf(arc: ArcJson): number {
  return ARC_QUESTIONS.filter((question) => arc[question].trim() !== "").length;
}

/**
 * Puts together who is in the story: everybody with an arc, everybody the first answers name, and everybody in a
 * moment. The lead comes first, then who stands in the way, the allies, the others, and who has no role yet.
 *
 * @param sources - what the cast is read from
 * @returns the members, each character once
 */
export function castOf({ characters, arcs, points, story }: CastSources): readonly CastMember[] {
  const moments = new Map<string, number>();
  for (const { content } of points) {
    for (const id of new Set(content.people.map((person) => person.character.character.document))) moments.set(id, (moments.get(id) ?? 0) + 1);
  }
  const owned = new Map<string, Held<ArcJson>>();
  const nobodys: CastMember[] = [];
  for (const arc of arcs) {
    const character = arc.content.character?.character.document;
    if (character === undefined) nobodys.push({ character: null, name: arc.name, found: false, arc, role: arc.content.role, answered: answersOf(arc.content), moments: 0 });
    else owned.set(character, arc);
  }
  const named = [...characters].filter(([, name]) => roleAnswered(story, name) !== null).map(([id]) => id);
  const members = [...new Set([...owned.keys(), ...named, ...moments.keys()])].map((id): CastMember => {
    const arc = owned.get(id) ?? null;
    const name = characters.get(id) ?? null;
    return {
      character: id,
      name: name ?? arc?.name ?? null,
      found: name !== null,
      arc,
      role: arc?.content.role ?? (name === null ? null : roleAnswered(story, name)),
      answered: arc === null ? 0 : answersOf(arc.content),
      moments: moments.get(id) ?? 0,
    };
  });
  /**
   * Ranks a role.
   *
   * @param role - the role
   * @returns its place; one of a newer version stands with the others
   */
  const place = (role: StoryRoleKey | null): number => {
    if (role === null) return ROLES.length;
    const at = ROLES.findIndex((known) => known === role);
    return at === -1 ? ROLES.length - 1 : at;
  };
  return [...members, ...nobodys].sort((one, other) => place(one.role) - place(other.role) || (one.name ?? "\uffff").localeCompare(other.name ?? "\uffff") || (one.character ?? "").localeCompare(other.character ?? ""));
}
