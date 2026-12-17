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
 * Second factors and passkeys: the second step of a sign-in, a setup the server requires, the own authenticator app,
 * passkeys and recovery codes, confirming who is at the keyboard, and an administrator removing a person's second
 * factor.
 *
 * @remarks
 * Passkey ceremonies exchange the W3C JSON forms of WebAuthn: the server sends options with base64url strings, and
 * the browser sends back what `PublicKeyCredential.toJSON()` gives. Turning them into the browser's objects is the
 * job of `@/lib/passkeys`; this file only carries them.
 *
 * @packageDocumentation
 */

import { ApiError, request, requestWithStatus } from "@/api/client";
import type { User } from "@/api/types";

/** The resource keys of this API, for `useResource` and `invalidate`. */
export const securityKeys = {
  /** How the signed-in person signs in, and what the server requires of them. */
  me: "/api/v1/me/security",
} as const;

/** The problem type of a sensitive action the server only takes after the person confirmed who they are. */
export const CONFIRM_IDENTITY = "urn:parison:problem:confirm-identity";

/**
 * Tells whether a refusal asks the person to confirm who they are first.
 *
 * @param error - what a request threw
 * @returns whether it is a `403` of the problem type {@link CONFIRM_IDENTITY}
 */
export function asksToConfirm(error: unknown): boolean {
  return error instanceof ApiError && error.status === 403 && error.type === CONFIRM_IDENTITY;
}

/** A factor a person can show in the second step of a sign-in. */
export type StepMethod = "TOTP" | "PASSKEY" | "RECOVERY_CODE";

/** A sign-in that waits for a second step. */
export interface SignInStep {
  /** `SECOND_FACTOR` asks for a factor the person has; `SET_UP_SECOND_FACTOR` asks them to set one up first. */
  readonly step: "SECOND_FACTOR" | "SET_UP_SECOND_FACTOR";
  /** For `SECOND_FACTOR`, the factors the person has; for a setup, what may be set up (`TOTP`, `PASSKEY`). */
  readonly methods: readonly StepMethod[];
  /** The login name of the person signing in. */
  readonly username: string;
  /** The name of the person signing in. */
  readonly displayName: string;
  /** When the step stops working, ISO 8601; after it the sign-in starts over. */
  readonly expiresAt: string;
}

/** What setting up an authenticator app needs: the shared secret, as text and as a link for the app. */
export interface TotpSetup {
  /** The secret in Base32, without spaces. */
  readonly secret: string;
  /** The `otpauth://totp/…` link that carries the secret, the account and the issuer. */
  readonly uri: string;
}

/** A passkey of the signed-in person. */
export interface Passkey {
  /** The credential id, base64url. */
  readonly id: string;
  /** The name the person gave it. */
  readonly label: string;
  /** When it was added, ISO 8601, `null` if unknown. */
  readonly createdAt: string | null;
  /** When it was last used to sign in, ISO 8601, `null` if never. */
  readonly lastUsedAt: string | null;
}

/** How the signed-in person signs in, and what the server requires of them. */
export interface Security {
  /** Whether the account has a password. */
  readonly password: boolean;
  /** The authenticator app. */
  readonly totp: {
    /** Whether it is turned on. */
    readonly enabled: boolean;
    /** Since when, ISO 8601, `null` when it is off. */
    readonly since: string | null;
  };
  /** The recovery codes. */
  readonly recoveryCodes: {
    /** How many still work. */
    readonly left: number;
    /** How many were made; `0` when none were made. */
    readonly total: number;
    /** When they were made, ISO 8601, `null` when none were made. */
    readonly createdAt: string | null;
  };
  /** The passkeys, oldest first. */
  readonly passkeys: readonly Passkey[];
  /** Whether passkeys can be added; `false` while the server has no public address. */
  readonly passkeysAvailable: boolean;
  /** Whether the server requires a second factor of this person. */
  readonly required: boolean;
  /** The deadline to set one up while the grace period runs, ISO 8601, else `null`. */
  readonly due: string | null;
  /**
   * The button texts of the turned-on sign-in providers the account connected; signing in through them is protected
   * by the provider's own sign-in.
   */
  readonly providers: readonly string[];
}

/** A finished setup of a second factor during sign-in. */
export interface Enrolled {
  /** The person, now signed in. */
  readonly user: User;
  /** The recovery codes, shown once; `null` when none were made. */
  readonly recoveryCodes: readonly string[] | null;
}

/** The JSON form of a credential, as `PublicKeyCredential.toJSON()` gives it: a new one, or a signed challenge. */
export type CredentialJson = RegistrationResponseJSON | AuthenticationResponseJSON;

/** What the sign-in answered: the person when it is done, or the step it waits for. */
export type SignInAnswer = { readonly kind: "user"; readonly user: User } | { readonly kind: "step"; readonly step: SignInStep };

/**
 * Reads a sign-in answer: `202` carries a step, every other success the person.
 *
 * @param answer - the status and body of the answer
 * @returns what the answer means
 */
function signInAnswer(answer: { status: number; body: User | SignInStep }): SignInAnswer {
  return answer.status === 202 ? { kind: "step", step: answer.body as SignInStep } : { kind: "user", user: answer.body as User };
}

/**
 * Signs in with a login name and a password.
 *
 * @param username - the login name
 * @param password - the password
 * @returns the person, or the second step the sign-in waits for
 * @throws {@link ApiError} with `401` for a wrong name or password, `429` while sign-ins are throttled
 */
export async function signIn(username: string, password: string): Promise<SignInAnswer> {
  return signInAnswer(await requestWithStatus<User | SignInStep>("POST", "/api/v1/session", { username, password }));
}

/**
 * Reads the session: the person, or the step a sign-in waits for.
 *
 * @param signal - aborts the request
 * @returns what the session holds
 * @throws {@link ApiError} with `401` when nobody is signed in or signing in
 */
export async function readSession(signal?: AbortSignal): Promise<SignInAnswer> {
  return signInAnswer(await requestWithStatus<User | SignInStep>("GET", "/api/v1/session", undefined, signal));
}

/**
 * Finishes the second step with a code from the authenticator app.
 *
 * @param code - the six digits
 * @returns the person, signed in
 * @throws {@link ApiError} with `401` for a wrong code, `410` when the step expired, `429` while throttled
 */
export function stepWithCode(code: string): Promise<User> {
  return request("POST", "/api/v1/session/totp", { code });
}

/**
 * Finishes the second step with a recovery code, which stops working with it.
 *
 * @param code - the code, with or without its dash, in any case
 * @returns the person, signed in
 * @throws {@link ApiError} with `401` for a wrong code, `410` when the step expired, `429` while throttled
 */
export function stepWithRecoveryCode(code: string): Promise<User> {
  return request("POST", "/api/v1/session/recovery-code", { code });
}

/**
 * Asks for the options of a passkey sign-in: only the pending person's passkeys during a step, any passkey without
 * one.
 *
 * @returns the request options, in their JSON form
 */
export function passkeySignInOptions(): Promise<PublicKeyCredentialRequestOptionsJSON> {
  return request("POST", "/api/v1/session/passkey/options");
}

/**
 * Signs in, or finishes the second step, with a passkey.
 *
 * @param credential - the assertion, in its JSON form
 * @returns the person, signed in
 * @throws {@link ApiError} with `401` when the server does not accept the passkey
 */
export function signInWithPasskey(credential: CredentialJson): Promise<User> {
  return request("POST", "/api/v1/session/passkey", credential);
}

/**
 * Starts setting up an authenticator app during a sign-in that requires one.
 *
 * @returns the secret
 */
export function stepTotpSetup(): Promise<TotpSetup> {
  return request("POST", "/api/v1/session/setup/totp");
}

/**
 * Finishes setting up an authenticator app during sign-in with a code it shows.
 *
 * @param code - the six digits
 * @returns the person, signed in, and the recovery codes
 */
export function confirmStepTotp(code: string): Promise<Enrolled> {
  return request("POST", "/api/v1/session/setup/totp/confirm", { code });
}

/**
 * Asks for the options of a new passkey during a sign-in that requires a second factor.
 *
 * @returns the creation options, in their JSON form
 */
export function stepPasskeyOptions(): Promise<PublicKeyCredentialCreationOptionsJSON> {
  return request("POST", "/api/v1/session/setup/passkey/options");
}

/**
 * Saves a new passkey during a sign-in that requires a second factor.
 *
 * @param label - the name the person gave it
 * @param credential - the new credential, in its JSON form
 * @returns the person, signed in, and the recovery codes
 */
export function saveStepPasskey(label: string, credential: CredentialJson): Promise<Enrolled> {
  return request("POST", "/api/v1/session/setup/passkey", { label, credential });
}

/**
 * Confirms who is at the keyboard with the password or an authenticator code, for the sensitive actions that follow.
 *
 * @param proof - the password, or the code
 * @returns when the server accepted it
 * @throws {@link ApiError} with `401` when it is wrong
 */
export function confirmIdentity(proof: { password: string } | { code: string }): Promise<void> {
  return request("POST", "/api/v1/session/confirm", proof);
}

/**
 * Asks for the options of confirming who is at the keyboard with a passkey.
 *
 * @returns the request options, in their JSON form
 */
export function confirmPasskeyOptions(): Promise<PublicKeyCredentialRequestOptionsJSON> {
  return request("POST", "/api/v1/session/confirm/passkey/options");
}

/**
 * Confirms who is at the keyboard with a passkey.
 *
 * @param credential - the assertion, in its JSON form
 * @returns when the server accepted it
 */
export function confirmWithPasskey(credential: CredentialJson): Promise<void> {
  return request("POST", "/api/v1/session/confirm/passkey", credential);
}

/**
 * Reads how the signed-in person signs in.
 *
 * @param signal - aborts the request
 * @returns the person's factors and what the server requires
 */
export function getSecurity(signal?: AbortSignal): Promise<Security> {
  return request("GET", securityKeys.me, undefined, signal);
}

/**
 * Starts setting up an authenticator app; nothing is turned on until a code confirms it.
 *
 * @returns a new secret
 */
export function startTotpSetup(): Promise<TotpSetup> {
  return request("POST", "/api/v1/me/totp/setup");
}

/**
 * Turns the authenticator app on with a code it shows.
 *
 * @param code - the six digits
 * @returns the recovery codes made with it, `null` when the person already had some
 * @throws {@link ApiError} with `422` for a wrong code
 */
export function enableTotp(code: string): Promise<{ recoveryCodes: readonly string[] | null }> {
  return request("POST", "/api/v1/me/totp", { code });
}

/**
 * Gives an account that signs in with a passkey or a provider its first password.
 *
 * @param newPassword - the password
 * @returns the recovery codes made with it, `null` when none were made
 * @throws {@link ApiError} with `403` to confirm who is at the keyboard, `409` when the account has a password, `422`
 *   when the password breaks a rule
 */
export function setFirstPassword(newPassword: string): Promise<{ recoveryCodes: readonly string[] | null }> {
  return request("POST", "/api/v1/me/password", { newPassword });
}

/**
 * Turns the authenticator app off.
 *
 * @returns when it is off
 * @throws {@link ApiError} with `403` to confirm who is at the keyboard, `409` when it is the last second factor the
 *   server requires
 */
export function disableTotp(): Promise<void> {
  return request("DELETE", "/api/v1/me/totp");
}

/**
 * Makes ten new recovery codes; the old ones stop working.
 *
 * @returns the new codes, shown once
 * @throws {@link ApiError} with `403` to confirm who is at the keyboard, `409` without a second factor
 */
export function regenerateRecoveryCodes(): Promise<{ recoveryCodes: readonly string[] }> {
  return request("POST", "/api/v1/me/recovery-codes");
}

/**
 * Asks for the options of a new passkey of the signed-in person.
 *
 * @returns the creation options, in their JSON form
 * @throws {@link ApiError} with `409` while passkeys are not available
 */
export function passkeyOptions(): Promise<PublicKeyCredentialCreationOptionsJSON> {
  return request("POST", "/api/v1/me/passkeys/options");
}

/**
 * Saves a new passkey of the signed-in person.
 *
 * @param label - the name the person gave it
 * @param credential - the new credential, in its JSON form
 * @returns the passkey, and the recovery codes when it was the first second factor
 */
export function addPasskey(label: string, credential: CredentialJson): Promise<{ passkey: Passkey; recoveryCodes: readonly string[] | null }> {
  return request("POST", "/api/v1/me/passkeys", { label, credential });
}

/**
 * Renames a passkey.
 *
 * @param id - the credential id
 * @param label - the new name
 * @returns the passkey after the change
 */
export function renamePasskey(id: string, label: string): Promise<Passkey> {
  return request("PATCH", `/api/v1/me/passkeys/${encodeURIComponent(id)}`, { label });
}

/**
 * Removes a passkey.
 *
 * @param id - the credential id
 * @returns when it is removed
 * @throws {@link ApiError} with `403` to confirm who is at the keyboard, `409` when it is the last way to sign in or
 *   the last second factor the server requires
 */
export function removePasskey(id: string): Promise<void> {
  return request("DELETE", `/api/v1/me/passkeys/${encodeURIComponent(id)}`);
}

/**
 * Asks for the options of a passkey that a newcomer sets up through an invitation link.
 *
 * @param token - the last part of the link
 * @returns the creation options, in their JSON form
 */
export function joinPasskeyOptions(token: string): Promise<PublicKeyCredentialCreationOptionsJSON> {
  return request("POST", "/api/v1/links/passkey/options", { token });
}

/**
 * Accepts an invitation with a new passkey; the browser is signed in after it.
 *
 * @param token - the last part of the link
 * @param label - the name the person gave the passkey
 * @param credential - the new credential, in its JSON form
 * @returns the person, signed in
 */
export function joinWithPasskey(token: string, label: string, credential: CredentialJson): Promise<User> {
  return request("POST", "/api/v1/links/passkey", { token, label, credential });
}

/**
 * Removes a person's authenticator app, recovery codes and passkeys, for someone who lost them.
 *
 * @param username - the person's login name
 * @returns when they are removed
 * @throws {@link ApiError} with `403` to confirm who is at the keyboard, `404` for an unknown person, `409` for the
 *   own account
 */
export function removeSecondFactor(username: string): Promise<void> {
  return request("DELETE", `/api/v1/users/${encodeURIComponent(username)}/second-factor`);
}
