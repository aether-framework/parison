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
 * Tests that work goes on after the person agreed to the server's legal documents: what was kept back while the
 * server refused every call is saved, without the window having to lose and regain focus.
 *
 * @remarks
 * The shell's real runtime, request layer and agreement step run against a small server that refuses everything while
 * a new version waits for agreement. The seeded test lets Ada write in the tested window and Ben save elsewhere,
 * while versions are published, agreed to here or in another tab, saves fail and the page is loaded again. At every
 * step each text Ada wrote is at the server, in her document or in her backup, and a missing agreement never makes
 * the document read as lost. Once everything is agreed to, the server holds what both wrote.
 *
 * @packageDocumentation
 */

import type { DocumentRead, DocumentStore } from "@parison/module-sdk/host";
import { LEGAL_AGREEMENT_REQUIRED_TYPE } from "@parison/module-sdk/host";
import { DOCUMENT_TIMING, patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { acceptShown, legalGateState, resetLegalGate } from "@/legal/gate";
import { moduleRuntime, openDocument, resumeDocuments } from "@/modules/runtime/runtime";

import { chaos, type ChaosFailure, type Random } from "../../test/chaos.test-support";

/** The project of the test. */
const PROJECT = "p1";

/** The fields Ada writes; Ben writes `ben`. */
const ADA_FIELDS = ["title", "note"] as const;

/** A document of the test. */
type Content = Readonly<Record<string, string>>;

/**
 * Answers a request.
 *
 * @param url - the address asked for
 * @param init - the request
 * @returns the answer
 */
type Handler = (url: string, init: RequestInit) => Response;

/**
 * Answers the requests of the running test.
 *
 * @returns the answer
 */
let handler: Handler = () => new Response(null, { status: 503 });

/** Numbers the documents, so no run meets the store or the backup of another. */
let documents = 0;

/**
 * Builds a problem answer.
 *
 * @param status - the HTTP status
 * @param type - the problem type
 * @returns the response
 */
function problem(status: number, type: string): Response {
  return new Response(JSON.stringify({ status, type, title: "Refused" }), { status, headers: { "Content-Type": "application/problem+json" } });
}

/** The server: one document, and whether a legal document waits for Ada's agreement. */
class Server {
  /** The document's id. */
  readonly id = `legal-${String(++documents)}`;
  /** The stored content. */
  content: Content = { title: "", note: "", ben: "" };
  /** The stored version. */
  version = 1;
  /** Whether every call of Ada's is refused until she agrees. */
  gated = false;
  /** How many of the next saves fail with a 500. */
  failures = 0;
  /** How many calls were refused for the missing agreement. */
  refused = 0;

  /**
   * Reads the document.
   *
   * @returns the read
   */
  read(): DocumentRead {
    return {
      summary: {
        id: this.id, module: "acme.maps", type: "map", name: "N", version: this.version, dataVersion: 1,
        updatedAt: "2026-11-26T09:00:00Z", updatedBy: null, progress: [], work: [],
      },
      content: this.content,
    };
  }

  /**
   * Answers a request of Ada's browser.
   *
   * @param url - the address
   * @param init - the request
   * @returns the response
   */
  readonly answer: Handler = (url, init) => {
    const method = init.method ?? "GET";
    if (url.startsWith("/api/v1/legal/agreements/pending")) {
      return Response.json({
        pending: this.gated
          ? [{ slug: "privacy", kind: "PRIVACY", label: "1", title: "Privacy", language: "en", summary: null, changeNote: null, body: "Text", sha256: "a".repeat(64), effectiveAt: null, first: true }]
          : [],
      });
    }
    if (url === "/api/v1/legal/agreements" && method === "POST") {
      this.gated = false;
      return Response.json({ agreements: [] });
    }
    if (this.gated) {
      this.refused += 1;
      return problem(403, LEGAL_AGREEMENT_REQUIRED_TYPE);
    }
    if (url === `/api/v1/projects/${PROJECT}`) {
      return Response.json({ id: PROJECT, name: "P", role: "EDITOR" });
    }
    if (url.startsWith(`/api/v1/projects/${PROJECT}/documents/${this.id}`)) {
      if (method !== "PUT") {
        return Response.json(this.read());
      }
      if (this.failures > 0) {
        this.failures -= 1;
        return problem(500, "about:blank");
      }
      const body = JSON.parse(String(init.body)) as { content: Content; version: number };
      if (body.version !== this.version) {
        return problem(409, "urn:parison:problem:version-conflict");
      }
      this.content = body.content;
      this.version += 1;
      return Response.json(this.read());
    }
    return new Response(null, { status: 503 });
  };
}

/**
 * Lets the window's clock run.
 *
 * @param ms - how long
 * @returns a promise that settles after it
 */
async function pass(ms: number): Promise<void> {
  await vi.advanceTimersByTimeAsync(ms);
}

/** Signs Ada in to the runtime as an editor of the project. */
function signIn(): void {
  moduleRuntime().bridge.setUser({ username: "ada", displayName: "Ada", administrator: false });
  moduleRuntime().bridge.setRole(PROJECT, "EDITOR");
}

/**
 * Opens the server's document as a loaded page does, and waits until this window may write it.
 *
 * @param server - the server
 * @returns the store
 */
async function open(server: Server): Promise<DocumentStore> {
  const store = openDocument(PROJECT, server.read(), null);
  await pass(DOCUMENT_TIMING.heartbeatMs);
  return store;
}

/**
 * Writes into a field.
 *
 * @param store - the store
 * @param field - the field
 * @param value - the text
 */
function write(store: DocumentStore, field: string, value: string): void {
  store.getSnapshot().handle.change((content) => ({ ...(content as Content), [field]: value }));
}

/** The longest pause until work goes on after an agreement: the quiet time before a save, and a first retry. */
const SOON_MS = DOCUMENT_TIMING.quietMs + DOCUMENT_TIMING.retryFirstMs;

beforeEach(() => {
  vi.useFakeTimers();
  vi.stubGlobal("fetch", async (url: string, init: RequestInit = {}) => handler(url, init));
  clearResources();
  resetLegalGate();
  signIn();
});

afterEach(() => {
  handler = () => new Response(null, { status: 503 });
  resetLegalGate();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("after a save was refused for a missing agreement", () => {
  it("keeps the document editable, and sends the kept change once the person agreed", async () => {
    const server = new Server();
    handler = server.answer;
    const store = await open(server);
    server.gated = true;
    write(store, "title", "Sonnenbach");
    await pass(DOCUMENT_TIMING.maxDelayMs);
    expect(server.refused).toBeGreaterThan(0);
    expect(legalGateState().status).toBe("asking");
    // The role is asked again meanwhile, as after a message of the live channel, and is refused as well.
    moduleRuntime().bridge.refreshPermissions(PROJECT);
    // A person reads for a while, so the pauses between the attempts have grown.
    await pass(120_000);
    expect(store.getSnapshot().handle.canEdit, "a missing agreement takes no role away").toBe(true);
    expect(store.getSnapshot().handle.saveState.status).not.toBe("readOnly");
    await acceptShown();
    await pass(SOON_MS);
    expect(server.content.title, "the kept change is saved right after agreeing, without a focus event").toBe("Sonnenbach");
    await moduleRuntime().registry.close(server.id, { save: false });
  });

  it("goes on when the person agreed in another tab", async () => {
    const server = new Server();
    handler = server.answer;
    const store = await open(server);
    server.gated = true;
    write(store, "title", "Sonnenbach");
    const pending = vi.fn();
    handler = (url, init) => {
      if (url.startsWith("/api/v1/legal/agreements/pending")) {
        // Agreed elsewhere between the refusal and the question.
        server.gated = false;
        pending();
      }
      return server.answer(url, init);
    };
    for (let waited = 0; pending.mock.calls.length === 0 && waited < DOCUMENT_TIMING.maxDelayMs; waited += 50) {
      await pass(50);
    }
    expect(pending).toHaveBeenCalledTimes(1);
    await pass(50);
    expect(legalGateState().status).toBe("idle");
    expect(server.content.title, "saved at once, not after the retry's pause").toBe("Sonnenbach");
    await moduleRuntime().registry.close(server.id, { save: false });
  });
});

/** One step of a run. */
type Op =
  | { readonly op: "write"; readonly field: (typeof ADA_FIELDS)[number]; readonly serial: number }
  | { readonly op: "ben"; readonly serial: number }
  | { readonly op: "publish" }
  | { readonly op: "agree" }
  | { readonly op: "agreeElsewhere" }
  | { readonly op: "failSave" }
  | { readonly op: "refresh" }
  | { readonly op: "wait"; readonly ms: number }
  | { readonly op: "reload" };

/**
 * Generates the steps of a seed.
 *
 * @param rng - the generator
 * @returns the steps
 */
function generate(rng: Random): Op[] {
  const ops: Op[] = [];
  const count = 12 + rng.below(20);
  for (let serial = 1; serial <= count; serial++) {
    const roll = rng.below(20);
    if (roll < 6) ops.push({ op: "write", field: rng.pick(ADA_FIELDS), serial });
    else if (roll < 8) ops.push({ op: "ben", serial });
    else if (roll < 11) ops.push({ op: "publish" });
    else if (roll < 13) ops.push({ op: "agree" });
    else if (roll < 14) ops.push({ op: "agreeElsewhere" });
    else if (roll < 15) ops.push({ op: "failSave" });
    else if (roll < 16) ops.push({ op: "refresh" });
    else if (roll < 19) ops.push({ op: "wait", ms: rng.pick([100, 900, 5_000, 45_000]) });
    else ops.push({ op: "reload" });
  }
  return ops;
}

/**
 * Runs the steps and checks after each that nothing written is lost and the document never reads as lost.
 *
 * @param ops - the steps
 * @returns the first broken invariant, or `null`
 */
async function run(ops: readonly Op[]): Promise<ChaosFailure | null> {
  const server = new Server();
  handler = server.answer;
  resetLegalGate();
  signIn();
  let store = await open(server);
  const written: Record<string, string> = {};
  let ben = "";
  const agree = async (): Promise<void> => {
    if (legalGateState().status === "asking") {
      await acceptShown();
    } else {
      server.gated = false;
    }
  };
  const broken = (step: number): ChaosFailure | null => {
    const { handle } = store.getSnapshot();
    if (handle.saveState.status === "readOnly" || !handle.canEdit) {
      return { step, message: `the document reads as ${JSON.stringify(handle.saveState)}` };
    }
    for (const [field, value] of Object.entries(written)) {
      const here = (handle.content as Content)[field];
      if (here !== value) {
        return { step, message: `${field} holds ${JSON.stringify(here)} instead of ${JSON.stringify(value)}` };
      }
    }
    return null;
  };
  try {
    for (const [step, op] of ops.entries()) {
      switch (op.op) {
        case "write":
          written[op.field] = `ada ${String(op.serial)}`;
          write(store, op.field, written[op.field] as string);
          break;
        case "ben":
          ben = `ben ${String(op.serial)}`;
          server.content = { ...server.content, ben };
          server.version += 1;
          break;
        case "publish":
          server.gated = true;
          break;
        case "agree":
          await agree();
          break;
        case "agreeElsewhere":
          server.gated = false;
          break;
        case "failSave":
          server.failures += 1;
          break;
        case "refresh":
          moduleRuntime().bridge.refreshPermissions(PROJECT);
          break;
        case "wait":
          await pass(op.ms);
          break;
        case "reload": {
          // The page goes away with its backup written; the next one asks to agree before it opens the document.
          // Another user's turn gives the page the fresh stores a load gives it, and leaves the backups in place.
          moduleRuntime().registry.backupAll();
          await resumeDocuments("nobody");
          signIn();
          await agree();
          resetLegalGate();
          store = await open(server);
          // A backup is offered once the tab that wrote it can no longer be alive.
          await pass(DOCUMENT_TIMING.leaseMs);
          if (store.getSnapshot().backup !== null) {
            await store.restoreBackup();
          }
          break;
        }
      }
      await pass(0);
      const failure = broken(step);
      if (failure !== null) {
        return failure;
      }
    }
    const step = ops.length - 1;
    // The last agreement, with no further typing and no focus event. A failed save waits for its own retry.
    server.failures = 0;
    if (server.gated && legalGateState().status !== "asking") {
      await pass(DOCUMENT_TIMING.retryMaxMs * 2);
    }
    const asked = legalGateState().status === "asking";
    await agree();
    await pass(asked ? SOON_MS + DOCUMENT_TIMING.maxDelayMs : DOCUMENT_TIMING.retryMaxMs * 2);
    for (const [field, value] of Object.entries({ ...written, ...(ben === "" ? {} : { ben }) })) {
      if (server.content[field] !== value) {
        return { step, message: `the server holds ${JSON.stringify(server.content[field])} at ${field} instead of ${JSON.stringify(value)}` };
      }
    }
    return broken(step);
  } finally {
    await moduleRuntime().registry.close(server.id, { save: false });
  }
}

/** The seeds of the sequences: 1 to 200 in the long run, the first 25 of them in the gate. */
const SEEDS = seedRange(1, 200, 25);

describe("agreeing while two people write, under chaos", () => {
  it(`loses nothing and goes on by itself: ${seedsTitle(SEEDS, 200)}`, { timeout: patience(90_000) }, async () => {
    await chaos(SEEDS, generate, run);
  });
});
