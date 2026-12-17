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
 * Test of the agreement step's layout contract: layout cannot be measured in a test, so this holds the classes that
 * let the whole pane scroll on a low window; the real browser check lives with the change.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import "@/i18n/i18n";
import { ConsentStep } from "@/legal/ConsentStep";
import { legalAgreementRequired, resetLegalGate } from "@/legal/gate";

vi.mock("@/api/legal", async (original) => ({
  ...(await original<object>()),
  getPendingAgreements: () => Promise.reject(new ApiError(500, "x", null)),
}));

afterEach(() => {
  cleanup();
  act(() => resetLegalGate());
});

describe("the agreement step on a low window", () => {
  it("lets the whole pane scroll and clips and scrolls its parts only where the window is tall", async () => {
    render(<ConsentStep onSignOut={() => undefined} />);
    act(() => legalAgreementRequired());
    const signOut = await screen.findByRole("button", { name: /sign out/i });
    const pane = signOut.closest("footer")?.parentElement as HTMLElement;
    expect(pane.className, "no clipping on a low window").not.toMatch(/(^|\s)overflow-hidden/);
    expect(pane.className).not.toMatch(/(^|\s)max-h-full/);
    expect(pane.parentElement?.className, "the scroller around the pane").toMatch(/(^|\s)overflow-y-auto/);
  });
});
