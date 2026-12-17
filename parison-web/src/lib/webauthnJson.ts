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
 * The JSON forms of WebAuthn for browsers that lack `PublicKeyCredential.parseCreationOptionsFromJSON`,
 * `parseRequestOptionsFromJSON` and `toJSON()`: base64url text to bytes and back, the options the server sends into
 * the objects `navigator.credentials` takes, and the credential it gives into what the server reads.
 *
 * @remarks
 * Base64url here is RFC 4648 section 5 without padding, as WebAuthn uses it. Decoding accepts padding and rejects
 * every character outside the alphabet, so a damaged option fails loudly instead of producing a wrong challenge.
 * Nothing in this file touches `navigator`, which keeps it testable outside a browser.
 *
 * @packageDocumentation
 */

/** The base64url alphabet, in the order of the values it encodes. */
const ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

/** The value of each base64url character, `-1` for a character outside the alphabet. */
const VALUES: readonly number[] = (() => {
  const values = new Array<number>(128).fill(-1);
  for (let index = 0; index < ALPHABET.length; index += 1) {
    values[ALPHABET.charCodeAt(index)] = index;
  }
  return values;
})();

/**
 * Encodes bytes as base64url without padding.
 *
 * @example
 * ```ts
 * toBase64url(new Uint8Array([0xfb, 0xff])); // "-_8"
 * ```
 *
 * @param bytes - the bytes
 * @returns the text
 */
export function toBase64url(bytes: ArrayBuffer | ArrayBufferView): string {
  const view = bytes instanceof ArrayBuffer ? new Uint8Array(bytes) : new Uint8Array(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let text = "";
  for (let index = 0; index < view.length; index += 3) {
    const a = view[index] ?? 0;
    const b = view[index + 1] ?? 0;
    const c = view[index + 2] ?? 0;
    const triple = (a << 16) | (b << 8) | c;
    const left = view.length - index;
    text += ALPHABET[(triple >> 18) & 63] ?? "";
    text += ALPHABET[(triple >> 12) & 63] ?? "";
    if (left > 1) {
      text += ALPHABET[(triple >> 6) & 63] ?? "";
    }
    if (left > 2) {
      text += ALPHABET[triple & 63] ?? "";
    }
  }
  return text;
}

/**
 * Decodes base64url text, with or without padding, into bytes.
 *
 * @param text - the text
 * @returns the bytes, in a buffer of their own
 * @throws Error if the text has a character outside the base64url alphabet or a length no encoding produces
 */
export function fromBase64url(text: string): ArrayBuffer {
  const body = text.replace(/=+$/, "");
  if (body.length % 4 === 1) {
    throw new Error(`Not base64url: a length of ${String(text.length)} characters`);
  }
  const bytes = new Uint8Array(Math.floor((body.length * 3) / 4));
  let bits = 0;
  let collected = 0;
  let written = 0;
  for (let index = 0; index < body.length; index += 1) {
    const code = body.charCodeAt(index);
    const value = code < 128 ? (VALUES[code] ?? -1) : -1;
    if (value < 0) {
      throw new Error(`Not base64url: the character at ${String(index)}`);
    }
    bits = ((bits << 6) | value) & 0xffffff;
    collected += 6;
    if (collected >= 8) {
      collected -= 8;
      bytes[written] = (bits >> collected) & 0xff;
      written += 1;
    }
  }
  return bytes.buffer;
}

/**
 * Turns a credential descriptor from its JSON form into the browser's form.
 *
 * @param descriptor - the descriptor with a base64url id
 * @returns the descriptor with the id as bytes
 */
function descriptorFromJson(descriptor: PublicKeyCredentialDescriptorJSON): PublicKeyCredentialDescriptor {
  return {
    id: fromBase64url(descriptor.id),
    type: descriptor.type as PublicKeyCredentialType,
    ...(descriptor.transports === undefined ? {} : { transports: descriptor.transports as AuthenticatorTransport[] }),
  };
}

/**
 * Turns the creation options the server sent into what `navigator.credentials.create` takes, as
 * `PublicKeyCredential.parseCreationOptionsFromJSON` does.
 *
 * @param json - the options with base64url strings
 * @returns the options with bytes for the challenge, the user id and the excluded credentials
 * @throws Error if one of those strings is not base64url
 */
export function creationOptionsFromJson(json: PublicKeyCredentialCreationOptionsJSON): PublicKeyCredentialCreationOptions {
  const { challenge, user, excludeCredentials, attestation, extensions, ...rest } = json;
  return {
    ...rest,
    challenge: fromBase64url(challenge),
    user: { ...user, id: fromBase64url(user.id) },
    ...(excludeCredentials === undefined ? {} : { excludeCredentials: excludeCredentials.map(descriptorFromJson) }),
    ...(attestation === undefined ? {} : { attestation: attestation as AttestationConveyancePreference }),
    ...(extensions === undefined ? {} : { extensions: extensions as AuthenticationExtensionsClientInputs }),
  };
}

/**
 * Turns the request options the server sent into what `navigator.credentials.get` takes, as
 * `PublicKeyCredential.parseRequestOptionsFromJSON` does.
 *
 * @param json - the options with base64url strings
 * @returns the options with bytes for the challenge and the allowed credentials
 * @throws Error if one of those strings is not base64url
 */
export function requestOptionsFromJson(json: PublicKeyCredentialRequestOptionsJSON): PublicKeyCredentialRequestOptions {
  const { challenge, allowCredentials, userVerification, extensions, ...rest } = json;
  return {
    ...rest,
    challenge: fromBase64url(challenge),
    ...(allowCredentials === undefined ? {} : { allowCredentials: allowCredentials.map(descriptorFromJson) }),
    ...(userVerification === undefined ? {} : { userVerification: userVerification as UserVerificationRequirement }),
    ...(extensions === undefined ? {} : { extensions: extensions as AuthenticationExtensionsClientInputs }),
  };
}

/** What a new credential answers, as far as its JSON form needs it. */
export interface AttestationLike {
  /** The client data the authenticator signed. */
  readonly clientDataJSON: ArrayBuffer;
  /** The attestation object with the new public key. */
  readonly attestationObject: ArrayBuffer;
  /** The authenticator data, where the browser offers it. */
  readonly getAuthenticatorData?: () => ArrayBuffer;
  /** The public key in SubjectPublicKeyInfo form, where the browser offers it and knows the algorithm. */
  readonly getPublicKey?: () => ArrayBuffer | null;
  /** The COSE algorithm of the public key, where the browser offers it. */
  readonly getPublicKeyAlgorithm?: () => number;
  /** How the authenticator can be reached, where the browser offers it. */
  readonly getTransports?: () => string[];
}

/** What a signed challenge answers. */
export interface AssertionLike {
  /** The client data the authenticator signed. */
  readonly clientDataJSON: ArrayBuffer;
  /** The authenticator data. */
  readonly authenticatorData: ArrayBuffer;
  /** The signature over the authenticator data and the hash of the client data. */
  readonly signature: ArrayBuffer;
  /** The user handle of a discoverable credential, `null` without one. */
  readonly userHandle: ArrayBuffer | null;
}

/** A credential as `navigator.credentials` gives it, as far as its JSON form needs it. */
export interface CredentialLike {
  /** The credential id, base64url. */
  readonly id: string;
  /** The credential id as bytes. */
  readonly rawId: ArrayBuffer;
  /** Always `public-key`. */
  readonly type: string;
  /** `platform` or `cross-platform`, `null` when the browser does not say. */
  readonly authenticatorAttachment: string | null;
  /** What the authenticator answered. */
  readonly response: AttestationLike | AssertionLike;
  /**
   * Reads the results of the extensions that were asked for.
   *
   * @returns the results by extension
   */
  getClientExtensionResults(): AuthenticationExtensionsClientOutputs;
}

/**
 * Turns a credential into the JSON form the server reads, as `PublicKeyCredential.toJSON()` does.
 *
 * @param credential - a new credential or a signed challenge
 * @returns the JSON form with base64url strings
 */
export function credentialToJson(credential: CredentialLike): RegistrationResponseJSON | AuthenticationResponseJSON {
  const { response } = credential;
  const common = {
    id: credential.id,
    rawId: toBase64url(credential.rawId),
    type: credential.type,
    clientExtensionResults: credential.getClientExtensionResults() as AuthenticationExtensionsClientOutputsJSON,
    ...(credential.authenticatorAttachment === null ? {} : { authenticatorAttachment: credential.authenticatorAttachment }),
  };
  if ("attestationObject" in response) {
    const publicKey = response.getPublicKey?.() ?? null;
    return {
      ...common,
      response: {
        clientDataJSON: toBase64url(response.clientDataJSON),
        attestationObject: toBase64url(response.attestationObject),
        authenticatorData: response.getAuthenticatorData === undefined ? "" : toBase64url(response.getAuthenticatorData()),
        ...(publicKey === null ? {} : { publicKey: toBase64url(publicKey) }),
        publicKeyAlgorithm: response.getPublicKeyAlgorithm?.() ?? 0,
        transports: response.getTransports?.() ?? [],
      },
    };
  }
  return {
    ...common,
    response: {
      clientDataJSON: toBase64url(response.clientDataJSON),
      authenticatorData: toBase64url(response.authenticatorData),
      signature: toBase64url(response.signature),
      ...(response.userHandle === null ? {} : { userHandle: toBase64url(response.userHandle) }),
    },
  };
}
