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
 * Defining a module UI and referencing its document types.
 *
 * @packageDocumentation
 */

import type { PreferenceRef } from "../contracts/context.ts";
import type { DocumentOptions } from "../contracts/document.ts";
import type { MessageSource } from "../contracts/messages.ts";
import type { ServiceDefinition } from "../contracts/services.ts";
import {
  DOCUMENT_TYPE_NAME_PATTERN,
  type DocumentTypeRef,
  type DocumentViewDefinition,
  ModuleDefinitionError,
  MODULE_ID_PATTERN,
  type ModuleUiDefinition,
  VIEW_ID_PATTERN,
} from "../contracts/module.ts";
import { type Contribution, parseSlotId, SLOT_ID_PATTERN, type SlotDefinition } from "../contracts/slots.ts";
import { bindMessages, boundModule } from "../context/i18n.ts";

/**
 * Checks a module UI definition and freezes it; the result is the default export of the module's entry.
 *
 * @remarks
 * Every rule is checked and every problem collected before anything is thrown, so one run shows all of them:
 *
 * - the id matches `MODULE_ID_PATTERN`;
 * - every view id matches `VIEW_ID_PATTERN` and is unique within the module;
 * - every view's document type belongs to the module (`documentType.module` equals `id`) and has a name matching
 *   `DOCUMENT_TYPE_NAME_PATTERN`;
 * - at most one view per document type;
 * - `load` is a function;
 * - the namespace of `messages`, if given, is `null` or the module id;
 * - every slot id in `slots` is a slot id that names this module as owner, declared once, with a valid
 *   `cardinality` and `internal`;
 * - every contribution names a slot id, has an id matching `VIEW_ID_PATTERN` that is unique per slot, a finite
 *   `order` if any, and a value.
 *
 * Whether a contribution's slot exists, offers its major and accepts it is decided when a project opens, because it
 * depends on which modules are present there.
 *
 * The result, its views, slots and contributions are frozen; the input is not modified. Strings with a `null` namespace are bound to the
 * module id, so their `translate` finds the host's catalogs outside React.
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
 * @param definition - the definition
 * @returns the checked and frozen definition
 * @throws {@link ModuleDefinitionError} listing every problem, if the definition breaks a rule
 * @category Define
 */
export function defineModule(definition: ModuleUiDefinition): ModuleUiDefinition {
  if (!isObject(definition)) {
    throw new ModuleDefinitionError(String(definition), ["the definition is not an object"]);
  }
  const problems: string[] = [];
  const id: unknown = definition.id;
  const idText = typeof id === "string" ? id : String(id);
  if (typeof id !== "string" || !MODULE_ID_PATTERN.test(id)) {
    problems.push(`id ${quote(id)} does not match ${MODULE_ID_PATTERN.source}`);
  }

  const views: unknown = definition.views;
  const checkedViews: DocumentViewDefinition<unknown>[] = [];
  if (!Array.isArray(views)) {
    problems.push("views is not an array");
  } else {
    const viewIds = new Map<string, number>();
    const types = new Map<string, number>();
    views.forEach((view: unknown, index: number) => {
      const at = `views[${index}]`;
      if (!isObject(view)) {
        problems.push(`${at} is not an object`);
        return;
      }
      const viewId: unknown = view["id"];
      if (typeof viewId !== "string" || !VIEW_ID_PATTERN.test(viewId)) {
        problems.push(`${at}.id ${quote(viewId)} does not match ${VIEW_ID_PATTERN.source}`);
      } else {
        const first = viewIds.get(viewId);
        if (first !== undefined) {
          problems.push(`${at}.id "${viewId}" is used by views[${first}] already`);
        } else {
          viewIds.set(viewId, index);
        }
      }
      const type: unknown = view["documentType"];
      if (!isObject(type)) {
        problems.push(`${at}.documentType is not a document type; create it with documentType(module, name)`);
      } else {
        const typeModule: unknown = type["module"];
        const typeName: unknown = type["name"];
        if (typeModule !== id) {
          problems.push(`${at}.documentType belongs to the module ${quote(typeModule)}, not to "${idText}"`);
        }
        if (typeof typeName !== "string" || !DOCUMENT_TYPE_NAME_PATTERN.test(typeName)) {
          problems.push(`${at}.documentType.name ${quote(typeName)} does not match ${DOCUMENT_TYPE_NAME_PATTERN.source}`);
        } else {
          const first = types.get(`${String(typeModule)}/${typeName}`);
          if (first !== undefined) {
            problems.push(`${at} is a second view of the document type "${typeName}" after views[${first}]`);
          } else {
            types.set(`${String(typeModule)}/${typeName}`, index);
          }
        }
        if (!isObject(type["options"])) {
          problems.push(`${at}.documentType has no options; create it with documentType(module, name)`);
        }
      }
      if (typeof view["load"] !== "function") {
        problems.push(`${at}.load is not a function`);
      }
      const suggestions: unknown = view["suggestions"];
      if (suggestions !== undefined && suggestions !== "own" && suggestions !== "shell") {
        problems.push(`${at}.suggestions ${quote(suggestions)} is neither "own" nor "shell"`);
      }
      checkedViews.push(
        Object.freeze({
          id: viewId as string,
          documentType: type as unknown as DocumentTypeRef<unknown>,
          load: view["load"] as DocumentViewDefinition<unknown>["load"],
          ...(suggestions === "own" || suggestions === "shell" ? { suggestions } : {}),
        }),
      );
    });
  }

  const messages: unknown = definition.messages;
  if (messages !== undefined) {
    if (
      !isObject(messages) ||
      !isObject(messages["catalogs"]) ||
      !isObject(messages["catalogs"]["en"]) ||
      typeof messages["useT"] !== "function" ||
      typeof messages["translate"] !== "function"
    ) {
      problems.push("messages is not a set of strings; create it with defineMessages({ en: { … } })");
    } else {
      const namespace: unknown = messages["namespace"];
      if (namespace !== null && namespace !== undefined && namespace !== id) {
        problems.push(`messages.namespace ${quote(namespace)} is neither null nor the module id "${idText}"`);
      }
      const bound = boundModule(messages as unknown as MessageSource);
      if (bound !== null && bound !== id) {
        problems.push(`messages are listed by the module "${bound}" already`);
      }
    }
  }

  const slots = checkSlots(definition.slots, idText, problems);
  const contributions = checkContributions(definition.contributions, problems);
  const preferences = checkPreferences(definition.preferences, idText, problems);
  const services = checkServices(definition.services, idText, problems);

  if (problems.length > 0) {
    throw new ModuleDefinitionError(idText, problems);
  }
  const source = messages as MessageSource | undefined;
  if (source !== undefined && (source.namespace ?? null) === null) {
    bindMessages(source, id as string);
  }
  return Object.freeze({
    id: id as string,
    ...(source === undefined ? {} : { messages: source }),
    views: Object.freeze(checkedViews),
    ...(slots === undefined ? {} : { slots }),
    ...(contributions === undefined ? {} : { contributions }),
    ...(preferences === undefined ? {} : { preferences }),
    ...(services === undefined ? {} : { services }),
  });
}

/**
 * Checks the preferences a module lists and freezes the listing.
 *
 * @param preferences - the listed preferences, as given
 * @param moduleId - the module id, which every preference must have as namespace
 * @param problems - where problems are collected
 * @returns the frozen listing, or `undefined` when none were listed
 */
function checkPreferences(
  preferences: unknown,
  moduleId: string,
  problems: string[],
): Readonly<Record<string, PreferenceRef<unknown>>> | undefined {
  if (preferences === undefined) {
    return undefined;
  }
  if (!isObject(preferences)) {
    problems.push("preferences is not an object; create it with definePreferences(id, { … })");
    return undefined;
  }
  const listed: Record<string, PreferenceRef<unknown>> = {};
  for (const [name, ref] of Object.entries(preferences)) {
    if (!isObject(ref) || !isObject(ref["definition"]) || typeof ref["key"] !== "string") {
      problems.push(`preferences.${name} is not a preference; create it with definePreferences(id, { … })`);
      continue;
    }
    if (ref["namespace"] !== moduleId) {
      problems.push(`preferences.${name} belongs to ${quote(ref["namespace"])}, not to "${moduleId}"`);
      continue;
    }
    listed[name] = ref as unknown as PreferenceRef<unknown>;
  }
  return Object.freeze(listed);
}

/**
 * Checks the slots a module declares and freezes them.
 *
 * @param slots - the listed slots, as given
 * @param moduleId - the module id, which every slot must name as owner
 * @param problems - where problems are collected
 * @returns the frozen slots, or `undefined` when none were listed
 */
function checkSlots(slots: unknown, moduleId: string, problems: string[]): readonly SlotDefinition[] | undefined {
  if (slots === undefined) {
    return undefined;
  }
  if (!Array.isArray(slots)) {
    problems.push("slots is not an array");
    return undefined;
  }
  const seen = new Map<string, number>();
  const checked: SlotDefinition[] = [];
  slots.forEach((slot: unknown, index: number) => {
    const at = `slots[${index}]`;
    if (!isObject(slot)) {
      problems.push(`${at} is not an object; create it with defineSlot(id)`);
      return;
    }
    const slotId: unknown = slot["id"];
    const address = typeof slotId === "string" ? parseSlotId(slotId) : null;
    if (address === null) {
      problems.push(`${at}.id ${quote(slotId)} does not match ${SLOT_ID_PATTERN.source}`);
    } else if (address.owner !== moduleId) {
      problems.push(`${at}.id "${String(slotId)}" belongs to "${address.owner}"; a module opens slots only under its own id "${moduleId}"`);
    } else {
      const first = seen.get(slotId as string);
      if (first !== undefined) {
        problems.push(`${at}.id "${String(slotId)}" is declared by slots[${first}] already`);
      } else {
        seen.set(slotId as string, index);
      }
    }
    const cardinality: unknown = slot["cardinality"];
    if (cardinality !== undefined && cardinality !== "many" && cardinality !== "one") {
      problems.push(`${at}.cardinality ${quote(cardinality)} is neither "many" nor "one"`);
    }
    const internal: unknown = slot["internal"];
    if (internal !== undefined && typeof internal !== "boolean") {
      problems.push(`${at}.internal is not a boolean`);
    }
    checked.push(Object.freeze({ ...(slot as unknown as SlotDefinition) }));
  });
  return Object.freeze(checked);
}

/**
 * Checks the services a module provides and freezes the listing.
 *
 * @param services - the listed services, as given
 * @param moduleId - the module id, which every service must name as owner
 * @param problems - where problems are collected
 * @returns the frozen services, or `undefined` when none were listed
 */
function checkServices(services: unknown, moduleId: string, problems: string[]): readonly ServiceDefinition[] | undefined {
  if (services === undefined) {
    return undefined;
  }
  if (!Array.isArray(services)) {
    problems.push("services is not an array");
    return undefined;
  }
  const seen = new Map<string, number>();
  const checked: ServiceDefinition[] = [];
  services.forEach((service: unknown, index: number) => {
    const at = `services[${index}]`;
    if (!isObject(service) || typeof service["version"] !== "string" || typeof service["create"] !== "function") {
      problems.push(`${at} is not a service; create it with defineService(id, { version, create })`);
      return;
    }
    const serviceId: unknown = service["id"];
    const address = typeof serviceId === "string" ? parseSlotId(serviceId) : null;
    if (address === null) {
      problems.push(`${at}.id ${quote(serviceId)} does not match ${SLOT_ID_PATTERN.source}`);
      return;
    }
    if (address.owner !== moduleId) {
      problems.push(`${at}.id "${String(serviceId)}" belongs to "${address.owner}"; a module provides services only under its own id "${moduleId}"`);
      return;
    }
    const first = seen.get(serviceId as string);
    if (first !== undefined) {
      problems.push(`${at}.id "${String(serviceId)}" is provided by services[${first}] already`);
      return;
    }
    seen.set(serviceId as string, index);
    checked.push(service as unknown as ServiceDefinition);
  });
  return Object.freeze(checked);
}

/**
 * Checks a module's contributions and freezes them.
 *
 * @param contributions - the listed contributions, as given
 * @param problems - where problems are collected
 * @returns the frozen contributions, or `undefined` when none were listed
 */
function checkContributions(contributions: unknown, problems: string[]): readonly Contribution[] | undefined {
  if (contributions === undefined) {
    return undefined;
  }
  if (!Array.isArray(contributions)) {
    problems.push("contributions is not an array");
    return undefined;
  }
  const seen = new Map<string, number>();
  const checked: Contribution[] = [];
  contributions.forEach((contribution: unknown, index: number) => {
    const at = `contributions[${index}]`;
    if (!isObject(contribution)) {
      problems.push(`${at} is not an object; create it with contribute(slot, id, value)`);
      return;
    }
    const slot: unknown = contribution["slot"];
    const slotValid = typeof slot === "string" && parseSlotId(slot) !== null;
    if (!slotValid) {
      problems.push(`${at}.slot ${quote(slot)} does not match ${SLOT_ID_PATTERN.source}`);
    }
    const contributionId: unknown = contribution["id"];
    const idValid = typeof contributionId === "string" && VIEW_ID_PATTERN.test(contributionId);
    if (!idValid) {
      problems.push(`${at}.id ${quote(contributionId)} does not match ${VIEW_ID_PATTERN.source}`);
    }
    if (slotValid && idValid) {
      const key = `${String(slot)}\n${String(contributionId)}`;
      const first = seen.get(key);
      if (first !== undefined) {
        problems.push(`${at} contributes "${String(contributionId)}" to ${String(slot)} as contributions[${first}] does already`);
      } else {
        seen.set(key, index);
      }
    }
    const order: unknown = contribution["order"];
    if (order !== undefined && (typeof order !== "number" || !Number.isFinite(order))) {
      problems.push(`${at}.order ${quote(order)} is not a finite number`);
    }
    if (!("value" in contribution) || contribution["value"] === undefined) {
      problems.push(`${at} has no value`);
    }
    checked.push(Object.freeze({ ...(contribution as unknown as Contribution) }));
  });
  return Object.freeze(checked);
}

/**
 * Creates the typed reference to one of a module's document types, with how its content is parsed, named and
 * checked.
 *
 * @remarks
 * Declare each reference once as a constant of the module and use it for the view definition and for
 * `useDocument`. The result and its options are frozen. See {@link DocumentOptions} for why the options belong to the
 * type.
 *
 * @example
 * ```ts
 * export const MAP = documentType<Tilemap>("acme.tilemap", "map", {
 *   parse: parseMap,
 *   validate: (map, context) => validateMap(map, context.language),
 * });
 * export const NOTE = documentType<Note>("acme.notes", "note"); // the JSON as it is, no rules
 * ```
 *
 * @typeParam T - the content of documents of the type
 * @param module - the id of the module that owns the type
 * @param name - the type's name within the module
 * @param options - how the content is parsed, named and checked; by default the JSON as it is, places named by their
 *   paths, and no rules
 * @returns the reference
 * @throws Error if `module` does not match `MODULE_ID_PATTERN` or `name` does not match `DOCUMENT_TYPE_NAME_PATTERN`
 * @category Define
 */
export function documentType<T>(module: string, name: string, options?: DocumentOptions<T>): DocumentTypeRef<T> {
  if (typeof module !== "string" || !MODULE_ID_PATTERN.test(module)) {
    throw new Error(`documentType: the module ${quote(module)} does not match ${MODULE_ID_PATTERN.source}`);
  }
  if (typeof name !== "string" || !DOCUMENT_TYPE_NAME_PATTERN.test(name)) {
    throw new Error(`documentType: the name ${quote(name)} does not match ${DOCUMENT_TYPE_NAME_PATTERN.source}`);
  }
  if (options !== undefined && !isObject(options)) {
    throw new Error(`documentType: the options of "${module}/${name}" are not an object`);
  }
  for (const option of ["parse", "describe", "validate", "isOneValue"] as const) {
    const value: unknown = options?.[option];
    if (value !== undefined && typeof value !== "function") {
      throw new Error(`documentType: the option ${option} of "${module}/${name}" is not a function`);
    }
  }
  const frozenOptions: DocumentOptions<T> = Object.freeze({ ...options });
  return Object.freeze({ module, name, options: frozenOptions });
}

/**
 * Tells whether a value is a non-null object, so that its properties can be read.
 *
 * @param value - the value
 * @returns `true` for an object or a function that is not `null`
 */
function isObject(value: unknown): value is Readonly<Record<string, unknown>> {
  return (typeof value === "object" || typeof value === "function") && value !== null;
}

/**
 * Renders a value for a problem message: strings in quotes, everything else as JavaScript writes it.
 *
 * @param value - the value
 * @returns the text
 */
function quote(value: unknown): string {
  return typeof value === "string" ? JSON.stringify(value) : String(value);
}
