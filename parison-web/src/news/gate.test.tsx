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
 * Tests of the gate of the page of news: it opens only on landing at the start with nothing open and a highlight for
 * the person, at most once per entry, never when the switch is off or the news cannot be read, and records what was
 * heard.
 *
 * @packageDocumentation
 */

import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { News } from "@/api/types";
import { clearResources } from "@/data/resource";
import { forgetEntries, markNewsSeen, NEWS_WAIT_MS, useNewsGate, type NewsMoment } from "@/news/gate";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  news: null as unknown,
  fail: false,
  reads: 0,
  seen: [] as unknown[],
  how: [] as unknown[],
}));

vi.mock("@/api/releases", () => ({
  getNews: () => {
    api.reads++;
    return api.fail ? Promise.reject(new Error("no news")) : Promise.resolve(api.news);
  },
  markReleasesSeen: (project: unknown, owners: unknown, highlights: unknown) => {
    api.seen.push(owners);
    api.how.push({ project, highlights });
    return Promise.resolve();
  },
}));

/** News with one highlight of the fake map module. */
const PAGE: News = {
  page: true,
  showPage: true,
  highlights: [
    {
      owner: "acme.tilemap",
      ownerName: { text: "Maps", translations: {} },
      version: "0.3.0",
      entry: {
        id: "bulk",
        kind: "NEW",
        highlight: true,
        tier: "HIGHLIGHT",
        wide: false,
        title: { text: "Paint several tiles", translations: {} },
        text: { text: "Select tiles and paint them at once.", translations: {} },
        audience: { activities: [], documentTypes: [], administrators: false, everyone: false },
        documentation: [],
      },
    },
  ],
  more: 0,
  entries: [],
  owners: [{ owner: "acme.tilemap", name: { text: "Maps", translations: {} }, seen: "0.2.0", upTo: "0.3.0" }],
};

beforeEach(() => {
  api.news = PAGE;
  api.fail = false;
  api.reads = 0;
  api.seen = [];
  api.how = [];
});

afterEach(() => {
  cleanup();
  clearResources();
  forgetEntries();
});

/**
 * Runs the gate for project `p1`.
 *
 * @param moment - what differs from landing on the start with nothing open
 * @returns the hook's result
 */
function gate(moment: Partial<NewsMoment> = {}): ReturnType<typeof renderHook<ReturnType<typeof useNewsGate>, unknown>> {
  return renderHook(() => useNewsGate({ projectId: "p1", active: true, atStart: true, openWork: false, ...moment }));
}

describe("the gate of the page of news", () => {
  it("waits for the news, then shows the page when a highlight concerns the person", async () => {
    const { result } = gate();
    expect(result.current).toBe("wait");
    await waitFor(() => expect(result.current).toBe("show"));
  });

  it("lets the person in when the switch is off, there is no highlight, or the news cannot be read", async () => {
    api.news = { ...PAGE, page: false, showPage: false };
    const off = gate();
    await waitFor(() => expect(off.result.current).toBe("enter"));
    off.unmount();
    clearResources();
    forgetEntries();

    api.news = { ...PAGE, highlights: [] };
    const none = gate();
    await waitFor(() => expect(none.result.current).toBe("enter"));
    none.unmount();
    clearResources();
    forgetEntries();

    api.fail = true;
    const failing = gate();
    await waitFor(() => expect(failing.result.current).toBe("enter"));
  });

  it("never opens over open work, on a deep link, or before the onboarding's gate let the person in, and reads nothing then", () => {
    expect(gate({ openWork: true }).result.current).toBe("enter");
    forgetEntries();
    expect(gate({ atStart: false }).result.current).toBe("enter");
    forgetEntries();
    expect(gate({ active: false }).result.current).toBe("enter");
    expect(gate({ projectId: undefined }).result.current).toBe("enter");
    expect(api.reads).toBe(0);
  });

  it("keeps the first decision of an entry: a person who entered on a document is not stopped at the start later", () => {
    gate({ atStart: false }).unmount();
    expect(gate().result.current).toBe("enter");
    expect(api.reads).toBe(0);
  });

  it("opens once: after the news was heard, the next landing enters at once", async () => {
    const first = gate();
    await waitFor(() => expect(first.result.current).toBe("show"));
    first.unmount();
    await markNewsSeen("p1", PAGE, "page");
    expect(api.seen).toEqual([PAGE.owners]);
    expect(api.how).toEqual([{ project: "p1", highlights: true }]);
    expect(gate().result.current).toBe("enter");
  });

  it("records only the page's highlights from the page and everything from the changelog, in the project", async () => {
    await markNewsSeen("p1", PAGE, "changelog");
    expect(api.how).toEqual([{ project: "p1", highlights: false }]);
  });

  it("sends nothing when no owner has news", async () => {
    await markNewsSeen("p1", { owners: [] }, "page");
    expect(api.seen).toEqual([]);
  });

  it("forgets its decisions when another person signs in, so their first landing may open the page", async () => {
    gate({ atStart: false }).unmount();
    clearResources();
    const next = gate();
    await waitFor(() => expect(next.result.current).toBe("show"), { timeout: patience(2000) });
  });

  it("lets the person in when the news takes too long, and does not stop them later", () => {
    vi.useFakeTimers();
    try {
      api.news = new Promise(() => undefined);
      const slow = gate();
      expect(slow.result.current).toBe("wait");
      act(() => {
        vi.advanceTimersByTime(NEWS_WAIT_MS);
      });
      expect(slow.result.current).toBe("enter");
      slow.unmount();
      expect(gate().result.current).toBe("enter");
    } finally {
      vi.useRealTimers();
    }
  });
});
