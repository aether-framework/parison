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
 * Tests of what keeps running when the person at the browser changes: whatever a module sends from a timer goes out
 * under the name of the person who wrote it, or not at all.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";

import "@/i18n/i18n";
import { moduleRuntime, openDocument } from "@/modules/runtime/runtime";
import { SessionProvider, useSession, type Session } from "@/session/session";

/** How often the module of the test tries again, in milliseconds. */
const AGAIN_MS = 3;

/** The server of the test: one session for the whole browser, and everything it stored. */
const server = {
  /** Whom the session cookie belongs to. */
  session: null as string | null,
  /** What was stored, with the person the session belonged to. */
  stored: [] as { readonly by: string; readonly words: string }[],
  /** How many module actions arrived at all. */
  arrived: 0,
  /** Whom each module action that arrived was sent for; `null` for one that names nobody. */
  named: [] as (string | null)[],
};

/**
 * Answers a request as the server does.
 *
 * @param url - the address
 * @param init - the request
 * @returns the answer
 */
async function answer(url: string, init: RequestInit = {}): Promise<Response> {
  const method = init.method ?? "GET";
  const problem = (status: number, type = "about:blank"): Response =>
    new Response(JSON.stringify({ type, title: "Refused", status, detail: "Refused." }), { status, headers: { "Content-Type": "application/problem+json" } });
  const person = new Headers(init.headers).get("X-Parison-Person");
  if (person !== null && server.session !== null && decodeURIComponent(person) !== server.session) {
    return problem(401, "urn:parison:problem:other-person");
  }
  if (url === "/api/v1/setup") {
    return Response.json({ required: false });
  }
  if (url === "/api/v1/session") {
    if (method === "POST") {
      server.session = (JSON.parse(String(init.body)) as { username: string }).username;
    }
    if (method === "DELETE") {
      server.session = null;
      return new Response(null, { status: 204 });
    }
    return server.session === null ? problem(401) : Response.json({ username: server.session, displayName: server.session, administrator: false });
  }
  if (url.includes("/actions/")) {
    server.arrived += 1;
    server.named.push(person);
    if (server.session === null) {
      return problem(401);
    }
    server.stored.push({ by: server.session, words: (JSON.parse(String(init.body)) as { input: { words: string } }).input.words });
    return Response.json({ output: {} });
  }
  if (method === "PUT" || method === "PATCH") {
    if (server.session === null) {
      return problem(401);
    }
    const words = /"(\w+:[^"]*)"/.exec(String(init.body))?.[1] ?? "";
    server.stored.push({ by: server.session, words });
    return problem(500);
  }
  return problem(404);
}

vi.stubGlobal("fetch", answer);

/**
 * Makes the random numbers of a seed.
 *
 * @param seed - the seed
 * @returns the next number from 0 to below 1
 */
function seededRandom(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state + 0x6d2b79f5) | 0;
    let mixed = Math.imul(state ^ (state >>> 15), state | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
  };
}

/** The bridge the shell hands to modules. */
type HostBridge = ReturnType<typeof moduleRuntime>["bridge"];

/** The session as the children see it. */
const seen = { current: null as unknown as Session };

/**
 * Hands the session out and names its person to the bridge.
 *
 * @param session - the session as last rendered
 */
function follow(session: Session): void {
  seen.current = session;
  if (session.state.kind === "user") {
    moduleRuntime().bridge.setUser({ ...session.state.user });
  }
}

/**
 * Follows the session, as the frame does.
 *
 * @returns nothing to show
 */
function Frame(): null {
  follow(useSession());
  return null;
}

/**
 * Loads the page and waits until the session is known.
 */
async function load(): Promise<void> {
  render(<SessionProvider><Frame /></SessionProvider>);
  await waitFor(() => expect(seen.current.state.kind).not.toBe("loading"));
}

/**
 * Runs an action as a module does.
 *
 * @param bridge - the bridge of the module
 * @param sent - the project, the action, its version and the input
 * @returns the answer
 */
function runAction(bridge: HostBridge, ...sent: Parameters<NonNullable<HostBridge["runAction"]>>): Promise<unknown> {
  return bridge.runAction?.(...sent) ?? Promise.reject(new Error("The bridge runs no actions"));
}

/**
 * Writes a sentence and lets the module send it until the server has it, as a queue of a module does.
 *
 * @param words - the sentence
 * @returns the sentences not stored yet
 */
function write(words: string): { waiting: boolean } {
  const { bridge } = moduleRuntime();
  const state = { waiting: true };
  const send = (): void => {
    runAction(bridge, "p1", "core.story.points_create", 1, { words }).then(
      () => {
        state.waiting = false;
      },
      () => void bridge.clock.schedule(send, AGAIN_MS),
    );
  };
  bridge.clock.schedule(send, AGAIN_MS);
  return state;
}

/**
 * Lets the timers run for a while.
 *
 * @param ms - how long
 * @returns a promise for the end
 */
const pause = (ms = 25): Promise<void> => act(() => new Promise<void>((resolve) => void setTimeout(resolve, ms)));

/**
 * Signs somebody in over the sign-in page.
 *
 * @param username - who
 * @returns a promise for the end
 */
const signIn = (username: string): Promise<void> => act(async () => void (await seen.current.logIn(username, "secret")));

/**
 * Finds what was stored under the name of somebody who did not write it.
 *
 * @returns those requests
 */
const misplaced = (): unknown[] => server.stored.filter((line) => !line.words.startsWith(`${line.by}:`));

afterEach(async () => {
  if (seen.current.state.kind === "user") {
    await act(async () => void (await seen.current.logOut(() => Promise.resolve(true))));
  }
  cleanup();
  server.session = null;
  server.stored = [];
  localStorage.clear();
  sessionStorage.clear();
});

describe("a module that keeps sending", () => {
  it("stops for good at the sign-out, also for the same person", async () => {
    await load();
    await signIn("anna");
    const { bridge } = moduleRuntime();
    server.session = null;
    const arrived = server.arrived;
    const late = vi.fn();
    await act(async () => void (await seen.current.logOut()));
    write("anna:late");
    bridge.clock.schedule(late, 1);
    await expect(runAction(bridge, "p1", "core.story.points_create", 1, { words: "anna:direct" })).rejects.toMatchObject({ status: 401 });
    await signIn("anna");
    expect(moduleRuntime().bridge).not.toBe(bridge);
    bridge.clock.schedule(late, 1);
    await expect(runAction(bridge, "p1", "core.story.points_create", 1, { words: "anna:direct" })).rejects.toMatchObject({ status: 401 });
    await pause();
    expect(late).toHaveBeenCalledTimes(0);
    expect(server.stored.filter((line) => line.words === "anna:direct")).toEqual([]);
    expect(server.arrived - arrived).toBe(server.stored.length);
  });

  it("stores nothing under the name of the next person after the session ran out, and loses nothing for the same one", async () => {
    await load();
    await signIn("anna");
    server.session = null;
    const first = write("anna:one");
    await waitFor(() => expect(seen.current.state.kind).toBe("anonymous"));
    await signIn("anna");
    await waitFor(() => expect(first.waiting).toBe(false));
    server.session = null;
    write("anna:two");
    await waitFor(() => expect(seen.current.state.kind).toBe("anonymous"));
    await signIn("ben");
    write("ben:one");
    await pause();
    expect(server.stored).toEqual([{ by: "anna", words: "anna:one" }, { by: "ben", words: "ben:one" }]);
    expect(seen.current.state.kind).toBe("user");
  });

  it("names the person on what a module sends the moment they are back", async () => {
    await load();
    await signIn("anna");
    const { bridge } = moduleRuntime();
    const person = bridge.person?.();
    const stop = person?.subscribe(() => {
      if (person.presence() === "here") {
        runAction(bridge, "p1", "core.story.points_create", 1, { words: "anna:back" }).catch(() => undefined);
      }
    });
    server.session = null;
    server.named = [];
    await runAction(bridge, "p1", "core.story.points_create", 1, { words: "anna:lost" }).catch(() => undefined);
    await waitFor(() => expect(seen.current.state.kind).toBe("anonymous"));
    await signIn("anna");
    await pause();
    stop?.();
    expect(server.named).toEqual(["anna", "anna"]);
    expect(server.stored).toEqual([{ by: "anna", words: "anna:back" }]);
  });

  it("is refused when somebody else signed in in another tab, says so, and goes on when its person is back", async () => {
    await load();
    await signIn("anna");
    server.session = "ben";
    const line = write("anna:one");
    await waitFor(() => expect(seen.current.state.kind).toBe("anonymous"));
    await pause();
    expect(server.stored).toEqual([]);
    expect(server.session, "the other tab stays signed in").toBe("ben");
    await signIn("anna");
    await waitFor(() => expect(line.waiting).toBe(false));
    expect(server.stored).toEqual([{ by: "anna", words: "anna:one" }]);
  });

  it("stops for the first person when the page finds somebody else's session while it asks again", async () => {
    await load();
    await signIn("anna");
    server.session = null;
    write("anna:one");
    await waitFor(() => expect(seen.current.state.kind).toBe("anonymous"));
    server.session = "ben";
    act(() => seen.current.reload());
    await waitFor(() => expect(seen.current.state.kind).toBe("user"));
    write("ben:one");
    await pause();
    expect(server.stored).toEqual([{ by: "ben", words: "ben:one" }]);
  });
});

describe("what the shell itself sends later", () => {
  /** Lets somebody else take the browser, in this tab after the session ran out or in another one. */
  const takeOver = {
    "in the same tab": async () => {
      server.session = null;
      await waitFor(() => expect(seen.current.state.kind).toBe("anonymous"), { timeout: patience(10_000) });
      await signIn("ben");
    },
    "in another tab": async () => {
      server.session = "ben";
      await waitFor(() => expect(seen.current.state.kind).toBe("anonymous"), { timeout: patience(10_000) });
    },
  };

  for (const [where, take] of Object.entries(takeOver)) {
    it(`never saves a document or a preference under the name of somebody who signed in ${where}`, { timeout: patience(30_000) }, async () => {
      await load();
      await signIn("anna");
      const { bridge } = moduleRuntime();
      bridge.setRole("p1", "EDITOR");
      const id = `person-${where}`;
      const store = openDocument("p1", {
        summary: { id, module: "acme.maps", type: "map", name: "N", version: 1, dataVersion: 1, updatedAt: "2026-11-26T09:00:00Z", updatedBy: null, progress: [], work: [] },
        content: { title: "a" },
      }, null);
      await waitFor(() => expect(store.getSnapshot().ownership === "owner" && store.getSnapshot().handle.canEdit).toBe(true), { timeout: patience(10_000) });
      server.session = null;
      act(() => {
        store.getSnapshot().handle.change(() => ({ title: "anna:document" }));
        bridge.setPreference?.("p1", "acme.maps", "place", "anna:preference", "acme.maps");
      });
      await take();
      await pause(4_000);
      expect(misplaced()).toEqual([]);
      expect(server.session).toBe("ben");
    });
  }
});

describe("a browser that several people use", () => {
  const SEEDS = seedRange(1, 400, 12);

  it(`stores every sentence under its writer's name or not at all (${seedsTitle(SEEDS, 400)})`, { timeout: patience(120_000) }, async () => {
    await load();
    for (const seed of SEEDS) {
      const random = seededRandom(seed);
      const people = ["anna", "ben", "cleo"];
      const anyone = (): string => people[Math.floor(random() * people.length)] ?? "anna";
      for (let step = 0; step < 14; step++) {
        const here = seen.current.state.kind === "user" ? seen.current.state.user.username : null;
        const roll = random();
        if (here === null) {
          await signIn(anyone());
        } else if (roll < 0.45) {
          write(`${here}:${seed}.${step}`);
        } else if (roll < 0.6) {
          server.session = null;
        } else if (roll < 0.75) {
          // Somebody else, or the same person, signs in in another tab.
          server.session = anyone();
        } else if (roll < 0.85) {
          await act(async () => void (await seen.current.logOut(() => Promise.resolve(true))));
        } else {
          await pause(random() * 8);
        }
      }
      await pause(8);
      expect(misplaced(), `seed ${seed}`).toEqual([]);
    }
    expect(server.stored.length).toBeGreaterThan(0);
  });
});
