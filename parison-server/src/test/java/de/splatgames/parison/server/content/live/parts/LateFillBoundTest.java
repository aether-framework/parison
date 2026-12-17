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

package de.splatgames.parison.server.content.live.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Counts the stored states a large late fill loads while the document is locked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LateFillBoundTest {

    /**
     * The grid kind of the document filled.
     */
    private static final PartKind<GridChunk> TILES = Grid.kind("tiles");

    @Test
    @DisplayName("a late fill over 289 chunks with 2,000 states each loads one chunk after the other and at most 5,000 "
            + "states; what it did not load is offered, not painted over")
    void boundsWhatItLoads() {
        final Busy document = new Busy(2_000);
        final Map<String, JsonNode> written = fill().apply(document, marks -> new int[0], painted -> new int[0], true);

        assertThat(document.loaded).isPositive().isLessThanOrEqualTo(5_000);
        assertThat(document.largest).isLessThanOrEqualTo(2_000);
        assertThat(written).as("no cell is taken from somebody whose states were not read").isEmpty();
    }

    @Test
    @DisplayName("a late fill over 289 chunks with few states each reads all of them and paints every other cell")
    void decidesOrdinaryChunksCellByCell() {
        final Busy document = new Busy(3);
        final GridOp fill = fill();
        fill.apply(document, marks -> new int[0], painted -> new int[0], true);

        assertThat(document.loaded).isEqualTo(289 * 3);
        assertThat(fill.echo().path("covered").size()).as("one cell of each chunk the fill holds that corner of")
                .isEqualTo(256 * 3);
    }

    /**
     * Returns a late fill of 512 by 512 cells that lies across chunk borders.
     *
     * @return the edit
     */
    @NotNull
    private static GridOp fill() {
        final ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("part", "tiles").put("layer", "ground").put("x", 1).put("y", 1).put("width", 512)
                .put("height", 512).put("value", 7).put("seen", 1);
        return GridOp.parse(PartOps.GRID_FILL, data, "stroke");
    }

    /**
     * A locked document whose every chunk a colleague painted in many times since, always in its first cell.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Busy implements LivePartsEdit.Context {

        /**
         * How many states each chunk has.
         */
        private final int each;

        /**
         * How many states were loaded in all.
         */
        private int loaded;

        /**
         * The most states loaded at once.
         */
        private int largest;

        /**
         * Creates the document.
         *
         * @param each how many states each chunk has
         */
        private Busy(final int each) {
            this.each = each;
        }

        /**
         * Returns a declaration with the grid alone.
         *
         * @return the declaration
         */
        @NotNull
        @Override
        public DocumentParts<?, ?> parts() {
            return DocumentParts.<String, String>of(Codecs.STRING, head -> PartedContent.builder(head).build(),
                    PartedContent::head).withGrid(TILES, (head, edit) -> Optional.empty());
        }

        /**
         * Returns the head.
         *
         * @return the head, a text
         */
        @NotNull
        @Override
        public JsonNode head() {
            return JsonNodeFactory.instance.stringNode("head");
        }

        /**
         * Returns the version, later than every state.
         *
         * @return the version
         */
        @Override
        public long version() {
            return 10_000;
        }

        /**
         * Returns no part, as if every chunk were empty by now.
         *
         * @param keys the keys
         * @return nothing
         */
        @NotNull
        @Override
        public Map<String, JsonNode> read(@NotNull final Collection<String> keys) {
            return Map.of();
        }

        /**
         * Names every part as written by the colleague since.
         *
         * @param keys the keys
         * @param seen the version
         * @return the keys
         */
        @NotNull
        @Override
        public Set<String> contested(@NotNull final Collection<String> keys, final long seen) {
            return new TreeSet<>(keys);
        }

        /**
         * Returns the states of a part and counts them.
         *
         * @param key   the key
         * @param seen  the version
         * @param limit the most states to load
         * @return the states, at most as many as the limit
         */
        @NotNull
        @Override
        public List<State> later(@NotNull final String key, final long seen, final int limit) {
            final int count = Math.min(limit, this.each);
            this.loaded += count;
            this.largest = Math.max(this.largest, count);
            return IntStream.rangeClosed(1, count).mapToObj(state -> {
                final int[] values = new int[GridChunk.CELLS];
                values[0] = state;
                final ObjectNode chunk = JsonNodeFactory.instance.objectNode();
                chunk.put("cells", GridChunk.of(values).cells());
                return new State(seen + state, true, true, chunk);
            }).toList();
        }

        /**
         * Lists no part.
         *
         * @param prefix the prefix
         * @return nothing
         */
        @NotNull
        @Override
        public List<String> keys(@NotNull final String prefix) {
            return List.of();
        }

        /**
         * Refuses to write a head.
         *
         * @param head the head
         */
        @Override
        public void writeHead(@NotNull final JsonNode head) {
            throw new UnsupportedOperationException("a fill writes no head");
        }

        /**
         * Finds no reference.
         *
         * @param kind    the reference kind's id
         * @param target  the target id
         * @param leaving the objects the edit deletes
         * @return {@code false}
         */
        @Override
        public boolean referenced(@NotNull final String kind,
                                  @NotNull final String target,
                                  @NotNull final Set<String> leaving) {
            return false;
        }
    }
}
