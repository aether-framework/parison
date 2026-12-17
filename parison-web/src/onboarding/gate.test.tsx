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
 * Tests of the gate in front of a project's frame with a fake map module that is not Translation: who is asked, who
 * enters, that it waits only while it cannot tell, and that anything it cannot read lets the person in.
 *
 * @packageDocumentation
 */

import { cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ProjectProfile } from "@/api/profile";
import type { ModuleInfo } from "@/api/types";
import { clearResources } from "@/data/resource";
import { useOnboardingGate } from "@/onboarding/gate";

const api = vi.hoisted(() => ({
  role: "EDITOR" as string,
  profile: null as unknown,
  languages: ["en", "de"] as string[],
  fail: "" as string,
  reads: [] as string[],
}));

/**
 * Answers a read, or fails it when the test says so.
 *
 * @param name - the read
 * @param value - its answer
 * @returns the answer
 */
function read<T>(name: string, value: T): Promise<T> {
  api.reads.push(name);
  return api.fail === name ? Promise.reject(new Error(`${name} cannot be read`)) : Promise.resolve(value);
}

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: (id: string) => read("project", { id, name: "Sonnenbach", role: api.role, modules: ["acme.tilemap"] }),
  getModules: () => read("modules", [MAPS]),
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getProfile: () => read("profile", api.profile),
  getLanguages: () => read("languages", { languages: { source: "en", languages: api.languages, version: 1 }, documents: [], changed: 0 }),
}));

/** The fake map module as the server lists it. */
const MAPS = {
  file: "maps.jar",
  state: "ACTIVE",
  id: "acme.tilemap",
  displayName: "Maps",
  activities: [{ id: "paint-maps", displayName: { text: "Paint maps", translations: {} }, areas: ["map"], perLanguage: false }],
} as unknown as ModuleInfo;

/** A profile that has seen nothing. */
const FRESH: ProjectProfile = {
  activities: null,
  preferences: {},
  resume: null,
  onboarding: { completedAt: null, asked: [], askedModules: [] },
  suggestion: null,
  updatedAt: null,
};

/** A profile that went through the onboarding. */
const DONE: ProjectProfile = {
  ...FRESH,
  activities: ["acme.tilemap:paint-maps"],
  onboarding: { completedAt: "2026-11-28T10:00:00Z", asked: ["acme.tilemap:paint-maps"], askedModules: ["acme.tilemap"] },
};

beforeEach(() => {
  api.role = "EDITOR";
  api.profile = FRESH;
  api.languages = ["en", "de"];
  api.fail = "";
  api.reads = [];
});

afterEach(() => {
  cleanup();
  clearResources();
});

/**
 * Runs the gate for project `p1`.
 *
 * @param active - whether the gate guards the address
 * @returns the hook's result
 */
function gate(active = true): ReturnType<typeof renderHook<ReturnType<typeof useOnboardingGate>, unknown>> {
  return renderHook(() => useOnboardingGate("p1", active));
}

describe("the onboarding gate", () => {
  it("waits while it cannot tell, then asks a person who was never asked", async () => {
    const { result } = gate();
    expect(result.current).toBe("wait");
    await waitFor(() => expect(result.current).toBe("ask"));
  });

  it("lets a person in who went through the onboarding", async () => {
    api.profile = DONE;
    const { result } = gate();
    await waitFor(() => expect(result.current).toBe("enter"));
  });

  it("asks a person again only for activities of a module they were never offered", async () => {
    api.profile = { ...DONE, onboarding: { ...DONE.onboarding, asked: [] } };
    const { result } = gate();
    await waitFor(() => expect(result.current).toBe("ask"));
  });

  for (const failing of ["project", "modules", "profile"]) {
    it(`lets the person in when the ${failing} cannot be read`, async () => {
      api.fail = failing;
      const { result } = gate();
      await waitFor(() => expect(result.current).toBe("enter"));
      expect(api.reads).toContain(failing);
    });
  }

  it("asks a viewer only when the project has several languages, and lets them in when those cannot be read", async () => {
    api.role = "VIEWER";
    const several = gate();
    await waitFor(() => expect(several.result.current).toBe("ask"));
    several.unmount();
    clearResources();

    api.languages = ["en"];
    const one = gate();
    await waitFor(() => expect(one.result.current).toBe("enter"));
    one.unmount();
    clearResources();

    api.languages = ["en", "de"];
    api.fail = "languages";
    const failing = gate();
    await waitFor(() => expect(failing.result.current).toBe("enter"));
  });

  it("lets everyone in and reads nothing where it does not guard the address", () => {
    const { result } = gate(false);
    expect(result.current).toBe("enter");
    const outside = renderHook(() => useOnboardingGate(undefined, true));
    expect(outside.result.current).toBe("enter");
    expect(api.reads).toEqual([]);
  });

  it("decides at once on a later visit in the same session", async () => {
    api.profile = DONE;
    const first = gate();
    await waitFor(() => expect(first.result.current).toBe("enter"));
    first.unmount();

    const again = gate();
    expect(again.result.current).toBe("enter");
  });
});
