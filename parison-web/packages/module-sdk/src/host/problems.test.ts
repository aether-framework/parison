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
 * Tests of the mapping of HTTP responses to problem kinds, row by row, and of `Retry-After`.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { PROBLEM_TYPES } from "../contracts/protocol.ts";
import type { ProblemDocument, UsedLayerView } from "../contracts/protocol.ts";
import {
  isLegalAgreementRequired,
  LEGAL_AGREEMENT_REQUIRED_TYPE,
  LEGAL_DRAFT_STALE_TYPE,
  LEGAL_PUBLISH_INVALID_TYPE,
  LEGAL_STALE_TYPE,
  problemFromResponse,
  problemKindOf,
  retryAfterMs,
} from "./problems.ts";

describe("problemKindOf", () => {
  test("maps every status of the table, so no refusal is retried forever", () => {
    const rows: [number, string | undefined, string][] = [
      [400, undefined, "rejected"],
      [401, undefined, "unauthenticated"],
      [403, undefined, "forbidden"],
      [404, undefined, "gone"],
      [408, undefined, "network"],
      [409, PROBLEM_TYPES["version-conflict"], "version-conflict"],
      [409, PROBLEM_TYPES["data-version"], "data-version"],
      [409, PROBLEM_TYPES["migration-failed"], "migration-failed"],
      [409, PROBLEM_TYPES["module-missing"], "module-missing"],
      [409, "urn:parison:problem:parts-removed", "rejected"],
      [409, "urn:parison:problem:edit-refused", "rejected"],
      [409, "about:blank", "server"],
      [409, undefined, "server"],
      [410, undefined, "gone"],
      [413, undefined, "rejected"],
      [415, undefined, "rejected"],
      [422, undefined, "rejected"],
      [429, undefined, "server"],
      [418, undefined, "rejected"],
      [500, undefined, "server"],
      [503, undefined, "server"],
      [0, undefined, "network"],
    ];
    for (const [status, type, kind] of rows) {
      assert.equal(problemKindOf(status, type), kind, `${status} ${type ?? ""}`);
    }
  });
});

describe("problemFromResponse", () => {
  test("takes the detail, the title or a sentence, and the pause the server asks for", () => {
    const now = Date.parse("2026-01-01T00:00:00Z");
    assert.deepEqual(problemFromResponse(413, { status: 413, title: "Payload Too Large", detail: "At most 8 MB." }, null, now), {
      kind: "problem",
      problem: "rejected",
      status: 413,
      message: "At most 8 MB.",
    });
    assert.deepEqual(problemFromResponse(429, { status: 429, title: "Too Many Requests" }, "120", now), {
      kind: "problem",
      problem: "server",
      status: 429,
      message: "Too Many Requests",
      retryAfterMs: 120_000,
    });
    assert.equal(problemFromResponse(502, null, null, now).message, "The server answered 502.");
  });
});

describe("the layers in use of a refused save", () => {
  const mira = { id: "mira", module: "npc", type: "character", name: "Mira", location: "Town" };

  /**
   * Returns the problem of a refused save.
   *
   * @param usedLayers - what the server sent as the layers in use
   * @returns the problem
   */
  const refused = (usedLayers: unknown): ProblemDocument => ({ status: 409, type: "urn:parison:problem:edit-refused", title: "Refused", usedLayers: usedLayers as readonly UsedLayerView[] });

  test("are read, and what names no layer or no document is passed over", () => {
    const usedLayers = [{ kind: "objects", layer: "places", documents: [mira, { name: "No id" }, null] }, { kind: "objects" }, "places"];
    const result = problemFromResponse(409, refused(usedLayers), null, 0);
    assert.equal(result.problem, "rejected");
    assert.deepEqual(result.usedLayers, [{ kind: "objects", layer: "places", documents: [mira] }]);
  });

  test("are absent for every other problem and when nothing readable is named", () => {
    assert.equal("usedLayers" in problemFromResponse(409, refused("places"), null, 0), false);
    assert.equal("usedLayers" in problemFromResponse(503, { status: 503, title: "Down", usedLayers: [{ kind: "objects", layer: "places", documents: [] }] }, null, 0), false);
  });
});

describe("retryAfterMs", () => {
  test("reads seconds and dates, and ignores what it cannot read", () => {
    const now = Date.parse("2026-01-01T00:00:00Z");
    assert.equal(retryAfterMs("3", now), 3_000);
    assert.equal(retryAfterMs("Thu, 01 Jan 2026 00:00:10 GMT", now), 10_000);
    assert.equal(retryAfterMs("Wed, 31 Dec 2025 23:00:00 GMT", now), 0);
    assert.equal(retryAfterMs("soon", now), null);
    assert.equal(retryAfterMs(null, now), null);
  });
});

describe("the legal problem types", () => {
  test("mirror the server's problem types", () => {
    assert.equal(LEGAL_AGREEMENT_REQUIRED_TYPE, "urn:parison:problem:legal-agreement-required");
    assert.equal(LEGAL_STALE_TYPE, "urn:parison:problem:legal-stale");
    assert.equal(LEGAL_PUBLISH_INVALID_TYPE, "urn:parison:problem:legal-publish-invalid");
    assert.equal(LEGAL_DRAFT_STALE_TYPE, "urn:parison:problem:legal-draft-stale");
  });

  test("a missing agreement is told apart only on a 403 with its type", () => {
    assert.equal(isLegalAgreementRequired(403, LEGAL_AGREEMENT_REQUIRED_TYPE), true);
    assert.equal(isLegalAgreementRequired(403, undefined), false);
    assert.equal(isLegalAgreementRequired(403, LEGAL_STALE_TYPE), false);
    assert.equal(isLegalAgreementRequired(409, LEGAL_AGREEMENT_REQUIRED_TYPE), false);
  });

  test("a document save refused for a missing agreement keeps its changes and is retried", () => {
    // `server` keeps every change and retries; `rejected` or `gone` would give the person's changes up, and
    // `forbidden` would read as a lost role and answer a module's reads as if the document were out of reach.
    assert.equal(problemKindOf(403, LEGAL_AGREEMENT_REQUIRED_TYPE), "server");
    assert.equal(problemKindOf(403, undefined), "forbidden");
    const result = problemFromResponse(403, { status: 403, type: LEGAL_AGREEMENT_REQUIRED_TYPE, title: "Agreement required" }, null, 0);
    assert.equal(result.problem, "server");
    assert.equal(result.status, 403);
  });
});
