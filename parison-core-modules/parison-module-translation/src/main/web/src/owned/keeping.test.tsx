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
 * Tests what the field says about text it cannot store or read, that it takes no unfinished characters, and what a
 * module's write function has to answer.
 *
 * @packageDocumentation
 */

import { act, cleanup, createEvent, fireEvent } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { OwnedTextsSource, OwnedTextsStored, OwnedTextsWrite } from "../api.ts";
import { openScene, row, storedText, TABLE_ID } from "./scene.test-support.tsx";
import type { TranslationTable } from "../table.ts";

/** Someone else in the project. */
const BEN = { id: "ben", username: "ben", displayName: "Ben" };

/** What the keys of typed texts contain, after the name of the person. */
const TYPED = "/waiting/core.translation/parison.translation.typed/";

/** The rendered scene. */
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
 * Changes the unfinished characters of a field, as an input method does.
 *
 * @param area - the field
 * @param text - the whole text of the field
 */
function compose(area: HTMLTextAreaElement, text: string): void {
  fireEvent.change(area, { target: { value: text } });
}

/**
 * Lets Ben write the text of line `a`.
 *
 * @param view - Ada's view
 * @param text - the text
 */
function benWrites(view: View, text: string): void {
  view.host.server.edit(TABLE_ID, (content) => ({ ...(content as TranslationTable), entries: [row(view.documentId, "a", text)] }), BEN);
}

/**
 * Lists the texts the browser keeps.
 *
 * @param view - the page
 * @returns the items by key
 */
function keptTexts({ host: { storage } }: View): readonly (readonly [string, string])[] {
  const keys = Array.from({ length: storage?.length ?? 0 }, (_, index) => storage?.key(index) ?? "");
  return keys.filter((key) => key.includes(TYPED)).map((key) => [key, storage?.getItem(key) ?? ""]);
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("a composed text", () => {
  test("is stored once it is finished, and nothing replaces it under the cursor", async () => {
    const view = await openScene();
    const area = field(view, "a");
    await view.user.click(area);
    fireEvent.compositionStart(area);
    compose(area, "Helloに");
    benWrites(view, "Hello Ben");
    await view.host.clock.advance(15_000);
    expect(area.value).toBe("Helloに");
    expect(storedText(view.host, "a")).toBe("Hello Ben");
    expect(keptTexts(view)).toEqual([]);
    compose(area, "Hello日");
    fireEvent.compositionEnd(area);
    expect(area.value).toBe("Hello日");
    await view.host.clock.advance(5_000);
    expect(storedText(view.host, "a"), "the other text is not written over").toBe("Hello Ben");
    expect(view.getByText("Hello Ben")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "a")).toBe("Hello日");
  });

  test("that was given up shows what came meanwhile and says nothing was saved", async () => {
    const view = await openScene();
    const area = field(view, "a");
    await view.user.click(area);
    fireEvent.compositionStart(area);
    compose(area, "Helloに");
    benWrites(view, "Hello Ben");
    await view.host.clock.advance(15_000);
    compose(area, "Hello");
    fireEvent.compositionEnd(area);
    await view.host.clock.advance(2_000);
    expect(area.value).toBe("Hello Ben");
    expect(view.queryByText("Saved")).toBeNull();
  });

  test("is typed when the page is left, so that closing the tab does not lose it", async () => {
    const view = await openScene();
    const area = field(view, "a");
    await view.user.click(area);
    fireEvent.compositionStart(area);
    compose(area, "Helloに");
    globalThis.dispatchEvent(new Event("pagehide"));
    expect(keptTexts(view).map(([, value]) => value).join("")).toContain("Helloに");
  });

  test("counts as waiting for the question at sign-out and when leaving, and the question ends with it", async () => {
    const view = await openScene();
    const area = field(view, "a");
    await view.user.click(area);
    fireEvent.compositionStart(area);
    compose(area, "Helloに");
    expect(view.host.person.waiting()).toBe(1);
    fireEvent.compositionEnd(area);
    await view.host.clock.advance(3_000);
    expect(view.host.person.waiting()).toBe(0);
  });

  test("is not lost when its line is deleted or the cursor leaves", async () => {
    const view = await openScene();
    await view.user.click(field(view, "a"));
    fireEvent.compositionStart(field(view, "a"));
    compose(field(view, "a"), "Hello日");
    fireEvent.blur(field(view, "a"));
    await view.host.clock.advance(1_000);
    expect(storedText(view.host, "a")).toBe("Hello日");
    await view.user.click(field(view, "b"));
    fireEvent.compositionStart(field(view, "b"));
    compose(field(view, "b"), "夜");
    view.host.server.edit(view.documentId, (content) => ({ ...(content as object), lines: [{ id: "a" }, { id: "c" }] }), BEN);
    await view.document.refresh();
    await view.host.clock.advance(0);
    const question = view.getByRole("textbox", { name: "Line b" }) as HTMLTextAreaElement;
    expect(question.value).toBe("夜");
    fireEvent.compositionStart(question);
    compose(question, "夜明け");
    await view.host.clock.advance(5_000);
    expect(storedText(view.host, "b")).toBe("夜");
    fireEvent.compositionEnd(question);
    await view.host.clock.advance(2_000);
    expect(storedText(view.host, "b")).toBe("夜明け");
  });
});

describe("what the browser keeps", () => {
  test("is said when this page cannot read it, and stays", async () => {
    const view = await openScene();
    fireEvent.change(field(view, "c"), { target: { value: "Dusk" } });
    const key = (keptTexts(view)[0]?.[0] ?? "").replace(/[^/]+\/line\.c\.text$/, "gone/line.b.text");
    expect(key).toContain("/gone/");
    view.host.storage?.setItem(key, '{"v":2,"words":["Dawn"]}');
    await view.host.clock.advance(31_000);
    expect(view.getByRole("alert").textContent).toContain("that this page cannot read");
    expect(view.getByRole("button", { name: "Reload" })).toBeTruthy();
    expect(keptTexts(view)).toEqual([[key, '{"v":2,"words":["Dawn"]}']]);
  });

  test("that this page cannot read because it is damaged is said without a reload that would not help", async () => {
    const view = await openScene();
    fireEvent.change(field(view, "c"), { target: { value: "Dusk" } });
    const key = (keptTexts(view)[0]?.[0] ?? "").replace(/[^/]+\/line\.c\.text$/, "gone/line.b.text");
    view.host.storage?.setItem(key, "no json");
    await view.host.clock.advance(31_000);
    expect(view.getByText(/damaged and cannot be read/)).toBeTruthy();
    expect(view.queryByRole("button", { name: "Reload" })).toBeNull();
  });

  test("that the browser cannot keep offers to copy it, and the states are announced", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("offline"), { status: 0 });
    });
    const { storage } = view.host;
    Object.assign(storage ?? {}, {
      setItem: () => {
        throw new Error("The storage is full");
      },
    });
    fireEvent.change(field(view, "b"), { target: { value: "A long text" } });
    await view.host.clock.advance(1_500);
    expect(view.getByRole("button", { name: "Copy text" })).toBeTruthy();
    expect(view.getByText("No connection").closest("[aria-live=polite]")).not.toBeNull();
  });

  test("is told for each line by itself", async () => {
    const view = await openScene();
    const { storage } = view.host;
    const store = storage?.setItem.bind(storage);
    Object.assign(storage ?? {}, {
      setItem: (key: string, value: string) => {
        if (value.includes("A long text")) {
          throw new Error("The storage is full");
        }
        store?.(key, value);
      },
    });
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("Network error"), { status: 0 });
    });
    fireEvent.change(field(view, "b"), { target: { value: "A long text" } });
    fireEvent.change(field(view, "c"), { target: { value: "b" } });
    await view.host.clock.advance(1_500);
    expect(view.getAllByText(/this browser cannot keep it/)).toHaveLength(1);
    expect(view.getAllByText(/is kept in this browser and is saved/)).toHaveLength(1);
  });

  test("is put back when another tab lets go of its own text", async () => {
    const view = await openScene();
    fireEvent.change(field(view, "b"), { target: { value: "Mine" } });
    const [key = ""] = keptTexts(view)[0] ?? [];
    expect(key).not.toBe("");
    view.host.storage?.removeItem(key);
    act(() => {
      globalThis.dispatchEvent(Object.assign(createEvent("storage", globalThis.window as unknown as Element), { key, newValue: null }));
    });
    expect(keptTexts(view).map(([each]) => each)).toEqual([key]);
  });
});

describe("the person at the browser", () => {
  test("keeps what they typed when their session runs out, and it is saved when they are back", async () => {
    const view = await openScene();
    act(() => view.host.person.leave());
    fireEvent.change(field(view, "b"), { target: { value: "Dawn" } });
    await view.host.clock.advance(3_000);
    expect(storedText(view.host, "b")).toBeNull();
    expect(field(view, "b").value).toBe("Dawn");
    act(() => void view.host.person.comeBack());
    await view.host.clock.advance(100);
    expect(storedText(view.host, "b")).toBe("Dawn");
  });

  test("is put back into the storage when another tab let go of its text, also while the editor is closed", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("offline"), { status: 0 });
    });
    fireEvent.change(field(view, "b"), { target: { value: "Dawn" } });
    await view.host.clock.advance(1_000);
    view.unmount();
    const [key = "", value = ""] = keptTexts(view)[0] ?? [];
    view.host.storage?.removeItem(key);
    expect(keptTexts(view)).toEqual([]);
    globalThis.dispatchEvent(new StorageEvent("storage", { key, newValue: null, oldValue: value }));
    expect(keptTexts(view).map(([, kept]) => JSON.parse(kept).text)).toEqual(["Dawn"]);
  });

  test("finds it after a sign-out, and nobody else sees it", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("offline"), { status: 0 });
    });
    fireEvent.change(field(view, "b"), { target: { value: "Dawn" } });
    await view.host.clock.advance(1_000);
    expect(view.host.person.waiting()).toBe(1);
    view.unmount();
    view.host.person.close();
    for (const [username, text] of [["ben", ""], [view.host.person.username, "Dawn"]] as const) {
      const next = await openScene({ peer: view.host, user: { username }, reopen: view.documentId });
      expect(field(next, "b").value).toBe(text);
      expect(next.host.person.waiting()).toBe(text === "" ? 0 : 1);
      next.unmount();
      next.host.person.close();
    }
  });
});

describe("a module's write function", () => {
  test("gets the document it stores into", async () => {
    const view = await openScene();
    const asked: unknown[] = [];
    view.host.setAction("acme.scenes.write_texts", (input) => {
      asked.push(input);
      return { strings: [{ slot: "line.b.text", text: "Dawn" }] };
    });
    fireEvent.change(field(view, "b"), { target: { value: "Dawn" } });
    await view.host.clock.advance(2_000);
    expect(asked).toEqual([{ document: view.documentId, texts: [{ name: "line.b.text", text: "Dawn", shown: "" }] }]);
    expect(view.getByText("Saved")).toBeTruthy();
  });

  test.each([
    ["nothing", undefined],
    ["something else", {}],
    ["no text", { strings: [] }],
    ["another text", { strings: [{ slot: "line.b.text", text: "Other" }] }],
  ])("that answers with %s stores nothing in the person's eyes", async (_, answer) => {
    const hint = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => answer);
    fireEvent.change(field(view, "b"), { target: { value: "Dawn" } });
    await view.host.clock.advance(1_500);
    expect(view.getByText("The server did not confirm that it has this text. Your text stays here.")).toBeTruthy();
    expect(field(view, "b").value).toBe("Dawn");
    expect(keptTexts(view)).toHaveLength(1);
    expect(hint.mock.lastCall?.[0]).toContain("line.b.text");
  });

  test("that answers an emptied text with no rows has not stored it either", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => ({ strings: [] }));
    fireEvent.change(field(view, "a"), { target: { value: "" } });
    await view.host.clock.advance(1_500);
    expect(view.getByText("The server did not confirm that it has this text. Your text stays here.")).toBeTruthy();
  });

  test("that never answers is tried again by the person, who is offered the button also then", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => {
      throw Object.assign(new Error("offline"), { status: 0 });
    });
    fireEvent.change(field(view, "b"), { target: { value: "Dawn" } });
    await view.host.clock.advance(1_500);
    expect(view.getByRole("button", { name: "Try again" })).toBeTruthy();
  });

  test("cannot hide the action's error from the fields", () => {
    const run = (typed: OwnedTextsWrite): Promise<OwnedTextsStored> => Promise.reject(new Error(typed.document));
    const right: OwnedTextsSource["write"] = run;
    const wrapped: OwnedTextsSource["write"] = ({ document, texts }) => run({ document, texts });
    // @ts-expect-error - an error that is caught leaves nothing to answer with
    const caught: OwnedTextsSource["write"] = (typed) => run(typed).catch(() => undefined);
    // @ts-expect-error - a function that does not wait for the action says nothing about the server
    const forgotten: OwnedTextsSource["write"] = (typed) => void run(typed);
    // @ts-expect-error - an action without a result is no proof
    const silent: OwnedTextsSource["write"] = (typed) => run(typed).then(() => ({}));
    expect([right, wrapped, caught, forgotten, silent]).toHaveLength(5);
  });
});
