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
 * Tests of the pages invitation and reset links open: who invited the person, the one question, signing in after,
 * and a link that no longer works.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import i18next from "i18next";

import { ApiError } from "@/api/client";
import "@/i18n/i18n";
import { JoinScreen, ResetScreen } from "@/routes/account/LinkScreens";

const api = vi.hoisted(() => ({
  lookUpLink: vi.fn(),
  redeemWithPassword: vi.fn(),
  logIn: vi.fn<(username: string, password: string) => Promise<void>>(() => Promise.resolve()),
  signedIn: vi.fn<(user: unknown) => void>(),
  joinPasskeyOptions: vi.fn<(token: string) => Promise<unknown>>(() => Promise.resolve({ challenge: "AA" })),
  joinWithPasskey: vi.fn<(token: string, label: string, credential: unknown) => Promise<unknown>>(),
  createPasskey: vi.fn<() => Promise<unknown>>(() => Promise.resolve({ id: "new" })),
  joinWithProvider: vi.fn<(token: string, provider: string) => Promise<string>>(() => Promise.resolve("https://id.example.com/auth?state=s")),
  leaveFor: vi.fn<(url: string) => void>(),
}));

vi.mock("@/api/providers", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/providers")>()),
  joinWithProvider: api.joinWithProvider,
}));

vi.mock("@/routes/providers/parts", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/routes/providers/parts")>()),
  leaveFor: api.leaveFor,
}));

vi.mock("@/api/security", () => ({
  joinPasskeyOptions: api.joinPasskeyOptions,
  joinWithPasskey: api.joinWithPasskey,
}));

vi.mock("@/lib/passkeys", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/passkeys")>()),
  passkeysSupported: () => true,
  createPasskey: api.createPasskey,
}));

vi.mock("@/api/admin", () => ({
  lookUpLink: api.lookUpLink,
  redeemWithPassword: api.redeemWithPassword,
}));

vi.mock("@/session/session", () => ({
  useSession: () => ({ state: { kind: "anonymous" }, logIn: api.logIn, signedIn: api.signedIn }),
}));

afterEach(cleanup);

/**
 * Renders a page at a link's path, with the start page behind it.
 *
 * @param path - the link's path
 */
function open(path: string): void {
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/join/:token" element={<JoinScreen />} />
        <Route path="/reset/:token" element={<ResetScreen />} />
        <Route path="/" element={<p>Parison opened</p>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe("JoinScreen", () => {
  it("names who invited the person, takes a password, signs in and opens Parison", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "INVITE",
      user: { username: "aiko", displayName: "Aiko" },
      createdBy: { username: "erik", displayName: "Erik" },
      expiresAt: "2026-12-04T12:00:00Z",
      methods: [{ kind: "PASSWORD", id: "PASSWORD", label: "Password" }],
    });
    api.redeemWithPassword.mockResolvedValueOnce({ username: "aiko" });
    open("/join/tok3n");
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Erik invited you to Parison");
    expect(api.lookUpLink).toHaveBeenCalledWith("tok3n");
    expect(screen.getByText("You join as Aiko, with the login name aiko. Choose a password to finish joining.")).toBeTruthy();
    await userEvent.type(screen.getByLabelText("Choose a password"), "aiko's own long secret");
    await userEvent.click(screen.getByRole("button", { name: "Join Parison" }));
    expect(api.redeemWithPassword).toHaveBeenCalledWith("tok3n", "aiko's own long secret", false);
    expect(api.logIn).toHaveBeenCalledWith("aiko", "aiko's own long secret");
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });

  it("lets the person choose a passkey, creates it through the link, and opens Parison signed in", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "INVITE",
      user: { username: "aiko", displayName: "Aiko" },
      createdBy: { username: "erik", displayName: "Erik" },
      expiresAt: "2026-12-04T12:00:00Z",
      methods: [{ kind: "PASSWORD", id: "PASSWORD", label: "Password" }, { kind: "PASSKEY", id: "PASSKEY", label: "Passkey" }],
    });
    api.joinWithPasskey.mockResolvedValueOnce({ username: "aiko", displayName: "Aiko" });
    open("/join/tok3n");
    expect(await screen.findByText("You join as Aiko, with the login name aiko. How do you want to sign in?")).toBeTruthy();
    await userEvent.click(screen.getByRole("radio", { name: "A passkey" }));
    expect(screen.queryByLabelText("Choose a password")).toBeNull();

    api.createPasskey.mockRejectedValueOnce(new DOMException("closed", "NotAllowedError"));
    await userEvent.click(screen.getByRole("button", { name: "Create passkey and join" }));
    expect((await screen.findByRole("status")).textContent).toBe("Canceled. Nothing was saved.");
    expect(api.joinWithPasskey).not.toHaveBeenCalled();

    const name = screen.getByLabelText("Name of the passkey");
    await userEvent.clear(name);
    await userEvent.type(name, "Studio PC");
    await userEvent.click(screen.getByRole("button", { name: "Create passkey and join" }));
    expect(api.joinPasskeyOptions).toHaveBeenCalledWith("tok3n");
    expect(api.joinWithPasskey).toHaveBeenCalledWith("tok3n", "Studio PC", { id: "new" });
    expect(api.signedIn).toHaveBeenCalledWith({ username: "aiko", displayName: "Aiko" });
    expect(await screen.findByText("Parison opened")).toBeTruthy();
  });

  it("asks for a passkey at once when it is the only way the invitation offers", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "INVITE",
      user: { username: "aiko", displayName: "Aiko" },
      createdBy: null,
      expiresAt: "2026-12-04T12:00:00Z",
      methods: [{ kind: "PASSKEY", id: "PASSKEY", label: "Passkey" }],
    });
    open("/join/tok3n");
    expect(await screen.findByText("You join as Aiko, with the login name aiko. Create a passkey to finish joining.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Create passkey and join" })).toBeTruthy();
    expect(screen.queryByRole("radio")).toBeNull();
  });

  it("offers each provider as a way to join and goes to the chosen one", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "INVITE",
      user: { username: "aiko", displayName: "Aiko" },
      createdBy: { username: "erik", displayName: "Erik" },
      expiresAt: "2026-12-04T12:00:00Z",
      methods: [
        { kind: "PASSWORD", id: "PASSWORD", label: "Password" },
        { kind: "PROVIDER", id: "keycloak", label: "Studio Keycloak", icon: "key" },
      ],
    });
    open("/join/tok3n");
    await userEvent.click(await screen.findByRole("radio", { name: "Studio Keycloak" }));
    expect(screen.getByText("Studio Keycloak opens and asks you to sign in there. Then you come back, signed in to Parison.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Continue with Studio Keycloak" }));
    expect(api.joinWithProvider).toHaveBeenCalledWith("tok3n", "keycloak");
    expect(api.leaveFor).toHaveBeenCalledWith("https://id.example.com/auth?state=s");
  });

  it("says why a provider refused the invitation and keeps that provider chosen", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "INVITE",
      user: { username: "aiko", displayName: "Aiko" },
      createdBy: null,
      expiresAt: "2026-12-04T12:00:00Z",
      methods: [
        { kind: "PASSWORD", id: "PASSWORD", label: "Password" },
        { kind: "PROVIDER", id: "keycloak", label: "Studio Keycloak", icon: "key" },
      ],
    });
    open("/join/tok3n?provider=keycloak&problem=taken");
    expect((await screen.findByRole("alert")).textContent).toMatch(/^This Studio Keycloak account is connected to someone else/);
    expect(screen.getByRole("radio", { name: "Studio Keycloak" }).getAttribute("aria-checked")).toBe("true");
  });

  it("asks for the provider at once when it is the only way the invitation offers", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "INVITE",
      user: { username: "aiko", displayName: "Aiko" },
      createdBy: null,
      expiresAt: "2026-12-04T12:00:00Z",
      methods: [{ kind: "PROVIDER", id: "discord", label: "Discord", icon: "gamepad" }],
    });
    open("/join/tok3n");
    expect(await screen.findByText("You join as Aiko, with the login name aiko. Sign in with Discord to finish joining.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Continue with Discord" })).toBeTruthy();
  });

  it("says in the person's language why a used invitation no longer works and what to do", async () => {
    api.lookUpLink.mockRejectedValueOnce(new ApiError(410, "Link used", "This link was used already; a link works once. Ask for a new one.",
      "urn:parison:problem:link-used"));
    open("/join/old");
    expect(await screen.findByRole("heading", { level: 1, name: "This link does not open an invitation" })).toBeTruthy();
    expect(screen.getByText(/^This invitation was used already; an invitation works once\. If you accepted it, sign in\./)).toBeTruthy();
    expect(screen.queryByText(/Ask for a new one\.$/)).toBeNull();
    expect(screen.getByRole("link", { name: "Go to the sign-in page" })).toBeTruthy();
  });

  it("names a replaced invitation apart", async () => {
    api.lookUpLink.mockRejectedValueOnce(new ApiError(410, "Link canceled", "replaced", "urn:parison:problem:link-canceled"));
    open("/join/older");
    expect(await screen.findByText(/^This invitation was replaced by a newer one or taken back\./)).toBeTruthy();
  });

  it("names an expired invitation apart, in German too", async () => {
    await i18next.changeLanguage("de");
    try {
      api.lookUpLink.mockRejectedValueOnce(new ApiError(410, "Link expired", "expired", "urn:parison:problem:link-expired"));
      open("/join/late");
      expect(await screen.findByText("Diese Einladung ist abgelaufen. Bitte die Person, die dich eingeladen hat, um einen neuen Link.")).toBeTruthy();
    } finally {
      await i18next.changeLanguage("en");
    }
  });

  it("keeps the server's words for a refusal it does not name", async () => {
    api.lookUpLink.mockRejectedValueOnce(new ApiError(410, "Gone", "Something new went wrong with this link."));
    open("/join/odd");
    expect(await screen.findByText("Ask the person who invited you for a new link. A link works once and for a few days.")).toBeTruthy();
    expect(screen.getByText("Something new went wrong with this link.")).toBeTruthy();
  });

  it("says in the person's language what to do with a link the server does not know", async () => {
    api.lookUpLink.mockRejectedValueOnce(new ApiError(404, "Not Found", "This link is not known; check that it was copied completely"));
    open("/join/typo");
    expect(await screen.findByText("This link is not known. Check that it was copied completely, or ask whoever sent it for a new one.")).toBeTruthy();
    expect(screen.queryByText(/copied completely$/)).toBeNull();
  });
});

describe("ResetScreen", () => {
  it("chooses a new password and can revoke the tokens with it", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "RESET",
      user: { username: "gina", displayName: "Gina" },
      createdBy: null,
      expiresAt: "2026-11-27T13:00:00Z",
      methods: [],
    });
    api.redeemWithPassword.mockResolvedValueOnce({ username: "gina" });
    open("/reset/r3set");
    expect((await screen.findByRole("heading", { level: 1 })).textContent).toBe("Choose a new password");
    await userEvent.type(screen.getByLabelText("New password"), "gina's brand new secret");
    await userEvent.click(screen.getByRole("checkbox", { name: "Also revoke my API tokens" }));
    await userEvent.click(screen.getByRole("button", { name: "Save and sign in" }));
    expect(api.redeemWithPassword).toHaveBeenCalledWith("r3set", "gina's brand new secret", true);
  });

  it("sends an expired reset link to “Forgot your password?”", async () => {
    api.lookUpLink.mockRejectedValueOnce(new ApiError(410, "Link expired", "expired", "urn:parison:problem:link-expired"));
    open("/reset/late");
    expect(await screen.findByRole("heading", { level: 1, name: "This link does not open a password reset" })).toBeTruthy();
    expect(screen.getByText(/^This reset link has expired; a reset link works for an hour\. Ask for a new one with “Forgot your password\?”/)).toBeTruthy();
  });

  it("says why when the link was used while the form was open", async () => {
    api.lookUpLink.mockResolvedValueOnce({
      purpose: "RESET",
      user: { username: "gina", displayName: "Gina" },
      createdBy: null,
      expiresAt: "2026-11-27T13:00:00Z",
      methods: [],
    });
    api.redeemWithPassword.mockRejectedValueOnce(new ApiError(410, "Link used", "used", "urn:parison:problem:link-used"));
    open("/reset/twice");
    await userEvent.type(await screen.findByLabelText("New password"), "gina's brand new secret");
    await userEvent.click(screen.getByRole("button", { name: "Save and sign in" }));
    expect(await screen.findByText(/^This reset link was used already; a link works once\./)).toBeTruthy();
  });
});
