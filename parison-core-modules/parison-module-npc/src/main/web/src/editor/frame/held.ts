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
 * Reads why a character or archetype was not moved to the trash: others are built on it.
 *
 * @packageDocumentation
 */

/** Who uses a character or archetype, as far as the person may know, by what its deletion does to them. */
export interface Holders {
  /** The names of the ones that keep everything they have. */
  readonly keeps: readonly string[];
  /** The names of the ones that still point at it afterwards, such as a map it stands on. */
  readonly loses: readonly string[];
  /** The names of the ones the person may not change, so they cannot decide for them. */
  readonly locked: readonly string[];
  /** Whether there are ones the person does not see. */
  readonly others: boolean;
}

/** One sentence that explains the refusal: the key of its text, and the names it lists. */
export interface HeldSentence {
  /** The key below `editor` in the texts. */
  readonly key: "trashHeld" | "trashHidden" | "trashLocked" | "trashTree" | "trashKeeps" | "trashLoses";
  /** The names the sentence lists; empty for a sentence without names. */
  readonly names: readonly string[];
}

/** The part of a refusal this module reads. */
interface Refusal {
  /** The problem type. */
  readonly type?: unknown;
  /** The problem document. */
  readonly body?: { readonly documents?: readonly { readonly holders: readonly { readonly document: { readonly name: string }; readonly outcome?: string }[]; readonly others: boolean }[] };
}

/**
 * Reads who uses what a refused move to the trash was for.
 *
 * @param failure - what the move failed with
 * @returns who uses it, or `null` for any other failure
 */
export function holdersOf(failure: unknown): Holders | null {
  const refusal = failure as Refusal | null | undefined;
  const documents = refusal?.type === "urn:parison:problem:document-in-use" ? refusal.body?.documents : undefined;
  if (documents === undefined || documents.length === 0) {
    return null;
  }
  const holders = documents.flatMap((held) => held.holders);
  const named = (outcome: string): readonly string[] => [
    ...new Set(holders.filter((holder) => holder.outcome === outcome).map((holder) => holder.document.name)),
  ];
  return { keeps: named("KEEPS"), loses: named("LOSES"), locked: named("LOCKED"), others: documents.some((held) => held.others) };
}

/**
 * Chooses the sentences that say who uses it and what the person can do now. The way through the project tree is named
 * only when it is open to them: somebody they cannot see or may not change closes it.
 *
 * @param holders - who uses it
 * @returns the sentences, in the order they are read
 */
export function heldSentences(holders: Holders): readonly HeldSentence[] {
  const all = [...new Set([...holders.locked, ...holders.keeps, ...holders.loses])];
  const listed = (key: HeldSentence["key"], names: readonly string[]): readonly HeldSentence[] => (names.length === 0 ? [] : [{ key, names }]);
  const held = listed("trashHeld", all);
  if (holders.others) {
    return [...held, { key: "trashHidden", names: [] }];
  }
  if (holders.locked.length > 0) {
    return [...held, ...listed("trashLocked", holders.locked)];
  }
  return [...held, { key: "trashTree", names: [] }, ...listed("trashKeeps", holders.keeps), ...listed("trashLoses", holders.loses)];
}
