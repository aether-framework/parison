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
 * The shell's module runtime: one module loader and one update watcher for the page's whole life, and the bridge and
 * document store registry of the signed-in user, wired to the browser, the shell's strings, its caches and its session.
 *
 * @remarks
 * The runtime outlives the editor frame on purpose: a session that expires sends the user to the login page, and the
 * stores with their unsaved changes wait in memory until the user is back and {@link resumeDocuments} continues them.
 * When another user signs in, the previous user's stores are closed with their changes in that user's backups, and a
 * new bridge and registry take over.
 *
 * @packageDocumentation
 */

import { readDocumentPreferenceScope, SDK_VERSION, type CatalogsByLanguage, type ThemeState } from "@parison/module-sdk";
import {
  BACKUP_KEY_PREFIX,
  clearSavedWrites,
  PART_BACKUP_KEY_PREFIX,
  unsentLiveWork,
  createDocumentStoreRegistry,
  forgetPersonalEntries,
  waitingPersonalKeys,
  type DocumentRead,
  type DocumentStore,
  type DocumentStoreRegistry,
  type DocumentSummaryView,
  type HostActivity,
  type HostChannel,
  type HostLocks,
} from "@parison/module-sdk/host";
import type { ConfirmRequest, DocumentTypeRef, ShellPlace } from "@parison/module-sdk";
import { UI_NAMESPACE, toastStore, uiMessages } from "@parison/ui/shell";
import { useState as shellUseState } from "react";
import { jsx as shellJsx } from "react/jsx-runtime";

import { csrfToken, requestWriter, signalUnauthorized } from "@/api/client";
import { getDocuments, getModules, getProject, getSystem, keys } from "@/api/parison";
import { getDocumentPreferences, getLanguages, getPersonPreferences, getProfile, patchPreferences, profileKeys, putResumePoint, type ProjectProfile } from "@/api/profile";
import type { DocumentSummary, SystemInfo } from "@/api/types";
import i18next from "@/i18n/i18n";
import { invalidate, peekResource, watchResource, whenResourcesClear } from "@/data/resource";
import { moduleName } from "@/lib/moduleNames";
import { isDark, subscribeTheme } from "@/lib/theme";
import { createShellBridge, type MessageRegistry, type Observed, type PersonActivitySource, type ShellBridge } from "@/modules/bridge/bridge";
import { rereadPreferencesWhenBack } from "@/modules/bridge/reconnect";
import { createShellAssets } from "@/modules/bridge/assets";
import { createShellComments } from "@/modules/bridge/comments";
import { createPersonGuard, guardRequests } from "@/modules/bridge/personGuard";
import { createShellSuggestions, SERVER_SUGGESTIONS } from "@/modules/bridge/suggestions";
import { createSuggestionInbox, SERVER_INBOX, type SuggestionInbox } from "@/editor/suggestions/inbox";
import { forwardSuggestionsChanged, refreshSuggestionsOnReconnect } from "@/editor/suggestions/live";
import { createShellProblems, refreshProblemsOnLanguage, refreshProblemsWhenBack } from "@/editor/problems/shell";
import type { ProblemStore } from "@/editor/problems/store";
import { getEffectiveAccess } from "@/api/access";
import { createShellLive } from "@/modules/bridge/live";
import { createModuleLoader, type ModuleLoader } from "@/modules/runtime/loader";
import { createDocumentProtocol, type DocumentProtocol, type ProtocolMessages } from "@/modules/runtime/protocol";
import { createUpdateWatcher, markUpdateReload, takeUpdateReload, type ServerUpdate, type UpdateWatcher } from "@/modules/runtime/updates";
import { forgetTexts, lastSignOutOf, unsavedTextsInAllTabs } from "@/session/keptText";
import { moduleStorage } from "@/session/moduleTexts";

/** The document view contract versions this shell mounts. */
export const DOCUMENT_VIEW_CONTRACTS: readonly number[] = [1];

/** How long the shell waits after a save before it reads the project's document list again. */
const LIST_REFRESH_DELAY_MS = 3_000;

/**
 * Listens for focus and visibility changes of the window.
 *
 * @param listener - called with each change
 * @returns a function that stops listening
 */
function windowActivity(listener: (activity: HostActivity) => void): () => void {
  const focus = (): void => listener("focus");
  const visibility = (): void => listener(document.visibilityState === "hidden" ? "hidden" : "visible");
  const leaving = (): void => listener("hidden");
  window.addEventListener("focus", focus);
  document.addEventListener("visibilitychange", visibility);
  window.addEventListener("pagehide", leaving);
  return () => {
    window.removeEventListener("focus", focus);
    document.removeEventListener("visibilitychange", visibility);
    window.removeEventListener("pagehide", leaving);
  };
}

/**
 * The shell's strings registry over its i18next instance: each namespace a resource bundle per language.
 */
const i18nMessages: MessageRegistry = {
  register(namespace, catalogs) {
    for (const language of Object.keys(i18next.store.data)) {
      if (i18next.hasResourceBundle(language, namespace)) {
        i18next.removeResourceBundle(language, namespace);
      }
    }
    for (const [language, catalog] of Object.entries(catalogs)) {
      i18next.addResourceBundle(language, namespace, catalog, true, true);
    }
  },
  translate(namespace, key, values, language) {
    return i18next.getFixedT(language, namespace)(key, { ...values, lng: language, ns: namespace, defaultValue: key });
  },
};

/** The interface language, followed through i18next. */
const languageSource: Observed<string> = {
  get: () => i18next.resolvedLanguage ?? i18next.language,
  subscribe(listener) {
    i18next.on("languageChanged", listener);
    return () => i18next.off("languageChanged", listener);
  },
};

/**
 * Reads the look the user asked for.
 *
 * @returns the theme
 */
function readTheme(): ThemeState {
  const matches = (query: string): boolean => typeof window.matchMedia === "function" && window.matchMedia(query).matches;
  return {
    scheme: isDark() ? "dark" : "light",
    reducedMotion: matches("(prefers-reduced-motion: reduce)"),
    reducedTransparency: matches("(prefers-reduced-transparency: reduce)"),
  };
}

/** The theme last read, so the same object comes back until something changes. */
let theme: ThemeState | null = null;

/** The look the user asked for, followed through the shell's theme and the media queries. */
const themeSource: Observed<ThemeState> = {
  get() {
    const next = readTheme();
    if (theme === null || theme.scheme !== next.scheme || theme.reducedMotion !== next.reducedMotion
      || theme.reducedTransparency !== next.reducedTransparency) {
      theme = next;
    }
    return theme;
  },
  subscribe(listener) {
    const stopTheme = subscribeTheme(listener);
    const queries = ["(prefers-reduced-motion: reduce)", "(prefers-reduced-transparency: reduce)"]
      .filter(() => typeof window.matchMedia === "function")
      .map((query) => window.matchMedia(query));
    for (const query of queries) {
      query.addEventListener("change", listener);
    }
    return () => {
      stopTheme();
      for (const query of queries) {
        query.removeEventListener("change", listener);
      }
    };
  },
};

/**
 * Opens a `BroadcastChannel` as the stores' tab channel.
 *
 * @param name - the channel's name
 * @returns the channel, or `null` when the browser has none
 */
function broadcastChannel(name: string): HostChannel | null {
  if (typeof BroadcastChannel !== "function") {
    return null;
  }
  const channel = new BroadcastChannel(name);
  return {
    postMessage: (message) => channel.postMessage(message),
    subscribe(listener) {
      const handle = (event: MessageEvent): void => listener(event.data);
      channel.addEventListener("message", handle);
      return () => channel.removeEventListener("message", handle);
    },
    close: () => channel.close(),
  };
}

/**
 * Returns the browser's Web Locks, which the stores hold while their tab owns a document.
 *
 * @returns the locks, or `null` when the browser has none
 */
function browserLocks(): HostLocks | null {
  return typeof navigator !== "undefined" && "locks" in navigator && navigator.locks !== undefined ? navigator.locks : null;
}

/**
 * Returns a browser storage, or `null` when it is blocked.
 *
 * @param kind - which storage
 * @returns the storage
 */
function browserStorage(kind: "localStorage" | "sessionStorage"): Storage | null {
  try {
    return window[kind];
  } catch {
    return null;
  }
}

/**
 * Inserts a module's stylesheets, replacing the ones inserted for it before, and waits for them.
 *
 * @remarks
 * A stylesheet that loaded before is kept and not requested again. When one fails, every link this call inserted is
 * removed again, so a retry requests them afresh instead of finding a failed link.
 *
 * @param moduleId - the module id
 * @param urls - the stylesheets
 * @returns a promise that rejects when one could not be loaded
 */
async function loadStyles(moduleId: string, urls: readonly string[]): Promise<void> {
  const previous = [...document.head.querySelectorAll<HTMLLinkElement>("link[data-parison-module]")]
    .filter((link) => link.dataset.parisonModule === moduleId);
  const kept = new Set<HTMLLinkElement>();
  const inserted: HTMLLinkElement[] = [];
  const loads = urls.map((url) => new Promise<void>((resolve, reject) => {
    const existing = previous.find((link) => link.getAttribute("href") === url && link.dataset.parisonLoaded === "true");
    if (existing !== undefined) {
      kept.add(existing);
      resolve();
      return;
    }
    const link = document.createElement("link");
    link.rel = "stylesheet";
    link.href = url;
    link.dataset.parisonModule = moduleId;
    link.addEventListener("load", () => {
      link.dataset.parisonLoaded = "true";
      resolve();
    }, { once: true });
    link.addEventListener("error", () => reject(new Error(`The stylesheet ${url} could not be loaded.`)), { once: true });
    inserted.push(link);
    document.head.append(link);
  }));
  try {
    await Promise.all(loads);
  } catch (error) {
    for (const link of inserted) {
      link.remove();
    }
    throw error;
  }
  for (const link of previous) {
    if (!kept.has(link)) {
      link.remove();
    }
  }
}

/** The sentences of document problems the server did not explain, in the interface language. */
const protocolMessages: ProtocolMessages = {
  network: () => i18next.t("moduleView.network"),
  malformed: () => i18next.t("moduleView.malformed"),
  status(status) {
    if (status === 413) {
      return i18next.t("moduleView.tooLarge");
    }
    if (status === 429) {
      return i18next.t("moduleView.tooMany");
    }
    return i18next.t("moduleView.serverStatus", { status });
  },
};

/**
 * The shell's module runtime.
 *
 * @remarks
 * `bridge` and `registry` belong to the signed-in user and are replaced when another user signs in; read them from
 * {@link moduleRuntime} each time rather than keeping them.
 */
export interface ModuleRuntime {
  /** The bridge of the signed-in user. */
  readonly bridge: ShellBridge;
  /** The registry of the open documents' stores. */
  readonly registry: DocumentStoreRegistry;
  /** The loader of module UIs. */
  readonly loader: ModuleLoader;
  /** The watcher of the server's version and modules, which tells an update from a plain restart. */
  readonly updates: UpdateWatcher;
}

/** The runtime, once created. */
let runtime: ModuleRuntime | null = null;

/** Counts the bridges the runtime made, so the host can mount its tree afresh with a new one. */
let generation = 0;

/** The server's description read when the page loaded, once {@link readSystemBaseline} started it. */
let systemRead: Promise<SystemInfo | null> | null = null;

/** The project of each document the shell holds open, for the caches a save refreshes. */
const projectOf = new Map<string, string>();

/** Stops the automatic restoring of each open document's backups. */
const restoring = new Map<string, () => void>();

/** Lets go of each open document on the live channel, where holding it tells others the person has it open. */
const liveHolds = new Map<string, () => void>();

/** Every catalog registered through a bridge, so a new bridge knows them too. */
const catalogs = new Map<string, CatalogsByLanguage>();

/** Who hears that a document opened or closed, or that the server was updated. */
const listeners = new Set<() => void>();

/** Whether a notification of the listeners is queued. */
let notifyQueued = false;

/** What changed when Parison or a module was updated since the page loaded, or `null` while nothing was. */
let update: ServerUpdate | null = null;

/** Whether this page was loaded by a reload the shell started for an update. */
let reloadedForUpdate = false;

/** Whether the page is reloading on purpose, after the backups were written. */
let reloading = false;

/** Opens a document of the project on screen, as the editor registered it; `null` while no project is open. */
let documentOpener: ((documentId: string) => void) | null = null;

/**
 * Registers how a view's link opens a document, for the project the editor shows.
 *
 * @remarks
 * The project editor registers its navigation while it is mounted, so `openDocument` from a module view opens the
 * document in the project on screen.
 *
 * @param open - opens a document by its id
 * @returns a function that unregisters it, if it is still the registered one
 */
export function registerDocumentOpener(open: (documentId: string) => void): () => void {
  documentOpener = open;
  return () => {
    if (documentOpener === open) {
      documentOpener = null;
    }
  };
}

/** Opens a page of the project on screen, as the editor registered it; `null` while no project is open. */
let placeOpener: ((place: ShellPlace) => void) | null = null;

/**
 * Registers how a view's link opens a page of the shell, such as the Languages page, for the project the editor
 * shows.
 *
 * @param open - opens a page by its name
 * @returns a function that unregisters it, if it is still the registered one
 */
export function registerPlaceOpener(open: (place: ShellPlace) => void): () => void {
  placeOpener = open;
  return () => {
    if (placeOpener === open) {
      placeOpener = null;
    }
  };
}

/** The pending refresh of each project's document list, by project. */
const listRefresh = new Map<string, ReturnType<typeof setTimeout>>();

/**
 * Tells the listeners, in a microtask, that the set of open documents or the update state changed.
 *
 * @remarks
 * Documents are opened while views render; telling the listeners at once would update other components during that
 * render. Changes in one task are told once.
 */
function notify(): void {
  if (notifyQueued) {
    return;
  }
  notifyQueued = true;
  queueMicrotask(() => {
    notifyQueued = false;
    for (const listener of [...listeners]) {
      listener();
    }
  });
}

/**
 * Takes a save into the shell's caches: the document list and the recent documents are read again shortly after.
 *
 * @param summary - the saved document's summary
 */
function documentSaved(summary: DocumentSummaryView): void {
  const projectId = projectOf.get(summary.id);
  if (projectId === undefined) {
    return;
  }
  // A new version can make suggestions stale whose base it changed: a view that shows them reads them again.
  shellSuggestions.refresh(projectId, summary.id);
  // A store starts the server's checks: the problem lists someone looks at follow them.
  shellProblems.stored(projectId, summary.id);
  if (!listRefresh.has(projectId)) {
    listRefresh.set(projectId, setTimeout(() => {
      listRefresh.delete(projectId);
      invalidate(keys.documents(projectId));
      invalidate(keys.recentDocuments);
    }, LIST_REFRESH_DELAY_MS));
  }
}

/** The suggestions of the documents views show, made anew with each user's bridge. */
let shellSuggestions = createShellSuggestions();

/** The projects' inboxes of suggestions, made anew with each user's bridge. */
let inbox: SuggestionInbox = createSuggestionInbox();

/**
 * Returns the signed-in user's inbox of suggestions, where the changes agents proposed in a project wait.
 *
 * @returns the inbox
 */
export function suggestionInbox(): SuggestionInbox {
  moduleRuntime();
  return inbox;
}

/** The problem lists of the project and its documents, made anew with each user's bridge. */
let shellProblems: ProblemStore = createShellProblems();

/** Stops the previous user's problem lists from reading again on focus and reconnect. */
let stopProblemRefresh: (() => void) | null = null;

/**
 * Returns the signed-in user's problem lists: what the server found wrong in the documents they see.
 *
 * @returns the lists
 */
export function problemLists(): ProblemStore {
  moduleRuntime();
  return shellProblems;
}

/**
 * Makes the suggestions of a new user's bridge: the documents' and the projects' inboxes, each telling the other of
 * decisions made in it, so both show the same at once.
 *
 * @param allow - throws while the user is not at the browser
 */
function createUserSuggestions(allow: () => void): void {
  const documents = createShellSuggestions(guardRequests(SERVER_SUGGESTIONS, allow), { decided: (projectId) => inbox.refresh(projectId) });
  shellSuggestions = documents;
  inbox = createSuggestionInbox({ requests: guardRequests(SERVER_INBOX, allow), decided: () => documents.refreshAll() });
}

/**
 * Starts reading the server's description as the page loads, as the baseline the update watcher compares against.
 *
 * @remarks
 * The shell's entry calls it once; the runtime itself starts only when an editor opens, and a server updated in
 * between would otherwise go unnoticed.
 */
export function readSystemBaseline(): void {
  systemRead ??= getSystem().then((system) => system, () => null);
}

/** The activities before the profile is read. */
const LOADING_ACTIVITIES = Object.freeze({ status: "loading" as const, activities: null });

/** The last state handed out per profile state, so a view sees the same object until the profile changes. */
const activityStates = new WeakMap<object, ReturnType<PersonActivitySource["get"]>>();

/**
 * The person's activities, read from the same cached profile that "How I work here" and the start page read and
 * write, so a new choice reaches open views at once.
 */
const profileActivities: PersonActivitySource = {
  get(projectId) {
    const state = peekResource<ProjectProfile>(profileKeys.profile(projectId));
    if (state.data === undefined) {
      return state.status === "error" ? Object.freeze({ status: "error" as const, activities: null }) : LOADING_ACTIVITIES;
    }
    const known = activityStates.get(state);
    if (known !== undefined) {
      return known;
    }
    const next = Object.freeze({
      status: state.status === "error" ? ("error" as const) : ("ready" as const),
      activities: state.data.activities === null ? null : Object.freeze([...state.data.activities]),
    });
    activityStates.set(state, next);
    return next;
  },
  subscribe: (projectId, listener) => watchResource(profileKeys.profile(projectId), () => getProfile(projectId), listener),
};

/** The browser's clock. Every bridge runs on one of its own, which stops with it. */
const browserClock: ShellBridge["clock"] = {
  now: () => Date.now(),
  schedule(callback, delayMs) {
    const timer = setTimeout(callback, delayMs);
    return () => clearTimeout(timer);
  },
};

/**
 * Creates the document requests, each of which names the person it is sent for.
 *
 * @returns the requests
 */
function personalProtocol(): DocumentProtocol {
  return createDocumentProtocol({
    fetch: (input, init) => {
      const headers = new Headers(init.headers);
      for (const [name, value] of Object.entries(requestWriter().headers)) {
        headers.set(name, value);
      }
      return window.fetch(input, { ...init, headers });
    },
    csrfToken,
    messages: protocolMessages,
    now: () => Date.now(),
  });
}

/**
 * Creates the bridge and the registry of a user.
 *
 * @returns the bridge and the registry
 */
function createUserParts(): { bridge: ShellBridge; registry: DocumentStoreRegistry } {
  const guard = createPersonGuard({
    clock: browserClock,
    lastSignOut: lastSignOutOf,
    storage: (username, module, open, options) => moduleStorage(browserStorage("localStorage"), username, module, open, options),
  }, () => i18next.t("moduleView.signedOut"));
  const { gate, allow } = guard;
  const { clock } = gate;
  createUserSuggestions(allow);
  const readers = { inbox, documents: shellSuggestions };
  // The live channel is made before the bridge it tells about changed access; the holder is set right after.
  const holder: { bridge: ShellBridge | null } = { bridge: null };
  const live = createShellLive({
    clock,
    csrfToken,
    accessChanged: (projectId) => holder.bridge?.refreshPermissions(projectId),
    suggestionsChanged: forwardSuggestionsChanged(readers),
    person: () => (gate.presence() === "here" ? gate.person().username : null),
    sessionEnded: () => {
      if (gate.presence() === "here") {
        signalUnauthorized();
      }
    },
  });
  // Messages sent while the channel was down never arrive: what is shown is read again once it is back.
  refreshSuggestionsOnReconnect(live, readers);
  stopProblemRefresh?.();
  shellProblems = createShellProblems(clock);
  const stopBack = refreshProblemsWhenBack(live, shellProblems);
  const stopLanguage = refreshProblemsOnLanguage(shellProblems);
  const stopPreferences = rereadPreferencesWhenBack(live, () => holder.bridge?.rereadPreferences());
  stopProblemRefresh = () => {
    stopBack();
    stopLanguage();
    stopPreferences();
  };
  const bridge = createShellBridge({
    sdkVersion: SDK_VERSION,
    protocol: personalProtocol(),
    clock: browserClock,
    guard,
    messages: {
      register(namespace, next) {
        catalogs.set(namespace, next);
        i18nMessages.register(namespace, next);
      },
      translate: i18nMessages.translate,
    },
    language: languageSource,
    theme: themeSource,
    activity: windowActivity,
    toast: (toast) => void toastStore.show(toast),
    loadRole: async (projectId) => (await getProject(projectId)).role,
    loadAccess: (projectId) => getEffectiveAccess(projectId),
    storage: () => browserStorage("localStorage"),
    loadDocuments: (projectId) => getDocuments(projectId),
    channel: broadcastChannel,
    locks: browserLocks,
    documentSaved,
    sessionExpired: signalUnauthorized,
    profiles: {
      loadPreferences: async (projectId) => {
        const document = readDocumentPreferenceScope(projectId);
        if (document !== null) {
          return getDocumentPreferences(document.projectId, document.documentId);
        }
        return projectId === null ? getPersonPreferences() : (await getProfile(projectId)).preferences;
      },
      patchPreferences,
      putResumePoint,
      loadLanguages: async (projectId) => {
        const { languages } = await getLanguages(projectId);
        return { source: languages.source, languages: languages.languages };
      },
    },
    personActivities: profileActivities,
    live,
    assets: createShellAssets(allow),
    comments: createShellComments(() => live, allow),
    suggestions: shellSuggestions,
    problems: shellProblems,
    openDocument: (documentId) => documentOpener?.(documentId),
    openPlace: (place) => placeOpener?.(place),
    preferencesRefused: (namespace, error) => {
      const tooLarge = typeof error === "object" && error !== null && "status" in error && error.status === 413;
      void getModules().then(
        (modules) => modules,
        () => undefined,
      ).then((modules) => {
        const name = moduleName(modules, namespace, i18next.language);
        toastStore.show({
          kind: "error",
          message: i18next.t(tooLarge ? "moduleView.preferencesTooLarge" : "moduleView.preferencesRefused", { name }),
        });
      });
    },
  });
  holder.bridge = bridge;
  if (catalogs.size === 0) {
    bridge.registerMessages(UI_NAMESPACE, uiMessages().catalogs);
  } else {
    for (const [namespace, known] of catalogs) {
      bridge.registerMessages(namespace, known);
    }
  }
  generation += 1;
  return { bridge, registry: createDocumentStoreRegistry(bridge) };
}

/**
 * Returns the shell's module runtime, creating it on the first call.
 *
 * @returns the runtime
 */
export function moduleRuntime(): ModuleRuntime {
  if (runtime !== null) {
    return runtime;
  }
  const { bridge, registry } = createUserParts();
  let updates: UpdateWatcher | null = null;
  const loader = createModuleLoader({
    importModule: (url) => import(/* @vite-ignore */ url),
    loadStyles,
    shell: { useState: shellUseState, jsx: shellJsx },
    sdkVersion: SDK_VERSION,
    documentViews: DOCUMENT_VIEW_CONTRACTS,
    registerMessages(namespace, definition) {
      const messages = definition.messages;
      if (messages !== undefined && (messages.namespace === null || messages.namespace === namespace)) {
        moduleRuntime().bridge.registerMessages(namespace, messages.catalogs);
      }
    },
    onUnreachable: () => void updates?.check(),
  });
  updates = createUpdateWatcher({
    ...(systemRead === null ? {} : { baseline: systemRead }),
    readSystem: async () => {
      try {
        return await getSystem();
      } catch {
        return null;
      }
    },
    clock: browserClock,
    activity: windowActivity,
    onUpdated: (next) => {
      moduleRuntime().registry.backupAll();
      update = next;
      notify();
    },
    onReconnected: () => {
      toastStore.show({ message: i18next.t("moduleView.reconnected"), kind: "info" });
    },
  });
  reloadedForUpdate = takeUpdateReload(browserStorage("sessionStorage"), Date.now());
  window.addEventListener("beforeunload", (event) => {
    // Typing still held in a field goes into its document first, so the save and the backup that follow carry it.
    for (const id of projectOf.keys()) {
      runtime?.registry.find(id)?.flushDrafts?.();
    }
    if (!reloading && runtime !== null && runtime.registry.dirtyStores().length > 0) {
      event.preventDefault();
    }
  });
  // A chunk of the shell that Vite could not preload is gone after an update as well.
  window.addEventListener("vite:preloadError", () => void updates?.check());
  runtime = { bridge, registry, loader, updates };
  return runtime;
}

/**
 * Returns the number of the signed-in user's bridge, which changes when another user signs in.
 *
 * @returns the number
 */
export function runtimeGeneration(): number {
  return generation;
}

/**
 * Restores each backup of a store that was left for a module update, after the reload the shell started for it.
 *
 * @remarks
 * Backups for any other reason, such as a crash or a tab that closed, are offered to the user instead. Restoring one
 * offers the next; each offer is tried once, so a refused restore is left to the user.
 *
 * @param store - the store
 * @returns a function that stops restoring
 */
function restoreUpdatedBackups(store: DocumentStore): () => void {
  if (!reloadedForUpdate) {
    return () => undefined;
  }
  const tried = new Set<string>();
  let busy = false;
  let stopped = false;
  const attempt = (): void => {
    const offer = store.getSnapshot().backup;
    if (stopped || busy || offer === null || offer.reason !== "moduleUpdated") {
      return;
    }
    const key = `${offer.at}\n${offer.dataVersion}`;
    if (tried.has(key)) {
      return;
    }
    tried.add(key);
    busy = true;
    void store.restoreBackup().finally(() => {
      busy = false;
      attempt();
    });
  };
  const unsubscribe = store.subscribe(attempt);
  attempt();
  return () => {
    stopped = true;
    unsubscribe();
  };
}

/**
 * Opens a document's store, seeded from the shell's read, with the type of the view about to mount.
 *
 * @remarks
 * Opening an open document returns its store; see the registry's `open`. A document whose close is still saving is
 * opened again: the registry keeps that store open.
 *
 * @param projectId - the project
 * @param seed - the shell's read of the document
 * @param documentType - the type of the view, or `null` when the document is shown without one
 * @returns the store
 */
export function openDocument(projectId: string, seed: DocumentRead, documentType: DocumentTypeRef<unknown> | null): DocumentStore {
  const { registry } = moduleRuntime();
  const documentId = seed.summary.id;
  const store = registry.open(projectId, seed, documentType);
  if (!projectOf.has(documentId)) {
    projectOf.set(documentId, projectId);
    restoring.get(documentId)?.();
    restoring.set(documentId, restoreUpdatedBackups(store));
    liveHolds.get(documentId)?.();
    const live = runtime?.bridge.live?.() ?? null;
    liveHolds.set(documentId, live === null ? () => undefined : live.subscribePeers(projectId, documentId, () => undefined));
    notify();
  }
  return store;
}

/**
 * Stops holding a document open in the shell.
 *
 * @param documentId - the document
 */
function release(documentId: string): void {
  restoring.get(documentId)?.();
  restoring.delete(documentId);
  liveHolds.get(documentId)?.();
  liveHolds.delete(documentId);
  if (projectOf.delete(documentId)) {
    notify();
  }
}

/**
 * Saves a document's changes and closes its store, as when its tab closes.
 *
 * @remarks
 * The shell lets go of the document at once, before the save finishes, so opening it again meanwhile opens it
 * afresh, and the registry then keeps the store open.
 *
 * @param documentId - the document
 * @returns a promise that settles when the store is closed or was opened again
 */
export async function closeDocument(documentId: string): Promise<void> {
  const { registry } = moduleRuntime();
  release(documentId);
  await registry.close(documentId);
}

/**
 * Starts saving the unsaved changes of open documents now.
 *
 * @param documentIds - the documents, or every open document when omitted
 */
export function flushDocuments(documentIds?: readonly string[]): void {
  const { registry } = moduleRuntime();
  for (const id of documentIds ?? [...projectOf.keys()]) {
    void registry.find(id)?.getSnapshot().handle.flush();
  }
}

/**
 * Finds the open store of a document.
 *
 * @param documentId - the document
 * @returns the store, or `null`
 */
export function findDocument(documentId: string): DocumentStore | null {
  return runtime?.registry.find(documentId) ?? null;
}

/**
 * Listens for documents opening and closing, for the server being updated, and for another user's bridge.
 *
 * @param listener - called after each change, in a microtask after it
 * @returns a function that stops listening
 */
export function subscribeRuntime(listener: () => void): () => void {
  const entry = (): void => listener();
  listeners.add(entry);
  return () => {
    listeners.delete(entry);
  };
}

/**
 * Tells whether Parison or a module was updated since the page loaded.
 *
 * @remarks
 * A plain restart of the same version with the same modules is no update: the page's files are all still served.
 *
 * @returns `true` once the server's version or module fingerprint changed
 */
export function serverUpdated(): boolean {
  return update !== null;
}

/**
 * Tells what changed when Parison or a module was updated since the page loaded.
 *
 * @returns the version the server runs now and whether it is new, or `null` while nothing was updated
 */
export function serverUpdate(): ServerUpdate | null {
  return update;
}

/**
 * Lists the documents the shell holds open, in any project.
 *
 * @returns the document ids
 */
export function openDocumentIds(): readonly string[] {
  return [...projectOf.keys()];
}

/**
 * Backs up every unsaved change and reloads the page, restoring the backups left for a module update after it.
 */
export function reloadForUpdate(): void {
  // Marked as left for an update, so the backups are restored without asking after the reload, also after a plain
  // restart of the server, where no document's data version moved.
  moduleRuntime().registry.backupAll("moduleUpdated");
  markUpdateReload(browserStorage("sessionStorage"), Date.now());
  reloading = true;
  window.location.reload();
}

/**
 * Lists the documents a user has backups of in this browser.
 *
 * @param username - the user's login name
 * @returns the document ids
 */
function backedUpDocuments(username: string): Set<string> {
  const documents = new Set<string>();
  const storage = browserStorage("localStorage");
  if (storage === null) {
    return documents;
  }
  const prefixes = [`${BACKUP_KEY_PREFIX}:${username}:`, `${PART_BACKUP_KEY_PREFIX}:${username}:`];
  try {
    for (let index = 0; index < storage.length; index++) {
      const key = storage.key(index);
      const prefix = key === null ? undefined : prefixes.find((candidate) => key.startsWith(candidate));
      if (key !== null && prefix !== undefined) {
        documents.add(key.slice(prefix.length).split(":")[0] ?? "");
      }
    }
  } catch {
    // A storage that cannot be read holds no backups the shell could count.
  }
  return documents;
}

/**
 * Signs the user out, saving every open document first and never dropping unsaved work without asking.
 *
 * @remarks
 * 1. Every open document is saved now.
 * 2. When changes remain that could not be saved, in open stores, in the user's backups or as strokes and edits of a
 *    live model that the server never answered, or texts of forms such as
 *    legal drafts were typed and not saved in any tab of the browser, or modules keep texts the server does not have
 *    yet, the user is asked whether to discard them, with how many there are; declining keeps everything and the user
 *    signed in.
 * 3. The user is signed out at the server. A failure rejects, with every store still open and editable.
 * 4. Whatever modules still run for the user is held back for good. Questions still waiting are answered with
 *    `false`, the stores are closed without another save attempt, which could only fail now, and a new bridge takes
 *    over, for the next sign-in of the same user as well.
 * 5. Only after the user agreed to discard them are the user's backups, unsent strokes and unsaved texts removed, the texts in every
 *    tab, and the texts of modules the user was asked about. The values of saves the tabs share in the storage are
 *    removed at every sign-out; they hold no unsaved work.
 *
 * @param username - the user who signs out
 * @param signOut - signs out at the server
 * @param ask - asks the question of step 2; the shell's own confirm dialog when omitted
 * @returns a promise of `true` once signed out, or `false` when the user chose to stay signed in
 * @throws Error if signing out at the server failed
 */
export async function signOutDocuments(
  username: string,
  signOut: () => Promise<void>,
  ask?: (request: ConfirmRequest) => Promise<boolean>,
): Promise<boolean> {
  const typed = await unsavedTextsInAllTabs();
  if (runtime === null && typed + waitingPersonalKeys(browserStorage("localStorage"), username).length === 0) {
    await signOut();
    forgetTexts();
    forgetPersonalEntries(browserStorage("localStorage"), username, []);
    clearSavedWrites(browserStorage("localStorage"), username);
    return true;
  }
  const { bridge, registry } = moduleRuntime();
  const open = [...projectOf.keys()];
  await Promise.all(open.map((id) => registry.find(id)?.getSnapshot().handle.flush()));
  const live = unsentLiveWork(browserStorage("localStorage"), username);
  const unsaved = new Set([...backedUpDocuments(username), ...live.keys()]);
  for (const store of registry.dirtyStores()) {
    unsaved.add(store.documentId);
  }
  const waiting = waitingPersonalKeys(browserStorage("localStorage"), username);
  const texts = typed + waiting.length;
  let discard = false;
  if (unsaved.size > 0 || texts > 0) {
    discard = await (ask ?? bridge.confirm)({
      title: i18next.t("save.signOutTitle"),
      description: [
        ...(unsaved.size > 0 ? [i18next.t("save.signOutText", { count: unsaved.size })] : []),
        ...(texts > 0 ? [i18next.t("save.signOutTexts", { count: texts })] : []),
      ].join(" "),
      confirmLabel: i18next.t("save.signOutConfirm"),
      cancelLabel: i18next.t("save.signOutKeep"),
      destructive: true,
    });
    if (!discard) {
      return false;
    }
  }
  await signOut();
  bridge.end();
  bridge.cancelConfirms();
  for (const id of open) {
    release(id);
  }
  // Signed out at the server, a save can only fail: the stores close without one.
  await Promise.all(open.map((id) => registry.close(id, { save: false })));
  if (discard) {
    registry.clearBackups(username);
    [...live.values()].flat().forEach((key) => browserStorage("localStorage")?.removeItem(key));
  }
  forgetTexts();
  forgetPersonalEntries(browserStorage("localStorage"), username, waiting);
  clearSavedWrites(browserStorage("localStorage"), username);
  bridge.dispose();
  if (runtime?.bridge === bridge) {
    runtime = { ...runtime, ...createUserParts() };
    runtime.bridge.leave();
    notify();
  }
  return true;
}

/**
 * Holds back everything that still runs for the person after the server ended their session or knows somebody else.
 * The open documents and what modules keep wait for {@link resumeDocuments}.
 */
export function suspendDocuments(): void {
  runtime?.bridge.leave();
}

/**
 * Holds back everything that still runs for the person for good, after they signed out in another tab. The next
 * sign-in gets a bridge of its own.
 */
export function endDocuments(): void {
  runtime?.bridge.end();
}

// A notice belongs to the person whose doing it reports, and its action to that person's session: when the cache of
// the person empties, on sign-out, on a 401 or when another person signs in, the notices go with it.
whenResourcesClear(() => toastStore.clear());

/**
 * Tells whether everything that runs belongs to a person, so that it may go on as soon as they are back.
 *
 * @param username - the person
 * @returns `false` while the documents and modules of somebody else, or nothing at all, are open
 */
export function worksFor(username: string): boolean {
  return runtime?.bridge.currentUser().username === username;
}

/**
 * Continues the stores after the user signed in again.
 *
 * @remarks
 * When another user signs in, the previous user's stores are told and closed, with their changes in that user's
 * backups, never saved under the new account; a new bridge and registry take over. The backups stay with their owner.
 * The same happens for a user who signed out in another tab meanwhile.
 *
 * @param username - the user who signed in
 * @returns a promise that settles when the stores continue or the previous user's stores are closed
 */
export async function resumeDocuments(username: string): Promise<void> {
  if (runtime === null) {
    return;
  }
  const previous = runtime.bridge.currentUser();
  if (previous.username === "" || (previous.username === username && runtime.bridge.comeBack())) {
    runtime.registry.resume();
    return;
  }
  toastStore.clear();
  const { bridge, registry } = runtime;
  const open = [...projectOf.keys()];
  bridge.end();
  bridge.setUser({ username, displayName: "", administrator: false });
  registry.resume();
  bridge.cancelConfirms();
  for (const id of open) {
    release(id);
  }
  runtime = { ...runtime, ...createUserParts() };
  notify();
  await Promise.all(open.map((id) => registry.close(id)));
  bridge.dispose();
}

/**
 * Continues after the server refused every request of the person and lets them through again, as after they agreed to
 * its legal documents.
 *
 * @remarks
 * What a refused save kept back is sent at once instead of after the pause it waits in, and roles, documents, the
 * project's work, problems and suggestions are read again and the live channel connects again, without the window
 * having to regain focus.
 */
export function continueWhenLetThrough(): void {
  shellProblems.refreshAll();
  if (runtime === null) {
    return;
  }
  inbox.refreshAll();
  shellSuggestions.refreshAll();
  runtime.bridge.letThrough();
  runtime.registry.resume();
}

/**
 * Turns a summary from the shell's API into the view the SDK's stores expect.
 *
 * @param summary - the shell's summary
 * @returns the same data under the SDK's type
 */
export function summaryView(summary: DocumentSummary): DocumentSummaryView {
  return summary;
}
