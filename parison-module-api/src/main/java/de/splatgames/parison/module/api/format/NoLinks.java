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

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The links of {@link DocumentLinks#none()}: there are no other documents, so every question answers empty.
 *
 * <p>The instance is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum NoLinks implements DocumentLinks {

    /**
     * The one instance.
     */
    INSTANCE;

    /**
     * Answers that the document is not there.
     *
     * @param documentId the document's id
     * @return empty
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    @NotNull
    @Override
    public Optional<String> relativePath(@NotNull final String documentId) {
        Objects.requireNonNull(documentId, "documentId");
        return Optional.empty();
    }

    /**
     * Answers that the document is not there.
     *
     * @param documentId the document's id
     * @param from       the path of the file the path is written into
     * @return empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<String> relativePath(@NotNull final String documentId, @NotNull final String from) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(from, "from");
        return Optional.empty();
    }

    /**
     * Answers that no document lies there.
     *
     * @param relative the path
     * @return empty
     * @throws NullPointerException if {@code relative} is {@code null}
     */
    @NotNull
    @Override
    public Optional<String> byPath(@NotNull final String relative) {
        Objects.requireNonNull(relative, "relative");
        return Optional.empty();
    }

    /**
     * Answers that no document lies there.
     *
     * @param relative the path
     * @param from     the path of the file that writes it
     * @return empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<String> byPath(@NotNull final String relative, @NotNull final String from) {
        Objects.requireNonNull(relative, "relative");
        Objects.requireNonNull(from, "from");
        return Optional.empty();
    }
}
