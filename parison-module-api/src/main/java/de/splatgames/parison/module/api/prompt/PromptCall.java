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
package de.splatgames.parison.module.api.prompt;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a prompt receives when a client renders it: the arguments, the project, who asks, and what they may read.
 *
 * <p>The same narrowing as for a {@link de.splatgames.parison.module.api.tool.ToolCall} applies: the documents and
 * services show only what the caller may read, and never a pending suggestion.
 *
 * <p>Instances are confined to the provider's thread. Parison implements the interface.
 *
 * @param <A> the argument record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptProvider
 */
@ApiStatus.NonExtendable
public interface PromptCall<A extends Record> {

    /**
     * Returns the arguments the person filled in.
     *
     * @return the arguments
     */
    @NotNull
    A input();

    /**
     * Returns the project the prompt is rendered for.
     *
     * @return the project's id
     */
    @NotNull
    String project();

    /**
     * Returns who asks.
     *
     * @return the person's display name and the agent's name
     */
    @NotNull
    ToolCaller caller();

    /**
     * Returns the documents of the module's own types and of the modules it depends on, as the caller may read them.
     *
     * @return the documents
     */
    @NotNull
    ProjectDocuments documents();

    /**
     * Returns the services of other modules, as the caller may read them.
     *
     * @return the services
     */
    @NotNull
    Services services();

    /**
     * Lists the documents of one type the caller may read, without their content: a type of the module's own or of a
     * module it depends on.
     *
     * <p>Unlike {@link #documents()}, the list also holds documents stored in parts that are too large to read whole;
     * read those with {@link #parts(DocumentRef, PartKind, String)}.
     *
     * @param type the document type, of the module or of a module it depends on
     * @return the documents ordered by name and then id; empty for a type of any other module
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<ListedDocument> listed(@NotNull final DocumentType<?> type);

    /**
     * Returns the head of a document stored in parts, read without any of its parts, with the contract of
     * {@link de.splatgames.parison.module.api.tool.ToolCall#head(DocumentRef, Class)}.
     *
     * @param <H>      the Java type of the head
     * @param document the document
     * @param head     the class of the head of the document's type
     * @return the head; empty if the document does not exist or the caller may not read it
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document is stored whole, or its head is not of that class
     */
    @NotNull
    <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head);

    /**
     * Returns the parts of one kind and layer of a document stored in parts, as stored.
     *
     * <p>A document the caller may not read, or that does not exist, has no parts. Pending suggestions are never part
     * of them.
     *
     * @param <P>      the Java type of the kind's content
     * @param document the document
     * @param kind     the kind of the parts
     * @param layer    the layer, the key segment after the kind's name
     * @return the parts by key, sorted; empty if the document does not exist or has no such parts
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document is not stored in parts, its type has no such kind, or the layer
     *                                  is not one key segment
     */
    @NotNull
    @Unmodifiable
    <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                    @NotNull final PartKind<P> kind,
                                    @NotNull final String layer);
}
