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
 * Signing in through providers: what an administrator sets up under Server, Sign-in, what a person connects under
 * Your account, and the addresses the browser goes to for both.
 *
 * @remarks
 * Every sign-in through a provider leaves the shell: the browser goes to the provider and comes back to a page of
 * the shell with the outcome in the query (see {@link readProviderReturn}). The functions here that start one
 * therefore answer with the address to go to, and the caller navigates the whole page there.
 *
 * @packageDocumentation
 */

import { ApiError, request } from "@/api/client";

/** The resource keys of this API, for `useResource` and `invalidate`. */
export const providerKeys = {
  /** The providers, as their administrator sees them. */
  all: "/api/v1/server/sign-in/providers",
  /**
   * One provider.
   *
   * @param key - the provider key
   * @returns the key of the resource
   */
  one: (key: string): string => `/api/v1/server/sign-in/providers/${encodeURIComponent(key)}`,
  /**
   * The last test sign-in of one provider.
   *
   * @param key - the provider key
   * @returns the key of the resource
   */
  test: (key: string): string => `/api/v1/server/sign-in/providers/${encodeURIComponent(key)}/test`,
  /** The provider accounts the signed-in person connected. */
  identities: "/api/v1/me/identities",
} as const;

/** The kinds of provider Parison talks to. */
export type ProviderType = "OIDC" | "ENTRA" | "DISCORD";

/** The kinds of provider, in the order the setup offers them. */
export const PROVIDER_TYPES: readonly ProviderType[] = ["OIDC", "ENTRA", "DISCORD"];

/** The addresses to paste into a provider; each is `null` while the server's public address is not set. */
export interface ProviderAddresses {
  /** The redirect address, also called callback or reply URL. */
  readonly redirectUri: string | null;
  /** The back-channel logout address; `null` for Discord, which has none. */
  readonly backChannelLogoutUri: string | null;
  /** The address to allow as the return after signing out. */
  readonly signOutReturnUri: string | null;
}

/** A sign-in provider as its administrator sees it; the client secret is never sent. */
export interface Provider {
  /** The fixed key; it names the provider in addresses and group mappings. */
  readonly key: string;
  /** The kind of provider. */
  readonly type: ProviderType;
  /** The text of the sign-in button, such as "Studio Keycloak". */
  readonly label: string;
  /** The name of the button's icon, such as `key`. */
  readonly icon: string;
  /** Whether people may sign in with it. */
  readonly enabled: boolean;
  /** The issuer for OpenID Connect, the authority for Entra ID, the base address for Discord. */
  readonly issuer: string;
  /** The client id Parison has at the provider. */
  readonly clientId: string;
  /** Whether a client secret is stored. */
  readonly secretSet: boolean;
  /** Entra ID: the tenant the sign-in goes to. */
  readonly tenant: string | null;
  /** Entra ID: the tenant ids whose people may sign in. */
  readonly allowedTenants: readonly string[];
  /** Discord: the server whose members may sign in. */
  readonly guildId: string | null;
  /** Discord: the role a member needs. */
  readonly requiredRole: string | null;
  /** Whether people without an account get one at their first sign-in. */
  readonly allowNewAccounts: boolean;
  /** The email domains whose people may sign in, verified addresses only; empty for any. */
  readonly allowedDomains: readonly string[];
  /** The group a person must be in. */
  readonly requiredGroup: string | null;
  /** The claim carrying the groups; `null` for the type's default. */
  readonly groupsClaim: string | null;
  /** Whether people leave this provider's teams when they lose the group. */
  readonly removeOnLoss: boolean;
  /** The group whose members administer the server. */
  readonly administratorGroup: string | null;
  /** Whether signing out of Parison also signs out of the provider. */
  readonly providerLogout: boolean;
  /** Whether the provider offers signing out. */
  readonly providerLogoutAvailable: boolean;
  /**
   * Whether the provider checks a second factor itself: its ID token must then show one (amr or acr) and Parison asks
   * for none; otherwise Parison asks for the person's own second factor after the provider's sign-in. Never for
   * Discord.
   */
  readonly checksSecondFactor: boolean;
  /** The amr or acr values that show a second factor; empty for the defaults. */
  readonly secondFactorValues: readonly string[];
  /** The addresses to paste into the provider. */
  readonly addresses: ProviderAddresses;
  /** How many accounts connected an account of this provider. */
  readonly connectedPeople: number;
  /** The version, sent back with a change. */
  readonly version: number;
  /** When it was last changed, ISO 8601. */
  readonly updatedAt: string;
}

/** A new sign-in provider; it starts turned off and admits only people who already have an account. */
export interface NewProvider {
  /** The kind of provider. */
  readonly type: ProviderType;
  /** The key: lowercase letters, digits, `.`, `_` and `-`, up to 64 characters; it cannot be changed. */
  readonly key: string;
  /** The button text; the type's name if absent. */
  readonly label?: string;
  /** The button's icon; the type's if absent. */
  readonly icon?: string;
  /** The issuer (OpenID Connect, required), the authority (Entra ID) or the base address (Discord). */
  readonly issuer?: string;
  /** The client id. */
  readonly clientId: string;
  /** The client secret; required for Entra ID and Discord. */
  readonly clientSecret?: string;
  /** Entra ID: a tenant id, a tenant domain, `organizations` or `common`. */
  readonly tenant?: string;
  /** Entra ID: the tenant ids whose people may sign in; required unless the tenant is an id. */
  readonly allowedTenants?: readonly string[];
  /** Discord: the server whose members may sign in. */
  readonly guildId?: string;
}

/** A change of a sign-in provider; absent values stay, an empty text removes an optional one. */
export interface ProviderChange {
  /** The version the change is based on. */
  readonly version: number;
  /** The button text. */
  readonly label?: string;
  /** The button's icon. */
  readonly icon?: string;
  /** Whether people may sign in with it. */
  readonly enabled?: boolean;
  /** The issuer, authority or base address; changing it reads the discovery document again. */
  readonly issuer?: string;
  /** The client id. */
  readonly clientId?: string;
  /** A new client secret. */
  readonly clientSecret?: string;
  /** Entra ID: the tenant. */
  readonly tenant?: string;
  /** Entra ID: the allowed tenant ids. */
  readonly allowedTenants?: readonly string[];
  /** Discord: the required server; empty removes it. */
  readonly guildId?: string;
  /** Discord: the required role; empty removes it. */
  readonly requiredRole?: string;
  /** Whether people without an account get one at their first sign-in; needs a condition. */
  readonly allowNewAccounts?: boolean;
  /** The allowed email domains; empty allows any. */
  readonly allowedDomains?: readonly string[];
  /** The required group; empty removes it. */
  readonly requiredGroup?: string;
  /** The claim carrying the groups; empty returns to the default. */
  readonly groupsClaim?: string;
  /** Whether people leave this provider's teams when they lose the group. */
  readonly removeOnLoss?: boolean;
  /** The group whose members administer the server; empty removes it. */
  readonly administratorGroup?: string;
  /** Whether signing out of Parison also signs out of the provider. */
  readonly providerLogout?: boolean;
  /** Whether the provider checks a second factor itself; not for Discord. */
  readonly checksSecondFactor?: boolean;
  /** The amr or acr values that show a second factor; empty returns to the defaults. */
  readonly secondFactorValues?: readonly string[];
}

/** What a real sign-in with the tested person would do. */
export type TestOutcome = "signs-in" | "creates-account" | "link-existing" | "unknown" | "not-allowed" | "disabled" | "removed";

/** What a test sign-in received; never a token. */
export interface ProviderTestResult {
  /** When it ended, ISO 8601. */
  readonly at: string;
  /** The display name of the administrator who tested. */
  readonly testedBy: string;
  /** Why it was refused, such as `failed`; `null` if the answer checked out. */
  readonly problem: string | null;
  /** What went wrong, in the server's words. */
  readonly message: string | null;
  /** The issuer that vouched. */
  readonly issuer: string | null;
  /** The provider's id of the person. */
  readonly subject: string | null;
  /** The address. */
  readonly email: string | null;
  /** Whether the provider said the address is verified; Entra ID never does. */
  readonly emailVerified: boolean;
  /** The person's name. */
  readonly name: string | null;
  /** The person's user name there. */
  readonly username: string | null;
  /** The groups, or Discord roles, the person is in. */
  readonly groups: readonly string[];
  /** Entra ID: the person's tenant. */
  readonly tenant: string | null;
  /** Discord: whether the person is in the required server. */
  readonly member: boolean;
  /** What a real sign-in would do. */
  readonly outcome: TestOutcome | null;
  /** The account it concerns. */
  readonly account: string | null;
  /** The first unmet condition. */
  readonly unmet: "domain" | "group" | "server" | "role" | null;
  /** Every claim, each value as text. */
  readonly claims: Readonly<Record<string, string>>;
}

/** A provider account the signed-in person connected. */
export interface OwnIdentity {
  /** The provider key. */
  readonly provider: string;
  /** The provider's button text. */
  readonly label: string;
  /** The provider's icon. */
  readonly icon: string;
  /** Whether the provider is turned on. */
  readonly enabled: boolean;
  /** How the person is called there, such as an address. */
  readonly name: string | null;
  /** When it was connected, ISO 8601. */
  readonly linkedAt: string;
  /** When the person last signed in with it, ISO 8601. */
  readonly lastSignInAt: string | null;
  /** Whether it is the only way the person signs in; it cannot be disconnected then. */
  readonly onlyWay: boolean;
  /**
   * Whether confirming who the person is can go through this provider: it is turned on, it is no Discord, and the
   * person has no password, authenticator app or passkey to confirm with instead.
   */
  readonly confirms: boolean;
}

/** A provider the signed-in person may connect. */
export interface AvailableProvider {
  /** The provider key. */
  readonly provider: string;
  /** The button text. */
  readonly label: string;
  /** The icon. */
  readonly icon: string;
}

/** The provider accounts the signed-in person connected, and the providers they may still connect. */
export interface OwnIdentities {
  /** The connected accounts, the oldest first. */
  readonly connected: readonly OwnIdentity[];
  /** The turned-on providers not connected yet. */
  readonly available: readonly AvailableProvider[];
}

/** Where to send the browser next. */
interface Started {
  /** The address. */
  readonly url: string;
}

/**
 * Names the address that starts a sign-in through a provider; the browser opens it as a whole page.
 *
 * @example
 * ```ts
 * window.location.assign(providerSignInUrl("keycloak")); // "/api/v1/sign-in/providers/keycloak"
 * ```
 *
 * @param key - the provider key
 * @returns the path
 */
export function providerSignInUrl(key: string): string {
  return `/api/v1/sign-in/providers/${encodeURIComponent(key)}`;
}

/**
 * Accepts an invitation by connecting a provider account.
 *
 * @param token - the invitation's token
 * @param provider - the provider key
 * @returns the address of the provider, to navigate to
 */
export async function joinWithProvider(token: string, provider: string): Promise<string> {
  return (await request<Started>("POST", "/api/v1/links/provider", { token, provider })).url;
}

/**
 * Lists the provider accounts the signed-in person connected and the providers they may still connect.
 *
 * @param signal - aborts the request
 * @returns the accounts and providers
 */
export function getOwnIdentities(signal?: AbortSignal): Promise<OwnIdentities> {
  return request("GET", providerKeys.identities, undefined, signal);
}

/**
 * Starts connecting an account of a provider; may need a fresh confirmation of who is at the keyboard.
 *
 * @param provider - the provider key
 * @param returnTo - the page of this server to come back to, such as `/account`; the server refuses anything else
 * @returns the address of the provider, to navigate to
 */
export async function connectIdentity(provider: string, returnTo?: string): Promise<string> {
  return (await request<Started>("POST", providerKeys.identities, { provider, returnTo })).url;
}

/**
 * Disconnects the account of a provider; refused while it is the only way the person signs in.
 *
 * @param provider - the provider key
 * @returns when it is disconnected
 */
export function disconnectIdentity(provider: string): Promise<void> {
  return request("DELETE", `${providerKeys.identities}/${encodeURIComponent(provider)}`);
}

/**
 * Starts confirming who is at the keyboard by signing in at a connected provider.
 *
 * @param provider - the provider key
 * @param returnTo - the page of this server to come back to with `confirmed=<key>`, such as the page whose action
 *   asked for the confirmation; `/account` when absent
 * @returns the address of the provider, to navigate to
 */
export async function confirmWithProvider(provider: string, returnTo?: string): Promise<string> {
  return (await request<Started>("POST", `${providerKeys.identities}/${encodeURIComponent(provider)}/confirm`, { returnTo })).url;
}

/**
 * Reads, once, the verified address of this browser's sign-in that came back with `link-existing`: the address
 * the provider sent, which an account here already has.
 *
 * @param provider - the provider key
 * @returns the address, or `null` when this browser has none for the provider
 */
export async function readMatchedAddress(provider: string): Promise<string | null> {
  try {
    return (await request<{ email: string }>("GET", `/api/v1/sign-in/providers/${encodeURIComponent(provider)}/matched`)).email;
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) {
      return null;
    }
    throw error;
  }
}

/**
 * Lists the sign-in providers, by button text.
 *
 * @param signal - aborts the request
 * @returns the providers
 */
export function getProviders(signal?: AbortSignal): Promise<Provider[]> {
  return request("GET", providerKeys.all, undefined, signal);
}

/**
 * Reads one sign-in provider.
 *
 * @param key - the provider key
 * @param signal - aborts the request
 * @returns the provider
 */
export function getProvider(key: string, signal?: AbortSignal): Promise<Provider> {
  return request("GET", providerKeys.one(key), undefined, signal);
}

/**
 * Tells the addresses a provider with this key and type will have.
 *
 * @param key - the key the provider will have
 * @param type - its kind
 * @param signal - aborts the request
 * @returns the addresses, each `null` while the public address is not set
 */
export function getProviderAddresses(key: string, type: ProviderType, signal?: AbortSignal): Promise<ProviderAddresses> {
  const query = new URLSearchParams({ key, type });
  return request("GET", `/api/v1/server/sign-in/addresses?${query.toString()}`, undefined, signal);
}

/**
 * Sets up a sign-in provider, turned off; for OpenID Connect the server reads the discovery document now.
 *
 * @param provider - the new provider
 * @returns the provider as stored
 */
export function createProvider(provider: NewProvider): Promise<Provider> {
  return request("POST", providerKeys.all, provider);
}

/**
 * Changes a sign-in provider.
 *
 * @param key - the provider key
 * @param change - the values to change and the version they are based on
 * @returns the provider after the change
 */
export function changeProvider(key: string, change: ProviderChange): Promise<Provider> {
  return request("PATCH", providerKeys.one(key), change);
}

/**
 * Removes a sign-in provider, its connected accounts and its group mappings.
 *
 * @param key - the provider key
 * @returns when it is removed
 */
export function deleteProvider(key: string): Promise<void> {
  return request("DELETE", providerKeys.one(key));
}

/**
 * Starts a test sign-in at a provider, turned on or not; nothing is signed in or connected.
 *
 * @param key - the provider key
 * @returns the address of the provider, to navigate to
 */
export async function startProviderTest(key: string): Promise<string> {
  return (await request<Started>("POST", `${providerKeys.one(key)}/test`)).url;
}

/**
 * Reads what the last test sign-in at a provider received, by any administrator; kept until the next test.
 *
 * @param key - the provider key
 * @param signal - aborts the request
 * @returns the result, or `null` when nobody has tested the provider yet
 */
export async function readProviderTest(key: string, signal?: AbortSignal): Promise<ProviderTestResult | null> {
  try {
    return await request<ProviderTestResult>("GET", providerKeys.test(key), undefined, signal);
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) {
      return null;
    }
    throw error;
  }
}

/** Why a sign-in through a provider came back refused; the codes never change. */
export const PROVIDER_PROBLEMS = [
  "unknown",
  "link-existing",
  "not-allowed",
  "disabled",
  "removed",
  "taken",
  "already",
  "mismatch",
  "failed",
  "canceled",
  "expired",
  "provider-off",
  "link",
  "second-factor",
  "not-fresh",
  "no-address",
] as const;

/** A reason a sign-in through a provider was refused. */
export type ProviderProblem = (typeof PROVIDER_PROBLEMS)[number];

/**
 * Names the reason of a refusal; a code this shell does not know counts as `failed`.
 *
 * @param code - the code the server sent, such as `not-allowed`
 * @returns the reason
 */
export function providerProblemOf(code: string): ProviderProblem {
  return (PROVIDER_PROBLEMS as readonly string[]).includes(code) ? (code as ProviderProblem) : "failed";
}

/** What the query of a page says about the sign-in through a provider that just came back to it. */
export interface ProviderReturn {
  /** The provider key, if the query names one. */
  readonly provider: string | null;
  /** Why it was refused; `null` when it was not, and `"failed"` for a reason this shell does not know. */
  readonly problem: ProviderProblem | null;
  /** The key of the provider just connected under Your account. */
  readonly connected: string | null;
  /** The key of the provider the person just confirmed who they are with. */
  readonly confirmed: string | null;
  /** Whether a test sign-in just ended. */
  readonly testDone: boolean;
}

/**
 * Reads the outcome of a sign-in through a provider from the query of the page it came back to.
 *
 * @example
 * ```ts
 * readProviderReturn("?provider=keycloak&problem=unknown");
 * // { provider: "keycloak", problem: "unknown", connected: null, confirmed: null, testDone: false }
 * ```
 *
 * @param search - the query, with or without its `?`
 * @returns what it says
 */
export function readProviderReturn(search: string): ProviderReturn {
  const query = new URLSearchParams(search);
  const named = (name: string): string | null => {
    const value = query.get(name);
    return value === null || value.trim() === "" ? null : value;
  };
  const problem = named("problem");
  return {
    provider: named("provider"),
    problem: problem === null ? null : providerProblemOf(problem),
    connected: named("connected"),
    confirmed: named("confirmed"),
    testDone: query.get("test") === "done",
  };
}

/**
 * Makes a key for a new provider from its button text: lowercase letters and digits joined by `-`, at most 64.
 *
 * @example
 * ```ts
 * keyFromLabel("Studio Keycloak"); // "studio-keycloak"
 * keyFromLabel("Über Entra");      // "uber-entra"
 * ```
 *
 * @param label - the button text
 * @returns the key, or an empty text when the label has no usable letter
 */
export function keyFromLabel(label: string): string {
  return label
    .normalize("NFKD")
    .replace(/[̀-ͯ]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 64)
    .replace(/-+$/g, "");
}

/** The rule a provider key follows, the same the server checks. */
export const PROVIDER_KEY = /^[a-z0-9._-]{1,64}$/;
