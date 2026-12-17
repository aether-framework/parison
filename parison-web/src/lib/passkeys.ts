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
 * The browser half of a passkey: whether the browser has them, creating one, using one, telling a canceled ceremony
 * from a failed one, and a name to suggest for a new passkey.
 *
 * @remarks
 * The ceremonies take and give the W3C JSON forms the server exchanges. Where the browser parses and serializes them
 * itself (`PublicKeyCredential.parseCreationOptionsFromJSON` and friends), it does; elsewhere the converters of
 * `webauthnJson.ts` stand in.
 *
 * @packageDocumentation
 */

import { creationOptionsFromJson, credentialToJson, requestOptionsFromJson, type CredentialLike } from "./webauthnJson.ts";

/** The JSON form of a credential the ceremonies give: a new one, or a signed challenge. */
export type PasskeyJson = RegistrationResponseJSON | AuthenticationResponseJSON;

/**
 * Tells whether the browser can create and use passkeys at all.
 *
 * @returns whether `PublicKeyCredential` and `navigator.credentials` exist
 */
export function passkeysSupported(): boolean {
  return typeof window !== "undefined" && typeof window.PublicKeyCredential === "function"
    && typeof navigator !== "undefined" && navigator.credentials !== undefined;
}

/**
 * Tells whether a ceremony ended because the person canceled it, closed the browser's dialog, or let it time out.
 *
 * @remarks
 * WebAuthn reports all three as `NotAllowedError` on purpose, so a page cannot tell whether a passkey exists; an
 * `AbortError` is a ceremony the page itself stopped. Neither is a failure to show as an error.
 *
 * @param error - what the ceremony threw
 * @returns whether it was canceled
 */
export function isCanceled(error: unknown): boolean {
  return typeof error === "object" && error !== null && "name" in error
    && (error.name === "NotAllowedError" || error.name === "AbortError");
}

/**
 * Serializes a credential the browser gave.
 *
 * @param credential - the credential
 * @returns its JSON form
 */
function toJson(credential: PublicKeyCredential): PasskeyJson {
  if (typeof credential.toJSON === "function") {
    return credential.toJSON();
  }
  return credentialToJson(credential as unknown as CredentialLike);
}

/**
 * Creates a passkey with the options the server sent.
 *
 * @param options - the creation options, in their JSON form
 * @returns the new credential, in its JSON form
 * @throws DOMException `NotAllowedError` when the person canceled; see {@link isCanceled}
 */
export async function createPasskey(options: PublicKeyCredentialCreationOptionsJSON): Promise<PasskeyJson> {
  const parse = typeof PublicKeyCredential.parseCreationOptionsFromJSON === "function"
    ? (json: PublicKeyCredentialCreationOptionsJSON) => PublicKeyCredential.parseCreationOptionsFromJSON(json)
    : creationOptionsFromJson;
  const credential = await navigator.credentials.create({ publicKey: parse(options) });
  if (credential === null) {
    throw new DOMException("No passkey was created", "NotAllowedError");
  }
  return toJson(credential as PublicKeyCredential);
}

/**
 * Signs a challenge of the server with a passkey.
 *
 * @param options - the request options, in their JSON form
 * @param signal - stops the ceremony
 * @returns the signed challenge, in its JSON form
 * @throws DOMException `NotAllowedError` when the person canceled; see {@link isCanceled}
 */
export async function signWithPasskey(options: PublicKeyCredentialRequestOptionsJSON, signal?: AbortSignal): Promise<PasskeyJson> {
  const parse = typeof PublicKeyCredential.parseRequestOptionsFromJSON === "function"
    ? (json: PublicKeyCredentialRequestOptionsJSON) => PublicKeyCredential.parseRequestOptionsFromJSON(json)
    : requestOptionsFromJson;
  const credential = await navigator.credentials.get({ publicKey: parse(options), ...(signal === undefined ? {} : { signal }) });
  if (credential === null) {
    throw new DOMException("No passkey was used", "NotAllowedError");
  }
  return toJson(credential as PublicKeyCredential);
}

/** Browsers by the token their user agent carries, in the order they are tested (Edge and Opera also say Chrome). */
const BROWSERS: readonly (readonly [RegExp, string])[] = [
  [/\bEdg(?:e|A|iOS)?\//, "Edge"],
  [/\b(?:OPR|Opera)\//, "Opera"],
  [/\bFirefox\/|\bFxiOS\//, "Firefox"],
  [/(?:\b|Headless)Chrome\/|\bCriOS\//, "Chrome"],
  [/\bSafari\//, "Safari"],
];

/** Systems by the token their user agent carries, in the order they are tested (Android also says Linux). */
const SYSTEMS: readonly (readonly [RegExp, string])[] = [
  [/\bAndroid\b/, "Android"],
  [/\b(?:iPhone|iPad|iPod)\b/, "iOS"],
  [/\bWindows\b/, "Windows"],
  [/\bCrOS\b/, "ChromeOS"],
  [/\bMac OS X\b|\bMacintosh\b/, "macOS"],
  [/\bLinux\b/, "Linux"],
];

/**
 * Names the browser and the system of a user agent, for the name a new passkey is suggested.
 *
 * @example
 * ```ts
 * deviceOf("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
 * // { browser: "Chrome", system: "Windows" }
 * ```
 *
 * @param userAgent - the user agent text
 * @returns the browser and the system, each `null` when the text does not name one
 */
export function deviceOf(userAgent: string): { browser: string | null; system: string | null } {
  const browser = BROWSERS.find(([pattern]) => pattern.test(userAgent))?.[1] ?? null;
  const system = SYSTEMS.find(([pattern]) => pattern.test(userAgent))?.[1] ?? null;
  return { browser, system };
}
