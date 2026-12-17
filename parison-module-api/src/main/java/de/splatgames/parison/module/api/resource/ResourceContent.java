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
package de.splatgames.parison.module.api.resource;

import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The content of one resource read: a text or bytes, with its media type.
 *
 * <p>Instances are immutable and thread-safe; the bytes are copied in and out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceProvider#read(ResourceCall, java.util.Map)
 */
public final class ResourceContent {

    /**
     * The media type.
     */
    @NotNull
    private final String mimeType;

    /**
     * The text, or {@code null} for bytes.
     */
    @Nullable
    private final String text;

    /**
     * The bytes, or {@code null} for a text.
     */
    @Nullable
    private final byte[] bytes;

    /**
     * Creates content.
     *
     * @param mimeType the media type
     * @param text     the text, or {@code null}
     * @param bytes    the bytes, already copied, or {@code null}
     */
    private ResourceContent(@NotNull final String mimeType, @Nullable final String text, @Nullable final byte[] bytes) {
        this.mimeType = mimeType;
        this.text = text;
        this.bytes = bytes;
    }

    /**
     * Returns text content.
     *
     * @param text     the text
     * @param mimeType the media type, for example {@code text/csv}
     * @return the content
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ResourceContent text(@NotNull final String text, @NotNull final String mimeType) {
        return new ResourceContent(Objects.requireNonNull(mimeType, "mimeType"), Objects.requireNonNull(text, "text"),
                null);
    }

    /**
     * Returns binary content, which clients receive as Base64.
     *
     * @param bytes    the bytes, copied
     * @param mimeType the media type, for example {@code image/png}
     * @return the content
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ResourceContent bytes(@NotNull final byte[] bytes, @NotNull final String mimeType) {
        return new ResourceContent(Objects.requireNonNull(mimeType, "mimeType"), null,
                Objects.requireNonNull(bytes, "bytes").clone());
    }

    /**
     * Returns the media type.
     *
     * @return the media type
     */
    @NotNull
    public String mimeType() {
        return this.mimeType;
    }

    /**
     * Returns the text.
     *
     * @return the text, or {@code null} for binary content
     */
    @Nullable
    public String text() {
        return this.text;
    }

    /**
     * Returns a copy of the bytes.
     *
     * @return the bytes, or {@code null} for text content
     */
    @Nullable
    public byte[] bytes() {
        return this.bytes == null ? null : this.bytes.clone();
    }

    /**
     * Compares media type and content.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} has the same media type and content
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ResourceContent content && this.mimeType.equals(content.mimeType)
                && Objects.equals(this.text, content.text) && Arrays.equals(this.bytes, content.bytes);
    }

    /**
     * Returns a hash code over media type and content.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.mimeType, this.text) * 31 + Arrays.hashCode(this.bytes);
    }

    /**
     * Returns the media type and the size.
     *
     * @return for example {@code ResourceContent[text/csv, 120 characters]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ResourceContent[" + this.mimeType + ", " + (this.text != null ? this.text.length() + " characters"
                : Objects.requireNonNull(this.bytes).length + " bytes") + "]";
    }
}
