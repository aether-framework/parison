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

package de.splatgames.parison.translation.table;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The hash of a text, which tells whether a translation was written against the current source text and whether an
 * approval still holds.
 *
 * <p>The hash is the first {@value #LENGTH} characters of the lower-case hexadecimal SHA-256 of the text's UTF-8
 * bytes, exactly as stored: no normalization, so {@code "é"} and {@code "é"} have different hashes, and so
 * do a line feed and a carriage return with a line feed. A lone surrogate, which is not valid UTF-16, is encoded as
 * the replacement character U+FFFD, as the browser's {@code TextEncoder} does, so both sides hash every string alike.
 * The hash of {@code "Fire!"} is {@code 685d84c2e78e8ec9}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationTable.Text
 */
public final class TextHash {

    /**
     * The number of hexadecimal characters of a hash.
     */
    public static final int LENGTH = 16;

    /**
     * The hexadecimal digits, in lower case.
     */
    private static final char[] DIGITS = "0123456789abcdef".toCharArray();

    /**
     * The UTF-8 bytes of the replacement character U+FFFD, which stands for a lone surrogate.
     */
    private static final byte[] REPLACEMENT = {(byte) 0xEF, (byte) 0xBF, (byte) 0xBD};

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private TextHash() {
    }

    /**
     * Returns the hash of a text.
     *
     * @param text the text, possibly empty
     * @return {@value #LENGTH} lower-case hexadecimal characters
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String of(@NotNull final String text) {
        final byte[] digest = sha256().digest(utf8(Objects.requireNonNull(text, "text")));
        final char[] hex = new char[LENGTH];
        for (int index = 0; index < LENGTH / 2; index++) {
            hex[2 * index] = DIGITS[(digest[index] >> 4) & 0xF];
            hex[2 * index + 1] = DIGITS[digest[index] & 0xF];
        }
        return new String(hex);
    }

    /**
     * Tells whether a text has the form of a hash: exactly {@value #LENGTH} characters {@code 0-9} and {@code a-f}.
     *
     * @param text the text to check
     * @return {@code true} if {@code text} has the form of a hash
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static boolean isValid(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return text.length() == LENGTH && text.chars().allMatch(c -> (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'));
    }

    /**
     * Encodes a text as UTF-8, with U+FFFD for every lone surrogate.
     *
     * <p>{@link String#getBytes(java.nio.charset.Charset)} would write a question mark instead, which the browser does
     * not, so the encoder is configured explicitly.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] utf8(@NotNull final String text) {
        final CharsetEncoder encoder = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
                .replaceWith(REPLACEMENT);
        try {
            final ByteBuffer buffer = encoder.encode(CharBuffer.wrap(text));
            final byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (final CharacterCodingException exception) {
            throw new IllegalStateException("UTF-8 with replacement cannot fail", exception);
        }
    }

    /**
     * Returns a new SHA-256 digest; every Java runtime has one.
     *
     * @return the digest
     */
    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The Java runtime has no SHA-256", exception);
        }
    }
}
