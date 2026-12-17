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
package de.splatgames.parison.glazz2d.contract;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.Route;
import de.splatgames.parison.map.api.Walkability;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The contract's checks and the foot walkability on Starely's master, which the game's own validator passes without
 * an error or a warning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("corpus")
class ContractChecksCorpusTest {

    @Test
    @DisplayName("Starely's master breaks no rule of the contract, and its walkability and routes follow the feet")
    void masterFollowsTheContract() throws IOException {
        Starely.require("Map - Sonnenbach.tmx");
        final ModuleTester maps = ModuleTester.of(MapModule.class);
        final FormatFixture.Builder fixture = FormatFixture.in("map");
        final List<String> tilesets = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(Starely.MAP)) {
            walk.filter(path -> path.toString().endsWith(".tsx")).forEach(path -> tilesets.add("map/"
                    + Starely.MAP.relativize(path).toString().replace('\\', '/')));
        }
        tilesets.sort(null);
        for (final String path : tilesets) {
            fixture.document(id(path), path);
        }
        final TileMap master = maps.importFile(MapApi.MAP, "map/Map - Sonnenbach.tmx",
                Starely.bytes(Starely.require("Map - Sonnenbach.tmx")), fixture.build().context());
        final List<ProjectDocument<?>> documents = new ArrayList<>();
        documents.add(new ProjectDocument<>(MapApi.MAP, "master", "Map - Sonnenbach", master));
        for (final String path : tilesets) {
            final Tileset tileset = maps.importFile(MapApi.TILESET, path, Starely.bytes(Starely.MAP.resolve(
                    path.substring("map/".length()))));
            final String file = path.substring(path.lastIndexOf('/') + 1);
            documents.add(new ProjectDocument<>(MapApi.TILESET, id(path), file.substring(0, file.length() - 4),
                    tileset));
        }
        final Maps service = Starely.project(documents).services().find(MapApi.MAPS, "^1.2").orElseThrow();

        long start = System.nanoTime();
        final List<MapProblem> problems = service.problems("master");
        final long checkMillis = (System.nanoTime() - start) / 1_000_000;
        start = System.nanoTime();
        final Walkability walkability = service.walkability("master", Walker.PERSON).orElseThrow();
        final long walkMillis = (System.nanoTime() - start) / 1_000_000;
        start = System.nanoTime();
        final Optional<Route> route = service.route("master", new CellPoint(330, 230), new CellPoint(360, 250),
                Walker.PERSON);
        final long routeMillis = (System.nanoTime() - start) / 1_000_000;
        final List<MapProblem> ours = problems.stream().filter(problem -> problem.source().equals(
                Glazz2dModule.ID.value())).toList();
        System.out.printf("Starely's master: %d problems of the contract in %d ms (%d in all); walkability of %d "
                        + "cells, %d blocked, in %d ms; route %s in %d ms%n", ours.size(), checkMillis,
                problems.size(), walkability.area().cells(), walkability.blockedCount(), walkMillis,
                route.map(found -> found.steps() + " steps").orElse("none"), routeMillis);

        assertThat(ours).extracting(problem -> problem.code() + ": " + problem.message().text()).isEmpty();
        assertThat((long) walkability.blockedCount()).isPositive().isLessThan(walkability.area().cells());
    }

    /**
     * Makes a document id from a path, the same for the same path.
     *
     * @param path the path
     * @return the id
     */
    @NotNull
    private static String id(@NotNull final String path) {
        return UUID.nameUUIDFromBytes(path.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
