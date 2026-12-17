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
 * Relations between characters, read from both sides and stored once.
 *
 * @remarks
 * A relation is stored on the character that states it: Mira stores "Tom is my parent". Tom reads the same relation
 * from his side with the kind's inverse, "Mira is my child", and changing it from his side changes Mira's stored
 * relation; nothing is ever written twice. A kind the cast no longer offers is its own inverse, is kept as it is and
 * shown by its key. The server reads ties by the same rules.
 *
 * ```ts
 * const shown = ties("tom", holders, cast.relationTypes ?? []);
 * const write = editTie(shown[0], { kind: "child", note: "Adopted" }, types);   // a change of Mira's document
 * ```
 *
 * @packageDocumentation
 */

import { resolve } from "../../inherit/model/inheritance.ts";
import type { Archetypes, CharacterJson, JsonValue, Resolution } from "../../inherit/model/inheritance.ts";

/** A relation kind of the cast. */
export interface RelationTypeJson {
  /** The key relations name it by. */
  readonly key: string;
  /** What people call it. */
  readonly name: string;
  /** The key of the kind read from the other side; the kind itself when it reads the same both ways. */
  readonly inverse: string;
}

/** A relation as stored on the character that states it. */
export interface RelationJson {
  /** The relation's stable id. */
  readonly id: string;
  /** The other character. */
  readonly other: { readonly character: { readonly document: string } };
  /** What the other character is to the one that stores it. */
  readonly kind: string;
  /** What people read about the tie; may be empty. */
  readonly note: string;
}

/** A character's relations as the ties are read from: its effective relations and whether it holds them itself. */
export interface Holder {
  /** The character's id. */
  readonly id: string;
  /** Its effective relations. */
  readonly relations: readonly RelationJson[];
  /** The archetype it inherits them from, or `undefined` when they are its own. */
  readonly inheritedFrom: string | undefined;
}

/** A tie as one character sees it. */
export interface Tie {
  /** The other character. */
  readonly other: string;
  /** What the other character is to this one, from this one's side. */
  readonly kind: string;
  /** The stored relation's id. */
  readonly relation: string;
  /** The character storing the relation: this one when `stated`, else `other`. */
  readonly holder: string;
  /** Whether this character stores the relation itself. */
  readonly stated: boolean;
  /** The note. */
  readonly note: string;
  /** The archetype the holder inherits the relation from, or `undefined` when the holder stores it itself. */
  readonly inheritedFrom: string | undefined;
}

/**
 * Reads a kind from the other side.
 *
 * @param kind - the kind's key
 * @param types - the cast's relation kinds
 * @returns the inverse's key; the kind itself when the cast does not know it
 */
export function inverseKind(kind: string, types: readonly RelationTypeJson[]): string {
  return types.find((type) => type.key === kind)?.inverse ?? kind;
}

/**
 * Reads a character's ties: the relations it states, then the ones others state about it that it does not state
 * back the same way.
 *
 * @param character - the character
 * @param holders - every character's effective relations
 * @param types - the cast's relation kinds
 * @returns the ties
 */
export function ties(character: string, holders: readonly Holder[], types: readonly RelationTypeJson[]): readonly Tie[] {
  const self = holders.find((holder) => holder.id === character);
  const own = self?.relations ?? [];
  const found: Tie[] = own.map((relation) => ({
    other: relation.other.character.document,
    kind: relation.kind,
    relation: relation.id,
    holder: character,
    stated: true,
    note: relation.note,
    inheritedFrom: self?.inheritedFrom,
  }));
  for (const holder of holders) {
    if (holder.id === character) continue;
    for (const relation of holder.relations) {
      if (relation.other.character.document !== character) continue;
      const kind = inverseKind(relation.kind, types);
      if (own.some((mine) => mine.other.character.document === holder.id && mine.kind === kind)) continue;
      found.push({ other: holder.id, kind, relation: relation.id, holder: holder.id, stated: false, note: relation.note, inheritedFrom: holder.inheritedFrom });
    }
  }
  return found;
}

/**
 * Finds the tie a new relation would repeat: the same other character and kind, from either side.
 *
 * @param shown - the character's ties
 * @param other - the other character
 * @param kind - what the other is to this one
 * @returns the tie, or `undefined` when the relation is new
 */
export function existingTie(shown: readonly Tie[], other: string, kind: string): Tie | undefined {
  return shown.find((tie) => tie.other === other && tie.kind === kind);
}

/** A change of one document. */
export interface Write {
  /** The document to change. */
  readonly holder: string;
  /** Makes its next content from the stored one; answers the same content when there is nothing to change. */
  readonly apply: (content: CharacterJson) => CharacterJson;
}

/**
 * Reads the own relations of a document.
 *
 * @param content - the document
 * @returns its own relations, or `undefined` when it holds none of its own
 */
export function ownRelations(content: CharacterJson): readonly RelationJson[] | undefined {
  const own = content.values?.relations;
  return Array.isArray(own) ? (own as unknown as readonly RelationJson[]) : undefined;
}

/**
 * Replaces the own relations of a document.
 *
 * @param content - the document
 * @param relations - the relations
 * @returns the content with them
 */
function withRelations(content: CharacterJson, relations: readonly RelationJson[]): CharacterJson {
  return { ...content, values: { ...(content.values ?? {}), relations: relations as unknown as JsonValue } };
}

/**
 * Adds a relation the character states; it goes to the character's own list. A list inherited from an archetype has
 * to be customized first, so the archetype's relations are never cut off silently.
 *
 * @param character - the character stating it
 * @param relation - the relation
 * @param archetypes - the project's archetypes, to tell at the moment of the write whether the list is inherited
 * @returns the write; it changes nothing while the character's relations come from an archetype
 */
export function addRelation(character: string, relation: RelationJson, archetypes: Archetypes): Write {
  return {
    holder: character,
    apply: (content) => {
      const stated = ownRelations(content);
      const from = stated === undefined ? resolve(character, content, archetypes).valueFrom.relations : undefined;
      // Inherited whole: adding would hide the archetype's relations, so the list is customized first.
      if (from !== undefined && from !== character) return content;
      const own = stated ?? [];
      // Stated already (another tab, a stale view): nothing is added twice.
      if (own.some((mine) => mine.id === relation.id || (mine.other.character.document === relation.other.character.document && mine.kind === relation.kind))) {
        return content;
      }
      return withRelations(content, [...own, relation]);
    },
  };
}

/** A change of a tie, as the viewer makes it. */
export interface TieChange {
  /** What the other character is to the viewer, if the kind changes. */
  readonly kind?: string;
  /** The new note, if the note changes. */
  readonly note?: string;
}

/**
 * Changes a tie's kind or note, on the document that stores it. A tie the holder only inherits cannot be changed
 * here; it is changed at the archetype or after customizing.
 *
 * @param tie - the tie, as the viewer sees it
 * @param change - the new kind from the viewer's side, the new note, or both
 * @param types - the cast's relation kinds
 * @returns the write, or `null` when the holder inherits the relation
 */
export function editTie(tie: Tie, change: TieChange, types: readonly RelationTypeJson[]): Write | null {
  if (tie.inheritedFrom !== undefined) return null;
  const stored = change.kind === undefined ? undefined : tie.stated ? change.kind : inverseKind(change.kind, types);
  return {
    holder: tie.holder,
    apply: (content) => {
      const own = ownRelations(content);
      const index = own?.findIndex((relation) => relation.id === tie.relation) ?? -1;
      // Removed meanwhile: an edit never brings a relation back.
      const current = own?.[index];
      if (own === undefined || current === undefined) return content;
      const next: RelationJson = { ...current, kind: stored ?? current.kind, note: change.note ?? current.note };
      if (next.kind === current.kind && next.note === current.note) return content;
      // Only a new kind can make a second relation of one kind with the same character; a note never does.
      if (change.kind !== undefined && own.some((relation, at) => at !== index && relation.other.character.document === next.other.character.document && relation.kind === next.kind)) {
        return content;
      }
      return withRelations(content, own.map((relation, at) => (at === index ? next : relation)));
    },
  };
}

/**
 * Removes a tie from the document that stores it; the person confirms first.
 *
 * @param tie - the tie
 * @returns the write, or `null` when the holder inherits the relation
 */
export function removeTie(tie: Tie): Write | null {
  if (tie.inheritedFrom !== undefined) return null;
  return {
    holder: tie.holder,
    apply: (content) => {
      const own = ownRelations(content);
      if (own === undefined || !own.some((relation) => relation.id === tie.relation)) return content;
      return withRelations(content, own.filter((relation) => relation.id !== tie.relation));
    },
  };
}

/**
 * Reads the relations a character states, as its resolution gives them: its own list, or the one it inherits whole.
 *
 * @param id - the character's document id
 * @param resolution - how the character resolves over its archetypes
 * @returns the holder
 */
export function holderOf(id: string, resolution: Resolution): Holder {
  const from = resolution.valueFrom.relations;
  const relations = Array.isArray(resolution.values.relations) ? (resolution.values.relations as unknown as readonly RelationJson[]) : [];
  return { id, relations, inheritedFrom: from === undefined || from === id ? undefined : from };
}
