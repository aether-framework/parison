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
 * Tests of the work modules do in the background through `shell/background@1`: it runs on every page, goes on after
 * the person left its project, and ends with its module.
 *
 * @packageDocumentation
 */

import { contribute, usePlaceContext, type ModuleUiDefinition } from "@parison/module-sdk";
import { createSlotRegistry, HostProvider, SHELL_SLOTS, SlotsProvider, type SlotRegistry } from "@parison/module-sdk/host";
import { act, cleanup, render, screen, waitFor } from "@testing-library/react";
import { useEffect, type ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { invalidate } from "@/data/resource";
import { createTestBridge } from "@/routes/project/places/testBridge";

const state = vi.hoisted(() => ({ bridge: null as unknown }));

vi.mock("@/modules/runtime/runtime", () => ({ moduleRuntime: () => ({ bridge: state.bridge }) }));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: (id: string) => Promise.resolve({ id, name: `Project ${id}`, role: "OWNER", modules: ["acme.npc"] }),
}));

const { BackgroundHost } = await import("@/modules/bridge/BackgroundHost");

/** What the work did: each mount and unmount with its project. */
const log: string[] = [];

/** Whether the work throws. */
const work = { throws: false };

/**
 * Background work that says when it starts and ends.
 *
 * @returns nothing
 */
function Work(): null {
  const { project, permissions } = usePlaceContext();
  if (work.throws) throw new Error("broken work");
  useEffect(() => {
    log.push(`starts in ${project.name} as ${permissions.role}`);
    return () => {
      log.push(`ends in ${project.name}`);
    };
  }, [project.name, permissions.role]);
  return null;
}

/** The fake module. */
const npc = {
  id: "acme.npc",
  contributions: [contribute("shell/background@1", "work", { load: () => Promise.resolve(Work) })],
} as unknown as ModuleUiDefinition;

let registry: SlotRegistry;

beforeEach(() => {
  log.length = 0;
  work.throws = false;
  const { bridge } = createTestBridge({});
  state.bridge = bridge;
  registry = createSlotRegistry({ shellSlots: SHELL_SLOTS });
  render(
    <HostProvider bridge={bridge}>
      <SlotsProvider registry={registry}>
        <Page />
        <BackgroundHost registry={registry} />
      </SlotsProvider>
    </HostProvider>,
  );
});

afterEach(() => {
  cleanup();
  invalidate("/");
  vi.restoreAllMocks();
});

/**
 * The page beside the work.
 *
 * @returns the page
 */
function Page(): ReactElement {
  return <p>The page</p>;
}

/**
 * Opens a project in which the fake module is enabled.
 *
 * @param project - the project's id
 * @param loaded - whether the module's UI has loaded
 */
function open(project: string, loaded = true): void {
  act(() =>
    registry.update(project, [
      loaded
        ? { id: "acme.npc", version: "1.0.0", displayName: "NPC", state: "loaded", definition: npc }
        : { id: "acme.npc", version: "1.0.0", displayName: "NPC", state: "loading" },
    ]),
  );
}

describe("background work", () => {
  it("runs in the open project and goes on after the person left it", async () => {
    open("p1");
    await waitFor(() => expect(log).toEqual(["starts in Project p1 as OWNER"]));

    // The start page, then another project, then back while the modules load again.
    act(() => registry.update(null, []));
    open("p2");
    await waitFor(() => expect(log).toEqual(["starts in Project p1 as OWNER", "starts in Project p2 as OWNER"]));
    open("p1", false);
    open("p1");
    await act(() => Promise.resolve());
    expect(log).toHaveLength(2);
    expect(document.body.textContent).toBe("The page");
  });

  it("ends when the module is turned off in the project", async () => {
    open("p1");
    await waitFor(() => expect(log).toHaveLength(1));
    act(() => registry.update("p1", []));
    expect(log).toEqual(["starts in Project p1 as OWNER", "ends in Project p1"]);
  });

  it("keeps the page when the work throws, and reports it against its module", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    work.throws = true;
    open("p1");
    await waitFor(() => expect(registry.snapshot().failures.map((failure) => failure.module)).toContain("acme.npc"));
    expect(screen.getByText("The page")).toBeTruthy();
  });
});
