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

package de.splatgames.parison.module.api.format;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.ToIntBiFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The documents of {@link ProjectDocuments#of(java.util.Collection)}: a fixed list of documents of any types.
 *
 * <p>Instances are immutable and thread-safe as far as the contents are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HeldDocuments implements ProjectDocuments {

    /**
     * The documents as given.
     */
    @NotNull
    private final List<ProjectDocument<?>> held;

    /**
     * Counts the uses of a target, or {@code null} for a view that cannot.
     */
    @Nullable
    private final ToIntBiFunction<? super ReferenceKind, ? super String> uses;

    /**
     * Creates the view.
     *
     * @param held the documents; copied
     * @param uses counts the uses of a target, or {@code null} for a view that cannot
     */
    HeldDocuments(@NotNull final List<ProjectDocument<?>> held,
                  @Nullable final ToIntBiFunction<? super ReferenceKind, ? super String> uses) {
        this.held = List.copyOf(held);
        this.uses = uses;
    }

    /**
     * Counts the uses of a target as the test gave them.
     *
     * @param kind   the kind
     * @param target the target
     * @return the count, or empty for a view made without counts
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the test's count is negative
     */
    @NotNull
    @Override
    public OptionalInt uses(@NotNull final ReferenceKind kind, @NotNull final String target) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        if (this.uses == null) {
            return OptionalInt.empty();
        }
        final int count = this.uses.applyAsInt(kind, target);
        if (count < 0) {
            throw new IllegalArgumentException("A test counted " + count + " uses of " + target);
        }
        return OptionalInt.of(count);
    }

    /**
     * Lists the held documents of the type.
     *
     * @param <T>  the Java type of the content
     * @param type the document type
     * @return the documents of a type equal to {@code type}, ordered by name and then by id
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
        Objects.requireNonNull(type, "type");
        return this.held.stream().filter(document -> document.type().equals(type))
                .map(document -> (ProjectDocument<T>) document)
                .sorted(Comparator.comparing((ProjectDocument<T> document) -> document.name())
                        .thenComparing(ProjectDocument::id))
                .toList();
    }
}
