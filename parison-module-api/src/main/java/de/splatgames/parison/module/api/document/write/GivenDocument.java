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
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A stored document whose content a test gave.
 *
 * @param <T>   the Java type of the content
 * @param ref   the document
 * @param type  its type
 * @param given its content
 * @author Erik Pförtner
 * @since 0.1.0
 */
record GivenDocument<T>(@NotNull DocumentRef ref, @NotNull DocumentType<T> type, @NotNull T given)
        implements StoredDocument {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    GivenDocument {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(given, "given");
    }

    /**
     * Returns the given content if it is of the type asked for.
     *
     * @param <C>   the Java type of the content
     * @param asked the type to read the document as
     * @return the content, or empty for another type
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <C> Optional<C> content(@NotNull final DocumentType<C> asked) {
        return Objects.requireNonNull(asked, "asked").equals(this.type) ? Optional.of((C) this.given)
                : Optional.empty();
    }
}
