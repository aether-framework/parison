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
 * Tests of the SDK's hooks and of the host provider and view scope they run in, against a small in-file bridge.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, renderHook, screen } from "@testing-library/react";
import { type ReactElement, type ReactNode, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { useCurrentUser, useEditorContext, useLanguage, useTheme } from "./context.ts";
import type { CurrentUser, EditorContext, Permissions, ProjectRole, ProjectWork, ThemeState } from "../contracts/context.ts";
import type { DocumentSummaryView } from "../contracts/protocol.ts";
import type { ConfirmRequest, Toast } from "../contracts/feedback.ts";
import type { DocumentStore, HostBridge } from "../contracts/host.ts";
import type { CatalogsByLanguage, MessageValues } from "../contracts/messages.ts";
import { defineModule } from "../define/define.ts";
import { useConfirm, useToast } from "../shell/feedback.ts";
import { activeBridge } from "../host/bridge-helpers.ts";
import { HostProvider } from "../host/provider.ts";
import { ViewScope } from "../host/scope.ts";
import { defineMessages } from "./i18n.ts";
import { usePermissions } from "./permissions.ts";
import { useViewState } from "./viewState.ts";
import { facetOf, languageProgress, useProjectWork, useWorkingLanguage } from "../work/work.ts";

afterEach(() => {
  cleanup();
});

/**
 * A bridge for these tests: settable state with listeners, recorded toasts and confirmations, and a translation that
 * marks its texts.
 */
interface TestBridge extends HostBridge {
  /** Sets the interface language and tells the listeners. */
  setLanguage(language: string): void;
  /** Sets the theme and tells the listeners. */
  setTheme(theme: ThemeState): void;
  /** Sets the role in a project and tells that project's listeners. */
  setRole(projectId: string, role: ProjectRole): void;
  /** The number of permission listeners per project. */
  permissionListeners(projectId: string): number;
  /** Replaces a project's work and tells its listeners. */
  publishWork(projectId: string, work: ProjectWork): void;
  /** Changes a project's working language as another tab would, and tells its listeners. */
  chooseWorkingLanguage(projectId: string, language: string | null): void;
  /** The projects whose work was refreshed, in order. */
  readonly workRefreshes: string[];
  /** The number of work listeners per project. */
  workListeners(projectId: string): number;
  /** The toasts shown. */
  readonly toasts: Toast[];
  /** The confirmations asked, with the function that answers each. */
  readonly confirmations: { readonly request: ConfirmRequest; readonly answer: (yes: boolean) => void }[];
  /** The number of reads of the theme. */
  themeReads: number;
}

/** The work of a project before the first read. */
const LOADING: ProjectWork = Object.freeze({ status: "loading", documents: Object.freeze([]) });

/**
 * Creates the summary of a document with a progress of one language.
 *
 * @param id - the document
 * @param tag - the language
 * @param done - how many items are done
 * @param total - how many items there are
 * @returns the summary
 */
function summaryOf(id: string, tag: string, done: number, total: number): DocumentSummaryView {
  return {
    id,
    module: "acme.notes",
    type: "note",
    name: `Note ${id}`,
    version: 1,
    dataVersion: 1,
    updatedAt: "2026-01-01T00:00:00Z",
    updatedBy: null,
    progress: [{ kind: "LANGUAGE", id: tag, done, total }],
    work: [],
  };
}

/**
 * Creates a test bridge.
 *
 * @param registered - catalogs registered from the start, by namespace
 * @returns the bridge
 */
function createTestBridge(registered: Readonly<Record<string, CatalogsByLanguage>> = {}): TestBridge {
  let language = "en";
  let theme: ThemeState = { scheme: "light", reducedMotion: false, reducedTransparency: false };
  const roles = new Map<string, ProjectRole>();
  const languageListeners = new Set<() => void>();
  const themeListeners = new Set<() => void>();
  const permissionListeners = new Map<string, Set<() => void>>();
  const workingLanguages = new Map<string, string | null>();
  const workingListeners = new Map<string, Set<() => void>>();
  const works = new Map<string, ProjectWork>();
  const workListeners = new Map<string, Set<() => void>>();
  const listenersFor = (map: Map<string, Set<() => void>>, projectId: string): Set<() => void> => {
    let listeners = map.get(projectId);
    if (listeners === undefined) {
      listeners = new Set();
      map.set(projectId, listeners);
    }
    return listeners;
  };
  const catalogs = new Map<string, CatalogsByLanguage>(Object.entries(registered));
  const user: CurrentUser = { username: "ada", displayName: "Ada Lovelace", administrator: false };
  const subscribe = (listeners: Set<() => void>, listener: () => void): (() => void) => {
    const entry = (): void => listener();
    listeners.add(entry);
    return () => {
      listeners.delete(entry);
    };
  };
  const noActivities = Object.freeze({ status: "ready" as const, activities: null });
  const noLanguages = Object.freeze({ status: "loading" as const, languages: Object.freeze({ source: null, languages: Object.freeze([]) }) });
  const bridge: TestBridge = {
    sdkVersion: "0.1.0",
    clock: { now: () => 0, schedule: () => () => undefined },
    toasts: [],
    confirmations: [],
    themeReads: 0,
    currentUser: () => user,
    permissions: (projectId) => {
      const role = roles.get(projectId) ?? "EDITOR";
      // A new object on every read, as a bridge may well return.
      return { role, canEdit: role !== "VIEWER" && role !== "COMMENTER", canComment: role !== "VIEWER" };
    },
    subscribePermissions: (projectId, listener) => {
      let listeners = permissionListeners.get(projectId);
      if (listeners === undefined) {
        listeners = new Set();
        permissionListeners.set(projectId, listeners);
      }
      return subscribe(listeners, listener);
    },
    refreshPermissions: () => undefined,
    workingLanguage: (projectId) => workingLanguages.get(projectId) ?? null,
    subscribeWorkingLanguage: (projectId, listener) => subscribe(listenersFor(workingListeners, projectId), listener),
    setWorkingLanguage: (projectId, next) => bridge.chooseWorkingLanguage(projectId, next),
    preferences: () => Object.freeze({}),
    subscribePreferences: () => () => undefined,
    setPreference: () => undefined,
    viewIntent: () => null,
    subscribeViewIntent: () => () => undefined,
    openDocument: () => undefined,
    openPlace: () => undefined,
    reportResumePoint: () => undefined,
    reportShortcuts: () => undefined,
    personActivities: () => noActivities,
    subscribePersonActivities: () => () => undefined,
    projectLanguages: () => noLanguages,
    subscribeProjectLanguages: () => () => undefined,
    projectWork: (projectId) => works.get(projectId) ?? LOADING,
    subscribeProjectWork: (projectId, listener) => subscribe(listenersFor(workListeners, projectId), listener),
    refreshProjectWork: (projectId) => {
      bridge.workRefreshes.push(projectId);
    },
    workRefreshes: [],
    publishWork: (projectId, work) => {
      works.set(projectId, work);
      for (const listener of [...listenersFor(workListeners, projectId)]) {
        listener();
      }
    },
    chooseWorkingLanguage: (projectId, next) => {
      workingLanguages.set(projectId, next);
      for (const listener of [...listenersFor(workingListeners, projectId)]) {
        listener();
      }
    },
    workListeners: (projectId) => workListeners.get(projectId)?.size ?? 0,
    language: () => language,
    subscribeLanguage: (listener) => subscribe(languageListeners, listener),
    theme: () => {
      bridge.themeReads += 1;
      return { ...theme };
    },
    subscribeTheme: (listener) => subscribe(themeListeners, listener),
    subscribeActivity: () => () => undefined,
    toast: (toast) => {
      bridge.toasts.push(toast);
    },
    confirm: (request) =>
      new Promise<boolean>((resolve) => {
        bridge.confirmations.push({ request, answer: resolve });
      }),
    registerMessages: (namespace, given) => {
      catalogs.set(namespace, given);
    },
    translate: (namespace: string, key: string, values?: MessageValues, target?: string) =>
      `[${namespace}|${target ?? language}] ${key}${values === undefined ? "" : ` ${JSON.stringify(values)}`}`,
    hasMessages: (namespace) => catalogs.has(namespace),
    readDocument: () => Promise.resolve({ kind: "unchanged" }),
    saveContent: () => Promise.reject(new Error("not used")),
    migrateContent: () => Promise.reject(new Error("not used")),
    readPartIndex: () => Promise.reject(new Error("not used")),
    readParts: () => Promise.reject(new Error("not used")),
    savePartChanges: () => Promise.reject(new Error("not used")),
    restoreParts: () => Promise.reject(new Error("not used")),
    searchObjects: () => Promise.reject(new Error("not used")),
    readHistory: () => Promise.reject(new Error("not used")),
    readLastChanges: () => Promise.reject(new Error("not used")),
    readHistoryRetention: () => Promise.resolve(null),
    documentSaved: () => undefined,
    sessionExpired: () => undefined,
    storage: () => null,
    channel: () => null,
    setLanguage: (next) => {
      language = next;
      for (const listener of [...languageListeners]) {
        listener();
      }
    },
    setTheme: (next) => {
      theme = next;
      for (const listener of [...themeListeners]) {
        listener();
      }
    },
    setRole: (projectId, role) => {
      roles.set(projectId, role);
      for (const listener of [...(permissionListeners.get(projectId) ?? [])]) {
        listener();
      }
    },
    permissionListeners: (projectId) => permissionListeners.get(projectId)?.size ?? 0,
  };
  return bridge;
}

/**
 * Creates the editor context of a document.
 *
 * @param documentId - the document
 * @param projectId - the project
 * @returns the context
 */
function contextOf(documentId: string, projectId = "p1"): EditorContext {
  return {
    project: { id: projectId, name: "Glazz" },
    document: { id: documentId, module: "acme.notes", type: "note", name: `Note ${documentId}` },
  };
}

/**
 * Creates a store that only names its document; the hooks under test never touch more of it.
 *
 * @param documentId - the document
 * @param projectId - the project
 * @returns the store
 */
function storeOf(documentId: string, projectId = "p1"): DocumentStore {
  return { projectId, documentId, documentType: null } as unknown as DocumentStore;
}

/**
 * Creates a wrapper that renders its children in a view of a document.
 *
 * @param bridge - the bridge
 * @param documentId - the document
 * @param viewId - the view
 * @returns the wrapper
 */
function inView(bridge: HostBridge, documentId = "d1", viewId = "note-editor"): (props: { readonly children: ReactNode }) => ReactElement {
  const context = contextOf(documentId);
  const store = storeOf(documentId);
  return function Wrapper({ children }: { readonly children: ReactNode }): ReactElement {
    return (
      <HostProvider bridge={bridge}>
        <ViewScope moduleId="acme.notes" viewId={viewId} context={context} store={store}>
          {children}
        </ViewScope>
      </HostProvider>
    );
  };
}

/**
 * Creates a wrapper that renders its children below the provider but outside any view.
 *
 * @param bridge - the bridge
 * @returns the wrapper
 */
function inHost(bridge: HostBridge): (props: { readonly children: ReactNode }) => ReactElement {
  return function Wrapper({ children }: { readonly children: ReactNode }): ReactElement {
    return <HostProvider bridge={bridge}>{children}</HostProvider>;
  };
}

/**
 * Renders a hook that must throw and returns the error's message.
 *
 * @param hook - the hook
 * @param wrapper - the wrapper, if any
 * @returns the message
 */
function messageOf(hook: () => unknown, wrapper?: (props: { readonly children: ReactNode }) => ReactElement): string {
  const original = console.error;
  console.error = () => undefined;
  try {
    renderHook(hook, wrapper === undefined ? {} : { wrapper });
  } catch (error) {
    return error instanceof Error ? error.message : String(error);
  } finally {
    console.error = original;
  }
  throw new Error("the hook did not throw");
}

describe("HostProvider", () => {
  test("makes its bridge the one code outside React reaches while it is mounted", () => {
    const bridge = createTestBridge();
    expect(activeBridge()).toBeNull();
    const view = render(<HostProvider bridge={bridge}>child</HostProvider>);
    expect(activeBridge()).toBe(bridge);
    view.unmount();
    expect(activeBridge()).toBeNull();
  });

  test("lets every hook that needs the host fail with a message outside it", () => {
    expect(messageOf(() => useCurrentUser())).toMatch(/^useCurrentUser needs the Parison host: .*HostProvider/);
    expect(messageOf(() => useLanguage())).toMatch(/^useLanguage needs the Parison host/);
    expect(messageOf(() => useTheme())).toMatch(/^useTheme needs the Parison host/);
    expect(messageOf(() => useToast())).toMatch(/^useToast needs the Parison host/);
    expect(messageOf(() => useConfirm())).toMatch(/^useConfirm needs the Parison host/);
    expect(messageOf(() => useEditorContext())).toMatch(/^useEditorContext needs the Parison host/);
  });
});

describe("ViewScope", () => {
  test("gives the view its editor context", () => {
    const context = contextOf("d1");
    const bridge = createTestBridge();
    const { result } = renderHook(() => useEditorContext(), {
      wrapper: ({ children }) => (
        <HostProvider bridge={bridge}>
          <ViewScope moduleId="acme.notes" viewId="note-editor" context={context} store={storeOf("d1")}>
            {children}
          </ViewScope>
        </HostProvider>
      ),
    });
    expect(result.current).toBe(context);
  });

  test("lets the view hooks fail with a message outside a view", () => {
    const wrapper = inHost(createTestBridge());
    expect(messageOf(() => useEditorContext(), wrapper)).toMatch(/^useEditorContext only works inside a module view/);
    expect(messageOf(() => usePermissions(), wrapper)).toMatch(/^usePermissions only works inside a module view/);
    expect(messageOf(() => useViewState("filter", ""), wrapper)).toMatch(/^useViewState only works inside a module view/);
  });

  test("refuses to render outside the provider and with the store of another document", () => {
    const original = console.error;
    console.error = () => undefined;
    try {
      expect(() =>
        render(
          <ViewScope moduleId="acme.notes" viewId="v" context={contextOf("d1")} store={storeOf("d1")}>
            x
          </ViewScope>,
        ),
      ).toThrow(/^ViewScope needs the Parison host/);
      expect(() =>
        render(
          <HostProvider bridge={createTestBridge()}>
            <ViewScope moduleId="acme.notes" viewId="v" context={contextOf("d1")} store={storeOf("d2")}>
              x
            </ViewScope>
          </HostProvider>,
        ),
      ).toThrow('ViewScope got the store of document "d2" in project "p1" for document "d1" in project "p1"');
    } finally {
      console.error = original;
    }
  });
});

describe("context hooks", () => {
  test("useCurrentUser returns the bridge's user", () => {
    const bridge = createTestBridge();
    const { result } = renderHook(() => useCurrentUser(), { wrapper: inHost(bridge) });
    expect(result.current).toEqual({ username: "ada", displayName: "Ada Lovelace", administrator: false });
  });

  test("useLanguage re-renders when the language changes", () => {
    const bridge = createTestBridge();
    const { result } = renderHook(() => useLanguage(), { wrapper: inHost(bridge) });
    expect(result.current).toBe("en");
    act(() => bridge.setLanguage("ja"));
    expect(result.current).toBe("ja");
  });

  test("useTheme keeps the same object while the theme stays the same, though the bridge returns new ones", () => {
    const bridge = createTestBridge();
    const { result, rerender } = renderHook(() => useTheme(), { wrapper: inHost(bridge) });
    const first = result.current;
    expect(first).toEqual({ scheme: "light", reducedMotion: false, reducedTransparency: false });
    rerender();
    expect(result.current).toBe(first);
    expect(bridge.themeReads).toBeLessThan(20);
    act(() => bridge.setTheme({ scheme: "dark", reducedMotion: true, reducedTransparency: false }));
    expect(result.current).toEqual({ scheme: "dark", reducedMotion: true, reducedTransparency: false });
  });
});

describe("usePermissions", () => {
  test("re-renders when the role in the view's project changes, and only then", () => {
    const bridge = createTestBridge();
    let renders = 0;
    const { result } = renderHook(
      () => {
        renders += 1;
        return usePermissions();
      },
      { wrapper: inView(bridge) },
    );
    const first = result.current;
    expect(first).toEqual({ role: "EDITOR", canEdit: true, canComment: true });
    const rendersBefore = renders;
    act(() => bridge.setRole("other", "VIEWER"));
    act(() => bridge.setRole("p1", "EDITOR"));
    expect(renders).toBe(rendersBefore);
    expect(result.current).toBe(first);
    act(() => bridge.setRole("p1", "VIEWER"));
    expect(result.current).toEqual<Permissions>({ role: "VIEWER", canEdit: false, canComment: false });
    act(() => bridge.setRole("p1", "OWNER"));
    expect(result.current).toEqual<Permissions>({ role: "OWNER", canEdit: true, canComment: true });
  });

  test("stops listening when the view unmounts", () => {
    const bridge = createTestBridge();
    const view = renderHook(() => usePermissions(), { wrapper: inView(bridge) });
    expect(bridge.permissionListeners("p1")).toBe(1);
    view.unmount();
    expect(bridge.permissionListeners("p1")).toBe(0);
  });
});

describe("useWorkingLanguage", () => {
  test("starts without a choice, follows changes in the view's project only, and sets through the bridge", () => {
    const bridge = createTestBridge();
    let renders = 0;
    const { result } = renderHook(
      () => {
        renders += 1;
        return useWorkingLanguage();
      },
      { wrapper: inView(bridge) },
    );
    expect(result.current[0]).toBeNull();
    const before = renders;
    act(() => bridge.chooseWorkingLanguage("other", "ja"));
    expect(renders).toBe(before);
    act(() => result.current[1]("ja"));
    expect(result.current[0]).toBe("ja");
    act(() => bridge.chooseWorkingLanguage("p1", null));
    expect(result.current[0]).toBeNull();
  });

  test("keeps the setter's identity, and the pair's identity while nothing changes", () => {
    const bridge = createTestBridge();
    const { result, rerender } = renderHook(() => useWorkingLanguage(), { wrapper: inView(bridge) });
    const first = result.current;
    rerender();
    expect(result.current).toBe(first);
    act(() => bridge.chooseWorkingLanguage("p1", "de"));
    expect(result.current[1]).toBe(first[1]);
  });

  test("works outside a view with the project's id, and fails without one", () => {
    const bridge = createTestBridge();
    bridge.chooseWorkingLanguage("p9", "de");
    const { result } = renderHook(() => useWorkingLanguage("p9"), { wrapper: inHost(bridge) });
    expect(result.current[0]).toBe("de");
    expect(messageOf(() => useWorkingLanguage(), inHost(bridge))).toMatch(/^useWorkingLanguage needs a project/);
  });
});

describe("useProjectWork", () => {
  test("is loading and empty until the shell publishes, then follows the project's work", () => {
    const bridge = createTestBridge();
    const { result } = renderHook(() => useProjectWork(), { wrapper: inView(bridge) });
    expect(result.current.status).toBe("loading");
    expect(result.current.documents).toEqual([]);
    const ready: ProjectWork = { status: "ready", documents: [summaryOf("a", "ja", 1, 3)] };
    act(() => bridge.publishWork("other", { status: "error", documents: [] }));
    expect(result.current.status).toBe("loading");
    act(() => bridge.publishWork("p1", ready));
    expect(result.current.status).toBe("ready");
    expect(result.current.documents).toBe(ready.documents);
  });

  test("re-renders only when the work changes, and refresh asks the bridge for the view's project", () => {
    const bridge = createTestBridge();
    let renders = 0;
    const { result, rerender } = renderHook(
      () => {
        renders += 1;
        return useProjectWork();
      },
      { wrapper: inView(bridge) },
    );
    const first = result.current;
    rerender();
    expect(result.current).toBe(first);
    const before = renders;
    result.current.refresh();
    expect(bridge.workRefreshes).toEqual(["p1"]);
    expect(renders).toBe(before);
  });

  test("stops listening when the view unmounts, and takes a project id outside a view", () => {
    const bridge = createTestBridge();
    const view = renderHook(() => useProjectWork(), { wrapper: inView(bridge) });
    expect(bridge.workListeners("p1")).toBe(1);
    view.unmount();
    expect(bridge.workListeners("p1")).toBe(0);
    const outside = renderHook(() => useProjectWork("p2"), { wrapper: inHost(bridge) });
    expect(outside.result.current.status).toBe("loading");
    expect(messageOf(() => useProjectWork(), inHost(bridge))).toMatch(/^useProjectWork needs a project/);
  });
});

describe("languageProgress", () => {
  test("finds the facet of a language regardless of case, and only language facets", () => {
    const document = {
      progress: [
        { kind: "PLAIN" as const, id: "ja", done: 0, total: 1 },
        { kind: "LANGUAGE" as const, id: "ja-JP", done: 2, total: 4 },
        { kind: "LANGUAGE" as const, id: "de", done: 4, total: 4 },
      ],
    };
    expect(languageProgress(document, "JA-jp")).toEqual({ kind: "LANGUAGE", id: "ja-JP", done: 2, total: 4 });
    expect(languageProgress(document, "de")?.done).toBe(4);
    expect(languageProgress(document, "ja")).toBeNull();
    expect(languageProgress({ progress: [] }, "de")).toBeNull();
  });
});

describe("facetOf", () => {
  test("finds a facet by kind and id, exactly", () => {
    const document = {
      progress: [
        { kind: "PLAIN" as const, id: "ground", done: 1, total: 3 },
        { kind: "LANGUAGE" as const, id: "ground", done: 2, total: 2 },
      ],
    };
    expect(facetOf(document, "PLAIN", "ground")?.done).toBe(1);
    expect(facetOf(document, "LANGUAGE", "ground")?.done).toBe(2);
    expect(facetOf(document, "PLAIN", "Ground")).toBeNull();
    expect(facetOf({ progress: [] }, "PLAIN", "ground")).toBeNull();
  });
});

describe("feedback hooks", () => {
  test("useToast hands toasts to the bridge and keeps its identity", () => {
    const bridge = createTestBridge();
    const { result, rerender } = renderHook(() => useToast(), { wrapper: inHost(bridge) });
    const first = result.current;
    rerender();
    expect(result.current).toBe(first);
    const action = { label: "Undo", run: () => undefined };
    result.current({ message: "Removed", kind: "success", action });
    expect(bridge.toasts).toEqual([{ message: "Removed", kind: "success", action }]);
  });

  test("useConfirm resolves with the user's answer", async () => {
    const bridge = createTestBridge();
    const { result, rerender } = renderHook(() => useConfirm(), { wrapper: inHost(bridge) });
    const first = result.current;
    rerender();
    expect(result.current).toBe(first);
    const yes = result.current({ title: "Remove?", confirmLabel: "Remove", destructive: true });
    const no = result.current({ title: "Discard?", confirmLabel: "Discard" });
    expect(bridge.confirmations.map((entry) => entry.request.title)).toEqual(["Remove?", "Discard?"]);
    bridge.confirmations[0]?.answer(true);
    bridge.confirmations[1]?.answer(false);
    await expect(yes).resolves.toBe(true);
    await expect(no).resolves.toBe(false);
  });
});

describe("useT", () => {
  /** A module's strings, listed by its definition so that they are bound to it. */
  const strings = defineMessages({
    en: { title: "Notes", count_one: "{{count}} note", count_other: "{{count}} notes" },
    de: { title: "Notizen", count_one: "{{count}} Notiz", count_other: "{{count}} Notizen" },
  });
  defineModule({ id: "acme.notes", messages: strings, views: [] });

  test("reads the catalogs in the interface language while the host has none for the module", () => {
    const bridge = createTestBridge();
    const { result } = renderHook(() => strings.useT(), { wrapper: inView(bridge) });
    expect(result.current("title")).toBe("Notes");
    expect(result.current("count", { count: 2 })).toBe("2 notes");
    act(() => bridge.setLanguage("de"));
    expect(result.current("title")).toBe("Notizen");
    act(() => bridge.setLanguage("fr"));
    expect(result.current("count", { count: 1 })).toBe("1 note");
  });

  test("asks the host under the module id once it has the module's catalogs", () => {
    const bridge = createTestBridge({ "acme.notes": strings.catalogs });
    const { result } = renderHook(() => strings.useT(), { wrapper: inView(bridge) });
    expect(result.current("count", { count: 3 })).toBe('[acme.notes|en] count {"count":3}');
  });

  test("keeps its identity for one language and changes it with the language", () => {
    const bridge = createTestBridge();
    const { result, rerender } = renderHook(() => strings.useT(), { wrapper: inView(bridge) });
    const first = result.current;
    rerender();
    expect(result.current).toBe(first);
    act(() => bridge.setLanguage("de"));
    expect(result.current).not.toBe(first);
  });

  test("works for unbound strings inside a view, under the view's module", () => {
    const loose = defineMessages({ en: { hello: "Hello" } });
    const bridge = createTestBridge({ "acme.notes": { en: {} } });
    const { result } = renderHook(() => loose.useT(), { wrapper: inView(bridge) });
    expect(result.current("hello")).toBe("[acme.notes|en] hello");
  });

  test("works for strings with a namespace anywhere below the provider", () => {
    const kit = defineMessages({ en: { close: "Close" }, de: { close: "Schließen" } }, { namespace: "parison.ui" });
    const bridge = createTestBridge();
    const { result } = renderHook(() => kit.useT(), { wrapper: inHost(bridge) });
    expect(result.current("close")).toBe("Close");
    act(() => bridge.setLanguage("de"));
    expect(result.current("close")).toBe("Schließen");
  });

  test("fails with a message outside the provider, and for unbound strings outside a view", () => {
    const loose = defineMessages({ en: { hello: "Hello" } });
    expect(messageOf(() => strings.useT())).toMatch(/^useT needs the Parison host/);
    expect(messageOf(() => loose.useT(), inHost(createTestBridge()))).toMatch(/^useT of a module's strings only works inside a module view/);
  });

  test("useOptionalT gives null without a host and the same function as useT below one", () => {
    const kit = defineMessages({ en: { close: "Close" } }, { namespace: "parison.ui" });
    const loose = defineMessages({ en: { hello: "Hello" } });
    const alone = renderHook(() => kit.useOptionalT());
    expect(alone.result.current).toBeNull();
    const bridge = createTestBridge();
    const hosted = renderHook(() => kit.useOptionalT(), { wrapper: inHost(bridge) });
    expect(hosted.result.current?.("close")).toBe("Close");
    // Only the missing host is forgiven; a module's strings outside a view still fail.
    expect(messageOf(() => loose.useOptionalT(), inHost(createTestBridge()))).toMatch(/^useT of a module's strings only works inside a module view/);
  });

  test("lets translate reach the host while the provider is mounted", () => {
    const bridge = createTestBridge({ "acme.notes": strings.catalogs });
    expect(strings.translate("title")).toBe("Notes");
    const view = render(<HostProvider bridge={bridge}>x</HostProvider>);
    expect(strings.translate("title")).toBe("[acme.notes|en] title");
    view.unmount();
    expect(strings.translate("title")).toBe("Notes");
  });
});

describe("useViewState", () => {
  /**
   * A view that shows and changes a filter.
   *
   * @param props - the label that tells two instances apart
   * @returns the view
   */
  function Filter({ label }: { readonly label: string }): ReactElement {
    const [filter, setFilter] = useViewState("filter", "");
    return (
      <button type="button" onClick={() => setFilter((current) => `${current}x`)}>
        {label}:{filter}
      </button>
    );
  }

  test("starts with the initial value and updates like useState, with values and updaters", () => {
    const bridge = createTestBridge();
    const { result } = renderHook(() => useViewState<readonly string[]>("hidden", []), { wrapper: inView(bridge) });
    expect(result.current[0]).toEqual([]);
    act(() => result.current[1](["de"]));
    expect(result.current[0]).toEqual(["de"]);
    act(() => result.current[1]((current) => [...current, "ja"]));
    expect(result.current[0]).toEqual(["de", "ja"]);
  });

  test("keeps the initial value of the first render and a stable setter", () => {
    const bridge = createTestBridge();
    const { result, rerender } = renderHook(({ initial }) => useViewState("size", initial), {
      wrapper: inView(bridge),
      initialProps: { initial: { width: 1 } },
    });
    const [firstValue, firstSetter] = result.current;
    rerender({ initial: { width: 2 } });
    expect(result.current[0]).toBe(firstValue);
    expect(result.current[1]).toBe(firstSetter);
  });

  test("survives the view unmounting and comes back for the same document and view", () => {
    const bridge = createTestBridge();
    const first = renderHook(() => useViewState("filter", ""), { wrapper: inView(bridge, "d1") });
    act(() => first.result.current[1]("menu"));
    first.unmount();
    const again = renderHook(() => useViewState("filter", ""), { wrapper: inView(bridge, "d1") });
    expect(again.result.current[0]).toBe("menu");
  });

  test("is kept per document, per view and per host", () => {
    const bridge = createTestBridge();
    const first = renderHook(() => useViewState("filter", ""), { wrapper: inView(bridge, "d1") });
    act(() => first.result.current[1]("menu"));
    expect(renderHook(() => useViewState("filter", ""), { wrapper: inView(bridge, "d2") }).result.current[0]).toBe("");
    expect(renderHook(() => useViewState("filter", ""), { wrapper: inView(bridge, "d1", "other-view") }).result.current[0]).toBe("");
    expect(renderHook(() => useViewState("filter", ""), { wrapper: inView(createTestBridge(), "d1") }).result.current[0]).toBe("");
  });

  test("is shared by every component of the view that uses the key", () => {
    const bridge = createTestBridge();
    const Wrapper = inView(bridge);
    render(
      <Wrapper>
        <Filter label="a" />
        <Filter label="b" />
      </Wrapper>,
    );
    act(() => screen.getByRole("button", { name: "a:" }).click());
    expect(screen.getByRole("button", { name: "a:x" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "b:x" })).toBeTruthy();
  });

  test("keeps state while the scope re-renders with a new context object for the same document", () => {
    const bridge = createTestBridge();
    const store = storeOf("d1");

    /**
     * Re-renders the scope with a renamed document on click.
     *
     * @returns the host
     */
    function Host(): ReactElement {
      const [name, setName] = useState("Note");
      const context: EditorContext = { ...contextOf("d1"), document: { ...contextOf("d1").document, name } };
      return (
        <HostProvider bridge={bridge}>
          <button type="button" onClick={() => setName("Renamed")}>
            rename
          </button>
          <ViewScope moduleId="acme.notes" viewId="note-editor" context={context} store={store}>
            <Filter label="f" />
          </ViewScope>
        </HostProvider>
      );
    }

    render(<Host />);
    act(() => screen.getByRole("button", { name: "f:" }).click());
    act(() => screen.getByRole("button", { name: "rename" }).click());
    expect(screen.getByRole("button", { name: "f:x" })).toBeTruthy();
  });
});
