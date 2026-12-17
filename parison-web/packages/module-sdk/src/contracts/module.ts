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
 * The shape of a module UI: its definition, its document views and the references to its document types.
 *
 * @packageDocumentation
 */

import type { ComponentType } from "react";

import type { PreferenceRef } from "./context.ts";
import type { DocumentOptions } from "./document.ts";
import type { MessageSource } from "./messages.ts";
import type { ServiceDefinition } from "./services.ts";
import type { Contribution, SlotDefinition } from "./slots.ts";

/**
 * The key under which a {@link DocumentTypeRef} carries its content type for the compiler.
 *
 * @remarks
 * A symbol that exists only in the type system: nothing at run time has it, so it never shows in autocomplete or in a
 * reference's keys, and no code can read or set the property.
 */
export declare const DOCUMENT_CONTENT: unique symbol;

/**
 * A typed reference to one document type of a module, created with `documentType`, together with how the type's
 * content is parsed, named and checked.
 *
 * @remarks
 * The reference names the type the way the server does: the module id and the type's name within the module, as the
 * module's Java declaration registers it. The type parameter is the TypeScript shape of the content; it exists only
 * for the compiler.
 *
 * The options belong to the type, not to a view: the shell opens a document's store with the type of the view it is
 * about to mount, before the view's code is loaded, and the store applies them to every content and merge from then
 * on, whether a view is mounted or not.
 *
 * Two references are the same type when their `module` and `name` are equal; their identity does not matter. Declare
 * each type once, as a constant of the module, so its views and the shell share the same options.
 *
 * @example
 * ```ts
 * export interface Tilemap { readonly width: number; readonly height: number; readonly layers: readonly string[] }
 * export const MAP = documentType<Tilemap>("acme.tilemap", "map", { parse: parseMap, validate });
 * ```
 *
 * @typeParam T - the content of documents of this type
 * @category Define
 */
export interface DocumentTypeRef<T> {
  /** The id of the module that owns the type, for example `acme.tilemap`. */
  readonly module: string;
  /** The name of the type within the module, for example `map`. */
  readonly name: string;
  /** How the content is parsed, named and checked; frozen, and empty when `documentType` got no options. */
  readonly options: DocumentOptions<T>;
  /**
   * Carries the content type for the compiler; no reference has it at run time.
   *
   * @remarks
   * It is optional and read-only, so a `DocumentTypeRef<Table>` is assignable to a `DocumentTypeRef<unknown>` and to
   * no reference of another content type.
   */
  readonly [DOCUMENT_CONTENT]?: T;
}

/**
 * The component of a document view.
 *
 * @remarks
 * A view takes no properties. Everything it needs comes from the SDK's hooks: the document from `useDocument`, the
 * project and document names from `useEditorContext`, the strings from the module's `useT`, and so on. That keeps the
 * contract between the shell and a view free of properties that would have to stay compatible.
 *
 * @category Define
 */
export type ViewComponent = ComponentType<Record<string, never>>;

/**
 * The pattern every view id and every module-local id must match: a lower-case letter, then up to 47 lower-case
 * letters, digits or hyphens.
 *
 * @category Define
 */
export const VIEW_ID_PATTERN: RegExp = /^[a-z][a-z0-9-]{0,47}$/;

/**
 * The pattern of a module id, the same rule the server applies: at least two dot-separated segments, each starting
 * with a lower-case ASCII letter and continuing with lower-case letters, digits and single inner hyphens, at most 64
 * characters in all.
 *
 * @example
 * ```ts
 * MODULE_ID_PATTERN.test("acme.tilemap"); // true
 * MODULE_ID_PATTERN.test("tilemap");      // false: no namespace
 * ```
 *
 * @category Define
 */
export const MODULE_ID_PATTERN: RegExp = /^(?=.{1,64}$)[a-z][a-z0-9]*(-[a-z0-9]+)*(\.[a-z][a-z0-9]*(-[a-z0-9]+)*)+$/;

/**
 * The pattern of a document type's name within its module, the same rule the server applies: one segment of a module
 * id, without dots, at most 64 characters.
 *
 * @category Define
 */
export const DOCUMENT_TYPE_NAME_PATTERN: RegExp = /^(?=.{1,64}$)[a-z][a-z0-9]*(-[a-z0-9]+)*$/;

/**
 * One editor a module contributes for one of its document types.
 *
 * @remarks
 * The component is loaded lazily: `load` runs the first time a document of the type is opened, so a module with many
 * views costs nothing until one is used. Keep the component in a module of its own and load it with a dynamic
 * `import()`; the build preset turns that into a separate chunk.
 *
 * @example
 * ```ts
 * const mapEditor: DocumentViewDefinition<Tilemap> = {
 *   id: "map-editor",
 *   documentType: MAP,
 *   load: async () => (await import("./editor/MapEditor.tsx")).MapEditor,
 * };
 * ```
 *
 * @typeParam T - the content of the documents the view edits
 * @category Define
 */
export interface DocumentViewDefinition<T> {
  /** The id of the view, unique within the module; it matches {@link VIEW_ID_PATTERN}. */
  readonly id: string;
  /** The document type the view edits; it must belong to the defining module. */
  readonly documentType: DocumentTypeRef<T>;
  /**
   * Loads the view's component.
   *
   * @remarks
   * Called at most once per loaded bundle; the shell caches the result. A rejected promise is shown like an error the
   * view throws, inside the view's error boundary, with a way to retry.
   *
   * @returns the component
   */
  readonly load: () => Promise<ViewComponent>;
  /**
   * Who shows the suggestions agents left on a document of the type.
   *
   * @remarks
   * - `"shell"`: the view shows none; the shell's document header lists them, says in plain words what each changes,
   *   before and after, and accepts or rejects them.
   * - `"own"`: the view shows them where they belong, with `useSuggestions`, such as a proposed text beside its cell
   *   or painted tiles as a ghost over their layer. The header then only counts them and leads to the project's
   *   suggestions.
   *
   * @example
   * ```ts
   * const table: DocumentViewDefinition<Table> = {
   *   id: "table",
   *   documentType: TABLE,
   *   suggestions: "own",
   *   load: async () => (await import("./TableView.tsx")).TableView,
   * };
   * ```
   *
   * @defaultValue `"shell"`
   */
  readonly suggestions?: "own" | "shell";
}

/**
 * The definition of a module's UI, the default export of its entry module.
 *
 * @example
 * ```ts
 * export default defineModule({
 *   id: "acme.tilemap",
 *   messages,
 *   views: [{ id: "map-editor", documentType: MAP, load: async () => (await import("./MapEditor.tsx")).MapEditor }],
 * });
 * ```
 *
 * @category Define
 */
export interface ModuleUiDefinition {
  /** The module id; equal to the id of the module's Java declaration and to the build preset's `id`. */
  readonly id: string;
  /**
   * The module's strings, registered with the host under the module id as namespace before any view mounts.
   *
   * @remarks
   * Their namespace must be `null`, the default of `defineMessages`, or the module id: a module never registers
   * strings under another module's namespace.
   *
   * @defaultValue no strings
   */
  readonly messages?: MessageSource;
  /** The document views, at most one per document type for now. */
  readonly views: readonly DocumentViewDefinition<unknown>[];
  /**
   * The slots the module opens for contributions, created with `defineSlot`; every id names this module as owner.
   *
   * @defaultValue no slots
   */
  readonly slots?: readonly SlotDefinition[];
  /**
   * What the module contributes to slots of the shell, of other modules or of its own, created with `contribute`.
   *
   * @remarks
   * A contribution to a slot whose owner is not present in a project stays inert there, without an error.
   *
   * @defaultValue no contributions
   */
  readonly contributions?: readonly Contribution[];
  /**
   * The module's preferences, created with `definePreferences` under the module id, so the shell can show the labeled
   * ones on the person's "How I work here" page before any view mounts.
   *
   * @defaultValue no preferences
   */
  readonly preferences?: Readonly<Record<string, PreferenceRef<unknown>>>;
  /**
   * The services the module provides to other modules' code, created with `defineService`; every id names this module
   * as owner.
   *
   * @remarks
   * Another module reaches a service only through `useService`; nothing else of a bundle crosses to another.
   *
   * @defaultValue no services
   */
  readonly services?: readonly ServiceDefinition[];
}

/**
 * Thrown by `defineModule` when a definition breaks the rules; it lists every problem at once.
 *
 * @remarks
 * The problems are sentences that name the offending part, for example
 * `views[1].id "Table" does not match [a-z][a-z0-9-]{0,47}`. They are in the order the definition was checked.
 *
 * @category Define
 */
export class ModuleDefinitionError extends Error {
  /** Every problem found, at least one. */
  readonly problems: readonly string[];

  /**
   * Creates the error for a module's problems.
   *
   * @param moduleId - the id the definition gave, as given
   * @param problems - every problem found, at least one
   */
  constructor(moduleId: string, problems: readonly string[]) {
    super(`The module UI definition of "${moduleId}" is invalid:\n- ${problems.join("\n- ")}`);
    this.name = "ModuleDefinitionError";
    this.problems = Object.freeze([...problems]);
  }
}
