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
 * The circuit breaker counts a rejected promise of a service call only when the providing module is at fault.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { type ReactElement, useEffect } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { HostBridge } from "../contracts/host.ts";
import type { DocumentViewDefinition } from "../contracts/module.ts";
import { HostProblemError, ServiceError } from "../contracts/services.ts";
import { defineModule, documentType } from "../define/define.ts";
import { defineService, useService } from "./services.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { fakeService } from "../testing/fakeService.ts";
import { renderView } from "../testing/renderView.ts";

/** The test service's type, declared by the service tests of the same suite. */
type Locations = NonNullable<ReturnType<typeof useLocations>>;

/**
 * Asks for the test service.
 *
 * @returns the service or `null`
 */
function useLocations() {
  return useService("acme.tilemap/locations@1", "^1.0");
}

afterEach(() => {
  cleanup();
});

/** The caller's document type. */
const NOTE = documentType<{ readonly text: string }>("acme.npc", "note");

/** The caller's module. */
const notes = defineModule({ id: "acme.npc", views: [] });

/**
 * Makes a view that hands the service out.
 *
 * @param seen - where the service is put
 * @returns the view
 */
function viewOf(seen: { service: Locations | null }): DocumentViewDefinition<{ readonly text: string }> {
  /**
   * The view.
   *
   * @returns nothing to see
   */
  function NoteView(): ReactElement {
    const locations = useLocations();
    useEffect(() => {
      seen.service = locations;
    }, [locations]);
    return <output aria-label="found">{locations === null ? "absent" : "present"}</output>;
  }
  return { id: "notes", documentType: NOTE, load: async () => NoteView };
}

/**
 * Starts a host whose service's `ofKind` rejects with what `fail` returns, and a view on it.
 *
 * @param fail - makes the rejection of one call
 * @returns the host and the service
 */
async function setup(fail: () => unknown): Promise<{ readonly host: ReturnType<typeof createFakeHost>; readonly service: Locations; readonly present: () => string }> {
  const seen: { service: Locations | null } = { service: null };
  const host = createFakeHost({
    modules: [
      fakeService("acme.tilemap/locations@1", {
        ofKind: () => Promise.reject(fail()),
        foreign: async () => 0,
        count: () => {
          throw fail();
        },
      }),
    ],
  });
  const view = await renderView(viewOf(seen), { content: { text: "" }, host, module: notes });
  expect(seen.service).not.toBeNull();
  return { host, service: seen.service as Locations, present: () => view.getByLabelText("found").textContent ?? "" };
}

/**
 * Reads many times and collects what the callers got.
 *
 * @param service - the service
 * @param times - how many reads
 * @returns the rejections
 */
async function readMany(service: Locations, times: number): Promise<unknown[]> {
  const results: unknown[] = [];
  for (let index = 0; index < times; index++) {
    await act(async () => {
      results.push(await service.ofKind("npc").then(() => null, (error: unknown) => error));
    });
  }
  return results;
}

describe("the circuit breaker counts only the module's own failures", () => {
  test.each([
    ["a lost network", () => new HostProblemError("network", 0, "offline")],
    ["a timeout", () => new HostProblemError("network", 408, "slow")],
    ["a refusal", () => new HostProblemError("forbidden", 403, "no")],
    ["a sign-out", () => new HostProblemError("unauthenticated", 401, "out")],
    ["a conflict", () => new HostProblemError("server", 409, "clash")],
    ["too many requests", () => new HostProblemError("server", 429, "slow down")],
    ["a bad gateway", () => new HostProblemError("server", 502, "gateway")],
    ["no service", () => new HostProblemError("server", 503, "busy")],
    ["a gateway timeout", () => new HostProblemError("server", 504, "gateway")],
    ["an abort", () => new DOMException("aborted", "AbortError")],
    ["a wrapped refusal", () => new Error("could not read", { cause: new Error("outer", { cause: new HostProblemError("network", 0, "offline") }) })],
  ])("%s: twenty reads leave the service on, and every caller still gets its rejection", async (_name, fail) => {
    const { host, service, present } = await setup(fail);
    const results = await readMany(service, 20);
    expect(results.every((result) => result instanceof ServiceError)).toBe(true);
    expect(host.switchedOffContributions).toEqual([]);
    expect(host.contributionFailures).toEqual([]);
    expect(present()).toBe("present");
  });

  test.each([
    ["a thrown error", () => new Error("broken")],
    ["a 500", () => new HostProblemError("server", 500, "boom")],
    ["a wrapped 500", () => new Error("could not read", { cause: new HostProblemError("server", 500, "boom") })],
    ["a cause chain deeper than the limit", () => {
      let error: unknown = new HostProblemError("network", 0, "offline");
      for (let level = 0; level < 20; level++) {
        error = new Error("wrapped", { cause: error });
      }
      return error;
    }],
  ])("%s: five switch the service off", async (_name, fail) => {
    const { host, service } = await setup(fail);
    await readMany(service, 5);
    expect(host.switchedOffContributions).toEqual(["acme.tilemap:service acme.tilemap/locations@1"]);
  });

  test("a mix counts only the module's own: four of them among many lost ones leave the service on, the fifth switches it off", async () => {
    const queue: (() => unknown)[] = [];
    for (let round = 0; round < 5; round++) {
      queue.push(() => new HostProblemError("network", 0, "offline"), () => new HostProblemError("server", 503, "busy"));
      queue.push(round % 2 === 0 ? () => new Error("broken") : () => new HostProblemError("server", 500, "boom"));
    }
    const { host, service } = await setup(() => queue.shift()?.());
    await readMany(service, 12);
    expect(host.contributionFailures).toHaveLength(4);
    expect(host.switchedOffContributions).toEqual([]);
    await readMany(service, 3);
    expect(host.contributionFailures).toHaveLength(5);
    expect(host.switchedOffContributions).toEqual(["acme.tilemap:service acme.tilemap/locations@1"]);
  });

  test("a throw of a function counts even when it looks like a lost network", async () => {
    const { host, service } = await setup(() => new HostProblemError("network", 0, "offline"));
    for (let attempt = 0; attempt < 5; attempt++) {
      expect(() => service.count()).toThrow(ServiceError);
    }
    expect(host.switchedOffContributions).toEqual(["acme.tilemap:service acme.tilemap/locations@1"]);
  });
});

/** The test service that reads through the host's context. */
interface Lines {
  /**
   * Lists the module's own documents.
   *
   * @returns how many there are
   */
  readonly count: () => Promise<number>;
  /**
   * Reads one part of a document.
   *
   * @param documentId - the document
   * @returns the part's text, or `null`
   */
  readonly part: (documentId: string) => Promise<string | null>;
}

/** A service that calls the one above. */
interface Relay {
  /**
   * Reads a part through the other service.
   *
   * @param documentId - the document
   * @returns the part's text, or `null`
   */
  readonly part: (documentId: string) => Promise<string | null>;
}

declare module "../contracts/services.ts" {
  interface ServiceTypes {
    "acme.readers/lines@1": Lines;
    "acme.relays/relay@1": Relay;
  }
}

/** The readers' document type. */
const SHEET = documentType<unknown>("acme.readers", "sheet");

/** The inner service the relay calls, once a view has it. */
const inner: { service: Lines | null } = { service: null };

/** The module whose service reads through its context. */
const readers = defineModule({
  id: "acme.readers",
  views: [],
  services: [
    defineService("acme.readers/lines@1", {
      version: "1.0",
      create: (context) => ({
        count: async () => (await context.documents(SHEET)).length,
        part: async (documentId) => {
          const read = await context.parts(SHEET, documentId, { keys: ["a"], head: false });
          const part = read?.parts.find((entry) => entry.key === "a");
          return part === undefined ? null : String((part.content as { readonly text: string }).text);
        },
      }),
    }),
  ],
});

/** The module whose service calls the readers' service. */
const relays = defineModule({
  id: "acme.relays",
  views: [],
  services: [
    defineService("acme.relays/relay@1", {
      version: "1.0",
      create: () => ({ part: async (documentId) => (await inner.service?.part(documentId)) ?? null }),
    }),
  ],
});

/**
 * Makes a view that hands out the readers' service and the relay.
 *
 * @param seen - where they are put
 * @returns the view
 */
function readersView(seen: { lines: Lines | null; relay: Relay | null }): DocumentViewDefinition<{ readonly text: string }> {
  /**
   * The view.
   *
   * @returns nothing to see
   */
  function ReadersView(): ReactElement {
    const lines = useService("acme.readers/lines@1", "^1.0");
    const relay = useService("acme.relays/relay@1", "^1.0");
    useEffect(() => {
      seen.lines = lines;
      inner.service = lines;
      seen.relay = relay;
    }, [lines, relay]);
    return <output aria-label="found">{lines === null || relay === null ? "absent" : "present"}</output>;
  }
  return { id: "notes", documentType: NOTE, load: async () => ReadersView };
}

describe("the real path: reads through the host's context during a short outage", () => {
  /**
   * Starts the host and the view.
   *
   * @returns the host, the services, and the sheet's id
   */
  async function start() {
    const host = createFakeHost({ modules: [readers, relays] });
    const sheet = host.server.add({ module: "acme.readers", type: "sheet", parted: true, content: { head: {}, parts: { a: { text: "kept" } } } });
    const seen: { lines: Lines | null; relay: Relay | null } = { lines: null, relay: null };
    await renderView(readersView(seen), { content: { text: "" }, host, module: notes });
    expect(seen.lines).not.toBeNull();
    expect(seen.relay).not.toBeNull();
    return { host, lines: seen.lines as Lines, relay: seen.relay as Relay, id: sheet.summary.id };
  }

  /**
   * Runs one call and returns what it rejected with, or `null`.
   *
   * @param call - the call
   * @returns the rejection
   */
  async function rejection(call: () => Promise<unknown>): Promise<unknown> {
    let result: unknown = null;
    await act(async () => {
      result = await call().then(() => null, (error: unknown) => error);
    });
    return result;
  }

  test("twenty part reads lost with the network leave the service on, and the next read works", async () => {
    const { host, lines, id } = await start();
    for (let index = 0; index < 20; index++) {
      host.server.failNext("parts", { problem: "network" });
      expect(await rejection(() => lines.part(id))).toBeInstanceOf(ServiceError);
    }
    expect(host.switchedOffContributions).toEqual([]);
    expect(await lines.part(id)).toBe("kept");
  });

  test("a document whose read failed rejects the whole read, so nobody takes it for empty; one that is gone stays left out", async () => {
    const { host, lines } = await start();
    for (const problem of ["network", "server", "unauthenticated"] as const) {
      host.server.failNext("read", { problem });
      const error = await rejection(() => lines.count());
      expect(error).toBeInstanceOf(ServiceError);
      expect((error as ServiceError).cause).toBeInstanceOf(HostProblemError);
      expect(await lines.count()).toBe(1);
    }
    host.server.failNext("read", { problem: "gone" });
    expect(await lines.count()).toBe(0);
    host.server.failNext("read", { problem: "forbidden" });
    expect(await lines.count()).toBe(0);
    expect(await lines.count()).toBe(1);
  });

  test("twenty reads of a document lost with the network leave the service on", async () => {
    const { host, lines } = await start();
    for (let index = 0; index < 20; index++) {
      host.server.failNext("read", { problem: "network" });
      expect(await rejection(() => lines.count())).toBeInstanceOf(ServiceError);
    }
    expect(host.switchedOffContributions).toEqual([]);
    expect(await lines.count()).toBe(1);
  });

  test("twenty listings lost with the network leave the service on, and the next listing works", async () => {
    const { host, lines } = await start();
    const bridge = fakeHostBridge(host) as { projectWork: HostBridgeWork };
    const working = bridge.projectWork;
    bridge.projectWork = () => ({ status: "error" });
    for (let index = 0; index < 20; index++) {
      expect(await rejection(() => lines.count())).toBeInstanceOf(ServiceError);
    }
    expect(host.switchedOffContributions).toEqual([]);
    bridge.projectWork = working;
    expect(await lines.count()).toBe(1);
  });

  test("a service that calls another module's service keeps it on too: the error arrives wrapped in a ServiceError", async () => {
    const { host, relay, id } = await start();
    for (let index = 0; index < 20; index++) {
      host.server.failNext("parts", { problem: "network" });
      const error = await rejection(() => relay.part(id));
      expect(error).toBeInstanceOf(ServiceError);
      expect((error as ServiceError).cause).toBeInstanceOf(ServiceError);
    }
    expect(host.switchedOffContributions).toEqual([]);
    expect(await relay.part(id)).toBe("kept");
  });
});

/** The bridge's `projectWork`, as the listing test replaces it. */
type HostBridgeWork = (projectId: string) => { readonly status: "error" } | ReturnType<HostBridge["projectWork"]>;
