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
package de.splatgames.parison.server.content.document.following;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A document as a follower looks at it, read and decoded once and only if a follower asks for its type.
 *
 * <p>It remembers that its content could not be read, so a follower that swallows the exception does not pass for one
 * that has no use for the document. Instances are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnerDocument implements StoredDocument {

    /**
     * The document.
     */
    @NotNull
    private final DocumentRef ref;

    /**
     * Its type.
     */
    @NotNull
    private final DocumentType<?> type;

    /**
     * Reads and decodes the content.
     */
    @NotNull
    private final Supplier<?> reader;

    /**
     * The decoded content, or {@code null} if nobody asked for it or it could not be read.
     */
    @Nullable
    private Object content;

    /**
     * Why the content could not be read, or {@code null}.
     */
    @Nullable
    private RuntimeException failure;

    /**
     * Creates the document.
     *
     * @param ref    the document
     * @param type   its type
     * @param reader reads and decodes the content as the type's Java type; it may throw
     */
    OwnerDocument(@NotNull final DocumentRef ref,
                  @NotNull final DocumentType<?> type,
                  @NotNull final Supplier<?> reader) {
        this.ref = ref;
        this.type = type;
        this.reader = reader;
    }

    /**
     * Returns the document.
     *
     * @return the reference
     */
    @NotNull
    @Override
    public DocumentRef ref() {
        return this.ref;
    }

    /**
     * Returns the document's type.
     *
     * @return the type
     */
    @NotNull
    @Override
    public DocumentType<?> type() {
        return this.type;
    }

    /**
     * Returns the content if the document is of the given type, reading it the first time.
     *
     * @param <C>   the Java type of the content
     * @param asked the type to read the document as
     * @return the content, or empty if the document is of another type
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <C> Optional<C> content(@NotNull final DocumentType<C> asked) {
        if (!this.type.equals(Objects.requireNonNull(asked, "type"))) {
            return Optional.empty();
        }
        if (this.failure != null) {
            throw this.failure;
        }
        if (this.content == null) {
            try {
                this.content = Objects.requireNonNull(this.reader.get(), "content");
            } catch (final RuntimeException unreadable) {
                this.failure = unreadable;
                throw unreadable;
            }
        }
        return Optional.of((C) this.content);
    }

    /**
     * Returns why the content could not be read.
     *
     * @return the failure, or {@code null} if it was read or nobody asked for it
     */
    @Nullable
    RuntimeException failure() {
        return this.failure;
    }
}
