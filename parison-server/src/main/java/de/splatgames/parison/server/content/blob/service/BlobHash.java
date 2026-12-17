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

package de.splatgames.parison.server.content.blob.service;

import java.util.HexFormat;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The identity of stored content: the SHA-256 of its bytes, as 64 lower-case hexadecimal digits.
 *
 * <p>Identical bytes have the same hash, so they are stored once however many files hold them. The hash is a storage
 * detail: it names content inside the server and never appears in a URL, since a URL by hash would tell anyone
 * whether some project holds a given file. Because the text is checked to be exactly 64 hexadecimal digits, it is
 * safe as a file name.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param hex the hash as 64 lower-case hexadecimal digits
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BlobHash(@NotNull String hex) {

    /**
     * The length of the text form.
     */
    public static final int LENGTH = 64;

    /**
     * Validates the text.
     *
     * @throws NullPointerException     if {@code hex} is {@code null}
     * @throws IllegalArgumentException if {@code hex} is not 64 lower-case hexadecimal digits
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BlobHash {
        Objects.requireNonNull(hex, "hex");
        if (!valid(hex)) {
            throw new IllegalArgumentException("A content hash is 64 lower-case hexadecimal digits, not \""
                    + (hex.length() > LENGTH ? hex.substring(0, LENGTH) + "..." : hex) + "\"");
        }
    }

    /**
     * Returns the hash of a SHA-256 digest.
     *
     * @param digest the 32 bytes of the digest
     * @return the hash
     * @throws NullPointerException     if {@code digest} is {@code null}
     * @throws IllegalArgumentException if {@code digest} does not have 32 bytes
     */
    @NotNull
    public static BlobHash of(@NotNull final byte[] digest) {
        Objects.requireNonNull(digest, "digest");
        if (digest.length != LENGTH / 2) {
            throw new IllegalArgumentException("A SHA-256 digest has 32 bytes, not " + digest.length);
        }
        return new BlobHash(HexFormat.of().formatHex(digest));
    }

    /**
     * Reads a hash from its text form, if it is one.
     *
     * @param text the text, or {@code null}
     * @return the hash, or {@code null} if the text is not 64 lower-case hexadecimal digits
     */
    @Nullable
    public static BlobHash tryParse(@Nullable final String text) {
        return text != null && valid(text) ? new BlobHash(text) : null;
    }

    /**
     * Tells whether a text is 64 lower-case hexadecimal digits.
     *
     * @param text the text
     * @return {@code true} if it is
     */
    private static boolean valid(@NotNull final String text) {
        if (text.length() != LENGTH) {
            return false;
        }
        for (int index = 0; index < LENGTH; index++) {
            final char character = text.charAt(index);
            if (!(character >= '0' && character <= '9') && !(character >= 'a' && character <= 'f')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the text form.
     *
     * @return the 64 hexadecimal digits
     */
    @NotNull
    @Override
    public String toString() {
        return this.hex;
    }
}
