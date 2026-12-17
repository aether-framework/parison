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
 * Tests of the Sign-in place of the Server area: the list of ways to sign in, adding a provider, the conditions of who
 * may use it, the administrator group, the test result and removing a provider; of the helpers they share; and of
 * signing out through a provider.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Building2, Gamepad2, KeyRound, LogIn } from "lucide-react";
import type { ReactElement } from "react";
import { createMemoryRouter, Link, MemoryRouter, Route, RouterProvider, Routes, useLocation } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { Person, SignInMethod } from "@/api/admin";
import { ApiError } from "@/api/client";
import { keyFromLabel, providerProblemOf, readProviderReturn, type NewProvider, type Provider, type ProviderChange, type ProviderTestResult } from "@/api/providers";
import { logOut } from "@/api/parison";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { providerIcon } from "@/lib/providerIcons";
import { confirmWays } from "@/routes/account/security/ConfirmIdentity";
import { linesOf, NO_CONNECTION, SeenGroups, sharedTenant } from "@/routes/server/signIn/fields";
import { newProviderOf, NewProviderScreen } from "@/routes/server/signIn/NewProvider";
import { guarded, ProviderScreen } from "@/routes/server/signIn/ProviderDetail";
import { TestResultView } from "@/routes/server/signIn/ProviderTest";
import { SignInScreen } from "@/routes/server/signIn/SignInPlace";

const api = vi.hoisted(() => ({
  providers: [] as Provider[],
  people: [] as Person[],
  addresses: { redirectUri: null, backChannelLogoutUri: null, signOutReturnUri: null } as {
    redirectUri: string | null;
    backChannelLogoutUri: string | null;
    signOutReturnUri: string | null;
  },
  createProvider: vi.fn<(provider: NewProvider) => Promise<Provider>>(),
  changeProvider: vi.fn<(key: string, change: ProviderChange) => Promise<Provider>>(),
  deleteProvider: vi.fn<(key: string) => Promise<void>>(() => Promise.resolve()),
  changeServerSettings: vi.fn<(change: unknown) => Promise<unknown>>(() => Promise.resolve({})),
  lastTest: null as ProviderTestResult | null,
  publicUrl: null as string | null,
}));

vi.mock("@/api/providers", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/providers")>()),
  getProviders: () => Promise.resolve(api.providers),
  getProvider: async (key: string) => {
    const found = api.providers.find((provider) => provider.key === key);
    if (found === undefined) {
      const { ApiError } = await import("@/api/client");
      throw new ApiError(404, "Not Found", null);
    }
    return found;
  },
  getProviderAddresses: () => Promise.resolve(api.addresses),
  createProvider: api.createProvider,
  changeProvider: api.changeProvider,
  deleteProvider: api.deleteProvider,
  readProviderTest: () => Promise.resolve(api.lastTest),
}));

vi.mock("@/api/admin", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/admin")>()),
  getServerSettings: () => Promise.resolve({ publicUrl: api.publicUrl, email: null, localLogin: "EVERYONE", secondFactor: { requiredFor: "NOBODY", gracePeriodHours: 48 } }),
  changeServerSettings: api.changeServerSettings,
  getPeople: () => Promise.resolve(api.people),
}));

vi.mock("@/api/organizations", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/organizations")>()),
  getOrganizations: () => Promise.resolve([]),
}));

beforeEach(() => {
  clearResources();
  window.sessionStorage.clear();
  api.people = [];
  api.createProvider.mockReset();
  api.changeProvider.mockReset();
  api.deleteProvider.mockClear();
  api.changeServerSettings.mockClear();
  api.lastTest = null;
  api.publicUrl = null;
});

afterEach(cleanup);

/**
 * Builds a provider as the server answers it.
 *
 * @param change - what differs from a fresh, turned-off OpenID Connect provider
 * @returns the provider
 */
function provider(change: Partial<Provider> = {}): Provider {
  return {
    key: "keycloak",
    type: "OIDC",
    label: "Studio Keycloak",
    icon: "key",
    enabled: false,
    issuer: "https://id.example.com/realms/studio",
    clientId: "parison",
    secretSet: true,
    tenant: null,
    allowedTenants: [],
    guildId: null,
    requiredRole: null,
    allowNewAccounts: false,
    allowedDomains: [],
    requiredGroup: null,
    groupsClaim: null,
    removeOnLoss: false,
    administratorGroup: null,
    providerLogout: false,
    providerLogoutAvailable: true,
    checksSecondFactor: false,
    secondFactorValues: [],
    addresses: {
      redirectUri: "https://parison.example.com/api/v1/sign-in/providers/keycloak/callback",
      backChannelLogoutUri: "https://parison.example.com/api/v1/sign-in/providers/keycloak/back-channel-logout",
      signOutReturnUri: "https://parison.example.com/login",
    },
    connectedPeople: 0,
    version: 3,
    updatedAt: "2026-11-27T10:00:00Z",
    ...change,
  };
}

/**
 * Shows where the page went.
 *
 * @returns the probe
 */
function Where(): ReactElement {
  const location = useLocation();
  return <output data-testid="where">{location.pathname + location.search}</output>;
}

/**
 * Renders the Sign-in place's routes at a path.
 *
 * @param path - the path
 */
function open(path: string): void {
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/server/sign-in" element={<SignInScreen />} />
        <Route path="/server/sign-in/new" element={<NewProviderScreen />} />
        <Route path="/server/sign-in/:key" element={<ProviderScreen />} />
      </Routes>
      <Where />
    </MemoryRouter>,
  );
}

describe("the helpers of signing in through providers", () => {
  it("reads the return of a provider from the query, and a reason it does not know as failed", () => {
    expect(readProviderReturn("?provider=keycloak&problem=unknown")).toEqual({
      provider: "keycloak", problem: "unknown", connected: null, confirmed: null, testDone: false,
    });
    expect(readProviderReturn("?provider=keycloak&test=done").testDone).toBe(true);
    expect(readProviderReturn("?problem=something-new").problem).toBe("failed");
    expect(providerProblemOf("provider-off")).toBe("provider-off");
  });

  it("makes a key from a button text", () => {
    expect(keyFromLabel("Studio Keycloak")).toBe("studio-keycloak");
    expect(keyFromLabel("Über Entra!")).toBe("uber-entra");
    expect(keyFromLabel("スタジオ")).toBe("");
    expect(keyFromLabel("a".repeat(70)).length).toBe(64);
  });

  it("draws the chosen icon, and the generic sign-in icon for a name it does not know", () => {
    expect(providerIcon("key")).toBe(KeyRound);
    expect(providerIcon("building")).toBe(Building2);
    expect(providerIcon("gamepad")).toBe(Gamepad2);
    expect(providerIcon("rocket")).toBe(LogIn);
    expect(providerIcon(null)).toBe(LogIn);
    expect(providerIcon("constructor")).toBe(LogIn);
  });

  it("reads lists typed one per line or with commas", () => {
    expect(linesOf(" studio.example\n, art.example\n\nstudio.example ")).toEqual(["studio.example", "art.example"]);
    expect(linesOf("")).toEqual([]);
  });

  it("offers the groups a test showed as buttons that fill a field, and nothing without groups", async () => {
    const picked = vi.fn<(group: string) => void>();
    const { container } = render(<SeenGroups groups={[]} value="" onPick={picked} />);
    expect(container.textContent).toBe("");
    cleanup();
    render(<SeenGroups groups={["artists", "translators"]} value="artists" onPick={picked} />);
    expect(screen.getByRole("button", { name: "artists" }).getAttribute("aria-pressed")).toBe("true");
    await userEvent.click(screen.getByRole("button", { name: "translators" }));
    expect(picked).toHaveBeenCalledWith("translators");
  });

  it("knows which Entra ID tenants let in people of several organizations", () => {
    expect(sharedTenant(" Organizations ")).toBe(true);
    expect(sharedTenant("common")).toBe(true);
    expect(sharedTenant("contoso.onmicrosoft.com")).toBe(false);
  });

  it("lets people without an account in only with a condition", () => {
    const oidc = { type: "OIDC" as const, allowedTenants: [] };
    expect(guarded(oidc, { domains: [], group: "", guild: "" })).toBe(false);
    expect(guarded(oidc, { domains: ["studio.example"], group: "", guild: "" })).toBe(true);
    expect(guarded(oidc, { domains: [], group: "artists", guild: "" })).toBe(true);
    expect(guarded({ type: "DISCORD", allowedTenants: [] }, { domains: [], group: "", guild: "123" })).toBe(true);
    expect(guarded({ type: "ENTRA", allowedTenants: ["t1"] }, { domains: [], group: "", guild: "" })).toBe(true);
  });

  it("builds the request of a new provider and leaves out what is empty", () => {
    expect(newProviderOf("OIDC", "keycloak", " ", { ...NO_CONNECTION, issuer: " https://id.example.com ", clientId: " parison " }))
      .toEqual({ type: "OIDC", key: "keycloak", clientId: "parison", issuer: "https://id.example.com" });
    expect(newProviderOf("ENTRA", "entra", "Microsoft", { ...NO_CONNECTION, clientId: "c", clientSecret: "s", tenant: "organizations", allowedTenants: "t1\nt2" }))
      .toEqual({ type: "ENTRA", key: "entra", label: "Microsoft", clientId: "c", clientSecret: "s", tenant: "organizations", allowedTenants: ["t1", "t2"] });
  });

  it("offers a connected provider to confirm who is at the keyboard, after the password", () => {
    const security = { password: true, totp: { enabled: true, since: null }, passkeys: [] };
    expect(confirmWays(security, true, ["keycloak"])).toEqual(["password", "provider:keycloak", "code"]);
    expect(confirmWays({ ...security, password: false, totp: { enabled: false, since: null } }, true, ["keycloak"])).toEqual(["provider:keycloak"]);
  });
});

describe("signing out", () => {
  it("returns the provider's sign-out address when the server names one, and nothing otherwise", async () => {
    const answers = [
      new Response(JSON.stringify({ providerLogoutUrl: "https://id.example.com/logout?id_token_hint=t" }), { status: 200, headers: { "Content-Type": "application/json" } }),
      new Response(null, { status: 204 }),
    ];
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(answers.shift())));
    try {
      expect(await logOut()).toBe("https://id.example.com/logout?id_token_hint=t");
      expect(await logOut()).toBeNull();
    } finally {
      vi.unstubAllGlobals();
    }
  });
});

describe("SignInScreen", () => {
  it("lists the password and each provider with its kind, whether it is on and how many connected it", async () => {
    api.providers = [provider({ enabled: true, connectedPeople: 4 }), provider({ key: "discord", type: "DISCORD", label: "Community", icon: "gamepad" })];
    open("/server/sign-in");
    const keycloak = await screen.findByRole("link", { name: /Studio Keycloak/ });
    expect(keycloak.textContent).toContain("OpenID Connect");
    expect(keycloak.textContent).toContain("4 people connected");
    expect(keycloak.textContent).toContain("On");
    expect(screen.getByRole("link", { name: /Community/ }).textContent).toContain("Turned off");
    expect(screen.getByText("Password")).toBeTruthy();
    expect(screen.getAllByRole("link", { name: "Add a sign-in method" })).toHaveLength(1);
  });

  it("lists passkeys, which need the public address first", async () => {
    open("/server/sign-in");
    expect(await screen.findByText("A passkey belongs to the server's address, so passkeys need the public address first.")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Set the public address" }).getAttribute("href")).toBe("/server/settings");
    cleanup();
    clearResources();
    api.publicUrl = "https://parison.example.com";
    open("/server/sign-in");
    expect(await screen.findByText(/Everyone adds their own under Your account/)).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Set the public address" })).toBeNull();
  });

  it("lets the administrator require providers instead of passwords", async () => {
    api.providers = [];
    open("/server/sign-in");
    const rule = await screen.findByRole("checkbox", { name: "People who connected a provider must sign in with it" });
    await userEvent.click(rule);
    const question = await screen.findByRole("alertdialog");
    expect(within(question).getByText(/their password stops working on the sign-in page/)).toBeTruthy();
    expect(document.activeElement?.textContent).toBe("Cancel");
    await userEvent.click(within(question).getByRole("button", { name: "Cancel" }));
    expect(api.changeServerSettings).not.toHaveBeenCalled();

    await userEvent.click(rule);
    await userEvent.click(within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Require the provider" }));
    expect(api.changeServerSettings).toHaveBeenCalledWith({ localLogin: "NOT_FOR_PROVIDER_ACCOUNTS" });
  });

  it("names the people the provider rule takes a password or passkey from before it is turned on", async () => {
    api.providers = [];
    const method = (kind: SignInMethod["kind"]): SignInMethod => ({ kind, id: kind === "PROVIDER" ? "keycloak" : kind, label: kind });
    const someone = (username: string, displayName: string, methods: SignInMethod[], extra: Partial<Person> = {}): Person => ({
      username, displayName, email: null, administrator: false, state: "ACTIVE", createdAt: "2026-10-01T10:00:00Z", lastSignInAt: null,
      version: 0, signInMethods: methods, secondFactor: false, invitation: null, projects: [], throughGroups: [], ...extra,
    });
    api.people = [
      someone("lena", "Lena", [method("PASSWORD"), method("PROVIDER")]),
      someone("ben", "Ben", [method("PASSKEY"), method("PROVIDER")]),
      someone("only", "Only Provider", [method("PROVIDER")]),
      someone("pw", "Only Password", [method("PASSWORD")]),
      someone("root", "Root", [method("PASSWORD"), method("PROVIDER")], { administrator: true }),
      someone("gone", "Gone", [method("PASSWORD"), method("PROVIDER")], { state: "DISABLED" }),
    ];
    open("/server/sign-in");
    await userEvent.click(await screen.findByRole("checkbox", { name: "People who connected a provider must sign in with it" }));
    const question = await screen.findByRole("alertdialog");
    expect(await within(question).findByText(/This affects 2 users: Ben and Lena\.$/u)).toBeTruthy();
  });

  it("passes a returning test on to the provider's page", async () => {
    api.providers = [provider()];
    open("/server/sign-in?provider=keycloak&test=done&problem=canceled");
    await waitFor(() => expect(screen.getByTestId("where").textContent)
      .toBe("/server/sign-in/keycloak?provider=keycloak&test=done&problem=canceled"));
  });
});

describe("NewProviderScreen", () => {
  it("says to set the public address first when the server has none", async () => {
    api.addresses = { redirectUri: null, backChannelLogoutUri: null, signOutReturnUri: null };
    open("/server/sign-in/new");
    await userEvent.click(screen.getByRole("radio", { name: /Microsoft Entra ID/ }));
    expect(await screen.findByText(/which is not set/)).toBeTruthy();
    expect(screen.getByRole("link", { name: "Open Server settings" })).toBeTruthy();
  });

  it("walks from the kind to the addresses to the connection, then saves and opens the provider", async () => {
    api.addresses = {
      redirectUri: "https://parison.example.com/api/v1/sign-in/providers/studio-keycloak/callback",
      backChannelLogoutUri: "https://parison.example.com/api/v1/sign-in/providers/studio-keycloak/back-channel-logout",
      signOutReturnUri: "https://parison.example.com/login",
    };
    api.createProvider.mockResolvedValueOnce(provider({ key: "studio-keycloak" }));
    open("/server/sign-in/new");
    expect(screen.queryByLabelText("Button text")).toBeNull();
    await userEvent.click(screen.getByRole("radio", { name: /OpenID Connect/ }));
    await userEvent.type(screen.getByLabelText("Button text"), "Studio Keycloak");
    expect(screen.getByText("studio-keycloak", { selector: "code" })).toBeTruthy();
    expect(screen.queryByLabelText("Address name")).toBeNull();
    expect(await screen.findByText(api.addresses.redirectUri ?? "")).toBeTruthy();
    const save = screen.getByRole("button", { name: "Save, turned off" });
    expect(save.hasAttribute("disabled")).toBe(true);
    await userEvent.type(screen.getByLabelText("Issuer"), "https://id.example.com/realms/studio");
    await userEvent.type(screen.getByLabelText("Client id"), "parison");
    await userEvent.type(screen.getByLabelText("Client secret"), "s3cret");
    await userEvent.click(save);
    expect(api.createProvider).toHaveBeenCalledWith({
      type: "OIDC", key: "studio-keycloak", label: "Studio Keycloak", issuer: "https://id.example.com/realms/studio", clientId: "parison", clientSecret: "s3cret",
    });
    const where = await screen.findByTestId("where");
    await waitFor(() => expect(where.textContent).toBe("/server/sign-in/studio-keycloak"));
  });

  it("asks before Cancel leaves typed values, and opens the saved provider without asking", async () => {
    api.addresses = { redirectUri: null, backChannelLogoutUri: null, signOutReturnUri: null };
    api.createProvider.mockResolvedValueOnce(provider({ key: "discord", type: "DISCORD", label: "Discord" }));
    const router = createMemoryRouter([
      { path: "/server/sign-in", element: <p>The sign-in methods</p> },
      { path: "/server/sign-in/new", element: <NewProviderScreen /> },
      { path: "/server/sign-in/:key", element: <p>The provider</p> },
    ], { initialEntries: ["/server/sign-in/new"] });
    render(<RouterProvider router={router} />);
    await userEvent.click(screen.getByRole("radio", { name: /Discord/ }));
    await userEvent.type(screen.getByLabelText("Client id"), "1234");
    await userEvent.click(screen.getByRole("button", { name: "Cancel" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Your changes to the new sign-in method are not saved and will be lost.")).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Stay" }));
    expect(router.state.location.pathname).toBe("/server/sign-in/new");

    await userEvent.type(screen.getByLabelText("Client secret"), "s3cret");
    await userEvent.click(screen.getByRole("button", { name: "Save, turned off" }));
    expect(await screen.findByText("The provider")).toBeTruthy();
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });
});

describe("ProviderScreen", () => {
  it("makes testing the primary action of an untested provider, and turns it on after saying who gets in", async () => {
    api.providers = [provider()];
    api.changeProvider.mockImplementationOnce(() => {
      api.providers = [provider({ enabled: true, version: 4 })];
      return Promise.resolve(provider({ enabled: true, version: 4 }));
    });
    open("/server/sign-in/keycloak");
    const turnOn = await screen.findByRole("button", { name: "Turn on" });
    expect(turnOn.className).not.toContain("bg-primary");
    expect(screen.getByRole("button", { name: "Test sign-in" }).className).toContain("bg-primary");
    await userEvent.click(turnOn);
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText(/People who already have an account here can use it/)).toBeTruthy();
    expect(within(dialog).getByText("Nobody has tested it yet.")).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Turn on" }));
    expect(api.changeProvider).toHaveBeenCalledWith("keycloak", { version: 3, enabled: true });
    expect(await screen.findByRole("button", { name: "Turn off" })).toBeTruthy();
  });

  it("explains the condition before letting people without an account in, and saves it with one", async () => {
    api.providers = [provider()];
    api.changeProvider.mockResolvedValueOnce(provider({ allowNewAccounts: true, allowedDomains: ["studio.example"], version: 4 }));
    open("/server/sign-in/keycloak");
    await userEvent.click(await screen.findByRole("radio", { name: /Also people without an account/ }));
    expect(screen.getByText(/Before people without an account may sign in, name who/)).toBeTruthy();
    const save = screen.getByRole("button", { name: "Save who may use it" });
    expect(save.hasAttribute("disabled")).toBe(true);
    await userEvent.type(screen.getByLabelText("Email domains"), "studio.example");
    expect(screen.queryByText(/Before people without an account may sign in/)).toBeNull();
    await userEvent.click(save);
    expect(api.changeProvider).toHaveBeenCalledWith("keycloak", { version: 3, allowNewAccounts: true, allowedDomains: ["studio.example"], requiredGroup: "" });
  });

  it("puts the administrator group behind its own switch, a warning and a confirmation", async () => {
    api.providers = [provider()];
    api.changeProvider.mockResolvedValueOnce(provider({ administratorGroup: "parison-admins", version: 4 }));
    open("/server/sign-in/keycloak");
    expect(await screen.findByRole("heading", { name: "Groups and teams" })).toBeTruthy();
    expect(screen.queryByLabelText("Administrator group")).toBeNull();
    await userEvent.click(screen.getByRole("checkbox", { name: "Let a group administer this server" }));
    expect(screen.getByText(/controls this server: people, settings, sign-in and every project/)).toBeTruthy();
    const save = screen.getByRole("button", { name: "Save groups" });
    expect(save.hasAttribute("disabled")).toBe(true);
    expect(save.getAttribute("aria-describedby")).not.toBeNull();
    expect(document.getElementById(save.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Name the administrator group first.");
    await userEvent.type(screen.getByLabelText("Administrator group"), "parison-admins");
    await userEvent.click(save);
    const dialog = await screen.findByRole("alertdialog");
    expect(api.changeProvider).not.toHaveBeenCalled();
    await userEvent.click(within(dialog).getByRole("button", { name: "Make them administrators" }));
    expect(api.changeProvider).toHaveBeenCalledWith("keycloak", {
      version: 3, groupsClaim: "", removeOnLoss: false, administratorGroup: "parison-admins",
    });
  });

  it("keeps signing out in its own section, and says why it cannot sign out at a provider without an address", async () => {
    api.providers = [provider()];
    api.changeProvider.mockResolvedValueOnce(provider({ providerLogout: true, version: 4 }));
    open("/server/sign-in/keycloak");
    expect(await screen.findByRole("heading", { name: "Signing out" })).toBeTruthy();
    await userEvent.click(screen.getByRole("checkbox", { name: "Also sign out of Studio Keycloak" }));
    await userEvent.click(screen.getByRole("button", { name: "Save signing out" }));
    expect(api.changeProvider).toHaveBeenCalledWith("keycloak", { version: 3, providerLogout: true });
    cleanup();
    clearResources();
    api.providers = [provider({ key: "discord", type: "DISCORD", label: "Discord", providerLogoutAvailable: false })];
    open("/server/sign-in/discord");
    expect(await screen.findByText("Discord names no sign-out address, so signing out of Parison cannot sign people out there too.")).toBeTruthy();
    expect(screen.getByText(/Discord does not tell Parison when someone signs out there/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Save signing out" })).toBeNull();
  });

  it("lets the provider check the second factor itself, with the values that show it, but never Discord", async () => {
    api.providers = [provider()];
    api.changeProvider.mockResolvedValueOnce(provider({ checksSecondFactor: true, secondFactorValues: ["urn:loa:2"], version: 4 }));
    open("/server/sign-in/keycloak");
    expect(await screen.findByRole("heading", { name: "Second factor" })).toBeTruthy();
    expect(screen.getByText(/Parison asks for the person's own second factor/)).toBeTruthy();
    await userEvent.click(screen.getByRole("checkbox", { name: "Studio Keycloak checks a second factor itself" }));
    await userEvent.type(screen.getByLabelText("Values that show it"), "urn:loa:2");
    await userEvent.click(screen.getByRole("button", { name: "Save second factor" }));
    expect(api.changeProvider).toHaveBeenCalledWith("keycloak", { version: 3, checksSecondFactor: true, secondFactorValues: ["urn:loa:2"] });
    cleanup();
    clearResources();
    api.providers = [provider({ key: "discord", type: "DISCORD", label: "Discord", providerLogoutAvailable: false })];
    open("/server/sign-in/discord");
    expect(await screen.findByText(/Discord never tells whether it checked a second factor/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Save second factor" })).toBeNull();
  });

  it("marks a section with changes, names why a save cannot run, and asks before leaving with changes", async () => {
    api.providers = [provider()];
    const router = createMemoryRouter([
      { path: "/server/sign-in/:key", element: <><ProviderScreen /><Link to="/server/people">People</Link></> },
      { path: "/server/people", element: <p>The people</p> },
    ], { initialEntries: ["/server/sign-in/keycloak"] });
    render(<RouterProvider router={router} />);
    const text = await screen.findByLabelText("Button text");
    expect(screen.queryByText("Unsaved changes")).toBeNull();
    await userEvent.clear(text);
    const save = screen.getByRole("button", { name: "Save the button" });
    expect(save.hasAttribute("disabled")).toBe(true);
    expect(document.getElementById(save.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Type the button's text first.");
    await userEvent.type(text, "Studio sign-in");
    expect(save.hasAttribute("disabled")).toBe(false);
    expect(screen.getByText("Unsaved changes")).toBeTruthy();

    await userEvent.click(screen.getByRole("link", { name: "People" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Your changes to Button are not saved and will be lost.")).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Stay" }));
    expect(router.state.location.pathname).toBe("/server/sign-in/keycloak");
    await userEvent.click(screen.getByRole("link", { name: "People" }));
    await userEvent.click(within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Leave without saving" }));
    expect(await screen.findByText("The people")).toBeTruthy();
  });

  it("keeps what is typed in one section when another one is saved", async () => {
    api.providers = [provider()];
    api.changeProvider.mockImplementation((_, { version, label }) => {
      api.providers = [provider({ label: label ?? "", version: version + 1 })];
      return Promise.resolve(api.providers[0] as Provider);
    });
    open("/server/sign-in/keycloak");
    const group = await screen.findByLabelText("Required group");
    await userEvent.type(group, "designers");
    await userEvent.type(screen.getByLabelText("Groups claim"), "roles");
    const text = screen.getByLabelText("Button text");
    await userEvent.clear(text);
    await userEvent.type(text, "Studio sign-in");
    await userEvent.click(screen.getByRole("button", { name: "Save the button" }));
    await waitFor(() => expect(api.changeProvider).toHaveBeenCalledWith("keycloak", { version: 3, label: "Studio sign-in", icon: "key" }));
    await waitFor(() => expect(screen.getAllByText("Unsaved changes")).toHaveLength(2));
    expect((screen.getByLabelText("Required group") as HTMLInputElement).value).toBe("designers");
    expect((screen.getByLabelText("Groups claim") as HTMLInputElement).value).toBe("roles");
    expect((screen.getByLabelText("Button text") as HTMLInputElement).value).toBe("Studio sign-in");
  });

  it("keeps everything typed when someone else changes the provider, shows their values elsewhere, and saves again", async () => {
    api.providers = [provider()];
    open("/server/sign-in/keycloak");
    await userEvent.type(await screen.findByLabelText("Required group"), "designers");
    const secret = document.querySelector<HTMLInputElement>("input[type=password]") as HTMLInputElement;
    await userEvent.type(secret, "new-secret");
    // Someone else renames the button; the save meets their version first.
    api.providers = [provider({ label: "House login", version: 4 })];
    api.changeProvider.mockRejectedValueOnce(new ApiError(409, "Conflict", null));
    await userEvent.click(screen.getByRole("button", { name: "Save who may use it" }));
    await waitFor(() => expect((screen.getByLabelText("Button text") as HTMLInputElement).value).toBe("House login"));
    expect((screen.getByLabelText("Required group") as HTMLInputElement).value).toBe("designers");
    expect(secret.isConnected && secret.value).toBe("new-secret");
    expect(screen.getByRole("alert")).toBeTruthy();
    // A secret is never written to the browser's storage.
    expect(JSON.stringify({ ...window.sessionStorage })).not.toContain("new-secret");
    api.changeProvider.mockResolvedValueOnce(provider({ label: "House login", requiredGroup: "designers", version: 5 }));
    await userEvent.click(screen.getByRole("button", { name: "Save who may use it" }));
    await waitFor(() => expect(api.changeProvider).toHaveBeenLastCalledWith("keycloak", expect.objectContaining({ version: 4, requiredGroup: "designers" })));
    await waitFor(() => expect(screen.getAllByText("Unsaved changes")).toHaveLength(1));
  });

  it("shows what a colleague saved in the same field before a second save can replace it, and never a secret", async () => {
    api.providers = [provider()];
    open("/server/sign-in/keycloak");
    await userEvent.type(await screen.findByLabelText("Required group"), "designers");
    const secret = document.querySelector<HTMLInputElement>("input[type=password]") as HTMLInputElement;
    await userEvent.type(secret, "my-secret");
    expect(screen.queryByText(/Someone else/)).toBeNull();
    api.providers = [provider({ requiredGroup: "operators", version: 4 })];
    api.changeProvider.mockRejectedValueOnce(new ApiError(409, "Conflict", null));
    await userEvent.click(screen.getByRole("button", { name: "Save the connection" }));
    const notice = await screen.findByText(/saved this meanwhile: operators/);
    expect(notice.getAttribute("role")).toBe("status");
    expect(screen.getByText(/client secret may have been changed as well/).getAttribute("role")).toBe("status");
    expect(document.body.textContent).not.toContain("my-secret");
    expect((screen.getByLabelText("Required group") as HTMLInputElement).value).toBe("designers");
  });

  it("shows what a colleague saved while the page was reloaded, before the next save can replace it", async () => {
    api.providers = [provider()];
    open("/server/sign-in/keycloak");
    await userEvent.type(await screen.findByLabelText("Required group"), "designers");
    cleanup();
    clearResources();
    api.providers = [provider({ requiredGroup: "operators", version: 4 })];
    open("/server/sign-in/keycloak");
    expect(((await screen.findByLabelText("Required group")) as HTMLInputElement).value).toBe("designers");
    expect(await screen.findByText(/saved this meanwhile: operators/)).toBeTruthy();
  });

  it("warns about a secret typed before a colleague's change was met in another section", async () => {
    api.providers = [provider()];
    open("/server/sign-in/keycloak");
    await userEvent.type(await screen.findByLabelText("Required group"), "designers");
    await userEvent.type(document.querySelector<HTMLInputElement>("input[type=password]") as HTMLInputElement, "my-secret");
    api.providers = [provider({ requiredGroup: "operators", version: 4 })];
    api.changeProvider.mockRejectedValueOnce(new ApiError(409, "Conflict", null));
    await userEvent.click(screen.getByRole("button", { name: "Save who may use it" }));
    expect(await screen.findByText(/client secret may have been changed as well/)).toBeTruthy();
    expect(document.body.textContent).not.toContain("my-secret");
  });

  it("keeps everything typed on the page when someone else removed the provider, and says so", async () => {
    api.providers = [provider()];
    open("/server/sign-in/keycloak");
    await userEvent.type(await screen.findByLabelText("Required group"), "designers");
    api.providers = [];
    api.changeProvider.mockRejectedValueOnce(new ApiError(404, "Not Found", null));
    await userEvent.click(screen.getByRole("button", { name: "Save who may use it" }));
    expect((await screen.findByRole("alert")).textContent).toContain("removed this sign-in method");
    expect((screen.getByLabelText("Required group") as HTMLInputElement).value).toBe("designers");
  });

  it("shows the provider's last test, by whoever ran it, when the page opens", async () => {
    api.providers = [provider()];
    api.lastTest = {
      at: new Date().toISOString(), testedBy: "Aiko", problem: null, message: null, issuer: null, subject: "kai", email: null,
      emailVerified: false, name: "Kai", username: null, groups: [], tenant: null, member: false, outcome: "unknown",
      account: null, unmet: null, claims: {},
    };
    open("/server/sign-in/keycloak");
    expect(await screen.findByText(/^Aiko tested it /)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Test again" })).toBeTruthy();
  });

  it("removes the provider after saying what is lost", async () => {
    api.providers = [provider({ connectedPeople: 2 })];
    open("/server/sign-in/keycloak");
    await userEvent.click(await screen.findByRole("button", { name: "Remove this sign-in method" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText(/2 people lose this way to sign in/)).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Remove" }));
    expect(api.deleteProvider).toHaveBeenCalledWith("keycloak");
    // The page leaves once the removal has gone through, so wait for the address to change.
    await waitFor(() => expect(screen.getByTestId("where").textContent).toBe("/server/sign-in"));
  });

  it("says when there is no such provider", async () => {
    api.providers = [];
    open("/server/sign-in/gone");
    expect((await screen.findByRole("alert")).textContent).toContain("There is no such sign-in method.");
  });
});

describe("TestResultView", () => {
  /**
   * Builds a test result.
   *
   * @param change - what differs from a verified person in two groups who would sign in
   * @returns the result
   */
  function result(change: Partial<ProviderTestResult> = {}): ProviderTestResult {
    return {
      at: new Date().toISOString(),
      testedBy: "Erik",
      problem: null,
      message: null,
      issuer: "https://id.example.com/realms/studio",
      subject: "aiko-0001",
      email: "aiko@studio.example",
      emailVerified: true,
      name: "Aiko Tanaka",
      username: "aiko",
      groups: ["artists", "translators"],
      tenant: null,
      member: false,
      outcome: "signs-in",
      account: "aiko",
      unmet: null,
      claims: { sub: "aiko-0001", email_verified: "true" },
      ...change,
    };
  }

  it("leads with what a real sign-in would do, then the person, with a verified address and the groups", () => {
    render(<TestResultView provider={provider()} result={result()} />);
    expect(screen.getByText("A real sign-in would sign in aiko.")).toBeTruthy();
    expect(screen.getByText("Verified")).toBeTruthy();
    expect(screen.getByText("artists")).toBeTruthy();
    expect(screen.getByText("translators")).toBeTruthy();
  });

  it("marks an unverified address and names the unmet condition", () => {
    render(<TestResultView provider={provider()} result={result({ emailVerified: false, outcome: "not-allowed", unmet: "group" })} />);
    expect(screen.getByText("Not verified")).toBeTruthy();
    expect(screen.getByText("A real sign-in would be refused: the person is not in the required group.")).toBeTruthy();
  });

  it("keeps the machine ids and the claims under Details", () => {
    render(<TestResultView provider={provider()} result={result()} />);
    const details = screen.getByText("Details").closest("details");
    expect(details?.open).toBe(false);
    expect(within(details as HTMLElement).getByText("aiko-0001", { selector: "code" })).toBeTruthy();
  });

  it("says why a test was refused", () => {
    render(<TestResultView provider={provider()} result={result({ problem: "failed", message: "The token's signature does not check out", outcome: null })} />);
    expect(screen.getByRole("heading", { name: "The test did not go through" })).toBeTruthy();
    expect(screen.getByRole("alert").textContent).toMatch(/^The answer of Studio Keycloak did not check out/);
  });
});
