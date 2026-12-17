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
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Builds the map reads of a call from fixture maps, and counts what a tool read, so a test can tell a head read from a
 * whole one.
 *
 * <p>Instances are not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CountedMaps {

    /**
     * The fixture maps.
     */
    @NotNull
    @Unmodifiable
    private final List<ProjectDocument<TileMap>> maps;

    /**
     * Whether whole reads are refused, as for maps too large to read whole.
     */
    private final boolean large;

    /**
     * How many times the maps were read whole.
     */
    private int whole;

    /**
     * How many heads were read.
     */
    private int heads;

    /**
     * Creates the reads.
     *
     * @param maps  the fixture maps
     * @param large whether the maps are too large to read whole: a whole read finds none of them
     */
    CountedMaps(@NotNull final List<ProjectDocument<TileMap>> maps, final boolean large) {
        this.maps = List.copyOf(maps);
        this.large = large;
    }

    /**
     * Returns a source over the maps that counts its reads.
     *
     * @return the source
     */
    @NotNull
    MapSource source() {
        return new MapSource(new Whole(), this::listed, new Heads());
    }

    /**
     * Returns how many times the maps were read whole.
     *
     * @return the count
     */
    int whole() {
        return this.whole;
    }

    /**
     * Returns how many heads were read.
     *
     * @return the count
     */
    int heads() {
        return this.heads;
    }

    /**
     * Lists the maps without reading them.
     *
     * @param type the document type
     * @return the maps, for the map type
     */
    @NotNull
    private List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
        final List<ListedDocument> listed = new ArrayList<>();
        if (type.equals(MapApi.MAP)) {
            for (final ProjectDocument<TileMap> map : this.maps) {
                listed.add(new ListedDocument(MapApi.MAP, map.id(), map.name()));
            }
        }
        return listed;
    }

    /**
     * Reads the maps whole, and counts the reads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Whole implements ProjectDocuments {

        /**
         * Creates the reads.
         */
        Whole() {
        }

        /**
         * Reads the maps whole, and counts the read.
         *
         * @param <T>  the content type
         * @param type the document type
         * @return the maps for the map type, none if they are too large
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            if (!type.equals(MapApi.MAP)) {
                return List.of();
            }
            CountedMaps.this.whole++;
            return CountedMaps.this.large ? List.of() : (List<ProjectDocument<T>>) (List<?>) CountedMaps.this.maps;
        }
    }

    /**
     * Reads the heads of the maps, and counts the reads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Heads implements MapSource.Heads {

        /**
         * Creates the reads.
         */
        Heads() {
        }

        /**
         * Reads the head of a map, and counts the read.
         *
         * @param <H>      the head type
         * @param document the map
         * @param head     the class of the head
         * @return the head, empty for an unknown map
         */
        @NotNull
        @Override
        public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
            CountedMaps.this.heads++;
            return CountedMaps.this.maps.stream().filter(map -> map.id().equals(document.id())).findFirst()
                    .map(map -> head.cast(map.content().head()));
        }
    }
}
