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
 * Tests of the connected provider accounts under Your account: how each is shown, connecting, disconnecting, the
 * only way to sign in, and what a return from the provider says; of confirming who is at the keyboard through a
 * provider; and of what the security section says about an account that signs in through one.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { MemoryRouter, useLocation } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import type { OwnIdentities } from "@/api/providers";
import { CONFIRM_IDENTITY, type Security } from "@/api/security";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { AccountSecurity, standingOf } from "@/routes/account/security/AccountSecurity";
import { returnPathOf, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { identityNoticeOf, ProviderIdentities } from "@/routes/account/security/ProviderIdentities";

const api = vi.hoisted(() => ({
  identities: { connected: [], available: [] } as OwnIdentities,
  connectIdentity: vi.fn<(provider: string) => Promise<string>>(() => Promise.resolve("https://id.example.com/auth")),
  disconnectIdentity: vi.fn<(provider: string) => Promise<void>>(() => Promise.resolve()),
  leaveFor: vi.fn<(url: string) => void>(),
  confirmWithProvider: vi.fn<(provider: string) => Promise<string>>(() => Promise.resolve("https://id.example.com/confirm")),
  security: { password: false, totp: { enabled: false, since: null }, recoveryCodes: { left: 0, total: 0, createdAt: null }, passkeys: [],
    passkeysAvailable: true, required: false, due: null, providers: ["Studio Keycloak"] } as Security,
}));

vi.mock("@/api/security", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/security")>()),
  getSecurity: () => Promise.resolve(api.security),
}));

vi.mock("@/api/providers", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/providers")>()),
  getOwnIdentities: () => Promise.resolve(api.identities),
  connectIdentity: api.connectIdentity,
  disconnectIdentity: api.disconnectIdentity,
  confirmWithProvider: api.confirmWithProvider,
}));

vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "aiko", displayName: "Aiko" }),
}));

vi.mock("@/routes/providers/parts", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/routes/providers/parts")>()),
  leaveFor: api.leaveFor,
}));

beforeEach(() => {
  invalidate("/api/v1/me/identities");
  invalidate("/api/v1/me/security");
  api.connectIdentity.mockClear();
  api.disconnectIdentity.mockClear();
  api.leaveFor.mockClear();
});

afterEach(cleanup);

/** A connected Studio Keycloak account. */
const CONNECTED = {
  provider: "keycloak",
  label: "Studio Keycloak",
  icon: "key",
  enabled: true,
  name: "aiko@studio.example",
  linkedAt: "2026-11-20T10:00:00Z",
  lastSignInAt: null,
  onlyWay: false,
  confirms: true,
};

/**
 * Shows the query of the page, to see what the section leaves of it.
 *
 * @returns the probe
 */
function Query(): ReactElement {
  return <output data-testid="query">{useLocation().search}</output>;
}

/**
 * Renders the section at a path of Your account.
 *
 * @param path - the path with its query
 */
function open(path = "/account"): void {
  render(
    <MemoryRouter initialEntries={[path]}>
      <ProviderIdentities />
      <Query />
    </MemoryRouter>,
  );
}

describe("identityNoticeOf", () => {
  it("reads what a return from a provider says", () => {
    expect(identityNoticeOf("?connected=keycloak").connected).toBe("keycloak");
    expect(identityNoticeOf("?confirmed=keycloak").confirmed).toBe("keycloak");
    expect(identityNoticeOf("?connect=keycloak").connect).toBe("keycloak");
    expect(identityNoticeOf("?provider=keycloak&problem=taken").problem).toEqual({ provider: "keycloak", reason: "taken" });
    expect(identityNoticeOf("")).toEqual({ connected: null, confirmed: null, connect: null, problem: null });
  });
});

describe("ProviderIdentities", () => {
  it("is left out when no provider is on and nothing is connected", async () => {
    api.identities = { connected: [], available: [] };
    open();
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(screen.queryByRole("heading", { name: "Sign in with another account" })).toBeNull();
  });

  it("names how the person is called at a connected provider and disconnects it after asking", async () => {
    api.identities = { connected: [CONNECTED], available: [] };
    open();
    expect(await screen.findByText("Connected as aiko@studio.example")).toBeTruthy();
    expect(screen.getByText(/not used to sign in yet/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Disconnect Studio Keycloak" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText(/You can no longer sign in with Studio Keycloak/)).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Disconnect" }));
    expect(api.disconnectIdentity).toHaveBeenCalledWith("keycloak");
  });

  it("does not offer to disconnect the only way to sign in, and says what to do instead", async () => {
    api.identities = { connected: [{ ...CONNECTED, onlyWay: true }], available: [] };
    open();
    expect(await screen.findByText(/This is how you sign in, so it stays connected/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Disconnect Studio Keycloak" })).toBeNull();
  });

  it("connects an available provider by sending the page there", async () => {
    api.identities = { connected: [], available: [{ provider: "discord", label: "Discord", icon: "gamepad" }] };
    open();
    await userEvent.click(await screen.findByRole("button", { name: "Connect Discord" }));
    expect(api.connectIdentity).toHaveBeenCalledWith("discord", "/account");
    expect(api.leaveFor).toHaveBeenCalledWith("https://id.example.com/auth");
  });

  it("shows the server's refusal of a connection under its provider", async () => {
    api.identities = { connected: [], available: [{ provider: "discord", label: "Discord", icon: "gamepad" }] };
    api.connectIdentity.mockRejectedValueOnce(new ApiError(409, "Conflict", "Discord is turned off."));
    open();
    await userEvent.click(await screen.findByRole("button", { name: "Connect Discord" }));
    expect((await screen.findByRole("alert")).textContent).toContain("Discord is turned off.");
    expect(api.leaveFor).not.toHaveBeenCalled();
  });

  it("says once that a provider was connected and clears the query", async () => {
    api.identities = { connected: [CONNECTED], available: [] };
    open("/account?connected=keycloak");
    expect(await screen.findByText("Studio Keycloak is connected. From now on you can sign in with it.")).toBeTruthy();
    expect(screen.getByTestId("query").textContent).toBe("");
  });

  it("makes connecting the provider the one primary action after a password sign-in to an account with its address", async () => {
    api.identities = { connected: [], available: [{ provider: "keycloak", label: "Studio Keycloak", icon: "key" }] };
    open("/account?connect=keycloak");
    expect(await screen.findByText("Connect Studio Keycloak now, so you can sign in with it from now on.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Connect Studio Keycloak" }).className).toContain("bg-primary");
  });

  it("says why a connection was refused", async () => {
    api.identities = { connected: [], available: [{ provider: "keycloak", label: "Studio Keycloak", icon: "key" }] };
    open("/account?provider=keycloak&problem=already");
    expect((await screen.findByRole("alert")).textContent).toBe("You already connected another Studio Keycloak account. Disconnect it first to connect this one.");
  });
});

/**
 * A sensitive action behind the confirmation, which the server refuses until the person confirmed.
 *
 * @param props - what the screen carries on with after a confirmation through a provider
 * @returns the button and the dialog
 */
function Guarded(props: { onResume?: (name: string) => void; resumes?: (name: string) => boolean; name?: string }): ReactElement {
  const { guard, dialog } = useConfirmIdentity({ onResume: props.onResume, resumes: props.resumes });
  return (
    <>
      <button type="button" onClick={() => void guard(() => Promise.reject(new ApiError(403, "Forbidden", null, CONFIRM_IDENTITY)), props.name ?? "change")
        .catch(() => undefined)}>
        {props.name === undefined ? "Change" : `Change ${props.name}`}
      </button>
      {dialog}
      <Query />
    </>
  );
}

describe("confirming through a provider", () => {
  it("lets an account without a password confirm who it is at its provider", async () => {
    api.identities = { connected: [CONNECTED], available: [] };
    render(<MemoryRouter initialEntries={["/server/people?filter=invited"]}><Guarded /></MemoryRouter>);
    await userEvent.click(screen.getByRole("button", { name: "Change" }));
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText(/Studio Keycloak opens and asks you to sign in. You come back to this page; then/)).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Continue with Studio Keycloak" }));
    expect(api.confirmWithProvider).toHaveBeenCalledWith("keycloak", "/server/people?filter=invited");
    expect(api.leaveFor).toHaveBeenCalledWith("https://id.example.com/confirm");
  });

  it("carries the action on once, on the page it left from, after the provider confirmed", async () => {
    sessionStorage.clear();
    api.identities = { connected: [CONNECTED], available: [] };
    const onResume = vi.fn<(name: string) => void>();
    render(<MemoryRouter initialEntries={["/server/people?filter=invited"]}><Guarded onResume={onResume} /></MemoryRouter>);
    await userEvent.click(screen.getByRole("button", { name: "Change" }));
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText(/You come back to this page, and Parison carries on with the change/)).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Continue with Studio Keycloak" }));
    cleanup();

    render(<MemoryRouter initialEntries={["/server/people?filter=invited&confirmed=keycloak"]}><Guarded onResume={onResume} /></MemoryRouter>);
    await waitFor(() => expect(onResume).toHaveBeenCalledWith("change"));
    expect(screen.getByTestId("query").textContent).toBe("?filter=invited");
    cleanup();

    render(<MemoryRouter initialEntries={["/server/people?filter=invited&confirmed=keycloak"]}><Guarded onResume={onResume} /></MemoryRouter>);
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(onResume).toHaveBeenCalledTimes(1);
  });

  it("leaves the action to the guard of the page that carries it on, whichever guard looks first", async () => {
    sessionStorage.clear();
    api.identities = { connected: [CONNECTED], available: [] };
    const first = vi.fn<(name: string) => void>();
    const second = vi.fn<(name: string) => void>();
    const page = (search: string): ReactElement => (
      <MemoryRouter initialEntries={[`/account${search}`]}>
        <Guarded name="connect:keycloak" onResume={first} resumes={(name) => name.startsWith("connect:")} />
        <Guarded name="codes" onResume={second} resumes={(name) => name === "codes"} />
      </MemoryRouter>
    );
    render(page(""));
    await userEvent.click(screen.getByRole("button", { name: "Change codes" }));
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Continue with Studio Keycloak" }));
    cleanup();

    render(page("?confirmed=keycloak"));
    await waitFor(() => expect(second).toHaveBeenCalledWith("codes"));
    expect(first).not.toHaveBeenCalled();
    expect(sessionStorage.getItem("parison.confirm.resume")).toBeNull();
  });

  it("carries nothing on to another page than the one it left from", async () => {
    sessionStorage.clear();
    api.identities = { connected: [CONNECTED], available: [] };
    const onResume = vi.fn<(name: string) => void>();
    render(<MemoryRouter initialEntries={["/server/people"]}><Guarded onResume={onResume} /></MemoryRouter>);
    await userEvent.click(screen.getByRole("button", { name: "Change" }));
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Continue with Studio Keycloak" }));
    cleanup();
    render(<MemoryRouter initialEntries={["/projects?confirmed=keycloak"]}><Guarded onResume={onResume} /></MemoryRouter>);
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(onResume).not.toHaveBeenCalled();
  });
});

describe("returnPathOf", () => {
  it("keeps the page and its query, and drops what a return from a provider added", () => {
    expect(returnPathOf({ pathname: "/account", search: "" })).toBe("/account");
    expect(returnPathOf({ pathname: "/server/people", search: "?filter=invited&confirmed=keycloak" })).toBe("/server/people?filter=invited");
    expect(returnPathOf({ pathname: "/account", search: "?provider=keycloak&problem=mismatch" })).toBe("/account");
  });
});

describe("the security of an account with a provider", () => {
  it("says the provider protects an account without a password, not the password", async () => {
    expect(standingOf(api.security)).toBe("providers");
    render(<MemoryRouter><AccountSecurity /></MemoryRouter>);
    expect(await screen.findByText("You sign in through Studio Keycloak. Your account is protected by the provider's own sign-in.")).toBeTruthy();
    expect(screen.queryByText("Only your password protects your account.")).toBeNull();
  });

  it("says what protects which sign-in when the account also has a password", async () => {
    api.security = { ...api.security, password: true };
    render(<MemoryRouter><AccountSecurity /></MemoryRouter>);
    expect(await screen.findByText(/Your password protects signing in here; signing in through Studio Keycloak is protected/)).toBeTruthy();
  });
});
