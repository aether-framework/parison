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

import type { DocumentRead } from "@parison/module-sdk/host";
import { toastStore } from "@parison/ui/shell";
import { act, cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import type { SystemInfo } from "@/api/types";
import { FrameNotices } from "@/modules/bridge/notices";
import { moduleRuntime, openDocument, serverUpdated } from "@/modules/runtime/runtime";

/**
 * Describes a run of the server.
 *
 * @param bootId - the run's boot id
 * @param version - the server's version
 * @param modulesHash - the fingerprint of its modules
 * @returns the description
 */
function system(bootId: string, version = "0.1.0", modulesHash = "m1"): SystemInfo {
  return { name: "Parison", version, bootId, modulesHash, history: { retentionDays: 365, maxEntriesPerPath: 200 } };
}

/** What `GET /api/v1/system` answers next; `null` answers as a server that is down. */
let next: SystemInfo | null = system("boot-1");

vi.stubGlobal("fetch", async (url: string) => {
  if (url.endsWith("/api/v1/system")) {
    return next === null ? new Response(null, { status: 503 }) : Response.json(next);
  }
  if (url.endsWith("/api/v1/modules")) {
    return Response.json([]);
  }
  return new Response(null, { status: 503 });
});

/**
 * Lets the server answer once with a description, and the watcher handle it.
 *
 * @param answer - the description, or `null` for a server that is down
 */
async function serverSays(answer: SystemInfo | null): Promise<void> {
  next = answer;
  await act(async () => {
    await moduleRuntime().updates.check();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

/**
 * Builds a read of a document.
 *
 * @param id - the document id
 * @returns the read
 */
function seed(id: string): DocumentRead {
  return {
    summary: {
      id, module: "acme.maps", type: "map", name: "Overworld", version: 1, dataVersion: 1,
      updatedAt: "2026-11-26T09:00:00Z", updatedBy: null, progress: [], work: [],
    },
    content: { title: "a" },
  };
}

afterEach(() => {
  cleanup();
});

// The runtime lives for the page, so the tests run in order through one server's life: restarts, then an update.
describe("FrameNotices", () => {
  it("shows nothing after a restart with the same version and modules", async () => {
    await serverSays(system("boot-1"));
    await serverSays(system("boot-2"));
    render(<FrameNotices />);
    expect(serverUpdated()).toBe(false);
    expect(screen.queryByRole("button", { name: "Reload" })).toBeNull();
    expect(document.body.textContent).not.toMatch(/updated/i);
  });

  it("says quietly that it reconnected when requests failed during a restart", async () => {
    const before = toastStore.getSnapshot().length;
    await serverSays(null);
    await serverSays(system("boot-3"));
    const toasts = toastStore.getSnapshot();
    expect(toasts.length).toBe(before + 1);
    expect(toasts.at(-1)).toMatchObject({ message: "Reconnected.", kind: "info" });
    expect(serverUpdated()).toBe(false);
  });

  it("shows the attention bar with the new version after an update, and says the changes are kept only when there are any", async () => {
    render(<FrameNotices />);
    await serverSays(system("boot-4", "0.2.0", "m2"));
    expect(screen.getAllByText("Parison was updated to 0.2.0. Reload to use the new version.").length).toBeGreaterThan(0);
    expect(document.body.textContent).not.toContain("Your unsaved changes are kept.");
    const reload = screen.getByRole("button", { name: "Reload" });
    expect(reload.className).not.toContain("bg-primary");
    expect(reload.closest("[data-tone]")?.getAttribute("data-tone")).toBe("attention");

    moduleRuntime().bridge.setUser({ username: "ada", displayName: "Ada", administrator: false });
    moduleRuntime().bridge.setRole("p1", "EDITOR");
    const store = openDocument("p1", seed("d-unsaved"), null);
    await act(async () => {
      store.getSnapshot().handle.change(() => ({ title: "b" }));
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(document.body.textContent).toContain("Your unsaved changes are kept.");
  });
});
