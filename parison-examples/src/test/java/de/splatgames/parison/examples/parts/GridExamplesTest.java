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

package de.splatgames.parison.examples.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.module.api.parts.object.ObjectEdit;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the examples of {@link GridExamples}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GridExamplesTest {

    @Test
    @DisplayName("the grid and the object set come back from their parts unchanged")
    void roundTrips() {
        final Grid grid = GridExamples.gridSplit();
        assertThat(grid.get(3, 4)).isEqualTo(17);
        assertThat(grid.get(63, 47)).isEqualTo(2);
        assertThat(grid.chunkCount()).isEqualTo(3);

        final ObjectSet<Pin> pins = GridExamples.objectSetSplit();
        assertThat(pins.objects().values()).containsExactly(new Pin("Well", 140.0, 62.0));
    }

    @Test
    @DisplayName("the markers are guarded by the pin kind, the tiles by nothing")
    void guards() {
        assertThat(GridExamples.withGuard().guardOf("pins")).hasValueSatisfying(kind -> assertThat(kind.id())
                .isEqualTo("acme.scenes/pin"));
        assertThat(GridExamples.withGuard().guardOf("tiles")).isEmpty();
        assertThat(GridExamples.withGrid().guardOf("pins")).isEmpty();
    }

    @Test
    @DisplayName("the scene names both its layers with their kinds, and a declaration without them names none")
    void layers() {
        final JsonMapper mapper = JsonMapper.builder().build();
        assertThat(GridExamples.withLayers().layersOf(mapper.readTree("{\"title\":\"Harbor\",\"width\":64,"
                + "\"height\":48}"))).contains(java.util.Map.of("ground", "tiles", "markers", "pins"));
        assertThat(GridExamples.withGrid().layersOf(mapper.readTree("{\"title\":\"Harbor\",\"width\":64,"
                + "\"height\":48}"))).isEmpty();
    }

    @Test
    @DisplayName("the scene's agent rule lets it grow and refuses to shrink it")
    void agentHeadRule() {
        final JsonMapper mapper = JsonMapper.builder().build();
        final JsonNode small = mapper.readTree("{\"title\":\"Harbor\",\"width\":64,\"height\":48}");
        final JsonNode large = mapper.readTree("{\"title\":\"Harbor\",\"width\":80,\"height\":48}");
        assertThat(GridExamples.withAgentHeadRule().checkAgentHead(small, large)).isEmpty();
        assertThat(GridExamples.withAgentHeadRule().checkAgentHead(large, small)).hasValueSatisfying(reason ->
                assertThat(reason).contains("only grows"));
    }

    @Test
    @DisplayName("the rules accept edits inside the scene and reject the others with their reasons")
    void rules() {
        final SceneHead head = new SceneHead("Harbor", 64, 48);
        final GridEdit inside = new GridEdit("ground", 0, 0, 63, 47, 1, List.of(1L));
        final GridEdit outside = new GridEdit("ground", 0, 0, 64, 47, 1, List.of(1L));

        assertThat(GridExamples.gridRule().check(head, inside)).isEmpty();
        assertThat(GridExamples.gridRule().check(head, outside)).contains("out-of-bounds");
        assertThat(GridExamples.gridRule().check(head, new GridEdit("roof", 0, 0, 0, 0, 1, List.of(1L))))
                .contains("unknown-layer");
        assertThat(GridExamples.objectRule().check(head, new ObjectEdit<>("markers", "id", null,
                new Pin("x".repeat(41), 0, 0)))).contains("name-too-long");
        assertThat(GridExamples.withGrid().checkGrid(new JsonMapper().readTree(
                "{\"title\":\"Harbor\",\"width\":64,\"height\":48}"), "tiles", outside)).contains("out-of-bounds");
    }
}
