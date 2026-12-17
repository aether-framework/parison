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
 * The aspects modules add to characters, as the editor lists them: whose they are, whether they are the character's
 * own or inherited, and what the person may do with each.
 *
 * @remarks
 * Modules describe their aspects on the server (`core.npc/aspects@1`): a type, a title, an optional field schema, the
 * data a new aspect starts with, and whether characters inherit it from archetypes. An aspect whose module is switched
 * off or not installed has no description; it is listed as kept, offers no action, and no edit here ever changes or
 * drops it. The actions a row offers are the only edits the editor makes.
 *
 * @packageDocumentation
 */

import { applyFieldChange } from "@parison/module-sdk";
import type { FieldChange } from "@parison/module-sdk";

import { resetAspect, resolve } from "../../inherit/model/inheritance.ts";
import type { Archetypes, CharacterJson, JsonValue, Resolution, StoredAspect } from "../../inherit/model/inheritance.ts";

/** What a module tells the browser about an aspect it adds. */
export interface AspectDescription {
  /** The payload type id, such as `acme.quests:giver`. */
  readonly type: string;
  /** The title by language tag; `en` is always there. */
  readonly title: Readonly<Record<string, string>>;
  /** Whether characters inherit it from their archetypes. */
  readonly inheritable: boolean;
  /** The field schema of its data, in the stored form of a field schema, if the module gives one. */
  readonly schema?: unknown;
  /** The data a new aspect starts with. */
  readonly start: JsonValue;
  /** The data version new aspects are stored with; 1 when the module does not say. */
  readonly version?: number;
}

/** What a person may do with an aspect. */
export type AspectAction = "edit" | "customize" | "reset" | "remove";

/** An aspect as the editor lists it. */
export interface AspectRow {
  /** The payload type id. */
  readonly type: string;
  /** The stored aspect in effect. */
  readonly aspect: StoredAspect;
  /** Its module's description, or `null` while the module is switched off or absent. */
  readonly description: AspectDescription | null;
  /** Whether the document holds it itself. */
  readonly own: boolean;
  /** The archetype it comes from when it is inherited, else `undefined`. */
  readonly from: string | undefined;
  /** Whether an own aspect hides one the archetypes hold, which a reset would bring back. */
  readonly overrides: boolean;
  /** What the person may do with it; nothing while its module is off. */
  readonly actions: readonly AspectAction[];
}

/**
 * Lists a document's aspects: its own ones in their order, then the inherited ones; an inherited aspect whose module
 * says it is not inherited is left out.
 *
 * @param id - the document's id
 * @param content - the document's content
 * @param resolution - its resolution
 * @param archetypes - the project's archetypes
 * @param described - the descriptions of the modules enabled in the project
 * @returns the rows
 */
export function aspectRows(id: string, content: CharacterJson, resolution: Resolution, archetypes: Archetypes, described: readonly AspectDescription[]): readonly AspectRow[] {
  const byType = new Map(described.map((description) => [description.type, description]));
  const own = new Set((content.aspects ?? []).map((aspect) => aspect.$payload));
  // What the archetypes alone give, so an own aspect knows whether a reset would bring one back.
  const beneath = new Set(resolve(id, { ...content, aspects: [] }, archetypes).aspects.map((aspect) => aspect.$payload));
  const rows: AspectRow[] = [];
  for (const aspect of content.aspects ?? []) {
    const description = byType.get(aspect.$payload) ?? null;
    const overrides = beneath.has(aspect.$payload) && description?.inheritable !== false;
    rows.push({
      type: aspect.$payload,
      aspect,
      description,
      own: true,
      from: undefined,
      overrides,
      actions: description === null ? [] : overrides ? ["edit", "reset"] : ["edit", "remove"],
    });
  }
  for (const aspect of resolution.aspects) {
    if (own.has(aspect.$payload)) continue;
    const description = byType.get(aspect.$payload) ?? null;
    if (description !== null && !description.inheritable) continue;
    rows.push({
      type: aspect.$payload,
      aspect,
      description,
      own: false,
      from: resolution.aspectFrom[aspect.$payload] ?? id,
      overrides: false,
      actions: description === null ? [] : ["customize"],
    });
  }
  return rows;
}

/**
 * Lists the aspects that can be added: the described ones the document has in effect neither itself nor by
 * inheritance.
 *
 * @param rows - the document's rows
 * @param described - the descriptions
 * @returns the descriptions to offer, by title
 */
export function addableAspects(rows: readonly AspectRow[], described: readonly AspectDescription[]): readonly AspectDescription[] {
  const present = new Set(rows.map((row) => row.type));
  return described.filter((description) => !present.has(description.type));
}

/**
 * Adds an aspect with its module's start data.
 *
 * @param content - the document
 * @param description - the aspect's description
 * @returns the next content; the same content when the document holds the type already
 */
export function addAspect(content: CharacterJson, description: AspectDescription): CharacterJson {
  const own = content.aspects ?? [];
  if (own.some((aspect) => aspect.$payload === description.type)) return content;
  return { ...content, aspects: [...own, { $payload: description.type, version: description.version ?? 1, data: structuredClone(description.start) }] };
}

/**
 * Puts an own aspect back that someone else removed.
 *
 * @param content - the document
 * @param aspect - the aspect as it was
 * @returns the next content; the same content when the document holds the type again
 */
export function restoreAspect(content: CharacterJson, aspect: StoredAspect): CharacterJson {
  const own = content.aspects ?? [];
  return own.some((each) => each.$payload === aspect.$payload) ? content : { ...content, aspects: [...own, aspect] };
}

/**
 * Makes an inherited aspect the document's own, as a copy.
 *
 * @param content - the document
 * @param resolution - its resolution
 * @param type - the payload type
 * @returns the next content; the same content when there is nothing to copy or the document holds the type already
 */
export function customizeAspect(content: CharacterJson, resolution: Resolution, type: string): CharacterJson {
  const own = content.aspects ?? [];
  if (own.some((aspect) => aspect.$payload === type)) return content;
  const effective = resolution.aspects.find((aspect) => aspect.$payload === type);
  if (effective === undefined) return content;
  return { ...content, aspects: [...own, structuredClone(effective)] };
}

/**
 * The data version a module writes its aspect in: the one its description declares, 1 when it declares none.
 *
 * @param description - the module's description of the aspect
 * @returns the version
 */
export function versionOf(description: Pick<AspectDescription, "version">): number {
  return description.version ?? 1;
}

/**
 * Says whether stored aspect data is in the version its module writes now, so the module's section or the field form
 * reads it as what it is. Data in an older version waits for the server to bring it forward; data in a newer one comes
 * from a newer release of the module. Either is shown as kept, never edited.
 *
 * @param aspect - the stored aspect
 * @param description - its module's description
 * @returns whether the module speaks it
 */
export function speaksStored(aspect: StoredAspect, description: Pick<AspectDescription, "version">): boolean {
  return aspect.version === versionOf(description);
}

/**
 * Applies a change of the aspect's field form to its own data. The form describes the data in the module's version,
 * so the change applies only while the stored data is in that version.
 *
 * @param content - the document
 * @param type - the payload type
 * @param current - the data version the module writes now
 * @param change - the change, its path inside the data
 * @returns the next content; the same content when the document holds no own aspect of the type, or holds it in
 *          another version
 */
export function changeAspectField(content: CharacterJson, type: string, current: number, change: FieldChange): CharacterJson {
  return replaceAspectData(content, type, current, (data) => applyFieldChange(isObject(data) ? data : {}, change) as unknown as JsonValue);
}

/**
 * Changes an own aspect's data from its stored form, as a module's own section does. The update reads the data in the
 * module's version, so it runs only while the stored data is in that version; the result is stored under it.
 *
 * @param content - the document
 * @param type - the payload type
 * @param current - the data version the module writes now
 * @param update - makes the next data from the stored data
 * @returns the next content; the same content when the document holds no own aspect of the type, holds it in another
 *          version, or the update gives back the same data
 */
export function replaceAspectData(content: CharacterJson, type: string, current: number, update: (data: JsonValue) => JsonValue): CharacterJson {
  const own = content.aspects ?? [];
  const index = own.findIndex((aspect) => aspect.$payload === type);
  const found = own[index];
  if (found === undefined || found.version !== current) return content;
  const next = update(found.data);
  if (next === found.data) return content;
  return { ...content, aspects: own.map((aspect, at) => (at === index ? { ...aspect, data: next } : aspect)) };
}

/**
 * Replaces an own aspect's data whole, as a module's own section does, and stores it under the version the module
 * writes now. Data stored in an older version is replaced as well: the new data is the module's own shape, so stamping
 * its version keeps the server's fixes from reading it as the old shape. Data stored in a newer version is left as it
 * is, since the module does not know what that version holds.
 *
 * @param content - the document
 * @param type - the payload type
 * @param current - the data version the module writes now
 * @param data - the new data, in that version's shape
 * @returns the next content; the same content when the document holds no own aspect of the type, holds it in a newer
 *          version, or already holds exactly this
 */
export function setAspectData(content: CharacterJson, type: string, current: number, data: JsonValue): CharacterJson {
  const own = content.aspects ?? [];
  const index = own.findIndex((aspect) => aspect.$payload === type);
  const found = own[index];
  if (found === undefined || found.version > current) return content;
  if (found.version === current && found.data === data) return content;
  return { ...content, aspects: own.map((aspect, at) => (at === index ? { ...aspect, version: current, data } : aspect)) };
}

/**
 * The data of the aspects a character carries, by payload type, for the modules that are switched on and read the
 * stored version; an aspect of a switched-off module, or one stored in another version than its module speaks, is left
 * out, so a reader never meets a shape it does not know.
 *
 * @param aspects - the character's effective aspects
 * @param described - the aspects the switched-on modules describe
 * @returns the data by payload type
 */
export function spokenAspects(aspects: readonly StoredAspect[], described: readonly Pick<AspectDescription, "type" | "version">[]): Readonly<Record<string, JsonValue>> {
  const spoken: Record<string, JsonValue> = {};
  for (const aspect of aspects) {
    const description = described.find((entry) => entry.type === aspect.$payload);
    if (description !== undefined && speaksStored(aspect, description) && !Object.hasOwn(spoken, aspect.$payload)) spoken[aspect.$payload] = aspect.data;
  }
  return spoken;
}

/**
 * The path a check places a problem about an aspect at. The aspects are one value of the document and a path does not
 * enter them, so every aspect's problems lie at the aspects as a whole.
 *
 * @param type - the payload type
 * @returns the path, `/aspects`
 */
export function aspectPath(type: string): string {
  void type;
  return "/aspects";
}

/**
 * Picks the problems that lie at a character's aspects: on its document, at {@link aspectPath} or inside it.
 *
 * @typeParam P - the listed problem's type
 * @param problems - the problems listed for the project or the document
 * @param documentId - the character's id
 * @param type - the payload type whose section shows them
 * @returns the problems at the aspects, in their order
 */
export function aspectProblems<P extends { readonly documentId: string; readonly path: string; readonly part: string | null }>(problems: readonly P[], documentId: string, type: string): readonly P[] {
  const path = aspectPath(type);
  return problems.filter((problem) => problem.documentId === documentId && problem.part === null && (problem.path === path || problem.path.startsWith(`${path}/`)));
}

/**
 * Gives up an own aspect: removes it, or brings back the archetype's. The person confirms first.
 *
 * @param content - the document
 * @param type - the payload type
 * @returns the next content
 */
export function dropAspect(content: CharacterJson, type: string): CharacterJson {
  return resetAspect(content, type);
}

/**
 * Says whether a value is a plain object.
 *
 * @param value - the value
 * @returns whether it is one
 */
function isObject(value: unknown): value is { readonly [key: string]: JsonValue } {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Wraps an aspect edit so it does nothing once the aspect's module is switched off, even when the person started it
 * while the module was still on.
 *
 * @param isOn - answers whether a type's module is on at the moment the edit is applied
 * @param type - the payload type
 * @param update - the edit
 * @returns the guarded edit
 */
export function whileOn(isOn: (type: string) => boolean, type: string, update: (content: CharacterJson) => CharacterJson): (content: CharacterJson) => CharacterJson {
  return (content) => (isOn(type) ? update(content) : content);
}

/**
 * Reads a module's description of its aspect, as the extension point carries it; anything malformed is left out, so
 * the aspect shows as kept data rather than with a wrong form.
 *
 * @param data - the description as described
 * @returns the description, or `null` when it is not one
 */
export function readDescription(data: unknown): AspectDescription | null {
  if (!isObject(data)) return null;
  const { type, title, inheritable, schema, start, version } = data as Readonly<Record<string, unknown>>;
  if (typeof type !== "string" || type === "" || !isObject(title) || typeof inheritable !== "boolean" || start === undefined) return null;
  const titles = Object.fromEntries(Object.entries(title).filter((entry): entry is [string, string] => typeof entry[1] === "string"));
  return {
    type,
    title: titles,
    inheritable,
    ...(schema === undefined ? {} : { schema }),
    start: start as JsonValue,
    ...(typeof version === "number" && Number.isInteger(version) && version > 0 ? { version } : {}),
  };
}

/**
 * Picks an aspect's title in a language, falling back to English and then to any title it has.
 *
 * @param description - the description
 * @param language - the language
 * @returns the title, or `null` when it has none
 */
export function aspectTitle(description: AspectDescription, language: string): string | null {
  return description.title[language] ?? description.title.en ?? Object.values(description.title)[0] ?? null;
}
