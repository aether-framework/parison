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

package de.splatgames.parison.module.api.reference;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.format.DocumentLinks;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A reference from a module's record to another document of the same project, such as the tileset a map is painted
 * with.
 *
 * <p>A record that names another document holds a {@code DocumentRef} rather than the id as plain text. Its
 * {@link #CODEC} carries the core's kind {@link ReferenceKind#DOCUMENT}, which record derivation picks up, so the core
 * knows the value is a reference: an archive import that gives the document a new id, as it does whenever the id is
 * already taken on the server, points every such reference at the new id. A plain text id would keep naming the
 * document of the project the archive came from. The encoding is {@code {"document": "<id>"}}.
 *
 * <p>Formats turn a path into a reference with {@code context.documents().byPath(path).map(DocumentRef::of)} and
 * back with {@code context.documents().relativePath(ref.id())}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id the document's id
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceKind#DOCUMENT
 * @see DocumentLinks
 */
public record DocumentRef(@NotNull String id) {

    /**
     * The field of the encoding that holds the document's id.
     */
    public static final String DOCUMENT_FIELD = "document";

    /**
     * The codec, {@code {"document": "<id>"}}, marked with {@link ReferenceKind#DOCUMENT}.
     */
    public static final Codec<DocumentRef> CODEC = new MarkedCodec<>(ReferenceKind.DOCUMENT, new Plain(),
            DocumentRef::id, ref -> null);

    /**
     * Validates the id.
     *
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank or longer than
     *                                  {@value ReferenceKind#MAX_TARGET_LENGTH} characters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentRef {
        Objects.requireNonNull(id, "id");
        if (id.isBlank() || id.length() > ReferenceKind.MAX_TARGET_LENGTH) {
            throw new IllegalArgumentException("A document id is not blank and has at most "
                    + ReferenceKind.MAX_TARGET_LENGTH + " characters");
        }
    }

    /**
     * Returns a reference to a document.
     *
     * @param id the document's id
     * @return the reference
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if {@code id} is blank or too long
     */
    @NotNull
    @Contract("_ -> new")
    public static DocumentRef of(@NotNull final String id) {
        return new DocumentRef(id);
    }

    /**
     * The codec without its mark.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Plain implements Codec<DocumentRef> {

        /**
         * Creates the codec.
         */
        Plain() {
        }

        /**
         * Encodes a reference as a map with the document's id.
         *
         * @param <T>    the representation
         * @param input  the reference
         * @param ops    the operations of the representation
         * @param prefix the value to merge into
         * @return the encoding
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final DocumentRef input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            return ops.mergeToMap(ops.emptyMap(), ops.createString(DOCUMENT_FIELD), ops.createString(input.id()));
        }

        /**
         * Decodes a map with a document's id.
         *
         * @param <T>   the representation
         * @param ops   the operations of the representation
         * @param input the value
         * @return the reference, or an error naming what is wrong
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<DocumentRef, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            if (!ops.isMap(input)) {
                return DataResult.error("A document reference must be a map");
            }
            final T id = ops.get(input, DOCUMENT_FIELD);
            if (id == null) {
                return DataResult.error("A document reference names its document in \"" + DOCUMENT_FIELD + "\"");
            }
            final DataResult<String> text = Codecs.STRING.parse(ops, id);
            if (text.isError() || text.result().orElseThrow().isBlank()) {
                return DataResult.error("The document of a document reference is not an id");
            }
            return DataResult.success(Pair.of(new DocumentRef(text.result().orElseThrow()), ops.empty()));
        }

        /**
         * Names the codec.
         *
         * @return {@code DocumentRef.CODEC}
         */
        @NotNull
        @Override
        public String toString() {
            return "DocumentRef.CODEC";
        }
    }
}
