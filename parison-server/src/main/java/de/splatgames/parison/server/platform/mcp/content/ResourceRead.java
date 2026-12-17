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

package de.splatgames.parison.server.platform.mcp.content;

import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The content of one read resource: text or bytes.
 *
 * @param uri      the address read
 * @param mimeType the media type
 * @param text     the content as text, or {@code null} for bytes
 * @param bytes    the content as bytes, or {@code null} for text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceRegistry#read(de.splatgames.parison.server.common.actor.Actor, URI)
 */
@SuppressWarnings("ArrayRecordComponent")
public record ResourceRead(@NotNull URI uri, @NotNull String mimeType, @Nullable String text, @Nullable byte[] bytes) {

    /**
     * Validates the components and copies the bytes.
     *
     * @throws NullPointerException     if {@code uri} or {@code mimeType} is {@code null}
     * @throws IllegalArgumentException if the content is both or neither text and bytes
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResourceRead {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(mimeType, "mimeType");
        if ((text == null) == (bytes == null)) {
            throw new IllegalArgumentException("A resource is text or bytes");
        }
        bytes = bytes == null ? null : bytes.clone();
    }

    /**
     * Returns a copy of the bytes.
     *
     * @return the bytes, or {@code null} for text
     */
    @Nullable
    @Override
    public byte[] bytes() {
        return this.bytes == null ? null : this.bytes.clone();
    }
}
