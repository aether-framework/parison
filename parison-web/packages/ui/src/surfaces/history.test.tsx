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
 * Tests of the history drawer, the list and the text difference.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, test, vi } from "vitest";
import { documentType } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";

import { HistoryAgentFilter, HistoryDrawer, HistoryList, TextDiff, type HistoryItem } from "./history.tsx";

afterEach(() => {
  cleanup();
  document.documentElement.lang = "en";
});

/**
 * Returns two changes today, one quiet line, and one from a former member a week ago.
 *
 * @param onRestore - the restore of the newest change
 * @returns the changes
 */
function items(onRestore: () => void): readonly HistoryItem[] {
  const now = Date.now();
  return [
    { id: "a", at: new Date(now - 60_000).toISOString(), person: { username: "aiko", displayName: "Aiko Tanaka" }, state: "Confirmed", change: "second", onRestore },
    { id: "b", at: new Date(now - 120_000).toISOString(), person: { username: "erik", displayName: "Erik" }, aside: true, title: "changed the source" },
    { id: "c", at: new Date(now - 180_000).toISOString(), person: { username: "aiko", displayName: "Aiko Tanaka" }, change: "first" },
    { id: "d", at: new Date(now - 7 * 86_400_000).toISOString(), person: null, state: "Approved" },
  ];
}

describe("HistoryList", () => {
  test("groups by day, names a former member and moves with the arrow keys and Enter", async () => {
    const restore = vi.fn();
    const user = userEvent.setup();
    render(<HistoryList status="ready" items={items(restore)} />);
    expect(screen.getByRole("heading", { name: "Today" })).toBeTruthy();
    expect(screen.getByText("A former member")).toBeTruthy();
    // Without a host the server's bounds are not known, and the list claims none.
    expect(screen.queryByText(/Changes are kept/)).toBeNull();
    const rows = Array.from(document.querySelectorAll<HTMLElement>("[data-history-row]"));
    expect(rows.map((row) => row.tabIndex)).toEqual([0, -1, -1, -1]);
    await user.tab();
    expect(document.activeElement).toBe(rows[0]);
    await user.keyboard("{ArrowDown}");
    expect(document.activeElement).toBe(rows[1]);
    await user.keyboard("{End}");
    expect(document.activeElement).toBe(rows[3]);
    await user.keyboard("{Home}{Enter}");
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Restore this" }));
    await user.keyboard("{Enter}");
    expect(restore).toHaveBeenCalledTimes(1);
  });

  test("says when loading failed and offers a retry, and pages", async () => {
    const retry = vi.fn();
    const more = vi.fn();
    const user = userEvent.setup();
    const { rerender } = render(<HistoryList status="failed" items={[]} onRetry={retry} />);
    expect(screen.getByRole("alert").textContent).toBe("The history could not be loaded.");
    await user.click(screen.getByRole("button", { name: "Try again" }));
    expect(retry).toHaveBeenCalled();
    rerender(<HistoryList status="ready" items={items(() => undefined)} hasMore onLoadMore={more} retention="Kept for a while." />);
    expect(screen.queryByText("Kept for a while.")).toBeNull();
    await user.click(screen.getByRole("button", { name: "Show older changes" }));
    expect(more).toHaveBeenCalled();
  });

  test("states the server's own bounds of the history, in the page's language", async () => {
    const notes = documentType<unknown>("acme.notes", "note");
    const kept = async (retention: { readonly days: number; readonly maxPerPath: number }, language: string): Promise<string | null> => {
      document.documentElement.lang = language;
      const view = await renderView(() => <HistoryList status="ready" items={[]} />, {
        documentType: notes,
        content: {},
        host: createFakeHost({ historyRetention: retention }),
      });
      const line = await view.findByText(/kept|erhalten|保存/);
      const text = line.textContent;
      view.unmount();
      return text;
    };
    expect(await kept({ days: 90, maxPerPath: 50 }, "en")).toBe("Changes are kept for 90 days, at most the latest 50 of each value.");
    expect(await kept({ days: 1, maxPerPath: 3 }, "en")).toBe("Changes are kept for 1 day, at most the latest 3 of each value.");
    expect(await kept({ days: 0, maxPerPath: 200 }, "en")).toBe("Changes are kept for less than a day, at most the latest 200 of each value.");
    expect(await kept({ days: 365, maxPerPath: 200 }, "de")).toBe("Änderungen bleiben 365 Tage erhalten, von jedem Wert höchstens die letzten 200.");
    expect(await kept({ days: 30, maxPerPath: 10 }, "ja")).toBe("変更は 30 日間保存されます（各値につき最新 10 件まで）。");
  });

  test("leaves the line out when the server does not say, or when the caller does", async () => {
    const notes = documentType<unknown>("acme.notes", "note");
    const silent = await renderView(() => <HistoryList status="ready" items={[]} />, {
      documentType: notes,
      content: {},
      host: createFakeHost({ historyRetention: null }),
    });
    expect(silent.getByText("No changes yet.")).toBeTruthy();
    expect(silent.queryByText(/Changes are kept/)).toBeNull();
    silent.unmount();
    const quiet = await renderView(() => <HistoryList status="ready" items={[]} retention={null} />, { documentType: notes, content: {} });
    await quiet.host.clock.advance(0);
    expect(quiet.queryByText(/Changes are kept/)).toBeNull();
  });

  test("speaks German and Japanese with the page", () => {
    document.documentElement.lang = "ja";
    render(<HistoryList status="ready" items={[]} />);
    expect(screen.getByText("まだ変更はありません。")).toBeTruthy();
    cleanup();
    document.documentElement.lang = "de";
    render(<HistoryList status="loading" items={[]} />);
    expect(screen.getByRole("status").textContent).toBe("Verlauf wird geladen …");
  });
});

describe("HistoryDrawer", () => {
  test("closes on Escape and with its button", async () => {
    const close = vi.fn();
    const user = userEvent.setup();
    render(<HistoryDrawer title="History — Japanese · Fire!" status="ready" items={items(() => undefined)} onClose={close} toolbar={<span>filter</span>} />);
    expect(screen.getByRole("complementary", { name: "History — Japanese · Fire!" })).toBeTruthy();
    await user.tab();
    await user.keyboard("{Escape}");
    expect(close).toHaveBeenCalledTimes(1);
    await user.click(screen.getByRole("button", { name: "Close the history" }));
    expect(close).toHaveBeenCalledTimes(2);
  });
});

describe("TextDiff", () => {
  test("marks removed and added parts for sight and for screen readers", () => {
    render(<TextDiff before="Light the fire" after="Light the big fire" lang="en" />);
    const added = document.querySelector("ins");
    expect(added?.textContent).toBe("added: big ");
    expect(document.querySelector("del")).toBeNull();
  });

  test("diffs Japanese by grapheme", () => {
    render(<TextDiff before="火を灯せ！" after="灯火を上げろ！" lang="ja" />);
    const paragraph = document.querySelector("p[lang='ja']");
    expect(paragraph).toBeTruthy();
    for (const removed of document.querySelectorAll("del")) {
      expect([...removed.textContent.replace("removed: ", "")].length).toBeLessThanOrEqual(2);
    }
  });

  test("shows an empty side as empty and offers the whole texts for a rewrite", async () => {
    const user = userEvent.setup();
    render(<TextDiff before={null} after="Fire!" lang="en" />);
    expect(screen.getByText("(empty)")).toBeTruthy();
    cleanup();
    render(<TextDiff before="one two three four five" after="uno dos tres cuatro cinco" lang="en" />);
    await user.click(screen.getByRole("button", { name: "Show full texts" }));
    expect(screen.getByText("Before")).toBeTruthy();
    expect(screen.getByText("uno dos tres cuatro cinco")).toBeTruthy();
  });
});

describe("agents in the history", () => {
  const claude = { connectionId: "c-1", name: "Claude", ownParticipant: false, personId: "u-aiko", personName: "Aiko" };
  const lektor = { connectionId: "c-2", name: "Lektor-Bot", ownParticipant: true, personId: "u-jonas", personName: "Jonas" };

  test("names a change an agent made with its person, never as the person alone", () => {
    const now = new Date().toISOString();
    render(
      <HistoryList
        status="ready"
        items={[
          { id: "1", at: now, person: { displayName: "Aiko", username: "aiko", agent: claude } },
          { id: "2", at: now, person: { displayName: "Jonas", username: "jonas", agent: lektor } },
          { id: "3", at: now, person: { displayName: "Aiko", username: "aiko" } },
        ]}
      />,
    );
    expect(screen.getByText("Aiko (via Claude)")).toBeTruthy();
    expect(screen.getByText("Lektor-Bot (for Jonas)")).toBeTruthy();
    expect(screen.getByText("Aiko")).toBeTruthy();
  });

  test("the filter is absent without agents, offers each agent with its person, and goes back to everyone", async () => {
    const onChange = vi.fn();
    const user = userEvent.setup();
    const { container, rerender } = render(<HistoryAgentFilter agents={[]} value={null} onChange={onChange} />);
    expect(container.textContent).toBe("");
    rerender(<HistoryAgentFilter agents={[claude, lektor]} value={null} onChange={onChange} />);
    const picker = screen.getByRole("combobox", { name: "Changes by" });
    expect(picker.textContent).toContain("Everyone’s changes");
    await user.click(picker);
    await user.click(await screen.findByRole("option", { name: "Lektor-Bot (for Jonas)" }));
    expect(onChange).toHaveBeenLastCalledWith("c-2");
    rerender(<HistoryAgentFilter agents={[]} value="c-2" onChange={onChange} />);
    await user.click(screen.getByRole("combobox", { name: "Changes by" }));
    await user.click(await screen.findByRole("option", { name: "Everyone’s changes" }));
    expect(onChange).toHaveBeenLastCalledWith(null);
  });
});
