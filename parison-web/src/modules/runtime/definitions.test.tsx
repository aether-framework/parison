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
 * Tests of loading the browser definitions of a project's modules: a bundle that never answers does not keep a
 * screen waiting.
 *
 * @packageDocumentation
 */

import { act, cleanup, renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { ModuleInfo } from "@/api/types";
import { clearResources } from "@/data/resource";
import { DEFINITION_TIMEOUT_MS, useModuleDefinitions } from "@/modules/runtime/definitions";

const api = vi.hoisted(() => ({ resolveLate: (): void => undefined }));

vi.mock("@/modules/runtime/registry", () => ({
  enabledModules: (_project: unknown, installed: readonly ModuleInfo[]) => installed.map((info) => ({ info, source: { entry: `/modules/${info.id ?? ""}/entry.js` } })),
}));
vi.mock("@/modules/runtime/sources", async (original) => ({ ...(await original<object>()), readDevSources: () => Promise.resolve(new Map()) }));
vi.mock("@/modules/runtime/runtime", () => ({
  moduleRuntime: () => ({
    loader: {
      load: (source: { readonly entry: string }) =>
        source.entry.includes("acme.slow")
          ? new Promise((resolve) => {
              api.resolveLate = () => resolve({ definition: { id: "acme.slow" } });
            })
          : Promise.resolve({ definition: { id: "acme.quick" } }),
    },
  }),
}));

/** The modules of the project, one whose bundle never answers in time. */
const INSTALLED = [
  { id: "acme.quick", state: "ACTIVE" },
  { id: "acme.slow", state: "ACTIVE" },
] as unknown as ModuleInfo[];

/** The project. */
const PROJECT = { modules: ["acme.quick", "acme.slow"] };

afterEach(() => {
  cleanup();
  clearResources();
  vi.useRealTimers();
});

describe("the modules' browser definitions", () => {
  it("settles a bundle that never answers as one without a UI, and ignores it when it answers too late", async () => {
    vi.useFakeTimers();
    const { result } = renderHook(() => useModuleDefinitions(PROJECT, INSTALLED));
    await act(async () => {
      await Promise.resolve();
    });
    expect(result.current.settled).toBe(false);
    expect(result.current.definitions.get("acme.quick")).toEqual({ id: "acme.quick" });

    await act(async () => {
      vi.advanceTimersByTime(DEFINITION_TIMEOUT_MS);
      await Promise.resolve();
    });
    expect(result.current.settled).toBe(true);
    expect(result.current.definitions.get("acme.slow")).toBeNull();

    await act(async () => {
      api.resolveLate();
      await Promise.resolve();
    });
    expect(result.current.definitions.get("acme.slow")).toBeNull();
  });
});
