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
package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The input of {@link TranslationAgents#DOCUMENT_TEXTS_READ}: the document whose owned texts to read and the
 * languages to return besides the source language.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param document  the id of the document that owns the texts, such as a character, a dialog or a scene
 * @param languages the language codes whose texts to return besides the source text; empty for every language of
 *                  each table
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FindDocumentTexts(
        @ToolField(value = "Id of the document whose texts to read, such as a character, a dialog or a scene, as "
                + "documents_read lists it", maxLength = 64)
        @NotNull String document,
        @ToolField(value = "Language codes whose texts to return besides the source text, for example de; empty for "
                + "every language of the table", maxItems = 100, maxLength = 35)
        @NotNull @Unmodifiable List<String> languages) {

    /**
     * Checks the components and copies the list.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FindDocumentTexts {
        Objects.requireNonNull(document, "document");
        languages = List.copyOf(languages);
    }
}
