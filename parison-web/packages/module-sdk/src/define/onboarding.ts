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
 * What a module adds to onboarding through the shell's slot `shell/onboarding@1`: questions the shell asks and stores
 * as the module's preferences, rarely a page of its own, and one-time setup actions on the module's own data.
 *
 * @remarks
 * Onboarding asks a person who they are and what they do in a project, then sets Parison up for them; it never
 * explains the interface. The shell owns the flow, the screens and the order, and every module takes part the same
 * way:
 * - The activities a module declares on the server (`module.activity(...)` in Java) are the first step. They need
 *   nothing here.
 * - A question here is asked only when the person chose one of the module's activities named in its `when`, and is
 *   stored in the module's own preference, the same one "How I work here" shows, so the person can change it later.
 * - The shell orders everything: modules in the project's order, each module's contributions in the order its
 *   definition lists them, at most one page per module, questions of one module grouped on one step. The `order` of
 *   a contribution plays no part in onboarding, so no module can push itself before another.
 * - Nothing is applied without the person seeing it: a `propose` only preselects an answer.
 *
 * Within major 1, new optional fields and new `kind`s may be added; the shell ignores a `kind` it does not know, so a
 * module written for a newer shell still loads.
 *
 * @packageDocumentation
 */

import type { ComponentType } from "react";

import type { PreferenceRef, ProjectLanguages, ProjectRole } from "../contracts/context.ts";

/**
 * Something a module adds to onboarding, contributed to `shell/onboarding@1` with `contribute`.
 *
 * @example
 * ```ts
 * // acme.tilemap: which maps does the person look after? They land with those maps pinned.
 * export const myMaps = contribute("shell/onboarding@1", "my-maps", {
 *   kind: "question",
 *   when: { activities: ["paint-maps"] },
 *   title: "onboarding.myMaps.title",
 *   preference: preferences.myMaps,
 *   input: { type: "documents", documentTypes: ["map"], pin: true },
 * });
 * ```
 *
 * @category Define
 */
// The value type of a question is erased in the slot, as with any heterogeneous list; the shell reads it through the
// question's own preference, which carries the type.
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export type OnboardingContribution = OnboardingQuestion<any> | OnboardingPage | OnboardingSetup;

/**
 * When a contribution applies; every listed condition must hold.
 *
 * @category Define
 */
export interface OnboardingCondition {
  /**
   * The contributing module's own activity ids, without the module id, such as `paint-maps`; the contribution applies
   * when the person chose at least one of them. Not empty.
   */
  readonly activities: readonly string[];
  /**
   * The project roles it applies to; viewers are never asked a module's questions.
   *
   * @defaultValue every role that is asked at all: `EDITOR`, `ADMIN` and `OWNER`
   */
  readonly roles?: readonly Exclude<ProjectRole, "VIEWER" | "COMMENTER">[];
}

/**
 * A question the shell asks in onboarding and stores as one of the module's preferences.
 *
 * @remarks
 * The preference must belong to the contributing module (`definePreferences` with the module's own id); the shell
 * refuses a question that writes anywhere else, and leaves out one of a `document` preference. Its answer is read
 * back through the preference's `parse`, so a module that changes its options later reads an old answer as its
 * default rather than breaking.
 *
 * @example
 * ```ts
 * // acme.dialogue: in which style does the writer work? A picture tells the two apart.
 * contribute("shell/onboarding@1", "style", {
 *   kind: "question",
 *   when: { activities: ["write-dialogue"] },
 *   title: "onboarding.style.title",
 *   preference: preferences.style,
 *   input: {
 *     type: "choice",
 *     options: [
 *       { value: "branching", label: "onboarding.style.branching", illustration: "branching" },
 *       { value: "linear", label: "onboarding.style.linear", illustration: "linear" },
 *     ],
 *   },
 * });
 * ```
 *
 * @typeParam T - the value of the preference
 * @category Define
 */
export interface OnboardingQuestion<T> {
  /** Says this is a question. */
  readonly kind: "question";
  /** When it is asked. */
  readonly when: OnboardingCondition;
  /** A key in the module's messages: the question, in the person's words, such as "Which maps are yours?". */
  readonly title: string;
  /**
   * A key in the module's messages: one line under the question that says what the answer changes.
   *
   * @defaultValue no line
   */
  readonly description?: string;
  /** Where the answer is kept: one of the module's own preferences. */
  readonly preference: PreferenceRef<T>;
  /** How the person answers. */
  readonly input: OnboardingInput<T>;
  /**
   * Proposes an answer from what is already known, shown chosen; the person confirms or changes it. Return
   * `undefined` to propose nothing. It runs once when the question is shown, and must not throw; if it does, the
   * question is shown without a proposal.
   *
   * @param known - what is known so far
   * @returns the proposed answer, or `undefined`
   * @defaultValue no proposal; the preference's stored value or default is shown
   */
  readonly propose?: (known: OnboardingKnown) => T | undefined;
}

/**
 * How a question is answered; which inputs fit depends on the preference's value.
 *
 * @remarks
 * - `choice` picks one option for a preference of one value, or several with `multiple: true` for a preference whose
 *   value is an array of them.
 * - `documents` picks documents of the project for a preference of document ids (`preference.documents`); with
 *   `pin: true` the chosen documents are pinned for the person.
 * - `boolean` is a yes or no for a `preference.boolean`.
 *
 * @typeParam T - the value of the preference
 * @category Define
 */
export type OnboardingInput<T> =
  | OnboardingChoiceInput<T>
  | (T extends readonly (infer V)[] ? OnboardingMultipleChoiceInput<V> : never)
  | (T extends readonly string[] ? OnboardingDocumentsInput : never)
  | (T extends boolean ? OnboardingBooleanInput : never);

/**
 * Options to pick from, given at once or loaded when the question is shown.
 *
 * @remarks
 * A loader runs at most once per onboarding, with the shell's data timeout of 5 seconds; a loader that fails or takes
 * longer leaves the question out.
 *
 * @typeParam V - the value of one option
 * @category Define
 */
export type OnboardingOptions<V> = readonly OnboardingOption<V>[] | (() => Promise<readonly OnboardingOption<V>[]>);

/**
 * A choice of one option.
 *
 * @typeParam T - the value of the preference
 * @category Define
 */
export interface OnboardingChoiceInput<T> {
  /** Says this is a choice. */
  readonly type: "choice";
  /**
   * Whether several options may be chosen; a choice of one here.
   *
   * @defaultValue `false`
   */
  readonly multiple?: false;
  /** The options. */
  readonly options: OnboardingOptions<T>;
}

/**
 * A choice of several options, for a preference whose value is an array.
 *
 * @typeParam V - the value of one option
 * @category Define
 */
export interface OnboardingMultipleChoiceInput<V> {
  /** Says this is a choice. */
  readonly type: "choice";
  /** Several options may be chosen. */
  readonly multiple: true;
  /** The options. */
  readonly options: OnboardingOptions<V>;
}

/**
 * A choice of documents of the project.
 *
 * @category Define
 */
export interface OnboardingDocumentsInput {
  /** Says this picks documents. */
  readonly type: "documents";
  /** The names of the module's own document types to offer, such as `cast`. Not empty. */
  readonly documentTypes: readonly string[];
  /**
   * Whether the chosen documents are pinned for the person, so they land with them at hand.
   *
   * @defaultValue `false`
   */
  readonly pin?: boolean;
}

/**
 * A yes or no.
 *
 * @category Define
 */
export interface OnboardingBooleanInput {
  /** Says this is a yes or no. */
  readonly type: "boolean";
}

/**
 * One option of a choice.
 *
 * @typeParam V - the value the option stands for
 * @category Define
 */
export interface OnboardingOption<V> {
  /** The value stored when the option is chosen. */
  readonly value: V;
  /** A key in the module's messages: the option's words, which are its card's content and accessible name. */
  readonly label: string;
  /**
   * A key in the module's messages: one line under the label.
   *
   * @defaultValue no line
   */
  readonly description?: string;
  /**
   * The name of one of the module's illustrations, declared on the server with `module.illustration(...)`: a picture
   * or scene for an option its words alone leave ambiguous. Never a URL; the picture is decoration and never read
   * out.
   *
   * @defaultValue no picture
   */
  readonly illustration?: string;
  /**
   * The id of one of the module's own live demos, contributed to `shell/demo@1`: the real view, played on the
   * option's card in place of the illustration, which stays the picture wherever the demo cannot run.
   *
   * @defaultValue no demo
   */
  readonly demo?: string;
}

/**
 * A page of the module's own, for what a question cannot ask; rare.
 *
 * @remarks
 * The shell shows at most one page per module, after the module's questions, contained like a view: it renders in its
 * own error boundary and a page that fails is skipped. The page saves what it learns with
 * `usePreference(ref, props.projectId)` and calls `done`.
 *
 * @category Define
 */
export interface OnboardingPage {
  /** Says this is a page. */
  readonly kind: "page";
  /** When it is shown. */
  readonly when: OnboardingCondition;
  /** A key in the module's messages: the page's heading, a question in the person's words. */
  readonly title: string;
  /**
   * Loads the page's component.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<OnboardingPageProps>>;
}

/**
 * What a module's onboarding page receives.
 *
 * @category Define
 */
export interface OnboardingPageProps {
  /** The project the onboarding is for; pass it to `usePreference` for the module's project preferences. */
  readonly projectId: string;
  /** The module's own activity ids the person chose, without the module id. */
  readonly activities: readonly string[];
  /** Whether the person asked for less motion; the page then shows still pictures. */
  readonly reducedMotion: boolean;
  /** Ends the page; call it after saving what the page learned. */
  readonly done: () => void;
}

/**
 * A one-time action after the person finishes onboarding, on the module's own data only.
 *
 * @remarks
 * Setups run in module order after the person starts, each with 5 seconds; one that fails or takes longer fails alone
 * and onboarding goes on. A setup runs again only if the person goes through onboarding again, so it should leave
 * things as they are when they are already set up.
 *
 * @example
 * ```ts
 * contribute("shell/onboarding@1", "compact-for-writers", {
 *   kind: "setup",
 *   when: { activities: ["write-dialogue"] },
 *   run: async ({ known, setPreference }) => {
 *     if (!known.activities.includes("acme.dialogue:voice-lines")) await setPreference(preferences.compact, true);
 *   },
 * });
 * ```
 *
 * @category Define
 */
export interface OnboardingSetup {
  /** Says this is a setup. */
  readonly kind: "setup";
  /** When it runs. */
  readonly when: OnboardingCondition;
  /**
   * Runs the action.
   *
   * @param context - what is known and what the action may change
   * @returns a promise that settles when the action is done
   */
  readonly run: (context: OnboardingSetupContext) => Promise<void>;
}

/**
 * What a setup action receives.
 *
 * @category Define
 */
export interface OnboardingSetupContext {
  /** What is known after the person finished. */
  readonly known: OnboardingKnown;
  /**
   * Stores one of the module's own preferences for the person.
   *
   * @typeParam T - the value
   * @param ref - a preference of the contributing module
   * @param value - the value
   * @returns a promise that settles when it is stored
   * @throws Error if the preference belongs to another module or the shell
   */
  readonly setPreference: <T>(ref: PreferenceRef<T>, value: T) => Promise<void>;
}

/**
 * What a proposal or a setup may read: the answers so far and public facts of the project, nothing of other modules.
 *
 * @category Define
 */
export interface OnboardingKnown {
  /** Every chosen activity of every module, each `<module id>:<activity id>`. */
  readonly activities: readonly string[];
  /** The person's language focus, a BCP 47 tag, or `null` when they have none. */
  readonly language: string | null;
  /** The project's languages and its source. */
  readonly projectLanguages: ProjectLanguages;
  /** The person's role in the project. */
  readonly role: Exclude<ProjectRole, "VIEWER" | "COMMENTER">;
}

// The index, not this file: a module that publishes slot types augments "@parison/module-sdk", and both augmentations
// must name the same module for TypeScript to merge them.
declare module "../index.ts" {
  interface SlotTypes {
    /** The shell's onboarding: questions, pages and setup actions a module adds to the first minutes in a project. */
    "shell/onboarding@1": OnboardingContribution;
  }
}
