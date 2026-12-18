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
 * Tests that a text read from Translation is kept when a later read fails, and that the read is asked again after a
 * pause instead of showing an empty value.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import { createFakeHost, fakeService, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { READ_AGAIN_PAUSE_MS } from "./readAgain.ts";
import { type StringRefJson, useStoredText } from "./texts.ts";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

/** The row the view reads. */
const REF: StringRefJson = { table: { document: "t" }, entry: "e" };

/**
 * Shows the stored text.
 *
 * @returns the text
 */
function TextView(): ReactElement {
  const stored = useStoredText(REF);
  return <output aria-label="text">{stored.loading ? "loading" : (stored.text ?? "none")}</output>;
}

describe("a stored text whose read fails", () => {
  test("keeps what was shown and reads again after a pause", async () => {
    let answers: ("fail" | string)[] = ["Hello"];
    let listener: () => void = () => undefined;
    const host = createFakeHost({
      modules: [
        fakeService("core.translation/strings@1", {
          find: async () => [],
          string: async () => {
            const next = answers.shift() ?? "fail";
            if (next === "fail") throw new Error("lost");
            return { source: next } as never;
          },
          subscribe: (changed: () => void) => {
            listener = changed;
            return () => undefined;
          },
        } as never),
      ],
    });
    const view = await renderView({ id: "t", documentType: documentType<unknown>("core.npc", "character"), load: async () => TextView }, { content: {}, host });
    await vi.waitFor(() => expect(view.getByLabelText("text").textContent).toBe("Hello"), patience(1_000));

    vi.useFakeTimers();
    answers = ["fail", "fail", "Back"];
    await act(async () => {
      listener();
      await Promise.resolve();
    });
    expect(view.getByLabelText("text").textContent).toBe("Hello");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(READ_AGAIN_PAUSE_MS - 1);
    });
    expect(view.getByLabelText("text").textContent).toBe("Hello");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(READ_AGAIN_PAUSE_MS * 2);
    });
    expect(view.getByLabelText("text").textContent).toBe("Back");
  });
});
