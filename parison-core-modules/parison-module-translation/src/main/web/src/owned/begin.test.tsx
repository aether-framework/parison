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
 * What a view reads and writes through the texts `owned-texts` hands it: the text shown in a field, the row it stands
 * in, and the first texts of lines that were just added, such as pasted ones.
 *
 * @packageDocumentation
 */

import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { answerWrites, openScene, reloadScene, shared, slotOf, storedText, TABLE_ID } from "./scene.test-support.tsx";
import type { Scene } from "./scene.test-support.tsx";

/** The row of line a in the table. */
const ROW_A = { table: TABLE_ID, entry: "019a0000-0000-7000-8000-000000000061" };

afterEach(() => {
  cleanup();
  shared.copies.clear();
});

describe("the texts of a view", () => {
  test("read what a field shows, typed or stored, and the row it stands in", async () => {
    const view = await openScene();
    const texts = shared.texts;
    expect(texts?.read(slotOf("a"))).toMatchObject({ text: "Hello", stage: "stored" });
    expect(texts?.rowOf(slotOf("a"))).toEqual(ROW_A);
    expect(texts?.read(slotOf("b"))).toMatchObject({ text: "", stage: "stored" });
    expect(texts?.rowOf(slotOf("b"))).toBeNull();
    await view.user.type(view.getByRole("textbox", { name: "Line a" }), "!");
    expect(texts?.read(slotOf("a"))).toMatchObject({ text: "Hello!", stage: "waiting" });
    expect(texts?.rowOf(slotOf("a")), "the row does not have the text shown, so it is no source for a copy").toBeNull();
  });

  test("take a pasted line at once, with the row whose translations come along", async () => {
    const view = await openScene();
    await view.user.click(view.getByRole("button", { name: "Paste line a" }));
    await act(async () => view.host.clock.advance(0));
    await waitFor(() => expect(storedText(view.host, "pasted")).toBe("Hello"));
    expect(shared.copies.get(slotOf("pasted"))).toEqual(ROW_A);
    expect((view.getByRole("textbox", { name: "Line pasted" }) as HTMLTextAreaElement).value).toBe("Hello");
  });

  test("keep a pasted line over a reload while the server cannot be reached, and send it with its row", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => Promise.reject(Object.assign(new Error("Network error"), { status: 0 })));
    await view.user.click(view.getByRole("button", { name: "Paste line a" }));
    await waitFor(async () => {
      await view.host.clock.advance(1_000);
      expect((view.host.server.get(view.documentId)?.content as Scene).lines.map(({ id }) => id)).toContain("pasted");
    });
    const again = await reloadScene(view);
    await waitFor(async () => {
      await again.host.clock.advance(2_000);
      expect(storedText(again.host, "pasted")).toBe("Hello");
    });
    expect(shared.copies.get(slotOf("pasted"))).toEqual(ROW_A);
  });

  test("send a refused text again when the view asks for it, and keep it until the server has it", async () => {
    const view = await openScene();
    view.host.setAction("acme.scenes.write_texts", () => Promise.reject(Object.assign(new Error("Not now."), { status: 422 })));
    await view.user.type(view.getByRole("textbox", { name: "Line b" }), "Hi");
    await waitFor(async () => {
      await view.host.clock.advance(6_000);
      expect(shared.texts?.read(slotOf("b"))).toMatchObject({ text: "Hi", stage: "failed" });
    });
    answerWrites(view.host);
    await act(async () => {
      shared.texts?.retry();
      await view.host.clock.advance(0);
    });
    await waitFor(() => expect(storedText(view.host, "b")).toBe("Hi"));
    expect(shared.texts?.read(slotOf("b"))).toMatchObject({ text: "Hi", stage: "stored" });
  });

  test("are taken back when the view closes", async () => {
    const view = await openScene();
    expect(shared.texts).not.toBeNull();
    view.unmount();
    expect(shared.texts).toBeNull();
  });
});
