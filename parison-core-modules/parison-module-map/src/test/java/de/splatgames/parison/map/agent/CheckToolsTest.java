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

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.agent.MapChecking.Cell;
import de.splatgames.parison.map.api.agent.MapChecking.FindRoute;
import de.splatgames.parison.map.api.agent.MapChecking.ListProblems;
import de.splatgames.parison.map.api.agent.MapChecking.ProblemsFound;
import de.splatgames.parison.map.api.agent.MapChecking.RouteFound;
import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the checking tools: problems and routes count what other modules contribute, as in the editor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CheckToolsTest {

    /**
     * The module under test.
     */
    private static final ModuleTester MAPS = ModuleTester.of(MapModule.class);

    /**
     * A contributor.
     */
    private static final ModuleId NPCS = ModuleId.of("acme.npcs");

    @Test
    @DisplayName("lists contributed problems errors first, within the limit, with where they are")
    void listsProblems() {
        final MapCheck check = context -> List.of(
                MapProblem.of(MapProblem.Severity.WARNING, "lonely-bush", LocalizedText.of("The bush is alone"))
                        .onObject("objects", MapFixtures.BUSH),
                MapProblem.of(MapProblem.Severity.ERROR, "no-spawn", LocalizedText.of("The map has no spawn")),
                MapProblem.of(MapProblem.Severity.INFO, "dark", LocalizedText.of("A dark corner"))
                        .onLayer("ground").atCell(new CellPoint(3, 4)));
        final Services services = services(Extensions.from(List.of(Contributed.of(MapApi.CHECKS, NPCS, check))));

        final ProblemsFound all = MAPS.tool(MapAgent.PROBLEMS_LIST).documents(MapFixtures.village())
                .services(services).call(new ListProblems(MapFixtures.VILLAGE, 10)).requireOutput();
        final ProblemsFound one = MAPS.tool(MapAgent.PROBLEMS_LIST).documents(MapFixtures.village())
                .services(services).call(new ListProblems(MapFixtures.VILLAGE, 1)).requireOutput();

        assertThat(all.problems()).extracting(ProblemsFound.Problem::code)
                .containsExactly("no-spawn", "lonely-bush", "dark");
        assertThat(all.problems().get(1).object()).contains(MapFixtures.BUSH);
        assertThat(all.problems().get(2)).isEqualTo(new ProblemsFound.Problem(MapProblem.Severity.INFO, "dark",
                "A dark corner", Optional.of("ground"), Optional.empty(), Optional.of(3), Optional.of(4),
                "acme.npcs"));
        assertThat(all.more()).isFalse();
        assertThat(one.problems()).hasSize(1);
        assertThat(one.more()).isTrue();
    }

    @Test
    @DisplayName("without the service, the module's own checks answer over the call's documents")
    void checksWithoutTheService() {
        final ProblemsFound found = MAPS.tool(MapAgent.PROBLEMS_LIST).documents(MapFixtures.village())
                .call(new ListProblems(MapFixtures.VILLAGE, 10)).requireOutput();

        assertThat(found.problems()).isEmpty();
        assertThat(MAPS.tool(MapAgent.PROBLEMS_LIST).call(new ListProblems(MapFixtures.VILLAGE, 10)).failure())
                .startsWith("There is no map");
    }

    @Test
    @DisplayName("finds a route, and none to a cell contributed walkability walls in")
    void findsRoutes() {
        final WalkabilitySource ring = (context, walker, cells) -> {
            for (int x = 9; x <= 11; x++) {
                for (int y = 9; y <= 11; y++) {
                    if (x != 10 || y != 10) {
                        cells.block(x, y);
                    }
                }
            }
        };
        final Services services = services(Extensions.from(List.of(Contributed.of(MapApi.WALKABILITY, NPCS, ring))));

        final RouteFound straight = MAPS.tool(MapAgent.ROUTE_FIND).documents(MapFixtures.village()).services(services)
                .call(new FindRoute(MapFixtures.VILLAGE, new Cell(0, 0), new Cell(3, 0), Optional.empty(),
                        Optional.of(false))).requireOutput();
        final RouteFound walled = MAPS.tool(MapAgent.ROUTE_FIND).documents(MapFixtures.village()).services(services)
                .call(new FindRoute(MapFixtures.VILLAGE, new Cell(0, 0), new Cell(10, 10), Optional.empty(),
                        Optional.empty())).requireOutput();

        assertThat(straight).isEqualTo(new RouteFound(true, 3, 3.0, List.of(new Cell(0, 0), new Cell(1, 0),
                new Cell(2, 0), new Cell(3, 0)), false));
        assertThat(walled).isEqualTo(new RouteFound(false, 0, 0.0, List.of(), false));
        assertThat(MAPS.tool(MapAgent.ROUTE_FIND).documents(MapFixtures.village()).call(new FindRoute(
                MapFixtures.VILLAGE, new Cell(0, 0), new Cell(1, 1), Optional.of(" "), Optional.empty())).failure())
                .startsWith("A walker has a kind");
    }

    /**
     * Returns the Map module's service over the village with contributions, as Parison opens it for a tool.
     *
     * @param extensions the contributions
     * @return the services
     */
    @NotNull
    private static Services services(@NotNull final Extensions extensions) {
        return Services.of(ServiceCall.of("test-project", new ServiceCaller("Test person", MapApi.ID),
                ProjectDocuments.of(List.of(MapFixtures.village())), extensions), MAPS.definition().services());
    }
}
