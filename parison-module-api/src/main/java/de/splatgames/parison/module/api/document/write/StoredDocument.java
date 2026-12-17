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
package de.splatgames.parison.module.api.document.write;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A document as it is stored, handed to a {@link ContentFollower} that reads what it needs of it.
 *
 * <p>The content is decoded only when it is asked for, so a follower that has no use for documents of this type costs
 * nothing: compare {@link #type()}, or ask {@link #content(DocumentType)} for the type it knows.
 *
 * <p>Parison implements the interface; {@link #of(DocumentRef, DocumentType, Object)} makes one for a test. Instances
 * are confined to the call they are handed to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface StoredDocument {

    /**
     * Returns the document.
     *
     * @return the reference
     */
    @NotNull
    DocumentRef ref();

    /**
     * Returns the document's type.
     *
     * @return the type
     */
    @NotNull
    DocumentType<?> type();

    /**
     * Returns the document's content if it is of the given type.
     *
     * <p>A follower lets the exception of content that cannot be read pass: the document is then followed another
     * time, and nothing is judged by content nobody could read.
     *
     * @param <C>  the Java type of the content
     * @param type the type to read the document as
     * @return the content in the type's current data version, or empty if the document is of another type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws RuntimeException     if the content cannot be read, for example because a newer version of its module
     *                              stored it
     */
    @NotNull
    <C> Optional<C> content(@NotNull final DocumentType<C> type);

    /**
     * Returns a document with the given content, for the test of a follower.
     *
     * @param <C>     the Java type of the content
     * @param ref     the document
     * @param type    its type
     * @param content its content
     * @return the document
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static <C> StoredDocument of(@NotNull final DocumentRef ref, @NotNull final DocumentType<C> type,
                                 @NotNull final C content) {
        return new GivenDocument<>(ref, type, content);
    }
}
