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
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A document the caller may read, named without its content: what a prompt or a resource lists, also for a document
 * stored in parts that is too large to read whole.
 *
 * <p>A provider lists documents with {@code call.listed(type)} and reads a parted document's content part by part
 * with {@code call.parts(...)}, so a large map is listed like any other document:
 * {@snippet lang=java id=listDocuments :
 * final List<ResourceEntry> maps = call.listed(GlossaryModule.GLOSSARY).stream()
 *         .map(glossary -> new ResourceEntry(GlossaryApi.GLOSSARY_CSV.uri(call.project(),
 *                 Map.of("glossary", glossary.id())), glossary.name(), null, "text/csv"))
 *         .toList();
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param type the document's type
 * @param id   the document's id
 * @param name the document's name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectDocument
 */
public record ListedDocument(@NotNull DocumentType<?> type, @NotNull String id, @NotNull String name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ListedDocument {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }

    /**
     * Returns the reference of the document, to read its parts or address it.
     *
     * @return the reference
     */
    @NotNull
    public DocumentRef ref() {
        return DocumentRef.of(this.id);
    }
}
