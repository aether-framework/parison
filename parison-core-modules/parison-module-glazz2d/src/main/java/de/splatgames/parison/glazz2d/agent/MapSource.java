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
package de.splatgames.parison.glazz2d.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads the Map module's maps for the Glazz2D module's agent tools and resources: the one place that decides how
 * much of a map is read.
 *
 * <p>The tools ask for as little as they need. The roles of layers and a refusal of the world export need only a
 * map's head ({@link #head(String)}), which is read without any cell or object, so it answers for a map of any size;
 * the export itself needs the whole map ({@link #whole(String)}). A map too large to read whole is absent from the
 * whole read, so a tool that needs it says so instead of reading it piece by piece into memory.
 *
 * <p>Every read goes through the documents of the call, which hold only the maps the person, and the agent, may
 * read; a map they may not read answers exactly like one that does not exist. Nothing here writes.
 *
 * <p>Instances belong to one call and are not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapSource {

    /**
     * The documents of the call.
     */
    @NotNull
    private final ProjectDocuments documents;

    /**
     * Lists the maps of the call without reading them.
     */
    @NotNull
    private final Function<DocumentType<?>, List<ListedDocument>> listed;

    /**
     * Reads the head of a map without its parts.
     */
    @NotNull
    private final Heads heads;

    /**
     * Creates a source over the reads of a call.
     *
     * @param documents the documents of the call
     * @param listed    lists the documents of a type without reading them
     * @param heads     reads the head of a document stored in parts
     */
    MapSource(@NotNull final ProjectDocuments documents,
              @NotNull final Function<DocumentType<?>, List<ListedDocument>> listed,
              @NotNull final Heads heads) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.listed = Objects.requireNonNull(listed, "listed");
        this.heads = Objects.requireNonNull(heads, "heads");
    }

    /**
     * Returns the source of a tool's call.
     *
     * @param call the call
     * @return the source
     */
    @NotNull
    static MapSource of(@NotNull final ToolCall<?> call) {
        return new MapSource(call.documents(), call::listed, call::head);
    }

    /**
     * Returns the source of a resource provider's call.
     *
     * @param call the call
     * @return the source
     */
    @NotNull
    static MapSource of(@NotNull final ResourceCall call) {
        return new MapSource(call.documents(), call::listed, call::head);
    }

    /**
     * Returns the head of a map: its name, its layers, its properties and its tilesets, without its cells and
     * objects.
     *
     * @param id the map's id
     * @return the map's id, name and head
     * @throws ToolFailure if the caller may read no map of that id
     */
    @NotNull
    OpenMap head(@NotNull final String id) throws ToolFailure {
        Objects.requireNonNull(id, "id");
        for (final ListedDocument map : this.listed.apply(MapApi.MAP)) {
            if (map.id().equals(id)) {
                final MapHead head = this.heads.head(map.ref(), MapHead.class).orElseThrow(() -> missing(id));
                return new OpenMap(map.id(), map.name(), head);
            }
        }
        throw missing(id);
    }

    /**
     * Returns a whole map, its cells and objects included.
     *
     * @param id the map's id
     * @return the map
     * @throws ToolFailure if the caller may read no map of that id, or the map is too large to read whole
     */
    @NotNull
    ProjectDocument<TileMap> whole(@NotNull final String id) throws ToolFailure {
        return this.find(id).orElseThrow(() -> new ToolFailure("There is no map " + id + " you may read, or it is "
                + "too large to read whole; the Map module's maps_list lists the maps"));
    }

    /**
     * Returns every map the caller may read whole.
     *
     * @return the maps, ordered by name and then id
     */
    @NotNull
    @Unmodifiable
    List<ProjectDocument<TileMap>> readable() {
        return this.documents.documents(MapApi.MAP);
    }

    /**
     * Returns the documents of the call, for a format that reads the project around a map.
     *
     * @return the documents
     */
    @NotNull
    ProjectDocuments documents() {
        return this.documents;
    }

    /**
     * Finds a map by its id.
     *
     * @param id the map's id
     * @return the map, or empty if the caller may read none of that id
     */
    @NotNull
    private Optional<ProjectDocument<TileMap>> find(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.readable().stream().filter(map -> map.id().equals(id)).findFirst();
    }

    /**
     * Makes the failure for a map the caller may not read or that does not exist; both answer alike.
     *
     * @param id the map's id
     * @return the failure
     */
    @NotNull
    private static ToolFailure missing(@NotNull final String id) {
        return new ToolFailure("There is no map " + id + " you may read; the Map module's maps_list lists the maps");
    }

    /**
     * Reads the head of a document stored in parts, as the calls' {@code head(...)} does.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Heads {

        /**
         * Reads the head of a document stored in parts.
         *
         * @param <H>      the Java type of the head
         * @param document the document
         * @param head     the class of the head
         * @return the head; empty if the caller may not read the document
         */
        @NotNull
        <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head);
    }

    /**
     * A map's head with its document's id and name.
     *
     * @param id   the map's id
     * @param name the map's name
     * @param head the map's head
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OpenMap(@NotNull String id, @NotNull String name, @NotNull MapHead head) {
    }
}
