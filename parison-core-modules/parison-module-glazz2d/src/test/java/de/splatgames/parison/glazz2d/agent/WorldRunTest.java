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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.glazz2d.world.WorldExport;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that an agent's view of the world export is the export itself: the same files, the same refusal, and every
 * file described by what it is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorldRunTest {

    @Test
    @DisplayName("the world an agent reads is byte for byte the world an export writes")
    void agreesWithTheExport() throws ToolFailure {
        final TileMap map = seasons();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Harbor", map)));

        final WorldRun.Written written = WorldRun.write(maps(map), context.services(), "m1");

        assertThat(written.refusal()).isNull();
        assertThat(written.files()).isEqualTo(Starely.format(TileMap.class, WorldExport.NAME).write(map, context));
    }

    @Test
    @DisplayName("each file is described as the world file, a chunk or a bitfield of its season, and nothing else")
    void describesEveryFile() throws ToolFailure {
        final TileMap map = seasons();
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Harbor", map)));
        final FileSet files = WorldRun.write(maps(map), context.services(), "m1").files();

        final Set<String> seasons = new TreeSet<>();
        int worlds = 0;
        for (final String path : files.paths()) {
            final WorldReading.WorldFile file = WorldTool.describe(path, 1);
            switch (file.kind()) {
                case "world" -> {
                    worlds++;
                    assertThat(path).endsWith(".world");
                }
                case "chunk" -> assertThat(path).startsWith(WorldExport.CHUNKS + "/").endsWith(".tmx")
                        .doesNotStartWith(WorldExport.BITFIELDS);
                case "bitfield" -> assertThat(path).startsWith(WorldExport.BITFIELDS + "/").endsWith(".png");
                default -> throw new AssertionError("Unknown kind " + file.kind() + " of " + path);
            }
            file.season().ifPresent(seasons::add);
            assertThat(file.season().isPresent()).as(path)
                    .isEqualTo(path.startsWith(WorldExport.BITFIELDS + "/winter/"));
        }
        assertThat(worlds).isEqualTo(1);
        assertThat(seasons).containsExactly("winter");
    }

    @Test
    @DisplayName("a map the engine cannot read is refused from its head alone, with the format's own words")
    void refusesFromTheHead() throws ToolFailure {
        final TileMap iso = new TestMaps(2, 2).orientation("isometric").build();
        final CountedMaps large = new CountedMaps(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Iso", iso)), true);

        final WorldRun.Written written = WorldRun.write(large.source(), Starely.project(List.of()).services(), "m1");

        assertThat(written.files()).isNull();
        assertThat(written.refusal()).isEqualTo(new WorldExport().refusal(iso).orElseThrow());
        assertThat(written.refusal().instead()).isEqualTo(Optional.of("tmx"));
        assertThat(large.whole()).isZero();
        assertThat(large.heads()).isEqualTo(1);
    }

    @Test
    @DisplayName("a map too large to read whole is judged from its head, and its world is refused in words")
    void largeMapsAreNotReadWhole() {
        final CountedMaps large = new CountedMaps(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Huge",
                seasons())), true);

        assertThatThrownBy(() -> WorldRun.write(large.source(), Starely.project(List.of()).services(), "m1"))
                .isInstanceOf(ToolFailure.class).hasMessageContaining("too large to read whole");
        assertThat(large.heads()).isEqualTo(1);
    }

    @Test
    @DisplayName("a map the caller may not read answers like one that does not exist")
    void hiddenMapsAreMissing() {
        final CountedMaps none = new CountedMaps(List.of(), false);

        assertThatThrownBy(() -> WorldRun.write(none.source(), Starely.project(List.of()).services(), "m1"))
                .isInstanceOf(ToolFailure.class).hasMessageContaining("There is no map m1 you may read");
    }

    /**
     * Returns the reads of a call that holds one map, {@code m1}.
     *
     * @param map the map
     * @return the source
     */
    @NotNull
    private static MapSource maps(@NotNull final TileMap map) {
        return new CountedMaps(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Harbor", map)), false).source();
    }

    /**
     * Builds a map with a base collision and a winter collision.
     *
     * @return the map
     */
    @NotNull
    private static TileMap seasons() {
        return new TestMaps(70, 4)
                .objects("Collision", List.of(), new double[] {0, 0, 2, 1})
                .objects("Collision Winter", List.of(Property.string("season", "winter")), new double[] {10, 10, 1, 1})
                .build();
    }
}
