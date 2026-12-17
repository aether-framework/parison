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
 * Seeded model-based tests of the inbox and the documents' suggestions against a server whose answers and live
 * messages arrive late, out of order, twice, or not at all, while agents propose, people write over the bases, and
 * the person accepts, rejects, accepts whole runs and clears what went out of date.
 *
 * @remarks
 * After every step:
 * - nothing stale is ever applied, and what is applied is exactly the proposal: the server's documents equal a
 *   reference model that applies a suggestion only where every base still held;
 * - the inbox never sends an accept for a suggestion it knows is stale, whatever copy the caller passes;
 * - what an accept reports is what the server did;
 * - what the inbox shows never goes back: a stale suggestion never shows as open again, a decided one never returns.
 *
 * Whenever every answer and message has arrived: the inbox and every shown document's suggestions are exactly the
 * server's list, so after the live messages the person sees what the server holds.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { AgentReference, Suggestion, SuggestionAcceptance } from "@parison/module-sdk";
import { createFakeHost, seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { createShellSuggestions } from "../../modules/bridge/suggestions.ts";
import { FakeSuggestionServer } from "./fakeServer.ts";
import { createSuggestionInbox, type InboxRequests } from "./inbox.ts";
import { forwardSuggestionsChanged, refreshSuggestionsOnReconnect } from "./live.ts";

/**
 * A small seeded generator.
 *
 * @param seed - the seed
 * @returns numbers in [0, 1)
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
  };
}

/**
 * Lets settled promises run their continuations.
 *
 * @returns a promise that settles after the pending ones
 */
function settle(): Promise<void> {
  return new Promise((resolve) => setImmediate(resolve));
}

/** The project. */
const PROJECT = "p1";

/** Its documents; the first two are shown in a view, the third only in the inbox. */
const DOCUMENTS = ["d1", "d2", "d3"] as const;

/** The places agents and people write. */
const PATHS = ["/title", "/entries/{e1}/texts/de", "/entries/{e2}/texts/de"] as const;

/** Two agents of two people. */
const AGENTS: readonly AgentReference[] = [
  { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "u-jonas", personName: "Jonas" },
  { connectionId: "c-claude", name: "Claude", ownParticipant: false, personId: "u-aiko", personName: "Aiko" },
];

/** Every seed of the long run; the gate runs the first ones. */
const SEEDS = seedRange(1, 160, 30);

/** The steps of one seed. */
const STEPS = 70;

/**
 * One run of a seed.
 *
 * @param seed - the seed
 * @returns counts of what happened, for the coverage check
 */
async function runSeed(seed: number): Promise<{ accepted: number; staleRefused: number; guarded: number; lostAnswers: number }> {
  const random = mulberry32(seed);
  const pick = <T,>(items: readonly T[]): T | undefined => items[Math.floor(random() * items.length)];
  const host = createFakeHost();
  const server = new FakeSuggestionServer(PROJECT, DOCUMENTS);
  const label = (step: number, what: string): string => `seed ${String(seed)}, step ${String(step)} (${what})`;

  // The reference model of the documents: people's writes, and accepted proposals only where every base held.
  const model = new Map<string, string | undefined>();
  const modelCells = new Map<string, number>();
  const counts = { accepted: 0, staleRefused: 0, guarded: 0, lostAnswers: 0 };

  // The inbox's requests, checked: an accept of a suggestion the inbox shows as stale must never be sent.
  const inner = server.inboxRequests();
  let currentStep = 0;
  // Recorded rather than thrown: a throw inside a request would only reach the decision's own failure handling.
  const violations: string[] = [];
  const checked: InboxRequests = {
    ...inner,
    accept: (projectId, id) => {
      const shown = inbox.state(projectId).suggestions.find((each) => each.id === id);
      if (shown?.status === "STALE") {
        violations.push(label(currentStep, `the inbox sent an accept of ${id}, which it shows as stale`));
      }
      return inner.accept(projectId, id);
    },
  };
  const documents = createShellSuggestions(server.documentRequests(), { decided: (projectId) => inbox.refresh(projectId) });
  const inbox = createSuggestionInbox({ requests: checked, clock: host.clock, decided: () => documents.refreshAll() });
  const forward = forwardSuggestionsChanged({ inbox, documents });
  let liveStatus: "online" | "offline" = "online";
  const statusListeners = new Set<() => void>();
  refreshSuggestionsOnReconnect(
    {
      status: () => liveStatus,
      subscribeStatus: (listener) => {
        statusListeners.add(listener);
        return () => statusListeners.delete(listener);
      },
    },
    { inbox, documents },
  );

  // What the inbox has shown: every status per id, so nothing may go back.
  const seen = new Map<string, "OPEN" | "STALE" | "GONE">();
  const watch = (): void => {
    const shown = new Map(inbox.state(PROJECT).suggestions.map((each) => [each.id, each.status]));
    for (const [id, before] of seen) {
      const now = shown.get(id);
      if (now === undefined) {
        seen.set(id, "GONE");
        continue;
      }
      assert.notEqual(before, "GONE", label(currentStep, `${id} came back after it was decided`));
      assert.ok(!(before === "STALE" && now === "OPEN"), label(currentStep, `${id} showed as open again after it was stale`));
      seen.set(id, now === "STALE" ? "STALE" : "OPEN");
    }
    for (const [id, status] of shown) {
      if (!seen.has(id)) {
        seen.set(id, status === "STALE" ? "STALE" : "OPEN");
      }
    }
  };
  inbox.subscribe(PROJECT, watch);
  documents.subscribe(PROJECT, "d1", () => undefined);
  documents.subscribe(PROJECT, "d2", () => undefined);

  // Copies of suggestions as the person saw them earlier: a view may still show one after the inbox learned more.
  const remembered: Suggestion[] = [];
  const pending: Promise<void>[] = [];
  let applied = 0;

  /**
   * Applies what the server applied since the last look to the model, checking that every base held there.
   *
   * @param what - the step, for messages
   */
  const followApplications = (what: string): void => {
    for (const application of server.applications.slice(applied)) {
      const suggestion = server.find(application.id);
      assert.ok(suggestion !== undefined, label(currentStep, what));
      const documentId = suggestion.documentId ?? "";
      if (suggestion.kind === "PATH") {
        const now = model.get(`${documentId}${suggestion.target.path}`);
        assert.ok(now === suggestion.base || now === suggestion.proposed, label(currentStep, `${what}: ${suggestion.id} was applied over a changed base`));
        model.set(`${documentId}${suggestion.target.path}`, suggestion.proposed as string | undefined);
      } else if (suggestion.kind === "CELLS") {
        for (let index = 0; index < suggestion.base.length; index += 3) {
          const key: string = `${documentId}|${suggestion.target.layer}|${String(suggestion.target.x * 32 + (suggestion.base[index] ?? 0))}|${String(suggestion.target.y * 32 + (suggestion.base[index + 1] ?? 0))}`;
          const now: number = modelCells.get(key) ?? 0;
          assert.ok(now === suggestion.base[index + 2] || now === suggestion.proposed[index + 2], label(currentStep, `${what}: chunk ${suggestion.id} was applied over a changed cell`));
        }
        for (let index = 0; index < suggestion.proposed.length; index += 3) {
          const key = `${documentId}|${suggestion.target.layer}|${String(suggestion.target.x * 32 + (suggestion.proposed[index] ?? 0))}|${String(suggestion.target.y * 32 + (suggestion.proposed[index + 1] ?? 0))}`;
          modelCells.set(key, suggestion.proposed[index + 2] ?? 0);
        }
      }
      counts.accepted += 1;
    }
    applied = server.applications.length;
    for (const documentId of DOCUMENTS) {
      for (const path of PATHS) {
        assert.equal(server.value(documentId, path), model.get(`${documentId}${path}`), label(currentStep, `${what}: ${documentId}${path} differs from the model`));
      }
      for (let x = 30; x < 34; x += 1) {
        assert.equal(server.cell(documentId, "ground", x, 0), modelCells.get(`${documentId}|ground|${String(x)}|0`) ?? 0, label(currentStep, `${what}: cell ${String(x)} differs`));
      }
    }
  };

  /**
   * Checks that an accept reported what the server did.
   *
   * @param id - the suggestion
   * @param result - what the accept said
   */
  const truthful = (id: string, result: SuggestionAcceptance): void => {
    const now = server.find(id)?.status;
    if (result.status === "accepted") {
      assert.equal(now, "ACCEPTED", label(currentStep, `${id} was reported accepted`));
    } else if (result.status === "stale") {
      // Stale then, perhaps rejected since by another step: never applied.
      assert.ok(now === "STALE" || now === "REJECTED", label(currentStep, `${id} was reported stale but is ${String(now)}`));
      assert.ok(!server.applications.some((application) => application.id === id), label(currentStep, `${id} was reported stale but applied`));
      counts.staleRefused += 1;
    }
  };

  /**
   * Delivers every answer and message, and lets the delayed reads run, until nothing is left.
   */
  const quiesce = async (): Promise<void> => {
    server.watchStale();
    for (let round = 0; round < 200; round += 1) {
      while (server.waiting > 0) {
        server.deliver(0);
        await settle();
      }
      let message = server.takeMessage(0);
      while (message !== undefined) {
        forward(message.projectId, message.documentId);
        message = server.takeMessage(0);
      }
      await host.clock.advance(500);
      await settle();
      if (server.waiting === 0 && server.messages.length === 0) {
        return;
      }
    }
    assert.fail(label(currentStep, "the inbox did not come to rest"));
  };

  /**
   * Checks that the inbox and the shown documents' suggestions are exactly the server's.
   *
   * @param what - the moment, for messages
   */
  const matchesServer = (what: string): void => {
    const expected = server.listed(null).map((each) => `${each.id}:${each.status}`);
    const state = inbox.state(PROJECT);
    assert.equal(state.status, "ready", label(currentStep, what));
    assert.deepEqual(state.suggestions.map((each) => `${each.id}:${each.status}`), expected, label(currentStep, `${what}: the inbox differs from the server`));
    for (const documentId of ["d1", "d2"]) {
      const listed = documents.state(PROJECT, documentId).suggestions.map((each) => `${each.id}:${each.status}`);
      assert.deepEqual(listed, server.listed(documentId).map((each) => `${each.id}:${each.status}`), label(currentStep, `${what}: ${documentId}'s suggestions differ`));
    }
  };

  await quiesce();
  for (let step = 0; step < STEPS; step += 1) {
    currentStep = step;
    const roll = random();
    const shown = inbox.state(PROJECT).suggestions;
    remembered.push(...shown.filter(() => random() < 0.2));
    if (roll < 0.16) {
      const agent = pick(AGENTS) ?? AGENTS[0];
      const callId = `call-${String(seed)}-${String(step)}`;
      const documentId = pick(DOCUMENTS) ?? "d1";
      for (let count = 1 + Math.floor(random() * 3); count > 0; count -= 1) {
        const path = pick(PATHS) ?? "/title";
        server.proposeValue(agent as AgentReference, callId, documentId, path, random() < 0.15 ? undefined : `${agent?.name ?? ""} ${String(step)}.${String(count)}`);
      }
    } else if (roll < 0.24) {
      const agent = pick(AGENTS) ?? AGENTS[0];
      const callId = `paint-${String(seed)}-${String(step)}`;
      const documentId = pick(DOCUMENTS) ?? "d1";
      // Two chunks across the border at column 32: one run, two suggestions.
      server.proposeCells(agent as AgentReference, callId, documentId, "ground", { x: 0, y: 0 }, [{ x: 30, y: 0, value: step + 1 }, { x: 31, y: 0, value: step + 1 }]);
      server.proposeCells(agent as AgentReference, callId, documentId, "ground", { x: 1, y: 0 }, [{ x: 0, y: 0, value: step + 1 }, { x: 1, y: 0, value: step + 1 }]);
    } else if (roll < 0.34) {
      const documentId = pick(DOCUMENTS) ?? "d1";
      if (random() < 0.6) {
        const path = pick(PATHS) ?? "/title";
        const value = random() < 0.1 ? undefined : `person ${String(step)}`;
        server.writeValue(documentId, path, value);
        model.set(`${documentId}${path}`, value);
      } else {
        const x = 30 + Math.floor(random() * 4);
        server.paint(documentId, "ground", x, 0, 900 + step);
        modelCells.set(`${documentId}|ground|${String(x)}|0`, 900 + step);
      }
      // The stale watch runs a moment later, or not before the next accept or list looks.
      if (random() < 0.5) {
        server.watchStale();
      }
    } else if (roll < 0.46) {
      // Accept what is shown, or a copy the person saw earlier.
      const target = random() < 0.3 ? pick(remembered) : pick(shown);
      if (target !== undefined) {
        const latest = inbox.state(PROJECT).suggestions.find((each) => each.id === target.id);
        if (latest?.status === "STALE") {
          counts.guarded += 1;
        }
        pending.push(
          inbox.accept(PROJECT, target).then(
            (result) => truthful(target.id, result),
            () => {
              counts.lostAnswers += 1;
            },
          ),
        );
      }
    } else if (roll < 0.52) {
      const target = pick(shown);
      if (target !== undefined) {
        pending.push(inbox.reject(PROJECT, target.id).catch(() => {
          counts.lostAnswers += 1;
        }));
      }
    } else if (roll < 0.58) {
      const target = pick(shown);
      if (target !== undefined) {
        pending.push(inbox.acceptRun(PROJECT, target.callId).then(
          () => undefined,
          () => {
            counts.lostAnswers += 1;
          },
        ));
      }
    } else if (roll < 0.61) {
      const target = pick(shown);
      if (target !== undefined) {
        pending.push(inbox.rejectRun(PROJECT, target.callId).then(() => undefined, () => undefined));
      }
    } else if (roll < 0.64) {
      pending.push(inbox.clearStale(PROJECT).then(() => undefined, () => undefined));
    } else if (roll < 0.68) {
      // The document's header accepts a run of its document.
      const target = pick(documents.state(PROJECT, "d1").suggestions.filter((each) => each.status === "OPEN"));
      if (target !== undefined) {
        pending.push(documents.acceptAll(PROJECT, "d1", target.callId).then(
          (results) => {
            for (const [id, result] of Object.entries(results)) {
              truthful(id, result);
            }
          },
          () => undefined,
        ));
      }
    } else if (roll < 0.84) {
      // An answer arrives, in any order; a decision's answer is sometimes lost on the way.
      if (server.waiting > 0) {
        server.deliver(Math.floor(random() * server.waiting), random() < 0.15);
      }
    } else if (roll < 0.95) {
      // A live message arrives, in any order, sometimes twice.
      const message = server.takeMessage(Math.floor(random() * Math.max(1, server.messages.length)));
      if (message !== undefined) {
        forward(message.projectId, message.documentId);
        if (random() < 0.2) {
          forward(message.projectId, message.documentId);
        }
      }
    } else if (roll < 0.97) {
      // The live channel drops: the messages sent meanwhile are lost, and it comes back.
      liveStatus = "offline";
      statusListeners.forEach((listener) => listener());
      server.messages.length = 0;
      liveStatus = "online";
      statusListeners.forEach((listener) => listener());
    } else {
      await host.clock.advance(Math.floor(random() * 300));
    }
    await settle();
    assert.deepEqual(violations, [], label(step, "accepts of stale suggestions"));
    watch();
    followApplications("after the step");
    if (step % 10 === 9) {
      await quiesce();
      await Promise.all(pending.splice(0));
      watch();
      followApplications("at rest");
      matchesServer("at rest");
    }
  }
  currentStep = STEPS;
  await quiesce();
  await Promise.all(pending.splice(0));
  followApplications("at the end");
  matchesServer("at the end");
  return counts;
}

describe("the inbox against a late, reordered and lossy server", () => {
  it(`never applies a stale suggestion and matches the server after the live messages (${seedsTitle(SEEDS, 160)})`, async () => {
    const totals = { accepted: 0, staleRefused: 0, guarded: 0, lostAnswers: 0 };
    for (const seed of SEEDS) {
      const counts = await runSeed(seed);
      totals.accepted += counts.accepted;
      totals.staleRefused += counts.staleRefused;
      totals.guarded += counts.guarded;
      totals.lostAnswers += counts.lostAnswers;
    }
    // The seeds reach what the invariants are about: applied suggestions, refused stale ones, accepts the inbox kept
    // back, and decisions whose answers were lost.
    assert.ok(totals.accepted > 0, "no suggestion was accepted");
    assert.ok(totals.staleRefused > 0, "no accept met a stale suggestion");
    assert.ok(totals.guarded > 0, "the inbox never had to keep back an accept of a stale suggestion");
    assert.ok(totals.lostAnswers > 0, "no answer was lost");
  });
});
