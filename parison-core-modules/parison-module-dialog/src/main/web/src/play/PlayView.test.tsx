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

import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";
import { fakeService } from "@parison/module-sdk/testing";
import type { OwnedTexts, OwnedTextsProps, OwnedTextView } from "@parison-api/core.translation";
import { act, cleanup, screen, waitFor } from "@testing-library/react";
import { useEffect } from "react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, test } from "vitest";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { AT_END, keyOfWay } from "../outline/rows.ts";
import { openDialog } from "../testing/openDialog.tsx";
import type { PlayRequest, Played } from "./wire.ts";

const PLAY = "core.dialog.play";

const CAST: DialogContent["cast"] = [{ id: "mira", who: { extra: "Mira" } }];

const NODES: readonly NodeJson[] = [
  { id: "a", kind: "line", line: { speaker: "mira" } },
  { id: "q", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }, { id: "gold" }] } },
  { id: "b", kind: "line", line: { speaker: "mira" } },
];

const STORED: Readonly<Record<string, string>> = { "n.a": "Fresh bread!", "n.q.a.yes": "Yes, please.", "n.q.a.gold": "I'll pay in gold.", "n.b": "Here you go." };

/** Translation's strings, holding the stored texts above. */
const STRINGS = fakeService(
  "core.translation/strings@1",
  {
    ofDocument: async () => Object.fromEntries(Object.entries(STORED).map(([slot, source]) => [slot, { source }])),
    subscribe: () => () => undefined,
  } as never,
  "1.1.0",
);

/**
 * Answers as the server's walker would for the conversation above.
 *
 * @param input - what the browser sent
 * @returns where the play stands
 */
function walk(input: PlayRequest): Played {
  const gold = typeof input.world?.gold === "number" ? input.world.gold : 0;
  const base = { notes: [], taken: [], sure: true, before: { gold }, now: { gold }, changed: [], start: { gold } };
  if (input.picks.length === 0) {
    return {
      ...base,
      used: 0,
      steps: [{ node: "a" }],
      stop: {
        why: "choice",
        node: "q",
        options: [
          { outcome: "yes", state: "offered", text: "n.q.a.yes" },
          { outcome: "no", state: "taken", text: "n.q.a.no" },
          { outcome: "gold", state: "not-now", text: "n.q.a.gold", explanation: { truth: "FALSE", reason: { text: "You have less than 10 gold.", translations: {} }, parts: [] } },
        ],
      },
    };
  }
  return { ...base, used: input.picks.length, steps: [{ node: "a" }, { node: "q", outcome: "yes" }, { node: "b" }], stop: { why: "over", options: [] }, now: { gold: gold + 5 }, changed: ["gold"], start: { gold: gold + 5 } };
}

/**
 * Opens the conversation and its play tab.
 *
 * @param again - the earlier view whose conversation and preferences are opened again; a new conversation when missing
 * @returns the opened conversation
 */
async function play(again?: Awaited<ReturnType<typeof openDialog>>): Promise<Awaited<ReturnType<typeof openDialog>>> {
  const opened = await openDialog(
    { cast: CAST, nodes: NODES },
    { modules: [STRINGS], ...(again === undefined ? {} : { again: again.view }), prepare: (host) => host.setAction(PLAY, (input) => walk(input as PlayRequest)) },
  );
  await userEvent.click(screen.getByRole("tab", { name: "Play" }));
  await screen.findByText("Fresh bread!");
  return opened;
}

/** The texts as Translation's fields show them, typed ones included; a slot that is missing there is not read yet. */
const shown = new Map<string, OwnedTextView>();

/** Who listens for changes of {@link shown}. */
const listeners = new Set<() => void>();

/** The handle Translation's keeper gives the view. */
const HANDLE: OwnedTexts = {
  read: (slot) => shown.get(slot) ?? null,
  rowOf: () => null,
  subscribe: (listener) => {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },
  begin: () => undefined,
  retry: () => undefined,
};

/**
 * Sets what a field shows, as if the person typed it, and tells the listeners.
 *
 * @param slot - the name of the text
 * @param text - the typed text
 */
function type(slot: string, text: string): void {
  shown.set(slot, { text, stage: "waiting", other: null, refusal: null });
  for (const listener of [...listeners]) listener();
}

/**
 * Stands in for Translation's keeper: hands the view the handle above.
 *
 * @param props - the source and the receiver of the handle
 * @returns nothing to see
 */
function Keeper({ onTexts }: OwnedTextsProps): null {
  useEffect(() => {
    onTexts?.(HANDLE);
    return () => onTexts?.(null);
  }, [onTexts]);
  return null;
}

/** A stand-in for Translation with its strings and its keeper of typed texts. */
const TRANSLATION = defineModule({
  id: "core.translation",
  views: [],
  services: STRINGS.services,
  slots: [defineProvidedComponent("core.translation/owned-texts@1")],
  contributions: [provideComponent("core.translation/owned-texts@1", async () => Keeper)],
});

afterEach(() => {
  cleanup();
  shown.clear();
  listeners.clear();
});

describe("playing a conversation", () => {
  test("plays the conversation as it is on the screen, with its stored words and who says them", async () => {
    const { view, dialog } = await play();
    expect(view.host.actionRuns(PLAY)[0]).toEqual({ content: dialog(), picks: [] });
    expect(screen.getAllByText("Mira").length).toBeGreaterThan(0);
    expect(screen.getByText("What does the player answer?")).toBeTruthy();
  });

  test("an answer that is not offered cannot be picked and says why, the one already given says so", async () => {
    await play();
    const gold = screen.getByRole("button", { name: "I'll pay in gold." });
    expect(gold.hasAttribute("disabled")).toBe(true);
    expect(screen.getByText("You have less than 10 gold.", { exact: false })).toBeTruthy();
    expect(screen.getByText("Already given once.", { exact: false })).toBeTruthy();
  });

  test("an answer goes on with the conversation and shows what it changed; start over forgets it", async () => {
    const { view } = await play();
    await userEvent.click(screen.getByRole("button", { name: "Yes, please." }));
    await screen.findByText("Here you go.");
    expect(view.host.actionRuns(PLAY).at(-1)).toMatchObject({ picks: [{ node: "q", outcome: "yes" }] });
    expect(screen.getByText("The conversation is over.")).toBeTruthy();
    expect(screen.getByText("gold")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Start over" }));
    await waitFor(() => expect(view.host.actionRuns(PLAY).at(-1)).toMatchObject({ picks: [] }));
    await waitFor(() => expect(screen.queryByText("Here you go.")).toBeNull());
  });

  test("an answer picked by keyboard keeps the focus where the conversation stands and reads out the last line", async () => {
    await play();
    screen.getByRole("button", { name: "Yes, please." }).focus();
    await userEvent.keyboard("{Enter}");
    await screen.findByText("Here you go.");
    const stop = screen.getByRole("region", { name: "The conversation is over." });
    await waitFor(() => expect(stop.contains(document.activeElement)).toBe(true));
    expect(document.querySelector("[aria-live=polite]")?.textContent).toBe("Mira: Here you go. The conversation is over.");
    await userEvent.keyboard("{Shift>}{Tab}{/Shift}");
    expect(document.activeElement?.tagName).toBe("BUTTON");
  });

  test("while the next step is on its way an answer stays where it is and does nothing", async () => {
    const { view } = await play();
    let answer: (played: Played) => void = () => undefined;
    view.host.setAction(PLAY, () => new Promise<Played>((resolve) => (answer = resolve)));
    const yes = screen.getByRole("button", { name: "Yes, please." });
    await userEvent.click(yes);
    const runs = view.host.actionRuns(PLAY).length;
    await waitFor(() => expect(yes.getAttribute("aria-disabled")).toBe("true"));
    expect(yes.hasAttribute("disabled")).toBe(false);
    await userEvent.click(yes);
    expect(view.host.actionRuns(PLAY).length).toBe(runs);
    act(() => answer(walk({ content: { cast: [], nodes: [] } as never, picks: [{ node: "q", outcome: "yes" }] })));
    await screen.findByText("Here you go.");
  });

  test("a failed play says why and keeps what was shown", async () => {
    const { view } = await play();
    view.host.setAction(PLAY, () => {
      throw new Error("The conversation has more than 2,000 parts");
    });
    await userEvent.click(screen.getByRole("button", { name: "Yes, please." }));
    expect((await screen.findByRole("alert")).textContent).toContain("more than 2,000 parts");
    expect(screen.getByText("Fresh bread!")).toBeTruthy();
  });

  test("plays the words as they are typed, before the server has them, and the stored ones where nothing is typed", async () => {
    type("n.a", "Fresh rye!");
    await openDialog({ cast: CAST, nodes: NODES }, { modules: [TRANSLATION], prepare: (host) => host.setAction(PLAY, (input) => walk(input as PlayRequest)) });
    await userEvent.click(screen.getByRole("tab", { name: "Play" }));
    await screen.findByText("Fresh rye!");
    expect(screen.queryByText("Fresh bread!")).toBeNull();
    await screen.findByRole("button", { name: "Yes, please." });
    act(() => type("n.a", "Fresh rye, still warm!"));
    await screen.findByText("Fresh rye, still warm!");
    act(() => type("n.q.a.yes", ""));
    await waitFor(() => expect(screen.queryByRole("button", { name: "Yes, please." })).toBeNull());
  });

  test("choices the conversation has no room for for a moment are only hidden, and come back when it has room again", async () => {
    const first = await play();
    await userEvent.click(screen.getByRole("button", { name: "Yes, please." }));
    await screen.findByText("Here you go.");
    cleanup();

    // A colleague removes the choice for a moment, or an undo takes it away: the walk has no room for the pick.
    const without = await openDialog(
      { cast: CAST, nodes: NODES },
      { modules: [STRINGS], again: first.view, prepare: (host) => host.setAction(PLAY, (input) => walk({ ...(input as PlayRequest), picks: [] })) },
    );
    await userEvent.click(screen.getByRole("tab", { name: "Play" }));
    await screen.findByRole("button", { name: "Yes, please." });
    expect(screen.getByRole("button", { name: "Take back the last choice" }).hasAttribute("disabled")).toBe(true);
    cleanup();

    const again = await play(without);
    expect(again.view.host.actionRuns(PLAY)[0]).toMatchObject({ picks: [{ node: "q", outcome: "yes" }] });
    await screen.findByText("Here you go.");
  });

  test("play from here starts at the part of the row the person stands on, and is not offered on a row that is no part", async () => {
    const opened = await openDialog({ cast: CAST, nodes: NODES }, { modules: [STRINGS], prepare: (host) => host.setAction(PLAY, (input) => walk(input as PlayRequest)) });
    opened.focus(AT_END);
    await userEvent.click(screen.getByRole("tab", { name: "Play" }));
    await screen.findByText("Fresh bread!");
    expect(screen.getByRole("button", { name: "Play from the selected line" }).hasAttribute("disabled")).toBe(true);
    await userEvent.click(screen.getByRole("tab", { name: /Outline|Conversation/ }));
    opened.focus(keyOfWay("q", "yes"));
    await userEvent.click(screen.getByRole("tab", { name: "Play" }));
    await userEvent.click(await screen.findByRole("button", { name: "Play from the selected line" }));
    await waitFor(() => expect(opened.view.host.actionRuns(PLAY).at(-1)).toMatchObject({ from: "q", picks: [] }));
  });

  test("set as start plays again in the world this play-through leaves, kept for the next visit; reset forgets it all", async () => {
    const first = await play();
    await userEvent.click(screen.getByRole("button", { name: "Yes, please." }));
    await screen.findByText("Here you go.");
    await userEvent.click(screen.getByRole("button", { name: "Set as start" }));
    await waitFor(() => expect(first.view.host.actionRuns(PLAY).at(-1)).toEqual({ content: first.dialog(), picks: [], world: { gold: 5 } }));
    await screen.findByText("The conversation starts in the world an earlier play-through left", { exact: false });
    await userEvent.click(screen.getByRole("button", { name: "Yes, please." }));
    await waitFor(() => expect(first.view.host.actionRuns(PLAY).at(-1)).toMatchObject({ picks: [{ node: "q", outcome: "yes" }], world: { gold: 5 } }));
    cleanup();

    const again = await play(first);
    expect(again.view.host.actionRuns(PLAY)[0]).toEqual({ content: again.dialog(), picks: [{ node: "q", outcome: "yes" }], world: { gold: 5 } });
    await screen.findByText("Here you go.");
    await userEvent.click(screen.getByRole("button", { name: "Reset" }));
    await waitFor(() => expect(again.view.host.actionRuns(PLAY).at(-1)).toEqual({ content: again.dialog(), picks: [] }));
    expect(screen.queryByText("The conversation starts in the world an earlier play-through left", { exact: false })).toBeNull();
    expect(screen.getByRole("button", { name: "Reset" }).hasAttribute("disabled")).toBe(true);
  });
});
