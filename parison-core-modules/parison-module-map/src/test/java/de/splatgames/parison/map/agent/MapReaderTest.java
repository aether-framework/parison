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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.agent.MapReader.OpenMap;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.agent.MapReading.CellsRead;
import de.splatgames.parison.map.api.agent.MapReading.ReadCells;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how the agent tools read a large map: listing and opening read no map whole, a region keeps only the chunks
 * it overlaps, and cells and objects are read as parts, never as the whole document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapReaderTest {

    /**
     * The chunks across and down the large map.
     */
    private static final int CHUNKS = 32;

    @Test
    @DisplayName("a region of a large map is read from its parts, keeping only the chunks it overlaps")
    void readsRegionsFromParts() throws ToolFailure {
        final ProjectDocument<TileMap> large = large();
        final PartedContent<?> parts = split(large.content());
        final CountingDocuments documents = new CountingDocuments();
        final SplitParts split = new SplitParts(parts);
        final MapReader reader = new MapReader(documents, type -> List.of(), Heads.none(), split);
        final OpenMap map = new OpenMap(MapFixtures.WILDS, "Large", large.content().head());

        final Grid region = reader.cells(map, MapApi.TILES, "decoration", new CellRect(-40, 500, 50, 20));

        assertThat(documents.reads).hasValue(0);
        assertThat(split.reads).containsExactly("tiles/decoration");
        assertThat(region.chunkCount()).isEqualTo(4);
        assertThat(region.get(-1, 511)).isEqualTo(cell(-1, 511));
        assertThat(region.get(9, 519)).isEqualTo(cell(9, 519));
        assertThat(reader.objects(map, "decoration").isEmpty()).isTrue();
        assertThat(documents.reads).hasValue(0);
    }

    @Test
    @DisplayName("a large map stored in parts is listed and opened from its listing and head, never read whole")
    void listsAndOpensLargeMapsWithoutWholeReads() throws ToolFailure {
        final ProjectDocument<TileMap> large = large();
        final PartedContent<?> parts = split(large.content());
        final CountingDocuments documents = new CountingDocuments();
        final SplitParts split = new SplitParts(parts);
        final Heads heads = new Heads(MapFixtures.WILDS, (MapHead) parts.head());
        final List<ListedDocument> listing = List.of(new ListedDocument(MapApi.MAP, "zz-other", "Zeta"),
                new ListedDocument(MapApi.MAP, MapFixtures.WILDS, "Large"));
        final MapReader reader = new MapReader(documents, type -> type.equals(MapApi.MAP) ? listing : List.of(),
                heads, split);

        assertThat(reader.maps()).extracting(ListedDocument::name).containsExactly("Large", "Zeta");
        final OpenMap map = reader.open(MapFixtures.WILDS);

        assertThat(map.name()).isEqualTo("Large");
        assertThat(map.head()).isEqualTo(large.content().head());
        assertThat(heads.reads).containsExactly(MapFixtures.WILDS);
        assertThat(documents.reads).as("no map is read whole to list or open it").hasValue(0);
        assertThat(split.reads).as("opening reads no part").isEmpty();
        assertThatThrownBy(() -> reader.open("zz-other")).as("a listed map without a readable head is no map")
                .isInstanceOf(ToolFailure.class).hasMessageContaining("maps_list");
        assertThatThrownBy(() -> reader.open("missing")).isInstanceOf(ToolFailure.class);
        assertThat(documents.reads).hasValue(0);
    }

    @Test
    @DisplayName("a tool reads a region of a large map exactly, at the far edge and across chunk borders")
    void readsLargeMaps() {
        final ProjectDocument<TileMap> large = large();

        final CellsRead read = ModuleTester.of(MapModule.class).tool(MapAgent.CELLS_READ).documents(large)
                .call(new ReadCells(MapFixtures.WILDS, "decoration", 30, 990, 4, 3)).requireOutput();

        final List<List<Long>> expected = new ArrayList<>();
        for (int y = 990; y < 993; y++) {
            final List<Long> row = new ArrayList<>();
            for (int x = 30; x < 34; x++) {
                row.add((long) cell(x, y));
            }
            expected.add(row);
        }
        assertThat(read.rows()).isEqualTo(expected);
    }

    /**
     * Returns an infinite map whose decoration fills 32 by 32 chunks, a cell at each chunk's every fourth column.
     *
     * @return the map
     */
    @NotNull
    private static ProjectDocument<TileMap> large() {
        final Grid decoration = new Grid();
        for (int y = -32; y < (CHUNKS - 1) * 32; y++) {
            for (int x = -32; x < (CHUNKS - 1) * 32; x += 4) {
                decoration.set(x, y, cell(x, y));
            }
        }
        return new ProjectDocument<>(MapApi.MAP, MapFixtures.WILDS, "Large", new TileMap(MapFixtures.head(true),
                new TreeMap<>(Map.of("decoration", decoration)), new TreeMap<>(), new TreeMap<>()));
    }

    /**
     * Returns the value the large map holds at a cell.
     *
     * @param x the column
     * @param y the row
     * @return a tile of the map, or 0 between the filled columns and outside the filled square
     */
    private static int cell(final int x, final int y) {
        final int end = (CHUNKS - 1) * 32;
        final boolean inside = x >= -32 && y >= -32 && x < end && y < end;
        return inside && Math.floorMod(x, 4) == 0 ? 1 + Math.floorMod(x * 31 + y, MapFixtures.TILES) : 0;
    }

    /**
     * Splits a map into its stored parts, as the Map module stores it.
     *
     * @param map the map
     * @return the head and parts
     */
    @NotNull
    private static PartedContent<?> split(@NotNull final TileMap map) {
        final DocumentParts<TileMap, ?> parts = ModuleTester.of(MapModule.class).definition().document(MapApi.MAP)
                .orElseThrow().parts();
        return parts.split(map);
    }

    /**
     * Documents that count whole reads and hold nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingDocuments implements ProjectDocuments {

        /**
         * The whole reads so far.
         */
        private final AtomicInteger reads = new AtomicInteger();

        /**
         * Counts a whole read and finds nothing.
         *
         * @param <T>  the Java type of the content
         * @param type the document type
         * @return no documents
         */
        @NotNull
        @Override
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            this.reads.incrementAndGet();
            return List.of();
        }
    }

    /**
     * Heads answered for one map, counting each read.
     *
     * @param id    the map that has a head
     * @param head  its head
     * @param reads the documents whose head was read, in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Heads(@NotNull String id, @NotNull MapHead head, @NotNull List<String> reads)
            implements MapReader.Heads {

        /**
         * Creates heads for one map.
         *
         * @param id   the map
         * @param head its head
         */
        Heads(@NotNull final String id, @NotNull final MapHead head) {
            this(id, head, new ArrayList<>());
        }

        /**
         * Returns heads of no map.
         *
         * @return the heads
         */
        @NotNull
        static Heads none() {
            return new Heads("", MapFixtures.head(true));
        }

        /**
         * Counts a head read and answers it for the one map.
         *
         * @param <H>      the Java type of the head
         * @param document the document
         * @param head     the class of the head
         * @return the head of the one map, empty for any other
         */
        @NotNull
        @Override
        public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
            this.reads.add(document.id());
            return document.id().equals(this.id) ? Optional.of(head.cast(this.head)) : Optional.empty();
        }
    }

    /**
     * Parts answered from a split map, counting each read.
     *
     * @param parts the split map
     * @param reads the kinds and layers read, in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SplitParts(@NotNull PartedContent<?> parts, @NotNull List<String> reads)
            implements MapReader.Parts {

        /**
         * Creates the parts of a split map.
         *
         * @param parts the split map
         */
        SplitParts(@NotNull final PartedContent<?> parts) {
            this(parts, new ArrayList<>());
        }

        /**
         * Counts a part read and answers from the split map.
         *
         * @param <P>      the Java type of the kind's content
         * @param document the document
         * @param kind     the kind of the parts
         * @param layer    the layer
         * @return the parts of the kind and layer
         */
        @NotNull
        @Override
        public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                               @NotNull final PartKind<P> kind,
                                               @NotNull final String layer) {
            this.reads.add(kind.name() + "/" + layer);
            final SortedMap<PartKey, P> found = new TreeMap<>();
            this.parts.parts(kind).forEach((key, value) -> {
                if (key.value().startsWith(kind.name() + "/" + layer + "/")) {
                    found.put(key, value);
                }
            });
            return found;
        }
    }
}
