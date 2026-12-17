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
 * Drives the shell's real bridge and real document protocol over a fake `fetch`: what each writing method sends, what
 * the editor gets of the server's answer, and that no method of the contract has an argument nobody takes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import { after, before, describe, it } from "node:test";

import type { DocumentHandle } from "@parison/module-sdk";
import { documentType } from "@parison/module-sdk";
import type { DocumentStore, DocumentSummaryView, HostBridge, ProblemResult } from "@parison/module-sdk/host";
import { createDocumentStoreRegistry, PROBLEM_TYPES, WRITE_REFUSED_TYPE } from "@parison/module-sdk/host";
import { createFakeHost, DOCUMENT_TIMING, fakeHostBridge, type FakeHost } from "@parison/module-sdk/testing";

import { patchPreferences, putResumePoint } from "../../api/profile.ts";
import { createDocumentProtocol, type DocumentProtocol } from "../runtime/protocol.ts";
import { createShellBridge, type ShellBridge } from "./bridge.ts";
import { createShellComments } from "./comments.ts";
import { PREFERENCE_WRITE_DELAY_MS } from "./profileState.ts";
import { createShellSuggestions } from "./suggestions.ts";

/** A request as the server gets it. */
interface Sent {
  readonly method: string;
  readonly url: string;
  readonly kind: string | null;
  readonly module: string | null;
  readonly body: unknown;
}

/** Sends a request, as `window.fetch` does. */
type Fetch = (input: string, init: RequestInit) => Promise<Response>;

/** The sentences of the protocol. */
const MESSAGES = { network: () => "offline", malformed: () => "unreadable", status: (status: number) => `status ${status}` };

/** The summary of every answer. */
const SUMMARY: DocumentSummaryView = {
  id: "d 1", module: "acme.notes", type: "scene", name: "Scene", version: 5, dataVersion: 2, updatedAt: "2026-11-27T00:00:00Z",
  updatedBy: null, saveId: "save-1", progress: [], work: [],
};

/**
 * Makes the shell's bridge with its real protocol, requests, comments and suggestions. The clock, the storage and the
 * messages are a fake host's, whose person uses it.
 *
 * @param host - the host
 * @param fetch - answers the document protocol
 * @param browser - the host whose browser the page runs in: its storage, channels and locks
 * @returns the bridge
 */
function bridgeOver(host: FakeHost, fetch: Fetch, browser = host): ShellBridge {
  const fake = fakeHostBridge(host);
  const own = fakeHostBridge(browser);
  const bridge = createShellBridge({
    sdkVersion: "0.1.0",
    protocol: createDocumentProtocol({ fetch, csrfToken: () => "token", messages: MESSAGES, now: () => fake.clock.now() }),
    clock: fake.clock,
    messages: { register: (namespace, catalogs) => fake.registerMessages(namespace, catalogs), translate: (namespace, key, values, language) => fake.translate(namespace, key, values, language) },
    language: { get: () => fake.language(), subscribe: (listener) => fake.subscribeLanguage(listener) },
    theme: { get: () => fake.theme(), subscribe: (listener) => fake.subscribeTheme(listener) },
    activity: (listener) => fake.subscribeActivity(listener),
    toast: (toast) => fake.toast(toast),
    loadRole: () => Promise.resolve("EDITOR"),
    storage: () => own.storage(),
    loadDocuments: () => Promise.resolve([]),
    channel: (name) => own.channel(name),
    locks: () => own.locks?.() ?? null,
    documentSaved: () => undefined,
    sessionExpired: () => undefined,
    profiles: {
      loadPreferences: () => Promise.resolve({}),
      patchPreferences,
      putResumePoint,
      loadLanguages: () => Promise.resolve({ source: null, languages: [] }),
    },
    openDocument: () => undefined,
    openPlace: () => undefined,
    preferencesRefused: () => undefined,
    comments: createShellComments(() => null),
    suggestions: createShellSuggestions(),
  });
  bridge.setUser({ ...fake.currentUser(), administrator: false });
  bridge.setRole(PROJECT, "EDITOR");
  return bridge;
}

/** The project of every test, with a name that needs encoding. */
const PROJECT = "p 1";

/** The path of the document of the request tests. */
const DOCUMENT_PATH = "/api/v1/projects/p%201/documents/d%201";

/** A call of a writing method of the bridge with a value for every argument, and the request the server must get. */
type Write = readonly [name: string, write: (bridge: ShellBridge) => unknown, sent: Partial<Sent>];

// Every writing method of the bridge and of what the bridge hands out.
const WRITES: readonly Write[] = [
  ["saveContent", (bridge) => bridge.saveContent(PROJECT, "d 1", { a: 1 }, 4, 2, "restore", "save-1"),
    { method: "PUT", url: `${DOCUMENT_PATH}/content`, kind: "restore", body: { content: { a: 1 }, version: 4, dataVersion: 2, saveId: "save-1" } }],
  ["saveContent without an id", (bridge) => bridge.saveContent(PROJECT, "d 1", { a: 1 }, 4, 2),
    { method: "PUT", url: `${DOCUMENT_PATH}/content`, kind: null, body: { content: { a: 1 }, version: 4, dataVersion: 2 } }],
  ["migrateContent", (bridge) => bridge.migrateContent(PROJECT, "d 1", { a: 1 }, 2),
    { method: "POST", url: `${DOCUMENT_PATH}/migrations`, body: { content: { a: 1 }, dataVersion: 2 } }],
  ["savePartChanges",
    (bridge) => bridge.savePartChanges(PROJECT, "d 1",
      { dataVersion: 2, head: { content: { h: 1 }, baseRevision: 3 }, parts: [{ key: "a/b", content: null, baseRevision: 6 }], saveId: "save_1" }, "restore"),
    { method: "PATCH", url: `${DOCUMENT_PATH}/parts`, kind: "restore",
      body: { dataVersion: 2, head: { content: { h: 1 }, baseRevision: 3 }, parts: [{ key: "a/b", content: null, baseRevision: 6 }], saveId: "save_1" } }],
  ["restoreParts", (bridge) => bridge.restoreParts(PROJECT, "d 1", { at: "2026-11-27T00:00:00Z", key: "a/b" }),
    { method: "POST", url: `${DOCUMENT_PATH}/parts/restore`, body: { at: "2026-11-27T00:00:00Z", key: "a/b" } }],
  ["runAction", (bridge) => bridge.runAction?.(PROJECT, "acme.notes.sort", 3, { by: "name" }),
    { method: "POST", url: "/api/v1/projects/p%201/modules/acme.notes/actions/sort", body: { version: 3, input: { by: "name" } } }],
  ["setPreference", (bridge) => bridge.setPreference(PROJECT, "acme.notes", "zoom", 2, "acme.notes"),
    { method: "PATCH", url: "/api/v1/projects/p%201/me/preferences/acme.notes", module: "acme.notes", body: { zoom: 2 } }],
  ["reportResumePoint",
    (bridge) => bridge.reportResumePoint(PROJECT, "d 1", "acme.notes", { label: { key: "at", values: { n: 1 } }, intent: { step: "s1" } }),
    { method: "PUT", url: "/api/v1/projects/p%201/me/profile/resume",
      body: { module: "acme.notes", document: "d 1", label: { key: "at", values: { n: 1 } }, intent: { step: "s1" } } }],
  ["comments.create", (bridge) => bridge.comments?.()?.create(PROJECT, "d 1", { anchor: { path: "/a" }, body: "Why?", images: [{ asset: "f", name: "f.png" }] } as never),
    { method: "POST", url: `${DOCUMENT_PATH}/comments`, body: { anchor: { path: "/a" }, body: "Why?", images: [{ asset: "f", name: "f.png" }] } }],
  ["comments.reply", (bridge) => bridge.comments?.()?.reply(PROJECT, "d 1", "t1", { body: "So" }),
    { method: "POST", url: `${DOCUMENT_PATH}/comments/t1/replies`, body: { body: "So" } }],
  ["comments.setResolved", (bridge) => bridge.comments?.()?.setResolved(PROJECT, "d 1", "t1", true),
    { method: "POST", url: `${DOCUMENT_PATH}/comments/t1/resolve` }],
  ["comments.edit", (bridge) => bridge.comments?.()?.edit(PROJECT, "d 1", "t1", "c1", { body: "Now" }),
    { method: "PATCH", url: `${DOCUMENT_PATH}/comments/t1/comments/c1`, body: { body: "Now" } }],
  ["comments.remove", (bridge) => bridge.comments?.()?.remove(PROJECT, "d 1", "t1", "c1"),
    { method: "DELETE", url: `${DOCUMENT_PATH}/comments/t1/comments/c1` }],
  ["suggestions.accept", (bridge) => bridge.suggestions?.()?.accept(PROJECT, "s1"),
    { method: "POST", url: "/api/v1/projects/p%201/suggestions/s1/accept" }],
  ["suggestions.reject", (bridge) => bridge.suggestions?.()?.reject(PROJECT, "s1"),
    { method: "POST", url: "/api/v1/projects/p%201/suggestions/s1/reject" }],
  ["suggestions.acceptAll", (bridge) => bridge.suggestions?.()?.acceptAll(PROJECT, "d 1", "call"),
    { method: "POST", url: "/api/v1/projects/p%201/suggestions/accept?call=call&document=d+1" }],
];

/** How many arguments each method of a contract has; the compiler refuses a count that is not the contract's. */
type ArgumentCounts<C> = { readonly [K in keyof C as C[K] extends (...args: never) => unknown ? K : never]: C[K] extends (...args: infer P) => unknown ? Required<P>["length"] : never };

/** The arguments of the bridge's methods. A parameter added to the contract must be counted here and taken by the bridge. */
const BRIDGE_ARGUMENTS: ArgumentCounts<Required<HostBridge>> = {
  currentUser: 0, permissions: 1, subscribePermissions: 2, refreshPermissions: 1, effectiveAccess: 1, workingLanguage: 1,
  subscribeWorkingLanguage: 2, setWorkingLanguage: 2, preferences: 2, subscribePreferences: 2, setPreference: 5, viewIntent: 1,
  subscribeViewIntent: 2, openDocument: 2, openPlace: 1, reportResumePoint: 4, reportShortcuts: 3, personActivities: 1,
  subscribePersonActivities: 2, projectLanguages: 1, subscribeProjectLanguages: 2, projectWork: 1, subscribeProjectWork: 2,
  refreshProjectWork: 1, language: 0, subscribeLanguage: 1, theme: 0, subscribeTheme: 1, subscribeActivity: 1, toast: 1,
  confirm: 1, registerMessages: 2, translate: 4, hasMessages: 1, readDocument: 4, saveContent: 7, readHistory: 4,
  readLastChanges: 4, readHistoryRetention: 0, migrateContent: 4, readPartIndex: 4, readParts: 4, savePartChanges: 4,
  restoreParts: 3, searchObjects: 4, readStrokes: 4, readStrokeCells: 4, documentSaved: 1, sessionExpired: 0, person: 0, storage: 0,
  channel: 1, locks: 0, live: 0, assets: 0, readExtensions: 3, readReferenceUses: 4, readLayerUses: 4, runAction: 4, comments: 0,
  suggestions: 0, problems: 0,
};

/** The arguments of the protocol's methods. */
const PROTOCOL_ARGUMENTS: ArgumentCounts<DocumentProtocol> = {
  read: 4, save: 7, migrate: 4, readPartIndex: 4, readParts: 4, saveParts: 4, restoreParts: 3, searchObjects: 4,
};

describe("what the server gets of the bridge's writing methods", () => {
  const window = { fetch: globalThis.fetch, document: (globalThis as { document?: unknown }).document };
  const sent: Sent[] = [];
  const record: Fetch = (url, init) => {
    const headers = new Headers(init.headers);
    sent.push({
      method: init.method ?? "GET", url, kind: headers.get("Parison-Change-Kind"), module: headers.get("Parison-Module"),
      body: typeof init.body === "string" ? JSON.parse(init.body) : undefined,
    });
    return Promise.resolve(Response.json({ summary: SUMMARY, content: {}, dataVersion: 2, headRevision: 1, head: null, parts: [] }));
  };

  before(() => Object.assign(globalThis, { fetch: record, document: { cookie: "" } }));
  after(() => Object.assign(globalThis, window));

  for (const [name, write, expected] of WRITES) {
    it(`${name}: every argument`, async () => {
      const host = createFakeHost();
      sent.length = 0;
      await write(bridgeOver(host, record));
      await host.clock.advance(PREFERENCE_WRITE_DELAY_MS);
      assert.equal(sent.length, 1);
      assert.deepEqual(sent[0], { kind: null, module: null, body: undefined, ...expected });
    });
  }

  it("no method of the bridge or the protocol leaves an argument of its contract out", () => {
    const bridge = bridgeOver(createFakeHost(), record);
    const protocol = createDocumentProtocol({ fetch: record, csrfToken: () => null, messages: MESSAGES, now: () => 0 });
    const taken = (contract: object, counts: object) =>
      Object.fromEntries(Object.keys(counts).map((name) => [name, (contract as Record<string, { readonly length: number }>)[name]?.length]));
    assert.deepEqual(taken(bridge, BRIDGE_ARGUMENTS), BRIDGE_ARGUMENTS);
    assert.deepEqual(taken(protocol, PROTOCOL_ARGUMENTS), PROTOCOL_ARGUMENTS);
  });
});

describe("what the editor gets of the server's refusals", () => {
  /**
   * Saves a whole document that the server refuses.
   *
   * @param status - the answer's status
   * @param body - the problem document
   * @returns the outcome
   */
  async function refusedWith(status: number, body: object): Promise<ProblemResult> {
    const bridge = bridgeOver(createFakeHost(), () => Promise.resolve(Response.json({ status, ...body }, { status })));
    const result = await bridge.saveContent(PROJECT, "d 1", {}, 1, 1);
    assert.equal(result.kind, "problem");
    return result as ProblemResult;
  }

  it("the places and parts a rule refused", async () => {
    const refused = [{ path: "/steps/{s1}/text" }, { part: "grid/ground/3,-2", objectId: null }];
    assert.deepEqual(await refusedWith(403, { type: WRITE_REFUSED_TYPE, detail: "Not yours.", refused }),
      { kind: "problem", problem: "write-refused", status: 403, message: "Not yours.", refused });
  });

  it("the layers in use that a save would remove", async () => {
    const usedLayers = [{ kind: "acme.map/layer", layer: "l1", documents: [{ id: "d2", module: "acme.map", type: "map", name: "Harbor", location: "" }] }];
    const result = await refusedWith(409, { type: "urn:parison:problem:edit-refused", detail: "In use.", usedLayers });
    assert.deepEqual(result.usedLayers, usedLayers);
  });
});

/** The scene two people edit, saved whole. */
interface Scene {
  readonly steps: readonly { readonly id: string; readonly text: string }[];
}

/** The scene's type. */
const SCENE = documentType<Scene>("acme.notes", "scene", {});

/** Another person. */
const ADA = { username: "ada", displayName: "Ada" } as const;

/** One person with the scene open. */
interface Person {
  readonly host: FakeHost;
  readonly store: DocumentStore;
  readonly bodies: readonly { readonly saveId?: string }[];
  handle(): DocumentHandle<Scene>;
  write(text: string): void;
  dropAnswers(count: number): void;
}

/**
 * Opens the scene for a person whose store reaches the shared server only through the real bridge and protocol: the
 * fake `fetch` reads each request as the server does, has it done and answers in the server's form.
 *
 * @param peer - whose server to use, or `null` for a new one with the scene
 * @param options - the options of the person's host
 * @param browser - the host whose browser the person uses, by default that of their own host
 * @param content - the content of a new scene, by default one step
 * @returns the person's open scene
 */
function openScene(peer: Person | null, options: Parameters<typeof createFakeHost>[0] = {}, browser?: FakeHost, content: unknown = { steps: [{ id: "s1", text: "One" }] }): Person {
  const host = createFakeHost(peer === null ? options : { ...options, peer: peer.host });
  if (peer === null) {
    host.server.add({ id: "d1", module: "acme.notes", type: "scene", name: "Scene", content });
  }
  const server = fakeHostBridge(host);
  const bodies: { readonly saveId?: string }[] = [];
  let dropped = 0;
  const fetch: Fetch = async (_url, init) => {
    const headers = new Headers(init.headers);
    if (init.method === "GET") {
      const known = /^"v(\d+)"/.exec(headers.get("If-None-Match") ?? "")?.[1];
      const result = await server.readDocument(PROJECT, "d1", known === undefined ? null : Number(known));
      return result.kind === "read" ? Response.json(result.read) : new Response(null, { status: result.kind === "unchanged" ? 304 : 500 });
    }
    const body = JSON.parse(init.body as string) as { content: unknown; version: number; dataVersion: number; saveId?: string };
    bodies.push(body);
    const result = await server.saveContent(PROJECT, "d1", body.content, body.version, body.dataVersion, undefined, body.saveId);
    if (dropped > 0) {
      dropped--;
      throw new TypeError("connection lost");
    }
    if (result.kind === "saved") {
      return Response.json(result.read);
    }
    const type = result.problem === "write-refused" ? WRITE_REFUSED_TYPE : PROBLEM_TYPES["version-conflict"];
    return Response.json({ type, status: result.status, detail: result.message, refused: result.refused }, { status: result.status });
  };
  const read = host.server.get("d1");
  assert.ok(read !== null);
  const store = createDocumentStoreRegistry(bridgeOver(host, fetch, browser)).open(PROJECT, read, SCENE as never);
  const handle = (): DocumentHandle<Scene> => store.getSnapshot().handle as DocumentHandle<Scene>;
  return {
    host, store, bodies, handle,
    write: (text) => handle().change((scene) => ({ ...scene, steps: scene.steps.map((step) => ({ ...step, text })) })),
    dropAnswers: (count) => {
      dropped = count;
    },
  };
}

/**
 * Returns the text the server holds.
 *
 * @param person - anyone with the scene open
 * @returns the text of the only step
 */
function storedText(person: Person): string | undefined {
  return (person.host.server.get("d1")?.content as Scene).steps[0]?.text;
}

describe("whole documents over the real bridge and protocol", () => {
  it("a colleague who decides against a saved text: the replaced person is told, and Undo puts the text back", async () => {
    const mira = openScene(null);
    const ada = openScene(mira, { user: ADA });
    ada.write("Ada's");
    mira.write("Mine");
    await ada.handle().flush();
    await mira.handle().flush();
    mira.handle().conflicts[0]?.keepMine();
    await mira.handle().flush();
    assert.equal(storedText(mira), "Mine");
    await ada.store.refresh();
    assert.equal(ada.host.toasts.length, 1);
    assert.equal(ada.host.toasts[0]?.action?.label, "Undo");
    ada.host.toasts[0]?.action?.run();
    await ada.handle().flush();
    assert.equal(storedText(mira), "Ada's");
    assert.deepEqual(mira.host.toasts, []);
  });

  it("a save whose answer was lost is stored once: its repeat carries the same id and is answered as saved", async () => {
    const mira = openScene(null);
    mira.dropAnswers(1);
    mira.write("Mine");
    assert.equal((await mira.handle().flush()).status, "failed");
    await mira.host.clock.advance(DOCUMENT_TIMING.retryFirstMs);
    assert.deepEqual(mira.handle().saveState, { status: "saved" });
    assert.equal(mira.host.server.get("d1")?.summary.version, 1);
    assert.equal(mira.bodies.length, 2);
    assert.match(mira.bodies[0]?.saveId ?? "", /^[A-Za-z0-9_-]{1,64}$/);
    assert.equal(mira.bodies[1]?.saveId, mira.bodies[0]?.saveId);
  });

  it("a save whose answer was lost, stored in the server's own form, is known by its id and is no conflict with what was typed since", async () => {
    const mira = openScene(null, {
      canonicalize: (content) => ({ steps: (content as Scene).steps.map((step) => ({ ...step, text: step.text.trim() })) }),
    });
    const ada = openScene(mira, { user: ADA });
    mira.dropAnswers(1);
    mira.write("Mine  ");
    await mira.handle().flush();
    mira.write("Later");
    await mira.store.refresh();
    assert.deepEqual(mira.handle().conflicts, []);
    await mira.handle().flush();
    await ada.store.refresh();
    assert.equal(storedText(mira), "Later");
    assert.equal(ada.handle().content.steps[0]?.text, "Later");
  });

  it("a place a rule refuses waits for the person instead of stopping every save", async () => {
    const mira = openScene(null);
    mira.host.server.restrict("d1", (path) => path === "/steps/{s1}/text");
    mira.handle().change(() => ({ steps: [{ id: "s1", text: "Not mine to change" }, { id: "s2", text: "New" }] }));
    await mira.handle().flush();
    await mira.handle().flush();
    assert.deepEqual((mira.host.server.get("d1")?.content as Scene).steps.map((step) => step.text), ["One", "New"]);
    assert.deepEqual(mira.handle().conflicts.map((conflict) => [conflict.mine, conflict.refused]), [["Not mine to change", true]]);
  });

  it("one person in two browsers: a save of the one is no conflict in the other and no word of a colleague, and both texts survive", async () => {
    const first = openScene(null);
    const second = openScene(first, {}, createFakeHost());
    first.write("First tab");
    await first.handle().flush();
    second.handle().change((scene) => ({ steps: [...scene.steps, { id: "s2", text: "Draft" }] }));
    await second.handle().flush();
    second.handle().change((scene) => ({ steps: scene.steps.map((step) => (step.id === "s2" ? { ...step, text: "Second tab" } : step)) }));
    second.dropAnswers(1);
    await second.handle().flush();
    first.write("First tab again");
    await first.handle().flush();
    await second.store.refresh();
    await second.handle().flush();
    await first.store.refresh();
    for (const tab of [first, second]) {
      assert.deepEqual(tab.handle().content.steps.map((step) => step.text), ["First tab again", "Second tab"]);
      assert.deepEqual(tab.handle().conflicts, []);
      assert.deepEqual(tab.host.toasts, []);
    }
  });

  it("saves on a page the browser calls insecure, where crypto.randomUUID is missing", async (context) => {
    context.mock.getter(globalThis, "crypto", () => ({ getRandomValues: (bytes: Uint8Array<ArrayBuffer>) => webcrypto.getRandomValues(bytes) }) as never);
    const mira = openScene(null);
    mira.write("Mine");
    assert.deepEqual(await mira.handle().flush(), { status: "saved" });
    assert.equal(storedText(mira), "Mine");
    assert.match(mira.bodies[0]?.saveId ?? "", /^[A-Za-z0-9_-]{1,59}$/);
  });

  describe("what a refusal and a decision leave behind", () => {
    /**
     * Makes the write rule that refuses everyone but Ada the places a path starts with.
     *
     * @param prefix - the start of the refused paths
     * @returns the rule
     */
    const refuseBelow = (prefix: string) => (path: string, by: { readonly username: string }): boolean => by.username !== ADA.username && path.startsWith(prefix);

    /**
     * Lists the steps of a person's content by text.
     *
     * @param person - the person
     * @returns the texts in order
     */
    const texts = (person: Person): readonly string[] => person.handle().content.steps.map((step) => step.text);

    /**
     * Types a text into a step.
     *
     * @param person - who types
     * @param id - the step
     * @param text - the text
     */
    const set = (person: Person, id: string, text: string): void => {
      person.handle().change((scene) => ({ steps: scene.steps.map((step) => (step.id === id ? { ...step, text } : step)) }));
    };

    it("a removed row the person may not change is held whole, at its place, and the rest of the document saves", async () => {
      const mira = openScene(null, {}, undefined, { steps: [{ id: "s1", text: "One" }, { id: "s2", text: "Two" }, { id: "s3", text: "Three" }] });
      mira.host.server.restrict("d1", refuseBelow("/steps/{s2}"));
      mira.handle().change((scene) => ({ steps: scene.steps.filter((step) => step.id !== "s2").map((step) => ({ ...step, text: `${step.text}!` })) }));
      await mira.handle().flush();
      await mira.handle().flush();
      assert.deepEqual(texts(mira), ["One!", "Two", "Three!"]);
      assert.deepEqual(mira.handle().conflicts.map((conflict) => [conflict.refused, conflict.mine]), [[true, undefined]]);
      assert.deepEqual((mira.host.server.get("d1")?.content as Scene).steps.map((step) => step.text), ["One!", "Two", "Three!"]);
      assert.deepEqual(mira.handle().saveState, { status: "saved" });
      assert.equal(mira.host.toasts.length, 1);
    });

    it("a removed object whose leaves a rule refuses is held whole at the outermost removed place", async () => {
      const first = { steps: [{ id: "s1", text: "One" }], extra: { inner: { text: "x" }, other: "y" } };
      const mira = openScene(null, {}, undefined, first);
      mira.host.server.restrict("d1", refuseBelow("/extra/inner"));
      mira.handle().change((scene) => ({ ...scene, extra: undefined, steps: scene.steps.map((step) => ({ ...step, text: "Changed" })) }) as never);
      await mira.handle().flush();
      await mira.handle().flush();
      assert.deepEqual((mira.handle().content as unknown as typeof first).extra, first.extra);
      assert.equal(mira.handle().conflicts.filter((conflict) => conflict.refused).length, 1);
      assert.equal(storedText(mira), "Changed");
      assert.deepEqual(mira.handle().saveState, { status: "saved" });
    });

    it("a refused save is no save that may have arrived: a colleague's change of the refused place before the second save is no second conflict", async () => {
      const mira = openScene(null, {}, undefined, { steps: [{ id: "s1", text: "One" }, { id: "s2", text: "Two" }] });
      let colleague = false;
      mira.host.server.restrict("d1", (path, by) => {
        const refused = refuseBelow("/steps/{s1}/text")(path, by);
        if (refused && !colleague) {
          // Another person's save lands while the refusal is on its way back.
          colleague = true;
          mira.host.server.edit("d1", (content) => ({ steps: (content as Scene).steps.map((step) => (step.id === "s1" ? { ...step, text: "Ada's" } : step)) }));
        }
        return refused;
      });
      mira.handle().change((scene) => ({ steps: scene.steps.map((step) => ({ ...step, text: step.id === "s1" ? "Mine" : "Two!" })) }));
      await mira.handle().flush();
      await mira.handle().flush();
      await mira.handle().flush();
      assert.ok(colleague);
      assert.equal(storedText(mira), "Ada's");
      assert.deepEqual(mira.handle().conflicts.map((conflict) => [conflict.refused, conflict.mine]), [[true, "Mine"]]);
      assert.deepEqual(mira.handle().saveState, { status: "saved" });
    });

    it("a text a colleague replaced in an ordinary save is not credited to the person whose decision came later", async () => {
      const mira = openScene(null, {}, undefined, { steps: [{ id: "s1", text: "One" }, { id: "s2", text: "Two" }] });
      const ada = openScene(mira, { user: ADA });
      const cy = openScene(mira, { user: { username: "cy", displayName: "Cy" } });
      const dan = openScene(mira, { user: { username: "dan", displayName: "Dan" } });
      set(ada, "s1", "Ada's");
      await ada.handle().flush();
      await mira.store.refresh();
      set(mira, "s1", "Mira's");
      await mira.handle().flush();
      set(dan, "s2", "Dan's");
      await dan.handle().flush();
      set(cy, "s2", "Cy's");
      await cy.handle().flush();
      cy.handle().conflicts[0]?.keepMine();
      await cy.handle().flush();
      assert.equal((mira.host.server.get("d1")?.content as Scene).steps[1]?.text, "Cy's");
      await ada.store.refresh();
      assert.deepEqual(ada.host.toasts, []);
      assert.equal(texts(ada)[0], "Mira's");
    });

    it("Try mine that a rule refuses is no decision: the next ordinary save is sent as an ordinary one", async () => {
      const mira = openScene(null, {}, undefined, { steps: [{ id: "s1", text: "One" }, { id: "s2", text: "Two" }] });
      const ada = openScene(mira, { user: ADA });
      set(mira, "s1", "Mine");
      set(ada, "s1", "Ada's");
      await ada.handle().flush();
      await mira.handle().flush();
      mira.host.server.restrict("d1", refuseBelow("/steps/{s1}"));
      mira.handle().conflicts[0]?.keepMine();
      await mira.handle().flush();
      mira.host.server.restrict("d1", null);
      const before = mira.bodies.length;
      set(mira, "s2", "Two!");
      await mira.handle().flush();
      assert.ok(mira.bodies.length > before);
      assert.doesNotMatch(mira.bodies.at(-1)?.saveId ?? "", /^keep_/);
    });

    it("a lost answer of a decision, known again by a read, leaves no decision pending", async () => {
      const mira = openScene(null, {}, undefined, { steps: [{ id: "s1", text: "One" }, { id: "s2", text: "Two" }] });
      const ada = openScene(mira, { user: ADA });
      set(mira, "s1", "Mine");
      set(ada, "s1", "Ada's");
      await ada.handle().flush();
      await mira.handle().flush();
      mira.dropAnswers(1);
      mira.handle().conflicts[0]?.keepMine();
      await mira.handle().flush();
      await mira.store.refresh();
      assert.equal(storedText(mira), "Mine");
      const before = mira.bodies.length;
      set(mira, "s2", "Two!");
      await mira.handle().flush();
      assert.ok(mira.bodies.length > before);
      assert.doesNotMatch(mira.bodies.at(-1)?.saveId ?? "", /^keep_/);
    });
  });
});
