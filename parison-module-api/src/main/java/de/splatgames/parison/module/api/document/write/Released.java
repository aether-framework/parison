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

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a {@link LettingGo} rule returns: a content that no longer needs the leaving documents, and the rows other
 * documents have to copy for it.
 *
 * <p>Instances are immutable and thread-safe as far as the content is.
 *
 * @param <T>     the Java type of the document content
 * @param content the content to store
 * @param copies  the rows to copy, each under the id the content names it by
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Released<T>(@NotNull T content, @NotNull @Unmodifiable List<RowCopy> copies) {

    /**
     * Checks the content and copies the list.
     *
     * @throws NullPointerException if a component or a copy is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Released {
        Objects.requireNonNull(content, "content");
        copies = List.copyOf(Objects.requireNonNull(copies, "copies"));
    }

    /**
     * Returns a content that needs no rows copied.
     *
     * @param <T>     the Java type of the document content
     * @param content the content to store
     * @return the content without copies
     * @throws NullPointerException if {@code content} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <T> Released<T> of(@NotNull final T content) {
        return new Released<>(content, List.of());
    }
}
