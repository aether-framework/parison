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
 * Tests of the login screen: one heading, one action, the help that opens in place, and the forgotten password.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { LoginScreen } from "@/routes/account/AccountScreens";

const admin = vi.hoisted(() => ({
  methods: [] as { kind: string; id: string; label: string; icon?: string | null }[],
  logIn: vi.fn<(username: string, password: string) => Promise<"user" | "step">>(() => Promise.resolve("user")),
  leaveFor: vi.fn<(url: string) => void>(),
  resetByEmail: false,
  forgotPassword: vi.fn<(login: string, language: string) => Promise<void>>(() => Promise.resolve()),
  readMatchedAddress: vi.fn<(provider: string) => Promise<string | null>>(),
}));

vi.mock("@/api/providers", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/providers")>()),
  readMatchedAddress: admin.readMatchedAddress,
}));

vi.mock("@/api/admin", () => ({
  adminKeys: { signIn: "/api/v1/sign-in" },
  getSignInOptions: () => Promise.resolve({ methods: admin.methods, resetByEmail: admin.resetByEmail }),
  forgotPassword: admin.forgotPassword,
}));

vi.mock("@/session/session", () => ({
  useSession: () => ({ state: { kind: "anonymous" }, logIn: admin.logIn }),
}));

vi.mock("@/routes/providers/parts", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/routes/providers/parts")>()),
  leaveFor: admin.leaveFor,
}));

afterEach(() => {
  cleanup();
  admin.methods = [];
  admin.readMatchedAddress.mockReset();
  admin.readMatchedAddress.mockResolvedValue(null);
  invalidate("/api/v1/sign-in");
});

/** The turned-on provider of the tests. */
const KEYCLOAK = { kind: "PROVIDER", id: "keycloak", label: "Studio Keycloak", icon: "key" };

describe("LoginScreen", () => {
  it("names the product in the heading and the action in the button", () => {
    render(
      <MemoryRouter>
        <LoginScreen />
      </MemoryRouter>,
    );
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe("Sign in to Parison");
    expect(screen.getAllByRole("button", { name: "Sign in" })).toHaveLength(1);
  });

  it("puts the legal links after the form, outside the card", () => {
    render(
      <MemoryRouter>
        <LoginScreen />
      </MemoryRouter>,
    );
    const links = screen.getByRole("navigation", { name: "Legal information" });
    const submit = screen.getByRole("button", { name: "Sign in" });
    const help = screen.getByRole("button", { name: "Can't sign in?" });
    for (const before of [submit, help]) {
      expect(before.compareDocumentPosition(links) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    }
    expect(links.closest("main")).toBeNull();
  });

  it("keeps the help closed until it is asked for, then opens it in place", async () => {
    render(
      <MemoryRouter>
        <LoginScreen />
      </MemoryRouter>,
    );
    const toggle = screen.getByRole("button", { name: "Can't sign in?" });
    expect(toggle.getAttribute("aria-expanded")).toBe("false");
    expect(screen.queryByText(/No account yet/)).toBeNull();

    await userEvent.click(toggle);
    expect(toggle.getAttribute("aria-expanded")).toBe("true");
    expect(screen.getByText(/No account yet/).closest("[hidden]")).toBeNull();
  });

  it("says to ask an administrator for a reset link when the server sends no email", async () => {
    admin.resetByEmail = false;
    invalidate("/api/v1/sign-in");
    render(
      <MemoryRouter>
        <LoginScreen />
      </MemoryRouter>,
    );
    await userEvent.click(screen.getByRole("button", { name: "Forgot your password?" }));
    expect(await screen.findByText(/Ask an administrator of this server for a reset link/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Send the link" })).toBeNull();
  });

  it("emails a reset link by login name and answers the same whatever the name", async () => {
    admin.resetByEmail = true;
    admin.forgotPassword.mockClear();
    invalidate("/api/v1/sign-in");
    render(
      <MemoryRouter>
        <LoginScreen />
      </MemoryRouter>,
    );
    await userEvent.click(screen.getByRole("button", { name: "Forgot your password?" }));
    await userEvent.type(await screen.findByLabelText("Login name or email"), " aiko ");
    await userEvent.click(screen.getByRole("button", { name: "Send the link" }));
    expect(admin.forgotPassword).toHaveBeenCalledWith("aiko", "en");
    expect((await screen.findByRole("status")).textContent).toMatch(/^If an account with an email address matches/);
  });

  it("puts a button per provider above the password and sends the whole page to the provider", async () => {
    admin.methods = [{ kind: "PASSWORD", id: "PASSWORD", label: "Password" }, KEYCLOAK];
    render(
      <MemoryRouter>
        <LoginScreen />
      </MemoryRouter>,
    );
    const button = await screen.findByRole("button", { name: "Sign in with Studio Keycloak" });
    expect(screen.getByText("or with your password")).toBeTruthy();
    expect(button.compareDocumentPosition(screen.getByLabelText("Login name")) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getAllByRole("button", { name: "Sign in" })).toHaveLength(1);
    await userEvent.click(button);
    expect(admin.leaveFor).toHaveBeenCalledWith("/api/v1/sign-in/providers/keycloak");
    expect(screen.getByRole("button", { name: "Opening Studio Keycloak…" })).toBeTruthy();
  });

  it("says why the provider sign-in was refused, naming the provider", async () => {
    admin.methods = [KEYCLOAK];
    render(
      <MemoryRouter initialEntries={["/login?provider=keycloak&problem=not-allowed"]}>
        <LoginScreen />
      </MemoryRouter>,
    );
    expect((await screen.findByRole("alert")).textContent).toMatch(/^Studio Keycloak signed you in, but this server only lets in people/);
  });

  it("takes a person whose address belongs to an account to Your account to connect the provider after the password", async () => {
    admin.methods = [KEYCLOAK];
    render(
      <MemoryRouter initialEntries={["/login?provider=keycloak&problem=link-existing"]}>
        <Routes>
          <Route path="/login" element={<LoginScreen />} />
          <Route path="/account" element={<AccountProbe />} />
        </Routes>
      </MemoryRouter>,
    );
    expect((await screen.findByRole("status")).textContent).toMatch(/^Your email address is already used by an account here/);
    await userEvent.type(screen.getByLabelText("Login name"), "aiko");
    await userEvent.type(screen.getByLabelText("Password"), "aiko's long secret");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(admin.logIn).toHaveBeenCalledWith("aiko", "aiko's long secret");
    expect((await screen.findByTestId("account")).textContent).toBe("?connect=keycloak");
  });

  it("continues an agent's sign-in after the password by opening the authorization request as a whole page", async () => {
    admin.leaveFor.mockClear();
    const authorize = "/oauth2/authorize?response_type=code&client_id=abc&state=s1";
    render(
      <MemoryRouter initialEntries={[`/login?next=${encodeURIComponent(authorize)}`]}>
        <LoginScreen />
      </MemoryRouter>,
    );
    await userEvent.type(screen.getByLabelText("Login name"), "aiko");
    await userEvent.type(screen.getByLabelText("Password"), "aiko's long secret");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(admin.leaveFor).toHaveBeenCalledWith(authorize);
    expect(admin.leaveFor).toHaveBeenCalledTimes(1);
  });

  it("carries an agent's sign-in through a provider's sign-in", async () => {
    admin.methods = [KEYCLOAK];
    admin.leaveFor.mockClear();
    const authorize = "/oauth2/authorize?response_type=code&client_id=abc&state=s1";
    render(
      <MemoryRouter initialEntries={[`/login?next=${encodeURIComponent(authorize)}`]}>
        <LoginScreen />
      </MemoryRouter>,
    );
    await userEvent.click(await screen.findByRole("button", { name: "Sign in with Studio Keycloak" }));
    expect(admin.leaveFor).toHaveBeenCalledWith(`/api/v1/sign-in/providers/keycloak?next=${encodeURIComponent(authorize)}`);
  });

  it("never follows a next that leads off the server", async () => {
    admin.leaveFor.mockClear();
    render(
      <MemoryRouter initialEntries={[`/login?next=${encodeURIComponent("https://evil.example/oauth2/authorize")}`]}>
        <Routes>
          <Route path="/login" element={<LoginScreen />} />
          <Route path="/" element={<p data-testid="start">start</p>} />
        </Routes>
      </MemoryRouter>,
    );
    await userEvent.type(screen.getByLabelText("Login name"), "aiko");
    await userEvent.type(screen.getByLabelText("Password"), "aiko's long secret");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(await screen.findByTestId("start")).toBeTruthy();
    expect(admin.leaveFor).not.toHaveBeenCalled();
  });

  it("names the matched address to the person whose browser the provider just vouched for, read once", async () => {
    admin.methods = [KEYCLOAK];
    admin.readMatchedAddress.mockResolvedValue("aiko@studio.example");
    render(
      <MemoryRouter initialEntries={["/login?provider=keycloak&problem=link-existing&n=1"]}>
        <LoginScreen />
      </MemoryRouter>,
    );
    expect(await screen.findByText(/says your verified email address is aiko@studio.example, and an account here already has it/)).toBeTruthy();
    expect(admin.readMatchedAddress).toHaveBeenCalledTimes(1);
    expect(admin.readMatchedAddress).toHaveBeenCalledWith("keycloak");
  });

  it("asks for no address after any other refusal", async () => {
    admin.methods = [KEYCLOAK];
    render(
      <MemoryRouter initialEntries={["/login?provider=keycloak&problem=not-allowed"]}>
        <LoginScreen />
      </MemoryRouter>,
    );
    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(admin.readMatchedAddress).not.toHaveBeenCalled();
  });
});

/**
 * Shows the query Your account was opened with.
 *
 * @returns the probe
 */
function AccountProbe(): ReactElement {
  return <p data-testid="account">{useLocation().search}</p>;
}
