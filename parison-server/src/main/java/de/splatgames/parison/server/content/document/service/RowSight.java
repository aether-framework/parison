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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.module.api.document.DocumentPath;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What one reader sees of one document's rows, for whatever shows values of the document outside its content: a
 * suggestion that changes a value, the history of a place.
 *
 * <p>A place is hidden when the document's type lets its rows follow other documents' visibility and the row at the
 * place follows a document the reader may not read. A proposed change is hidden when its place is hidden in the stored
 * content or in the content the change would make: a change that adds a row for someone the reader does not see, or
 * gives a row to them, shows that row's values as much as the row itself would.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RowSight {

    /**
     * The sight of a document that hides nothing.
     */
    @NotNull
    public static final RowSight NONE = new RowSight(null, place -> false, content -> place -> false);

    /**
     * The stored content in the current data version, or {@code null} for a document that hides nothing.
     */
    @Nullable
    private final JsonNode content;

    /**
     * Whether a place of the stored content is hidden.
     */
    @NotNull
    private final Predicate<DocumentPath> stored;

    /**
     * Tells which places of another content of the document are hidden.
     */
    @NotNull
    private final Function<JsonNode, Predicate<DocumentPath>> of;

    /**
     * Creates the sight.
     *
     * @param content the stored content in the current data version, or {@code null} for a document that hides nothing
     * @param stored  whether a place of the stored content is hidden
     * @param of      tells which places of another content of the document are hidden; it may throw for a content
     *                the type cannot read
     * @throws NullPointerException if {@code stored} or {@code of} is {@code null}
     */
    RowSight(@Nullable final JsonNode content,
             @NotNull final Predicate<DocumentPath> stored,
             @NotNull final Function<JsonNode, Predicate<DocumentPath>> of) {
        this.content = content;
        this.stored = Objects.requireNonNull(stored, "stored");
        this.of = Objects.requireNonNull(of, "of");
    }

    /**
     * Tells whether the reader sees every row of the document, so that no place is hidden.
     *
     * @return {@code true} for a document whose type hides nothing; {@code false} if a place may be hidden
     */
    public boolean hidesNothing() {
        return this.content == null;
    }

    /**
     * Tells whether a place of the stored content is hidden from the reader.
     *
     * @param place the place
     * @return {@code true} if the reader may not see what the place holds
     * @throws NullPointerException if {@code place} is {@code null}
     */
    public boolean hidden(@NotNull final DocumentPath place) {
        return this.stored.test(Objects.requireNonNull(place, "place"));
    }

    /**
     * Tells whether a proposed change of a place is hidden from the reader: its place is hidden in the stored content
     * or in the content the change makes.
     *
     * <p>A change whose result the type cannot read is hidden unless the reader sees every row of the stored content,
     * because nothing then tells whose row it would make.
     *
     * @param place  the place the change writes
     * @param change makes the changed content from a copy of the stored content, which it may change in place
     * @return {@code true} if the reader may not see the change
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean hidden(@NotNull final DocumentPath place, @NotNull final UnaryOperator<JsonNode> change) {
        Objects.requireNonNull(change, "change");
        if (this.content == null) {
            return false;
        }
        if (this.hidden(place)) {
            return true;
        }
        try {
            return this.of.apply(change.apply(this.content.deepCopy())).test(place);
        } catch (final RuntimeException unreadable) {
            // The root holds every row: the stored sight hides it exactly when the reader misses one of them.
            return this.stored.test(DocumentPath.ROOT);
        }
    }
}
