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
 * Tests of reviewing suggestions on the map: N and Shift+N step through them in the bar over the map, accepting or
 * rejecting goes on to the next, a run is accepted at once, outdated ones are cleared, what became of a decision is
 * said, and the map's notes word a change the rules refused as the person's own, not someone else's.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { cellsSuggestionFixture } from "@parison/module-sdk/testing";
import { actorName } from "@parison/module-sdk";

import { changedBy } from "../view/inspector/actors.ts";
import { FOCUS_OVERLAY } from "./useSuggestionReview.ts";
import { groundSuggestion, live, newHost, renderMap } from "./views.test-support.tsx";
import type { View } from "./views.test-support.tsx";

/**
 * Returns the bar over the map.
 *
 * @param view - the view
 * @returns the bar, or `null` while nothing is looked at
 */
function bar(view: View): HTMLElement | null {
  return view.container.ownerDocument.querySelector<HTMLElement>("[data-suggestion-bar]");
}

/**
 * Presses a key on the map.
 *
 * @param view - the view
 * @param key - the key
 * @param shift - whether Shift is held
 */
function press(view: View, key: string, shift = false): void {
  const map = view.getByRole("application");
  map.focus();
  fireEvent.keyDown(map, { key, shiftKey: shift });
}

describe("reviewing suggestions on the map", () => {
  afterEach(async () => {
    cleanup();
    live.clear();
    // The unmounted stage ends one task later and may still have a frame queued; let both run while the test
    // environment is still up, so no frame draws into a torn-down window.
    await new Promise((resolve) => setTimeout(resolve, 0));
    await new Promise((resolve) => setTimeout(resolve, 0));
  });

  test("N opens the first suggestion in the bar and marks it on the map, N and Shift+N step round, Escape closes", async () => {
    const host = newHost();
    const view = await renderMap(host);
    act(() => {
      host.suggestions.add({ ...groundSuggestion(view.documentId, "s1"), created: "2026-12-05T10:00:00Z" });
      host.suggestions.add({ ...groundSuggestion(view.documentId, "s2", 1), created: "2026-12-05T11:00:00Z" });
    });
    await waitFor(() => expect(view.getByRole("tab", { name: /Suggestions/ })).toBeTruthy());
    press(view, "n");
    await waitFor(() => expect(bar(view)).not.toBeNull());
    const shown = bar(view) as HTMLElement;
    expect(shown.textContent).toContain("Aiko (via Claude) suggests 2 cells on Ground");
    expect(shown.textContent).toContain("1 of 2");
    await waitFor(() => expect(live.has(FOCUS_OVERLAY)).toBe(true));
    press(view, "n");
    await waitFor(() => expect(bar(view)?.textContent).toContain("2 of 2"));
    press(view, "n");
    await waitFor(() => expect(bar(view)?.textContent).toContain("1 of 2"));
    press(view, "N", true);
    await waitFor(() => expect(bar(view)?.textContent).toContain("2 of 2"));
    fireEvent.keyDown(within(bar(view) as HTMLElement).getByRole("button", { name: "Reject" }), { key: "Escape" });
    await waitFor(() => expect(bar(view)).toBeNull());
    expect(live.has(FOCUS_OVERLAY)).toBe(false);
  });

  test("accepting in the bar decides it, says so, and goes on to the next; rejecting changes nothing on the map", async () => {
    const host = newHost();
    const view = await renderMap(host);
    act(() => {
      host.suggestions.add({ ...groundSuggestion(view.documentId, "s1"), created: "2026-12-05T10:00:00Z" });
      host.suggestions.add({ ...groundSuggestion(view.documentId, "s2", 1), created: "2026-12-05T11:00:00Z" });
    });
    await waitFor(() => expect(view.getByRole("tab", { name: /Suggestions/ })).toBeTruthy());
    press(view, "n");
    await waitFor(() => expect(bar(view)).not.toBeNull());
    await view.user.click(within(bar(view) as HTMLElement).getByRole("button", { name: "Accept" }));
    await waitFor(() => expect(bar(view)?.textContent).toContain("1 of 1"));
    expect(bar(view)?.textContent).toContain("Accepted: 1 change applied.");
    expect(host.suggestions.decisions()).toEqual([{ id: "s1", decision: "accept" }]);
    await view.user.click(within(bar(view) as HTMLElement).getByRole("button", { name: "Reject" }));
    await waitFor(() => expect(bar(view)).toBeNull());
    expect(host.suggestions.decisions()).toEqual([
      { id: "s1", decision: "accept" },
      { id: "s2", decision: "reject" },
    ]);
    expect(view.queryByRole("tab", { name: /Suggestions/ })).toBeNull();
  });

  test("a proposal that turned outdated meanwhile is said so, and is kept for a decision rather than applied", async () => {
    const host = newHost();
    const view = await renderMap(host);
    act(() => host.suggestions.add(groundSuggestion(view.documentId, "s1")));
    host.suggestions.answerNextAccept("s1", { status: "stale" });
    press(view, "n");
    await waitFor(() => expect(bar(view)).not.toBeNull());
    await view.user.click(within(bar(view) as HTMLElement).getByRole("button", { name: "Accept" }));
    await waitFor(() => expect(bar(view)?.textContent).toContain("1 had become outdated and was not applied."));
    await waitFor(() => expect(bar(view)?.textContent).toContain("Outdated: the map changed here since"));
    expect(within(bar(view) as HTMLElement).queryByRole("button", { name: "Accept" })).toBeNull();
  });

  test("the panel lists runs, accepts a whole run at once, and clears the outdated ones", async () => {
    const host = newHost();
    const view = await renderMap(host);
    const run = (id: string, layer: string, chunkX: number): ReturnType<typeof cellsSuggestionFixture> =>
      cellsSuggestionFixture({ layer, chunkX, chunkY: 0 }, [{ x: 1, y: 1, base: 0, value: 1 }], { id, documentId: view.documentId, callId: "run-1" });
    act(() => {
      host.suggestions.add(run("a", "ground", 0));
      host.suggestions.add(run("b", "walk", 0));
      host.suggestions.add(groundSuggestion(view.documentId, "old", 1));
    });
    act(() => host.suggestions.markStale("old"));
    await view.user.click(await view.findByRole("tab", { name: /Suggestions/ }));
    const panel = await view.findByRole("tabpanel");
    expect(within(panel).getByText("What agents propose on this map")).toBeTruthy();
    await view.user.click(within(panel).getByRole("button", { name: "Accept all 2 of this run" }));
    await waitFor(() => expect(host.suggestions.decisions().filter((entry) => entry.decision === "accept").map((entry) => entry.id).sort()).toEqual(["a", "b"]));
    await view.user.click(await within(panel).findByRole("button", { name: "Clear 1 outdated" }));
    await waitFor(() => expect(host.suggestions.decisions()).toContainEqual({ id: "old", decision: "reject" }));
  });

  test("the arrow keys move through the panel's list, each one opening its proposal on the map", async () => {
    const host = newHost();
    const view = await renderMap(host);
    act(() => {
      host.suggestions.add({ ...groundSuggestion(view.documentId, "s1"), created: "2026-12-05T10:00:00Z" });
      host.suggestions.add({ ...groundSuggestion(view.documentId, "s2", 1), created: "2026-12-05T11:00:00Z" });
    });
    await view.user.click(await view.findByRole("tab", { name: /Suggestions/ }));
    const panel = await view.findByRole("tabpanel");
    const rows = (): HTMLElement[] => [...panel.querySelectorAll<HTMLElement>("[data-review-row]")];
    await waitFor(() => expect(rows()).toHaveLength(2));
    rows()[0]?.focus();
    fireEvent.keyDown(rows()[0] as HTMLElement, { key: "ArrowDown" });
    await waitFor(() => expect(bar(view)?.textContent).toContain("2 of 2"));
    expect(view.container.ownerDocument.activeElement).toBe(rows()[1]);
    fireEvent.keyDown(rows()[1] as HTMLElement, { key: "Home" });
    await waitFor(() => expect(bar(view)?.textContent).toContain("1 of 2"));
  });
});

describe("the map's notes name who changed something", () => {
  test("an agent with the person it acts for, so its change never reads as the person's own", () => {
    const agent = { connectionId: "c", name: "Claude", ownParticipant: false, personId: "p", personName: "Aiko" };
    expect(changedBy({ displayName: "Aiko", agent: { name: "Claude", ownParticipant: false } }, "en")).toBe(actorName({ displayName: "Aiko", agent }, "en"));
    expect(changedBy({ displayName: "Aiko", agent: { name: "Claude", ownParticipant: false } }, "en")).not.toBe("Aiko");
    expect(changedBy({ displayName: "Ada" }, "en")).toBe("Ada");
    expect(changedBy(null, "en")).toBeNull();
  });

  test("a change of the layers the rules refused is the person's own, and only the saved version can be taken", async () => {
    const view = await renderMap(newHost());
    view.host.server.restrictParts(view.documentId, (key) => key === "@head");
    await view.user.dblClick(view.getByRole("treeitem", { name: /^Snow/u }));
    const field = view.getByRole("textbox", { name: "New name of Snow" });
    await view.user.clear(field);
    await view.user.type(field, "Winter{Enter}");
    for (let step = 0; step < 10; step++) {
      await view.host.clock.advance(1000);
    }
    const list = await view.findByRole("region", { name: "Map changes waiting for your decision" });
    expect(within(list).getByText("You may not change this map's layers here, so your change was not saved.")).toBeTruthy();
    expect(within(list).queryByRole("button", { name: "Keep mine" })).toBeNull();
    await view.user.click(within(list).getByRole("button", { name: "Take the saved version" }));
    await waitFor(() => expect(view.queryByRole("region", { name: "Map changes waiting for your decision" })).toBeNull());
  });
});
