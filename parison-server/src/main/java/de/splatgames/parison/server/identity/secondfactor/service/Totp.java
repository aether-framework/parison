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

package de.splatgames.parison.server.identity.secondfactor.service;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;

/**
 * Time-based one-time passwords as authenticator apps compute them: RFC 6238 over RFC 4226, with HMAC-SHA-1, six
 * digits and steps of 30 seconds, and the Base32 alphabet of RFC 4648 for the shared secret.
 *
 * <h2>How a code is made</h2>
 * The time step is {@code floor(unix seconds / 30)}. Its eight big-endian bytes are signed with HMAC-SHA-1 under the
 * secret; the low four bits of the last byte of the signature name an offset, the 31 bits at that offset are read as a
 * number, and its last six decimal digits, padded with zeros, are the code.
 *
 * <h2>How a code is checked</h2>
 * {@link #match(byte[], String, Instant)} accepts the code of the current step and of one step before and after it,
 * for clocks that drift, and compares in constant time. It answers which step matched, so the caller can refuse a
 * step that was used already. The class has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Totp {

    /**
     * The length of a new secret in bytes: 160 bits, the size of an HMAC-SHA-1 key.
     */
    public static final int SECRET_BYTES = 20;

    /**
     * The length of a code.
     */
    public static final int DIGITS = 6;

    /**
     * The length of a time step in seconds.
     */
    public static final long STEP_SECONDS = 30;

    /**
     * How many steps before and after the current one a code may come from.
     */
    public static final int DRIFT_STEPS = 1;

    /**
     * The Base32 alphabet of RFC 4648.
     */
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    /**
     * Ten to the power of {@code n}, for the truncation to {@code n} digits.
     */
    private static final int[] POWERS = {1, 10, 100, 1_000, 10_000, 100_000, 1_000_000, 10_000_000, 100_000_000};

    /**
     * The source of new secrets.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Not instantiated; the class has only static methods.
     */
    private Totp() {
        throw new AssertionError("No instances");
    }

    /**
     * Creates a new random secret.
     *
     * @return {@link #SECRET_BYTES} random bytes
     */
    @NotNull
    public static byte[] newSecret() {
        final byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        return secret;
    }

    /**
     * Returns the time step of an instant.
     *
     * @param time the instant
     * @return {@code floor(epoch seconds / 30)}
     * @throws NullPointerException if {@code time} is {@code null}
     */
    public static long step(@NotNull final Instant time) {
        return Math.floorDiv(Objects.requireNonNull(time, "time").getEpochSecond(), STEP_SECONDS);
    }

    /**
     * Computes the six-digit code of a step.
     *
     * @param secret the shared secret
     * @param step   the time step
     * @return the code, six digits with leading zeros
     * @throws NullPointerException if {@code secret} is {@code null}
     */
    @NotNull
    public static String code(@NotNull final byte[] secret, final long step) {
        return code(secret, step, DIGITS);
    }

    /**
     * Computes the code of a step with a number of digits; the test vectors of RFC 6238 have eight.
     *
     * @param secret the shared secret
     * @param step   the time step
     * @param digits the number of digits, 1 to 8
     * @return the code with leading zeros
     * @throws NullPointerException     if {@code secret} is {@code null}
     * @throws IllegalArgumentException if {@code digits} is outside 1 to 8
     */
    @NotNull
    static String code(@NotNull final byte[] secret, final long step, final int digits) {
        Objects.requireNonNull(secret, "secret");
        if (digits < 1 || digits >= POWERS.length) {
            throw new IllegalArgumentException("A code has 1 to 8 digits, not " + digits);
        }
        final byte[] hash;
        try {
            final Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            hash = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA-1 is part of every Java runtime", exception);
        }
        final int offset = hash[hash.length - 1] & 0x0f;
        final int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8) | (hash[offset + 3] & 0xff);
        final String text = Integer.toString(binary % POWERS[digits]);
        return "0".repeat(digits - text.length()) + text;
    }

    /**
     * Checks a typed code against the steps around an instant.
     *
     * <p>Spaces in the typed code are ignored, since apps show the code in two groups. Every candidate step is
     * compared, so the time taken does not tell which one matched.
     *
     * @param secret the shared secret
     * @param typed  the code the person typed
     * @param now    the server's time
     * @return the step whose code matched, the latest if several did; empty if none did or the text is no code
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static OptionalLong match(@NotNull final byte[] secret,
                                     @NotNull final String typed,
                                     @NotNull final Instant now) {
        Objects.requireNonNull(secret, "secret");
        final String code = Objects.requireNonNull(typed, "typed").replace(" ", "");
        if (code.length() != DIGITS || !code.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return OptionalLong.empty();
        }
        final byte[] given = code.getBytes(StandardCharsets.US_ASCII);
        final long current = step(now);
        long matched = Long.MIN_VALUE;
        for (long step = current - DRIFT_STEPS; step <= current + DRIFT_STEPS; step++) {
            if (MessageDigest.isEqual(code(secret, step).getBytes(StandardCharsets.US_ASCII), given)) {
                matched = step;
            }
        }
        return matched == Long.MIN_VALUE ? OptionalLong.empty() : OptionalLong.of(matched);
    }

    /**
     * Encodes bytes in Base32 without padding, as authenticator apps expect the secret.
     *
     * @param bytes the bytes
     * @return the upper-case Base32 text
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    public static String base32(@NotNull final byte[] bytes) {
        final StringBuilder text = new StringBuilder((Objects.requireNonNull(bytes, "bytes").length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (final byte value : bytes) {
            buffer = (buffer << 8) | (value & 0xff);
            bits += 8;
            while (bits >= 5) {
                text.append(ALPHABET.charAt((buffer >>> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) {
            text.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
        }
        return text.toString();
    }

    /**
     * Decodes Base32 text; case, spaces, dashes and {@code =} padding are ignored.
     *
     * @param text the text
     * @return the bytes
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text has a character outside the alphabet
     */
    @NotNull
    public static byte[] fromBase32(@NotNull final String text) {
        final String clean = Objects.requireNonNull(text, "text").toUpperCase(Locale.ROOT).replaceAll("[\\s=-]", "");
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream(clean.length() * 5 / 8);
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < clean.length(); i++) {
            final int value = ALPHABET.indexOf(clean.charAt(i));
            if (value < 0) {
                throw new IllegalArgumentException("Not a Base32 character: " + clean.charAt(i));
            }
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                bytes.write((buffer >>> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }
        return bytes.toByteArray();
    }
}
