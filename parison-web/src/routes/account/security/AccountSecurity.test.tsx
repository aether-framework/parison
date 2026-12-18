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
 * Tests of "Sign-in and security" in Your account: the sentence on whether the account is safe, setting up and
 * turning off the authenticator app, passkeys, recovery codes, and confirming who is at the keyboard before a
 * sensitive change.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, useLocation } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import { CONFIRM_IDENTITY, type Security } from "@/api/security";
import { LiveDemoScope } from "@/components/demo/liveDemoScope";
import { recoveryCodesFile } from "@/components/RecoveryCodes";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { AccountSecurity, isSecurityAction, standingOf } from "@/routes/account/security/AccountSecurity";
import { confirmWays, NotConfirmed, shownFailure } from "@/routes/account/security/ConfirmIdentity";
import { codeDigits, groupKey, suggestedPasskeyLabel } from "@/routes/account/security/parts";
import { patience } from "@parison/module-sdk/testing";

/**
 * Builds the security of an account.
 *
 * @param change - what differs from a password-only account on a server that requires nothing
 * @returns the security
 */
function security(change: Partial<Security> = {}): Security {
  return {
    password: true,
    totp: { enabled: false, since: null },
    recoveryCodes: { left: 0, total: 0, createdAt: null },
    passkeys: [],
    passkeysAvailable: true,
    required: false,
    due: null,
    providers: [],
    ...change,
  };
}

const TEN = Array.from({ length: 10 }, (_, index) => `CODE${String(index)}-XXXXX`);

const api = vi.hoisted(() => ({
  security: null as unknown as Security,
  startTotpSetup: vi.fn<() => Promise<{ secret: string; uri: string }>>(() => Promise.resolve({ secret: "JBSWY3DPEHPK3PXP", uri: "otpauth://totp/Parison:aiko?secret=JBSWY3DPEHPK3PXP" })),
  enableTotp: vi.fn<(code: string) => Promise<{ recoveryCodes: readonly string[] | null }>>(),
  disableTotp: vi.fn<() => Promise<void>>(),
  regenerateRecoveryCodes: vi.fn<() => Promise<{ recoveryCodes: readonly string[] }>>(),
  passkeyOptions: vi.fn<() => Promise<unknown>>(() => Promise.resolve({ challenge: "AA" })),
  addPasskey: vi.fn<(label: string, credential: unknown) => Promise<unknown>>(),
  renamePasskey: vi.fn<(id: string, label: string) => Promise<unknown>>(() => Promise.resolve({})),
  removePasskey: vi.fn<(id: string) => Promise<void>>(),
  confirmIdentity: vi.fn<(proof: unknown) => Promise<void>>(() => Promise.resolve()),
  createPasskey: vi.fn<() => Promise<unknown>>(() => Promise.resolve({ id: "new" })),
}));

vi.mock("@/api/security", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/security")>()),
  getSecurity: () => Promise.resolve(api.security),
  startTotpSetup: api.startTotpSetup,
  enableTotp: api.enableTotp,
  disableTotp: api.disableTotp,
  regenerateRecoveryCodes: api.regenerateRecoveryCodes,
  passkeyOptions: api.passkeyOptions,
  addPasskey: api.addPasskey,
  renamePasskey: api.renamePasskey,
  removePasskey: api.removePasskey,
  confirmIdentity: api.confirmIdentity,
}));

vi.mock("@/lib/passkeys", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/passkeys")>()),
  passkeysSupported: () => true,
  createPasskey: api.createPasskey,
}));

vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "aiko", displayName: "Aiko Tanaka" }),
}));

beforeEach(() => {
  for (const mock of [api.enableTotp, api.disableTotp, api.regenerateRecoveryCodes, api.addPasskey, api.removePasskey]) {
    mock.mockReset();
  }
  api.confirmIdentity.mockClear();
  api.renamePasskey.mockClear();
  invalidate("/api/v1/me/security");
});

afterEach(cleanup);

/**
 * Renders the section for an account.
 *
 * @param stored - the account's security
 */
function open(stored: Security): void {
  api.security = stored;
  render(
    <MemoryRouter>
      <AccountSecurity />
    </MemoryRouter>,
  );
}

/** A refusal that asks the person to confirm who they are. */
const CONFIRM = new ApiError(403, "Forbidden", "Confirm it is you first.", CONFIRM_IDENTITY);

describe("whether the account is safe", () => {
  it("leads with one sentence for each standing", () => {
    expect(standingOf(security())).toBe("passwordOnly");
    expect(standingOf(security({ required: true, due: "2026-11-30T10:00:00Z" }))).toBe("due");
    expect(standingOf(security({ totp: { enabled: true, since: null } }))).toBe("protected");
    expect(standingOf(security({ required: true, passkeys: [{ id: "k", label: "Phone", createdAt: null, lastUsedAt: null }] }))).toBe("required");
  });

  it("says by when a required second factor is due", async () => {
    open(security({ required: true, due: "2026-11-30T10:00:00Z" }));
    expect(await screen.findByText(/^This server asks you to set up a second factor by Nov 30, 2026/)).toBeTruthy();
    expect(screen.getByText("They come with your first second factor.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Make codes" })).toBeNull();
  });
});

describe("the authenticator app", () => {
  it("sets it up with the code, the grouped key and the link, then shows the recovery codes once", async () => {
    open(security());
    await userEvent.click(await screen.findByRole("button", { name: "Set up" }));
    expect(await screen.findByRole("img", { name: "QR code for your authenticator app" })).toBeTruthy();
    expect(screen.getByText("JBSW Y3DP EHPK 3PXP")).toBeTruthy();
    const turnOn = screen.getByRole("button", { name: "Turn on" });
    expect((turnOn as HTMLButtonElement).disabled).toBe(true);

    api.enableTotp.mockResolvedValueOnce({ recoveryCodes: TEN });
    api.security = security({ totp: { enabled: true, since: "2026-11-27T10:00:00Z" }, recoveryCodes: { left: 10, total: 10, createdAt: "2026-11-27T10:00:00Z" } });
    await userEvent.type(screen.getByLabelText("Six-digit code"), "123456");
    await userEvent.click(turnOn);
    expect(api.enableTotp).toHaveBeenCalledWith("123456");
    const list = await screen.findByRole("list", { name: "Recovery codes" });
    expect(within(list).getAllByRole("listitem")).toHaveLength(10);
    expect(await screen.findByText(/^On since Nov 27, 2026$/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "I have kept them" }));
    expect(screen.queryByRole("list", { name: "Recovery codes" })).toBeNull();
  });

  it("confirms who is at the keyboard before the setup starts when the server asks", async () => {
    open(security());
    api.startTotpSetup.mockRejectedValueOnce(CONFIRM);
    await userEvent.click(await screen.findByRole("button", { name: "Set up" }));
    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    await userEvent.type(within(confirm).getByLabelText("Your password"), "a long secret pass");
    await userEvent.click(within(confirm).getByRole("button", { name: "Confirm" }));
    expect(await screen.findByRole("img", { name: "QR code for your authenticator app" })).toBeTruthy();
    expect(api.startTotpSetup).toHaveBeenCalledTimes(2);
  });

  it("shows the key and the link without a QR code when the link is too long for one", async () => {
    open(security());
    api.startTotpSetup.mockResolvedValueOnce({ secret: "JBSWY3DPEHPK3PXP", uri: `otpauth://totp/Parison:${"a".repeat(300)}?secret=JBSWY3DPEHPK3PXP` });
    await userEvent.click(await screen.findByRole("button", { name: "Set up" }));
    expect(await screen.findByText("1. Add this key to your authenticator app")).toBeTruthy();
    expect(screen.queryByRole("img")).toBeNull();
    expect(screen.getByText("JBSW Y3DP EHPK 3PXP")).toBeTruthy();
  });

  it("shows the server's sentence for a wrong code and keeps the setup open", async () => {
    open(security());
    await userEvent.click(await screen.findByRole("button", { name: "Set up" }));
    api.enableTotp.mockRejectedValueOnce(new ApiError(422, "Unprocessable", "That code is not the one the app shows now."));
    await userEvent.type(await screen.findByLabelText("Six-digit code"), "000000");
    await userEvent.click(screen.getByRole("button", { name: "Turn on" }));
    expect((await screen.findByRole("alert")).textContent).toContain("That code is not the one the app shows now.");
    expect(screen.getByRole("img", { name: "QR code for your authenticator app" })).toBeTruthy();
  });

  it("confirms who is at the keyboard with the password, then turns it off on the retry", async () => {
    open(security({ totp: { enabled: true, since: "2026-11-01T10:00:00Z" }, recoveryCodes: { left: 9, total: 10, createdAt: "2026-11-01T10:00:00Z" } }));
    await userEvent.click(await screen.findByRole("button", { name: "Remove" }));
    const question = await screen.findByRole("alertdialog");
    expect(within(question).getByText("Signing in no longer asks for a code from the app.")).toBeTruthy();
    api.disableTotp.mockRejectedValueOnce(CONFIRM).mockResolvedValueOnce(undefined);
    await userEvent.click(within(question).getByRole("button", { name: "Turn off" }));

    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    expect(within(confirm).getByRole("button", { name: "Use a code from your authenticator app" })).toBeTruthy();
    await userEvent.type(within(confirm).getByLabelText("Your password"), "a long secret pass");
    await userEvent.click(within(confirm).getByRole("button", { name: "Confirm" }));
    expect(api.confirmIdentity).toHaveBeenCalledWith({ password: "a long secret pass" });
    expect(api.disableTotp).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole("dialog", { name: "Confirm it is you" })).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("changes nothing and shows nothing when the confirmation is closed", async () => {
    open(security({ totp: { enabled: true, since: null } }));
    await userEvent.click(await screen.findByRole("button", { name: "Remove" }));
    api.disableTotp.mockRejectedValue(CONFIRM);
    await userEvent.click(within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Turn off" }));
    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    await userEvent.click(within(confirm).getByRole("button", { name: "Cancel" }));
    expect(api.disableTotp).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("shows the server's sentence when it is the last second factor the server requires", async () => {
    open(security({ required: true, totp: { enabled: true, since: null } }));
    await userEvent.click(await screen.findByRole("button", { name: "Remove" }));
    api.disableTotp.mockRejectedValueOnce(new ApiError(409, "Conflict", "This server requires a second factor of you, so the last one stays."));
    await userEvent.click(within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Turn off" }));
    expect((await screen.findByRole("alert")).textContent).toContain("so the last one stays");
  });
});

describe("passkeys", () => {
  const phone = { id: "k1", label: "Pixel 8", createdAt: "2026-11-20T10:00:00Z", lastUsedAt: null };

  it("lists each passkey with when it was added and used, and renames one in place", async () => {
    open(security({ passkeys: [phone] }));
    expect(await screen.findByText("Pixel 8")).toBeTruthy();
    expect(screen.getByText(/^Added .* · last used never$/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Rename Pixel 8" }));
    const field = screen.getByLabelText("Name of the passkey");
    await userEvent.clear(field);
    await userEvent.type(field, "Phone");
    await userEvent.click(screen.getByRole("button", { name: "Rename" }));
    expect(api.renamePasskey).toHaveBeenCalledWith("k1", "Phone");
  });

  it("adds a passkey and says quietly when the browser's dialog was closed", async () => {
    open(security());
    await userEvent.click(await screen.findByRole("button", { name: "Add a passkey" }));
    api.createPasskey.mockRejectedValueOnce(new DOMException("closed", "NotAllowedError"));
    await userEvent.click(screen.getByRole("button", { name: "Create passkey" }));
    expect((await screen.findByRole("status")).textContent).toBe("Canceled. Nothing was saved.");
    expect(api.addPasskey).not.toHaveBeenCalled();

    api.addPasskey.mockResolvedValueOnce({ passkey: { ...phone, label: "Laptop" }, recoveryCodes: TEN });
    const field = screen.getByLabelText("Name of the passkey");
    await userEvent.clear(field);
    await userEvent.type(field, "Laptop");
    await userEvent.click(screen.getByRole("button", { name: "Create passkey" }));
    expect(api.addPasskey).toHaveBeenCalledWith("Laptop", { id: "new" });
    expect(await screen.findByRole("list", { name: "Recovery codes" })).toBeTruthy();
  });

  it("confirms who is at the keyboard before asking for the options of a new passkey", async () => {
    open(security());
    api.passkeyOptions.mockRejectedValueOnce(CONFIRM);
    api.addPasskey.mockResolvedValueOnce({ passkey: { ...phone, label: "Laptop" }, recoveryCodes: null });
    await userEvent.click(await screen.findByRole("button", { name: "Add a passkey" }));
    await userEvent.click(screen.getByRole("button", { name: "Create passkey" }));
    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    await userEvent.type(within(confirm).getByLabelText("Your password"), "a long secret pass");
    await userEvent.click(within(confirm).getByRole("button", { name: "Confirm" }));
    await vi.waitFor(() => expect(api.addPasskey).toHaveBeenCalled(), patience(1_000));
    expect(api.passkeyOptions).toHaveBeenCalledTimes(2);
  });

  it("says why passkeys cannot be added while the server has no address", async () => {
    open(security({ passkeysAvailable: false }));
    expect(await screen.findByText(/Passkeys need the address of this server/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Add a passkey" })).toBeNull();
  });

  it("removes a passkey after asking", async () => {
    open(security({ passkeys: [phone] }));
    await userEvent.click(await screen.findByRole("button", { name: "Remove Pixel 8" }));
    const question = await screen.findByRole("alertdialog");
    expect(within(question).getByText("You can no longer sign in with Pixel 8.")).toBeTruthy();
    api.removePasskey.mockResolvedValueOnce(undefined);
    await userEvent.click(within(question).getByRole("button", { name: "Remove passkey" }));
    expect(api.removePasskey).toHaveBeenCalledWith("k1");
  });
});

describe("recovery codes", () => {
  it("warns when few are left and makes ten new ones after asking", async () => {
    open(security({ totp: { enabled: true, since: null }, recoveryCodes: { left: 2, total: 10, createdAt: "2026-10-01T10:00:00Z" } }));
    expect(await screen.findByText("Only 2 of 10 left. Make new ones before they run out.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Make new codes" }));
    const question = await screen.findByRole("alertdialog");
    expect(within(question).getByText("Your current recovery codes stop working at once.")).toBeTruthy();
    api.regenerateRecoveryCodes.mockResolvedValueOnce({ recoveryCodes: TEN });
    await userEvent.click(within(question).getByRole("button", { name: "Make new codes" }));
    const list = await screen.findByRole("list", { name: "Recovery codes" });
    expect(within(list).getAllByRole("listitem").map((item) => item.textContent)).toEqual(TEN);
    expect(screen.getByRole("button", { name: "Copy all" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Save as a text file" })).toBeTruthy();
  });

  it("writes them to a file with a line that says whose they are", () => {
    expect(recoveryCodesFile(["A-1", "B-2"], "aiko", "parison.example.com", "Parison recovery codes"))
      .toBe("Parison recovery codes (aiko @ parison.example.com)\n\nA-1\nB-2\n");
  });
});

describe("after confirming through a provider", () => {
  const phone = { id: "k1", label: "Pixel 8", createdAt: "2026-11-20T10:00:00Z", lastUsedAt: null };

  /**
   * Renders the section as the page opens again after a provider confirmed the person, with the action they had
   * started remembered for this page.
   *
   * @param stored - the account's security
   * @param action - the name of the action they had started
   */
  function returned(stored: Security, action: string): void {
    sessionStorage.setItem("parison.confirm.resume", JSON.stringify({ path: "/account", provider: "keycloak", label: "Studio Keycloak", action }));
    api.security = stored;
    render(
      <MemoryRouter initialEntries={["/account?confirmed=keycloak"]}>
        <AccountSecurity />
      </MemoryRouter>,
    );
  }

  it("makes the new recovery codes the person asked for, without asking again", async () => {
    api.regenerateRecoveryCodes.mockResolvedValueOnce({ recoveryCodes: TEN });
    returned(security({ totp: { enabled: true, since: null }, recoveryCodes: { left: 2, total: 10, createdAt: null } }), "codes");
    const list = await screen.findByRole("list", { name: "Recovery codes" });
    expect(within(list).getAllByRole("listitem")).toHaveLength(10);
    expect(api.regenerateRecoveryCodes).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("removes the passkey the person chose, and opens the form again for a new one", async () => {
    api.removePasskey.mockResolvedValueOnce(undefined);
    returned(security({ passkeys: [phone] }), "passkey-remove:k1");
    await vi.waitFor(() => expect(api.removePasskey).toHaveBeenCalledWith("k1"), patience(1_000));
    cleanup();
    api.passkeyOptions.mockClear();
    returned(security(), "passkey-add");
    expect(await screen.findByRole("button", { name: "Create passkey" })).toBeTruthy();
    expect(api.passkeyOptions).not.toHaveBeenCalled();
  });

  it("leaves the return to the real section when a copy plays in a live demo on the same page", async () => {
    sessionStorage.setItem("parison.confirm.resume", JSON.stringify({ path: "/account", provider: "keycloak", label: "Studio Keycloak", action: "codes" }));
    api.security = security({ totp: { enabled: true, since: null }, recoveryCodes: { left: 2, total: 10, createdAt: null } });
    let address = "";
    /**
     * Records the address the page shows.
     *
     * @returns nothing to render
     */
    function Address(): null {
      address = useLocation().search;
      return null;
    }
    render(
      <MemoryRouter initialEntries={["/account?confirmed=keycloak"]}>
        <div data-testid="demo">
          <LiveDemoScope.Provider value>
            <AccountSecurity />
          </LiveDemoScope.Provider>
        </div>
        <Address />
      </MemoryRouter>,
    );
    await within(screen.getByTestId("demo")).findByRole("button", { name: "Make new codes" });
    expect(api.regenerateRecoveryCodes).not.toHaveBeenCalled();
    expect(address).toBe("?confirmed=keycloak");
    expect(sessionStorage.getItem("parison.confirm.resume")).not.toBeNull();

    // The real section on the same page still carries the action on, exactly once.
    cleanup();
    api.regenerateRecoveryCodes.mockResolvedValueOnce({ recoveryCodes: TEN });
    render(
      <MemoryRouter initialEntries={["/account?confirmed=keycloak"]}>
        <LiveDemoScope.Provider value>
          <AccountSecurity />
        </LiveDemoScope.Provider>
        <AccountSecurity />
        <Address />
      </MemoryRouter>,
    );
    await vi.waitFor(() => expect(api.regenerateRecoveryCodes).toHaveBeenCalledTimes(1), patience(1_000));
    await vi.waitFor(() => expect(address).toBe(""), patience(1_000));
    expect(sessionStorage.getItem("parison.confirm.resume")).toBeNull();
  });

  it("accepts only the names of its own actions", () => {
    expect(["totp-setup", "totp-remove", "codes", "passkey-add", "passkey-remove:k1"].every(isSecurityAction)).toBe(true);
    expect(["connect:keycloak", "passkey-remove:", "change"].some(isSecurityAction)).toBe(false);
  });
});

describe("the small rules", () => {
  it("groups a key in fours, keeps six digits of a code, and names a new passkey after the browser", () => {
    expect(groupKey("JBSWY3DPEHPK3PXPAB")).toBe("JBSW Y3DP EHPK 3PXP AB");
    expect(codeDigits(" 12-34 567")).toBe("123456");
    const combine = (browser: string, system: string): string => `${browser} on ${system}`;
    expect(suggestedPasskeyLabel("Mozilla/5.0 (Windows NT 10.0) AppleWebKit/537.36 Chrome/131.0 Safari/537.36", combine)).toBe("Chrome on Windows");
    expect(suggestedPasskeyLabel("curl/8.5.0", combine)).toBe("");
  });

  it("offers a passkey first, then the password, then a code, and keeps quiet failures quiet", () => {
    const all = security({ totp: { enabled: true, since: null }, passkeys: [{ id: "k", label: "Phone", createdAt: null, lastUsedAt: null }] });
    expect(confirmWays(all, true)).toEqual(["passkey", "password", "code"]);
    expect(confirmWays(all, false)).toEqual(["password", "code"]);
    expect(confirmWays(security({ password: false, totp: { enabled: true, since: null } }), true)).toEqual(["code"]);
    expect(shownFailure(new NotConfirmed())).toBeNull();
    expect(shownFailure(new DOMException("closed", "NotAllowedError"))).toBeNull();
    const failure = new Error("boom");
    expect(shownFailure(failure)).toBe(failure);
  });
});
