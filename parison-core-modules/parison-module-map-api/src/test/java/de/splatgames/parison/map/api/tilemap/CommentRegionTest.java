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

package de.splatgames.parison.map.api.tilemap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the anchor of comments on maps: its stored form, its round trip and its refusals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CommentRegionTest {

    /**
     * Reads the JSON of the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("every kind of mark, the layer, the bounds and the view are written and read back as stored")
    void roundTrip() {
        final String stored = "{\"marks\":[{\"kind\":\"rect\",\"x\":0,\"y\":180,\"width\":9,\"height\":24},"
                + "{\"kind\":\"cells\",\"cells\":[[7,204],[0,209]]},{\"kind\":\"pin\",\"at\":[32.5,16.0]},"
                + "{\"kind\":\"lasso\",\"points\":[[0.0,0.0],[16.0,0.0],[8.0,8.0]]},"
                + "{\"kind\":\"arrow\",\"from\":[810.0,2887.0],\"to\":[823.0,2858.0]},"
                + "{\"kind\":\"sketch\",\"points\":[[1555.0,30.0],[1561.0,10.0]],\"color\":\"#ffe240\","
                + "\"width\":3.0}],\"layer\":\"ground\",\"bounds\":{\"x\":0,\"y\":180,\"width\":9,\"height\":24},"
                + "\"view\":{\"x\":640.0,\"y\":2944.0,\"zoom\":2.0,\"variants\":{\"season\":\"winter\"},"
                + "\"layers\":[\"ground\",\"trees\"]}}";

        final CommentRegion region = decode(stored);

        assertThat(region.marks()).extracting(CommentRegion.Mark::kind)
                .containsExactly("rect", "cells", "pin", "lasso", "arrow", "sketch");
        assertThat(region.first(CommentRegion.Rect.class)).contains(new CommentRegion.Rect(new CellRect(0, 180, 9,
                24)));
        assertThat(region.layer()).contains("ground");
        assertThat(region.view().orElseThrow().variants()).containsExactly(Map.entry("season", "winter"));
        assertThat(encode(region)).isEqualTo(stored);
        assertThat(CommentRegion.TYPE.id()).isEqualTo("core.map:comment-region");
        assertThat(CommentRegion.ANCHOR.type()).isEqualTo(CommentRegion.TYPE);
    }

    @Test
    @DisplayName("a region of one rectangle needs no layer or view, and a layer can be added")
    void ofOneRectangle() {
        final CommentRegion region = CommentRegion.of(new CellRect(2, 180, 1, 1));

        assertThat(encode(region)).isEqualTo("{\"marks\":[{\"kind\":\"rect\",\"x\":2,\"y\":180,\"width\":1,"
                + "\"height\":1}],\"bounds\":{\"x\":2,\"y\":180,\"width\":1,\"height\":1}}");
        assertThat(region.withLayer("roof").layer()).contains("roof");
        assertThat(region.withLayer(null).layer()).isEmpty();
        final ContributedPayload payload = CommentRegion.ANCHOR.payload(CommentRegion.CURRENT, region);
        assertThat(CommentRegion.ANCHOR.read(payload).result()).contains(region);
    }

    @Test
    @DisplayName("refuses what breaks the rules, naming the field")
    void refuses() {
        assertThat(error("[]")).isEqualTo("A region is a map with the field marks");
        assertThat(error("{}")).isEqualTo("A region needs marks, a list");
        assertThat(error("{\"marks\":[]}")).isEqualTo("A region has 1 to 64 marks, not 0");
        assertThat(error("{\"marks\":[{\"kind\":\"circle\"}]}"))
                .isEqualTo("A mark is rect, cells, pin, lasso, arrow or sketch, not circle");
        assertThat(error("{\"marks\":[{\"kind\":\"rect\",\"x\":0,\"y\":0,\"width\":0,\"height\":1}]}"))
                .startsWith("A rectangle of cells is at least 1 by 1");
        assertThat(error("{\"marks\":[{\"kind\":\"rect\",\"x\":0.5,\"y\":0,\"width\":1,\"height\":1}]}"))
                .isEqualTo("The rect needs x, a whole number");
        assertThat(error("{\"marks\":[{\"kind\":\"cells\",\"cells\":[[1]]}]}"))
                .isEqualTo("A cell is [column, row], two whole numbers");
        assertThat(error("{\"marks\":[{\"kind\":\"lasso\",\"points\":[[0,0],[1,1]]}]}"))
                .isEqualTo("A lasso has at least three points, not 2");
        assertThat(error("{\"marks\":[{\"kind\":\"pin\",\"at\":[1e10,0]}]}"))
                .startsWith("A coordinate is finite and within 1000000000 of the origin");
        assertThat(error("{\"marks\":[{\"kind\":\"sketch\",\"points\":[[0,0]],\"color\":\"red\",\"width\":2}]}"))
                .isEqualTo("A sketch's color is #rrggbb, not red");
        assertThat(error("{\"marks\":[{\"kind\":\"sketch\",\"points\":[[0,0]],\"color\":\"#ff0000\",\"width\":0}]}"))
                .isEqualTo("A sketch's width is 1 to 64 pixels, not 0.0");
        assertThat(error("{\"marks\":[{\"kind\":\"pin\",\"at\":[0,0]}],\"view\":{\"x\":0,\"y\":0,\"zoom\":0}}"))
                .isEqualTo("A view's zoom is above 0 and at most 64, not 0.0");
        assertThat(error("{\"marks\":[{\"kind\":\"pin\",\"at\":[0,0]}],\"layer\":\"\"}"))
                .isEqualTo("The layer has 1 to 128 characters");
    }

    @Test
    @DisplayName("holds the limits of marks, cells and points: at the limit and one over")
    void limits() {
        final List<CellPoint> cells = new ArrayList<>();
        for (int index = 0; index < CommentRegion.MAX_CELLS; index++) {
            cells.add(new CellPoint(index, 0));
        }
        final CommentRegion full = new CommentRegion(List.of(new CommentRegion.Cells(cells)), Optional.empty(),
                Optional.empty(), Optional.empty());
        assertThat(decode(encode(full))).isEqualTo(full);
        final List<CellPoint> more = new ArrayList<>(cells);
        more.add(new CellPoint(-1, 0));
        assertThatThrownBy(() -> new CommentRegion(List.of(new CommentRegion.Cells(more)), Optional.empty(),
                Optional.empty(), Optional.empty())).isInstanceOf(IllegalArgumentException.class);
        final List<CommentRegion.Mark> marks = new ArrayList<>();
        for (int index = 0; index <= CommentRegion.MAX_MARKS; index++) {
            marks.add(new CommentRegion.Pin(new CommentRegion.At(index, 0)));
        }
        assertThatThrownBy(() -> new CommentRegion(marks, Optional.empty(), Optional.empty(), Optional.empty()))
                .hasMessage("A region has 1 to 64 marks, not 65");
        assertThat(new CommentRegion(marks.subList(0, CommentRegion.MAX_MARKS), Optional.empty(), Optional.empty(),
                Optional.empty()).marks()).hasSize(64);
    }

    /**
     * Decodes a region.
     *
     * @param json the stored form
     * @return the region
     */
    @NotNull
    private static CommentRegion decode(@NotNull final String json) {
        return CommentRegion.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree(json)).getOrThrow(AssertionError::new);
    }

    /**
     * Encodes a region.
     *
     * @param region the region
     * @return the stored form as compact JSON
     */
    @NotNull
    private static String encode(@NotNull final CommentRegion region) {
        final JsonNode node = CommentRegion.CODEC.encodeStart(JsonNodeOps.INSTANCE, region)
                .getOrThrow(AssertionError::new);
        return node.toString();
    }

    /**
     * Returns the message a stored form is refused with.
     *
     * @param json the stored form
     * @return the message
     */
    @NotNull
    private static String error(@NotNull final String json) {
        return CommentRegion.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree(json)).error().orElseThrow();
    }
}
