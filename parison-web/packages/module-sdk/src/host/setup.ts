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
 * The person's setup in a project, derived the same way for every module from what they chose: which content areas
 * open first, which work comes first, their language focus and their pinned documents. The shell derives it for the
 * frame and for the preview at the end of onboarding, and `renderOnboarding` derives it for a module's test.
 *
 * @packageDocumentation
 */

/**
 * The part of a person's profile the setup is derived from.
 */
export interface SetupProfile {
  /** The chosen activities, each `<module id>:<activity id>`; `null` while the person has not chosen. */
  readonly activities: readonly string[] | null;
  /** The person's preferences in the project, by namespace. */
  readonly preferences: Readonly<Record<string, Readonly<Record<string, unknown>>>>;
}

/**
 * What the setup needs to know of one module enabled in the project.
 */
export interface SetupModule {
  /** The module id. */
  readonly id: string;
  /**
   * The module's activities: their ids, the document types they open first, whether they are done per language, and
   * whether in the project's source language.
   */
  readonly activities?: readonly {
    readonly id: string;
    readonly areas: readonly string[];
    readonly perLanguage: boolean;
    readonly inSourceLanguage?: boolean;
  }[];
  /** The module's document types with their work queues. */
  readonly documents: readonly {
    readonly name: string;
    readonly queues?: readonly { readonly id: string; readonly activities: readonly string[]; readonly exclusive?: boolean }[];
  }[];
  /**
   * The keys of the module's preferences that hold pinned document ids, as onboarding questions with `pin` set them.
   *
   * @defaultValue none
   */
  readonly pinned?: readonly string[];
}

/**
 * A content area: one document type of one module.
 */
export interface SetupArea {
  /** The module id. */
  readonly module: string;
  /** The document type's name. */
  readonly type: string;
}

/**
 * A work queue in the order the person's setup puts it.
 */
export interface SetupQueue {
  /** The module id. */
  readonly module: string;
  /** The document type's name. */
  readonly type: string;
  /** The queue's id. */
  readonly queue: string;
  /** Whether the queue serves an activity the person chose, or everybody; `false` lists it under "Other work". */
  readonly chosen: boolean;
}

/**
 * The person's setup in a project.
 */
export interface Setup {
  /** Whether the person chose activities; without a choice everything is open and all work is theirs. */
  readonly configured: boolean;
  /** The content areas open in the explorer, in module order; `null` for all of them. */
  readonly openAreas: readonly SetupArea[] | null;
  /**
   * Every work queue the person sees, those of the chosen activities first, each group in module and declaration
   * order.
   */
  readonly queues: readonly SetupQueue[];
  /**
   * The queues the person never sees: those exclusive to activities they did not choose, which are neither first nor
   * other work for them. A person who has not chosen sees none of them.
   */
  readonly hidden: readonly SetupQueue[];
  /** The language focus, a BCP 47 tag, or `null` when the person has none. */
  readonly languageFocus: string | null;
  /** Whether a chosen activity is done per language, so the language should be asked when there is no focus. */
  readonly needsLanguage: boolean;
  /** The pinned document ids, in module order, each once. */
  readonly pins: readonly string[];
}

/**
 * The shape of a language tag the setup accepts as focus.
 */
const LANGUAGE_TAG = /^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{1,8})*$/;

/**
 * Derives a person's setup in a project from their profile and the project's enabled modules.
 *
 * @remarks
 * The same rules hold for every module, the shell knows none by name:
 * - Open areas are the `areas` of the chosen activities; without a choice all areas are open.
 * - A queue comes first when it serves a chosen activity, or no activity in particular; the rest follow as "Other
 *   work". Without a choice all queues come first.
 * - A queue exclusive to its activities is seen only by a person who chose one of them; for everybody else, and for a
 *   person who has not chosen, it is hidden.
 * - The language focus is the shell preference `language`.
 * - Pins are the document ids under each module's `pinned` preference keys.
 * Activities of modules that are not enabled are kept in the profile but play no part.
 *
 * @example
 * ```ts
 * const setup = deriveSetup(profile, [{ id: "acme.tilemap", activities: [{ id: "paint-maps", areas: ["map"], perLanguage: false }], documents: [{ name: "map" }] }]);
 * setup.openAreas; // [{ module: "acme.tilemap", type: "map" }] when the person chose acme.tilemap:paint-maps
 * ```
 *
 * @param profile - the person's profile
 * @param modules - the modules enabled in the project, in the order the shell shows them
 * @returns the setup
 */
export function deriveSetup(profile: SetupProfile, modules: readonly SetupModule[]): Setup {
  const configured = profile.activities !== null;
  const chosen = new Set(profile.activities ?? []);
  const openAreas: SetupArea[] = [];
  const seenAreas = new Set<string>();
  let needsLanguage = false;
  for (const module of modules) {
    for (const activity of module.activities ?? []) {
      if (!chosen.has(`${module.id}:${activity.id}`)) {
        continue;
      }
      needsLanguage ||= activity.perLanguage;
      for (const type of activity.areas) {
        const key = `${module.id}:${type}`;
        if (!seenAreas.has(key)) {
          seenAreas.add(key);
          openAreas.push(Object.freeze({ module: module.id, type }));
        }
      }
    }
  }
  const first: SetupQueue[] = [];
  const other: SetupQueue[] = [];
  const hidden: SetupQueue[] = [];
  for (const module of modules) {
    for (const type of module.documents) {
      for (const queue of type.queues ?? []) {
        const theirs = queue.activities.some((activity) => chosen.has(`${module.id}:${activity}`));
        if (queue.exclusive === true && !theirs) {
          hidden.push(Object.freeze({ module: module.id, type: type.name, queue: queue.id, chosen: false }));
          continue;
        }
        const serves = !configured || queue.activities.length === 0 || theirs;
        (serves ? first : other).push(Object.freeze({ module: module.id, type: type.name, queue: queue.id, chosen: serves }));
      }
    }
  }
  const language = profile.preferences["shell"]?.["language"];
  const languageFocus = typeof language === "string" && LANGUAGE_TAG.test(language) ? language : null;
  const pins: string[] = [];
  for (const module of modules) {
    for (const key of module.pinned ?? []) {
      const value = profile.preferences[module.id]?.[key];
      if (Array.isArray(value)) {
        for (const id of value) {
          if (typeof id === "string" && !pins.includes(id)) {
            pins.push(id);
          }
        }
      }
    }
  }
  return Object.freeze({
    configured,
    openAreas: configured ? Object.freeze(openAreas) : null,
    queues: Object.freeze([...first, ...other]),
    hidden: Object.freeze(hidden),
    languageFocus,
    needsLanguage: needsLanguage && languageFocus === null,
    pins: Object.freeze(pins),
  });
}

/** No queue. */
const NO_QUEUES: ReadonlySet<string> = new Set();

/**
 * Returns the queues of one document type the person never sees, as {@link Setup.hidden} lists them.
 *
 * @example
 * ```ts
 * hiddenQueues(setup, "acme.cast", "cast").has("without-voice"); // true unless the person records voices
 * ```
 *
 * @param setup - the person's setup, or `null` while it is not known, when nothing is hidden
 * @param module - the module id
 * @param type - the document type's name
 * @returns the ids of the hidden queues
 */
export function hiddenQueues(setup: Setup | null, module: string, type: string): ReadonlySet<string> {
  const hidden = setup?.hidden.filter((queue) => queue.module === module && queue.type === type) ?? [];
  return hidden.length === 0 ? NO_QUEUES : new Set(hidden.map((queue) => queue.queue));
}
