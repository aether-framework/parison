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

package de.splatgames.parison.server.content.document.persistence;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One part of a document stored in parts, as {@link PartStore} reads and writes it.
 *
 * @param key         the part's key
 * @param dataVersion the data version of the content
 * @param content     the content as compact JSON; {@code null} in a write that removes the part, and empty in an
 *                    {@linkplain PartStore#page page} that leaves contents out
 * @param revision    the version of the save that wrote the part
 * @param hash        the SHA-256 of the content text in lower-case hex, or {@code null} with a {@code null} content
 * @param bytes       the length of the content text in UTF-8 bytes; 0 with a {@code null} content
 * @param saveId      the id its client gave the save that wrote the part, or {@code null} if it gave none or
 *                    something else wrote the part
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PartRow(@NotNull String key,
                      int dataVersion,
                      @Nullable String content,
                      long revision,
                      @Nullable String hash,
                      int bytes,
                      @Nullable String saveId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PartRow {
        Objects.requireNonNull(key, "key");
    }

    /**
     * Creates a part that no save with an id wrote.
     *
     * @param key         the part's key
     * @param dataVersion the data version of the content
     * @param content     the content as compact JSON, or {@code null}
     * @param revision    the version of the save that wrote the part
     * @param hash        the SHA-256 of the content text, or {@code null}
     * @param bytes       the length of the content text in UTF-8 bytes
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public PartRow(@NotNull final String key,
                   final int dataVersion,
                   @Nullable final String content,
                   final long revision,
                   @Nullable final String hash,
                   final int bytes) {
        this(key, dataVersion, content, revision, hash, bytes, null);
    }

    /**
     * Returns this part as written by a save with an id.
     *
     * @param id the id the client gave the save, or {@code null} if it gave none
     * @return the part with that id
     */
    @NotNull
    public PartRow withSaveId(@Nullable final String id) {
        return new PartRow(this.key, this.dataVersion, this.content, this.revision, this.hash, this.bytes, id);
    }

    /**
     * Returns a part with its content, computing the hash and the length.
     *
     * @param key         the key
     * @param dataVersion the data version of the content
     * @param content     the content as compact JSON
     * @param revision    the version of the save that writes it
     * @return the part
     * @throws NullPointerException if {@code key} or {@code content} is {@code null}
     */
    @NotNull
    public static PartRow of(@NotNull final String key,
                             final int dataVersion,
                             @NotNull final String content,
                             final long revision) {
        final byte[] bytes = Objects.requireNonNull(content, "content").getBytes(StandardCharsets.UTF_8);
        return new PartRow(key, dataVersion, content, revision, hash(bytes), bytes.length);
    }

    /**
     * Returns a write that removes a part.
     *
     * @param key      the key
     * @param revision the version of the save that removes it
     * @return the removal
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public static PartRow removal(@NotNull final String key, final long revision) {
        return new PartRow(key, 0, null, revision, null, 0);
    }

    /**
     * Returns the SHA-256 of bytes in lower-case hex.
     *
     * @param bytes the bytes
     * @return 64 hex digits
     */
    @NotNull
    private static String hash(@NotNull final byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java platform has SHA-256", exception);
        }
    }
}
