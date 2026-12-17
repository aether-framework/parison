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
 * A module's strings: defining the catalogs, the `useT` hook and the translate function for code outside React.
 *
 * @packageDocumentation
 */

import { useContext, useMemo } from "react";

import type {
  Catalog,
  CatalogsByLanguage,
  DefineMessagesOptions,
  MessageCatalogs,
  Messages,
  MessageSource,
  MessageValues,
  Translate,
  TranslateIn,
} from "../contracts/messages.ts";
import type { ResolvedContribution } from "../contracts/slots.ts";
import { activeBridge, ContributionScopeContext, HostContext, NO_HOST_CODE, useBridgeLanguage, ViewScopeContext } from "../host/bridge-helpers.ts";

/**
 * Defines a module's strings: the catalogs per language, with typed keys, a `useT` hook for components and a
 * `translate` function for code outside React.
 *
 * @remarks
 * English is required and is the fallback for every text; every other language listed must have every key, which the
 * compiler checks at this call. Plural families follow the host's suffixes (`entries_one`, `entries_other`): a language
 * other than English needs only `_other` and adds the categories it uses.
 *
 * Without a namespace the strings belong to the module whose `defineModule` lists them: they are registered under the
 * module id, and `useT` works in the module's views and in what it contributes into other modules' views, which act as
 * the contributing module. A namespace is for packages that render outside module views.
 *
 * Translation, inside the host and without one, works the same way: `{{name}}` placeholders are filled from the values
 * (a placeholder without a value stays as it is), a `count` value selects the plural form by `Intl.PluralRules` (and
 * `_zero` for a count of 0 where the catalog has it), and a text missing in the language comes from the language's
 * primary subtag (`de` for `de-AT`) and then from English. A key without any text gives the key itself.
 *
 * The result and the catalogs are frozen; the catalogs are not copied.
 *
 * @example
 * ```ts
 * export const messages = defineMessages({
 *   en: { title: "Quests", missing_one: "{{count}} missing", missing_other: "{{count}} missing" },
 *   de: { title: "Quests", missing_one: "{{count}} fehlt", missing_other: "{{count}} fehlen" },
 *   ja: { title: "クエスト", missing_other: "{{count}}件未設定" },
 * });
 *
 * const t = messages.useT();               // in a view
 * t("missing", { count: 3 });              // "3 fehlen" in German
 * messages.translate("title", {}, "ja");   // "翻訳", outside React
 * ```
 *
 * @typeParam C - the English catalog
 * @param catalogs - the catalogs per language; `en` is required
 * @param options - the namespace, for strings used outside module views
 * @returns the strings
 * @throws Error if `catalogs.en` is not a catalog, or `options.namespace` is given but empty
 * @category Context
 */
export function defineMessages<const C extends Catalog>(catalogs: MessageCatalogs<C>, options?: DefineMessagesOptions): Messages<C> {
  const all: CatalogsByLanguage = catalogs;
  if (!isCatalog(all.en)) {
    throw new Error("defineMessages needs an English catalog: pass { en: { … } } with the module's texts.");
  }
  const namespace = options?.namespace ?? null;
  if (namespace !== null && (typeof namespace !== "string" || namespace.length === 0)) {
    throw new Error("The namespace of defineMessages must be a non-empty string; omit it for a module's own strings.");
  }
  deepFreeze(all);

  // The source the closures below see; set once the object exists, so the module binding is found by identity.
  let self: MessageSource | null = null;
  const resolveNamespace = (): string | null => namespace ?? (self === null ? null : (boundModules.get(self) ?? null));

  const translate = ((key: string, values?: MessageValues, language?: string): string => {
    try {
      const bridge = activeBridge();
      const resolved = resolveNamespace();
      if (bridge !== null && resolved !== null && bridge.hasMessages(resolved)) {
        return bridge.translate(resolved, key, values, language ?? bridge.language());
      }
      return translateFrom(all, key, values, language ?? bridge?.language() ?? "en");
    } catch {
      return translateFrom(all, key, values, language ?? "en");
    }
  }) as TranslateIn<C>;

  /**
   * The hooks behind `useT` and `useOptionalT`, which differ only in what happens without a host.
   *
   * @param required - whether a missing host throws, as for `useT`, instead of giving `null`
   * @returns the translate function, or `null` without a host when it is not required
   * @throws Error if a host is required and missing, or a module's strings are used outside a module view
   */
  const useTranslate = (required: boolean): Translate<C> | null => {
    const bridge = useContext(HostContext);
    const scope = useContext(ViewScopeContext);
    const contribution = useContext(ContributionScopeContext);
    const language = useBridgeLanguage(bridge);
    // Unbound strings belong to the module the code acts as: a contributor inside another module's view, else the view's.
    const resolved = resolveNamespace() ?? contribution?.moduleId ?? scope?.moduleId ?? null;
    const t = useMemo(
      () =>
        ((key: string, values?: MessageValues): string => {
          if (bridge !== null && resolved !== null && bridge.hasMessages(resolved)) {
            return bridge.translate(resolved, key, values, language);
          }
          return translateFrom(all, key, values, language);
        }) as Translate<C>,
      [bridge, resolved, language],
    );
    if (bridge === null) {
      if (!required) {
        return null;
      }
      throw Object.assign(
        new Error(
          "useT needs the Parison host: call it in a component rendered below HostProvider, or in a test with renderView from @parison/module-sdk/testing.",
        ),
        { code: NO_HOST_CODE },
      );
    }
    if (resolved === null) {
      throw new Error(
        "useT of a module's strings only works inside a module view: call it in the view or a component rendered below it, or list the strings in defineModule.",
      );
    }
    return t;
  };
  const useT = (): Translate<C> => useTranslate(true) as Translate<C>;
  const useOptionalT = (): Translate<C> | null => useTranslate(false);

  const messages: Messages<C> = Object.freeze({ catalogs, namespace, useT, useOptionalT, translate });
  self = messages;
  return messages;
}

/**
 * Translates a key of a contributing module's own strings, as {@link useContributionT} returns it.
 *
 * @param contribution - the contribution whose module's strings to use, as `useSlot` returned it
 * @param key - a key of the contributor's strings, levels joined with dots; for a plural family its base
 * @param values - the values to fill in; `count` selects the plural form
 * @returns the text in the interface language, or the key itself when the contributor's strings do not have it
 * @category Contributions
 */
export type ContributionTranslate = (
  contribution: Pick<ResolvedContribution<unknown>, "module">,
  key: string,
  values?: MessageValues,
) => string;

/**
 * Returns a function that translates keys of contributing modules' own strings, for the owner of a slot that shows
 * a contributor's words itself, such as the title of a contributed column in the owner's header.
 *
 * @remarks
 * A contribution names its words by keys in its own module's strings, so its value stays plain data and its words
 * follow the interface language like the rest of the contributor's UI. The owner renders them outside the
 * contributor's components; the function looks each key up in the catalogs of the contribution's module, with the
 * same rules as `useT`: the language, its primary subtag, then English, and the key itself when no catalog has it.
 * One function serves every contribution of a slot, so an owner that lays out many contributions in one component
 * calls the hook once.
 *
 * The keys are not typed: the owner does not know the contributor's catalogs, and the slot's types package cannot
 * check them either, so a contributor tests that its keys exist, for example with `renderContribution` and the
 * owner's rendering.
 *
 * Without the host it gives every key back unchanged. The component re-renders when the interface language changes.
 *
 * @example
 * ```tsx
 * // The owner's headers of the contributed columns, whose values carry `title: "column.title"`:
 * const t = useContributionT();
 * const columns = useSlot("acme.sheets/columns@1");
 * return columns.map((column) => <th key={column.key}>{t(column, column.value.title)}</th>);
 * ```
 *
 * @returns the translate function, stable while the host and the language stay the same
 * @category Contributions
 */
export function useContributionT(): ContributionTranslate {
  const bridge = useContext(HostContext);
  const language = useBridgeLanguage(bridge);
  return useMemo<ContributionTranslate>(
    () => (contribution, key, values) => {
      const moduleId = contribution.module.id;
      if (bridge === null || !bridge.hasMessages(moduleId)) {
        return key;
      }
      return bridge.translate(moduleId, key, values, language);
    },
    [bridge, language],
  );
}

/**
 * The module each module's strings were bound to by `defineModule`, for strings without a namespace.
 */
const boundModules = new WeakMap<MessageSource, string>();

/**
 * Binds strings without a namespace to the module whose definition lists them, so that their `translate` finds the
 * catalogs the host registered under the module id.
 *
 * @remarks
 * Internal to the SDK; `defineModule` calls it. Binding the same strings to the same module again does nothing.
 *
 * @param source - the strings
 * @param moduleId - the module id
 * @throws Error if the strings are bound to another module already
 */
export function bindMessages(source: MessageSource, moduleId: string): void {
  const bound = boundModules.get(source);
  if (bound !== undefined && bound !== moduleId) {
    throw new Error(`The strings are listed by the module "${bound}" already; each module defines its own.`);
  }
  boundModules.set(source, moduleId);
}

/**
 * Returns the module strings without a namespace are bound to.
 *
 * @param source - the strings
 * @returns the module id, or `null` when `defineModule` has not listed them
 */
export function boundModule(source: MessageSource): string | null {
  return boundModules.get(source) ?? null;
}

/**
 * Translates a key from catalogs directly, the way the host does: the language, its primary subtag, then English.
 *
 * @remarks
 * Internal to the SDK; the shell's bridge may use it too, so that inside and outside the host the same rules apply.
 * It never throws.
 *
 * @param catalogs - the catalogs per language
 * @param key - the key, levels joined with dots; for a plural family its base
 * @param values - the values to fill in; `count` selects the plural form
 * @param language - the language tag
 * @returns the text, or the key itself when no catalog has it
 */
export function translateFrom(catalogs: CatalogsByLanguage, key: string, values: MessageValues | undefined, language: string): string {
  for (const candidate of languageChain(language)) {
    const catalog = Object.hasOwn(catalogs, candidate) ? catalogs[candidate] : undefined;
    if (catalog === undefined) {
      continue;
    }
    const text = findText(catalog, key, values, candidate);
    if (text !== undefined) {
      return interpolate(text, values);
    }
  }
  return key;
}

/**
 * Returns the languages to look a text up in, in order: the tag, its primary subtag, English.
 *
 * @param language - the language tag
 * @returns the distinct candidates
 */
function languageChain(language: string): readonly string[] {
  const primary = language.split("-")[0] ?? language;
  return [...new Set([language, primary, "en"])];
}

/**
 * Finds the text of a key in one catalog, choosing the plural form when a `count` is given.
 *
 * @param catalog - the catalog
 * @param key - the key, levels joined with dots
 * @param values - the values; a numeric `count` selects the plural form
 * @param language - the catalog's language, whose plural rules apply
 * @returns the text, or `undefined` when the catalog has none for the key
 */
function findText(catalog: Catalog, key: string, values: MessageValues | undefined, language: string): string | undefined {
  const count = values?.["count"];
  if (typeof count === "number") {
    const candidates = count === 0 ? ["zero", pluralCategory(count, language), "other"] : [pluralCategory(count, language), "other"];
    for (const suffix of candidates) {
      const text = lookup(catalog, `${key}_${suffix}`);
      if (text !== undefined) {
        return text;
      }
    }
  }
  return lookup(catalog, key);
}

/**
 * The plural rules per language, created on first use.
 */
const pluralRules = new Map<string, Intl.PluralRules>();

/**
 * Returns the CLDR plural category of a number in a language.
 *
 * @param count - the number
 * @param language - the language tag; an invalid tag uses English rules
 * @returns the category, such as `one` or `other`
 */
function pluralCategory(count: number, language: string): Intl.LDMLPluralRule {
  let rules = pluralRules.get(language);
  if (rules === undefined) {
    try {
      rules = new Intl.PluralRules(language);
    } catch {
      rules = new Intl.PluralRules("en");
    }
    pluralRules.set(language, rules);
  }
  return rules.select(count);
}

/**
 * Looks a dotted key up in a catalog, following only the catalog's own properties.
 *
 * @param catalog - the catalog
 * @param key - the key, levels joined with dots
 * @returns the text, or `undefined` when the key does not name a text
 */
function lookup(catalog: Catalog, key: string): string | undefined {
  let current: string | Catalog = catalog;
  for (const segment of key.split(".")) {
    if (typeof current === "string" || !Object.hasOwn(current, segment)) {
      return undefined;
    }
    const next: string | Catalog | undefined = current[segment];
    if (next === undefined) {
      return undefined;
    }
    current = next;
  }
  return typeof current === "string" ? current : undefined;
}

/**
 * Fills the `{{name}}` placeholders of a text; spaces inside the braces are allowed, and a placeholder without a value
 * stays as it is.
 *
 * @param text - the text
 * @param values - the values by placeholder name
 * @returns the text with the values filled in
 */
function interpolate(text: string, values: MessageValues | undefined): string {
  if (values === undefined) {
    return text;
  }
  return text.replace(/\{\{\s*([\w.-]+)\s*\}\}/g, (placeholder: string, name: string) => {
    const value = Object.hasOwn(values, name) ? values[name] : undefined;
    return value === undefined ? placeholder : String(value);
  });
}

/**
 * Tells whether a value is a catalog: a plain object.
 *
 * @param value - the value
 * @returns `true` for a non-null object that is not an array
 */
function isCatalog(value: unknown): value is Catalog {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Freezes an object and every object inside it.
 *
 * @param value - the object
 */
function deepFreeze(value: object): void {
  for (const inner of Object.values(value)) {
    if (typeof inner === "object" && inner !== null && !Object.isFrozen(inner)) {
      deepFreeze(inner);
    }
  }
  Object.freeze(value);
}
