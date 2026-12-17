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
 * The field a line is typed in, over the fake host: what is typed reaches the table or stays in view, a deleted line
 * asks before anything goes, and undo has one order.
 *
 * @packageDocumentation
 */

import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { ContentRevision } from "@parison/module-sdk";
import { answerWrites, openScene, reloadScene, row, slotOf, storedText, TABLE_ID } from "./scene.test-support.tsx";
import type { Scene } from "./scene.test-support.tsx";
import type { TranslationTable } from "../table.ts";

/** Someone else in the project. */
const BEN = { id: "ben", username: "ben", displayName: "Ben" };

type View = Awaited<ReturnType<typeof openScene>>;

/**
 * Finds the field of a line.
 *
 * @param view - the view
 * @param line - the line's id
 * @returns the field
 */
function field(view: View, line: string): HTMLTextAreaElement {
  return view.getByRole("textbox", { name: `Line ${line}` }) as HTMLTextAreaElement;
}

/**
 * Lets Ben delete lines, and Ada's page hear of it.
 *
 * @param view - Ada's view
 * @param lines - the lines' ids
 */
async function benDeletes(view: View, ...lines: readonly string[]): Promise<void> {
  view.host.server.edit(view.documentId, (content) => ({ ...(content as Scene), lines: (content as Scene).lines.filter(({ id }) => !lines.includes(id)) }), BEN);
  await view.document.refresh();
  await view.host.clock.advance(0);
}

/**
 * Makes the fake history leave out what was added and deleted within minutes, as the server does.
 *
 * @param view - the view
 */
function shortMemory(view: View): void {
  const server = view.host.server as unknown as { readHistory: (...query: readonly unknown[]) => Promise<readonly ContentRevision[]> };
  const read = server.readHistory.bind(server);
  vi.spyOn(server, "readHistory").mockImplementation(async (...query) =>
    (await read(...query)).filter(({ before, after }) => before.state !== "absent" || after.state !== "absent"),
  );
}

/**
 * Lists the ids of the stored lines.
 *
 * @param view - the view
 * @returns the ids
 */
function storedLines(view: View): readonly string[] {
  return (view.host.server.get(view.documentId)?.content as Scene).lines.map(({ id }) => id);
}

afterEach(cleanup);

describe("typing a line", () => {
  test("shows the row's text and which languages miss it only while one is in the field", async () => {
    const view = await openScene();
    expect(field(view, "a").value).toBe("Hello");
    expect(view.queryByText(/Missing/)).toBeNull();
    await view.user.click(field(view, "a"));
    expect(view.getByText("Missing: German")).toBeTruthy();
  });

  test("stores the text after a pause and says so", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good morning");
    expect(view.getByText("Saving")).toBeTruthy();
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "b")).toBe("Good morning");
    expect(view.getByText("Saved")).toBeTruthy();
  });

  test("keeps the text and quotes the server when it refuses", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("The table of these texts lies in the trash. Restore it."), { status: 409 });
    });
    await view.user.type(field(view, "b"), "Wait");
    await view.host.clock.advance(60_000);
    expect(view.getByText(/lies in the trash. Restore it. Your text stays here./)).toBeTruthy();
    expect(field(view, "b").value).toBe("Wait");
    expect(field(view, "b").getAttribute("aria-invalid")).toBe("true");
    expect(view.getByRole("button", { name: "Try again" })).toBeTruthy();
  });

  test("shows both texts when two people typed in one line", async () => {
    const view = await openScene();
    await view.user.type(field(view, "a"), " you");
    view.host.server.edit(TABLE_ID, (content) => {
      const table = content as TranslationTable;
      return { ...table, entries: [row(view.documentId, "a", "Hello Ben")] };
    }, BEN);
    await view.host.clock.advance(5_000);
    expect(field(view, "a").value).toBe("Hello you");
    expect(view.getByText("Hello Ben")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "a")).toBe("Hello you");
  });

  test("looks for a colleague's text when one enters a line, when the server refuses, and now and then", async () => {
    const view = await openScene();
    const looks = (): number => view.host.projectWorkRefreshes.length;
    await view.host.clock.advance(5_000);
    const start = looks();
    await view.user.click(field(view, "a"));
    expect(looks()).toBe(start + 1);
    await view.user.type(field(view, "a"), "!!!");
    expect(looks()).toBe(start + 1);
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("Someone changed this text."), { status: 409 });
    });
    await view.host.clock.advance(1_000);
    expect(looks()).toBeGreaterThan(start + 1);
    const later = looks();
    await view.host.clock.advance(11_000);
    expect(looks()).toBeGreaterThan(later);
  });

  test("keeps the words over a reload without a connection", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("offline"), { status: 0 });
    });
    await view.user.type(field(view, "b"), "Kept");
    await view.host.clock.advance(1_000);
    expect(view.getByText("No connection")).toBeTruthy();
    const again = await reloadScene(view);
    expect(field(again, "b").value).toBe("Kept");
    await again.host.clock.advance(2_000);
    expect(storedText(again.host, "b")).toBe("Kept");
  });

  test("tries a text that never got through again when one comes back to the page", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("offline"), { status: 0 });
    });
    await view.user.type(field(view, "b"), "Kept");
    await view.host.clock.advance(86_400_000);
    answerWrites(view.host);
    await view.host.clock.advance(86_400_000);
    expect(storedText(view.host, "b")).toBeNull();
    act(() => {
      globalThis.dispatchEvent(new Event("focus"));
    });
    await view.host.clock.advance(1_000);
    expect(storedText(view.host, "b")).toBe("Kept");
  });

  test("keeps what is typed while the texts load, and hands it over once they are there", async () => {
    const view = await openScene({ loaded: false, prepare: (host) => host.server.failNext("read", { problem: "network" }) });
    await view.findByText("The texts could not be loaded.");
    await view.user.type(field(view, "b"), "Early");
    expect(field(view, "b").value).toBe("Early");
    await view.user.click(view.getByRole("button", { name: "Try again" }));
    await view.host.clock.advance(5_000);
    expect(field(view, "b").value).toBe("Early");
    expect(storedText(view.host, "b")).toBe("Early");
  });

  test("asks when the text typed while the texts load meets another one", async () => {
    const view = await openScene({ loaded: false, prepare: (host) => host.server.failNext("read", { problem: "network" }) });
    await view.findByText("The texts could not be loaded.");
    const shown = field(view, "a").value;
    await view.user.type(field(view, "a"), " you");
    view.host.server.edit(TABLE_ID, (content) => ({ ...(content as TranslationTable), entries: [row(view.documentId, "a", "Hello Ben")] }), BEN);
    // The changed table is read again by itself, or with the person's try.
    const again = view.queryByRole("button", { name: "Try again" });
    if (again !== null) await view.user.click(again);
    await view.host.clock.advance(5_000);
    expect(field(view, "a").value).toBe(`${shown} you`);
    expect(view.getByText("Hello Ben")).toBeTruthy();
    expect(storedText(view.host, "a")).toBe("Hello Ben");
    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "a")).toBe(`${shown} you`);
  });

  test("takes no typing from a reader", async () => {
    const view = await openScene({ role: "VIEWER" });
    expect(field(view, "a").readOnly).toBe(true);
  });
});

describe("undo", () => {
  test("takes the other text when undo leaves nothing of one's own to ask about", async () => {
    const view = await openScene();
    await view.user.type(field(view, "a"), " you");
    view.host.server.edit(TABLE_ID, (content) => {
      const table = content as TranslationTable;
      return { ...table, entries: [row(view.documentId, "a", "Hello Ben")] };
    }, BEN);
    await view.host.clock.advance(5_000);
    expect(view.getByRole("button", { name: "Keep mine" })).toBeTruthy();
    await view.user.keyboard("{Control>}z{/Control}");
    expect(view.queryByRole("button", { name: "Keep mine" })).toBeNull();
    expect(field(view, "a").value).toBe("Hello Ben");
    // Redo brings the person's words back, as the question they were: nothing is written over the other text unasked.
    await view.user.keyboard("{Control>}{Shift>}z{/Shift}{/Control}");
    expect(field(view, "a").value).toBe("Hello you");
    expect(view.getByText("Hello Ben")).toBeTruthy();
    expect(view.getByRole("button", { name: "Keep mine" })).toBeTruthy();
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "a")).toBe("Hello Ben");
    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "a")).toBe("Hello you");
  });

  test("leaves the words a closed page kept for the line when undo takes the other text", async () => {
    const view = await openScene();
    await view.user.type(field(view, "a"), " you");
    view.host.server.edit(TABLE_ID, (content) => {
      const table = content as TranslationTable;
      return { ...table, entries: [row(view.documentId, "a", "Hello Ben")] };
    }, BEN);
    await view.host.clock.advance(5_000);
    expect(view.getByRole("button", { name: "Keep mine" })).toBeTruthy();
    // A tab that was closed without a connection left its own words for the same line.
    const storage = view.host.storage;
    const own = Array.from({ length: storage?.length ?? 0 }, (_, index) => storage?.key(index) ?? "").find(
      (key) => key.includes("parison.translation.typed/") && key.endsWith(`/${slotOf("a")}`),
    );
    expect(own).toBeDefined();
    const parts = (own ?? "").split("/");
    parts[parts.length - 2] = "closed-tab";
    const dead = parts.join("/");
    storage?.setItem(dead, JSON.stringify({ v: 1, text: "Hello from the train", base: "Hello", sent: [], other: null, line: null, refusal: null, failures: 0, copy: null }));
    await view.user.keyboard("{Control>}z{/Control}");
    expect(field(view, "a").value).toBe("Hello Ben");
    expect(storage?.getItem(dead)).not.toBeNull();
    await view.host.clock.advance(35_000);
    expect(field(view, "a").value).toBe("Hello from the train");
    expect(view.getByRole("button", { name: "Keep mine" })).toBeTruthy();
  });

  test("takes typing and changes of the scene back in one order", async () => {
    const view = await openScene();
    await view.user.type(field(view, "a"), "!");
    await view.user.click(view.getByRole("button", { name: "Change the title" }));
    await view.user.click(field(view, "a"));
    await view.user.keyboard("{Control>}z{/Control}");
    expect(view.getByLabelText("title").textContent).toBe("Dawn");
    expect(field(view, "a").value).toBe("Hello!");
    await view.user.keyboard("{Control>}z{/Control}");
    expect(field(view, "a").value).toBe("Hello");
    await view.user.keyboard("{Control>}{Shift>}z{/Shift}{/Control}");
    expect(field(view, "a").value).toBe("Hello!");
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "a")).toBe("Hello!");
  });
});

describe("a line someone deletes while one types", () => {
  test("asks, goes on taking words, and brings the line back with them", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await benDeletes(view, "b");
    await waitFor(() => expect(view.getByText("Ben deleted this line while you were writing.")).toBeTruthy());
    expect(view.getByText("Ben deleted this line while you were writing.").closest("[aria-live=polite]"), "the question is announced").not.toBeNull();
    expect(document.activeElement).toBe(field(view, "b"));
    await view.user.keyboard(" day");
    await view.user.click(view.getByRole("button", { name: "Bring it back" }));
    await view.host.clock.advance(5_000);
    expect(view.queryByRole("button", { name: "Bring it back" })).toBeNull();
    expect(storedLines(view)).toEqual(["a", "b", "c"]);
    expect(storedText(view.host, "b")).toBe("Good day");
    expect(document.activeElement).toBe(field(view, "b"));
  });

  test("asks also before the first word, when the cursor is in the line", async () => {
    const view = await openScene();
    await view.user.click(field(view, "a"));
    await benDeletes(view, "a");
    expect(view.getByRole("button", { name: "Bring it back" })).toBeTruthy();
    expect(field(view, "a").value).toBe("Hello");
  });

  test("lets go of the text only when asked to", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await benDeletes(view, "b");
    await view.user.click(view.getByRole("button", { name: "Let it go" }));
    await view.host.clock.advance(5_000);
    expect(view.queryByRole("textbox", { name: "Line b" })).toBeNull();
    expect(storedLines(view)).toEqual(["a", "c"]);
  });

  test("says nothing about a line one was not in", async () => {
    const view = await openScene();
    await benDeletes(view, "c");
    expect(view.queryByRole("button", { name: "Bring it back" })).toBeNull();
  });

  test("says nothing when one deletes the line oneself", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await view.user.click(view.getByRole("button", { name: "Delete b" }));
    await view.host.clock.advance(10_000);
    expect(view.queryByRole("button", { name: "Bring it back" })).toBeNull();
    expect(view.queryByRole("textbox", { name: "Line b" })).toBeNull();
    expect(storedText(view.host, "b")).toBe("Good");
  });

  test("still asks between both texts when one deletes the line oneself while they wait for a choice", async () => {
    const view = await openScene();
    await view.user.type(field(view, "a"), " you");
    view.host.server.edit(TABLE_ID, (content) => {
      const table = content as TranslationTable;
      return { ...table, entries: [row(view.documentId, "a", "Hello Ben")] };
    }, BEN);
    await view.host.clock.advance(5_000);
    expect(view.getByText("Hello Ben")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Delete a" }));
    await view.host.clock.advance(10_000);
    expect(view.getByText("You deleted this line while another text waited for your choice.")).toBeTruthy();
    expect((view.getByRole("textbox", { name: "Line a" }) as HTMLTextAreaElement).value).toBe("Hello you");
    expect(view.getByText("Hello Ben")).toBeTruthy();
    expect(view.getByRole("button", { name: "Copy text" })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Let it go" }));
    expect(view.queryByRole("textbox", { name: "Line a" })).toBeNull();
    expect(storedText(view.host, "a")).toBe("Hello Ben");
  });

  test("keeps a refused text of a line one deletes oneself, so that undo brings the line back with it", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("The table of these texts lies in the trash. Restore it."), { status: 409 });
    });
    await view.user.type(field(view, "b"), "Wait");
    await view.host.clock.advance(60_000);
    expect(view.getByRole("button", { name: "Try again" })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Delete b" }));
    await view.host.clock.advance(10_000);
    expect(view.queryByRole("button", { name: "Bring it back" })).toBeNull();
    await view.user.click(field(view, "a"));
    await view.user.keyboard("{Control>}z{/Control}");
    await view.host.clock.advance(1_000);
    expect(field(view, "b").value).toBe("Wait");
  });

  test("asks without a name when the history knows nobody, also while one has unsaved changes", async () => {
    const view = await openScene();
    shortMemory(view);
    const lines = (ids: readonly string[]): void => {
      view.host.server.edit(view.documentId, (content) => ({ ...(content as Scene), lines: ids.map((id) => ({ id })) }), BEN);
    };
    lines(["a", "b", "c", "d"]);
    await act(() => view.document.refresh());
    await view.host.clock.advance(1_000);
    await view.user.type(field(view, "d"), "Mine");
    await view.user.click(view.getByRole("button", { name: "Change the title" }));
    await view.user.click(field(view, "d"));
    // Ben added the line a moment ago: for the history it never existed.
    lines(["a", "b", "c"]);
    await act(() => view.document.refresh());
    await view.host.clock.advance(10_000);
    await view.host.clock.advance(5_000);
    expect(view.getByText("This line was deleted while you were writing.")).toBeTruthy();
    expect(field(view, "d").value).toBe("Mine");
  });

  test("says nothing when one deletes a line one just added", async () => {
    const view = await openScene();
    shortMemory(view);
    await view.user.click(view.getByRole("button", { name: "Add a line" }));
    await view.host.clock.advance(5_000);
    await view.user.type(field(view, "new"), "Mine");
    await view.user.click(view.getByRole("button", { name: "Delete new" }));
    await view.host.clock.advance(10_000);
    await view.host.clock.advance(5_000);
    expect(view.queryByRole("button", { name: "Bring it back" })).toBeNull();
  });

  test("asks after a reload too", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("offline"), { status: 0 });
    });
    await view.user.type(field(view, "b"), "Kept");
    await view.host.clock.advance(1_000);
    const again = await reloadScene(view, (scene) => ({ ...scene, lines: [{ id: "a" }, { id: "c" }] }));
    expect(again.getByRole("button", { name: "Bring it back" })).toBeTruthy();
    expect(field(again, "b").value).toBe("Kept");
    await again.user.click(again.getByRole("button", { name: "Bring it back" }));
    await again.host.clock.advance(5_000);
    expect(storedLines(again)).toEqual(["a", "b", "c"]);
  });

  test("asks again after a reload when the server already has the words", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await benDeletes(view, "b");
    await view.host.clock.advance(5_000);
    expect(storedText(view.host, "b")).toBe("Good");
    const again = await reloadScene(view);
    expect(field(again, "b").value).toBe("Good");
    await again.user.click(again.getByRole("button", { name: "Bring it back" }));
    await again.host.clock.advance(5_000);
    expect(storedLines(again)).toEqual(["a", "b", "c"]);
    const last = await reloadScene(again);
    expect(last.queryByRole("button", { name: "Bring it back" })).toBeNull();
  });

  test("asks no more after a reload when the question was answered or the line is back", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await view.user.type(field(view, "c"), "bye");
    await benDeletes(view, "b", "c");
    const [first] = view.getAllByRole("button", { name: "Let it go" });
    if (first !== undefined) await view.user.click(first);
    const again = await reloadScene(view, (scene) => ({ ...scene, lines: [{ id: "a" }, { id: "c" }] }));
    expect(again.queryByRole("button", { name: "Let it go" })).toBeNull();
    expect(field(again, "c").value).toBe("bye");
  });

  test("brings the line back once, however often one clicks", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await benDeletes(view, "b");
    const bring = view.getByRole("button", { name: "Bring it back" });
    await act(async () => {
      bring.click();
      bring.click();
    });
    await view.host.clock.advance(5_000);
    expect(storedLines(view)).toEqual(["a", "b", "c"]);
    expect(storedText(view.host, "b")).toBe("Good");
  });

  test("asks about every line of a deleted block, and each answer is its own", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await view.user.type(field(view, "c"), "bye");
    await benDeletes(view, "b", "c");
    const [first] = view.getAllByRole("button", { name: "Bring it back" });
    expect(view.getAllByRole("button", { name: "Bring it back" })).toHaveLength(2);
    if (first !== undefined) await view.user.click(first);
    await view.user.click(view.getByRole("button", { name: "Let it go" }));
    await view.host.clock.advance(5_000);
    expect(storedLines(view)).toEqual(["a", "b"]);
    expect(storedText(view.host, "b")).toBe("Good");
  });

  test.each([
    ["de", "Ben hat diese Zeile gelöscht, während du geschrieben hast."],
    ["ja", "入力中にBenさんがこの行を削除しました。"],
  ])("asks in the person's language, %s", async (language, sentence) => {
    const view = await openScene({ language });
    await view.user.type(field(view, "b"), "Good");
    await benDeletes(view, "b");
    await waitFor(() => expect(view.getByText(sentence)).toBeTruthy());
  });

  test("goes away when someone else brings the line back", async () => {
    const view = await openScene();
    await view.user.type(field(view, "b"), "Good");
    await benDeletes(view, "b");
    expect(view.getByRole("button", { name: "Bring it back" })).toBeTruthy();
    await act(async () => {
      view.host.server.edit(view.documentId, (content) => ({ ...(content as Scene), lines: [{ id: "a" }, { id: "b" }, { id: "c" }] }), BEN);
    });
    await view.document.refresh();
    await view.host.clock.advance(5_000);
    expect(view.queryByRole("button", { name: "Bring it back" })).toBeNull();
    expect(field(view, "b").value).toBe("Good");
    expect(slotOf("b")).toBe("line.b.text");
  });
});
