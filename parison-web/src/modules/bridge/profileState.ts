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
 * The part of the shell's bridge that keeps the person's profile: preferences per project and for every project, the
 * working language among them, resume points, view intents and the project's languages.
 *
 * @remarks
 * The server is the source of truth; the browser keeps a cache of each scope's preferences, so a view starts with the
 * last known values and a person offline keeps their choices on this page. Like the rest of the bridge, the state
 * imports nothing of the shell and talks to the server through the functions it is given.
 *
 * @packageDocumentation
 */

import { readDocumentPreferenceScope } from "@parison/module-sdk";
import type { PreferenceValues, ProjectLanguages, ProjectLanguagesState, ResumePoint, ViewIntent, WorkingLanguage } from "@parison/module-sdk";
import { isLegalAgreementRequired, type HostChannel, type HostClock } from "@parison/module-sdk/host";

/**
 * The namespace of the shell's own preferences.
 */
export const SHELL_NAMESPACE = "shell";

/**
 * The shell preference that holds the working language.
 */
export const LANGUAGE_KEY = "language";

/**
 * How long the bridge collects preference changes before it writes them, in milliseconds.
 */
export const PREFERENCE_WRITE_DELAY_MS = 400;

/**
 * How long a change a page could not write is kept for the next page to write, in milliseconds; an older one is
 * dropped, so a tab closed days ago never writes over what was decided since.
 */
export const PENDING_PREFERENCE_MAX_AGE_MS = 10 * 60_000;

/**
 * From what age a write says how old its change is, in milliseconds; a change written within the usual delay counts as
 * made now.
 */
const LATE_WRITE_MS = 5_000;

/**
 * The shortest time between two writes of a project's resume point, in milliseconds.
 */
export const RESUME_INTERVAL_MS = 10_000;

/**
 * The name of the channel on which tabs tell each other that preferences changed.
 */
export const PREFERENCE_CHANNEL = "parison.preferences";

/**
 * The shape of a language tag the bridge accepts as a working language.
 */
const LANGUAGE_TAG = /^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{1,8})*$/;

/**
 * The preferences of a namespace with nothing stored.
 */
const NO_VALUES: PreferenceValues = Object.freeze({});

/**
 * A project without languages.
 */
const NO_LANGUAGES: ProjectLanguages = Object.freeze({ source: null, languages: Object.freeze([]) });

/**
 * What a project's languages are before the first read finishes.
 */
const LOADING_LANGUAGES: ProjectLanguagesState = Object.freeze({ status: "loading", languages: NO_LANGUAGES });

/**
 * A resume point as the server stores it.
 */
export interface StoredResumePoint {
  /** The module whose view reported it. */
  readonly module: string;
  /** The document. */
  readonly document: string;
  /** The view's words. */
  readonly label: ResumePoint["label"];
  /** What opens the view there again. */
  readonly intent: ViewIntent;
}

/**
 * The requests the profile state makes.
 */
export interface ProfileRequests {
  /**
   * Reads the person's preferences of a scope.
   *
   * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
   * @returns the preferences by namespace
   */
  loadPreferences(projectId: string | null): Promise<Readonly<Record<string, PreferenceValues>>>;
  /**
   * Merges a change into one namespace.
   *
   * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
   * @param namespace - the namespace
   * @param patch - the keys to set, `null` for those to remove
   * @param module - the module that writes
   * @param options - `keepalive` when the page is going away, so the request outlives it, and `age`, how many
   *   milliseconds ago the change was made when it was not just now, so the server never lets it undo a newer change
   * @returns the namespace's values after the change
   */
  patchPreferences(
    projectId: string | null,
    namespace: string,
    patch: Readonly<Record<string, unknown>>,
    module: string,
    options?: { readonly keepalive?: boolean; readonly age?: number },
  ): Promise<PreferenceValues>;
  /**
   * Replaces the person's resume point in a project.
   *
   * @param projectId - the project
   * @param point - the point
   * @returns a promise that settles when it is stored
   */
  putResumePoint(projectId: string, point: StoredResumePoint): Promise<unknown>;
  /**
   * Reads a project's languages.
   *
   * @param projectId - the project
   * @returns the languages
   */
  loadLanguages(projectId: string): Promise<ProjectLanguages>;
}

/**
 * What the profile state needs from the shell.
 */
export interface ProfileStateDependencies {
  /** The requests. */
  readonly requests: ProfileRequests;
  /** The clock of the writes. */
  readonly clock: HostClock;
  /**
   * Returns the storage of the browser cache.
   *
   * @returns the storage, or `null` when there is none
   */
  readonly storage: () => Storage | null;
  /**
   * Opens a channel between the tabs of this origin.
   *
   * @param name - the channel's name
   * @returns the channel, or `null` when the browser has none
   */
  readonly channel: (name: string) => HostChannel | null;
  /**
   * Opens a document in the shell.
   *
   * @param documentId - the document
   */
  readonly openDocument: (documentId: string) => void;
  /**
   * Tells the person that the server refused a preference change, for example over the size limit.
   *
   * @param namespace - the namespace whose change was refused
   * @param error - what the request rejected with
   */
  readonly preferencesRefused: (namespace: string, error: unknown) => void;
}

/**
 * The profile state's part of the bridge, plus what the bridge tells it.
 */
export interface ProfileState {
  /**
   * Returns the stored preferences of one namespace.
   *
   * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
   * @param namespace - the namespace
   * @returns the values; the same object until they change
   */
  preferences(projectId: string | null, namespace: string): PreferenceValues;
  /**
   * Listens for changes of a scope's preferences; the first listener starts the first read.
   *
   * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  subscribePreferences(projectId: string | null, listener: () => void): () => void;
  /**
   * Changes one preference at once and writes it shortly after.
   *
   * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
   * @param namespace - the namespace
   * @param key - the key
   * @param value - the JSON value, or `undefined` to remove it
   * @param module - the module that writes, or `null` for the shell
   */
  setPreference(projectId: string | null, namespace: string, key: string, value: unknown, module: string | null): void;
  /**
   * Returns the working language in a project.
   *
   * @param projectId - the project
   * @returns the tag, or `null`
   */
  workingLanguage(projectId: string): WorkingLanguage;
  /**
   * Listens for changes of the working language in a project.
   *
   * @param projectId - the project
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  subscribeWorkingLanguage(projectId: string, listener: () => void): () => void;
  /**
   * Sets the working language in a project.
   *
   * @param projectId - the project
   * @param language - the tag, or `null` to forget it; a malformed tag counts as `null`
   */
  setWorkingLanguage(projectId: string, language: WorkingLanguage): void;
  /**
   * Returns what the latest opening of a document asked for.
   *
   * @param documentId - the document
   * @returns the intent, or `null`
   */
  viewIntent(documentId: string): ViewIntent | null;
  /**
   * Listens for openings of a document.
   *
   * @param documentId - the document
   * @param listener - called after each opening
   * @returns a function that stops listening
   */
  subscribeViewIntent(documentId: string, listener: () => void): () => void;
  /**
   * Opens a document, optionally on a piece of work.
   *
   * @param documentId - the document
   * @param intent - the intent, or `null`
   */
  openDocument(documentId: string, intent: ViewIntent | null): void;
  /**
   * Takes a view's resume point and writes the latest one per project at most every {@link RESUME_INTERVAL_MS}.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param module - the module
   * @param point - the point; `null` keeps the one the project had
   */
  reportResumePoint(projectId: string, documentId: string, module: string, point: ResumePoint | null): void;
  /**
   * Returns the latest resume point views reported in a project in this session: the one still waiting to be
   * written, else the last one written.
   *
   * @remarks
   * The server's profile lags behind by up to {@link RESUME_INTERVAL_MS}, and a read right after leaving a document can
   * overtake the write, so "Continue" prefers this point to the profile's when there is one.
   *
   * @param projectId - the project
   * @returns the point, or `null` when no view reported one in this session
   */
  latestResume(projectId: string): StoredResumePoint | null;
  /**
   * Returns a project's languages as far as they are known.
   *
   * @param projectId - the project
   * @returns the state
   */
  projectLanguages(projectId: string): ProjectLanguagesState;
  /**
   * Listens for changes of a project's languages; the first listener starts the first read.
   *
   * @param projectId - the project
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  subscribeProjectLanguages(projectId: string, listener: () => void): () => void;
  /**
   * Reads a project's languages again, as after someone changed them.
   *
   * @param projectId - the project
   */
  refreshProjectLanguages(projectId: string): void;
  /**
   * Sets the signed-in user; another username forgets everything of the previous one.
   *
   * @param username - the login name
   */
  setUser(username: string): void;
  /**
   * Writes what waits and reads every followed scope and project again, as when the window regains focus or the
   * connection is back. A write that is under way and gets lost is sent once more.
   */
  focus(): void;
  /**
   * Writes what waits at once, in requests that outlive the page, as when the page is hidden or goes away.
   */
  hidden(): void;
  /**
   * Cancels the timers and closes the channel.
   */
  dispose(): void;
}

/**
 * A set of listeners.
 */
class Listeners {
  /** The listeners. */
  private readonly set = new Set<() => void>();

  /**
   * Adds a listener.
   *
   * @param listener - the listener
   * @returns a function that removes it
   */
  add(listener: () => void): () => void {
    const entry = (): void => listener();
    this.set.add(entry);
    return () => {
      this.set.delete(entry);
    };
  }

  /**
   * Tells whether anyone listens.
   *
   * @returns `true` while one is subscribed
   */
  has(): boolean {
    return this.set.size > 0;
  }

  /**
   * Calls every listener.
   */
  notify(): void {
    for (const listener of [...this.set]) {
      listener();
    }
  }
}

/**
 * What the state keeps for one scope of preferences.
 */
interface ScopeEntry {
  /** The project, or `null` for every project. */
  readonly projectId: string | null;
  /** The values by namespace, the changes not yet written applied. */
  namespaces: Map<string, PreferenceValues>;
  /** The listeners. */
  readonly listeners: Listeners;
  /** Whether a first read was started. */
  started: boolean;
  /** Numbers the reads, so only the newest one counts. */
  sequence: number;
  /** Whether the scope is a document's, whose preferences merge deep: a change sends only what it changed. */
  readonly deep: boolean;
  /** The changes waiting to be written, by namespace. */
  readonly pending: Map<string, Unwritten>;
  /** The changes sent and not yet answered, by namespace; kept in the browser with those waiting until answered. */
  readonly sending: Map<string, Unwritten>;
  /** Per namespace the number of the last read that had begun when its last write was answered. */
  readonly answered: Map<string, number>;
  /** The namespaces whose write was under way when the connection came back; sent again at once should it be lost. */
  readonly retry: Set<string>;
  /** Cancels the scheduled write, or `null`. */
  flushTimer: (() => void) | null;
  /** Whether the old working language was looked for already. */
  migrated: boolean;
}

/**
 * Changes of one namespace not yet written.
 */
interface Unwritten {
  /** The keys to set, `null` for those to remove; for a document a merge patch, deep. */
  readonly patch: Record<string, unknown>;
  /** The module that writes. */
  readonly module: string;
  /** When the oldest of the changes was made, by the state's clock. */
  readonly since: number;
}

/**
 * Tells whether a value is a JSON object.
 *
 * @param value - the value
 * @returns `true` for an object that is no array
 */
function isRecord(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Applies a merge patch to an object: `null` removes a key, and with `deep` an object merges into an object.
 *
 * @param target - the object
 * @param patch - the patch
 * @param deep - whether objects merge into objects, as for a document's preferences
 * @returns the result
 */
function merged(target: Readonly<Record<string, unknown>>, patch: Readonly<Record<string, unknown>>, deep: boolean): Record<string, unknown> {
  const next = new Map(Object.entries(target));
  for (const [key, value] of Object.entries(patch)) {
    const old = next.get(key);
    if (value === null) {
      next.delete(key);
    } else if (deep && isRecord(value) && isRecord(old)) {
      next.set(key, merged(old, value, true));
    } else {
      next.set(key, value);
    }
  }
  return Object.fromEntries(next);
}

/**
 * Returns one patch that does what two do one after the other.
 *
 * @param first - the earlier patch
 * @param second - the later patch
 * @param deep - whether the patches merge deep
 * @returns the patch
 */
function combined(first: Readonly<Record<string, unknown>>, second: Readonly<Record<string, unknown>>, deep: boolean): Record<string, unknown> {
  const next = new Map(Object.entries(first));
  for (const [key, value] of Object.entries(second)) {
    const old = next.get(key);
    next.set(key, deep && isRecord(value) && isRecord(old) ? combined(old, value, true) : value);
  }
  return Object.fromEntries(next);
}

/**
 * Returns the merge patch that turns one value into another, so only what changed is written.
 *
 * @param before - the value now
 * @param after - the value wanted, `null` to remove it
 * @returns the patch value: an object of what changed when both are objects, else `after`
 */
function difference(before: unknown, after: unknown): unknown {
  if (!isRecord(before) || !isRecord(after)) {
    return after;
  }
  const out: Record<string, unknown> = {};
  for (const key of Object.keys(before)) {
    if (!(key in after)) {
      out[key] = null;
    }
  }
  for (const [key, value] of Object.entries(after)) {
    if (JSON.stringify(before[key]) !== JSON.stringify(value)) {
      out[key] = value === null ? null : difference(before[key], value);
    }
  }
  return out;
}

/**
 * Tells whether a request failed because the server refused the change rather than being unreachable.
 *
 * @param error - what the request rejected with
 * @returns `true` for a status from 400 up, except while the person has legal documents to agree to first: such a
 *          change waits and is written once they did
 */
function refused(error: unknown): boolean {
  if (typeof error !== "object" || error === null || !("status" in error) || typeof error.status !== "number") {
    return false;
  }
  const type = "type" in error && typeof error.type === "string" ? error.type : null;
  return error.status >= 400 && !isLegalAgreementRequired(error.status, type);
}

/**
 * Tells whether two value objects hold the same JSON.
 *
 * @param left - one
 * @param right - the other
 * @returns `true` when they serialize alike
 */
function same(left: PreferenceValues | undefined, right: PreferenceValues | undefined): boolean {
  return JSON.stringify(left ?? NO_VALUES) === JSON.stringify(right ?? NO_VALUES);
}

/**
 * Applies a patch to values.
 *
 * @param values - the values
 * @param patch - the keys to set, `null` for those to remove
 * @param deep - whether objects merge into objects, as for a document's preferences
 * @returns the frozen result
 */
function applied(values: PreferenceValues, patch: Readonly<Record<string, unknown>>, deep = false): PreferenceValues {
  return Object.freeze(merged(values, patch, deep));
}

/**
 * Returns the storage key of the old working language, which the browser kept before profiles existed.
 *
 * @param username - the login name
 * @param projectId - the project
 * @returns the key
 */
export function oldWorkingLanguageKey(username: string, projectId: string): string {
  return `parison.workingLanguage.${encodeURIComponent(username)}.${encodeURIComponent(projectId)}`;
}

/**
 * Returns the storage key of a scope's cached preferences.
 *
 * @param username - the login name
 * @param projectId - the project, `null` for every project, or a document's scope from `documentPreferenceScope`
 * @returns the key
 */
export function preferenceCacheKey(username: string, projectId: string | null): string {
  return `parison.preferences.${encodeURIComponent(username)}.${projectId === null ? "*" : encodeURIComponent(projectId)}`;
}

/**
 * Returns the storage key of a scope's changes not yet written: those waiting and those sent but not answered, so a
 * reload before the server answered writes them again rather than losing them.
 *
 * @param username - the login name
 * @param projectId - the scope: a project, `null` for every project, or a document's scope
 * @returns the key
 */
export function pendingPreferenceKey(username: string, projectId: string | null): string {
  return `parison.preferences.pending.${encodeURIComponent(username)}.${projectId === null ? "*" : encodeURIComponent(projectId)}`;
}

/**
 * Creates the profile state.
 *
 * @remarks
 * - Preferences: a change applies at once, lands in the browser cache and is written after {@link PREFERENCE_WRITE_DELAY_MS},
 *   several changes of a namespace in one request. The server's answer replaces the namespace unless newer changes
 *   wait. A refusal (such as 413 over the size limit) is reported, and the scope is read again, so the stored value
 *   comes back; an unreachable server keeps the change waiting until the connection is back or the window regains
 *   focus. Other tabs hear of a write on a channel and read the scope again; another device's changes arrive when the
 *   window regains focus. An answer to a read that began before the last write was answered never replaces it.
 * - The working language is the shell preference `language` of the project. On the first read of a project the old
 *   browser key is moved into the profile once, when the profile has none, and removed.
 * - Resume points: the latest per project is written, at most every {@link RESUME_INTERVAL_MS}.
 *
 * @param dependencies - what the state talks to
 * @returns the state
 */
export function createProfileState(dependencies: ProfileStateDependencies): ProfileState {
  let username = "";
  let generation = 0;
  const scopes = new Map<string, ScopeEntry>();
  const intents = new Map<string, ViewIntent | null>();
  const intentListeners = new Map<string, Listeners>();
  const languages = new Map<string, { state: ProjectLanguagesState; readonly listeners: Listeners; started: boolean; sequence: number }>();
  const resumes = new Map<
    string,
    { point: StoredResumePoint | null; written: StoredResumePoint | null; lastWrite: number; timer: (() => void) | null }
  >();
  let channel: HostChannel | null = null;
  let stopChannel: (() => void) | null = null;

  const scopeKey = (projectId: string | null): string => (projectId === null ? "*" : `p:${projectId}`);

  const readCache = (projectId: string | null): Map<string, PreferenceValues> => {
    const namespaces = new Map<string, PreferenceValues>();
    try {
      const text = dependencies.storage()?.getItem(preferenceCacheKey(username, projectId)) ?? null;
      const parsed: unknown = text === null ? null : JSON.parse(text);
      if (typeof parsed === "object" && parsed !== null && !Array.isArray(parsed)) {
        for (const [namespace, values] of Object.entries(parsed)) {
          if (typeof values === "object" && values !== null && !Array.isArray(values)) {
            namespaces.set(namespace, Object.freeze({ ...(values as Record<string, unknown>) }));
          }
        }
      }
    } catch {
      // A blocked storage or a broken cache starts empty; the server fills it.
    }
    return namespaces;
  };

  const writeCache = (entry: ScopeEntry): void => {
    try {
      const storage = dependencies.storage();
      storage?.setItem(preferenceCacheKey(username, entry.projectId), JSON.stringify(Object.fromEntries(entry.namespaces)));
      const unwritten: Record<string, Unwritten> = {};
      for (const [namespace, sent] of entry.sending) {
        unwritten[namespace] = sent;
      }
      for (const [namespace, waiting] of entry.pending) {
        const sent = unwritten[namespace];
        unwritten[namespace] = sent === undefined ? waiting : together(entry, sent, waiting);
      }
      if (Object.keys(unwritten).length === 0) {
        storage?.removeItem(pendingPreferenceKey(username, entry.projectId));
      } else {
        storage?.setItem(pendingPreferenceKey(username, entry.projectId), JSON.stringify(unwritten));
      }
    } catch {
      // Without storage the cache lives for this page only.
    }
  };

  const readPending = (projectId: string | null): Map<string, Unwritten> => {
    const pending = new Map<string, Unwritten>();
    try {
      const storage = dependencies.storage();
      const key = pendingPreferenceKey(username, projectId);
      const text = storage?.getItem(key) ?? null;
      const parsed: unknown = text === null ? null : JSON.parse(text);
      const now = dependencies.clock.now();
      let dropped = false;
      if (isRecord(parsed)) {
        for (const [namespace, raw] of Object.entries(parsed)) {
          const { patch, module, since } = (raw ?? {}) as { patch?: unknown; module?: unknown; since?: unknown };
          // A change older than the limit, or of no known age, is dropped: what was decided since wins.
          if (isRecord(patch) && typeof module === "string" && typeof since === "number" && now - since <= PENDING_PREFERENCE_MAX_AGE_MS) {
            pending.set(namespace, { patch: { ...patch }, module, since });
          } else {
            dropped = true;
          }
        }
      }
      if (dropped && pending.size === 0) {
        storage?.removeItem(key);
      } else if (dropped) {
        storage?.setItem(key, JSON.stringify(Object.fromEntries(pending)));
      }
    } catch {
      // A blocked storage or a broken entry has nothing waiting.
    }
    return pending;
  };

  const together = (entry: ScopeEntry, first: Unwritten, second: Unwritten): Unwritten => ({
    patch: combined(first.patch, second.patch, entry.deep),
    module: second.module,
    since: Math.min(first.since, second.since),
  });

  const scheduleFlush = (entry: ScopeEntry): void => {
    entry.flushTimer ??= dependencies.clock.schedule(() => {
      entry.flushTimer = null;
      flush(entry);
    }, PREFERENCE_WRITE_DELAY_MS);
  };

  const openChannel = (): void => {
    if (channel !== null) {
      return;
    }
    channel = dependencies.channel(PREFERENCE_CHANNEL);
    stopChannel =
      channel?.subscribe((message) => {
        if (typeof message !== "object" || message === null) {
          return;
        }
        const { user, scope } = message as { user?: unknown; scope?: unknown };
        const entry = typeof scope === "string" ? scopes.get(scope) : undefined;
        if (user === username && entry !== undefined && entry.started) {
          load(entry);
        }
      }) ?? null;
  };

  const entryOf = (projectId: string | null): ScopeEntry => {
    const key = scopeKey(projectId);
    let entry = scopes.get(key);
    if (entry === undefined) {
      entry = {
        projectId,
        namespaces: readCache(projectId),
        listeners: new Listeners(),
        started: false,
        sequence: 0,
        deep: readDocumentPreferenceScope(projectId) !== null,
        pending: readPending(projectId),
        sending: new Map(),
        answered: new Map(),
        retry: new Set(),
        flushTimer: null,
        migrated: false,
      };
      scopes.set(key, entry);
      // Changes an earlier page made and could not write are written now; the cache already shows them.
      if (entry.pending.size > 0) {
        for (const [namespace, waiting] of entry.pending) {
          entry.namespaces.set(namespace, applied(entry.namespaces.get(namespace) ?? NO_VALUES, waiting.patch, entry.deep));
        }
        scheduleFlush(entry);
      }
    }
    return entry;
  };

  const migrate = (entry: ScopeEntry): void => {
    if (entry.migrated || entry.projectId === null || readDocumentPreferenceScope(entry.projectId) !== null) {
      return;
    }
    entry.migrated = true;
    try {
      const storage = dependencies.storage();
      const key = oldWorkingLanguageKey(username, entry.projectId);
      const old = storage?.getItem(key) ?? null;
      if (old === null) {
        return;
      }
      storage?.removeItem(key);
      if (entry.namespaces.get(SHELL_NAMESPACE)?.[LANGUAGE_KEY] === undefined && LANGUAGE_TAG.test(old)) {
        set(entry.projectId, SHELL_NAMESPACE, LANGUAGE_KEY, old, null);
      }
    } catch {
      // A blocked storage has nothing to move.
    }
  };

  const load = (entry: ScopeEntry): void => {
    entry.started = true;
    entry.sequence += 1;
    const asked = entry.sequence;
    const askedGeneration = generation;
    dependencies.requests.loadPreferences(entry.projectId).then(
      (server) => {
        if (asked !== entry.sequence || askedGeneration !== generation) {
          return;
        }
        const next = new Map<string, PreferenceValues>();
        for (const [namespace, values] of Object.entries(server)) {
          next.set(namespace, Object.freeze({ ...values }));
        }
        // An answer read before a change was written never replaces it: what is sent and what waits stay on top.
        for (const changes of [entry.sending, entry.pending]) {
          for (const [namespace, waiting] of changes) {
            next.set(namespace, applied(next.get(namespace) ?? NO_VALUES, waiting.patch, entry.deep));
          }
        }
        // A write answered since the read began: the answer to the write is the newer one, and what others changed
        // meanwhile is read once more.
        let outdated = false;
        for (const [namespace, begun] of entry.answered) {
          const current = entry.namespaces.get(namespace);
          if (begun >= asked && current !== undefined) {
            next.set(namespace, current);
            outdated = true;
          }
        }
        let changed = next.size !== entry.namespaces.size;
        for (const [namespace, values] of next) {
          const current = entry.namespaces.get(namespace);
          if (same(current, values) && current !== undefined) {
            next.set(namespace, current);
          } else {
            changed = true;
          }
        }
        entry.namespaces = next;
        writeCache(entry);
        migrate(entry);
        if (changed) {
          entry.listeners.notify();
        }
        if (outdated) {
          load(entry);
        }
      },
      () => {
        // Offline: the cached values stay; they are read again on the next focus or once the connection is back.
        if (asked === entry.sequence && askedGeneration === generation) {
          migrate(entry);
        }
      },
    );
  };

  const flush = (entry: ScopeEntry, keepalive = false): void => {
    entry.flushTimer?.();
    entry.flushTimer = null;
    const askedGeneration = generation;
    for (const [namespace, waiting] of [...entry.pending]) {
      // One write of a namespace at a time: a second one could overtake the first, and the older value would win.
      // What waits goes out when the one on its way is answered.
      if (entry.sending.has(namespace)) {
        continue;
      }
      entry.pending.delete(namespace);
      const sending = waiting;
      entry.sending.set(namespace, sending);
      // How long ago the change was made, said when it is late, so it never undoes a newer change of the same setting.
      const age = dependencies.clock.now() - waiting.since;
      writeCache(entry);
      const done = (): void => {
        if (entry.sending.get(namespace) === sending) {
          entry.sending.delete(namespace);
        }
      };
      const options = { ...(keepalive ? { keepalive: true } : {}), ...(age > LATE_WRITE_MS ? { age } : {}) };
      dependencies.requests.patchPreferences(entry.projectId, namespace, waiting.patch, waiting.module, Object.keys(options).length === 0 ? undefined : options).then(
        (values) => {
          if (askedGeneration !== generation) {
            return;
          }
          done();
          entry.answered.set(namespace, entry.sequence);
          entry.retry.delete(namespace);
          if (entry.pending.has(namespace)) {
            writeCache(entry);
            flush(entry);
            return;
          }
          const stored = Object.freeze({ ...values });
          if (!same(entry.namespaces.get(namespace), stored)) {
            entry.namespaces.set(namespace, stored);
            entry.listeners.notify();
          }
          writeCache(entry);
          channel?.postMessage({ user: username, scope: scopeKey(entry.projectId) });
        },
        (error: unknown) => {
          if (askedGeneration !== generation) {
            return;
          }
          done();
          const again = entry.retry.delete(namespace);
          if (refused(error)) {
            writeCache(entry);
            dependencies.preferencesRefused(namespace, error);
            load(entry);
            if (entry.pending.has(namespace)) {
              flush(entry);
            }
            return;
          }
          const newer = entry.pending.get(namespace);
          entry.pending.set(namespace, newer === undefined ? waiting : together(entry, waiting, newer));
          writeCache(entry);
          if (again) {
            flush(entry);
          }
        },
      );
    }
  };

  const set = (projectId: string | null, namespace: string, key: string, value: unknown, module: string | null): void => {
    openChannel();
    const entry = entryOf(projectId);
    const sent = value === undefined ? null : value;
    const current = entry.namespaces.get(namespace) ?? NO_VALUES;
    // A document's preferences are written as what changed, so changes of different settings from two devices merge.
    const change = { [key]: entry.deep ? difference(current[key], sent) : sent };
    const next = applied(current, change, entry.deep);
    if (same(current, next)) {
      return;
    }
    entry.namespaces.set(namespace, next);
    const waiting = entry.pending.get(namespace);
    const now: Unwritten = { patch: change, module: module ?? namespace, since: dependencies.clock.now() };
    entry.pending.set(namespace, waiting === undefined ? now : together(entry, waiting, now));
    writeCache(entry);
    scheduleFlush(entry);
    entry.listeners.notify();
  };

  const workingLanguage = (projectId: string): WorkingLanguage => {
    const value = entryOf(projectId).namespaces.get(SHELL_NAMESPACE)?.[LANGUAGE_KEY];
    return typeof value === "string" && LANGUAGE_TAG.test(value) ? value : null;
  };

  const languagesOf = (projectId: string) => {
    let entry = languages.get(projectId);
    if (entry === undefined) {
      entry = { state: LOADING_LANGUAGES, listeners: new Listeners(), started: false, sequence: 0 };
      languages.set(projectId, entry);
    }
    return entry;
  };

  const loadLanguages = (projectId: string): void => {
    const entry = languagesOf(projectId);
    entry.started = true;
    entry.sequence += 1;
    const asked = entry.sequence;
    const askedGeneration = generation;
    const settle = (next: ProjectLanguagesState): void => {
      if (asked !== entry.sequence || askedGeneration !== generation) {
        return;
      }
      if (next.status === entry.state.status && JSON.stringify(next.languages) === JSON.stringify(entry.state.languages)) {
        return;
      }
      entry.state = Object.freeze(next);
      entry.listeners.notify();
    };
    dependencies.requests.loadLanguages(projectId).then(
      (loaded) => settle({ status: "ready", languages: Object.freeze({ source: loaded.source, languages: Object.freeze([...loaded.languages]) }) }),
      () => settle({ status: "error", languages: entry.state.languages }),
    );
  };

  const writeResume = (projectId: string): void => {
    const entry = resumes.get(projectId);
    if (entry === undefined || entry.point === null) {
      return;
    }
    const point = entry.point;
    entry.point = null;
    entry.written = point;
    entry.lastWrite = dependencies.clock.now();
    dependencies.requests.putResumePoint(projectId, point).catch(() => {
      // A lost resume point costs only "Continue"; the next report writes again.
    });
  };

  return {
    preferences: (projectId, namespace) => entryOf(projectId).namespaces.get(namespace) ?? NO_VALUES,
    subscribePreferences(projectId, listener) {
      openChannel();
      const entry = entryOf(projectId);
      const stop = entry.listeners.add(listener);
      if (!entry.started) {
        load(entry);
      }
      return stop;
    },
    setPreference: set,
    workingLanguage,
    subscribeWorkingLanguage(projectId, listener) {
      openChannel();
      const entry = entryOf(projectId);
      let last = workingLanguage(projectId);
      const stop = entry.listeners.add(() => {
        const next = workingLanguage(projectId);
        if (next !== last) {
          last = next;
          listener();
        }
      });
      if (!entry.started) {
        load(entry);
      }
      return stop;
    },
    setWorkingLanguage(projectId, language) {
      const next = language !== null && LANGUAGE_TAG.test(language) ? language : undefined;
      set(projectId, SHELL_NAMESPACE, LANGUAGE_KEY, next, null);
    },
    viewIntent: (documentId) => intents.get(documentId) ?? null,
    subscribeViewIntent(documentId, listener) {
      let listeners = intentListeners.get(documentId);
      if (listeners === undefined) {
        listeners = new Listeners();
        intentListeners.set(documentId, listeners);
      }
      return listeners.add(listener);
    },
    openDocument(documentId, intent) {
      intents.set(documentId, intent === null ? null : Object.freeze({ ...intent }));
      intentListeners.get(documentId)?.notify();
      dependencies.openDocument(documentId);
    },
    reportResumePoint(projectId, documentId, module, point) {
      if (point === null) {
        return;
      }
      let entry = resumes.get(projectId);
      if (entry === undefined) {
        entry = { point: null, written: null, lastWrite: Number.NEGATIVE_INFINITY, timer: null };
        resumes.set(projectId, entry);
      }
      entry.point = {
        module,
        document: documentId,
        label: { key: point.label.key, ...(point.label.values === undefined ? {} : { values: { ...point.label.values } }) },
        intent: { ...point.intent },
      };
      const wait = entry.lastWrite + RESUME_INTERVAL_MS - dependencies.clock.now();
      if (wait <= 0) {
        writeResume(projectId);
      } else if (entry.timer === null) {
        const pending = entry;
        pending.timer = dependencies.clock.schedule(() => {
          pending.timer = null;
          writeResume(projectId);
        }, wait);
      }
    },
    latestResume(projectId) {
      const entry = resumes.get(projectId);
      return entry === undefined ? null : (entry.point ?? entry.written);
    },
    projectLanguages: (projectId) => languages.get(projectId)?.state ?? LOADING_LANGUAGES,
    subscribeProjectLanguages(projectId, listener) {
      const entry = languagesOf(projectId);
      const stop = entry.listeners.add(listener);
      if (!entry.started) {
        loadLanguages(projectId);
      }
      return stop;
    },
    refreshProjectLanguages: loadLanguages,
    setUser(next) {
      if (next === username) {
        return;
      }
      // What the person before could not write stays theirs: it is dropped, never written for another.
      try {
        const storage = dependencies.storage();
        const prefix = `parison.preferences.pending.${encodeURIComponent(username)}.`;
        const keys: string[] = [];
        for (let index = 0; username !== "" && storage !== null && storage !== undefined && index < storage.length; index++) {
          const key = storage.key(index);
          if (key?.startsWith(prefix) === true) {
            keys.push(key);
          }
        }
        keys.forEach((key) => storage?.removeItem(key));
      } catch {
        // A blocked storage keeps nothing to drop.
      }
      username = next;
      generation += 1;
      for (const entry of scopes.values()) {
        entry.flushTimer?.();
        entry.flushTimer = null;
        entry.pending.clear();
        entry.sending.clear();
        entry.answered.clear();
        entry.retry.clear();
        entry.namespaces = readCache(entry.projectId);
        for (const [namespace, waiting] of readPending(entry.projectId)) {
          entry.pending.set(namespace, waiting);
          entry.namespaces.set(namespace, applied(entry.namespaces.get(namespace) ?? NO_VALUES, waiting.patch, entry.deep));
        }
        if (entry.pending.size > 0) {
          scheduleFlush(entry);
        }
        entry.started = false;
        entry.migrated = false;
        entry.sequence += 1;
        if (entry.listeners.has()) {
          load(entry);
        }
        entry.listeners.notify();
      }
      for (const entry of resumes.values()) {
        entry.timer?.();
      }
      resumes.clear();
      intents.clear();
      for (const [projectId, entry] of languages) {
        entry.state = LOADING_LANGUAGES;
        entry.started = false;
        if (entry.listeners.has()) {
          loadLanguages(projectId);
        }
        entry.listeners.notify();
      }
    },
    focus() {
      for (const entry of scopes.values()) {
        // A write sent before the connection was back may still be lost, and no other signal would follow.
        for (const namespace of entry.sending.keys()) {
          entry.retry.add(namespace);
        }
        if (entry.pending.size > 0) {
          flush(entry);
        }
        if (entry.started && entry.listeners.has()) {
          load(entry);
        }
      }
      for (const [projectId, entry] of languages) {
        if (entry.listeners.has()) {
          loadLanguages(projectId);
        }
      }
    },
    hidden() {
      for (const entry of scopes.values()) {
        if (entry.pending.size > 0) {
          flush(entry, true);
        }
      }
    },
    dispose() {
      for (const entry of scopes.values()) {
        entry.flushTimer?.();
        entry.flushTimer = null;
      }
      for (const entry of resumes.values()) {
        entry.timer?.();
        entry.timer = null;
      }
      stopChannel?.();
      channel?.close();
      channel = null;
    },
  };
}
