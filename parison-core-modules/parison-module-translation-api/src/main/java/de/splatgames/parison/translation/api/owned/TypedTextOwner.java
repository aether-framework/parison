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
package de.splatgames.parison.translation.api.owned;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.extension.Extensions;
import java.util.Objects;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNull;

/**
 * The {@link TextOwner} a function makes.
 *
 * @param <T>   the Java type of the content
 * @param type  the document type
 * @param texts lists the texts of a document
 * @author Erik Pförtner
 * @since 0.1.0
 */
record TypedTextOwner<T>(@NotNull DocumentType<T> type,
                         @NotNull BiFunction<? super T, ? super Extensions, DocumentTexts> texts)
        implements TextOwner {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    TypedTextOwner {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(texts, "texts");
    }

    /**
     * Reads the document and lists its texts.
     *
     * @param document   the document
     * @param extensions what the modules of the project contribute
     * @return the texts
     * @throws IllegalArgumentException if the document is of another type
     * @throws RuntimeException         if the document cannot be read
     */
    @NotNull
    @Override
    public DocumentTexts texts(@NotNull final StoredDocument document, @NotNull final Extensions extensions) {
        final T content = document.content(this.type).orElseThrow(() -> new IllegalArgumentException("The document "
                + document.ref().id() + " is no " + this.type.id()));
        return Objects.requireNonNull(this.texts.apply(content, extensions), "texts");
    }
}
