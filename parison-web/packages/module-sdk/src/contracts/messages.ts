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
 * The types of a module's strings: catalogs per language, typed keys and the translate functions.
 *
 * @packageDocumentation
 */

/**
 * A catalog of strings: keys mapped to texts or to nested catalogs.
 *
 * @remarks
 * Texts use the host's interpolation, `{{name}}`, and its plural suffixes: a key `entries_one` and `entries_other`
 * is translated as `entries` with a `count` value. Keys never contain dots, because the dot separates the levels of a
 * {@link MessageKey}; `defineMessages` refuses such a key at compile time.
 *
 * @category Context
 */
export interface Catalog {
  /** A text, or a nested catalog. */
  readonly [key: string]: string | Catalog;
}

/**
 * The plural suffixes the host understands, in the CLDR categories.
 *
 * @remarks
 * A key that ends in `_` and one of them is part of a plural family, whatever its text says; name other keys so that
 * they do not end like that (`stepOne`, not `step_one`).
 *
 * @category Context
 */
export type PluralSuffix = "zero" | "one" | "two" | "few" | "many" | "other";

/**
 * The base of a plural key, such as `entries` for `entries_one`, or `never` for a key without a plural suffix.
 *
 * @typeParam K - the key
 */
type PluralBase<K> = K extends `${infer Base}_${PluralSuffix}` ? Base : never;

/**
 * A catalog with the keys of `C`, shaped for a language other than English: the shape every other language must
 * have.
 *
 * @remarks
 * Every key that is not part of a plural family is required and keeps its nesting. A plural family (the keys of `C`
 * with a text that end in `_` and a {@link PluralSuffix}) is mapped as a unit: `<base>_other` is required, and every
 * other CLDR suffix is optional, because languages use different categories. Japanese needs only `_other`; Russian
 * adds `_few` and `_many`, which English does not have. A key that is neither in `C` nor a suffix of one of its plural
 * families is refused.
 *
 * @example
 * ```ts
 * type En = { title: "Quests"; entries_one: "{{count}} entry"; entries_other: "{{count}} entries" };
 * const ja: Translated<En> = { title: "クエスト", entries_other: "{{count}}件" };
 * const ru: Translated<En> = { title: "Задания", entries_one: "…", entries_few: "…", entries_many: "…", entries_other: "…" };
 * ```
 *
 * @typeParam C - the English catalog
 * @category Context
 */
export type Translated<C> = {
  readonly [K in keyof C as K extends string ? (C[K] extends string ? ([PluralBase<K>] extends [never] ? K : never) : K) : never]:
    C[K] extends string ? string : Translated<C[K]>;
} & {
  readonly [K in keyof C as K extends string ? (C[K] extends string ? `${PluralBase<K>}_other` : never) : never]: string;
} & {
  readonly [K in keyof C as K extends string ? (C[K] extends string ? `${PluralBase<K>}_${PluralSuffix}` : never) : never]?: string;
};

/**
 * Turns every key of a catalog that contains a dot into an error, at any depth.
 *
 * @remarks
 * Intersected with the English catalog in {@link MessageCatalogs}: the text of a dotted key must then be `never`, which
 * no text is, so the compiler reports the key.
 *
 * @typeParam C - the catalog
 */
type WithoutDottedKeys<C> = {
  readonly [K in keyof C]: K extends `${string}.${string}` ? never : C[K] extends string ? C[K] : WithoutDottedKeys<C[K]>;
};

/**
 * The catalogs of a module, one per language: English is required, and every other language listed must be complete.
 *
 * @remarks
 * Completeness is checked by the compiler: a missing key in `de` is a type error at the `defineMessages` call, and so
 * is a key with a dot in it. Plural families follow {@link Translated}. A language the module does not list falls
 * back to English at run time.
 *
 * @typeParam C - the English catalog
 * @category Context
 */
export type MessageCatalogs<C extends Catalog> = { readonly en: C & WithoutDottedKeys<C> } & {
  readonly [language: string]: Translated<C>;
};

/**
 * Every key of a catalog that is translated with a `count`: the bases of its plural families, levels joined with
 * dots.
 *
 * @example
 * ```ts
 * type Keys = PluralMessageKey<{ title: "Quests"; grid: { entries_one: "{{count}} entry"; entries_other: "{{count}} entries" } }>;
 * // "grid.entries"
 * ```
 *
 * @typeParam C - the catalog
 * @category Context
 */
export type PluralMessageKey<C extends Catalog> = {
  [K in keyof C & string]: C[K] extends string
    ? PluralBase<K>
    : C[K] extends Catalog
      ? `${K}.${PluralMessageKey<C[K]>}`
      : never;
}[keyof C & string];

/**
 * Every key of a catalog that names one text, levels joined with dots: the suffixed keys of a plural family are among
 * them, the family's base is not.
 *
 * @typeParam C - the catalog
 * @category Context
 */
export type TextMessageKey<C extends Catalog> = Exclude<LeafKey<C>, PluralMessageKey<C>>;

/**
 * Every key of a catalog that holds a text, levels joined with dots.
 *
 * @typeParam C - the catalog
 */
type LeafKey<C extends Catalog> = {
  [K in keyof C & string]: C[K] extends string ? K : C[K] extends Catalog ? `${K}.${LeafKey<C[K]>}` : never;
}[keyof C & string];

/**
 * Every key of a catalog that can be translated, the levels joined with dots.
 *
 * @remarks
 * A plural family appears both with its suffixes and as its base key, so `entries_one` and `entries_other` give the
 * keys `entries_one`, `entries_other` and `entries`; translate the base key with a `count`.
 *
 * @example
 * ```ts
 * type Keys = MessageKey<{ title: "Quests"; grid: { entries_one: "{{count}} entry"; entries_other: "{{count}} entries" } }>;
 * // "title" | "grid.entries_one" | "grid.entries_other" | "grid.entries"
 * ```
 *
 * @typeParam C - the catalog
 * @category Context
 */
export type MessageKey<C extends Catalog> = TextMessageKey<C> | PluralMessageKey<C>;

/**
 * The values interpolated into a text, by placeholder name; `count` also selects the plural form.
 *
 * @category Context
 */
export type MessageValues = Readonly<Record<string, string | number>>;

/**
 * The values of a plural key: a `count`, which selects the form and fills `{{count}}`, and any other placeholders.
 *
 * @category Context
 */
export type PluralMessageValues = MessageValues & {
  /** The number the plural form is chosen for. */
  readonly count: number;
};

/**
 * Translates a key of the module's catalog into the interface language; what `useT` returns.
 *
 * @remarks
 * A key whose text is missing in the interface language falls back to English. A plural key requires a `count`; any
 * other key takes optional values. The function is stable for one language: it changes identity when the language
 * changes, so it can be used as an effect dependency.
 *
 * @example
 * ```ts
 * t("title");
 * t("grid.entries", { count: 3 }); // a plural base needs a count
 * ```
 *
 * @typeParam C - the English catalog
 * @category Context
 */
export interface Translate<C extends Catalog> {
  /**
   * Translates a plural key.
   *
   * @param key - the base of the plural family
   * @param values - the count and the other placeholders
   * @returns the text in the form for the count
   */
  (key: PluralMessageKey<C>, values: PluralMessageValues): string;
  /**
   * Translates a key that names one text.
   *
   * @param key - the key
   * @param values - the placeholders
   * @returns the text
   */
  (key: TextMessageKey<C>, values?: MessageValues): string;
}

/**
 * Translates a key of the module's catalog into a given language; the shape of {@link Messages.translate}.
 *
 * @typeParam C - the English catalog
 * @category Context
 */
export interface TranslateIn<C extends Catalog> {
  /**
   * Translates a plural key.
   *
   * @param key - the base of the plural family
   * @param values - the count and the other placeholders
   * @param language - the language; by default the interface language, or `en` where there is no host
   * @returns the text in the form for the count
   */
  (key: PluralMessageKey<C>, values: PluralMessageValues, language?: string): string;
  /**
   * Translates a key that names one text.
   *
   * @param key - the key
   * @param values - the placeholders
   * @param language - the language; by default the interface language, or `en` where there is no host
   * @returns the text
   */
  (key: TextMessageKey<C>, values?: MessageValues, language?: string): string;
}

/**
 * Catalogs per language as the host registers them, whatever their keys: English and any other languages.
 *
 * @category Context
 */
export interface CatalogsByLanguage {
  /** The English catalog, the fallback for every other language. */
  readonly en: Catalog;
  /** The catalog of another language, by BCP 47 tag. */
  readonly [language: string]: Catalog;
}

/**
 * Strings as the host registers them, whatever their keys: what `defineModule` accepts as `messages`.
 *
 * @remarks
 * Every {@link Messages} is one. The type exists because a `Messages` of a concrete catalog is not assignable to
 * `Messages<Catalog>`: its translate functions accept only its own keys.
 *
 * @category Context
 */
export interface MessageSource {
  /** The catalogs per language; English is always there. */
  readonly catalogs: CatalogsByLanguage;
  /** The namespace to register them under, or `null` for the id of the module whose definition lists them. */
  readonly namespace: string | null;
}

/**
 * A module's strings, made by `defineMessages`.
 *
 * @example
 * ```ts
 * export const messages = defineMessages({
 *   en: { title: "Quests", missing_one: "{{count}} missing", missing_other: "{{count}} missing" },
 *   de: { title: "Quests", missing_one: "{{count}} fehlt", missing_other: "{{count}} fehlen" },
 *   ja: { title: "クエスト", missing_other: "{{count}}件未設定" },
 * });
 *
 * function Header(): ReactElement {
 *   const t = messages.useT();
 *   return <h1>{t("title")} · {t("missing", { count: 3 })}</h1>;
 * }
 * ```
 *
 * @typeParam C - the English catalog
 * @category Context
 */
export interface Messages<C extends Catalog> extends MessageSource {
  /** The catalogs, as given to `defineMessages`. */
  readonly catalogs: MessageCatalogs<C>;
  /**
   * The namespace the catalogs are registered under, or `null` for a module's strings, whose namespace is the id of
   * the module whose definition lists them.
   *
   * @remarks
   * Only packages that render outside module views, such as `@parison/ui` with `parison.ui`, give a namespace.
   */
  readonly namespace: string | null;
  /**
   * A hook that returns the translate function for the interface language.
   *
   * @remarks
   * With a `null` namespace, call it inside a view or a component rendered below one; outside a view
   * it throws an `Error`. With a namespace, it works anywhere below the host's provider.
   *
   * @returns the translate function
   */
  useT(): Translate<C>;
  /**
   * A hook like {@link Messages.useT} for components that also render without a host, as in a plain test of a UI kit
   * component.
   *
   * @remarks
   * Without a host provider above the component it returns `null`, where `useT` throws the error with the code
   * `NO_HOST_CODE`; the component then falls back to {@link Messages.translate}. Every other misuse throws as with
   * `useT`.
   *
   * @example
   * ```ts
   * const t = messages.useOptionalT();
   * const label = t === null ? messages.translate("close") : t("close");
   * ```
   *
   * @returns the translate function, or `null` without a host
   */
  useOptionalT(): Translate<C> | null;
  /**
   * The translate function for code that runs outside React: a document type's `describe` and `validate`, plain
   * functions and their unit tests.
   *
   * @remarks
   * It translates into the given language, by default the interface language. Inside the shell it uses the catalogs
   * the host registered: under the namespace, or for a `null` namespace under the id of the module whose definition
   * lists these strings. Where no host has them, as in a unit test under `node --test`, it reads the catalogs
   * directly, with the same `{{name}}` interpolation, the plural form chosen by `Intl.PluralRules` and the same
   * fallback to English; the default language is then `en`. It never throws, and a key without any text gives the key
   * itself.
   *
   * @example
   * ```ts
   * const validateTree = (tree: DialogueTree, context: ContentContext): readonly ContentProblem[] =>
   *   danglingLinks(tree).map((link) => ({
   *     path: ["nodes", { id: link.node }, "next"],
   *     message: messages.translate("problems.danglingLink", { node: link.target }, context.language),
   *   }));
   * ```
   */
  readonly translate: TranslateIn<C>;
}

/**
 * The options of `defineMessages`.
 *
 * @category Context
 */
export interface DefineMessagesOptions {
  /**
   * The namespace to register the catalogs under, for strings used outside module views.
   *
   * @defaultValue the id of the module whose definition lists the strings
   */
  readonly namespace?: string;
}
