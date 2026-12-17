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


package de.splatgames.parison.module.api.check;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Where a problem sits: a document, and the value inside it the person is taken to when they open the problem.
 *
 * <p>The path uses the form of {@link DocumentPath}, the same paths a tool's edits name;
 * {@link DocumentPath#ROOT} means
 * the document as a whole. A module's editor opens the document and shows the value at the path.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param document the document
 * @param path     the value inside it, {@link DocumentPath#ROOT} for the whole document
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Problem
 */
public record Place(@NotNull DocumentRef document, @NotNull DocumentPath path) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Place {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(path, "path");
    }

    /**
     * Returns the place of a whole document.
     *
     * @param document the document
     * @return the place
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Place of(@NotNull final DocumentRef document) {
        return new Place(document, DocumentPath.ROOT);
    }

    /**
     * Returns the place of a value inside a document.
     *
     * @param document the document
     * @param path     the value inside it
     * @return the place
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Place of(@NotNull final DocumentRef document, @NotNull final DocumentPath path) {
        return new Place(document, path);
    }

    /**
     * Returns the place of a value inside a document a check reads.
     *
     * @param document the document as a check receives it
     * @param path     the value inside it
     * @return the place
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Place of(@NotNull final ProjectDocument<?> document, @NotNull final DocumentPath path) {
        return new Place(DocumentRef.of(Objects.requireNonNull(document, "document").id()), path);
    }
}
