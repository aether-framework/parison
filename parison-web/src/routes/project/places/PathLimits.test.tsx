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
 * Tests of the limits on exported paths in a project's settings: lifting them only after the person acknowledged what
 * it means, listing the paths beyond them, and applying them again only once every path complies.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { PathLimits, PathViolation } from "@/api/folders";
import type { Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";

const state = vi.hoisted(() => ({
  limits: { maxDepth: 12, maxLength: 200, lifted: false, liftedAt: null, liftedBy: null } as PathLimits,
  violations: [] as PathViolation[],
  set: vi.fn(),
}));

vi.mock("@/api/folders", async (original) => ({
  ...(await original<object>()),
  getPathLimits: () => Promise.resolve(state.limits),
  getPathViolations: () => Promise.resolve(state.violations),
  setPathLimits: (...args: unknown[]) => {
    state.set(...args);
    state.limits = { ...state.limits, lifted: args[1] === true, liftedAt: args[1] === true ? "2026-11-29T10:00:00Z" : null };
    return Promise.resolve(state.limits);
  },
}));

const { PathLimitsSection } = await import("@/routes/project/places/PathLimits");

const project: Project = {
  id: "p1",
  name: "Starely",
  description: null,
  role: "OWNER",
  organization: null,
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-01-01T00:00:00Z",
  updatedBy: null,
  version: 1,
  modules: [],
};

beforeEach(() => {
  state.limits = { maxDepth: 12, maxLength: 200, lifted: false, liftedAt: null, liftedBy: null };
  state.violations = [];
  state.set.mockReset();
});

afterEach(() => {
  cleanup();
  invalidate("");
});

describe("the limits on exported paths", () => {
  it("lifts them only once the person ticked that they understand", async () => {
    const user = userEvent.setup();
    render(<PathLimitsSection project={project} />);
    await user.click(await screen.findByRole("button", { name: "Lift the limits" }));
    const dialog = await screen.findByRole("dialog", { name: "Lift the limits on exported paths?" });
    const confirm = within(dialog).getByRole("button", { name: "Lift the limits" });
    expect((confirm as HTMLButtonElement).disabled).toBe(true);
    await user.click(within(dialog).getByRole("checkbox"));
    await user.click(confirm);
    await waitFor(() => expect(state.set).toHaveBeenCalledWith("p1", true, true));
  });

  it("lists the paths beyond the limits and refuses to apply them again until they are clear", async () => {
    state.limits = { ...state.limits, lifted: true, liftedAt: "2026-11-28T10:00:00Z", liftedBy: { username: "erik", displayName: "Erik" } };
    state.violations = [
      { id: "d1", folder: false, entry: "document", name: "Harbor", location: "A › B", path: "A/B/Harbor", problem: "has an exported path of 201 characters", kind: "too-long", value: 201, limit: 200 },
    ];
    render(<PathLimitsSection project={project} />);
    expect(await screen.findByText("Harbor")).toBeTruthy();
    expect(screen.getByText("A/B/Harbor")).toBeTruthy();
    expect(screen.getByText("Too long")).toBeTruthy();
    expect(screen.getByText("201 characters; at most 200")).toBeTruthy();
    expect(screen.queryByText(/has an exported path/)).toBeNull();
    expect(screen.getByText(/Lifted by Erik/)).toBeTruthy();
    expect(screen.getAllByText(/1 path is still too deep or too long/).length).toBeGreaterThan(0);
    const restore = screen.getByRole("button", { name: "Apply the limits again" });
    expect(restore.getAttribute("aria-disabled") === "true" || (restore as HTMLButtonElement).disabled).toBe(true);
  });

  it("is not there for an editor", () => {
    const { container } = render(<PathLimitsSection project={{ ...project, role: "EDITOR" }} />);
    expect(container.textContent).toBe("");
  });

  it("names the limit the server says a path breaks, not one guessed from the path", async () => {
    state.limits = { ...state.limits, lifted: true, liftedAt: "2026-11-28T10:00:00Z", liftedBy: null };
    // Three segments under a limit of 12: guessed from the path it would read "too long"; the server knows better.
    state.violations = [
      { id: "f1", folder: true, entry: "folder", name: "C", location: "A › B", path: "A/B/C", problem: "is nested 13 folders deep", kind: "too-deep", value: 13, limit: 12 },
      { id: "k1", folder: false, entry: "file", name: "logo.png", location: "A", path: "A/logo.png", problem: "has an exported path of 214 characters", kind: "too-long", value: 214, limit: 200 },
    ];
    render(<PathLimitsSection project={project} />);
    expect(await screen.findByText("Too deep")).toBeTruthy();
    expect(screen.getByText("13 folders deep; at most 12")).toBeTruthy();
    expect(screen.getByText("logo.png")).toBeTruthy();
    expect(screen.getByText("214 characters; at most 200")).toBeTruthy();
  });
});
