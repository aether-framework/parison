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

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { EffectiveAccessView, MessageValues, ProjectLanguages, ProjectRole, ThemeState, Toast } from "@parison/module-sdk";
import type { DocumentSummaryView, HostActivity, HostChannel, LiveChannel } from "@parison/module-sdk/host";
import { LEGAL_AGREEMENT_REQUIRED_TYPE } from "@parison/module-sdk/host";

import { createShellBridge, type ShellBridgeDependencies } from "./bridge.ts";
import { PREFERENCE_WRITE_DELAY_MS, RESUME_INTERVAL_MS, type ProfileRequests, type StoredResumePoint } from "./profileState.ts";
import { createDocumentProtocol } from "../runtime/protocol.ts";

/** A dark theme. */
const DARK: ThemeState = Object.freeze({ scheme: "dark", reducedMotion: false, reducedTransparency: false });

/**
 * Creates a bridge with recording fakes.
 *
 * @param overrides - dependencies to replace
 * @returns the bridge and what it did
 */
function bridgeWith(overrides: Partial<ShellBridgeDependencies> = {}) {
  const toasts: Toast[] = [];
  const saved: DocumentSummaryView[] = [];
  const registered: { namespace: string; languages: string[] }[] = [];
  const activity = new Set<(activity: HostActivity) => void>();
  const roles = new Map<string, ProjectRole>();
  let expired = 0;
  let language = "de";
  const languageListeners = new Set<() => void>();
  const translations: [string, string, MessageValues | undefined, string][] = [];
  const bridge = createShellBridge({
    sdkVersion: "0.1.0",
    protocol: createDocumentProtocol({ fetch: () => Promise.reject(new TypeError("offline")), csrfToken: () => null,
      messages: { network: () => "offline", malformed: () => "unreadable", status: (status) => `status ${status}` }, now: () => 0 }),
    clock: { now: () => 0, schedule: () => () => undefined },
    messages: {
      register: (namespace, catalogs) => registered.push({ namespace, languages: Object.keys(catalogs) }),
      translate: (namespace, key, values, lang) => {
        translations.push([namespace, key, values, lang]);
        return `${namespace}:${key}@${lang}`;
      },
    },
    language: {
      get: () => language,
      subscribe: (listener) => {
        languageListeners.add(listener);
        return () => languageListeners.delete(listener);
      },
    },
    theme: { get: () => DARK, subscribe: () => () => undefined },
    activity: (listener) => {
      activity.add(listener);
      return () => activity.delete(listener);
    },
    toast: (toast) => toasts.push(toast),
    loadRole: async (projectId) => roles.get(projectId) ?? "VIEWER",
    storage: () => null,
    loadDocuments: async () => [],
    channel: () => null,
    locks: () => null,
    documentSaved: (summary) => saved.push(summary),
    sessionExpired: () => {
      expired += 1;
    },
    profiles: profileServer().requests,
    openDocument: () => undefined,
    openPlace: () => undefined,
    preferencesRefused: () => undefined,
    ...overrides,
  });
  return {
    bridge,
    toasts,
    saved,
    registered,
    roles,
    translations,
    expired: () => expired,
    focus: () => activity.forEach((listener) => listener("focus")),
    hide: () => activity.forEach((listener) => listener("hidden")),
    setLanguage: (next: string) => {
      language = next;
      languageListeners.forEach((listener) => listener());
    },
  };
}

/**
 * Lets pending promise callbacks run.
 *
 * @returns a promise that settles after them
 */
function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0));
}

describe("permissions", () => {
  it("are read only until the shell knows the role", () => {
    const { bridge } = bridgeWith();
    assert.deepEqual(bridge.permissions("p"), { role: "VIEWER", canEdit: false, canComment: false });
    assert.equal(bridge.knowsProject("p"), false);
  });

  it("follow the role the shell sets and tell listeners only on a change", () => {
    const { bridge } = bridgeWith();
    let calls = 0;
    const stop = bridge.subscribePermissions("p", () => {
      calls += 1;
    });
    bridge.setRole("p", "EDITOR");
    const first = bridge.permissions("p");
    assert.deepEqual(first, { role: "EDITOR", canEdit: true, canComment: true });
    bridge.setRole("p", "EDITOR");
    assert.equal(calls, 1);
    assert.equal(bridge.permissions("p"), first, "the same object until the role changes");
    bridge.setRole("p", "VIEWER");
    assert.deepEqual(bridge.permissions("p"), { role: "VIEWER", canEdit: false, canComment: false });
    assert.equal(calls, 2);
    stop();
    stop();
    bridge.setRole("p", "OWNER");
    assert.equal(calls, 2);
    assert.equal(bridge.knowsProject("p"), true);
  });

  it("are read again after a refused request and when the window regains focus", async () => {
    const harness = bridgeWith();
    const { bridge, roles } = harness;
    bridge.subscribePermissions("p", () => undefined);
    bridge.setRole("p", "EDITOR");
    roles.set("p", "VIEWER");
    bridge.refreshPermissions("p");
    await settle();
    assert.equal(bridge.permissions("p").canEdit, false);
    roles.set("p", "ADMIN");
    harness.focus();
    await settle();
    assert.deepEqual(bridge.permissions("p"), { role: "ADMIN", canEdit: true, canComment: true });
  });

  it("keep the last role when reading it fails", async () => {
    const { bridge } = bridgeWith({ loadRole: () => Promise.reject(new Error("down")) });
    bridge.setRole("p", "EDITOR");
    bridge.refreshPermissions("p");
    await settle();
    assert.equal(bridge.permissions("p").canEdit, true);
  });
});

describe("effective access", () => {
  it("is read with the first role and with every refresh, tells listeners on a change, and is forgotten with the user", async () => {
    const answers: (EffectiveAccessView | null)[] = [];
    let reads = 0;
    const { bridge, roles } = bridgeWith({
      loadAccess: async () => {
        reads += 1;
        return answers.shift() ?? null;
      },
    });
    roles.set("p", "EDITOR");
    const only = { role: "EDITOR" as const, modules: { "acme.strings": { access: "CHANGE" as const, scopes: { language: ["ja"] } } } };
    let calls = 0;
    bridge.subscribePermissions("p", () => {
      calls += 1;
    });
    assert.equal(bridge.effectiveAccess?.("p"), null);
    answers.push(only);
    bridge.setRole("p", "EDITOR");
    await settle();
    assert.deepEqual(bridge.effectiveAccess?.("p"), only);
    const seen = calls;
    answers.push(only);
    bridge.refreshPermissions("p");
    await settle();
    assert.equal(calls, seen, "the same access tells nobody");
    answers.push(null);
    bridge.refreshPermissions("p");
    await settle();
    assert.equal(bridge.effectiveAccess?.("p"), null, "a server without it leaves the role alone");
    assert.ok(calls > seen);
    assert.equal(reads, 3);
    answers.push(only);
    bridge.refreshPermissions("p");
    await settle();
    bridge.setUser({ username: "someone-else", displayName: "B", administrator: false });
    assert.equal(bridge.effectiveAccess?.("p"), null);
  });

  it("keeps the last access when reading it fails", async () => {
    let fail = false;
    const only = { role: "EDITOR" as const, modules: {} };
    const { bridge } = bridgeWith({ loadAccess: () => (fail ? Promise.reject(new Error("down")) : Promise.resolve(only)) });
    bridge.setRole("p", "EDITOR");
    await settle();
    fail = true;
    bridge.refreshPermissions("p");
    await settle();
    assert.deepEqual(bridge.effectiveAccess?.("p"), only);
  });
});

describe("permissions after a change of access", () => {
  it("turn read only when the server says the user is no longer a member", async () => {
    for (const status of [403, 404]) {
      const { bridge } = bridgeWith({ loadRole: () => Promise.reject(Object.assign(new Error("No"), { status })) });
      bridge.setRole("p", "OWNER");
      bridge.refreshPermissions("p");
      await settle();
      assert.deepEqual(bridge.permissions("p"), { role: "VIEWER", canEdit: false, canComment: false }, `after ${status}`);
    }
  });

  it("stay while the server only asks the person to agree to its legal documents first", async () => {
    const { bridge } = bridgeWith({
      loadRole: () => Promise.reject(Object.assign(new Error("No"), { status: 403, type: LEGAL_AGREEMENT_REQUIRED_TYPE })),
    });
    bridge.setRole("p", "EDITOR");
    bridge.refreshPermissions("p");
    await settle();
    assert.deepEqual(bridge.permissions("p"), { role: "EDITOR", canEdit: true, canComment: true });
  });

  it("are read again for every known project, and told about, once the server lets the person through again", async () => {
    const asked: string[] = [];
    let woken = 0;
    const activity: HostActivity[] = [];
    const { bridge } = bridgeWith({
      loadRole: async (projectId) => {
        asked.push(projectId);
        return "EDITOR";
      },
      live: { wake: () => { woken += 1; } } as unknown as LiveChannel,
    });
    bridge.setRole("followed", "EDITOR");
    bridge.setRole("idle", "EDITOR");
    let told = 0;
    bridge.subscribePermissions("followed", () => {
      told += 1;
    });
    bridge.subscribeActivity((each) => activity.push(each));
    bridge.letThrough();
    await settle();
    assert.deepEqual(asked.toSorted(), ["followed", "idle"]);
    assert.equal(told, 1, "also without a change, so what waits is tried again");
    assert.equal(woken, 1);
    assert.deepEqual(activity, ["focus"]);
  });

  it("are forgotten when another user signs in, and the listeners are told", async () => {
    let answer: (role: ProjectRole) => void = () => undefined;
    const { bridge } = bridgeWith({ loadRole: () => new Promise<ProjectRole>((resolve) => { answer = resolve; }) });
    bridge.setUser({ username: "a", displayName: "A", administrator: false });
    bridge.setRole("p", "OWNER");
    let calls = 0;
    bridge.subscribePermissions("p", () => {
      calls += 1;
    });
    bridge.refreshPermissions("p");
    bridge.setUser({ username: "a", displayName: "A again", administrator: false });
    assert.equal(bridge.permissions("p").canEdit, true, "the same user keeps the roles");
    bridge.setUser({ username: "b", displayName: "B", administrator: false });
    assert.deepEqual(bridge.permissions("p"), { role: "VIEWER", canEdit: false, canComment: false });
    assert.equal(bridge.knowsProject("p"), false);
    assert.equal(calls, 1);
    answer("OWNER");
    await settle();
    assert.equal(bridge.permissions("p").canEdit, false, "a role read for the previous user is dropped");
  });

  it("are read on focus only for projects someone listens to", async () => {
    const asked: string[] = [];
    const harness = bridgeWith({
      loadRole: async (projectId) => {
        asked.push(projectId);
        return "EDITOR";
      },
    });
    harness.bridge.setRole("watched", "EDITOR");
    harness.bridge.setRole("idle", "EDITOR");
    const stop = harness.bridge.subscribePermissions("watched", () => undefined);
    harness.focus();
    await settle();
    assert.deepEqual(asked, ["watched"]);
    stop();
    harness.focus();
    await settle();
    assert.deepEqual(asked, ["watched"]);
  });
});

describe("confirm requests that outlive their asker", () => {
  it("withdraws a question when its signal aborts, shown or waiting", async () => {
    const { bridge } = bridgeWith();
    const shownController = new AbortController();
    const waitingController = new AbortController();
    const shown = bridge.ask({ title: "A?", confirmLabel: "Yes" }, shownController.signal);
    const waiting = bridge.ask({ title: "B?", confirmLabel: "Yes" }, waitingController.signal);
    const last = bridge.confirm({ title: "C?", confirmLabel: "Yes" });
    waitingController.abort();
    assert.equal(await waiting, false);
    assert.equal(bridge.pendingConfirm()?.request.title, "A?");
    const stale = bridge.pendingConfirm();
    shownController.abort();
    assert.equal(await shown, false);
    assert.equal(bridge.pendingConfirm()?.request.title, "C?");
    stale?.resolve(true);
    assert.equal(bridge.pendingConfirm()?.request.title, "C?", "a withdrawn question's answer changes nothing");
    bridge.pendingConfirm()?.resolve(true);
    assert.equal(await last, true);
  });

  it("answers an already aborted question with false at once", async () => {
    const { bridge } = bridgeWith();
    const controller = new AbortController();
    controller.abort();
    assert.equal(await bridge.ask({ title: "A?", confirmLabel: "Yes" }, controller.signal), false);
    assert.equal(bridge.pendingConfirm(), null);
  });

  it("answers every question with false on cancel", async () => {
    const { bridge } = bridgeWith();
    const first = bridge.confirm({ title: "A?", confirmLabel: "Yes" });
    const second = bridge.confirm({ title: "B?", confirmLabel: "Yes" });
    const stale = bridge.pendingConfirm();
    bridge.cancelConfirms();
    assert.deepEqual(await Promise.all([first, second]), [false, false]);
    assert.equal(bridge.pendingConfirm(), null);
    const third = bridge.confirm({ title: "C?", confirmLabel: "Yes" });
    stale?.resolve(true);
    assert.equal(bridge.pendingConfirm()?.request.title, "C?");
    bridge.pendingConfirm()?.resolve(false);
    assert.equal(await third, false);
  });
});

describe("disposal", () => {
  it("stops passing window activity on and closes the channels it opened", () => {
    let closed = 0;
    const harness = bridgeWith({
      channel: () => ({ postMessage: () => undefined, subscribe: () => () => undefined, close: () => { closed += 1; } }),
    });
    const seen: HostActivity[] = [];
    harness.bridge.subscribeActivity((activity) => seen.push(activity));
    harness.bridge.channel("tabs");
    harness.focus();
    harness.bridge.dispose();
    harness.focus();
    assert.deepEqual(seen, ["focus"]);
    assert.equal(closed, 1);
  });
});

describe("confirm", () => {
  it("shows one question at a time, in order, each as a fresh object", async () => {
    const { bridge } = bridgeWith();
    let changes = 0;
    bridge.subscribeConfirm(() => {
      changes += 1;
    });
    const request = { title: "A?", confirmLabel: "Yes" };
    const first = bridge.confirm(request);
    const second = bridge.confirm(request);
    const shown = bridge.pendingConfirm();
    assert.notEqual(shown, null);
    assert.deepEqual(shown?.request, request);
    assert.notEqual(shown?.request, request);
    shown?.resolve(true);
    shown?.resolve(false);
    assert.equal(await first, true);
    const next = bridge.pendingConfirm();
    assert.notEqual(next?.request, shown?.request, "the same question asked again is a new request");
    next?.resolve(false);
    assert.equal(await second, false);
    assert.equal(bridge.pendingConfirm(), null);
    assert.equal(changes, 3);
  });
});

describe("strings", () => {
  it("registers catalogs and knows which namespaces it has", () => {
    const { bridge, registered } = bridgeWith();
    assert.equal(bridge.hasMessages("core.translation"), false);
    bridge.registerMessages("core.translation", { en: { title: "T" }, de: { title: "Ü" } });
    assert.equal(bridge.hasMessages("core.translation"), true);
    assert.deepEqual(registered, [{ namespace: "core.translation", languages: ["en", "de"] }]);
  });

  it("translates into the interface language unless one is given", () => {
    const harness = bridgeWith();
    const { bridge } = harness;
    assert.equal(bridge.translate("ns", "a.b", { count: 2 }), "ns:a.b@de");
    assert.equal(bridge.translate("ns", "a.b", undefined, "ja"), "ns:a.b@ja");
    harness.setLanguage("en");
    assert.equal(bridge.language(), "en");
    assert.equal(bridge.translate("ns", "k"), "ns:k@en");
    assert.deepEqual(harness.translations[0], ["ns", "a.b", { count: 2 }, "de"]);
  });
});

describe("shell hand-offs", () => {
  it("passes toasts, saves, expired sessions, the user and the theme through", () => {
    const harness = bridgeWith();
    const { bridge } = harness;
    bridge.toast({ message: "Hi", kind: "success" });
    assert.deepEqual(harness.toasts, [{ message: "Hi", kind: "success" }]);
    const summary = {
      id: "d", module: "m.x", type: "t", name: "N", version: 2, dataVersion: 1,
      updatedAt: "2026-11-26T00:00:00Z", updatedBy: null, progress: [], work: [],
    };
    bridge.documentSaved(summary);
    assert.deepEqual(harness.saved, [summary]);
    bridge.sessionExpired();
    assert.equal(harness.expired(), 1);
    assert.deepEqual(bridge.currentUser(), { username: "", displayName: "", administrator: false });
    bridge.setUser({ username: "ada", displayName: "Ada", administrator: true });
    assert.deepEqual(bridge.currentUser(), { username: "ada", displayName: "Ada", administrator: true });
    assert.equal(bridge.theme(), DARK);
    assert.equal(bridge.sdkVersion, "0.1.0");
  });

  it("resolves document requests through the protocol, never throwing", async () => {
    const { bridge } = bridgeWith();
    assert.deepEqual(await bridge.readDocument("p", "d", null), { kind: "problem", problem: "network", status: 0, message: "offline" });
    assert.deepEqual(await bridge.saveContent("p", "d", {}, 1, 1), { kind: "problem", problem: "network", status: 0, message: "offline" });
    assert.deepEqual(await bridge.migrateContent("p", "d", {}, 1), { kind: "problem", problem: "network", status: 0, message: "offline" });
    const offline = { kind: "problem", problem: "network", status: 0, message: "offline" };
    assert.deepEqual(await bridge.readPartIndex("p", "d"), offline);
    assert.deepEqual(await bridge.readParts("p", "d", { keys: ["cells/0"], head: true }), offline);
    assert.deepEqual(await bridge.savePartChanges("p", "d", { dataVersion: 1, parts: [] }), offline);
    assert.deepEqual(await bridge.restoreParts("p", "d", { at: "2026-11-30T10:00:00Z" }), offline);
  });
});

/**
 * A storage in memory.
 *
 * @returns the storage, with its items
 */
function memoryStorage(): Storage & { readonly items: Map<string, string> } {
  const items = new Map<string, string>();
  return {
    items,
    get length() {
      return items.size;
    },
    clear: () => items.clear(),
    getItem: (key: string) => items.get(key) ?? null,
    key: (index: number) => [...items.keys()][index] ?? null,
    removeItem: (key: string) => void items.delete(key),
    setItem: (key: string, value: string) => void items.set(key, value),
  };
}

/**
 * Two tabs' channel: a message sent on one end reaches the other.
 *
 * @returns the two ends
 */
function pairedChannels(): readonly [(name: string) => HostChannel, (name: string) => HostChannel] {
  const first = new Set<(message: unknown) => void>();
  const second = new Set<(message: unknown) => void>();
  const end = (own: Set<(message: unknown) => void>, other: Set<(message: unknown) => void>) => (): HostChannel => ({
    postMessage: (message) => other.forEach((listener) => listener(message)),
    subscribe: (listener) => {
      own.add(listener);
      return () => own.delete(listener);
    },
    close: () => own.clear(),
  });
  return [end(first, second), end(second, first)];
}

/**
 * A server of profiles in memory: the preferences by scope and namespace, the resume points written, and the
 * project's languages, with switches to refuse or drop requests.
 *
 * @returns the server and the requests the bridge makes of it
 */
function profileServer() {
  const scopes = new Map<string, Map<string, Readonly<Record<string, unknown>>>>();
  const patches: { scope: string; namespace: string; patch: Readonly<Record<string, unknown>>; module: string; keepalive?: true; age?: number }[] = [];
  const resumes: { projectId: string; point: StoredResumePoint }[] = [];
  let loads = 0;
  let refuse: number | null = null;
  let refuseType: string | undefined;
  let offline = false;
  let languages: ProjectLanguages = { source: null, languages: [] };
  const scopeOf = (projectId: string | null): Map<string, Readonly<Record<string, unknown>>> => {
    const key = projectId ?? "*";
    let scope = scopes.get(key);
    if (scope === undefined) {
      scope = new Map();
      scopes.set(key, scope);
    }
    return scope;
  };
  const requests: ProfileRequests = {
    loadPreferences: async (projectId) => {
      loads += 1;
      if (offline) {
        throw Object.assign(new Error("offline"), { status: 0 });
      }
      return Object.fromEntries(scopeOf(projectId));
    },
    patchPreferences: async (projectId, namespace, patch, module, options) => {
      if (offline) {
        throw Object.assign(new Error("offline"), { status: 0 });
      }
      if (refuse !== null) {
        throw Object.assign(new Error("refused"), { status: refuse, type: refuseType });
      }
      patches.push({
        scope: projectId ?? "*",
        namespace,
        patch,
        module,
        ...(options?.keepalive === true ? { keepalive: true as const } : {}),
        ...(options?.age === undefined ? {} : { age: options.age }),
      });
      // A document's preferences merge deep, as the server merges them; the others key by key.
      const deep = projectId?.includes("/") === true;
      const merge = (target: Readonly<Record<string, unknown>>, change: Readonly<Record<string, unknown>>): Record<string, unknown> => {
        const next = new Map(Object.entries(target));
        for (const [key, value] of Object.entries(change)) {
          const old = next.get(key);
          if (value === null) {
            next.delete(key);
          } else if (deep && typeof value === "object" && !Array.isArray(value) && typeof old === "object" && old !== null && !Array.isArray(old)) {
            next.set(key, merge(old as Record<string, unknown>, value as Record<string, unknown>));
          } else {
            next.set(key, value);
          }
        }
        return Object.fromEntries(next);
      };
      const stored = merge(scopeOf(projectId).get(namespace) ?? {}, patch);
      scopeOf(projectId).set(namespace, stored);
      return stored;
    },
    putResumePoint: async (projectId, point) => {
      resumes.push({ projectId, point });
    },
    loadLanguages: async () => languages,
  };
  return {
    requests,
    patches,
    resumes,
    loads: () => loads,
    store: (projectId: string | null, namespace: string, values: Readonly<Record<string, unknown>>) => scopeOf(projectId).set(namespace, values),
    refuse: (status: number | null, type?: string) => {
      refuse = status;
      refuseType = type;
    },
    offline: (value: boolean) => {
      offline = value;
    },
    setLanguages: (next: ProjectLanguages) => {
      languages = next;
    },
  };
}

/**
 * A clock that moves only when a test moves it.
 *
 * @returns the clock and a function that advances it, running the timers that fall due
 */
function manualClock() {
  let now = 0;
  const timers: { at: number; run: () => void; live: boolean }[] = [];
  return {
    clock: {
      now: () => now,
      schedule(callback: () => void, delayMs: number) {
        const timer = { at: now + delayMs, run: callback, live: true };
        timers.push(timer);
        return () => {
          timer.live = false;
        };
      },
    },
    advance(ms: number) {
      now += ms;
      for (const timer of [...timers].sort((a, b) => a.at - b.at)) {
        if (timer.live && timer.at <= now) {
          timer.live = false;
          timer.run();
        }
      }
    },
  };
}

const ADA = { username: "ada", displayName: "Ada", administrator: false } as const;

describe("working language", () => {
  it("is none until chosen, kept in the profile's shell preferences, and forgotten with null", async () => {
    const server = profileServer();
    const time = manualClock();
    const { bridge } = bridgeWith({ profiles: server.requests, clock: time.clock });
    bridge.setUser(ADA);
    let heard = 0;
    bridge.subscribeWorkingLanguage("p1", () => (heard += 1));
    await settle();
    assert.equal(bridge.workingLanguage("p1"), null);
    bridge.setWorkingLanguage("p1", "ja");
    bridge.setWorkingLanguage("p1", "ja");
    assert.equal(heard, 1);
    assert.equal(bridge.workingLanguage("p1"), "ja");
    assert.equal(bridge.workingLanguage("p2"), null);
    assert.equal(server.patches.length, 0, "written after a short delay");
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.deepEqual(server.patches, [{ scope: "p1", namespace: "shell", patch: { language: "ja" }, module: "shell" }]);
    bridge.setWorkingLanguage("p1", null);
    assert.equal(bridge.workingLanguage("p1"), null);
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.deepEqual(server.patches.at(-1)?.patch, { language: null });
    assert.equal(heard, 2);
  });

  it("refuses a malformed tag and ignores a stored one", async () => {
    const server = profileServer();
    server.store("p1", "shell", { language: "<script>" });
    const { bridge } = bridgeWith({ profiles: server.requests });
    bridge.setUser(ADA);
    bridge.subscribeWorkingLanguage("p1", () => undefined);
    await settle();
    assert.equal(bridge.workingLanguage("p1"), null);
    bridge.setWorkingLanguage("p1", "not a tag");
    assert.equal(bridge.workingLanguage("p1"), null);
  });

  it("moves the browser's old choice into the profile once, and drops it when the profile has one", async () => {
    const storage = memoryStorage();
    storage.setItem("parison.workingLanguage.ada.p1", "de");
    storage.setItem("parison.workingLanguage.ada.p2", "fr");
    const server = profileServer();
    server.store("p2", "shell", { language: "ja" });
    const time = manualClock();
    const { bridge } = bridgeWith({ profiles: server.requests, storage: () => storage, clock: time.clock });
    bridge.setUser(ADA);
    bridge.subscribeWorkingLanguage("p1", () => undefined);
    bridge.subscribeWorkingLanguage("p2", () => undefined);
    await settle();
    assert.equal(bridge.workingLanguage("p1"), "de");
    assert.equal(bridge.workingLanguage("p2"), "ja", "the profile wins");
    assert.equal(storage.getItem("parison.workingLanguage.ada.p1"), null);
    assert.equal(storage.getItem("parison.workingLanguage.ada.p2"), null);
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.deepEqual(server.patches, [{ scope: "p1", namespace: "shell", patch: { language: "de" }, module: "shell" }]);
    const again = bridgeWith({ profiles: server.requests, storage: () => storage }).bridge;
    again.setUser(ADA);
    again.subscribeWorkingLanguage("p1", () => undefined);
    await settle();
    assert.equal(again.workingLanguage("p1"), "de", "from the server now");
    assert.equal(server.patches.length, 1, "moved once");
  });

  it("starts from the browser's cache before the server answers, separately for each user", async () => {
    const storage = memoryStorage();
    const server = profileServer();
    const time = manualClock();
    const first = bridgeWith({ profiles: server.requests, storage: () => storage, clock: time.clock }).bridge;
    first.setUser(ADA);
    first.setWorkingLanguage("p1", "de");
    server.offline(true);
    const second = bridgeWith({ profiles: server.requests, storage: () => storage }).bridge;
    second.setUser(ADA);
    second.subscribeWorkingLanguage("p1", () => undefined);
    await settle();
    assert.equal(second.workingLanguage("p1"), "de");
    second.setUser({ username: "grace", displayName: "Grace", administrator: false });
    assert.equal(second.workingLanguage("p1"), null);
  });
});

describe("preferences", () => {
  it("merge the changes of a namespace into one write, as the module that made them", async () => {
    const server = profileServer();
    const time = manualClock();
    const { bridge } = bridgeWith({ profiles: server.requests, clock: time.clock });
    bridge.setUser(ADA);
    bridge.subscribePreferences("p1", () => undefined);
    await settle();
    bridge.setPreference("p1", "acme.tilemap", "grid", true, "acme.tilemap");
    bridge.setPreference("p1", "acme.tilemap", "zoom", 2, "acme.tilemap");
    bridge.setPreference(null, "acme.tilemap", "style", "pixel", null);
    assert.deepEqual(bridge.preferences("p1", "acme.tilemap"), { grid: true, zoom: 2 });
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.deepEqual(server.patches, [
      { scope: "p1", namespace: "acme.tilemap", patch: { grid: true, zoom: 2 }, module: "acme.tilemap" },
      { scope: "*", namespace: "acme.tilemap", patch: { style: "pixel" }, module: "acme.tilemap" },
    ]);
    bridge.setPreference("p1", "acme.tilemap", "grid", undefined, "acme.tilemap");
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.deepEqual(bridge.preferences("p1", "acme.tilemap"), { zoom: 2 });
  });

  it("written in one tab are read in another, on the channel and after focus", async () => {
    const server = profileServer();
    const [one, two] = pairedChannels();
    const time = manualClock();
    const tabOne = bridgeWith({ profiles: server.requests, channel: one, clock: time.clock }).bridge;
    const other = bridgeWith({ profiles: server.requests, channel: two });
    for (const bridge of [tabOne, other.bridge]) {
      bridge.setUser(ADA);
    }
    let heard = 0;
    other.bridge.subscribePreferences("p1", () => (heard += 1));
    await settle();
    tabOne.setPreference("p1", "shell", "language", "ja", null);
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    await settle();
    assert.equal(other.bridge.workingLanguage("p1"), "ja");
    assert.equal(heard, 1);
    server.store("p1", "shell", { language: "de" });
    other.focus();
    await settle();
    assert.equal(other.bridge.workingLanguage("p1"), "de", "another device's change arrives on focus");
  });

  it("wait while the person has legal documents to agree to, and are written once they did, without a notice", async () => {
    const server = profileServer();
    server.store("p1", "acme.tilemap", { grid: false });
    const refusals: string[] = [];
    const time = manualClock();
    const { bridge } = bridgeWith({
      profiles: server.requests,
      clock: time.clock,
      preferencesRefused: (namespace) => refusals.push(namespace),
    });
    bridge.setUser(ADA);
    bridge.subscribePreferences("p1", () => undefined);
    await settle();
    server.refuse(403, LEGAL_AGREEMENT_REQUIRED_TYPE);
    bridge.setPreference("p1", "acme.tilemap", "grid", true, "acme.tilemap");
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    bridge.setPreference("p1", "acme.tilemap", "zoom", 2, "acme.tilemap");
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.deepEqual(refusals, []);
    assert.deepEqual(bridge.preferences("p1", "acme.tilemap"), { grid: true, zoom: 2 });
    assert.equal(server.patches.length, 0);

    server.refuse(null);
    bridge.letThrough();
    await settle();
    await settle();
    assert.deepEqual(server.patches.map((each) => each.patch), [{ grid: true, zoom: 2 }]);
    assert.deepEqual(bridge.preferences("p1", "acme.tilemap"), { grid: true, zoom: 2 });
    assert.deepEqual(refusals, []);
  });

  it("come back as stored when the server refuses a change, and the person is told", async () => {
    const server = profileServer();
    server.store("p1", "acme.tilemap", { grid: false });
    const refusals: string[] = [];
    const time = manualClock();
    const { bridge } = bridgeWith({
      profiles: server.requests,
      clock: time.clock,
      preferencesRefused: (namespace) => refusals.push(namespace),
    });
    bridge.setUser(ADA);
    bridge.subscribePreferences("p1", () => undefined);
    await settle();
    server.refuse(413);
    bridge.setPreference("p1", "acme.tilemap", "grid", true, "acme.tilemap");
    assert.deepEqual(bridge.preferences("p1", "acme.tilemap"), { grid: true });
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    await settle();
    assert.deepEqual(refusals, ["acme.tilemap"]);
    assert.deepEqual(bridge.preferences("p1", "acme.tilemap"), { grid: false });
  });

  it("waiting to be written are sent at once, to outlive the page, when the page is hidden", async () => {
    const server = profileServer();
    const time = manualClock();
    const parts = bridgeWith({ profiles: server.requests, clock: time.clock });
    parts.bridge.setUser(ADA);
    parts.bridge.subscribePreferences("p1/d1", () => undefined);
    await settle();
    parts.bridge.setPreference("p1/d1", "acme.tilemap", "view", { hidden: ["npcs"] }, "acme.tilemap");
    parts.hide();
    await settle();
    assert.deepEqual(server.patches, [
      { scope: "p1/d1", namespace: "acme.tilemap", patch: { view: { hidden: ["npcs"] } }, module: "acme.tilemap", keepalive: true },
    ]);
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.equal(server.patches.length, 1, "nothing is written twice");
  });

  it("not yet written survive a reload: the server's older answer does not replace them, and they are written then", async () => {
    const server = profileServer();
    server.store("p1/d1", "acme.tilemap", { view: { hidden: [] } });
    const storage = memoryStorage();
    const time = manualClock();
    const before = bridgeWith({ profiles: server.requests, clock: time.clock, storage: () => storage });
    before.bridge.setUser(ADA);
    before.bridge.subscribePreferences("p1/d1", () => undefined);
    await settle();
    server.offline(true);
    before.bridge.setPreference("p1/d1", "acme.tilemap", "view", { hidden: ["npcs"] }, "acme.tilemap");
    before.hide();
    await settle();
    server.offline(false);

    // The page is gone before anything reached the server; the next one starts from the browser's storage.
    const after = bridgeWith({ profiles: server.requests, clock: time.clock, storage: () => storage });
    after.bridge.setUser(ADA);
    after.bridge.subscribePreferences("p1/d1", () => undefined);
    await settle();
    await settle();
    assert.deepEqual(after.bridge.preferences("p1/d1", "acme.tilemap"), { view: { hidden: ["npcs"] } });
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    await settle();
    assert.deepEqual(server.patches.map((patch) => patch.patch), [{ view: { hidden: ["npcs"] } }]);
    after.focus();
    await settle();
    await settle();
    assert.deepEqual(after.bridge.preferences("p1/d1", "acme.tilemap"), { view: { hidden: ["npcs"] } });
  });

  it("of a document are written as what changed, so two devices that never reread keep both changes", async () => {
    const server = profileServer();
    server.store("p1/d1", "core.map", { view: { visible: { poi: false } } });
    const time = manualClock();
    const one = bridgeWith({ profiles: server.requests, clock: time.clock }).bridge;
    const two = bridgeWith({ profiles: server.requests, clock: time.clock }).bridge;
    for (const bridge of [one, two]) {
      bridge.setUser(ADA);
      bridge.subscribePreferences("p1/d1", () => undefined);
    }
    await settle();
    one.setPreference("p1/d1", "core.map", "view", { visible: { poi: false, lights: false } }, "core.map");
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    two.setPreference("p1/d1", "core.map", "view", { visible: { forage: false } }, "core.map");
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    await settle();
    assert.deepEqual(server.patches.map((patch) => patch.patch), [{ view: { visible: { lights: false } } }, { view: { visible: { poi: null, forage: false } } }]);
    assert.deepEqual(two.preferences("p1/d1", "core.map"), { view: { visible: { lights: false, forage: false } } });
  });

  it("not written by a page are sent again by the next one with their age, but not after ten minutes or for another person", async () => {
    const server = profileServer();
    const storage = memoryStorage();
    const time = manualClock();
    const before = bridgeWith({ profiles: server.requests, clock: time.clock, storage: () => storage });
    before.bridge.setUser(ADA);
    before.bridge.subscribePreferences("p1/d1", () => undefined);
    await settle();
    server.offline(true);
    before.bridge.setPreference("p1/d1", "core.map", "view", { visible: { npcs: false } }, "core.map");
    before.hide();
    await settle();
    server.offline(false);

    time.advance(30_000);
    const after = bridgeWith({ profiles: server.requests, clock: time.clock, storage: () => storage });
    after.bridge.setUser(ADA);
    after.bridge.subscribePreferences("p1/d1", () => undefined);
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    await settle();
    assert.equal(server.patches.length, 1);
    assert.ok((server.patches[0]?.age ?? 0) >= 30_000, "the replay says how old the change is");

    server.offline(true);
    after.bridge.setPreference("p1/d1", "core.map", "view", { visible: { npcs: false, poi: false } }, "core.map");
    after.hide();
    await settle();
    server.offline(false);
    time.advance(11 * 60_000);
    const late = bridgeWith({ profiles: server.requests, clock: time.clock, storage: () => storage });
    late.bridge.setUser(ADA);
    late.bridge.subscribePreferences("p1/d1", () => undefined);
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.equal(server.patches.length, 1, "a change older than ten minutes is dropped");

    server.offline(true);
    late.bridge.setPreference("p1/d1", "core.map", "view", { visible: { lights: false } }, "core.map");
    late.hide();
    await settle();
    server.offline(false);
    late.bridge.setUser({ username: "bo", displayName: "Bo", administrator: false });
    assert.ok(![...storage.items.keys()].some((key) => key.startsWith("parison.preferences.pending.ada.")), "signing out drops what waits");
  });

  it("wait while the server cannot be reached and are written after focus", async () => {
    const server = profileServer();
    const time = manualClock();
    const parts = bridgeWith({ profiles: server.requests, clock: time.clock });
    parts.bridge.setUser(ADA);
    parts.bridge.subscribePreferences("p1", () => undefined);
    await settle();
    server.offline(true);
    parts.bridge.setPreference("p1", "shell", "language", "ja", null);
    time.advance(PREFERENCE_WRITE_DELAY_MS);
    await settle();
    assert.equal(parts.bridge.workingLanguage("p1"), "ja", "kept on this page");
    server.offline(false);
    parts.focus();
    await settle();
    await settle();
    assert.deepEqual(server.patches.map((patch) => patch.patch), [{ language: "ja" }]);
    assert.equal(parts.bridge.workingLanguage("p1"), "ja");
  });
});

describe("view intents and resume points", () => {
  it("hand each opening's intent to the document's views and open it in the shell", () => {
    const opened: string[] = [];
    const { bridge } = bridgeWith({ openDocument: (id) => opened.push(id) });
    let heard = 0;
    bridge.subscribeViewIntent("d1", () => (heard += 1));
    assert.equal(bridge.viewIntent("d1"), null);
    bridge.openDocument("d1", { queue: "unplaced-spawns" });
    const first = bridge.viewIntent("d1");
    assert.deepEqual(first, { queue: "unplaced-spawns" });
    bridge.openDocument("d1", { queue: "unplaced-spawns" });
    assert.notEqual(bridge.viewIntent("d1"), first, "every opening is a new object");
    bridge.openDocument("d1", null);
    assert.equal(bridge.viewIntent("d1"), null);
    assert.equal(heard, 3);
    assert.deepEqual(opened, ["d1", "d1", "d1"]);
  });

  it("open a page of the shell, such as the Languages page, through the shell", () => {
    const opened: string[] = [];
    const { bridge } = bridgeWith({ openPlace: (place) => opened.push(place) });
    bridge.openPlace("languages");
    assert.deepEqual(opened, ["languages"]);
  });

  it("write the latest resume point of a project at most every ten seconds and keep it for null", async () => {
    const server = profileServer();
    const time = manualClock();
    const { bridge } = bridgeWith({ profiles: server.requests, clock: time.clock });
    bridge.setUser(ADA);
    const point = (line: number) => ({ label: { key: "resume.line", values: { line } }, intent: { line: `l${line}` } });
    bridge.reportResumePoint("p1", "d1", "acme.tilemap", point(1));
    bridge.reportResumePoint("p1", "d1", "acme.tilemap", point(2));
    bridge.reportResumePoint("p1", "d1", "acme.tilemap", point(3));
    bridge.reportResumePoint("p1", "d1", "acme.tilemap", null);
    await settle();
    assert.deepEqual(server.resumes.map((entry) => entry.point.intent), [{ line: "l1" }]);
    time.advance(RESUME_INTERVAL_MS);
    await settle();
    assert.deepEqual(server.resumes.map((entry) => entry.point.intent), [{ line: "l1" }, { line: "l3" }]);
    assert.deepEqual(server.resumes[1], {
      projectId: "p1",
      point: { module: "acme.tilemap", document: "d1", label: { key: "resume.line", values: { line: 3 } }, intent: { line: "l3" } },
    });
  });

  it("tell the latest resume point of the session before the server has it, and after it was written", async () => {
    const server = profileServer();
    const time = manualClock();
    const { bridge } = bridgeWith({ profiles: server.requests, clock: time.clock });
    bridge.setUser(ADA);
    const point = (line: number) => ({ label: { key: "resume.line", values: { line } }, intent: { line: `l${line}` } });
    assert.equal(bridge.latestResume("p1"), null);
    bridge.reportResumePoint("p1", "d1", "acme.tilemap", point(1));
    bridge.reportResumePoint("p1", "d1", "acme.tilemap", point(2));
    await settle();
    assert.deepEqual(server.resumes.map((entry) => entry.point.intent), [{ line: "l1" }]);
    assert.deepEqual(bridge.latestResume("p1")?.intent, { line: "l2" }, "the one still waiting to be written");
    time.advance(RESUME_INTERVAL_MS);
    await settle();
    assert.deepEqual(bridge.latestResume("p1")?.intent, { line: "l2" }, "the one written last");
    assert.equal(bridge.latestResume("p2"), null);
    bridge.setUser({ ...ADA, username: "bob", displayName: "Bob" });
    assert.equal(bridge.latestResume("p1"), null, "another user starts without one");
  });
});

describe("project languages", () => {
  it("load with the first listener, are read again on refresh, and keep their object while unchanged", async () => {
    const server = profileServer();
    server.setLanguages({ source: "en", languages: ["en", "ja"] });
    const { bridge } = bridgeWith({ profiles: server.requests });
    bridge.setUser(ADA);
    assert.equal(bridge.projectLanguages("p1").status, "loading");
    let heard = 0;
    bridge.subscribeProjectLanguages("p1", () => (heard += 1));
    await settle();
    const ready = bridge.projectLanguages("p1");
    assert.deepEqual(ready, { status: "ready", languages: { source: "en", languages: ["en", "ja"] } });
    bridge.refreshProjectLanguages("p1");
    await settle();
    assert.equal(bridge.projectLanguages("p1"), ready);
    server.setLanguages({ source: "en", languages: ["en", "ja", "de"] });
    bridge.refreshProjectLanguages("p1");
    await settle();
    assert.deepEqual(bridge.projectLanguages("p1").languages.languages, ["en", "ja", "de"]);
    assert.equal(heard, 2);
  });
});

describe("person activities", () => {
  it("say nothing is chosen without a source, and come from the shell's source with one", () => {
    assert.deepEqual(bridgeWith().bridge.personActivities("p1"), { status: "ready", activities: null });
    const chosen = Object.freeze({ status: "ready" as const, activities: Object.freeze(["acme.voice:record"]) });
    const asked: string[] = [];
    const { bridge } = bridgeWith({
      personActivities: {
        get: () => chosen,
        subscribe: (projectId) => {
          asked.push(projectId);
          return () => undefined;
        },
      },
    });
    bridge.subscribePersonActivities("p2", () => undefined);
    assert.equal(bridge.personActivities("p2"), chosen);
    assert.deepEqual(asked, ["p2"]);
  });
});

describe("shortcuts", () => {
  it("keep what each document's view reported, tell listeners, and forget a view that is gone", () => {
    const { bridge } = bridgeWith();
    let heard = 0;
    bridge.subscribeShortcuts(() => (heard += 1));
    const groups = [{ title: "Map", shortcuts: [{ keys: "B", action: "Brush" }] }];
    bridge.reportShortcuts("d1", "acme.tilemap", groups);
    assert.deepEqual(bridge.shortcuts("d1"), groups);
    assert.equal(bridge.shortcuts("d2"), null);
    bridge.reportShortcuts("d1", "acme.tilemap", null);
    bridge.reportShortcuts("d1", "acme.tilemap", null);
    assert.equal(bridge.shortcuts("d1"), null);
    assert.equal(heard, 2);
  });
});

describe("project work", () => {
  const summary = (id: string, done: number): DocumentSummaryView => ({
    id, module: "m.x", type: "t", name: id, version: 1, dataVersion: 1, updatedAt: "2026-11-26T00:00:00Z", updatedBy: null,
    progress: [{ kind: "LANGUAGE", id: "ja", done, total: 4 }],
    work: [],
  });

  it("is loading until a listener starts the first read, then ready with the documents", async () => {
    const loads: string[] = [];
    const { bridge } = bridgeWith({
      loadDocuments: async (projectId) => {
        loads.push(projectId);
        return [summary("a", 1)];
      },
    });
    const loading = bridge.projectWork("p1");
    assert.equal(loading.status, "loading");
    assert.equal(bridge.projectWork("p1"), loading);
    assert.deepEqual(loads, []);
    let heard = 0;
    bridge.subscribeProjectWork("p1", () => (heard += 1));
    await settle();
    assert.deepEqual(loads, ["p1"]);
    assert.equal(bridge.projectWork("p1").status, "ready");
    assert.deepEqual(bridge.projectWork("p1").documents.map((document) => document.id), ["a"]);
    assert.equal(bridge.projectWork("p1"), bridge.projectWork("p1"));
    assert.equal(heard, 1);
    bridge.subscribeProjectWork("p1", () => undefined);
    await settle();
    assert.deepEqual(loads, ["p1"]);
  });

  it("keeps the last documents on a failed read and does not notify for an unchanged one", async () => {
    let fail = false;
    const { bridge } = bridgeWith({
      loadDocuments: async () => {
        if (fail) {
          throw new Error("offline");
        }
        return [summary("a", 1)];
      },
    });
    let heard = 0;
    bridge.subscribeProjectWork("p1", () => (heard += 1));
    await settle();
    bridge.refreshProjectWork("p1");
    await settle();
    assert.equal(heard, 1);
    fail = true;
    bridge.refreshProjectWork("p1");
    await settle();
    assert.equal(bridge.projectWork("p1").status, "error");
    assert.equal(bridge.projectWork("p1").documents.length, 1);
    fail = false;
    bridge.refreshProjectWork("p1");
    await settle();
    assert.equal(bridge.projectWork("p1").status, "ready");
  });

  it("reads again on focus for watched projects, and takes a saved document's progress at once", async () => {
    let reads = 0;
    const harness = bridgeWith({
      loadDocuments: async (projectId) => {
        reads += projectId === "watched" ? 1 : 100;
        return [summary("a", 1)];
      },
    });
    const { bridge } = harness;
    const stop = bridge.subscribeProjectWork("watched", () => undefined);
    await settle();
    harness.focus();
    await settle();
    assert.equal(reads, 2);
    stop();
    bridge.subscribeProjectWork("other", () => undefined)();
    await settle();
    reads = 0;
    harness.focus();
    await settle();
    assert.equal(reads, 0);
    let heard = 0;
    bridge.subscribeProjectWork("watched", () => (heard += 1));
    bridge.documentSaved(summary("a", 3));
    assert.equal(heard, 1);
    assert.equal(bridge.projectWork("watched").documents[0]?.progress[0]?.done, 3);
    bridge.documentSaved(summary("unknown", 3));
    assert.equal(heard, 1);
  });

  it("drops the work of the previous user and ignores a read that was asked for before", async () => {
    let release: (documents: DocumentSummaryView[]) => void = () => undefined;
    const { bridge } = bridgeWith({
      loadDocuments: () => new Promise((resolve) => (release = resolve)),
    });
    bridge.setUser({ username: "ada", displayName: "Ada", administrator: false });
    bridge.subscribeProjectWork("p1", () => undefined);
    bridge.setUser({ username: "grace", displayName: "Grace", administrator: false });
    release([summary("late", 1)]);
    await settle();
    assert.equal(bridge.projectWork("p1").status, "loading");
  });
});

describe("content history", () => {
  it("names a restore in the change kind header and sends no header for an edit", async () => {
    const headers: (string | null)[] = [];
    const { bridge } = bridgeWith({
      protocol: createDocumentProtocol({
        fetch: async (_url, init) => {
          headers.push(new Headers(init?.headers).get("Parison-Change-Kind"));
          return Response.json({ summary: { id: "d", module: "m.x", type: "t", name: "d", version: 2, dataVersion: 1, updatedAt: "2026-11-27T00:00:00Z", updatedBy: null, progress: [], work: [] }, content: {} });
        },
        csrfToken: () => null,
        messages: { network: () => "offline", malformed: () => "unreadable", status: (status) => `status ${status}` },
        now: () => 0,
      }),
    });
    assert.equal((await bridge.saveContent("p", "d", {}, 1, 1, "restore")).kind, "saved");
    await bridge.saveContent("p", "d", {}, 1, 1);
    await bridge.saveContent("p", "d", {}, 1, 1, "edit");
    assert.deepEqual(headers, ["restore", null, null]);
  });

  it("turns the server's changes into the SDK's shape, with the path's segments", async () => {
    const queries: unknown[] = [];
    const { bridge } = bridgeWith({
      history: {
        history: async (projectId, documentId, query) => {
          queries.push([projectId, documentId, query]);
          return [
            {
              id: "c2",
              path: "/entries/{e1}/texts/ja/text",
              kind: "RESTORE",
              revision: 7,
              dataVersion: 2,
              at: "2026-11-27T10:00:00Z",
              user: { username: "aiko", displayName: "Aiko Tanaka", colorIndex: 0 },
              before: { state: "PRESENT", value: "火を灯せ！", length: null },
              after: { state: "TOO_LARGE", value: null, length: 20000 },
              restorable: false,
            },
            {
              id: "c1",
              path: "/note",
              kind: "EDIT",
              revision: 6,
              dataVersion: 2,
              at: "2026-11-27T09:00:00Z",
              user: null,
              before: { state: "ABSENT", value: null, length: null },
              after: { state: "PRESENT", value: null, length: null },
              restorable: true,
            },
          ];
        },
        lastChanges: async () => ({ "/note": { user: { username: "mara", displayName: "Mara", colorIndex: 1 }, at: "2026-11-27T09:00:00Z" } }),
      },
    });
    const revisions = await bridge.readHistory("p", "d", { path: "/entries/{e1}", limit: 20 });
    assert.deepEqual(queries, [["p", "d", { path: "/entries/{e1}", limit: 20 }]]);
    assert.deepEqual(revisions[0], {
      id: "c2",
      path: "/entries/{e1}/texts/ja/text",
      segments: ["entries", { id: "e1" }, "texts", "ja", "text"],
      kind: "restore",
      revision: 7,
      dataVersion: 2,
      at: "2026-11-27T10:00:00Z",
      user: { username: "aiko", displayName: "Aiko Tanaka" },
      before: { state: "present", value: "火を灯せ！" },
      after: { state: "tooLarge", length: 20000 },
      restorable: false,
    });
    assert.deepEqual(revisions[1]?.before, { state: "absent" });
    assert.deepEqual(revisions[1]?.after, { state: "present", value: null });
    assert.equal(revisions[1]?.user, null);
    const last = await bridge.readLastChanges("p", "d", "");
    assert.deepEqual([...last], [["/note", { user: { username: "mara", displayName: "Mara" }, at: "2026-11-27T09:00:00Z" }]]);
  });

  it("reports the server's history retention, and none when it cannot be read", async () => {
    const history = { history: async () => [], lastChanges: async () => ({}) };
    const known = bridgeWith({ history: { ...history, retention: async () => ({ retentionDays: 90, maxEntriesPerPath: 50 }) } });
    assert.deepEqual(await known.bridge.readHistoryRetention(), { days: 90, maxPerPath: 50 });
    const failing = bridgeWith({
      history: {
        ...history,
        retention: async () => {
          throw new Error("offline");
        },
      },
    });
    assert.equal(await failing.bridge.readHistoryRetention(), null);
    assert.equal(await bridgeWith({ history }).bridge.readHistoryRetention(), null);
  });
});

describe("described extension points and reference uses", () => {
  /**
   * Replaces the global fetch for one test, answering each request with a function of its address.
   *
   * @param answer - the response for an address
   * @param run - the test, after which the original fetch is put back
   * @returns the addresses requested, in order
   */
  async function withFetch(answer: (url: string) => Response, run: () => Promise<void>): Promise<string[]> {
    const urls: string[] = [];
    const original = globalThis.fetch;
    globalThis.fetch = async (input: string | URL | Request) => {
      const url = typeof input === "string" ? input : input instanceof URL ? input.href : input.url;
      urls.push(url);
      return answer(url);
    };
    try {
      await run();
    } finally {
      globalThis.fetch = original;
    }
    return urls;
  }

  /**
   * Makes a problem response.
   *
   * @param status - the status
   * @returns the response
   */
  function problem(status: number): Response {
    return Response.json({ title: "Refused", status }, { status, headers: { "Content-Type": "application/problem+json" } });
  }

  it("reads a point's contributions from the server, and a point nobody declares as null", async () => {
    const { bridge } = bridgeWith();
    const urls = await withFetch(
      (url) => url.endsWith("/object-kinds@1")
        ? Response.json({ point: "core.map/object-kinds@1", items: [{ contributor: "acme.npc", data: { name: "Spot" } }] })
        : problem(404),
      async () => {
        assert.deepEqual(await bridge.readExtensions?.("p 1", "core.map/object-kinds@1"), [{ contributor: "acme.npc", data: { name: "Spot" } }]);
        assert.equal(await bridge.readExtensions?.("p 1", "acme.nobody/things@2"), null);
      },
    );
    assert.deepEqual(urls, ["/api/v1/projects/p%201/extensions/core.map/object-kinds@1", "/api/v1/projects/p%201/extensions/acme.nobody/things@2"]);
  });

  it("reads the uses of a target with the target encoded, and an undeclared kind as null", async () => {
    const { bridge } = bridgeWith();
    const urls = await withFetch(
      (url) => url.includes("kind=core.map%2Flocation")
        ? Response.json({
            inUse: true,
            documents: [{ id: "q1", module: "acme.quest", type: "quest", name: "Bakery", folder: "f1", location: "Quests" }],
            inTrash: false,
          })
        : problem(404),
      async () => {
        assert.deepEqual(await bridge.readReferenceUses?.("p", "core.map/location", "m1#door 2"), {
          inUse: true,
          inTrash: false,
          documents: [{ id: "q1", module: "acme.quest", type: "quest", name: "Bakery", location: "Quests" }],
        });
        assert.equal(await bridge.readReferenceUses?.("p", "acme.nobody/thing", "t"), null);
      },
    );
    assert.equal(urls[0], "/api/v1/projects/p/references/uses?kind=core.map%2Flocation&target=m1%23door+2");
  });

  it("reads the uses of some layers, each named in the address", async () => {
    const { bridge } = bridgeWith();
    const urls = await withFetch(
      () => Response.json({
        inUse: true,
        documents: [{ id: "c1", module: "core.npc", type: "character", name: "Mira", folder: null, location: "" }],
        inTrash: false,
      }),
      async () => {
        assert.deepEqual(await bridge.readLayerUses?.("p", "m1", "objects", ["a", "b"]), {
          inUse: true,
          inTrash: false,
          documents: [{ id: "c1", module: "core.npc", type: "character", name: "Mira", location: "" }],
        });
      },
    );
    assert.equal(urls[0], "/api/v1/projects/p/documents/m1/parts/layer-uses?kind=objects&layer=a&layer=b");
  });

  it("rejects when the server refuses otherwise or cannot be reached", async () => {
    const { bridge } = bridgeWith();
    await withFetch(() => problem(500), async () => {
      await assert.rejects(bridge.readExtensions?.("p", "core.map/object-kinds@1") ?? Promise.resolve(), { status: 500 });
      await assert.rejects(bridge.readReferenceUses?.("p", "core.map/location", "m1#door") ?? Promise.resolve(), { status: 500 });
    });
    const offline = bridgeWith({
      extensions: {
        extensions: () => Promise.reject(new TypeError("offline")),
        referenceUses: () => Promise.reject(new TypeError("offline")),
        layerUses: () => Promise.reject(new TypeError("offline")),
      },
    });
    await assert.rejects(offline.bridge.readExtensions?.("p", "core.map/object-kinds@1") ?? Promise.resolve(), TypeError);
    await assert.rejects(offline.bridge.readReferenceUses?.("p", "core.map/location", "m1#door") ?? Promise.resolve(), TypeError);
  });
});

describe("module actions", () => {
  /** What the stubbed server received. */
  interface Sent {
    readonly url: string;
    readonly method: string;
    readonly csrf: string | null;
    readonly body: unknown;
  }

  /**
   * Runs `run` against a stubbed server and a page with a CSRF cookie, and restores both afterwards.
   *
   * @param answer - the server's answer
   * @param run - the code under test
   * @returns what the server received
   */
  async function withServer(answer: () => Response, run: () => Promise<void>): Promise<Sent[]> {
    const sent: Sent[] = [];
    const original = globalThis.fetch;
    const page = globalThis as { document?: unknown };
    const hadDocument = "document" in page;
    const originalDocument = page.document;
    page.document = { cookie: "XSRF-TOKEN=t%201" };
    globalThis.fetch = async (input: string | URL | Request, init?: RequestInit) => {
      const url = typeof input === "string" ? input : input instanceof URL ? input.href : input.url;
      sent.push({
        url,
        method: init?.method ?? "GET",
        csrf: new Headers(init?.headers).get("X-XSRF-TOKEN"),
        body: JSON.parse(String(init?.body)),
      });
      return answer();
    };
    try {
      await run();
    } finally {
      globalThis.fetch = original;
      if (hadDocument) {
        page.document = originalDocument;
      } else {
        delete page.document;
      }
    }
    return sent;
  }

  it("posts version and input to the module's action with the CSRF token and resolves with the output", async () => {
    const { bridge } = bridgeWith();
    const sent = await withServer(() => Response.json({ output: { changed: 2 }, stored: 2 }), async () => {
      assert.deepEqual(await bridge.runAction?.("p 1", "acme.dialogue.key_rename", 3, { from: "a", to: "b" }), { changed: 2 });
    });
    assert.deepEqual(sent, [{
      url: "/api/v1/projects/p%201/modules/acme.dialogue/actions/key_rename",
      method: "POST",
      csrf: "t 1",
      body: { version: 3, input: { from: "a", to: "b" } },
    }]);
  });

  it("rejects with the server's sentence when the server refuses the run, and refuses an id without a module", async () => {
    const { bridge } = bridgeWith();
    await withServer(
      () => Response.json(
        { title: "Unprocessable", status: 422, detail: "The key old does not exist; nothing was changed." },
        { status: 422, headers: { "Content-Type": "application/problem+json" } },
      ),
      async () => {
        await assert.rejects(bridge.runAction?.("p", "acme.dialogue.key_rename", 1, {}) ?? Promise.resolve(), {
          status: 422,
          message: "The key old does not exist; nothing was changed.",
        });
      },
    );
    const calls: string[] = [];
    const seam = bridgeWith({ actions: { run: (_p, module, name) => {
      calls.push(`${module}/${name}`);
      return Promise.resolve({ output: null, stored: 0 });
    } } });
    await assert.rejects(seam.bridge.runAction?.("p", "rename", 1, {}) ?? Promise.resolve(), /not an action id/);
    await assert.rejects(seam.bridge.runAction?.("p", "acme.", 1, {}) ?? Promise.resolve(), /not an action id/);
    assert.deepEqual(calls, []);
  });
});
