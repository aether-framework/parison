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
import static org.assertj.core.api.Assertions.tuple;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.glazz2d.fixture.TestMaps;
import de.splatgames.parison.glazz2d.world.WorldExport;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ResourceRun;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the module's agent tools and resources as the server calls them, on fixture maps of the Map module: they read
 * the maps, never change one, and answer exactly what the editor's checks and the export say.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Glazz2dAgentToolsTest {

    /**
     * Returns a tester whose runs read the Map module's documents.
     *
     * @return the tester
     */
    @NotNull
    private static ModuleTester tester() {
        return ModuleTester.of(Glazz2dModule.class).reading(MapModule.class);
    }

    @Test
    @DisplayName("roles: an engine map's layers have their roles by name and class, a plain map's only by class")
    void readsRoles() {
        final TileMap engine = new TestMaps(4, 4)
                .objects("Collision", List.of(), new double[] {0, 0, 2, 1})
                .objects("Collision Winter", List.of(Property.string("season", "winter")))
                .objects("Things", List.of())
                .build();
        final TileMap plain = new TestMaps(4, 4).plain().objects("Collision", List.of()).build();

        final ToolRunResult<RoleReading.RolesRead> read = tester().tool(Glazz2dAgent.LAYER_ROLES_READ)
                .documents(map("m1", "Harbor", engine), map("m2", "Plain", plain))
                .call(new RoleReading.ReadRoles("m1"));

        final RoleReading.RolesRead roles = read.requireOutput();
        assertThat(read.edits()).isEmpty();
        assertThat(roles.engineMap()).isTrue();
        assertThat(roles.layers()).extracting(RoleReading.LayerRead::name, RoleReading.LayerRead::role,
                        RoleReading.LayerRead::season)
                .containsExactly(
                        tuple("Collision", Optional.of(Glazz2dRoles.COLLISION),
                                Optional.empty()),
                        tuple("Collision Winter",
                                Optional.of(Glazz2dRoles.SEASON_COLLISION), Optional.of("winter")),
                        tuple("Things", Optional.empty(), Optional.empty()));
        assertThat(roles.roles()).extracting(RoleReading.RoleRead::name).containsExactlyElementsOf(
                Glazz2dRoles.names());
        final RoleReading.RolesRead other = tester().tool(Glazz2dAgent.LAYER_ROLES_READ)
                .documents(map("m2", "Plain", plain)).call(new RoleReading.ReadRoles("m2")).requireOutput();
        assertThat(other.engineMap()).isFalse();
        assertThat(other.layers().getFirst().role()).isEmpty();
        assertThat(other.layers().getFirst().exportRole()).contains(Glazz2dRoles.COLLISION);
        assertThat(other.why()).contains("env.tod.stops");
    }

    @Test
    @DisplayName("roles of a large map come from its head alone, never from a whole read")
    void rolesOfLargeMapsReadTheHeadOnly() throws ToolFailure {
        final CountedMaps large = new CountedMaps(List.of(new ProjectDocument<>(MapApi.MAP, "m1", "Huge",
                new TestMaps(4, 4).objects("Collision", List.of()).build())), true);

        final RoleReading.RolesRead roles = RolesTool.roles(large.source().head("m1"));

        assertThat(roles.layers()).extracting(RoleReading.LayerRead::role)
                .containsExactly(Optional.of(Glazz2dRoles.COLLISION));
        assertThat(large.whole()).isZero();
        assertThat(large.heads()).isEqualTo(1);
    }

    @Test
    @DisplayName("a map the caller may not read is missing, in the same words as one that does not exist")
    void hiddenMapsAreMissing() {
        final ToolRunResult<RoleReading.RolesRead> read = tester().tool(Glazz2dAgent.LAYER_ROLES_READ)
                .call(new RoleReading.ReadRoles("m1"));

        assertThat(read.failure()).isEqualTo("There is no map m1 you may read; the Map module's maps_list lists "
                + "the maps");
    }

    @Test
    @DisplayName("contract: exactly the engine's problems the Map module reports, errors first, with why it applies")
    void checksTheContract() {
        final TileMap engine = new TestMaps(4, 4).objects("Ambient", List.of(), new double[] {0, 0, 2, 1}).build();
        final List<ProjectDocument<?>> project = List.of(map("m1", "Harbor", engine));
        final FormatContext context = Starely.project(project);
        final List<MapProblem> expected = context.services().find(MapApi.MAPS, "^1.2").orElseThrow()
                .problems("m1").stream().filter(problem -> problem.source().equals(Glazz2dModule.ID.value()))
                .toList();

        final ContractReading.ContractRead read = tester().tool(Glazz2dAgent.CONTRACT_PROBLEMS_READ)
                .documents(project.toArray(ProjectDocument<?>[]::new)).services(context.services())
                .call(new ContractReading.ReadContract("m1", Optional.empty())).requireOutput();

        assertThat(read.checked()).isTrue();
        assertThat(expected).isNotEmpty();
        assertThat(read.errors() + read.warnings()).isEqualTo(expected.size());
        final long errors = expected.stream().filter(problem -> problem.severity() == MapProblem.Severity.ERROR)
                .count();
        assertThat((long) read.errors()).isEqualTo(errors);
        assertThat(read.problems()).hasSize(Math.min(expected.size(), ContractReading.MAX_PROBLEMS));
        assertThat(read.more()).isEqualTo(expected.size() > ContractReading.MAX_PROBLEMS);
        assertThat(read.problems()).extracting(ContractReading.Problem::code)
                .isSubsetOf(expected.stream().map(MapProblem::code).toList());
        assertThat(read.problems()).filteredOn(problem -> problem.severity().equals("error"))
                .hasSize((int) Math.min(errors, ContractReading.MAX_PROBLEMS));
        assertThat(read.problems()).extracting(ContractReading.Problem::severity)
                .isSortedAccordingTo((left, right) -> Boolean.compare(!left.equals("error"), !right.equals("error")));
        assertThat(read.problems()).extracting(ContractReading.Problem::severity)
                .allMatch(severity -> severity.equals(MapProblem.Severity.ERROR.name().toLowerCase(Locale.ROOT))
                        || severity.equals("warning"));

        final ContractReading.ContractRead limited = tester().tool(Glazz2dAgent.CONTRACT_PROBLEMS_READ)
                .documents(project.toArray(ProjectDocument<?>[]::new)).services(context.services())
                .call(new ContractReading.ReadContract("m1", Optional.of(1))).requireOutput();
        assertThat(limited.problems()).hasSize(1);
        assertThat(limited.more()).isEqualTo(expected.size() > 1);
    }

    @Test
    @DisplayName("contract: a map without the marker is not checked, and the answer says why")
    void explainsUncheckedMaps() {
        final List<ProjectDocument<?>> project = List.of(map("m1", "Plain", new TestMaps(4, 4).plain().build()));
        final FormatContext context = Starely.project(project);

        final ContractReading.ContractRead read = tester().tool(Glazz2dAgent.CONTRACT_PROBLEMS_READ)
                .documents(project.toArray(ProjectDocument<?>[]::new)).services(context.services())
                .call(new ContractReading.ReadContract("m1", Optional.empty())).requireOutput();

        assertThat(read.checked()).isFalse();
        assertThat(read.why()).contains("env.tod.stops");
        assertThat(read.problems()).isEmpty();
    }

    @Test
    @DisplayName("world: the files listed are exactly those the export writes, and a refused map says why")
    void previewsTheWorld() {
        final TileMap map = new TestMaps(70, 4)
                .objects("Collision", List.of(), new double[] {0, 0, 2, 1})
                .objects("Collision Winter", List.of(Property.string("season", "winter")), new double[] {10, 10, 1, 1})
                .build();
        final TileMap iso = new TestMaps(2, 2).orientation("isometric").build();
        final List<ProjectDocument<?>> project = List.of(map("m1", "Harbor", map), map("m2", "Iso", iso));
        final FormatContext context = Starely.project(project);
        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);

        final WorldReading.WorldRead read = tester().tool(Glazz2dAgent.WORLD_EXPORT_READ)
                .documents(project.toArray(ProjectDocument<?>[]::new)).services(context.services())
                .call(new WorldReading.ReadWorld("m1")).requireOutput();

        assertThat(read.refused()).isEmpty();
        assertThat(read.files()).extracting(WorldReading.WorldFile::path).containsExactlyElementsOf(files.paths());
        assertThat(read.files()).extracting(WorldReading.WorldFile::bytes).containsExactlyElementsOf(
                files.paths().stream().map(path -> (long) files.bytes(path).length).toList());
        assertThat((long) read.chunks())
                .isEqualTo(files.paths().stream().filter(path -> path.endsWith(".tmx")).count());
        assertThat(read.seasons()).containsExactly("winter");
        assertThat(read.collisionLayers()).hasSize(2);
        assertThat(read.address()).contains("parison://projects/test-project/modules/core.glazz2d/maps/m1/world");

        final WorldReading.WorldRead refused = tester().tool(Glazz2dAgent.WORLD_EXPORT_READ)
                .documents(project.toArray(ProjectDocument<?>[]::new)).services(context.services())
                .call(new WorldReading.ReadWorld("m2")).requireOutput();
        assertThat(refused.refused()).contains("The Glazz2D world needs an orthogonal map; this map is isometric.");
        assertThat(refused.instead()).contains("tmx");
        assertThat(refused.files()).isEmpty();
        assertThat(refused.address()).isEmpty();
    }

    @Test
    @DisplayName("world resources: listed maps are readable, every file reads as the export wrote it, and a map "
            + "the caller loses is gone")
    void offersTheWorldFiles() throws ToolFailure {
        final TileMap map = new TestMaps(4, 4).objects("Collision", List.of(), new double[] {0, 0, 2, 1}).build();
        final TileMap iso = new TestMaps(2, 2).orientation("isometric").build();
        final ProjectDocument<TileMap> harbor = map("m1", "Harbor", map);
        final List<ProjectDocument<?>> project = List.of(harbor, map("m2", "Iso", iso));
        final FormatContext context = Starely.project(project);
        final FileSet files = Starely.format(TileMap.class, WorldExport.NAME).write(map, context);
        final ResourceRun lists = tester().resource(Glazz2dAgent.WORLD_FILES)
                .documents(project.toArray(ProjectDocument<?>[]::new)).services(context.services());
        final ResourceRun single = tester().resource(Glazz2dAgent.WORLD_FILE)
                .documents(project.toArray(ProjectDocument<?>[]::new)).services(context.services());

        assertThat(lists.list()).extracting(entry -> entry.uri().value())
                .containsExactly("parison://projects/test-project/modules/core.glazz2d/maps/m1/world");
        lists.assertListedReadable();
        lists.assertForgets(harbor);
        assertThat(lists.read(Map.of("map", "m1")).text()).contains("\"path\":\"world/harbor_0_0.tmx\"");
        for (final String path : files.paths()) {
            final ResourceContent file = single.read(Map.of("map", "m1", "file", path));
            if (path.endsWith(".png")) {
                assertThat(file.bytes()).as(path).isEqualTo(files.bytes(path));
                assertThat(file.mimeType()).isEqualTo("image/png");
            } else {
                assertThat(file.text()).as(path).isEqualTo(files.text(path));
            }
        }
        assertThatThrownBy(() -> single.read(Map.of("map", "m2", "file", "x.tmx")))
                .isInstanceOf(ToolFailure.class).hasMessageContaining("orthogonal");
        assertThatThrownBy(() -> single.read(Map.of("map", "m1", "file", "x.tmx")))
                .isInstanceOf(ToolFailure.class).hasMessageContaining("has no file x.tmx");
    }

    /**
     * Makes a fixture map.
     *
     * @param id   the map's id
     * @param name the map's name
     * @param map  the map
     * @return the fixture
     */
    @NotNull
    private static ProjectDocument<TileMap> map(@NotNull final String id,
                                                @NotNull final String name,
                                                @NotNull final TileMap map) {
        return new ProjectDocument<>(MapApi.MAP, id, name, map);
    }
}
