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
 * The team's own fields on a character: a change from the field form applied to the stored values, field by field.
 *
 * @remarks
 * A team field is inherited per field. A change inside an inherited group value first makes the group the
 * character's own, as a copy of what it inherits, so the members the person did not touch stay. Removing a field's
 * own value where an archetype holds one brings the archetype's value back: a reset the person confirms. Removing it
 * where nothing is inherited is a plain clear and needs no confirmation.
 *
 * @packageDocumentation
 */

import { applyFieldChange } from "@parison/module-sdk";
import type { FieldChange } from "@parison/module-sdk";

import { resolve } from "../../inherit/model/inheritance.ts";
import type { Archetypes, CharacterJson, JsonValue } from "../../inherit/model/inheritance.ts";
import type { Place } from "../../inherit/ui/model/guard.ts";

/** A change ready for the safety net: the next content and the places it removes on purpose. */
export interface FieldEdit {
  /** The next content. */
  readonly content: CharacterJson;
  /** The places removed without a question, such as a cleared field nothing is inherited for. */
  readonly removes: ReadonlySet<Place>;
}

/**
 * Reads the team field values a document's archetypes give it: what each field would hold if the document held
 * nothing itself, so an own value can show what a reset brings back.
 *
 * @param id - the document's id
 * @param content - the document's content
 * @param archetypes - the project's archetypes
 * @returns the inherited values by field id, with the nearest archetype holding each
 */
export function inheritedFields(id: string, content: CharacterJson, archetypes: Archetypes): { readonly values: Readonly<Record<string, JsonValue>>; readonly from: Readonly<Record<string, string>> } {
  const beneath = resolve(id, { ...content, fields: {} }, archetypes);
  return { values: beneath.fields, from: beneath.fieldFrom };
}

/**
 * Applies a change of the field form to a document's own team fields.
 *
 * @param content - the stored content
 * @param inherited - what the document inherits, by field id, as {@link inheritedFields} reads it
 * @param change - the form's change; its path starts with the field id
 * @returns the edit; the content unchanged when the change does not fit the stored value, such as a member of a
 *   group whose stored value is no group (the form asks the person to decide about such a value first)
 */
export function applyTeamField(content: CharacterJson, inherited: Readonly<Record<string, JsonValue>>, change: FieldChange): FieldEdit {
  const field = String(change.path[0]);
  const own: Readonly<Record<string, JsonValue>> = content.fields ?? {};
  let base: Readonly<Record<string, unknown>> = own;
  if (change.path.length > 1 && !Object.hasOwn(own, field) && Object.hasOwn(inherited, field)) {
    base = { ...own, [field]: structuredClone(inherited[field]) };
  }
  let next: Record<string, JsonValue>;
  try {
    next = applyFieldChange(base, change) as Record<string, JsonValue>;
  } catch {
    return { content, removes: new Set() };
  }
  const removes = new Set<Place>();
  if (change.remove === true && change.path.length === 1 && !Object.hasOwn(inherited, field)) {
    removes.add(`fields/${field}`);
  }
  return { content: { ...content, fields: next }, removes };
}
