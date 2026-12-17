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
 * The shell's implementation of the host bridge: what module editors and their document stores reach of the shell.
 *
 * @remarks
 * The bridge itself holds no React state and imports nothing of the shell, so it can be tested without a browser:
 * everything it talks to (the server, the strings, the toasts, the theme) comes in as a dependency.
 *
 * @packageDocumentation
 */

import type {
  CatalogsByLanguage,
  ConfirmRequest,
  CurrentUser,
  EffectiveAccessView,
  HostProblems,
  HostSuggestions,
  MessageValues,
  Permissions,
  PersonActivitiesState,
  ProjectRole,
  ProjectWork,
  ShellPlace,
  ThemeState,
  Toast,
  ViewShortcutGroup,
} from "@parison/module-sdk";
import type { DocumentSummaryView, HostActivity, HostAssets, HostBridge, HostChannel, HostClock, HostComments, HostLocks, LiveChannel } from "@parison/module-sdk/host";
import { isLegalAgreementRequired } from "@parison/module-sdk/host";

import { runAction, SERVER_ACTIONS, type ActionRequests } from "../../api/actions.ts";
import { readExtensions, readLayerUses, readReferenceUses, SERVER_EXTENSIONS, type ExtensionRequests } from "./extensions.ts";
import { readHistory, readHistoryRetention, readLastChanges, readStrokes, SERVER_HISTORY, type HistoryRequests } from "./history.ts";
import { createPersonGuard, guardProtocol, guardRequests, type PersonGuard } from "./personGuard.ts";
import { createProfileState, type ProfileRequests, type StoredResumePoint } from "./profileState.ts";
import type { DocumentProtocol } from "../runtime/protocol.ts";

/**
 * Where the bridge keeps the strings of modules and packages; the shell backs it with its i18next instance.
 */
export interface MessageRegistry {
  /**
   * Registers catalogs under a namespace, replacing what was registered there before.
   *
   * @param namespace - the namespace
   * @param catalogs - the catalogs per language
   */
  register(namespace: string, catalogs: CatalogsByLanguage): void;
  /**
   * Translates a key of a namespace, falling back to English and then to the key.
   *
   * @param namespace - the namespace
   * @param key - the key, levels joined with dots
   * @param values - the values to interpolate; `count` selects the plural form
   * @param language - the language
   * @returns the text
   */
  translate(namespace: string, key: string, values: MessageValues | undefined, language: string): string;
}

/**
 * A value the bridge reads and follows, such as the language or the theme.
 *
 * @typeParam V - the value
 */
export interface Observed<V> {
  /**
   * Returns the current value; the same object until it changes.
   *
   * @returns the value
   */
  get(): V;
  /**
   * Listens for changes.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
}

/**
 * Everything the bridge needs from the shell.
 */
export interface ShellBridgeDependencies {
  /** The SDK version the shell was built with. */
  readonly sdkVersion: string;
  /** The document requests. */
  readonly protocol: DocumentProtocol;
  /** The clock of the stores. */
  readonly clock: HostClock;
  /**
   * Decides whether the person of the bridge is still at the browser, for everything it sends.
   *
   * @defaultValue one of its own that knows of no sign-out in other tabs and keeps nothing for modules
   */
  readonly guard?: PersonGuard;
  /** The strings of modules and packages. */
  readonly messages: MessageRegistry;
  /** The interface language. */
  readonly language: Observed<string>;
  /** The look the user asked for. */
  readonly theme: Observed<ThemeState>;
  /**
   * Listens for focus and visibility changes of the window.
   *
   * @param listener - called with each change
   * @returns a function that stops listening
   */
  readonly activity: (listener: (activity: HostActivity) => void) => () => void;
  /**
   * Shows a toast.
   *
   * @param toast - the toast
   */
  readonly toast: (toast: Toast) => void;
  /**
   * Reads the user's role in a project from the server.
   *
   * @param projectId - the project
   * @returns the role; a promise that rejects with an error whose `status` is `403` or `404` when the user is no
   *   longer a member of the project
   */
  readonly loadRole: (projectId: string) => Promise<ProjectRole>;
  /**
   * Returns the storage for backups.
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
   * Returns the locks shared by the tabs of this origin.
   *
   * @returns the locks, or `null` when the browser has none
   */
  readonly locks: () => HostLocks | null;
  /**
   * Reads the documents of a project from the server, with the progress their modules report.
   *
   * @param projectId - the project
   * @returns the summaries; a promise that rejects when they cannot be read
   */
  readonly loadDocuments: (projectId: string) => Promise<readonly DocumentSummaryView[]>;
  /**
   * Tells the shell that a document was saved, so it can update its caches.
   *
   * @param summary - the summary of the saved document
   */
  readonly documentSaved: (summary: DocumentSummaryView) => void;
  /** Tells the shell that the session expired during a document request. */
  readonly sessionExpired: () => void;
  /** The requests of the person's profile: preferences, resume points and the project's languages. */
  readonly profiles: ProfileRequests;
  /**
   * Opens a document of the current project in the shell, as a link from a view does.
   *
   * @param documentId - the document
   */
  readonly openDocument: (documentId: string) => void;
  /**
   * Opens a page of the shell in the current project, as a view's link to the Languages page does.
   *
   * @param place - the page
   */
  readonly openPlace: (place: ShellPlace) => void;
  /**
   * Tells the person that the server refused a preference change, for example because the module's preferences would
   * exceed their size limit.
   *
   * @param namespace - the module id, or `shell`
   * @param error - what the request rejected with
   */
  readonly preferencesRefused: (namespace: string, error: unknown) => void;
  /**
   * The requests of the content history.
   *
   * @defaultValue the server's history endpoints
   */
  readonly history?: HistoryRequests;
  /**
   * Follows the activities the person chose in a project, as "How I work here" keeps them.
   *
   * @defaultValue no choice known: every view sees `ready` with no activities chosen
   */
  readonly personActivities?: PersonActivitySource;
  /**
   * The live channel: presence and the ordered operations of documents. The bridge closes it when it is disposed.
   *
   * @defaultValue none: views see the status `unavailable`
   */
  readonly live?: LiveChannel;
  /**
   * The project's files, as module views reach them.
   *
   * @defaultValue none: every reference reads as not available
   */
  readonly assets?: HostAssets;
  /**
   * The requests for described extension points and for "used in" of declared reference kinds.
   *
   * @defaultValue the server's endpoints
   */
  readonly extensions?: ExtensionRequests;
  /**
   * The requests that run module actions on the server as the signed-in person.
   *
   * @defaultValue the server's endpoint
   */
  readonly actions?: ActionRequests;
  /**
   * The comments of the project's documents.
   *
   * @defaultValue none: `useComments` answers `unavailable`
   */
  readonly comments?: HostComments;
  /**
   * The suggestions agents left on the project's documents.
   *
   * @defaultValue none: `useSuggestions` answers `off`
   */
  readonly suggestions?: HostSuggestions;
  /**
   * The problems the server lists for the project's documents.
   *
   * @defaultValue none: `useProblems` answers `off`
   */
  readonly problems?: HostProblems;
  /**
   * Reads the signed-in person's effective access in a project, narrowed per module and scope; `null` when the server
   * does not offer it. It is read together with the role whenever the permissions are refreshed.
   *
   * @defaultValue none: the role alone counts
   */
  readonly loadAccess?: (projectId: string) => Promise<EffectiveAccessView | null>;
}

/**
 * Where the bridge reads the person's activities from: the shell's cached profile.
 */
export interface PersonActivitySource {
  /**
   * Returns the activities as far as they are known.
   *
   * @param projectId - the project
   * @returns the state; the same object until it changes
   */
  get(projectId: string): PersonActivitiesState;
  /**
   * Listens for changes; the first listener starts the first read.
   *
   * @param projectId - the project
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(projectId: string, listener: () => void): () => void;
}

/** The activities while the shell has no source for them: nothing chosen. */
const NO_CHOICE: PersonActivitiesState = Object.freeze({ status: "ready", activities: null });

/**
 * A question waiting for the user's answer in the shell's confirm dialog.
 */
export interface PendingConfirm {
  /** The question. */
  readonly request: ConfirmRequest;
  /**
   * Answers the question and shows the next one waiting, if any; answering twice does nothing.
   *
   * @param confirmed - `true` when the user confirmed
   */
  readonly resolve: (confirmed: boolean) => void;
}

/**
 * The bridge as the shell holds it: the host bridge, plus what the shell tells it and the confirm queue it shows.
 */
export interface ShellBridge extends HostBridge {
  /**
   * Returns the live channel with the controls the shell keeps.
   *
   * @returns the channel, or `null` when the shell has none
   */
  live?(): LiveChannel | null;
  /**
   * Returns the latest resume point views reported in a project in this session, written or not yet.
   *
   * @param projectId - the project
   * @returns the point, or `null` when no view reported one in this session
   */
  latestResume(projectId: string): StoredResumePoint | null;
  /**
   * Returns the keyboard shortcuts the view of a document reported, for the shortcut sheet.
   *
   * @param documentId - the document
   * @returns the groups, or `null` when its view reports none; the same array until the view reports again
   */
  shortcuts(documentId: string): readonly ViewShortcutGroup[] | null;
  /**
   * Listens for views reporting their shortcuts.
   *
   * @param listener - called after a view reported or dropped its shortcuts
   * @returns a function that stops listening
   */
  subscribeShortcuts(listener: () => void): () => void;
  /**
   * Sets the signed-in user.
   *
   * @remarks
   * Another username forgets every role read for the previous user, so each project counts as read only until the
   * shell sets the new user's role, and tells every listener of permissions. The first user is the person of the
   * bridge; another one ends it as {@link ShellBridge.end} does.
   *
   * @param user - the user
   */
  setUser(user: CurrentUser): void;
  /**
   * Sets the signed-in user's role in a project, as the shell read it with the project.
   *
   * @remarks
   * Listeners are told only when the role changed.
   *
   * @param projectId - the project
   * @param role - the role
   */
  setRole(projectId: string, role: ProjectRole): void;
  /**
   * Tells whether the shell has set the user's role in a project.
   *
   * @param projectId - the project
   * @returns `true` once {@link ShellBridge.setRole} was called for it
   */
  knowsProject(projectId: string): boolean;
  /**
   * Asks the user a question that is withdrawn when the signal aborts, as when the view that asked unmounts.
   *
   * @param request - the question
   * @param signal - withdraws the question; it then resolves to `false`, and the next one waiting is shown
   * @returns a promise of `true` when the user confirmed
   */
  ask(request: ConfirmRequest, signal?: AbortSignal): Promise<boolean>;
  /**
   * Answers every question shown or waiting with `false`, as at logout.
   */
  cancelConfirms(): void;
  /**
   * Reads a project's languages again, as after the person changed them in the project's settings; every view that
   * follows them re-renders when they changed.
   *
   * @param projectId - the project
   */
  refreshProjectLanguages(projectId: string): void;
  /**
   * Writes what waits and reads the person's preferences again, as when the window regains focus; for the shell's own
   * screens after they stored preferences on the server directly, such as at the end of onboarding.
   */
  rereadPreferences(): void;
  /**
   * Goes on after the server refused every request of the person and lets them through again, as after they agreed to
   * its legal documents: everything is read again as when the window regains focus, the live channel connects again,
   * and whoever follows the permissions of a project is told, so what waits out a pause is tried at once.
   */
  letThrough(): void;
  /**
   * Holds back everything the bridge sends: its person's session ended, or somebody else is signed in now. What waits
   * stays, and goes out after {@link ShellBridge.comeBack}.
   */
  leave(): void;
  /**
   * Lets the bridge send again, once its person signed in again.
   *
   * @returns `false` when the person signed out meanwhile, in this tab or another one, so that the bridge has to be
   *   replaced
   */
  comeBack(): boolean;
  /** Holds back everything the bridge sends for good: its person signed out. */
  end(): void;
  /**
   * Stops listening to the window and closes the channels the bridge opened and the live channel, when another user's
   * bridge replaces it. No timer of its clock fires any more.
   */
  dispose(): void;
  /**
   * Returns the question the confirm dialog shows now.
   *
   * @returns the question, or `null` while none waits
   */
  pendingConfirm(): PendingConfirm | null;
  /**
   * Listens for changes of {@link ShellBridge.pendingConfirm}.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribeConfirm(listener: () => void): () => void;
}

/** The permissions of a project whose role the shell does not know yet: read only. */
const UNKNOWN_PERMISSIONS: Permissions = Object.freeze({ role: "VIEWER", canEdit: false, canComment: false });

/** The permissions in a project the server says the user is no longer a member of: nothing may be changed. */
const NO_ACCESS: Permissions = Object.freeze({ role: "VIEWER", canEdit: false, canComment: false });

/** The user before the shell set one. */
/**
 * What a project's work is before the first read finishes.
 */
const LOADING_WORK: ProjectWork = Object.freeze({ status: "loading", documents: Object.freeze([]) });

/**
 * Tells whether two document lists are the same, summary by summary.
 *
 * @param left - one list
 * @param right - the other list
 * @returns `true` when both serialize alike
 */
function sameDocuments(left: readonly DocumentSummaryView[], right: readonly DocumentSummaryView[]): boolean {
  return left.length === right.length && JSON.stringify(left) === JSON.stringify(right);
}

/**
 * What the bridge keeps for the work of one project.
 */
interface WorkEntry {
  /** What views see. */
  work: ProjectWork;
  /** The views following it. */
  readonly listeners: Listeners;
  /** Whether a first read was started. */
  started: boolean;
  /** Numbers the reads, so that only the newest one counts. */
  sequence: number;
}

const NOBODY: CurrentUser = Object.freeze({ username: "", displayName: "", administrator: false });

/**
 * Tells whether a role may change documents.
 *
 * @param role - the role
 * @returns `true` from `EDITOR` up
 */
function canEdit(role: ProjectRole): boolean {
  return role !== "VIEWER" && role !== "COMMENTER";
}

/**
 * Tells whether a failed role read means that the user lost access to the project.
 *
 * @param error - what the read rejected with
 * @returns `true` for a `403` or `404`, except the `403` that only asks the person to agree to the server's legal
 *   documents first
 */
function lostAccess(error: unknown): boolean {
  if (typeof error !== "object" || error === null || !("status" in error)) {
    return false;
  }
  if (error.status === 403 && "type" in error && typeof error.type === "string" && isLegalAgreementRequired(403, error.type)) {
    return false;
  }
  return error.status === 403 || error.status === 404;
}

/**
 * A set of listeners that can be told about a change.
 */
class Listeners {
  /** The listeners, in the order they subscribed. */
  private readonly listeners = new Set<() => void>();

  /**
   * Adds a listener.
   *
   * @param listener - the listener
   * @returns a function that removes it; calling it twice does nothing
   */
  add(listener: () => void): () => void {
    const entry = (): void => listener();
    this.listeners.add(entry);
    return () => {
      this.listeners.delete(entry);
    };
  }

  /**
   * Tells whether anyone listens.
   *
   * @returns `true` while at least one listener is subscribed
   */
  has(): boolean {
    return this.listeners.size > 0;
  }

  /**
   * Calls every listener once.
   */
  notify(): void {
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/**
 * Creates the shell's bridge.
 *
 * @remarks
 * - Permissions come from the role the shell read with the project; a project the shell has not read yet counts as
 *   read only. They are read again from the server whenever a store asks after a `403`, and when the window regains
 *   focus for every project someone listens to; every listener of the project is told when they changed. A read
 *   that answers `403` or `404` leaves the project read only. Another user forgets every role.
 * - Strings live in the given registry; {@link HostBridge.hasMessages} is true for every namespace registered through
 *   the bridge.
 * - Confirm requests queue: the dialog shows one at a time, in the order they were asked. A request can be withdrawn
 *   with a signal, and {@link ShellBridge.cancelConfirms} answers all of them with `false`.
 * - Preferences, the working language among them, resume points, view intents and the project's languages are the
 *   person's profile; see `createProfileState`. They follow the user like everything else.
 * - Document requests go through the given protocol. The stores call {@link HostBridge.sessionExpired} themselves
 *   after a `401`.
 * - Every request goes out only while the bridge's person is at the browser; see {@link PersonGuard}. The first user
 *   set is that person. Another one ends the bridge, and a new bridge is needed.
 *
 * @example
 * ```ts
 * const bridge = createShellBridge({ sdkVersion: SDK_VERSION, protocol, clock, messages, language, theme, ... });
 * bridge.setUser({ username: "ada", displayName: "Ada", administrator: false });
 * bridge.setRole(project.id, project.role);
 * ```
 *
 * @param dependencies - what the bridge talks to
 * @returns the bridge
 */
export function createShellBridge(dependencies: ShellBridgeDependencies): ShellBridge {
  const guard = dependencies.guard ?? createPersonGuard({ clock: dependencies.clock }, () => "Signed out");
  const { gate } = guard;
  const protocol = guardProtocol(dependencies.protocol, guard);
  const historyRequests = guardRequests(dependencies.history ?? SERVER_HISTORY, guard.allow);
  const extensionRequests = guardRequests(dependencies.extensions ?? SERVER_EXTENSIONS, guard.allow);
  const actionRequests = guardRequests(dependencies.actions ?? SERVER_ACTIONS, guard.allow);
  let user: CurrentUser = NOBODY;
  /** Counts the users set, so a role read for an earlier user is dropped. */
  let generation = 0;
  const permissions = new Map<string, Permissions>();
  /** The effective access per project, where the server sent one. */
  const accesses = new Map<string, EffectiveAccessView>();
  const permissionListeners = new Map<string, Listeners>();
  const registered = new Set<string>();
  const confirms: { request: ConfirmRequest; settle: (confirmed: boolean) => void }[] = [];
  let pending: PendingConfirm | null = null;
  const confirmListeners = new Listeners();
  const activityListeners = new Set<(activity: HostActivity) => void>();
  const channels: HostChannel[] = [];
  const profile = createProfileState({
    requests: guardRequests(dependencies.profiles, guard.allow),
    clock: gate.clock,
    storage: () => dependencies.storage(),
    channel: (name) => dependencies.channel(name),
    openDocument: (documentId) => dependencies.openDocument(documentId),
    preferencesRefused: (namespace, error) => dependencies.preferencesRefused(namespace, error),
  });
  const workEntries = new Map<string, WorkEntry>();

  const listenersOf = (projectId: string): Listeners => {
    let listeners = permissionListeners.get(projectId);
    if (listeners === undefined) {
      listeners = new Listeners();
      permissionListeners.set(projectId, listeners);
    }
    return listeners;
  };

  const setPermissions = (projectId: string, next: Permissions): void => {
    const current = permissions.get(projectId);
    if (current?.role === next.role && current.canEdit === next.canEdit) {
      return;
    }
    permissions.set(projectId, next);
    listenersOf(projectId).notify();
  };

  const setRole = (projectId: string, role: ProjectRole): void => {
    // The first role of a project brings its effective access along; later ones come with a refresh.
    if (!permissions.has(projectId) && !accesses.has(projectId)) {
      loadAccess(projectId);
    }
    setPermissions(projectId, Object.freeze({ role, canEdit: canEdit(role), canComment: role !== "VIEWER" }));
  };

  const loadAccess = (projectId: string): void => {
    const load = dependencies.loadAccess;
    if (load === undefined) {
      return;
    }
    const asked = generation;
    load(projectId).then(
      (access) => {
        if (asked !== generation) {
          return;
        }
        const current = accesses.get(projectId) ?? null;
        if (JSON.stringify(current) === JSON.stringify(access)) {
          return;
        }
        if (access === null) {
          accesses.delete(projectId);
        } else {
          accesses.set(projectId, access);
        }
        listenersOf(projectId).notify();
      },
      // A failed read keeps what was known; the role still guards, and the next refresh reads again.
      () => undefined,
    );
  };

  const refreshPermissions = (projectId: string): void => {
    loadAccess(projectId);
    const asked = generation;
    dependencies.loadRole(projectId).then(
      (role) => {
        if (asked === generation) {
          setRole(projectId, role);
        }
      },
      (error: unknown) => {
        if (asked === generation && lostAccess(error)) {
          setPermissions(projectId, NO_ACCESS);
        }
      },
    );
  };

  const workEntryOf = (projectId: string): WorkEntry => {
    let entry = workEntries.get(projectId);
    if (entry === undefined) {
      entry = { work: LOADING_WORK, listeners: new Listeners(), started: false, sequence: 0 };
      workEntries.set(projectId, entry);
    }
    return entry;
  };

  const loadWork = (projectId: string): void => {
    const entry = workEntryOf(projectId);
    entry.started = true;
    entry.sequence += 1;
    const asked = entry.sequence;
    const askedGeneration = generation;
    const settle = (next: ProjectWork): void => {
      if (asked !== entry.sequence || askedGeneration !== generation) {
        return;
      }
      if (next.status === entry.work.status && sameDocuments(next.documents, entry.work.documents)) {
        return;
      }
      entry.work = Object.freeze(next);
      entry.listeners.notify();
    };
    dependencies.loadDocuments(projectId).then(
      (documents) => settle({ status: "ready", documents: Object.freeze([...documents]) }),
      () => settle({ status: "error", documents: entry.work.documents }),
    );
  };

  const subscribeProjectWork = (projectId: string, listener: () => void): (() => void) => {
    const entry = workEntryOf(projectId);
    const stop = entry.listeners.add(listener);
    if (!entry.started) {
      loadWork(projectId);
    }
    return stop;
  };

  const takeSavedSummary = (summary: DocumentSummaryView): void => {
    for (const entry of workEntries.values()) {
      const index = entry.work.documents.findIndex((document) => document.id === summary.id);
      if (index < 0) {
        continue;
      }
      const documents = entry.work.documents.map((document, at) => (at === index ? summary : document));
      if (!sameDocuments(documents, entry.work.documents)) {
        entry.work = Object.freeze({ status: entry.work.status, documents: Object.freeze(documents) });
        entry.listeners.notify();
      }
    }
  };

  const showNextConfirm = (): void => {
    const next = confirms[0];
    if (next === undefined) {
      pending = null;
    } else {
      let answered = false;
      pending = {
        request: next.request,
        resolve: (confirmed) => {
          // A question already canceled or withdrawn leaves the queue alone.
          if (answered || confirms[0] !== next) {
            return;
          }
          answered = true;
          confirms.shift();
          next.settle(confirmed);
          showNextConfirm();
        },
      };
    }
    confirmListeners.notify();
  };

  const ask = (request: ConfirmRequest, signal?: AbortSignal): Promise<boolean> => new Promise<boolean>((resolve) => {
    if (signal?.aborted === true) {
      resolve(false);
      return;
    }
    const entry = {
      request: { ...request },
      settle: (confirmed: boolean) => {
        signal?.removeEventListener("abort", withdraw);
        resolve(confirmed);
      },
    };
    const withdraw = (): void => {
      if (confirms[0] === entry) {
        pending?.resolve(false);
        return;
      }
      const index = confirms.indexOf(entry);
      if (index >= 0) {
        confirms.splice(index, 1);
        entry.settle(false);
      }
    };
    signal?.addEventListener("abort", withdraw, { once: true });
    confirms.push(entry);
    if (confirms.length === 1) {
      showNextConfirm();
    }
  });

  const windowActivity = (activity: HostActivity): void => {
    if (activity === "hidden") {
      // A reload or a closed tab comes after this: what waits is written now, in requests that outlive the page.
      profile.hidden();
    }
    if (activity === "focus") {
      profile.focus();
      for (const [projectId, listeners] of permissionListeners) {
        if (listeners.has()) {
          refreshPermissions(projectId);
        }
      }
      for (const [projectId, entry] of workEntries) {
        if (entry.listeners.has()) {
          loadWork(projectId);
        }
      }
    }
    for (const listener of [...activityListeners]) {
      listener(activity);
    }
  };
  const stopActivity = dependencies.activity(windowActivity);

  // The shortcuts each document's view offers now, for the shortcut sheet.
  const shortcutsByDocument = new Map<string, readonly ViewShortcutGroup[]>();
  const shortcutListeners = new Set<() => void>();

  return {
    sdkVersion: dependencies.sdkVersion,
    clock: gate.clock,
    currentUser: () => user,
    person: () => gate.person(),
    leave: () => gate.leave(),
    comeBack() {
      const here = gate.back();
      if (here) {
        dependencies.live?.wake();
      }
      return here;
    },
    end: () => gate.end(),
    setUser(next) {
      const named = gate.person().username;
      gate.name(next.username);
      if (named === "" && next.username !== "") {
        // The channel of a bridge that waited for its first person may connect now.
        dependencies.live?.wake();
      }
      const changed = next.username !== user.username;
      user = Object.freeze({ username: next.username, displayName: next.displayName, administrator: next.administrator });
      profile.setUser(next.username);
      if (changed) {
        generation += 1;
        const known = [...permissions.keys()];
        permissions.clear();
        accesses.clear();
        for (const projectId of known) {
          listenersOf(projectId).notify();
        }
        for (const entry of workEntries.values()) {
          entry.sequence += 1;
          entry.started = false;
          entry.work = LOADING_WORK;
          entry.listeners.notify();
        }
      }
    },
    setRole,
    knowsProject: (projectId) => permissions.has(projectId),
    permissions: (projectId) => permissions.get(projectId) ?? UNKNOWN_PERMISSIONS,
    subscribePermissions: (projectId, listener) => listenersOf(projectId).add(listener),
    refreshPermissions,
    latestResume: (projectId) => profile.latestResume(projectId),
    reportShortcuts(documentId, _module, groups) {
      if (groups === null) {
        if (!shortcutsByDocument.delete(documentId)) {
          return;
        }
      } else {
        shortcutsByDocument.set(documentId, Object.freeze([...groups]));
      }
      for (const listener of [...shortcutListeners]) {
        listener();
      }
    },
    shortcuts: (documentId) => shortcutsByDocument.get(documentId) ?? null,
    subscribeShortcuts(listener) {
      const entry = (): void => listener();
      shortcutListeners.add(entry);
      return () => {
        shortcutListeners.delete(entry);
      };
    },
    workingLanguage: (projectId) => profile.workingLanguage(projectId),
    subscribeWorkingLanguage: (projectId, listener) => profile.subscribeWorkingLanguage(projectId, listener),
    setWorkingLanguage: (projectId, language) => profile.setWorkingLanguage(projectId, language),
    preferences: (projectId, namespace) => profile.preferences(projectId, namespace),
    subscribePreferences: (projectId, listener) => profile.subscribePreferences(projectId, listener),
    setPreference: (projectId, namespace, key, value, module) => profile.setPreference(projectId, namespace, key, value, module),
    viewIntent: (documentId) => profile.viewIntent(documentId),
    subscribeViewIntent: (documentId, listener) => profile.subscribeViewIntent(documentId, listener),
    openDocument: (documentId, intent) => profile.openDocument(documentId, intent),
    openPlace: (place) => dependencies.openPlace(place),
    reportResumePoint: (projectId, documentId, module, point) => profile.reportResumePoint(projectId, documentId, module, point),
    personActivities: (projectId) => dependencies.personActivities?.get(projectId) ?? NO_CHOICE,
    subscribePersonActivities: (projectId, listener) => dependencies.personActivities?.subscribe(projectId, listener) ?? (() => undefined),
    projectLanguages: (projectId) => profile.projectLanguages(projectId),
    subscribeProjectLanguages: (projectId, listener) => profile.subscribeProjectLanguages(projectId, listener),
    refreshProjectLanguages: (projectId) => profile.refreshProjectLanguages(projectId),
    rereadPreferences: () => profile.focus(),
    letThrough() {
      dependencies.live?.wake();
      windowActivity("focus");
      for (const projectId of permissions.keys()) {
        // A project nobody follows now keeps a role as well, which the next view to open starts from.
        if (permissionListeners.get(projectId)?.has() !== true) {
          refreshPermissions(projectId);
        }
      }
      for (const listeners of permissionListeners.values()) {
        listeners.notify();
      }
    },
    projectWork: (projectId) => workEntries.get(projectId)?.work ?? LOADING_WORK,
    subscribeProjectWork,
    refreshProjectWork: loadWork,
    language: () => dependencies.language.get(),
    subscribeLanguage: (listener) => dependencies.language.subscribe(listener),
    theme: () => dependencies.theme.get(),
    subscribeTheme: (listener) => dependencies.theme.subscribe(listener),
    subscribeActivity(listener) {
      const entry = (activity: HostActivity): void => listener(activity);
      activityListeners.add(entry);
      return () => {
        activityListeners.delete(entry);
      };
    },
    toast: (toast) => dependencies.toast(toast),
    confirm: (request) => ask(request),
    ask,
    cancelConfirms() {
      const waiting = confirms.splice(0);
      for (const entry of waiting) {
        entry.settle(false);
      }
      showNextConfirm();
    },
    dispose() {
      stopActivity();
      profile.dispose();
      activityListeners.clear();
      for (const channel of channels.splice(0)) {
        channel.close();
      }
      dependencies.live?.dispose();
      gate.close();
    },
    pendingConfirm: () => pending,
    subscribeConfirm: (listener) => confirmListeners.add(listener),
    registerMessages(namespace, catalogs) {
      dependencies.messages.register(namespace, catalogs);
      registered.add(namespace);
    },
    translate: (namespace, key, values, language) =>
      dependencies.messages.translate(namespace, key, values, language ?? dependencies.language.get()),
    hasMessages: (namespace) => registered.has(namespace),
    readDocument: (projectId, documentId, ifNoneMatch, signal) =>
      protocol.read(projectId, documentId, ifNoneMatch, signal),
    saveContent: (projectId, documentId, content, version, dataVersion, kind, saveId) =>
      protocol.save(projectId, documentId, content, version, dataVersion, kind, saveId),
    readHistory: (projectId, documentId, query, signal) =>
      readHistory(historyRequests, projectId, documentId, query, signal),
    readLastChanges: (projectId, documentId, prefix, signal) =>
      readLastChanges(historyRequests, projectId, documentId, prefix, signal),
    readHistoryRetention: () => readHistoryRetention(historyRequests),
    readStrokeCells: (projectId, documentId, strokeId, signal) => {
      const { strokeCells } = historyRequests;
      return strokeCells === undefined ? Promise.reject(new Error("no stroke cells")) : strokeCells(projectId, documentId, strokeId, signal);
    },
    readStrokes: (projectId, documentId, query, signal) =>
      readStrokes(historyRequests, projectId, documentId, query, signal),
    migrateContent: (projectId, documentId, content, dataVersion) =>
      protocol.migrate(projectId, documentId, content, dataVersion),
    readPartIndex: (projectId, documentId, page, signal) => protocol.readPartIndex(projectId, documentId, page, signal),
    readParts: (projectId, documentId, request, signal) => protocol.readParts(projectId, documentId, request, signal),
    savePartChanges: (projectId, documentId, changes, kind) => protocol.saveParts(projectId, documentId, changes, kind),
    restoreParts: (projectId, documentId, request) => protocol.restoreParts(projectId, documentId, request),
    searchObjects: (projectId, documentId, request, signal) =>
      protocol.searchObjects(projectId, documentId, request, signal),
    documentSaved: (summary) => {
      takeSavedSummary(summary);
      dependencies.documentSaved(summary);
    },
    sessionExpired() {
      // Whoever is away already had their session end; what still runs for them says nothing about the next person.
      if (gate.presence() === "here") {
        dependencies.sessionExpired();
      }
    },
    storage: () => dependencies.storage(),
    channel(name) {
      const channel = dependencies.channel(name);
      if (channel !== null) {
        channels.push(channel);
      }
      return channel;
    },
    locks: () => dependencies.locks(),
    live: () => dependencies.live ?? null,
    assets: () => dependencies.assets ?? null,
    comments: () => dependencies.comments ?? null,
    suggestions: () => dependencies.suggestions ?? null,
    problems: () => dependencies.problems ?? null,
    effectiveAccess: (projectId) => accesses.get(projectId) ?? null,
    readExtensions: (projectId, pointId, signal) =>
      readExtensions(extensionRequests, projectId, pointId, signal),
    readReferenceUses: (projectId, kind, target, signal) =>
      readReferenceUses(extensionRequests, projectId, kind, target, signal),
    readLayerUses: (projectId, documentId, kind, layers) =>
      readLayerUses(extensionRequests, projectId, documentId, kind, layers),
    runAction: (projectId, actionId, version, input) =>
      runAction(actionRequests, projectId, actionId, version, input),
  };
}
