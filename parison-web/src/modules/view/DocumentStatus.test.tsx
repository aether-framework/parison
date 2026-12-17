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

import type { SaveState } from "@parison/module-sdk";
import type { DocumentStore, DocumentStoreSnapshot } from "@parison/module-sdk/host";
import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import { DocumentNotices, SaveIndicator } from "@/modules/view/DocumentStatus";
import { moduleRuntime } from "@/modules/runtime/runtime";

/** The store the indicator is given; only its snapshot is read here. */
const STORE = {} as DocumentStore;

/**
 * Builds the snapshot of a store in a save state.
 *
 * @param saveState - the state
 * @param flush - what Save now and Retry call
 * @param dirty - whether the store holds unsaved changes
 * @returns the snapshot
 */
function snapshotIn(saveState: SaveState, flush: () => Promise<SaveState> = async () => saveState, dirty = true): DocumentStoreSnapshot {
  return {
    handle: { saveState, canEdit: true, dirty, flush, revert: async () => undefined, content: {}, conflicts: [], held: {} },
    summary: { name: "Credits" },
    review: null,
    backup: null,
    backupCount: 0,
    ownership: "owner",
  } as unknown as DocumentStoreSnapshot;
}

/**
 * Sets what the browser reports about its connection, and tells the page.
 *
 * @param online - whether the browser is online
 */
function setOnline(online: boolean): void {
  vi.spyOn(navigator, "onLine", "get").mockReturnValue(online);
  act(() => {
    window.dispatchEvent(new Event(online ? "online" : "offline"));
  });
}

beforeAll(() => {
  // The runtime asks the server for its description; there is no server here.
  vi.stubGlobal("fetch", async () => new Response(null, { status: 503 }));
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("SaveIndicator", () => {
  it("keeps a saved document quiet: a check and a word, no action", () => {
    render(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "saved" }, undefined, false)} />);
    expect(screen.getByText("Saved")).toBeTruthy();
    expect(document.querySelector("[data-save-tone]")?.getAttribute("data-save-tone")).toBe("calm");
    expect(screen.queryByRole("button", { name: /Retry/ })).toBeNull();
  });

  it("does not call a document saved while its live changes wait for a busy server", () => {
    const live = moduleRuntime().bridge.live?.();
    if (live === null || live === undefined) {
      throw new Error("the shell has a live channel");
    }
    const waits = vi.spyOn(live, "savingWaits").mockReturnValue(true);
    const view = render(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "saved" }, undefined, false)} />);
    expect(view.container.textContent).not.toContain("Saved");
    expect(view.container.textContent).toContain("Your changes are kept and saved");
    waits.mockRestore();
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "saved" }, undefined, false)} />);
    expect(screen.getByText("Saved")).toBeTruthy();
  });

  it("counts the conflicts in the header and decides each from its list", async () => {
    const keepMine = vi.fn();
    const takeTheirs = vi.fn();
    const conflict = {
      id: "conflict-1",
      path: ["title"],
      mine: "Mine",
      theirs: "Ada's",
      by: { username: "ada", displayName: "Ada" },
      place: "title",
      adds: false,
      keepMineEffect: undefined,
      takeTheirsEffect: undefined,
      keepMine,
      takeTheirs,
      setMine: vi.fn(),
    };
    const snapshot = snapshotIn({ status: "saved" }, undefined, false);
    const view = render(<SaveIndicator store={STORE} snapshot={{ ...snapshot, handle: { ...snapshot.handle, conflicts: [conflict] } }} />);
    // The person's value is not on the server: nothing here says that everything is saved, to the eye or to a reader.
    expect(view.container.textContent).not.toContain("Saved");
    expect(view.container.querySelector("[title*='Everything is saved']")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "1 conflict" }));
    expect(screen.getByText("Ada changed title while you were changing it.")).toBeTruthy();
    expect(screen.getByText("“Ada's”")).toBeTruthy();
    expect(screen.getByText("“Mine”")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Take Ada’s" }));
    expect(takeTheirs).toHaveBeenCalledTimes(1);
    await userEvent.click(screen.getByRole("button", { name: "Keep mine" }));
    expect(keepMine).toHaveBeenCalledTimes(1);
  });

  it("names the agent behind a conflict, and words a refused value as not allowed, with copy and the two ways out", async () => {
    const keepMine = vi.fn();
    const takeTheirs = vi.fn();
    const writeText = vi.fn(async () => undefined);
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    const toast = vi.spyOn(moduleRuntime().bridge, "toast").mockImplementation(() => undefined);
    const base = { path: ["title"], adds: false, keepMineEffect: undefined, takeTheirsEffect: undefined, setMine: vi.fn() };
    const byAgent = {
      ...base,
      id: "conflict-1",
      mine: "Mine",
      theirs: "Bot's",
      by: { username: "ada", displayName: "Ada", agent: { connectionId: "c-1", name: "Claude", ownParticipant: false, personId: "u-ada", personName: "Ada" } },
      place: "title",
      keepMine: vi.fn(),
      takeTheirs: vi.fn(),
    };
    const refused = { ...base, id: "conflict-2", path: ["note"], mine: "Not mine to write", theirs: "Saved note", by: null, refused: true, place: "note", keepMine, takeTheirs };
    const snapshot = snapshotIn({ status: "saved" }, undefined, false);
    render(<SaveIndicator store={STORE} snapshot={{ ...snapshot, handle: { ...snapshot.handle, conflicts: [byAgent, refused] } }} />);
    await userEvent.click(screen.getByRole("button", { name: "2 conflicts" }));
    expect(screen.getByText("Ada (via Claude) changed title while you were changing it.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Take Ada (via Claude)’s" })).toBeTruthy();
    expect(screen.getByText("You may not change note, so your value wasn’t saved. It waits here until you choose.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Copy mine" }));
    expect(writeText).toHaveBeenCalledWith("Not mine to write");
    expect(toast).toHaveBeenCalledWith({ kind: "info", message: "Your value of note is copied." });
    await userEvent.click(screen.getByRole("button", { name: "Use the saved one" }));
    expect(takeTheirs).toHaveBeenCalledTimes(1);
    await userEvent.click(screen.getByRole("button", { name: "Try mine again" }));
    expect(keepMine).toHaveBeenCalledTimes(1);
    toast.mockRestore();
  });

  it("shows a failed save as a problem with its reason and a Retry that saves again", async () => {
    const flush = vi.fn(async (): Promise<SaveState> => ({ status: "saved" }));
    const failed: SaveState = { status: "failed", message: "The server could not be reached.", retryable: true };
    render(<SaveIndicator store={STORE} snapshot={snapshotIn(failed, flush)} />);
    const label = screen.getByText("Not saved");
    expect(label.closest("p")?.className).toContain("text-state-problem-text");
    expect(label.closest("p")?.getAttribute("title")).toContain("The server could not be reached.");
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(flush).toHaveBeenCalledTimes(1);
  });

  it("toasts once when saving fails, not on every retry, and again after it saved meanwhile", () => {
    const toast = vi.spyOn(moduleRuntime().bridge, "toast").mockImplementation(() => undefined);
    const failed: SaveState = { status: "failed", message: "Server down", retryable: true };
    const view = render(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "saving" })} />);
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn(failed)} />);
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn({ ...failed, message: "Still down" })} />);
    expect(toast).toHaveBeenCalledTimes(1);
    // The store's own retry passes through saving and fails again: still the same failure.
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "saving" })} />);
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn(failed)} />);
    expect(toast).toHaveBeenCalledTimes(1);
    toast.mockClear();
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "saved" }, undefined, false)} />);
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "pending" })} />);
    view.rerender(<SaveIndicator store={STORE} snapshot={snapshotIn(failed)} />);
    expect(toast).toHaveBeenCalledTimes(1);
    expect(toast.mock.calls[0]?.[0]).toMatchObject({ kind: "error", message: "“Credits” was not saved. Server down" });
  });

  it("does not toast a failure the document already had when it was opened", () => {
    const toast = vi.spyOn(moduleRuntime().bridge, "toast").mockImplementation(() => undefined);
    render(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "failed", message: "x", retryable: false })} />);
    expect(toast).not.toHaveBeenCalled();
    expect(screen.getByText("Not saved")).toBeTruthy();
  });

  it("says offline, and that the changes are kept in this browser, while the browser has no connection", () => {
    render(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "pending" })} />);
    expect(screen.getByText("Unsaved")).toBeTruthy();
    setOnline(false);
    expect(screen.getByText("Offline – changes are kept in this browser")).toBeTruthy();
    expect(document.querySelector("[data-save-tone]")?.getAttribute("data-save-tone")).toBe("offline");
    setOnline(true);
    expect(screen.getByText("Unsaved")).toBeTruthy();
  });

  it("draws unsaved changes in the unsaved hue", () => {
    render(<SaveIndicator store={STORE} snapshot={snapshotIn({ status: "pending" })} />);
    expect(screen.getByText("Unsaved").closest("p")?.className).toContain("text-state-unsaved-text");
  });
});

describe("DocumentNotices", () => {
  it("says where the unsaved changes went when another tab took the document over", () => {
    const snapshot: DocumentStoreSnapshot = { ...snapshotIn({ status: "readOnly", reason: "otherTab", message: null } as SaveState, undefined, false), ownership: "otherTab" };
    const view = render(<DocumentNotices store={STORE} snapshot={{ ...snapshot, changesLeft: true }} />);
    // Once in the strip, once for screen readers.
    expect(screen.getAllByText(/read only here\. Your unsaved changes from this tab are offered there\./).length).toBeGreaterThan(0);
    expect(screen.getByRole("button", { name: "Edit here" })).toBeTruthy();
    view.rerender(<DocumentNotices store={STORE} snapshot={{ ...snapshot, changesLeft: false }} />);
    expect(screen.queryByText(/unsaved changes/)).toBeNull();
    expect(screen.getAllByText(/read only here\./).length).toBeGreaterThan(0);
  });
});
