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
 * Agents painting beside a person, under chaos: Mira paints a map layer in her browser while her own agent ("Mira
 * (via Claude)") and Ada's agent ("Lektor-Bot (for Ada)") paint the same cells as live participants, and Mira undoes
 * her strokes in between. Painting stays last-writer-wins, and after every step: Mira's layer never turns read-only
 * because of an agent, every notice that someone painted over her cells names the agent with its person (her own
 * agent included, never suppressed as if it were her), her undo never takes back a cell an agent painted after her,
 * and at the end her layer shows exactly what the server stored.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { useEffect, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { AgentReference } from "../contracts/agents.ts";
import type { FakeLivePeer } from "../contracts/testing.ts";
import { documentType } from "../define/define.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { patience } from "../testing/patience.ts";
import { renderView } from "../testing/renderView.ts";
import { seedRange } from "../testing/seeds.ts";
import { decodeGridChunk } from "./chunks.ts";
import { useGrid, useLiveHistory } from "./hooks.ts";
import { NOTICE_GATHER_MS, SLICE_MS } from "./model.ts";

afterEach(() => {
  cleanup();
});

/** The whole form of the map. */
interface Canvas {
  readonly head: { readonly width: number };
  readonly parts: Readonly<Record<string, unknown>>;
}

/** The map's type. */
const CANVAS = documentType<Canvas>("acme.maps", "canvas");

/** The painted area: 6 by 3 cells of the first chunk. */
const WIDTH = 6;
const HEIGHT = 3;

/** Mira's own agent, a badge on her. */
const CLAUDE: AgentReference = { connectionId: "c-claude", name: "Claude", ownParticipant: false, personId: "user-mira", personName: "Mira" };

/** Ada's agent, a participant of its own. */
const LEKTOR: AgentReference = { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "user-ada", personName: "Ada" };

/** What the view hands the test. */
let latest: { readonly get: (x: number, y: number) => number; readonly paint: (cells: readonly (readonly [number, number, number])[]) => void; readonly undo: () => void; readonly status: string } | null = null;

/**
 * The view: the ground layer and the live history.
 *
 * @returns nothing visible
 */
function Ground(): ReactElement {
  const ground = useGrid({ part: "tiles", layer: "ground", viewport: { x: 0, y: 0, width: 32, height: 32 } });
  const history = useLiveHistory();
  useEffect(() => {
    latest = { get: (x, y) => ground.get(x, y), paint: (cells) => ground.paint(cells), undo: () => history.undo(), status: ground.status };
  });
  return <output aria-label="status">{ground.status}</output>;
}

/**
 * Reads a cell as the server stored it.
 *
 * @param content - the stored content
 * @param x - the column
 * @param y - the row
 * @returns the value
 */
function storedCell(content: unknown, x: number, y: number): number {
  const stored = (content as Canvas).parts["tiles/ground/0,0"] as { readonly cells?: string } | undefined;
  return stored?.cells === undefined ? 0 : (decodeGridChunk(stored.cells)[y * 32 + x] ?? 0);
}

/**
 * Creates a seeded generator of numbers (mulberry32).
 *
 * @param seed - the seed
 * @returns the next number in `[0, 1)` per call
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/** What one run found. */
interface Outcome {
  /** What broke, each with the steps that led to it; empty when nothing did. */
  readonly problems: readonly string[];
  /** How many painting notices named Mira's own agent. */
  readonly ownAgentNotices: number;
  /** How many of Mira's undos ran beside a cell an agent painted last. */
  readonly undosBesideAgents: number;
}

/**
 * Plays one seeded run.
 *
 * @param seed - the seed
 * @returns what the run found
 */
async function play(seed: number): Promise<Outcome> {
  const next = random(seed);
  const pick = (bound: number): number => Math.floor(next() * bound);
  const view = await renderView(Ground, { documentType: CANVAS, content: { head: { width: 32 }, parts: {} }, parted: true, host: createFakeHost({ user: { username: "mira", displayName: "Mira" } }) });
  await view.host.clock.advance(0);
  const claude: FakeLivePeer = view.host.live.join({ displayName: "Mira", username: "mira", id: "user-mira", agent: CLAUDE }, view.documentId);
  const lektor: FakeLivePeer = view.host.live.join({ displayName: "Ada", username: "ada", id: "user-ada", agent: LEKTOR }, view.documentId);
  const log: string[] = [];
  const problems: string[] = [];
  // Every value is painted once, so who painted a stored value is known from the value alone.
  const agentValues = new Set<number>();
  let value = 0;
  let undosBesideAgents = 0;
  const stored = (): unknown => view.host.server.get(view.documentId)?.content;
  const cells = (): [number, number, number][] => Array.from({ length: 1 + pick(3) }, () => [pick(WIDTH), pick(HEIGHT), ++value]);
  for (let step = 0; step < 40 && problems.length === 0; step++) {
    switch (pick(6)) {
      case 0:
      case 1: {
        const painted = cells();
        log.push(`mira paints ${JSON.stringify(painted)}`);
        act(() => latest?.paint(painted));
        await view.host.clock.advance(SLICE_MS);
        break;
      }
      case 2:
      case 3: {
        const peer = pick(2) === 0 ? claude : lektor;
        const painted = cells();
        painted.forEach(([, , each]) => agentValues.add(each));
        log.push(`${peer.person.agent?.name ?? "?"} paints ${JSON.stringify(painted)}`);
        act(() => {
          peer.send("grid.set", { part: "tiles", layer: "ground", stroke: `s${String(step)}`, cells: painted.flat() });
        });
        break;
      }
      case 4: {
        const before = stored();
        log.push("mira undoes");
        act(() => {
          latest?.undo();
        });
        await view.host.clock.advance(0);
        const after = stored();
        let beside = false;
        for (let y = 0; y < HEIGHT; y++) {
          for (let x = 0; x < WIDTH; x++) {
            const was = storedCell(before, x, y);
            if (agentValues.has(was)) {
              beside = true;
              if (storedCell(after, x, y) !== was) {
                problems.push(`Mira's undo took back ${String(was)} at (${String(x)}, ${String(y)}), which an agent painted after her`);
              }
            }
          }
        }
        undosBesideAgents += beside ? 1 : 0;
        break;
      }
      default:
        log.push("time passes");
        await view.host.clock.advance(NOTICE_GATHER_MS);
        break;
    }
    await view.host.clock.advance(0);
    if (latest?.status === "readOnly") {
      problems.push("an agent made Mira's layer read-only");
    }
    for (const toast of view.host.toasts) {
      if (/painted over/.test(toast.message) && !toast.message.startsWith("Mira (via Claude) ") && !toast.message.startsWith("Lektor-Bot (for Ada) ")) {
        problems.push(`a painting notice does not name the agent: ${toast.message}`);
      }
    }
  }
  await view.host.clock.advance(NOTICE_GATHER_MS);
  await view.host.clock.advance(0);
  const content = stored();
  for (let y = 0; y < HEIGHT; y++) {
    for (let x = 0; x < WIDTH; x++) {
      if (latest?.get(x, y) !== storedCell(content, x, y)) {
        problems.push(`Mira sees ${String(latest?.get(x, y))} at (${String(x)}, ${String(y)}), the server holds ${String(storedCell(content, x, y))}`);
      }
    }
  }
  const ownAgentNotices = view.host.toasts.filter((toast) => toast.message.startsWith("Mira (via Claude) painted over")).length;
  view.unmount();
  return {
    problems: problems.map((problem) => `seed ${String(seed)}: ${problem}\n${log.map((line, index) => `${String(index + 1)}. ${line}`).join("\n")}`),
    ownAgentNotices,
    undosBesideAgents,
  };
}

describe("agents painting beside a person, chaos", () => {
  test("painting stays last-writer-wins, notices name the agent, undo leaves the agents' cells, and the view ends with the server", { timeout: patience(60_000) }, async () => {
    const problems: string[] = [];
    let ownAgentNotices = 0;
    let undosBesideAgents = 0;
    for (const seed of seedRange(1, 60, 20)) {
      const outcome = await play(seed);
      problems.push(...outcome.problems);
      ownAgentNotices += outcome.ownAgentNotices;
      undosBesideAgents += outcome.undosBesideAgents;
      if (problems.length >= 3) {
        break;
      }
    }
    expect(problems).toEqual([]);
    // The sweep reaches what it is about: Mira's own agent painting over her, and undos beside agents' cells.
    expect(ownAgentNotices).toBeGreaterThan(0);
    expect(undosBesideAgents).toBeGreaterThan(0);
  });
});
