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

package de.splatgames.parison.server.content.document.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.server.content.history.service.ContentDiff;
import java.util.Random;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link ContentShape}: differences in leaves are kept, moved elements with ids and empty containers are not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContentShapeTest {

    /**
     * Reads the JSON of the tests.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Creates the test.
     */
    ContentShapeTest() {
        // No state.
    }

    @Test
    @DisplayName("a changed, added or removed leaf is a difference in leaves")
    void leavesAreKept() {
        final JsonNode before = json("{\"rows\":[{\"id\":\"a\",\"t\":\"1\"},{\"id\":\"b\",\"t\":\"2\"}],\"n\":1}");

        assertThat(ContentShape.kept(before, before)).isTrue();
        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"a\",\"t\":\"9\"},{\"id\":\"b\",\"t\":\"2\"}],"
                + "\"n\":1}"))).isTrue();
        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"c\",\"t\":\"3\"},{\"id\":\"a\",\"t\":\"1\"},"
                + "{\"id\":\"b\",\"t\":\"2\"}],\"n\":1}"))).isTrue();
        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"b\",\"t\":\"2\"}],\"n\":1}"))).isTrue();
        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"a\",\"t\":\"1\"},{\"id\":\"b\",\"t\":\"2\"}],"
                + "\"n\":[3,1]}"))).isTrue();
    }

    @Test
    @DisplayName("moved elements with ids and empty objects or arrays are differences no leaf names")
    void shapeIsNotKept() {
        final JsonNode before = json("{\"rows\":[{\"id\":\"a\",\"t\":\"1\"},{\"id\":\"b\",\"t\":\"2\"}],\"n\":1}");

        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"b\",\"t\":\"2\"},{\"id\":\"a\",\"t\":\"1\"}],"
                + "\"n\":1}"))).isFalse();
        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"b\",\"t\":\"9\"},{\"id\":\"c\",\"t\":\"3\"},"
                + "{\"id\":\"a\",\"t\":\"1\"}],\"n\":1}"))).isFalse();
        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"a\",\"t\":\"1\"},{\"id\":\"b\",\"t\":\"2\"}],"
                + "\"n\":1,\"e\":{}}"))).isFalse();
        assertThat(ContentShape.kept(before, json("{\"rows\":[{\"id\":\"a\",\"t\":\"1\",\"x\":[]},"
                + "{\"id\":\"b\",\"t\":\"2\"}],\"n\":1}"))).isFalse();
        assertThat(ContentShape.kept(json("{\"e\":{}}"), json("{\"e\":[]}"))).isFalse();
        assertThat(ContentShape.kept(json("{\"e\":{},\"n\":1}"), json("{\"n\":1}"))).isFalse();
    }

    /**
     * Seeds of the random contents.
     *
     * @return the seeds
     */
    @NotNull
    static Stream<Long> seeds() {
        return Seeds.of(5, 17, 29, 43, 59, 71, 89, 107, 131, 157).boxed();
    }

    /**
     * Random edits of leaves are always kept and named by the leaf diff; swapping two elements both sides hold is
     * never kept.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    void randomEditsOfLeavesAreKeptAndMovesAreNot(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 50; round++) {
            final ObjectNode before = rows(random, "r", 2 + random.nextInt(5));
            final ObjectNode after = before.deepCopy();
            final ArrayNode rows = (ArrayNode) after.get("rows");
            final int edits = 1 + random.nextInt(4);
            for (int edit = 0; edit < edits; edit++) {
                switch (random.nextInt(3)) {
                    case 0 -> ((ObjectNode) rows.get(random.nextInt(rows.size()))).put("t", "e" + round + "-" + edit);
                    case 1 -> rows.insert(random.nextInt(rows.size() + 1), row("n" + round + "-" + edit, "new"));
                    default -> {
                        if (rows.size() > 2) {
                            rows.remove(random.nextInt(rows.size()));
                        }
                    }
                }
            }
            assertThat(ContentShape.kept(before, after)).as("seed %d round %d: %s -> %s", seed, round, before, after)
                    .isTrue();
            if (!before.equals(after)) {
                assertThat(ContentDiff.between(before, after)).as("seed %d round %d", seed, round).isNotEmpty();
            }
            final int first = random.nextInt(rows.size());
            final int second = (first + 1 + random.nextInt(rows.size() - 1)) % rows.size();
            final JsonNode moved = rows.get(first);
            rows.set(first, rows.get(second));
            rows.set(second, moved);
            final boolean bothOld = holds(before.get("rows"), rows.get(first).get("id"))
                    && holds(before.get("rows"), rows.get(second).get("id"));
            if (bothOld) {
                assertThat(ContentShape.kept(before, after)).as("seed %d round %d: a swap is a move", seed, round)
                        .isFalse();
            }
        }
    }

    /**
     * Tells whether rows hold an element with an id.
     *
     * @param rows the rows
     * @param id   the id
     * @return {@code true} if one of them has it
     */
    private static boolean holds(@NotNull final JsonNode rows, @NotNull final JsonNode id) {
        for (int index = 0; index < rows.size(); index++) {
            if (rows.get(index).get("id").equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a content with rows.
     *
     * @param random the random source
     * @param prefix the prefix of the ids
     * @param count  the number of rows
     * @return the content
     */
    @NotNull
    private static ObjectNode rows(@NotNull final Random random, @NotNull final String prefix, final int count) {
        final ObjectNode content = JSON.createObjectNode();
        final ArrayNode rows = content.putArray("rows");
        for (int index = 0; index < count; index++) {
            rows.add(row(prefix + index, "t" + random.nextInt(100)));
        }
        return content;
    }

    /**
     * Builds a row.
     *
     * @param id   the id
     * @param text the text
     * @return the row
     */
    @NotNull
    private static ObjectNode row(@NotNull final String id, @NotNull final String text) {
        return JSON.createObjectNode().put("id", id).put("t", text);
    }

    /**
     * Parses JSON.
     *
     * @param text the JSON text
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return JSON.readTree(text);
    }
}
