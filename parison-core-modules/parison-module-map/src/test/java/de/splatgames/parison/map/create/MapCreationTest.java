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
package de.splatgames.parison.map.create;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.create.CreateMap;
import de.splatgames.parison.map.api.create.CreatedMap;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests making a map from a Tiled file a module ships: the map is stored with its objects, the answer names them, and
 * a file the project could not hold makes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapCreationTest {

    /**
     * A small map with two named points and a named area.
     */
    @NotNull
    private static final String PIER = """
            <?xml version="1.0" encoding="UTF-8"?>
            <map version="1.10" orientation="orthogonal" renderorder="right-down" width="12" height="8" \
            tilewidth="16" tileheight="16" infinite="0" nextlayerid="2" nextobjectid="4">
             <objectgroup id="1" name="Places">
              <object id="1" name="pier" x="16" y="48" width="160" height="32"/>
              <object id="2" name="mira" x="40" y="64">
               <point/>
              </object>
              <object id="3" name="tom" x="120" y="64">
               <point/>
              </object>
             </objectgroup>
            </map>
            """;

    /**
     * Creates the test class.
     */
    MapCreationTest() {
        // Nothing to initialize.
    }

    /**
     * A map from a file is stored with its objects, and the answer names each named object.
     */
    @Test
    @DisplayName("a map from a file is stored with its objects and names them")
    void fromFile() {
        final ActionRunResult<CreatedMap> result = run(CreateMap.named("Pier").from(PIER));

        result.applied().assertStored();
        final CreatedMap created = result.requireOutput();
        assertThat(result.applied().created()).hasSize(1);
        assertThat(result.applied().created().getFirst().id()).isEqualTo(created.id());
        final TileMap map = result.applied().document(MapApi.MAP, created.id());
        assertThat(map.head().width()).isEqualTo(12);
        assertThat(created.places()).containsOnlyKeys("pier", "mira", "tom");
        final Map<String, MapObject> objects = map.objects().values().iterator().next().objects();
        assertThat(objects.get(created.places().get("mira")).name()).isEqualTo("mira");
        assertThat(objects.get(created.places().get("tom")).x()).isEqualTo(120.0);
    }

    /**
     * Without a file, the map is the empty map of a new document.
     */
    @Test
    @DisplayName("without a file the map starts empty")
    void empty() {
        final ActionRunResult<CreatedMap> result = run(CreateMap.named("Field"));

        result.applied().assertStored();
        assertThat(result.requireOutput().places()).isEmpty();
        assertThat(result.applied().document(MapApi.MAP, result.requireOutput().id())).isEqualTo(TileMap.empty());
    }

    /**
     * A blank name makes nothing.
     */
    @Test
    @DisplayName("a blank name makes nothing")
    void blank() {
        final ActionRunResult<CreatedMap> result = run(CreateMap.named("  ").from(PIER));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
    }

    /**
     * A file that is no map makes nothing and says what is wrong.
     */
    @Test
    @DisplayName("a file that is no map makes nothing")
    void broken() {
        final ActionRunResult<CreatedMap> result = run(CreateMap.named("Pier").from("<map"));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
        assertThat(result.failure()).contains("Pier");
    }

    /**
     * A file that uses a tileset makes nothing, since the tileset's files are not in the project.
     */
    @Test
    @DisplayName("a file that uses a tileset makes nothing")
    void tileset() {
        final String withTiles = PIER.replace(" <objectgroup", " <tileset firstgid=\"1\" source=\"ground.tsx\"/>\n"
                + " <objectgroup");

        final ActionRunResult<CreatedMap> result = run(CreateMap.named("Pier").from(withTiles));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
        assertThat(result.failure()).contains("tileset");
    }

    /**
     * Runs a request.
     *
     * @param request the request
     * @return the result
     */
    @NotNull
    private static ActionRunResult<CreatedMap> run(@NotNull final CreateMap request) {
        return ModuleTester.of(MapModule.class).action(CreateMap.ACTION).run(request);
    }
}
