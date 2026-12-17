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
 * What a view learns about where it runs: the project and document, the user, the user's role, the language and the
 * theme.
 *
 * @packageDocumentation
 */

import type { DocumentSummaryView } from "./protocol.ts";

/**
 * The `code` of the error that every SDK hook throws when no host provider is above the calling component.
 *
 * @remarks
 * A component that also works without a host, as the UI kit's components do in a plain test, tells this error from
 * every other one by its code; `Messages.useOptionalT` returns `null` in that case instead of throwing.
 *
 * @example
 * ```ts
 * const noHost = (error: unknown): boolean => (error as { readonly code?: unknown } | null)?.code === NO_HOST_CODE;
 * ```
 *
 * @category Context
 */
export const NO_HOST_CODE = "PARISON_NO_HOST";

/**
 * A role in a project, from the most to the least powerful.
 *
 * @remarks
 * `OWNER` and `ADMIN` manage the project, `EDITOR` changes documents, `COMMENTER` reads and writes comments, and
 * `VIEWER` only reads. Server administrators act as `OWNER` in every project.
 *
 * @category Context
 */
export type ProjectRole = "OWNER" | "ADMIN" | "EDITOR" | "COMMENTER" | "VIEWER";

/**
 * The project and document a view is mounted for.
 *
 * @remarks
 * The value is fixed for the lifetime of a mounted view except for the names, which change when someone renames the
 * project or the document; a view re-renders then.
 *
 * @category Context
 */
export interface EditorContext {
  /** The project the document belongs to. */
  readonly project: {
    /** The project id. */
    readonly id: string;
    /** The name users see. */
    readonly name: string;
  };
  /** The document the view edits. */
  readonly document: {
    /** The document id. */
    readonly id: string;
    /** The id of the module that owns the document type. */
    readonly module: string;
    /** The document type's name within the module. */
    readonly type: string;
    /** The name users see. */
    readonly name: string;
  };
}

/**
 * The user who is signed in.
 *
 * @category Context
 */
export interface CurrentUser {
  /** The login name; stable, and the key for anything stored per user. */
  readonly username: string;
  /** The name other users see. */
  readonly displayName: string;
  /** Whether the user administers the server. */
  readonly administrator: boolean;
}

/**
 * What the signed-in user may do in the current project.
 *
 * @remarks
 * A subscribed value: the host refreshes it when the window regains focus and after the server refuses a request with
 * 403, and every view using it re-renders when it changes.
 *
 * @category Context
 */
export interface Permissions {
  /** The user's role in the project. */
  readonly role: ProjectRole;
  /** Whether the user may change documents, which is the case from `EDITOR` up. */
  readonly canEdit: boolean;
  /**
   * Whether the user may write comments, reply to them, and resolve and reopen them, which is the case from
   * `COMMENTER` up.
   *
   * @remarks
   * A host that predates comments leaves it out; read it as `canEdit` then.
   */
  readonly canComment?: boolean;
}

/**
 * The language of the interface as a BCP 47 tag.
 *
 * @remarks
 * `en`, `de` and `ja` today; more may come. A module whose strings do not cover the language falls back to English,
 * so a new shell language never breaks a module. Use the value for `Intl` formatting too.
 *
 * @category Context
 */
export type UiLanguage = string;

/**
 * The language the signed-in user is focused on within a project, as a BCP 47 tag, or `null` when they have not chosen
 * one.
 *
 * @remarks
 * The language focus is the person's, across modules: the shell keeps it in the person's profile on the server, per
 * project, with the browser as a cache, so it follows the person to another device; every module reads the same value.
 * It is a preference, not a permission: it decides what a view shows first, never what the user may change. What the
 * focus means is up to each module. A text table may highlight that language's column, a voice-recording view may
 * offer that language's takes, and a module with no languages ignores it.
 *
 * @category Work
 */
export type WorkingLanguage = string | null;

/**
 * Where a preference applies: in one project, in every project of the person, or in one document.
 *
 * @remarks
 * A `document` preference is how the person looks at one document, such as the layers of a map they keep hidden: the
 * view reads and writes it for the document it is mounted for, it follows the person to another device, and it goes
 * with the document. It never shows on "How I work here" and is never asked in onboarding. Only what a change alters
 * is written, and objects merge into objects, so two devices that change different parts of one value keep both.
 *
 * @category Context
 */
export type PreferenceScope = "project" | "person" | "document";

/**
 * How the shell renders a preference on the person's "How I work here" page.
 *
 * @remarks
 * - `boolean`: a switch.
 * - `choice`: one of the definition's `options`, or several when the value is an array.
 * - `documents`: a pick of documents of the project; the value is an array of document ids.
 * - `language`: one of the project's languages.
 * - `none`: not shown; the module changes the value itself.
 *
 * @category Context
 */
export type PreferenceControl = "boolean" | "choice" | "documents" | "language" | "none";

/**
 * A preference of a module: where it applies, its value before the person chose, and how a stored value is read.
 *
 * @remarks
 * Preferences decide what a person sees first and how. They are never permissions: the server stores them for the
 * person and reads none of them. A namespace (the module) holds at most 16 KiB of them per scope. Declare them with
 * `definePreferences`; read and change them with `usePreference`.
 *
 * @typeParam T - the value
 * @category Context
 */
export interface PreferenceDefinition<T> {
  /** `project`: per person and project; `person`: per person, in every project; `document`: per person and document. */
  readonly scope: PreferenceScope;
  /** The value while the person has not chosen, and whenever a stored value does not parse. */
  readonly default: T;
  /**
   * Reads a stored value.
   *
   * @remarks
   * The stored value may have been written by an older or newer version of the module, or by hand; returning
   * `undefined` makes the preference read as its default, so such data never breaks a view. A value that does not
   * parse is not overwritten until the person changes it.
   *
   * @param raw - the stored JSON value
   * @returns the value, or `undefined` to use the default
   */
  readonly parse: (raw: unknown) => T | undefined;
  /** A key in the module's messages: the preference's name on "How I work here"; without it the page leaves it out. */
  readonly label?: string;
  /** A key in the module's messages: one supporting line under the label. */
  readonly description?: string;
  /** How the shell renders it on "How I work here"; `none` keeps it out of the page. */
  readonly control?: PreferenceControl;
  /** For `choice`: the values to offer, each with a key in the module's messages for its words. */
  readonly options?: readonly { readonly value: string; readonly label: string }[];
}

/**
 * A declared preference: its namespace (the module), its key within the namespace and its definition.
 *
 * @typeParam T - the value
 * @category Context
 */
export interface PreferenceRef<T> {
  /** The module id, or `shell` for the shell's own preferences. */
  readonly namespace: string;
  /** The key within the namespace. */
  readonly key: string;
  /** The definition. */
  readonly definition: PreferenceDefinition<T>;
}

/**
 * The stored preferences of one namespace, as JSON values by key.
 *
 * @category Context
 */
export type PreferenceValues = Readonly<Record<string, unknown>>;

/**
 * What a view is opened for: the piece of work to go to.
 *
 * @remarks
 * The shell uses the keys `queue` (a work queue's id) and `scope` (a work scope's id, such as a language), and
 * `historyBy` and `historySince` (a person's changes since a time, read with `historyIntentOf`); a module adds its own
 * keys for its own places, such as `quest` or `region`. All values are short texts. A view ignores keys it does not
 * understand.
 *
 * @category Work
 */
export type ViewIntent = Readonly<Record<string, string>>;

/**
 * A page of the shell a view can lead the person to, by the last segment of its path in the project.
 *
 * @remarks
 * `languages` is the project's Languages page, the one place where the game's languages are added, removed and where
 * the source language is chosen; a view whose documents work in languages leads there instead of changing them
 * itself. More pages may follow.
 *
 * @category Work
 */
export type ShellPlace = "languages";

/**
 * A value the host puts into words itself, in the interface language of whoever reads it.
 *
 * @remarks
 * Words that are stored, such as a resume point's label, are read later and maybe in another language. A language
 * name written in as text ("German") would stay in the language it was written in; `{ kind: "language", tag: "de" }`
 * reads "German", "Deutsch" or "ドイツ語" for each reader.
 *
 * @example
 * ```ts
 * useResumePoint({
 *   label: { key: "resume.lineIn", values: { line: 37, language: { kind: "language", tag: "de" } } },
 *   intent: { line: "37" },
 * });
 * ```
 *
 * @category Context
 */
export interface HostFormattedValue {
  /** What the value is: a language, named by the host. */
  readonly kind: "language";
  /** The language as a BCP 47 tag, such as `de` or `pt-BR`. */
  readonly tag: string;
}

/**
 * One value of stored words: a short text, a number, or a value the host formats.
 *
 * @category Context
 */
export type MessageRefValue = string | number | HostFormattedValue;

/**
 * Words a module chose, as a key in its messages with the values to put in.
 *
 * @category Context
 */
export interface MessageRef {
  /** The key in the module's messages. */
  readonly key: string;
  /**
   * The values to interpolate, each a short text, a number, or a {@link HostFormattedValue} the host puts into the
   * reader's language; at most 16.
   */
  readonly values?: Readonly<Record<string, MessageRefValue>>;
}

/**
 * Where the person is in a view, as the view says it, so the start page can offer to continue there.
 *
 * @category Work
 */
export interface ResumePoint {
  /** The view's words for the place, such as "Line 37 of 155 to record". */
  readonly label: MessageRef;
  /** What to open the view with to come back to the place. */
  readonly intent: ViewIntent;
}

/**
 * The languages a project's game ships in.
 *
 * @remarks
 * The project keeps one list, with the source language its texts are first written in. Adding a language to the
 * project adds it to every document whose type works in languages, and new documents start with the project's
 * languages; a module decides what a language means for its documents. A document may still differ, for example
 * after a language was removed from the project: show the difference with `languageDifference` instead of hiding it.
 *
 * @category Work
 */
export interface ProjectLanguages {
  /** The source language as a BCP 47 tag, or `null` when the project names none. */
  readonly source: string | null;
  /** Every language as BCP 47 tags, the source among them, in the order people see them. */
  readonly languages: readonly string[];
}

/**
 * The languages of a project as far as they are known.
 *
 * @category Work
 */
export interface ProjectLanguagesState {
  /** Whether the languages are known yet; see {@link ProjectWorkStatus}. */
  readonly status: ProjectWorkStatus;
  /** The languages; none while `loading`, the last known after an `error`. */
  readonly languages: ProjectLanguages;
}

/**
 * What the signed-in person said they do in a project, as far as it is known.
 *
 * @remarks
 * People choose their activities on "How I work here", such as "Translate" and "Review" of one module and "Paint
 * maps" of another. A view uses them to open on the person's own work first; it never hides other work because of
 * them, since activities are a preference, not a permission.
 *
 * @category Work
 */
export interface PersonActivitiesState {
  /** Whether the activities are known yet; see {@link ProjectWorkStatus}. */
  readonly status: ProjectWorkStatus;
  /**
   * The chosen activities, each `<module id>:<activity id>`, in the order the person chose them; `null` while the
   * person has not chosen any, when every activity counts as theirs, and while `loading`.
   */
  readonly activities: readonly string[] | null;
}

/**
 * One keyboard shortcut of a view, as the shortcut sheet lists it.
 *
 * @category Shell
 */
export interface ViewShortcut {
  /** The keys as people press them, in the interface language, such as "Alt+Shift+H" or "Strg+Umschalt+G". */
  readonly keys: string;
  /** What the keys do, in the interface language, such as "History of the string". */
  readonly action: string;
}

/**
 * A group of a view's shortcuts under a heading, such as "Grid" or "Selected strings".
 *
 * @category Shell
 */
export interface ViewShortcutGroup {
  /** The heading, in the interface language. */
  readonly title: string;
  /** The shortcuts, in the order to list them. */
  readonly shortcuts: readonly ViewShortcut[];
}

/**
 * How a document's languages differ from the project's.
 *
 * @category Work
 */
export interface LanguageDifference {
  /** The project's languages the document lacks, in the project's order. */
  readonly missing: readonly string[];
  /** The document's languages the project does not have, in the document's order. */
  readonly extra: readonly string[];
}

/**
 * Whether the documents of a project are known yet.
 *
 * @remarks
 * - `loading`: the first read is under way; `documents` is empty.
 * - `ready`: the documents are known; a later read in the background keeps the last ones until it succeeds.
 * - `error`: the last read failed; `documents` holds the last ones that loaded, or none.
 *
 * @category Work
 */
export type ProjectWorkStatus = "loading" | "ready" | "error";

/**
 * The progress of every document in a project, read only.
 *
 * @remarks
 * A subscribed value: the shell reads the project's documents when a view first asks, reads them again when the window
 * regains focus, and updates a document as soon as the user saves it, so a list of what needs doing stays current. The
 * summaries carry no content. Use `languageProgress` to find a document's measure for one language.
 *
 * @category Work
 */
export interface ProjectWork {
  /** Whether the documents are known yet. */
  readonly status: ProjectWorkStatus;
  /** The project's documents, each with the progress its module reports; empty while `loading`. */
  readonly documents: readonly DocumentSummaryView[];
}

/**
 * The look the user asked for.
 *
 * @category Context
 */
export interface ThemeState {
  /** The color scheme in use. */
  readonly scheme: "light" | "dark";
  /** Whether the user asked for reduced motion; animations then stay still or are cut to a fade. */
  readonly reducedMotion: boolean;
  /** Whether the user asked for reduced transparency; glass then becomes solid. */
  readonly reducedTransparency: boolean;
}
