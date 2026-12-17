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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads maps for the agent tools: the one place that decides how a map's head, a region of its cells and the objects
 * of a layer are read from what a call offers.
 *
 * <p>Cells and objects are read as parts of one layer and kept only where they cover the region asked for, so what a
 * tool answers is proportional to the region, never to the map. Listing and opening never read a map whole either:
 * the list comes from {@link ToolCall#listed}, which also holds maps too large to read whole, and a map's head from
 * {@link ToolCall#head}, which reads none of its parts. Only {@link #whole} reads a map whole, for the answers that
 * need every cell and object.
 *
 * <p>Instances belong to one call and are not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapReader {

    /**
     * The documents of the call.
     */
    @NotNull
    private final ProjectDocuments documents;

    /**
     * Lists the call's documents of a type, also those too large to read whole.
     */
    @NotNull
    private final Function<DocumentType<?>, List<ListedDocument>> listed;

    /**
     * Reads the head of a document stored in parts.
     */
    @NotNull
    private final Heads heads;

    /**
     * Reads parts of the call's documents.
     */
    @NotNull
    private final Parts parts;

    /**
     * Creates a reader.
     *
     * @param documents the documents of the call, read whole
     * @param listed    lists the call's documents of a type, as {@link ToolCall#listed} does
     * @param heads     reads the head of a document stored in parts, as {@link ToolCall#head} does
     * @param parts     reads parts of the call's documents
     * @throws NullPointerException if an argument is {@code null}
     */
    public MapReader(@NotNull final ProjectDocuments documents,
                     @NotNull final Function<DocumentType<?>, List<ListedDocument>> listed,
                     @NotNull final Heads heads,
                     @NotNull final Parts parts) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.listed = Objects.requireNonNull(listed, "listed");
        this.heads = Objects.requireNonNull(heads, "heads");
        this.parts = Objects.requireNonNull(parts, "parts");
    }

    /**
     * Returns a reader of a tool call's maps.
     *
     * @param call the call
     * @return the reader
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public static MapReader of(@NotNull final ToolCall<?> call) {
        Objects.requireNonNull(call, "call");
        return new MapReader(call.documents(), call::listed, call::head, call::parts);
    }

    /**
     * Lists the maps the caller may read, by name and then id, without reading any of them.
     *
     * @return the maps, also those too large to read whole
     */
    @NotNull
    @Unmodifiable
    public List<ListedDocument> maps() {
        final List<ListedDocument> maps = new ArrayList<>(this.listed.apply(MapApi.MAP));
        maps.sort(Comparator.comparing(ListedDocument::name).thenComparing(ListedDocument::id));
        return List.copyOf(maps);
    }

    /**
     * Opens a map: its id, name and head, read without any of its parts.
     *
     * @param id the map's id
     * @return the map
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws ToolFailure          if the caller has no map with the id to read
     */
    @NotNull
    public OpenMap open(@NotNull final String id) throws ToolFailure {
        Objects.requireNonNull(id, "id");
        for (final ListedDocument map : this.listed.apply(MapApi.MAP)) {
            if (map.id().equals(id)) {
                final Optional<MapHead> head = this.heads.head(map.ref(), MapHead.class);
                if (head.isPresent()) {
                    return new OpenMap(id, map.name(), head.get());
                }
            }
        }
        throw new ToolFailure("There is no map " + id + " you may read; maps_list lists the maps");
    }

    /**
     * Reads a whole map, for answers that need every cell and object, such as checks and routes.
     *
     * @param id the map's id
     * @return the map
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws ToolFailure          if the caller has no map with the id to read
     */
    @NotNull
    public ProjectDocument<TileMap> whole(@NotNull final String id) throws ToolFailure {
        Objects.requireNonNull(id, "id");
        for (final ProjectDocument<TileMap> document : this.documents.documents(MapApi.MAP)) {
            if (document.id().equals(id)) {
                return document;
            }
        }
        throw new ToolFailure("There is no map " + id + " you may read, or it is too large to read whole; "
                + "maps_list lists the maps");
    }

    /**
     * Reads the cells of a layer that lie in a region.
     *
     * @param map   the map
     * @param kind  the layer's grid kind, {@link MapApi#TILES} or {@link MapApi#DATA}
     * @param layer the layer's id
     * @param area  the region
     * @return a grid holding the chunks that overlap the region, and no others
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Grid cells(@NotNull final OpenMap map,
                      @NotNull final PartKind<GridChunk> kind,
                      @NotNull final String layer,
                      @NotNull final CellRect area) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(area, "area");
        final int left = Math.floorDiv(area.x(), GridChunk.SIZE);
        final int top = Math.floorDiv(area.y(), GridChunk.SIZE);
        final int right = Math.floorDiv(area.x() + area.width() - 1, GridChunk.SIZE);
        final int bottom = Math.floorDiv(area.y() + area.height() - 1, GridChunk.SIZE);
        final PartedContent.Builder<String> content = PartedContent.builder("");
        for (final Map.Entry<PartKey, GridChunk> part : this.parts.parts(map.ref(), kind, layer).entrySet()) {
            final int[] at = Grid.chunkOf(part.getKey(), kind, layer);
            if (at != null && at[0] >= left && at[0] <= right && at[1] >= top && at[1] <= bottom) {
                content.part(kind, part.getKey(), part.getValue());
            }
        }
        return Grid.fromParts(content.build(), kind, layer);
    }

    /**
     * Reads the objects of an object layer.
     *
     * @param map   the map
     * @param layer the layer's id
     * @return the objects
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ObjectSet<MapObject> objects(@NotNull final OpenMap map, @NotNull final String layer) {
        Objects.requireNonNull(map, "map");
        final SortedMap<PartKey, ObjectBucket<MapObject>> found = this.parts.parts(map.ref(), MapApi.OBJECTS,
                layer);
        final PartedContent.Builder<String> content = PartedContent.builder("");
        found.forEach((key, bucket) -> content.part(MapApi.OBJECTS, key, bucket));
        return ObjectSet.fromParts(content.build(), MapApi.OBJECTS, layer);
    }

    /**
     * Reads the parts of one kind and layer of a document, as {@link ToolCall#parts} does.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Parts {

        /**
         * Reads the parts of one kind and layer of a document.
         *
         * @param <P>      the Java type of the kind's content
         * @param document the document
         * @param kind     the kind of the parts
         * @param layer    the layer
         * @return the parts by key; empty if the document is missing or the caller may not read it
         */
        @NotNull
        @Unmodifiable
        <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                        @NotNull final PartKind<P> kind,
                                        @NotNull final String layer);
    }

    /**
     * Reads the head of a document stored in parts, as {@link ToolCall#head} does.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Heads {

        /**
         * Reads the head of a document stored in parts, without any of its parts.
         *
         * @param <H>      the Java type of the head
         * @param document the document
         * @param head     the class of the head
         * @return the head; empty if the document is missing or the caller may not read it
         */
        @NotNull
        <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head);
    }

    /**
     * A map opened for reading: its id, name and head.
     *
     * @param id   the map's id
     * @param name the map's name
     * @param head the map's head
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpenMap(@NotNull String id, @NotNull String name, @NotNull MapHead head) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OpenMap {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(head, "head");
        }

        /**
         * Returns the map's reference.
         *
         * @return the reference
         */
        @NotNull
        public DocumentRef ref() {
            return DocumentRef.of(this.id);
        }
    }
}
