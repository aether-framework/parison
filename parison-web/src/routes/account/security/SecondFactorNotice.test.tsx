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
 * Tests of the frame's notice that a required second factor is due.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { Security } from "@/api/security";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { SecondFactorNotice } from "@/routes/account/security/SecondFactorNotice";

const api = vi.hoisted(() => ({
  security: null as unknown as Security,
  getSecurity: vi.fn((): Promise<Security> => Promise.resolve(api.security)),
}));

vi.mock("@/api/security", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/security")>()),
  getSecurity: api.getSecurity,
}));

afterEach(cleanup);

/**
 * Renders the notice above a page.
 *
 * @param stored - the person's security
 * @param path - where the frame is
 */
function open(stored: Partial<Security>, path = "/"): void {
  api.security = {
    password: true, totp: { enabled: false, since: null }, recoveryCodes: { left: 0, total: 0, createdAt: null },
    passkeys: [], passkeysAvailable: true, required: false, due: null, providers: [], ...stored,
  };
  invalidate("/api/v1/me/security");
  render(
    <MemoryRouter initialEntries={[path]}>
      <SecondFactorNotice />
      <Routes>
        <Route path="/" element={<p>Start</p>} />
        <Route path="/account" element={<p>Your account</p>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe("SecondFactorNotice", () => {
  it("says by when a required second factor is due and leads to Your account", async () => {
    open({ required: true, due: "2026-11-30T10:00:00Z" });
    expect(await screen.findByText(/^This server asks you to set up a second factor by Nov 30, 2026/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Set it up" }));
    expect(screen.getByText("Your account")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Set it up" })).toBeNull();
  });

  it("stays away when nothing is due", async () => {
    open({ required: true, due: null, totp: { enabled: true, since: null } });
    await screen.findByText("Start");
    await waitFor(() => expect(api.getSecurity).toHaveBeenCalled());
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(screen.queryByText(/requires a second factor/)).toBeNull();
  });
});
