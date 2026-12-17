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

import { createDocumentProtocol } from "./protocol.ts";

/** The time of the protocol's clock in the tests, on a whole second. */
const NOW = Date.UTC(2026, 10, 26, 10, 0, 0);

/** A recorded request. */
interface Sent {
  readonly url: string;
  readonly method: string;
  readonly headers: Headers;
  readonly body: unknown;
}

/** The summary of a read in the tests. */
const SUMMARY = {
  id: "d1", module: "core.translation", type: "table", name: "UI", version: 4, dataVersion: 2,
  updatedAt: "2026-11-26T10:00:00Z", updatedBy: null, progress: [],
};

/**
 * Creates a protocol whose server answers with the given response.
 *
 * @param answer - makes the response, or throws for a network failure
 * @returns the protocol and the recorded requests
 */
function protocolWith(answer: () => Response) {
  const sent: Sent[] = [];
  const protocol = createDocumentProtocol({
    fetch: async (url, init) => {
      sent.push({
        url,
        method: init.method ?? "GET",
        headers: new Headers(init.headers),
        body: typeof init.body === "string" ? JSON.parse(init.body) : undefined,
      });
      return answer();
    },
    csrfToken: () => "token-1",
    messages: { network: () => "offline", malformed: () => "unreadable", status: (status) => `status ${status}` },
    now: () => NOW,
  });
  return { protocol, sent };
}

/**
 * Builds a problem response.
 *
 * @param status - the status
 * @param type - the problem type, if any
 * @param detail - the detail
 * @returns the response
 */
function problem(status: number, type: string | undefined, detail = "the detail"): Response {
  return new Response(JSON.stringify({ type, title: "Title", status, detail }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
}

describe("problems the server did not explain", () => {
  it("explains content that is too large with the shell's sentence and does not retry it", async () => {
    const { protocol } = protocolWith(() => new Response("", { status: 413 }));
    assert.deepEqual(await protocol.migrate("p", "d1", {}, 1), { kind: "problem", problem: "rejected", status: 413, message: "status 413" });
  });

  it("passes on how long a busy server asked to wait", async () => {
    const { protocol } = protocolWith(() => new Response(JSON.stringify({ status: 429, title: "Too many" }), {
      status: 429,
      headers: { "Content-Type": "application/problem+json", "Retry-After": "7" },
    }));
    assert.deepEqual(await protocol.migrate("p", "d1", {}, 1), {
      kind: "problem", problem: "server", status: 429, message: "Too many", retryAfterMs: 7_000,
    });
  });

  it("measures a Retry-After date against the protocol's clock", async () => {
    const { protocol } = protocolWith(() => new Response("", {
      status: 503,
      headers: { "Retry-After": new Date(NOW + 2_000).toUTCString() },
    }));
    const result = await protocol.save("p", "d1", {}, 1, 1);
    assert.equal(result.kind === "problem" ? result.retryAfterMs : null, 2_000);
  });
});

describe("read", () => {
  it("reads in the background with the version as entity tag", async () => {
    const { protocol, sent } = protocolWith(() => Response.json({ summary: SUMMARY, content: { a: 1 } }));
    const result = await protocol.read("p 1", "d1", 3);
    assert.deepEqual(result, { kind: "read", read: { summary: SUMMARY, content: { a: 1 } } });
    assert.equal(sent[0]?.url, "/api/v1/projects/p%201/documents/d1?open=false&parts=head");
    assert.equal(sent[0]?.method, "GET");
    // A head read has a tag of its own; both are named, so either answer can be 304.
    assert.equal(sent[0]?.headers.get("If-None-Match"), "\"v3\", \"v3-head\"");
    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), null);
  });

  it("sends no entity tag when asked to always read", async () => {
    const { protocol, sent } = protocolWith(() => Response.json({ summary: SUMMARY, content: null }));
    await protocol.read("p", "d1", null);
    assert.equal(sent[0]?.headers.get("If-None-Match"), null);
  });

  it("turns 304 into unchanged", async () => {
    const { protocol } = protocolWith(() => new Response(null, { status: 304 }));
    assert.deepEqual(await protocol.read("p", "d1", 4), { kind: "unchanged" });
  });

  it("maps each refusal to its problem with the server's detail", async () => {
    const cases: [number, string | undefined, string][] = [
      [409, "urn:parison:problem:module-missing", "module-missing"],
      [409, "urn:parison:problem:migration-failed", "migration-failed"],
      [409, "urn:parison:problem:data-version", "data-version"],
      [401, undefined, "unauthenticated"],
      [403, undefined, "forbidden"],
      [404, undefined, "gone"],
      [500, undefined, "server"],
    ];
    for (const [status, type, kind] of cases) {
      const { protocol } = protocolWith(() => problem(status, type));
      assert.deepEqual(await protocol.read("p", "d1", null), { kind: "problem", problem: kind, status, message: "the detail" });
    }
  });

  it("falls back to the title and then the shell's sentence when the problem has no detail", async () => {
    const titled = protocolWith(() => new Response(JSON.stringify({ title: "Conflict", status: 409 }), { status: 409 }));
    assert.deepEqual(await titled.protocol.read("p", "d", null), { kind: "problem", problem: "server", status: 409, message: "Conflict" });
    const plain = protocolWith(() => new Response("gateway", { status: 502, statusText: "Bad Gateway" }));
    assert.deepEqual(await plain.protocol.read("p", "d", null), { kind: "problem", problem: "server", status: 502, message: "status 502" });
  });

  it("turns a failed fetch into a network problem", async () => {
    const { protocol } = protocolWith(() => {
      throw new TypeError("Failed to fetch");
    });
    assert.deepEqual(await protocol.read("p", "d1", null), { kind: "problem", problem: "network", status: 0, message: "offline" });
  });

  it("refuses an answer that is not a document", async () => {
    const { protocol } = protocolWith(() => Response.json({ nope: true }));
    const result = await protocol.read("p", "d1", null);
    assert.equal(result.kind, "problem");
    assert.equal(result.kind === "problem" ? result.problem : null, "server");
    assert.equal(result.kind === "problem" ? result.message : null, "unreadable");
  });
});

describe("save", () => {
  it("sends the content with its version and data version and the CSRF token", async () => {
    const { protocol, sent } = protocolWith(() => Response.json({ summary: { ...SUMMARY, version: 5 }, content: { a: 2 } }));
    const result = await protocol.save("p", "d1", { a: 2 }, 4, 2);
    assert.deepEqual(result, { kind: "saved", read: { summary: { ...SUMMARY, version: 5 }, content: { a: 2 } } });
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/content");
    assert.equal(sent[0]?.method, "PUT");
    assert.deepEqual(sent[0]?.body, { content: { a: 2 }, version: 4, dataVersion: 2 });
    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "token-1");
    assert.equal(sent[0]?.headers.get("Content-Type"), "application/json");
  });

  it("maps a version conflict, a rejection and a typed data version refusal", async () => {
    for (const [status, type, kind] of [
      [409, "urn:parison:problem:version-conflict", "version-conflict"],
      [409, "urn:parison:problem:data-version", "data-version"],
      [409, "urn:parison:problem:module-missing", "module-missing"],
      [422, undefined, "rejected"],
      [403, undefined, "forbidden"],
    ] as const) {
      const { protocol } = protocolWith(() => problem(status, type));
      const result = await protocol.save("p", "d1", {}, 1, 1);
      assert.deepEqual(result, { kind: "problem", problem: kind, status, message: "the detail" });
    }
  });
});

describe("migrate", () => {
  it("posts the content with its data version and returns the migrated content", async () => {
    const { protocol, sent } = protocolWith(() => Response.json({ content: { b: 1 }, dataVersion: 3 }));
    assert.deepEqual(await protocol.migrate("p", "d1", { a: 1 }, 2), { kind: "migrated", content: { b: 1 }, dataVersion: 3 });
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/migrations");
    assert.equal(sent[0]?.method, "POST");
    assert.deepEqual(sent[0]?.body, { content: { a: 1 }, dataVersion: 2 });
    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "token-1");
  });

  it("maps a failed migration", async () => {
    const { protocol } = protocolWith(() => problem(409, "urn:parison:problem:migration-failed", "fix 3 failed"));
    assert.deepEqual(await protocol.migrate("p", "d1", {}, 1), {
      kind: "problem", problem: "migration-failed", status: 409, message: "fix 3 failed",
    });
  });
});

describe("parts", () => {
  it("reads the part index", async () => {
    const index = { summary: SUMMARY, headRevision: 2, parts: [{ key: "cells/0", revision: 2, hash: "ab", size: 10, dataVersion: 1 }], next: null };
    const { protocol, sent } = protocolWith(() => Response.json(index));
    assert.deepEqual(await protocol.readPartIndex("p", "d1"), { kind: "index", index });
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/parts");
    assert.equal(sent[0]?.method, "GET");
  });

  it("asks for a page of the index after a key", async () => {
    const index = { summary: SUMMARY, headRevision: 2, parts: [], next: "cells/9" };
    const { protocol, sent } = protocolWith(() => Response.json(index));
    assert.deepEqual(await protocol.readPartIndex("p", "d1", { after: "cells/1,2", limit: 10 }), { kind: "index", index });
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/parts?after=cells%2F1%2C2&limit=10");
  });

  it("refuses an index answer without the next page", async () => {
    const { protocol } = protocolWith(() => Response.json({ summary: SUMMARY, headRevision: 2, parts: [] }));
    const result = await protocol.readPartIndex("p", "d1");
    assert.equal(result.kind === "problem" ? result.message : null, "unreadable");
  });

  it("posts a restore of one part and returns what was stored", async () => {
    const saved = { summary: SUMMARY, headRevision: 1, head: null, parts: [{ key: "cells/0", content: { v: 1 }, revision: 4, hash: "ab" }] };
    const { protocol, sent } = protocolWith(() => Response.json(saved));
    assert.deepEqual(await protocol.restoreParts("p", "d1", { at: "2026-11-30T10:00:00Z", key: "cells/0" }), { kind: "saved", saved });
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/parts/restore");
    assert.equal(sent[0]?.method, "POST");
    assert.deepEqual(sent[0]?.body, { at: "2026-11-30T10:00:00Z", key: "cells/0" });
    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "token-1");
  });

  it("posts a restore of the whole document without a key", async () => {
    const saved = { summary: SUMMARY, headRevision: 1, head: { t: 1 }, parts: [] };
    const { protocol, sent } = protocolWith(() => Response.json(saved));
    assert.deepEqual(await protocol.restoreParts("p", "d1", { at: "2026-11-30T10:00:00Z" }), { kind: "saved", saved });
    assert.deepEqual(sent[0]?.body, { at: "2026-11-30T10:00:00Z" });
  });

  it("posts the keys of a read and returns the parts", async () => {
    const read = { summary: SUMMARY, dataVersion: 1, head: null, parts: [], absent: ["cells/9"], omitted: [] };
    const { protocol, sent } = protocolWith(() => Response.json(read));
    assert.deepEqual(await protocol.readParts("p", "d1", { keys: ["cells/9"], head: false }), { kind: "parts", read });
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/parts/read");
    assert.equal(sent[0]?.method, "POST");
    assert.deepEqual(sent[0]?.body, { keys: ["cells/9"], head: false });
    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "token-1");
  });

  it("patches changed parts with the change kind of a restore", async () => {
    const saved = { summary: SUMMARY, headRevision: 1, head: null, parts: [{ key: "cells/0", content: null, revision: 3, hash: null }] };
    const { protocol, sent } = protocolWith(() => Response.json(saved));
    const changes = { dataVersion: 1, parts: [{ key: "cells/0", content: null, baseRevision: 2 }] };
    assert.deepEqual(await protocol.saveParts("p", "d1", changes, "restore"), { kind: "saved", saved });
    assert.equal(sent[0]?.method, "PATCH");
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/parts");
    assert.deepEqual(sent[0]?.body, changes);
    assert.equal(sent[0]?.headers.get("Parison-Change-Kind"), "restore");
  });

  it("passes on the outdated keys of a version conflict", async () => {
    const body = { type: "urn:parison:problem:version-conflict", status: 409, detail: "outdated", conflicts: ["cells/0", "@head"] };
    const { protocol } = protocolWith(
      () => new Response(JSON.stringify(body), { status: 409, headers: { "Content-Type": "application/problem+json" } }),
    );
    assert.deepEqual(await protocol.saveParts("p", "d1", { dataVersion: 1, parts: [] }), {
      kind: "problem", problem: "version-conflict", status: 409, message: "outdated", conflicts: ["cells/0", "@head"],
    });
  });

  it("posts an object search and returns what was found", async () => {
    const found = {
      results: [{ layer: "walls", id: "o1", name: "Gate", type: null, displayName: "Main gate", x: 1, y: 2 }],
      truncated: true,
      version: 7,
      skipped: 0,
    };
    const { protocol, sent } = protocolWith(() => Response.json(found));
    const request = { kind: "objects", query: "gate", layers: ["walls"], limit: 1 };
    assert.deepEqual(await protocol.searchObjects("p", "d1", request), { kind: "found", found });
    assert.equal(sent[0]?.url, "/api/v1/projects/p/documents/d1/parts/objects/search");
    assert.equal(sent[0]?.method, "POST");
    assert.deepEqual(sent[0]?.body, request);
    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "token-1");
  });

  it("refuses a search answer without results and maps a refused kind", async () => {
    const { protocol } = protocolWith(() => Response.json({ truncated: false, version: 1 }));
    const result = await protocol.searchObjects("p", "d1", { kind: "objects", query: "x" });
    assert.equal(result.kind === "problem" ? result.message : null, "unreadable");
    const refused = protocolWith(() => problem(422, undefined, "no object kind"));
    const answer = await refused.protocol.searchObjects("p", "d1", { kind: "tiles", query: "x" });
    assert.equal(answer.kind === "problem" ? answer.problem : null, "rejected");
  });

  it("refuses an answer that is not a part read", async () => {
    const { protocol } = protocolWith(() => Response.json({ summary: SUMMARY }));
    const result = await protocol.readParts("p", "d1", { keys: [], head: true });
    assert.equal(result.kind === "problem" ? result.message : null, "unreadable");
  });
});
