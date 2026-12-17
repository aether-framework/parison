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
 * Tests the examples on the first page of a conversation.
 *
 * @packageDocumentation
 */

import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { openDialog } from "../testing/openDialog.tsx";
import { maybeStored } from "./Examples.tsx";

/** The id of the copy action. */
const COPY = "core.dialog.copy_example";

/** Nothing stored yet. */
const EMPTY = { key: "", cast: [], nodes: [] };

afterEach(() => cleanup());

describe("the examples", () => {
  test("nothing is copied before the person asks; one click copies one example into this conversation", async () => {
    const { view } = await openDialog(EMPTY, { prepare: (host) => host.setAction(COPY, () => ({ nodes: ["hello"] })) });
    expect(view.getByRole("heading", { name: "Or begin with an example" })).toBeDefined();
    expect(view.host.actionRuns(COPY)).toEqual([]);

    await view.user.click(view.getByRole("button", { name: "Copy “The lost lamp”" }));

    expect(view.host.actionRuns(COPY)).toEqual([{ dialog: view.documentId, example: "quest", language: "en" }]);
    expect(await view.findByText("“The lost lamp” is now in this conversation.")).toBeDefined();
  });

  test("after a copy the editor says so where it lasts and puts the keyboard on the first copied step", async () => {
    const opened = await openDialog(EMPTY);
    const { view } = opened;
    view.host.setAction(COPY, () => {
      view.host.server.edit(view.documentId, (now) => ({ ...(now as typeof EMPTY), nodes: [{ id: "hello_x1", kind: "line", line: {} }] }));
      return { nodes: ["hello_x1"] };
    });

    await view.user.click(view.getByRole("button", { name: "Copy “The lost lamp”" }));
    await act(async () => {
      await view.document.refresh();
    });

    await waitFor(() => expect(document.activeElement).toBe(opened.row("hello_x1")));
    expect(view.getAllByRole("status").some((each) => each.textContent === "“The lost lamp” is now in this conversation.")).toBe(true);
  });

  test("a refused copy says nothing was copied; a lost answer says to look before copying again", async () => {
    let answer: () => never = () => {
      throw Object.assign(new Error("Not allowed."), { status: 403 });
    };
    const { view } = await openDialog(EMPTY, { prepare: (host) => host.setAction(COPY, () => answer()) });

    await view.user.click(view.getByRole("button", { name: "Copy “At the inn”" }));
    expect(await view.findByText(/“At the inn” was not copied\./u)).toBeDefined();

    answer = () => {
      throw new Error("offline");
    };
    await view.user.click(view.getByRole("button", { name: "Copy “At the inn”" }));
    expect(await view.findByText(/It is unclear whether “At the inn” was copied\..*Look at the conversation/u)).toBeDefined();
    expect(view.host.actionRuns(COPY)).toHaveLength(2);
  });

  test("a person who may only read is offered no copy", async () => {
    const { view } = await openDialog(EMPTY, { role: "VIEWER" });
    expect(view.queryByRole("heading", { name: "Or begin with an example" })).toBeNull();
  });

  test.each([
    [{ status: 403 }, false],
    [{ status: 400 }, false],
    [{ status: 429 }, false],
    [{ status: 408 }, true],
    [{ status: 503 }, true],
    [new Error("offline"), true],
  ])("a failure %o may have been stored: %s", (error, stored) => {
    expect(maybeStored(error)).toBe(stored);
  });
});
