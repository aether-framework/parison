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

package de.splatgames.parison.server.identity.secondfactor.web.v1;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * A passkey authenticator in plain Java, for tests: it answers WebAuthn options the way a browser with a platform
 * authenticator would, with "none" attestation, an ES256 key, user presence and user verification.
 *
 * <p>It writes the CBOR of the attestation object and the COSE key by hand (only the few CBOR types they need) and
 * signs assertions with the JDK's ECDSA. One instance holds one credential. Not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SoftwareAuthenticator {

    /**
     * Base64url without padding, as WebAuthn's JSON forms use it.
     */
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    /**
     * The flags of a registration: user present, user verified, attested credential data.
     */
    private static final int FLAGS_CREATE = 0x01 | 0x04 | 0x40;

    /**
     * The flags of an assertion: user present, user verified.
     */
    private static final int FLAGS_GET = 0x01 | 0x04;

    /**
     * The origin the browser would report.
     */
    @NotNull
    private final String origin;

    /**
     * The credential's key pair.
     */
    @NotNull
    private final KeyPair keys;

    /**
     * The credential id.
     */
    @NotNull
    private final byte[] credentialId = new byte[32];

    /**
     * The user handle the credential was made for, once registered.
     */
    @NotNull
    private String userHandle = "";

    /**
     * The signature counter.
     */
    private int counter;

    /**
     * Creates an authenticator with a new key.
     *
     * @param origin the origin the browser runs on, such as {@code http://localhost:8123}
     */
    SoftwareAuthenticator(@NotNull final String origin) {
        this.origin = origin;
        try {
            final KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            this.keys = generator.generateKeyPair();
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
        new SecureRandom().nextBytes(this.credentialId);
    }

    /**
     * Returns the credential id in base64url.
     *
     * @return the id
     */
    @NotNull
    String id() {
        return B64.encodeToString(this.credentialId);
    }

    /**
     * Answers creation options like {@code navigator.credentials.create(...)} followed by {@code toJSON()}.
     *
     * @param options the options the server sent
     * @return the credential in its JSON form
     */
    @NotNull
    Map<String, Object> create(@NotNull final JsonNode options) {
        this.userHandle = options.get("user").get("id").stringValue();
        final String rpId = options.get("rp").get("id").stringValue();
        final byte[] clientData = this.clientData("webauthn.create", options.get("challenge").stringValue());
        final ECPublicKey key = (ECPublicKey) this.keys.getPublic();
        final Map<Object, Object> cose = new LinkedHashMap<>();
        cose.put(1, 2);
        cose.put(3, -7);
        cose.put(-1, 1);
        cose.put(-2, unsigned(key.getW().getAffineX()));
        cose.put(-3, unsigned(key.getW().getAffineY()));
        final ByteArrayOutputStream auth = new ByteArrayOutputStream();
        auth.writeBytes(sha256(rpId.getBytes(StandardCharsets.UTF_8)));
        auth.write(FLAGS_CREATE);
        auth.writeBytes(ByteBuffer.allocate(4).putInt(this.counter).array());
        auth.writeBytes(new byte[16]);
        auth.write(this.credentialId.length >>> 8);
        auth.write(this.credentialId.length & 0xff);
        auth.writeBytes(this.credentialId);
        auth.writeBytes(cbor(cose));
        final Map<Object, Object> attestation = new LinkedHashMap<>();
        attestation.put("fmt", "none");
        attestation.put("attStmt", Map.of());
        attestation.put("authData", auth.toByteArray());
        final Map<String, Object> response = new LinkedHashMap<>();
        response.put("clientDataJSON", B64.encodeToString(clientData));
        response.put("attestationObject", B64.encodeToString(cbor(attestation)));
        response.put("transports", List.of("internal"));
        return credential(response);
    }

    /**
     * Answers request options like {@code navigator.credentials.get(...)} followed by {@code toJSON()}.
     *
     * @param options the options the server sent
     * @return the assertion in its JSON form
     */
    @NotNull
    Map<String, Object> get(@NotNull final JsonNode options) {
        final String rpId = options.get("rpId").stringValue();
        final byte[] clientData = this.clientData("webauthn.get", options.get("challenge").stringValue());
        this.counter++;
        final ByteArrayOutputStream auth = new ByteArrayOutputStream();
        auth.writeBytes(sha256(rpId.getBytes(StandardCharsets.UTF_8)));
        auth.write(FLAGS_GET);
        auth.writeBytes(ByteBuffer.allocate(4).putInt(this.counter).array());
        final byte[] authData = auth.toByteArray();
        final byte[] signature;
        try {
            final Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(this.keys.getPrivate());
            signer.update(authData);
            signer.update(sha256(clientData));
            signature = signer.sign();
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
        final Map<String, Object> response = new LinkedHashMap<>();
        response.put("clientDataJSON", B64.encodeToString(clientData));
        response.put("authenticatorData", B64.encodeToString(authData));
        response.put("signature", B64.encodeToString(signature));
        response.put("userHandle", this.userHandle);
        return credential(response);
    }

    /**
     * Wraps a response into the credential's JSON form.
     *
     * @param response the response part
     * @return the credential
     */
    @NotNull
    private Map<String, Object> credential(@NotNull final Map<String, Object> response) {
        final Map<String, Object> credential = new LinkedHashMap<>();
        credential.put("id", this.id());
        credential.put("rawId", this.id());
        credential.put("type", "public-key");
        credential.put("response", response);
        credential.put("clientExtensionResults", Map.of());
        credential.put("authenticatorAttachment", "platform");
        return credential;
    }

    /**
     * Writes the client data a browser would send.
     *
     * @param type      {@code webauthn.create} or {@code webauthn.get}
     * @param challenge the challenge in base64url
     * @return the JSON bytes
     */
    @NotNull
    private byte[] clientData(@NotNull final String type, @NotNull final String challenge) {
        return ("{\"type\":\"" + type + "\",\"challenge\":\"" + challenge + "\",\"origin\":\"" + this.origin
                + "\",\"crossOrigin\":false}").getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Returns the 32 big-endian bytes of a P-256 coordinate.
     *
     * @param value the coordinate
     * @return the bytes
     */
    @NotNull
    private static byte[] unsigned(@NotNull final BigInteger value) {
        final byte[] raw = value.toByteArray();
        final byte[] fixed = new byte[32];
        final int length = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - length, fixed, 32 - length, length);
        return fixed;
    }

    /**
     * Hashes bytes with SHA-256.
     *
     * @param bytes the bytes
     * @return the hash
     */
    @NotNull
    private static byte[] sha256(@NotNull final byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Encodes integers, text, byte strings and maps of them in CBOR.
     *
     * @param value the value
     * @return the CBOR bytes
     */
    @NotNull
    static byte[] cbor(@NotNull final Object value) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, value);
        return out.toByteArray();
    }

    /**
     * Writes one CBOR value.
     *
     * @param out   where to write
     * @param value the value
     */
    private static void write(@NotNull final ByteArrayOutputStream out, @NotNull final Object value) {
        switch (value) {
            case Integer number when number >= 0 -> head(out, 0, number);
            case Integer number -> head(out, 1, -1 - number);
            case String text -> {
                final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                head(out, 3, bytes.length);
                out.writeBytes(bytes);
            }
            case byte[] bytes -> {
                head(out, 2, bytes.length);
                out.writeBytes(bytes);
            }
            case Map<?, ?> map -> {
                head(out, 5, map.size());
                map.forEach((key, entry) -> {
                    write(out, key);
                    write(out, entry);
                });
            }
            default -> throw new IllegalArgumentException("No CBOR for " + value);
        }
    }

    /**
     * Writes a CBOR head: the major type and the argument.
     *
     * @param out      where to write
     * @param major    the major type
     * @param argument the argument, a length or a number
     */
    private static void head(@NotNull final ByteArrayOutputStream out, final int major, final int argument) {
        if (argument < 24) {
            out.write((major << 5) | argument);
        } else if (argument < 256) {
            out.write((major << 5) | 24);
            out.write(argument);
        } else {
            out.write((major << 5) | 25);
            out.write(argument >>> 8);
            out.write(argument & 0xff);
        }
    }
}
