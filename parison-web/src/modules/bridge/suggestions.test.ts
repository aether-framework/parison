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
 * Tests of the shell's suggestions: read per document while shown, read again after decisions and refreshes, never
 * replaced by an older answer.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { Suggestion, SuggestionAcceptance } from "@parison/module-sdk";
import { pathSuggestionFixture } from "@parison/module-sdk/testing";

import { createShellSuggestions, type SuggestionRequests } from "./suggestions.ts";

/**
 * Lets pending promises settle.
 *
 * @returns a promise that settles after the next macrotask
 */
function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0));
}

describe("shell suggestions", () => {
  it("reads a document's suggestions when first shown, again after a decision, and forgets them when no view shows them", async () => {
    let server: Suggestion[] = [pathSuggestionFixture("/a", "x", "y", { id: "s1", documentId: "d1" })];
    let lists = 0;
    const requests: SuggestionRequests = {
      list: async () => {
        lists += 1;
        return server;
      },
      accept: async (): Promise<SuggestionAcceptance> => {
        server = [];
        return { status: "accepted", version: 7 };
      },
      reject: async () => undefined,
      acceptAll: async () => ({}),
      clearStale: async () => 0,
    };
    const suggestions = createShellSuggestions(requests);
    assert.equal(suggestions.state("p", "d1").status, "loading");
    let told = 0;
    const stop = suggestions.subscribe("p", "d1", () => {
      told += 1;
    });
    await settle();
    assert.deepEqual(suggestions.state("p", "d1").suggestions.map((each) => each.id), ["s1"]);
    assert.deepEqual(await suggestions.accept("p", "s1"), { status: "accepted", version: 7 });
    await settle();
    assert.equal(suggestions.state("p", "d1").suggestions.length, 0);
    assert.equal(told, 2);
    stop();
    suggestions.refresh("p", "d1");
    await settle();
    assert.equal(lists, 2, "a document no view shows is not read");
  });

  it("never lets an older answer replace a newer one, and keeps what was known when a read fails", async () => {
    const answers: ((value: Suggestion[]) => void)[] = [];
    const failures: ((error: Error) => void)[] = [];
    const requests: SuggestionRequests = {
      list: () => new Promise<Suggestion[]>((resolve, reject) => {
        answers.push(resolve);
        failures.push(reject);
      }),
      accept: async () => ({ status: "stale" }),
      reject: async () => undefined,
      acceptAll: async () => ({}),
      clearStale: async () => 0,
    };
    const suggestions = createShellSuggestions(requests);
    suggestions.subscribe("p", "d1", () => undefined);
    suggestions.refresh("p", "d1");
    answers[1]?.([pathSuggestionFixture("/a", "x", "new", { id: "new", documentId: "d1" })]);
    await settle();
    answers[0]?.([pathSuggestionFixture("/a", "x", "old", { id: "old", documentId: "d1" })]);
    await settle();
    assert.deepEqual(suggestions.state("p", "d1").suggestions.map((each) => each.id), ["new"]);
    suggestions.refresh("p", "d1");
    failures[2]?.(new Error("down"));
    await settle();
    assert.equal(suggestions.state("p", "d1").status, "failed");
    assert.deepEqual(suggestions.state("p", "d1").suggestions.map((each) => each.id), ["new"]);
  });

  it("clears a document's stale suggestions in one request, reads every shown document again, and tells the inbox", async () => {
    const cleared: string[] = [];
    const reads: string[] = [];
    const decided: string[] = [];
    const requests: SuggestionRequests = {
      list: async (projectId, documentId) => {
        reads.push(`${projectId}/${documentId}`);
        return [];
      },
      accept: async () => ({ status: "stale" }),
      reject: async () => undefined,
      acceptAll: async () => ({}),
      clearStale: async (projectId, documentId) => {
        cleared.push(`${projectId}/${documentId}`);
        return 3;
      },
    };
    const suggestions = createShellSuggestions(requests, { decided: (projectId) => decided.push(projectId) });
    suggestions.subscribe("p", "d1", () => undefined);
    suggestions.subscribe("q", "d2", () => undefined);
    await settle();
    assert.deepEqual(reads, ["p/d1", "q/d2"]);
    assert.equal(await suggestions.clearStale("p", "d1"), 3);
    assert.deepEqual(cleared, ["p/d1"]);
    await suggestions.reject("q", "s9");
    await settle();
    assert.deepEqual(reads, ["p/d1", "q/d2", "p/d1", "q/d2"]);
    assert.deepEqual(decided, ["p", "q"]);
    suggestions.refreshAll();
    await settle();
    assert.deepEqual(reads.slice(4), ["p/d1", "q/d2"]);
  });
});
