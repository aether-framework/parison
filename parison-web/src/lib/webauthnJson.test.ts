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
 * Tests of the WebAuthn JSON converters against the RFC 4648 vectors and Node's own base64url, and of the passkey
 * helpers that need no browser.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { Buffer } from "node:buffer";
import { describe, it } from "node:test";

import { deviceOf, isCanceled } from "./passkeys.ts";
import {
  creationOptionsFromJson,
  credentialToJson,
  fromBase64url,
  requestOptionsFromJson,
  toBase64url,
  type CredentialLike,
} from "./webauthnJson.ts";

/**
 * Makes bytes from a text, as a buffer of their own.
 *
 * @param text - the text, read as UTF-8
 * @returns the bytes
 */
function bytes(text: string): ArrayBuffer {
  return new TextEncoder().encode(text).buffer as ArrayBuffer;
}

/**
 * Reads bytes as UTF-8 text.
 *
 * @param buffer - the bytes
 * @returns the text
 */
function text(buffer: BufferSource): string {
  return new TextDecoder().decode(buffer);
}

describe("base64url", () => {
  it("encodes the RFC 4648 vectors without padding", () => {
    const vectors: [string, string][] = [["", ""], ["f", "Zg"], ["fo", "Zm8"], ["foo", "Zm9v"], ["foob", "Zm9vYg"], ["fooba", "Zm9vYmE"], ["foobar", "Zm9vYmFy"]];
    for (const [plain, encoded] of vectors) {
      assert.equal(toBase64url(bytes(plain)), encoded);
      assert.equal(text(fromBase64url(encoded)), plain);
    }
  });

  it("uses the URL alphabet, and reads padding", () => {
    assert.equal(toBase64url(new Uint8Array([0xfb, 0xff])), "-_8");
    assert.deepEqual([...new Uint8Array(fromBase64url("-_8"))], [0xfb, 0xff]);
    assert.deepEqual([...new Uint8Array(fromBase64url("-_8="))], [0xfb, 0xff]);
  });

  it("agrees with Node's base64url on every length up to 64 bytes", () => {
    for (let length = 0; length <= 64; length += 1) {
      const sample = new Uint8Array(length).map((_, index) => (index * 151 + length * 7) & 0xff);
      const encoded = toBase64url(sample);
      assert.equal(encoded, Buffer.from(sample).toString("base64url"));
      assert.deepEqual(new Uint8Array(fromBase64url(encoded)), sample);
    }
  });

  it("encodes the part of a larger buffer a view shows", () => {
    const whole = new Uint8Array([1, 2, 3, 4, 5]);
    assert.equal(toBase64url(whole.subarray(1, 3)), Buffer.from([2, 3]).toString("base64url"));
  });

  it("refuses characters outside the alphabet and impossible lengths", () => {
    assert.throws(() => fromBase64url("ab+c"), /character at 2/);
    assert.throws(() => fromBase64url("ab/c"), /character at 2/);
    assert.throws(() => fromBase64url("Zm9vé0"), /character at 4/);
    assert.throws(() => fromBase64url("Zm9vY"), /length/);
  });
});

describe("options from their JSON form", () => {
  it("turns the challenge, the user id and the excluded credentials into bytes and keeps the rest", () => {
    const options = creationOptionsFromJson({
      challenge: toBase64url(bytes("challenge")),
      rp: { id: "parison.example.com", name: "Parison" },
      user: { id: toBase64url(bytes("aiko-handle")), name: "aiko", displayName: "Aiko Tanaka" },
      pubKeyCredParams: [{ type: "public-key", alg: -7 }],
      excludeCredentials: [{ id: toBase64url(bytes("old")), type: "public-key", transports: ["internal"] }],
      authenticatorSelection: { residentKey: "required", userVerification: "preferred" },
      attestation: "none",
      timeout: 300000,
    });
    assert.equal(text(options.challenge as ArrayBuffer), "challenge");
    assert.equal(text(options.user.id as ArrayBuffer), "aiko-handle");
    assert.equal(options.user.displayName, "Aiko Tanaka");
    assert.equal(options.rp.id, "parison.example.com");
    assert.equal(options.excludeCredentials?.length, 1);
    assert.equal(text(options.excludeCredentials?.[0]?.id as ArrayBuffer), "old");
    assert.deepEqual(options.excludeCredentials?.[0]?.transports, ["internal"]);
    assert.equal(options.attestation, "none");
    assert.equal(options.timeout, 300000);
    assert.deepEqual(options.authenticatorSelection, { residentKey: "required", userVerification: "preferred" });
  });

  it("leaves a usernameless request without allowed credentials", () => {
    const options = requestOptionsFromJson({ challenge: toBase64url(bytes("c")), rpId: "parison.example.com", userVerification: "preferred" });
    assert.equal(text(options.challenge as ArrayBuffer), "c");
    assert.equal("allowCredentials" in options, false);
    assert.equal(options.rpId, "parison.example.com");
    assert.equal(options.userVerification, "preferred");
  });

  it("turns the allowed credentials of a pending person into bytes", () => {
    const options = requestOptionsFromJson({ challenge: "AA", allowCredentials: [{ id: toBase64url(bytes("k1")), type: "public-key" }] });
    assert.equal(text(options.allowCredentials?.[0]?.id as ArrayBuffer), "k1");
    assert.equal("transports" in (options.allowCredentials?.[0] ?? {}), false);
  });
});

describe("a credential in its JSON form", () => {
  it("writes a new credential with its attestation and transports", () => {
    const credential: CredentialLike = {
      id: toBase64url(bytes("id")),
      rawId: bytes("id"),
      type: "public-key",
      authenticatorAttachment: "platform",
      response: {
        clientDataJSON: bytes("{\"type\":\"webauthn.create\"}"),
        attestationObject: bytes("attestation"),
        getAuthenticatorData: () => bytes("auth"),
        getPublicKey: () => bytes("key"),
        getPublicKeyAlgorithm: () => -7,
        getTransports: () => ["internal", "hybrid"],
      },
      getClientExtensionResults: () => ({ credProps: { rk: true } }),
    };
    assert.deepEqual(credentialToJson(credential), {
      id: "aWQ",
      rawId: "aWQ",
      type: "public-key",
      authenticatorAttachment: "platform",
      clientExtensionResults: { credProps: { rk: true } },
      response: {
        clientDataJSON: toBase64url(bytes("{\"type\":\"webauthn.create\"}")),
        attestationObject: toBase64url(bytes("attestation")),
        authenticatorData: toBase64url(bytes("auth")),
        publicKey: toBase64url(bytes("key")),
        publicKeyAlgorithm: -7,
        transports: ["internal", "hybrid"],
      },
    });
  });

  it("writes a signed challenge, without a user handle or attachment the browser did not give", () => {
    const credential: CredentialLike = {
      id: "aWQ",
      rawId: bytes("id"),
      type: "public-key",
      authenticatorAttachment: null,
      response: { clientDataJSON: bytes("c"), authenticatorData: bytes("a"), signature: bytes("s"), userHandle: null },
      getClientExtensionResults: () => ({}),
    };
    assert.deepEqual(credentialToJson(credential), {
      id: "aWQ",
      rawId: "aWQ",
      type: "public-key",
      clientExtensionResults: {},
      response: { clientDataJSON: "Yw", authenticatorData: "YQ", signature: "cw" },
    });
  });

  it("writes the user handle of a discoverable credential", () => {
    const credential: CredentialLike = {
      id: "aWQ",
      rawId: bytes("id"),
      type: "public-key",
      authenticatorAttachment: "cross-platform",
      response: { clientDataJSON: bytes("c"), authenticatorData: bytes("a"), signature: bytes("s"), userHandle: bytes("u") },
      getClientExtensionResults: () => ({}),
    };
    const json = credentialToJson(credential);
    assert.equal("userHandle" in json.response ? json.response.userHandle : undefined, "dQ");
    assert.equal(json.authenticatorAttachment, "cross-platform");
  });
});

describe("passkey helpers", () => {
  it("treats a canceled or stopped ceremony as canceled, and nothing else", () => {
    assert.equal(isCanceled(new DOMException("closed", "NotAllowedError")), true);
    assert.equal(isCanceled(new DOMException("stopped", "AbortError")), true);
    assert.equal(isCanceled(new DOMException("bad origin", "SecurityError")), false);
    assert.equal(isCanceled(new Error("boom")), false);
    assert.equal(isCanceled(null), false);
  });

  it("names the browser and system of common user agents", () => {
    const agents: [string, string | null, string | null][] = [
      ["Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36", "Chrome", "Windows"],
      ["Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0", "Edge", "Windows"],
      ["Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15", "Safari", "macOS"],
      ["Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0", "Firefox", "Linux"],
      ["Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36", "Chrome", "Android"],
      ["Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1", "Safari", "iOS"],
      ["curl/8.5.0", null, null],
    ];
    for (const [agent, browser, system] of agents) {
      assert.deepEqual(deviceOf(agent), { browser, system }, agent);
    }
  });
});
