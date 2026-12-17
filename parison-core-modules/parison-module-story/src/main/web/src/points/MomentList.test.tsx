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
 * Tests of the list of moments: the first sentence within seconds, the next with Enter, nothing typed lost, nothing
 * made twice, moved by every way, and deleted only with time to bring it back.
 *
 * @packageDocumentation
 */

import { continueTab, createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup, createEvent, fireEvent, within } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { PointJson, StoryJson } from "../api.ts";
import definition from "../index.ts";
import { TEXT_LIMIT } from "../model/limits.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { CREATE_POINTS, ORDER_POINTS, TRASH_POINT } from "../service/actions.ts";
import type { PointToCreate } from "../service/actions.ts";
import { addPoint, createPoints, playPointActions, requestError, storedPoints } from "../testing/pointActions.ts";
import type { Trouble } from "../testing/pointActions.ts";

import { SEND_AGAIN_MS } from "./momentQueue.ts";
import { LOOK_MS } from "./useListAction.ts";
import { UNDO_MS } from "./useMoments.ts";

const [storyView] = definition.views;

/** Ends a test; what the person wrote would otherwise be in the next one's field. */
function leave(): void {
  cleanup();
  window.localStorage.clear();
  window.sessionStorage.clear();
}

/** A story with two threads. */
const STORY: StoryJson = { ...EMPTY_STORY, threads: [{ id: "th1", name: "The stranger", color: "sky", question: "" }, { id: "th2", name: "", color: "rose", question: "" }] };

/**
 * Makes a host with the moments "One", "Two" and "Three".
 *
 * @param second - what "Two" carries
 * @returns the host
 */
function hostOfThree(second: Partial<PointJson> = {}): FakeHost {
  const host = createFakeHost();
  addPoint(host, "p1", { title: "One", rank: "B" });
  addPoint(host, "p2", { title: "Two", rank: "M", ...second });
  addPoint(host, "p3", { title: "Three", rank: "T" });
  return host;
}

/**
 * Opens the story at its moments.
 *
 * @param host - the host with the moments
 * @param options - the role, the language and what else differs
 * @param shown - the view, unless a test puts something around it
 * @returns the rendered view, the moments on the screen and what lets requests fail
 */
async function open(host: FakeHost = createFakeHost(), options: Partial<RenderViewOptions<unknown>> = {}, shown = storyView) {
  if (shown === undefined) throw new Error("the module declares no view of the story");
  const trouble: Trouble = playPointActions(host);
  const view = await renderView(shown, { content: STORY, module: definition, host, intent: { tab: "moments" }, ...options });
  await settle(host);
  const rows = (): readonly HTMLElement[] => [...view.container.querySelectorAll<HTMLElement>("[data-moment]")];
  return {
    ...view,
    trouble,
    rows,
    row: (text: string): HTMLElement => {
      const found = rows().find((row) => row.textContent.includes(text));
      if (found === undefined) throw new Error(`no row says ${text}: ${rows().map((row) => row.textContent).join(" | ")}`);
      return found;
    },
    // The sentences on the screen, in their order.
    shown: (): readonly string[] => rows().map((row) => /One|Two|Three|Four|A knock|Nobody|The lamp/.exec(row.textContent)?.[0] ?? row.textContent),
  };
}

/**
 * Lets requests and their answers through.
 *
 * @param host - the host
 * @param ms - the time that passes first
 */
async function settle(host: FakeHost, ms = 0): Promise<void> {
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(round === 0 ? ms : 0));
}

/**
 * Reads the sentences the server has, in their order.
 *
 * @param host - the host
 * @returns the sentences
 */
const saved = (host: FakeHost): readonly string[] => storedPoints(host).map((point) => point.content.title);

describe("writing moments down", () => {
  afterEach(leave);

  test("an empty story asks one question, and Enter writes the answer down and waits for the next", async () => {
    const view = await open();

    expect(view.getByRole("heading", { level: 1, name: "What happens in your game?" })).toBeTruthy();
    const [field, ...others] = within(view.getByRole("tabpanel")).getAllByRole("textbox");
    expect(others).toEqual([]);
    if (field === undefined) throw new Error("there is no field");
    await view.user.click(field);
    await view.user.keyboard("A knock at the door.{Enter}");
    expect(document.activeElement).toBe(view.getByRole("textbox", { name: "What happens next?" }));
    await view.user.keyboard("Nobody is there.{Enter}");
    await settle(view.host);

    expect(view.shown()).toEqual(["A knock", "Nobody"]);
    expect(saved(view.host)).toEqual(["A knock at the door.", "Nobody is there."]);
    expect(document.activeElement, "the keyboard never left the field").toBe(view.getByRole("textbox", { name: "What happens next?" }));
    expect((document.activeElement as HTMLTextAreaElement).value).toBe("");
  });

  test("a double press makes one moment", async () => {
    const view = await open();

    await view.user.type(view.getByRole("textbox"), "A knock at the door.");
    await view.user.dblClick(view.getByRole("button", { name: "Write it down" }));
    await view.user.keyboard("{Enter}{Enter}");
    await settle(view.host);

    expect(saved(view.host)).toEqual(["A knock at the door."]);
    expect(view.host.actionRuns(CREATE_POINTS.id)).toHaveLength(1);
  });

  test("an answer that got lost makes no second moment", async () => {
    const view = await open();
    view.trouble.answerLost = true;

    await view.user.type(view.getByRole("textbox"), "A knock at the door.{Enter}");
    await settle(view.host);
    const again = view.queryByRole("button", { name: "Try again" });
    if (again !== null) await view.user.click(again);
    await settle(view.host);

    expect(saved(view.host)).toEqual(["A knock at the door."]);
    expect(view.shown()).toEqual(["A knock"]);
    expect(view.queryByText(/Not saved yet/)).toBeNull();
  });

  test("a moment that is not saved stays with its reason, goes out again, and comes back into the field", async () => {
    const view = await open();
    view.trouble.refused = "The server is being restarted.";

    await view.user.type(view.getByRole("textbox"), "A knock at the door.{Enter}Nobody is there.{Enter}");
    await settle(view.host);
    expect(view.getAllByText(/Not saved yet\./)).toHaveLength(2);
    expect(view.row("A knock").textContent).toContain("The server is being restarted.");
    expect(saved(view.host)).toEqual([]);

    await view.user.click(within(view.row("Nobody")).getByRole("button", { name: "Put it back into the field" }));
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("Nobody is there.");
    expect(document.activeElement).toBe(view.getByRole("textbox"));

    view.trouble.refused = null;
    await view.user.click(view.getByRole("button", { name: "Try again" }));
    await settle(view.host);
    expect(saved(view.host)).toEqual(["A knock at the door."]);
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value, "what is in the field stays there").toBe("Nobody is there.");
  });

  test("a moment taken back after the role fell to reading stays on the screen, to copy but not to send, and is sent once the role is back", async () => {
    const view = await open();
    view.trouble.refused = "You may not change this story.";
    await view.user.type(view.getByRole("textbox"), "A knock at the door.{Enter}Half a sent");
    await settle(view.host);
    view.host.setRole("VIEWER");
    await settle(view.host);

    const field = view.getByRole("textbox") as HTMLTextAreaElement;
    expect(field.value, "half a sentence stays when the role falls").toBe("Half a sent");
    expect(field.readOnly).toBe(true);
    expect(view.getByText("You can only read this story right now.")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Put it back into the field" }));
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toContain("A knock at the door.");
    expect(view.getByText(/may not write moments right now/), "the reason is said").toBeTruthy();
    expect((view.getByRole("button", { name: "Write it down" }) as HTMLButtonElement).disabled).toBe(true);
    await view.user.type(view.getByRole("textbox"), "{Enter}");
    await settle(view.host);
    expect(saved(view.host), "nothing is sent while the person may not write").toEqual([]);

    view.trouble.refused = null;
    view.host.setRole("EDITOR");
    await settle(view.host);
    await view.user.click(view.getByRole("button", { name: "Write it down" }));
    await settle(view.host);
    expect(saved(view.host)).toHaveLength(2);
    expect(saved(view.host).filter((title) => title.includes("A knock"))).toHaveLength(1);
  });

  test("a connection that is back sends what did not get through", async () => {
    const view = await open();
    view.trouble.refused = "No connection.";
    await view.user.type(view.getByRole("textbox"), "A knock at the door.{Enter}");
    await settle(view.host);

    view.trouble.refused = null;
    act(() => { window.dispatchEvent(new Event("online")); });
    await settle(view.host);

    expect(saved(view.host)).toEqual(["A knock at the door."]);
  });

  test("the Enter that ends a Japanese word writes nothing down", async () => {
    const view = await open(createFakeHost(), { language: "ja" });
    const field = view.getByRole("textbox");
    await view.user.type(field, "灯台");
    fireEvent.compositionStart(field);
    fireEvent.keyDown(field, { key: "Enter" });
    fireEvent.compositionEnd(field);
    await settle(view.host);
    expect(saved(view.host)).toEqual([]);

    fireEvent.keyDown(field, { key: "Enter" });
    await settle(view.host);
    expect(saved(view.host)).toEqual(["灯台"]);
  });

  test("pasted lines become one moment each, in their order", async () => {
    const view = await open();

    await view.user.click(view.getByRole("textbox"));
    await view.user.paste("A knock.\n\nNobody is there.\nThe lamp goes out.");
    await view.user.keyboard("{Enter}");
    await settle(view.host);

    expect(saved(view.host)).toEqual(["A knock.", "Nobody is there.", "The lamp goes out."]);
  });

  test("a sentence over the limit stays in the field and says why", async () => {
    const view = await open();
    const long = "x".repeat(TEXT_LIMIT + 1);

    fireEvent.change(view.getByRole("textbox"), { target: { value: long } });
    await view.user.type(view.getByRole("textbox"), "{Enter}");
    await settle(view.host);

    expect(view.getByText(/This sentence is too long to be saved/)).toBeTruthy();
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe(long);
    expect(view.host.actionRuns(CREATE_POINTS.id)).toEqual([]);
  });

  test("what is in the field is there again after another tab of the story", async () => {
    const view = await open();
    await view.user.type(view.getByRole("textbox"), "Half a sent");

    await view.user.click(view.getByRole("tab", { name: "Threads" }));
    await view.user.click(view.getByRole("tab", { name: "What happens" }));

    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("Half a sent");
  });

  test("three sentences written before and after leaving the story are each sent once", async () => {
    if (storyView === undefined) throw new Error("the module declares no view of the story");
    const Story = await storyView.load();
    let goAway: (left: boolean) => void = () => undefined;
    /**
     * Shows the story until the person leaves it, as the shell does: the document stays open.
     *
     * @returns the story or nothing
     */
    const Pane = (): ReactElement | null => {
      const [left, setLeft] = useState(false);
      goAway = setLeft;
      return left ? null : <Story />;
    };
    const view = await open(createFakeHost(), {}, { ...storyView, load: () => Promise.resolve(Pane) });
    const answers: (() => void)[] = [];
    const sent: string[] = [];
    view.host.setAction(CREATE_POINTS.id, (input) => new Promise((resolve) => {
      const { points } = input as { readonly points: readonly PointToCreate[] };
      sent.push(...points.map((point) => point.title));
      answers.push(() => {
        createPoints(view.host, points);
        resolve({});
      });
    }));
    await view.user.type(view.getByRole("textbox"), "One{Enter}Two{Enter}");
    act(() => goAway(true));
    await settle(view.host);
    expect(view.document.handle.saveState.status, "the browser asks before it closes").not.toBe("saved");

    act(() => goAway(false));
    await settle(view.host);
    expect(view.getAllByText("Being saved")).toHaveLength(2);
    await view.user.type(view.getByRole("textbox"), "Three{Enter}");
    while (answers.length > 0) {
      act(() => answers.shift()?.());
      await settle(view.host);
    }

    expect(saved(view.host)).toEqual(["One", "Two", "Three"]);
    expect(sent).toEqual(["One", "Two", "Three"]);
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("what is not saved and half a sentence are there again after the page was loaded again", async () => {
    const view = await open();
    view.trouble.refused = "The server is being restarted.";
    await view.user.type(view.getByRole("textbox"), "One{Enter}Half a sent");
    await settle(view.host);
    view.unmount();

    const host = createFakeHost({ storage: view.host.storage ?? "none" });
    continueTab(host, view.host);
    const again = await open(host);
    expect(again.getByText(/Not saved yet\. The server is being restarted\./)).toBeTruthy();
    expect((again.getByRole("textbox") as HTMLTextAreaElement).value).toBe("Half a sent");
    await again.user.click(again.getByRole("button", { name: "Try again" }));
    await settle(again.host);

    expect(saved(again.host)).toEqual(["One"]);
  });

  test("a connection that is gone loses nothing, and what may be stored already cannot be written twice", async () => {
    const view = await open();
    view.host.setAction(CREATE_POINTS.id, () => {
      throw requestError("No connection.", 0);
    });
    await view.user.type(view.getByRole("textbox"), "One{Enter}");
    await settle(view.host);
    expect(view.getByText(/Not saved yet\./)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Put it back into the field" }));
    expect(view.getByRole("alert").textContent).toContain("could be in the story twice");
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value, "nothing goes back unwarned").toBe("");
    await view.user.click(view.getByRole("button", { name: "Leave it here" }));
    expect(view.getByText(/Not saved yet\./)).toBeTruthy();

    playPointActions(view.host);
    await settle(view.host, SEND_AGAIN_MS);
    expect(saved(view.host), "sent again by itself").toEqual(["One"]);
  });

  test("a moment that always breaks the server goes back into the field after a warning, and is not sent again", async () => {
    const view = await open();
    view.host.setAction(CREATE_POINTS.id, () => {
      throw requestError("Something broke.", 500);
    });
    await view.user.type(view.getByRole("textbox"), "One{Enter}");
    await settle(view.host);
    await view.user.click(view.getByRole("button", { name: "Put it back into the field" }));
    await view.user.click(view.getByRole("button", { name: "Put it back anyway" }));
    expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("One");
    expect(document.activeElement).toBe(view.getByRole("textbox"));

    playPointActions(view.host);
    await settle(view.host, SEND_AGAIN_MS);
    expect(saved(view.host)).toEqual([]);
  });

  test("a hundred and fifty pasted lines are two requests", async () => {
    const view = await open();
    const lines = Array.from({ length: 150 }, (_, at) => `Line ${String(at)}`);
    await view.user.click(view.getByRole("textbox"));
    await view.user.paste(lines.join("\n"));
    await view.user.keyboard("{Enter}");
    await settle(view.host);

    expect(view.host.actionRuns(CREATE_POINTS.id)).toHaveLength(2);
    expect(saved(view.host)).toEqual(lines);
  });

  test("a moment can be written after another one, and the next follows it", async () => {
    const view = await open(hostOfThree());

    await view.user.click(view.getByRole("button", { name: "What you can do with “One”" }));
    await view.user.click(view.getByRole("menuitem", { name: "Write a moment after this one" }));
    await view.user.type(view.getByRole("textbox", { name: "What happens after “One”?" }), "A knock.{Enter}Nobody.{Enter}");
    await settle(view.host);

    expect(saved(view.host)).toEqual(["One", "A knock.", "Nobody.", "Two", "Three"]);
    await view.user.click(view.getByRole("button", { name: "Write at the end again" }));
    await view.user.type(view.getByRole("textbox"), "Four{Enter}");
    await settle(view.host);
    expect(saved(view.host).at(-1)).toBe("Four");
  });
});

describe("moving moments", () => {
  afterEach(leave);

  test("the arrow keys, Home and End on the grip move a moment, say where it is and keep the keyboard on it", async () => {
    const view = await open(hostOfThree());
    const grip = (): HTMLElement => view.getByRole("button", { name: "Move “One”" });

    act(() => grip().focus());
    await view.user.keyboard("{ArrowDown}");
    expect(view.shown()).toEqual(["Two", "One", "Three"]);
    expect(view.getByText("“One” is now number 2 of 3.")).toBeTruthy();
    expect(document.activeElement).toBe(grip());
    await view.user.keyboard("{End}");
    await settle(view.host);
    expect(saved(view.host)).toEqual(["Two", "Three", "One"]);
    await view.user.keyboard("{Home}{ArrowUp}");
    await settle(view.host);

    expect(saved(view.host)).toEqual(["One", "Two", "Three"]);
    expect(view.shown()).toEqual(["One", "Two", "Three"]);
  });

  test("the menu moves a moment", async () => {
    const view = await open(hostOfThree());

    await view.user.click(view.getByRole("button", { name: "What you can do with “Three”" }));
    expect(view.getByRole("menuitem", { name: "Move down" }).getAttribute("aria-disabled")).toBe("true");
    await view.user.click(view.getByRole("menuitem", { name: "Move to the start" }));
    await settle(view.host);

    expect(saved(view.host)).toEqual(["Three", "One", "Two"]);
  });

  test("a moment can be dragged, Escape leaves it where it was", async () => {
    const view = await open(hostOfThree());
    for (const [at, row] of view.rows().entries()) row.getBoundingClientRect = () => ({ top: at * 40, bottom: at * 40 + 40, height: 40, left: 0, right: 300, width: 300, x: 0, y: at * 40 }) as DOMRect;
    const pointer = (kind: "pointerDown" | "pointerMove" | "pointerUp", target: Element | Window, clientY: number): void => {
      const event = createEvent[kind](target as Element, { pointerId: 1, button: 0, clientX: 10, clientY });
      for (const [name, value] of Object.entries({ pointerId: 1, button: 0, clientX: 10, clientY, isPrimary: true })) Object.defineProperty(event, name, { value });
      fireEvent(target as Element, event);
    };
    const grip = view.getByRole("button", { name: "Move “One”" });

    pointer("pointerDown", grip, 20);
    pointer("pointerMove", window, 115);
    fireEvent.keyDown(window, { key: "Escape" });
    pointer("pointerUp", window, 115);
    await settle(view.host);
    expect(saved(view.host)).toEqual(["One", "Two", "Three"]);

    pointer("pointerDown", grip, 20);
    pointer("pointerMove", window, 70);
    pointer("pointerUp", window, 70);
    await settle(view.host);
    expect(saved(view.host)).toEqual(["Two", "One", "Three"]);
  });

  test("a move that is refused goes back and is said", async () => {
    const view = await open(hostOfThree());
    view.trouble.refused = "You may not change this folder.";

    act(() => view.getByRole("button", { name: "Move “One”" }).focus());
    await view.user.keyboard("{End}");
    await settle(view.host);

    expect(view.shown()).toEqual(["One", "Two", "Three"]);
    expect(view.host.toasts.at(-1)?.message).toBe("The moment could not be moved and is back where it was. You may not change this folder.");
    expect(view.host.actionRuns(ORDER_POINTS.id)).toHaveLength(1);
  });
});

describe("deleting a moment", () => {
  afterEach(leave);

  /**
   * Chooses "Delete" in the menu of a moment.
   *
   * @param view - the open story
   * @param title - what the moment says
   */
  async function remove(view: Awaited<ReturnType<typeof open>>, title: string): Promise<void> {
    await view.user.click(view.getByRole("button", { name: `What you can do with “${title}”` }));
    await view.user.click(view.getByRole("menuitem", { name: "Delete" }));
    await settle(view.host);
  }

  test("says what hangs on it, and deletes it only after the time to bring it back", async () => {
    const view = await open(hostOfThree({ threads: [{ id: "th1" }, { id: "th2" }], people: [{ id: "a", character: { character: { document: "npc" } } }], notes: [{ id: "n", text: "Rain" }] }));

    await remove(view, "Two");
    const told = view.row("Two").textContent;
    expect(told).toContain("“Two” is deleted.");
    expect(told).toContain("It was part of the threads “The stranger” and A thread without a name. The threads stay.");
    expect(told).toContain("One character appeared in it. The character stays.");
    expect(told).toContain("One note goes with it.");
    await settle(view.host, UNDO_MS - 1);
    expect(saved(view.host)).toEqual(["One", "Two", "Three"]);
    await settle(view.host, 1);

    expect(saved(view.host)).toEqual(["One", "Three"]);
    expect(view.shown()).toEqual(["One", "Three"]);
  });

  test("can be undone, with everything as it was", async () => {
    const view = await open(hostOfThree());

    await remove(view, "Two");
    await view.user.click(view.getByRole("button", { name: "Undo" }));
    await settle(view.host, UNDO_MS * 2);

    expect(view.shown()).toEqual(["One", "Two", "Three"]);
    expect(saved(view.host)).toEqual(["One", "Two", "Three"]);
    expect(view.host.actionRuns(TRASH_POINT.id)).toEqual([]);
    expect(document.activeElement?.textContent).toContain("Two");
  });

  test("undone after a colleague changed it shows the colleague's words and deletes nothing", async () => {
    const view = await open(hostOfThree());

    await remove(view, "Two");
    act(() => view.host.server.edit("p2", (content) => ({ ...(content as PointJson), title: "Two lamps" })));
    await settle(view.host);
    await view.user.click(view.getByRole("button", { name: "Undo" }));
    await settle(view.host, UNDO_MS * 2);

    expect(view.row("Two").textContent).toContain("Two lamps");
    expect(saved(view.host)).toEqual(["One", "Two lamps", "Three"]);
    expect(view.host.actionRuns(TRASH_POINT.id)).toEqual([]);
  });

  test("what a colleague changed meanwhile is not deleted, and is said", async () => {
    const view = await open(hostOfThree());

    await remove(view, "Two");
    act(() => view.host.server.edit("p2", (content) => ({ ...(content as PointJson), title: "Two lamps" })));
    await settle(view.host, UNDO_MS);

    expect(saved(view.host)).toEqual(["One", "Two lamps", "Three"]);
    expect(view.row("Two").textContent).toContain("Two lamps");
    expect(view.host.toasts.at(-1)?.message).toContain("“Two” was not deleted and is back in the list.");
  });

  test("what is used elsewhere is not deleted and is named", async () => {
    const host = hostOfThree();
    host.setReferences("core.story/point", { p2: { inUse: true, documents: [{ id: "arc", module: "core.story", type: "arc", name: "Mira's way", location: "" }], inTrash: false } });
    const view = await open(host);

    await remove(view, "Two");
    expect(view.row("Two").textContent).toContain("“Two” is still used by Mira's way, so it was not deleted.");
    await view.user.click(view.getByRole("button", { name: "Mira's way" }));
    expect(host.openedDocuments.at(-1)?.documentId).toBe("arc");
    await settle(host, UNDO_MS * 2);
    expect(saved(host)).toContain("Two");
    await view.user.click(view.getByRole("button", { name: "Keep it" }));
    expect(view.getByRole("button", { name: "Move “Two”" })).toBeTruthy();
  });

  test("what something hidden uses is never announced as deleted", async () => {
    const host = hostOfThree();
    host.setReferences("core.story/point", { p2: { inUse: true, documents: [], inTrash: false } });
    const view = await open(host);

    await remove(view, "Two");

    expect(view.row("Two").textContent).toContain("“Two” is still used by something you may not see, so it was not deleted.");
    await settle(host, UNDO_MS * 2);
    expect(saved(host)).toContain("Two");
    expect(host.actionRuns(TRASH_POINT.id)).toEqual([]);
  });

  test("what could not be checked is not deleted", async () => {
    const host = hostOfThree();
    host.setReferences("core.story/point", "failing");
    const view = await open(host);

    await remove(view, "Two");
    await settle(host, UNDO_MS * 2);

    expect(view.row("Two").textContent).toContain("It could not be checked what uses “Two”");
    expect(saved(host)).toContain("Two");
  });

  test("leaving the story deletes it at once, and a refusal brings it back and is said", async () => {
    const view = await open(hostOfThree());
    await remove(view, "Two");
    view.trouble.refused = "Somebody else changed it.";
    await settle(view.host, UNDO_MS);
    expect(view.shown()).toEqual(["One", "Two", "Three"]);
    expect(view.host.toasts.at(-1)?.message).toContain("“Two” was not deleted and is back in the list.");

    view.trouble.refused = null;
    await remove(view, "Two");
    view.unmount();
    await settle(view.host);
    expect(saved(view.host)).toEqual(["One", "Three"]);
  });
});

describe("the list in other states", () => {
  afterEach(leave);

  test("somebody who may only read sees the moments and nothing to change them with", async () => {
    const view = await open(hostOfThree(), { role: "VIEWER" });

    expect(view.shown()).toEqual(["One", "Two", "Three"]);
    expect(view.getByText("You can only read this story right now.")).toBeTruthy();
    expect(view.queryByRole("textbox")).toBeNull();
    expect(view.queryByRole("button", { name: /^Move|^What you can do/ })).toBeNull();
    await view.user.click(view.getByRole("button", { name: /One/ }));
    expect(view.host.openedDocuments.at(-1)?.documentId).toBe("p1");
  });

  test("somebody who may only read an empty story is told that nothing is there", async () => {
    const view = await open(createFakeHost(), { role: "VIEWER" });

    expect(view.getByText("Nobody has written down a moment yet.")).toBeTruthy();
    expect(view.queryByRole("textbox")).toBeNull();
  });

  test("a colleague's first moment does not take away what the person is reading", async () => {
    const host = createFakeHost();
    const view = await open(host, { intent: undefined });
    expect(view.getByRole("tab", { name: "The idea" }).getAttribute("aria-selected")).toBe("true");

    act(() => addPoint(host, "p9", { title: "One", rank: "B" }));
    await settle(host);

    expect(view.getByRole("tab", { name: "The idea" }).getAttribute("aria-selected")).toBe("true");
  });

  test("a story with moments opens on them", async () => {
    const view = await open(hostOfThree(), { intent: undefined });

    expect(view.getByRole("tab", { name: "What happens" }).getAttribute("aria-selected")).toBe("true");
    expect(view.shown()).toEqual(["One", "Two", "Three"]);
  });

  test("reads the list again after everything that changes it, also after a lost answer, and while somebody looks", async () => {
    const view = await open();
    const reads = (): number => view.host.projectWorkRefreshes.length;
    const before = reads();

    await view.user.type(view.getByRole("textbox"), "One{Enter}");
    await settle(view.host);
    const written = reads();
    expect(written, "after a new moment").toBeGreaterThan(before);

    view.trouble.answerLost = true;
    await view.user.type(view.getByRole("textbox", { name: "What happens next?" }), "Two{Enter}");
    await settle(view.host);
    const lost = reads();
    expect(lost, "after a lost answer").toBeGreaterThan(written);

    view.getByRole("button", { name: "Move “Two”" }).focus();
    await view.user.keyboard("{ArrowUp}");
    await settle(view.host);
    const moved = reads();
    expect(moved, "after a move").toBeGreaterThan(lost);

    await settle(view.host, LOOK_MS);
    await settle(view.host, LOOK_MS);
    expect(reads(), "twice while somebody looks").toBe(moved + 2);

    const { host } = view;
    view.unmount();
    await settle(host, LOOK_MS);
    expect(reads(), "not after leaving").toBe(moved + 2);
  });
});
