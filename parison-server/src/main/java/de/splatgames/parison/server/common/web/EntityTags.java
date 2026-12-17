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

package de.splatgames.parison.server.common.web;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Compares entity tags for conditional requests, so endpoints can answer {@code If-None-Match} with
 * {@code 304 Not Modified}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EntityTags {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private EntityTags() {
    }

    /**
     * Returns a value as a strong entity tag.
     *
     * @param value the opaque value, without quotes, for example {@code v3}
     * @return the quoted tag, for example {@code "v3"}
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains a quote, which a tag cannot carry
     */
    @NotNull
    public static String quote(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.indexOf('"') >= 0) {
            throw new IllegalArgumentException("An entity tag cannot contain a quote: " + value);
        }
        return "\"" + value + "\"";
    }

    /**
     * Tells whether an {@code If-None-Match} header names an entity tag.
     *
     * <p>The header is {@code *} or a comma-separated list of tags. The comparison is weak, as RFC 9110 prescribes for
     * {@code If-None-Match}: a {@code W/} prefix is ignored on either side.
     *
     * @param header the header value, or {@code null} if the request has none
     * @param tag    the quoted tag of the current representation
     * @return {@code true} if the header is {@code *} or lists {@code tag}
     * @throws NullPointerException if {@code tag} is {@code null}
     */
    public static boolean matches(@Nullable final String header, @NotNull final String tag) {
        Objects.requireNonNull(tag, "tag");
        if (header == null) {
            return false;
        }
        final String current = weak(tag);
        for (final String candidate : header.split(",", -1)) {
            final String trimmed = candidate.strip();
            if (trimmed.equals("*") || weak(trimmed).equals(current)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes the weakness marker of a tag.
     *
     * @param tag the tag
     * @return the tag without a leading {@code W/}
     */
    @NotNull
    private static String weak(@NotNull final String tag) {
        return tag.startsWith("W/") ? tag.substring(2) : tag;
    }
}
