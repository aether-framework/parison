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
package de.splatgames.parison.module.api.tool;

import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.function.Predicate;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a tool receives for one call: the input, the project, who calls, the documents it may read as the caller may
 * read them, the services of other modules, and the edits to fill.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #documents()} lists only documents of the module's own types and of the modules it depends on
 *       ({@link de.splatgames.parison.module.api.ModuleSpec#dependsOn} or
 *       {@link de.splatgames.parison.module.api.ModuleSpec#optionalDependency}, while that module is loaded), and only
 *       those the caller may read: the person's rights, narrowed by the agent's grant. A document the caller may not
 *       read is not there at all; a tool answers for it exactly as for one that does not exist.</li>
 *   <li>Reading is not changing: edits reach only the module's own documents. A module that extends another reads
 *       that module's documents and changes them through that module's tools; the host refuses an edit to another
 *       module's document and stores nothing of the call.</li>
 *   <li>The documents show stored content only. Pending suggestions are never part of them, so a tool never builds on
 *       a change nobody accepted.</li>
 *   <li>Other modules' data is read through {@link #services()}, with the same narrowing.</li>
 *   <li>The input has been decoded from the agent's arguments and checked against the
 *       {@linkplain ToolField field bounds}; the record's constructor has run.</li>
 *   <li>A document stored in parts, such as a map, is read one layer at a time with {@link #parts}, {@link #grid}
 *       and {@link #objects}, and its head alone with {@link #head}, so a tool that looks at one layer of a large map
 *       does not load all of it.</li>
 *   <li>{@link #elsewhere(DocumentType, Predicate)} tells whether a document that {@link #documents()} does not offer
 *       already holds what the tool is about to make a second time.</li>
 *   <li>The call is valid while the provider runs and must not be kept beyond it.</li>
 * </ul>
 *
 * <p>Instances are confined to the provider's thread. Parison implements the interface; a module's tests run tools
 * through {@link de.splatgames.parison.module.api.testing.ModuleTester#tool(ToolRef)}.
 *
 * @param <I> the input record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolProvider
 */
@ApiStatus.NonExtendable
public interface ToolCall<I extends Record> {

    /**
     * Returns the input the agent sent.
     *
     * @return the input
     */
    @NotNull
    I input();

    /**
     * Returns the project the tool works in.
     *
     * @return the project's id
     */
    @NotNull
    String project();

    /**
     * Returns who calls.
     *
     * @return the person's display name and the agent's name
     */
    @NotNull
    ToolCaller caller();

    /**
     * Returns the documents of the module's own types and of the modules it depends on, as the caller may read them.
     *
     * @return the documents; see the class comment
     */
    @NotNull
    ProjectDocuments documents();

    /**
     * Finds one of the documents the tool may read by its id.
     *
     * <p>The default looks the id up in {@link #documents()}.
     *
     * @param <T>      the content type
     * @param type     the document type
     * @param document the document's id
     * @return the document, or empty if the caller may not read it or it does not exist, which the answer does not
     *         tell apart
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    default <T> Optional<ProjectDocument<T>> find(@NotNull final DocumentType<T> type,
                                                 @NotNull final DocumentRef document) {
        return this.documents().find(type, document);
    }

    /**
     * Tells whether the project already holds something in a document of the module's own, also if the caller cannot
     * read that document or it is in the trash.
     *
     * <p>A tool or an action that makes what it does not find, such as the one row for a text or the one arc of a
     * character, asks this first: otherwise the thing exists twice once the document is restored or somebody sees
     * both. The question is put to every document of
     * the type as it is stored now, without the edits of this call, and to those in the trash as long as they can be
     * restored. If several documents match, {@link HeldElsewhere#HIDDEN} goes before {@link HeldElsewhere#SEEN} and
     * that before {@link HeldElsewhere#TRASHED}. A document whose content cannot be read is passed over. Parison always
     * answers; an implementation that cannot answers {@link HeldElsewhere#NOWHERE}.
     *
     * @param <T>   the content type
     * @param type  a document type of the module's own that is stored whole
     * @param holds tells whether a document's complete content holds it, also the rows the caller may not see; what it
     *              learns must not reach the caller. It is called once for every document of the type that is stored
     *              or can still be restored, in an unspecified order, until it answers {@code true} for one that the
     *              caller may not read; a predicate that always answers {@code false} is therefore called for every
     *              document, which lets a tool or an action collect what all of them hold, such as the keys that are
     *              taken
     * @return where it is held
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the type belongs to another module or is stored in parts
     */
    @NotNull
    default <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                        @NotNull final Predicate<? super T> holds) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(holds, "holds");
        return HeldElsewhere.NOWHERE;
    }

    /**
     * Returns the services of other modules, as the caller may read them.
     *
     * @return the services
     */
    @NotNull
    Services services();

    /**
     * Returns the edits of this call, empty when the provider starts.
     *
     * @return the edits, always the same instance during one call
     */
    @NotNull
    ToolEdits edits();
    /**
     * Lists the documents of one type the caller may read, without their content: a type of the module's own or of a
     * module it depends on.
     *
     * <p>Unlike {@link #documents()}, the list also holds documents stored in parts that are too large to read whole;
     * read those with {@link #head(DocumentRef, Class)} and {@link #parts(DocumentRef, PartKind, String)}.
     *
     * @param type the document type, of the module or of a module it depends on
     * @return the documents ordered by name and then id; empty for a type of any other module
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<ListedDocument> listed(@NotNull final DocumentType<?> type);

    /**
     * Returns the head of a document stored in parts, read without any of its parts.
     *
     * <p>The head is what the document keeps beside its parts, such as a map's size, layers and properties; reading it
     * costs the same for a large map as for an empty one. The document is one of {@link #documents()}, except that a
     * document too large to read whole has its head here too: a document the caller may not read, or that does not
     * exist, has none. The head is in the current data version of its module.
     * {@snippet lang=java id=readHead :
     * final Optional<SceneHead> head = call.head(map, SceneHead.class);
     * }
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
     * <p>The document is one of {@link #documents()}: a document the caller may not read, or that does not exist,
     * has no parts. Pending suggestions are never part of them.
     * {@snippet lang=java id=readParts :
     * final SortedMap<PartKey, GridChunk> chunks = call.parts(map, SceneParts.TILES, "ground");
     * }
     *
     * @param <P>      the Java type of the kind's content
     * @param document the document
     * @param kind     the kind of the parts
     * @param layer    the layer, the key segment after the kind's name
     * @return the parts by key, sorted; empty if the document does not exist or has no such parts
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document is not stored in parts or its type has no such kind
     */
    @NotNull
    @Unmodifiable
    <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                    @NotNull final PartKind<P> kind,
                                    @NotNull final String layer);

    /**
     * Returns one grid layer of a document stored in parts, built from its {@linkplain #parts stored chunks}.
     * {@snippet lang=java id=readGrid :
     * final Grid ground = call.grid(map, SceneParts.TILES, "ground");
     * final int tile = ground.get(3, 4);
     * }
     *
     * @param document the document
     * @param kind     the grid kind
     * @param layer    the layer
     * @return a new grid, which the tool may change freely; empty if the document does not exist
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document is not stored in parts or its type has no such kind
     */
    @NotNull
    default Grid grid(@NotNull final DocumentRef document,
                      @NotNull final PartKind<GridChunk> kind,
                      @NotNull final String layer) {
        return Grid.fromParts(content(kind, this.parts(document, kind, layer)), kind, layer);
    }

    /**
     * Returns one object layer of a document stored in parts, built from its {@linkplain #parts stored buckets}.
     * {@snippet lang=java id=readObjects :
     * final ObjectSet<Pin> pins = call.objects(map, SceneParts.PINS, "markers");
     * }
     *
     * @param <O>      the Java type of the objects
     * @param document the document
     * @param kind     the object kind
     * @param layer    the layer
     * @return a new object set, which the tool may change freely; empty if the document does not exist
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document is not stored in parts or its type has no such kind
     */
    @NotNull
    default <O extends Anchored> ObjectSet<O> objects(@NotNull final DocumentRef document,
                                                      @NotNull final PartKind<ObjectBucket<O>> kind,
                                                      @NotNull final String layer) {
        return ObjectSet.fromParts(content(kind, this.parts(document, kind, layer)), kind, layer);
    }

    /**
     * Wraps parts of one kind into content with an empty head, for the readers of grids and object sets.
     *
     * @param <P>   the Java type of the kind's content
     * @param kind  the kind
     * @param parts the parts by key
     * @return the content
     */
    @NotNull
    private static <P> PartedContent<String> content(@NotNull final PartKind<P> kind,
                                                     @NotNull final SortedMap<PartKey, P> parts) {
        final PartedContent.Builder<String> content = PartedContent.builder("");
        parts.forEach((key, value) -> content.part(kind, key, value));
        return content.build();
    }
}
