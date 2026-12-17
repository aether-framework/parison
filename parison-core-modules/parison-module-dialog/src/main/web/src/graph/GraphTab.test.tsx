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
 * Tests the graph of a conversation as a person uses it: the list a screen reader reads has every part, going to a
 * part is the same as going there in the outline, and the checks lead to what they found.
 *
 * @packageDocumentation
 */

import type { ListedProblem, ProblemListing } from "@parison/module-sdk";
import { cleanup, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { DialogContent, NodeJson } from "../script/document.ts";
import { openDialog } from "../testing/openDialog.tsx";

/** Two people who talk. */
const CAST: DialogContent["cast"] = [
  { id: "mira", who: { extra: "Mira" } },
  { id: "you", who: { player: true } },
];

/** A line, a choice with a line in its first answer, a jump back, and a line nothing leads to. */
const NODES: readonly NodeJson[] = [
  { id: "a", kind: "line", line: { speaker: "mira" } },
  { id: "q", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }] } },
  { id: "b", kind: "line", line: { speaker: "mira" }, in: { node: "q", outcome: "yes" } },
  { id: "back", kind: "jump", target: "a", in: { node: "q", outcome: "no" } },
  { id: "z", kind: "end" },
  { id: "never", kind: "line", line: { speaker: "you" } },
];

/** What the checks report. */
const checks: { listing: ProblemListing } = { listing: { status: "off", problems: [], checking: false } };

vi.mock(import("@parison/module-sdk"), async (original) => ({ ...(await original()), useProblems: () => checks.listing }));

afterEach(() => {
  cleanup();
  checks.listing = { status: "off", problems: [], checking: false };
});

/**
 * Makes a problem of the conversation.
 *
 * @param path - where it points
 * @param message - what is wrong
 * @returns the problem
 */
function problem(path: string, message: string): ListedProblem {
  return { source: "core.dialog", code: "test", severity: "error", message, documentId: "d", documentName: "Document", part: null, path, fixes: [], documentVersion: 1, computedAt: null } as unknown as ListedProblem;
}

/**
 * Opens the graph as a list.
 *
 * @returns the open conversation and the list
 */
async function openList(): Promise<{ readonly open: Awaited<ReturnType<typeof openDialog>>; readonly list: HTMLElement }> {
  const open = await openDialog({ cast: CAST, nodes: NODES });
  await open.view.user.click(screen.getByRole("tab", { name: /Graph/ }));
  await open.view.user.click(screen.getByRole("button", { name: "List" }));
  return { open, list: await screen.findByRole("region", { name: "How the conversation branches" }) };
}

describe("the list beside the picture", () => {
  test("names every part once, in the order of the outline, and the end the conversation runs into", async () => {
    const { list } = await openList();
    const entries = list.querySelectorAll(":scope ol > li");
    expect([...entries].map((entry) => entry.getAttribute("data-entry"))).toEqual(["a", "q", "b", "back", "z", "never", "$end"]);
    expect(within(list).getByRole("button", { name: "End of the conversation" })).toBeTruthy();
  });

  test("tells by words where a part leads and that nothing leads to a stray line", async () => {
    const { list } = await openList();
    const choice = list.querySelector('[data-entry="q"]') as HTMLElement;
    expect(within(choice).getAllByRole("listitem").map((item) => item.textContent)).toEqual(expect.arrayContaining([expect.stringMatching(/Answer 1/), expect.stringMatching(/Answer 2/)]));
    const jump = list.querySelector('[data-entry="back"]') as HTMLElement;
    expect(jump.textContent).toMatch(/goes back to/);
    const stray = list.querySelector('[data-entry="never"]') as HTMLElement;
    expect(stray.textContent).toMatch(/Nothing leads here/);
  });

  test("going to a part is going to its row: the outline finds the person there", async () => {
    const { open, list } = await openList();
    const entry = list.querySelector('[data-entry="b"] > button') as HTMLButtonElement;
    await open.view.user.click(entry);
    expect(entry.getAttribute("aria-current")).toBe("true");
    await open.view.user.click(screen.getByRole("tab", { name: /Outline|Conversation/ }));
    expect(open.row("b").getAttribute("aria-selected")).toBe("true");
  });

  test("the choice of list over picture is kept when the tab is opened again", async () => {
    const { open } = await openList();
    await open.view.user.click(screen.getByRole("tab", { name: /Outline|Conversation/ }));
    await open.view.user.click(screen.getByRole("tab", { name: /Graph/ }));
    expect(screen.getByRole("button", { name: "List" }).getAttribute("aria-pressed")).toBe("true");
    expect(screen.getByRole("region", { name: "How the conversation branches" })).toBeTruthy();
  });
});

describe("the checks", () => {
  test("list what was found and show the part it is about", async () => {
    checks.listing = { status: "ready", checking: false, problems: [problem("/nodes/{b}/line", "Mira has nothing to say"), problem("/cast", "Someone is missing")] };
    const { open, list } = await openList();
    const panel = screen.getByRole("region", { name: "Checks" });
    expect(within(panel).getByText("Mira has nothing to say")).toBeTruthy();
    expect(within(panel).getByText("Someone is missing")).toBeTruthy();
    expect((list.querySelector('[data-entry="b"]') as HTMLElement).textContent).toMatch(/Mira has nothing to say/);
    const shows = within(panel).getAllByRole("button", { name: "Show in the graph" });
    expect(shows).toHaveLength(1);
    await open.view.user.click(shows[0] as HTMLElement);
    expect(list.querySelector('[data-entry="b"] > button')?.getAttribute("aria-current")).toBe("true");
  });

  test("say when nothing was found, and are not there on a host without checks", async () => {
    checks.listing = { status: "ready", checking: false, problems: [] };
    await openList();
    expect(within(screen.getByRole("region", { name: "Checks" })).getByText("The checks found nothing in this conversation.")).toBeTruthy();
    cleanup();
    checks.listing = { status: "off", problems: [], checking: false };
    await openList();
    expect(screen.queryByRole("region", { name: "Checks" })).toBeNull();
  });
});
