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
 * Tests of the project's inbox: read while followed, one read per burst of live messages, never replaced by an older
 * answer, kept on a failed read, and decisions that never send a known stale suggestion.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { Suggestion } from "@parison/module-sdk";
import { createFakeHost, pathSuggestionFixture, staleFixture } from "@parison/module-sdk/testing";

import { createSuggestionInbox, INBOX_REFRESH_DELAY_MS, type InboxRequests } from "./inbox.ts";

/**
 * Lets settled promises run their continuations.
 *
 * @returns a promise that settles after the pending ones
 */
function settle(): Promise<void> {
  return new Promise((resolve) => setImmediate(resolve));
}

/**
 * Requests whose reads answer when the test says, and whose decisions are recorded.
 *
 * @returns the requests, the waiting answers and the log
 */
function scripted(): { requests: InboxRequests; answers: { resolve: (list: Suggestion[]) => void; reject: (error: Error) => void }[]; log: string[] } {
  const answers: { resolve: (list: Suggestion[]) => void; reject: (error: Error) => void }[] = [];
  const log: string[] = [];
  return {
    answers,
    log,
    requests: {
      list: () => new Promise<Suggestion[]>((resolve, reject) => {
        log.push("list");
        answers.push({ resolve, reject });
      }),
      accept: async (_projectId, id) => {
        log.push(`accept ${id}`);
        return { status: "accepted", version: 2 };
      },
      reject: async (_projectId, id) => {
        log.push(`reject ${id}`);
      },
      acceptCall: async (_projectId, callId) => {
        log.push(`accept call ${callId}`);
        return {
          a: { status: "accepted", version: 3 },
          b: { status: "stale" },
          c: { status: "refused", reason: "Only someone else may accept it." },
          d: { status: "accepted", version: 4 },
        };
      },
      rejectCall: async (_projectId, callId) => {
        log.push(`reject call ${callId}`);
        return 5;
      },
      clearStale: async () => {
        log.push("clear stale");
        return 2;
      },
    },
  };
}

describe("the inbox", () => {
  it("reads when first followed, keeps the newest answer, and keeps what it knew when a read fails", async () => {
    const { requests, answers } = scripted();
    const host = createFakeHost();
    const inbox = createSuggestionInbox({ requests, clock: host.clock });
    assert.equal(inbox.state("p").status, "loading");
    let told = 0;
    const stop = inbox.subscribe("p", () => {
      told += 1;
    });
    inbox.refreshAll();
    answers[1]?.resolve([pathSuggestionFixture("/a", "x", "new", { id: "new" })]);
    await settle();
    answers[0]?.resolve([pathSuggestionFixture("/a", "x", "old", { id: "old" })]);
    await settle();
    assert.deepEqual(inbox.state("p").suggestions.map((each) => each.id), ["new"]);
    inbox.refreshAll();
    answers[2]?.reject(new Error("down"));
    await settle();
    assert.equal(inbox.state("p").status, "failed");
    assert.deepEqual(inbox.state("p").suggestions.map((each) => each.id), ["new"]);
    assert.equal(told, 2);
    stop();
    assert.equal(inbox.state("p").status, "loading", "a project nobody follows is forgotten");
  });

  it("reads once for a burst of live messages, after a short pause, and not at all for a project nobody follows", async () => {
    const { requests, log } = scripted();
    const host = createFakeHost();
    const inbox = createSuggestionInbox({ requests, clock: host.clock });
    inbox.refresh("p");
    await host.clock.advance(INBOX_REFRESH_DELAY_MS);
    assert.deepEqual(log, []);
    inbox.subscribe("p", () => undefined);
    inbox.refresh("p");
    inbox.refresh("p");
    inbox.refresh("p");
    assert.deepEqual(log, ["list"]);
    await host.clock.advance(INBOX_REFRESH_DELAY_MS);
    assert.deepEqual(log, ["list", "list"]);
  });

  it("never sends an accept of a suggestion it knows is stale, whatever copy the caller holds", async () => {
    const { requests, answers, log } = scripted();
    const decided: string[] = [];
    const inbox = createSuggestionInbox({ requests, clock: createFakeHost().clock, decided: (projectId, documents) => decided.push(`${projectId} ${String(documents)}`) });
    inbox.subscribe("p", () => undefined);
    const open = pathSuggestionFixture("/a", "x", "y", { id: "s1", documentId: "d1" });
    answers[0]?.resolve([staleFixture(open)]);
    await settle();
    assert.deepEqual(await inbox.accept("p", open), { status: "stale" });
    assert.deepEqual(log, ["list"], "nothing was sent");
    const other = pathSuggestionFixture("/b", "x", "y", { id: "s2", documentId: "d2" });
    assert.deepEqual(await inbox.accept("p", other), { status: "accepted", version: 2 });
    await inbox.reject("p", "s1");
    assert.deepEqual(log, ["list", "accept s2", "list", "reject s1", "list"]);
    assert.deepEqual(decided, ["p d2", "p d1"]);
  });

  it("counts what became of a whole run, and reads again after every decision, failed ones too", async () => {
    const { requests, log } = scripted();
    const inbox = createSuggestionInbox({ requests: { ...requests, clearStale: async () => Promise.reject(new Error("down")) }, clock: createFakeHost().clock });
    inbox.subscribe("p", () => undefined);
    assert.deepEqual(await inbox.acceptRun("p", "run-1"), { accepted: 2, stale: 1, refused: 1, reason: "Only someone else may accept it." });
    assert.equal(await inbox.rejectRun("p", "run-1"), 5);
    await assert.rejects(inbox.clearStale("p"), /down/);
    assert.deepEqual(log, ["list", "accept call run-1", "list", "reject call run-1", "list", "list"]);
  });
});
