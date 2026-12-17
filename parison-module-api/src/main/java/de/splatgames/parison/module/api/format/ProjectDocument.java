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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One document of a project, read-only, with its content in the current data version.
 *
 * <p>Instances are immutable and thread-safe as far as the content is.
 *
 * @param <T>     the Java type of the content
 * @param type    the document type
 * @param id      the stable id of the document
 * @param name    the name users see
 * @param content the content, migrated to the type's current data version
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectDocuments
 */
public record ProjectDocument<T>(@NotNull DocumentType<T> type,
                                 @NotNull String id,
                                 @NotNull String name,
                                 @NotNull T content) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code content} is not an instance of the type's value type
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectDocument {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(content, "content");
        if (!type.valueType().isInstance(content)) {
            throw new IllegalArgumentException("The content of document " + id + " is a "
                    + content.getClass().getName() + ", not a " + type.valueType().getName());
        }
    }
}
