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

package de.splatgames.parison.map.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationQuery;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.tiled.StarelyCorpusTest;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The service {@link MapApi#MAPS} on Starely's largest map: how long its locations, walkability, a route between two of
 * its
 * locations and its problems take.
 *
 * <p>The map is read on its own, without its tilesets, so only its collision layer blocks walkers. The figures are
 * printed for the record; the assertions hold what must be true of any answer. Without Starely's repository beside
 * this one the test is skipped.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("corpus")
class MasterMapServiceTest {

    @Test
    @DisplayName("locations, walkability, a route across the map and the problems of the master map")
    void answersOnTheMaster() throws IOException {
        final Path master = StarelyCorpusTest.MAP.resolve("Map - Sonnenbach.tmx");
        Assumptions.assumeTrue(Files.isRegularFile(master), "Starely's master map is not at " + master);
        final TileMap map = ModuleTester.of(MapModule.class).importFile(MapApi.MAP, "Map - Sonnenbach.tmx",
                Files.readAllBytes(master), FormatContext.empty());
        final MapsService service = new MapsService(ServiceCall.of("p1", new ServiceCaller("person-1",
                ModuleId.of("acme.npcs")), ProjectDocuments.of(List.of(new ProjectDocument<>(MapApi.MAP, "master",
                "Sonnenbach", map))), Extensions.none()));

        long start = System.nanoTime();
        final List<Location> listed = service.locations(LocationQuery.all().limitedTo(LocationQuery.MAX_LIMIT));
        final int locations = listed.size();
        final long locationsMillis = (System.nanoTime() - start) / 1_000_000;

        start = System.nanoTime();
        final Walkability walkability = service.walkability("master", Walker.PERSON).orElseThrow();
        final long walkMillis = (System.nanoTime() - start) / 1_000_000;

        final List<CellPoint> places = listed.stream().map(Location::cell).filter(cell -> !walkability.blocked(
                cell.x(), cell.y())).toList();
        // Starely's interiors and fenced areas are regions of their own; the route is searched from a location of the
        // village towards the last locations of the list until one is reachable, each search timed on its own.
        final CellPoint from = places.get(Math.min(50, places.size() - 1));
        Optional<Route> route = Optional.empty();
        CellPoint to = from;
        long routeMillis = 0;
        for (int index = places.size() - 1; index > 0 && route.isEmpty() && index > places.size() - 40; index--) {
            to = places.get(index);
            start = System.nanoTime();
            route = service.route("master", from, to, Walker.PERSON);
            routeMillis = (System.nanoTime() - start) / 1_000_000;
        }

        start = System.nanoTime();
        final List<MapProblem> problems = service.problems("master");
        final long problemsMillis = (System.nanoTime() - start) / 1_000_000;

        System.out.printf("Master map service: %d locations (first 1000) in %d ms; walkability of %d cells, %d "
                + "blocked, in %d ms%n", locations, locationsMillis, walkability.area().cells(),
                walkability.blockedCount(), walkMillis);
        System.out.printf("Master map service: route %s to %s: %s in %d ms; %d problems in %d ms%n", from, to,
                route.map(found -> found.steps() + " steps, cost " + Math.round(found.cost())).orElse("none"),
                routeMillis, problems.size(), problemsMillis);
        assertThat(locations).isEqualTo(LocationQuery.MAX_LIMIT);
        assertThat(walkability.blockedCount()).isPositive();
        assertThat(route).as("a route from %s to one of the last locations", from).isPresent();
        route.orElseThrow().cells().forEach(cell -> assertThat(walkability.blocked(cell.x(), cell.y())).isFalse());
        assertThat(route.orElseThrow().cells().getFirst()).isEqualTo(from);
        assertThat(route.orElseThrow().cells().getLast()).isEqualTo(to);
    }
}
