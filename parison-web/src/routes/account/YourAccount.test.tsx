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
 * Tests of the first password of an account that signs in with a passkey or a provider: the quiet button, confirming
 * who is at the keyboard when the server asks, and the recovery codes that come with it.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { toastStore } from "@parison/ui/shell";

import { ApiError } from "@/api/client";
import { CONFIRM_IDENTITY, type Security } from "@/api/security";
import "@/i18n/i18n";
import { FirstPassword } from "@/routes/account/YourAccount";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  setFirstPassword: vi.fn<(password: string) => Promise<{ recoveryCodes: readonly string[] | null }>>(),
  confirmIdentity: vi.fn<(proof: unknown) => Promise<void>>(() => Promise.resolve()),
  security: { password: false, totp: { enabled: true, since: "2026-11-01T10:00:00Z" }, recoveryCodes: { left: 0, total: 0, createdAt: null },
    passkeys: [], passkeysAvailable: true, required: false, due: null, providers: [] } as Security,
}));

vi.mock("@/api/security", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/security")>()),
  getSecurity: () => Promise.resolve(api.security),
  setFirstPassword: api.setFirstPassword,
  confirmIdentity: api.confirmIdentity,
}));

vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "paula", displayName: "Paula" }),
}));

afterEach(cleanup);

describe("the first password", () => {
  it("adds a password behind a quiet button and shows the recovery codes that come with it", async () => {
    api.setFirstPassword.mockResolvedValueOnce({ recoveryCodes: ["AAAAA-BBBBB", "CCCCC-DDDDD"] });
    render(<MemoryRouter><FirstPassword username="paula" /></MemoryRouter>);
    expect(screen.queryByLabelText("New password")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Add a password" }));
    const submit = screen.getByRole("button", { name: "Add the password" });
    expect(submit.getAttribute("aria-disabled")).toBe("true");
    await userEvent.type(screen.getByLabelText("New password"), "paula's own long secret");
    await userEvent.click(screen.getByRole("button", { name: "Add the password" }));
    expect(api.setFirstPassword).toHaveBeenCalledWith("paula's own long secret");
    expect(await screen.findByText(/your passkey becomes your second factor/)).toBeTruthy();
    expect(screen.getByText("AAAAA-BBBBB")).toBeTruthy();
  });

  it("asks who is at the keyboard when the last sign-in is old, and then tries again", async () => {
    api.setFirstPassword.mockReset()
      .mockRejectedValueOnce(new ApiError(403, "Forbidden", "Confirm it is you first.", CONFIRM_IDENTITY))
      .mockResolvedValueOnce({ recoveryCodes: null });
    render(<MemoryRouter><FirstPassword username="paula" /></MemoryRouter>);
    await userEvent.click(screen.getByRole("button", { name: "Add a password" }));
    await userEvent.type(screen.getByLabelText("New password"), "paula's own long secret");
    await userEvent.click(screen.getByRole("button", { name: "Add the password" }));
    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    await userEvent.type(within(confirm).getByLabelText("Six-digit code"), "123456");
    await userEvent.click(within(confirm).getByRole("button", { name: "Confirm" }));
    expect(api.confirmIdentity).toHaveBeenCalledWith({ code: "123456" });
    expect(api.setFirstPassword).toHaveBeenCalledTimes(2);
    await vi.waitFor(() => expect(toastStore.getSnapshot().some((toast) => toast.message === "Your account has a password now")).toBe(true), patience(1_000));
  });
});
