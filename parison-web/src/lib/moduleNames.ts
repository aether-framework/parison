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
 * The names modules gave themselves, kept for modules that are no longer installed, and the names people read for the
 * documents the server created for a module.
 *
 * @remarks
 * A project keeps the documents of a module whose jar was removed. The server remembers the name every module gave
 * itself; the shell keeps that list here, filled by `getModules` before it answers, so every surface that names a
 * module can fall back to the module's own name instead of its id.
 *
 * @packageDocumentation
 */

import { pickLocalized, type DocumentSummary, type ModuleInfo, type ModuleName } from "../api/types.ts";

/** The remembered names by module id. */
const remembered = new Map<string, ModuleName>();

/**
 * Replaces the remembered names with the list the server sent.
 *
 * @remarks
 * Entries without a text id and a text name are passed over, so a malformed answer never breaks naming.
 *
 * @param names - the names, as `GET /api/v1/modules/names` answers
 */
export function rememberModuleNames(names: readonly ModuleName[]): void {
  remembered.clear();
  if (!Array.isArray(names)) {
    return;
  }
  for (const name of names) {
    if (typeof name?.id === "string" && typeof name.displayName === "string" && name.displayName !== "") {
      remembered.set(name.id, name);
    }
  }
}

/**
 * Returns the name a module gave itself, in an interface language, from the remembered names.
 *
 * @example
 * ```ts
 * rememberedModuleName("acme.tilemap", "de"); // "Karten"
 * ```
 *
 * @param id - the module id
 * @param language - the interface language, a BCP 47 tag
 * @returns the name, or `undefined` when the server never loaded the module
 */
export function rememberedModuleName(id: string, language: string): string | undefined {
  const name = remembered.get(id);
  return name === undefined ? undefined : pickLocalized({ text: name.displayName, translations: name.displayNames ?? {} }, language);
}

/**
 * Names a module the way people know it: the display name it gives itself, in the interface language.
 *
 * @remarks
 * An installed module names itself. A module that is no longer installed is named by what the server remembers it
 * called itself (see {@link rememberedModuleName}), so its documents keep their module's name. Only a module this
 * server never loaded, whose name nobody can know, is shown by its id.
 *
 * @example
 * ```ts
 * moduleName(modules, "acme.tilemap", "de"); // "Karten", installed or not
 * ```
 *
 * @param modules - the installed modules, once known
 * @param id - the module id
 * @param language - the interface language, a BCP 47 tag
 * @returns the name
 */
export function moduleName(modules: readonly ModuleInfo[] | undefined, id: string, language: string): string {
  const module = modules?.find((candidate) => candidate.id === id);
  if (module !== undefined && module.displayName !== null) {
    return pickLocalized({ text: module.displayName, translations: module.displayNames ?? {} }, language);
  }
  return rememberedModuleName(id, language) ?? id;
}

/** What {@link documentTitle} needs of a document: its stored name and its type. */
export type NamedDocument = Pick<DocumentSummary, "name" | "module" | "type">;

/**
 * Returns the name people read for a document: its stored name, or its type's or maker's name in the interface language
 * while the document still has the name the server or a module gave it.
 *
 * @remarks
 * The server creates the one document of a type a project holds once, such as its world, and names it after the type's
 * technical name, in no one's language: `world` is stored as "World". That name is what is put into words here, for
 * reading only. A document a person renamed keeps the person's name in every language, and so does every document of a
 * type that may have several, since a person named it.
 *
 * Some types have documents that other modules make and name after themselves, such as the table of a module's texts:
 * while such a document has a module's own name, it reads as that module's name in the interface language.
 *
 * Compare and send {@link DocumentSummary.name}, never this: it is the name the server knows.
 *
 * @example
 * ```ts
 * documentTitle({ module: "acme.world", type: "world", name: "World" }, modules, "de"); // "Welt"
 * documentTitle({ module: "acme.world", type: "world", name: "Eldoria" }, modules, "de"); // "Eldoria"
 * ```
 *
 * @param document - the document
 * @param modules - the installed modules, once known
 * @param language - the interface language, a BCP 47 tag
 * @returns the name to show
 */
export function documentTitle(document: NamedDocument, modules: readonly ModuleInfo[] | undefined, language: string): string {
  const type = modules?.find((candidate) => candidate.id === document.module)?.documents.find((candidate) => candidate.name === document.type);
  if (type?.onePerProject === true && type.displayName !== undefined && document.name === automaticName(type.name)) {
    return pickLocalized(type.displayName, language);
  }
  return (type?.namedAfterModules === true ? makersName(modules, document.name, language) : undefined) ?? document.name;
}

/**
 * Returns the name of the module a document is named after, in an interface language.
 *
 * @param modules - the installed modules, once known
 * @param name - the document's stored name
 * @param language - the interface language, a BCP 47 tag
 * @returns the module's name, or `undefined` when no module, installed or remembered, calls itself that
 */
function makersName(modules: readonly ModuleInfo[] | undefined, name: string, language: string): string | undefined {
  const maker = [...(modules ?? []), ...remembered.values()].find((candidate) => candidate.displayName === name);
  return maker === undefined ? undefined : pickLocalized({ text: name, translations: maker.displayNames ?? {} }, language);
}

/**
 * Returns the name the server gives the one document of a type when it creates it: the type's technical name in words.
 *
 * @param type - the type's technical name, such as `cast_list`
 * @returns the name, such as `Cast list`
 */
function automaticName(type: string): string {
  return type.charAt(0).toUpperCase() + type.slice(1).replaceAll(/[_-]/g, " ");
}
