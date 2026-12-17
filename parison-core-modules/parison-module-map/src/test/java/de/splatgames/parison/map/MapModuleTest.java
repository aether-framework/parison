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

package de.splatgames.parison.map;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.map.tiled.ProjectFormat;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.map.tiled.TsxFormat;
import de.splatgames.parison.map.tiled.WorldFormat;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.Stamped;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of the module's declaration, its recognition of Tiled's files and its export as every export does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapModuleTest {

    /**
     * The module under test.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(MapModule.class);

    @Test
    @DisplayName("the map's declaration stamps an object created live with the next Tiled id and raises the head's")
    @SuppressWarnings("unchecked")
    void stampsCreatedObjects() {
        final DocumentParts<TileMap, ?> parts = (DocumentParts<TileMap, ?>) TESTER.definition().documents().get(0)
                .requireParts();
        final JsonNode head = parts.toJson(TileMap.empty()).result().orElseThrow().get(DocumentParts.HEAD);
        final JsonNode object = JsonMapper.builder().build().readTree("{\"x\":32.0,\"y\":48.0,\"tmxId\":9,"
                + "\"order\":\"a0\"}");

        final Stamped<JsonNode, JsonNode> stamped = parts.stampObject(head, MapApi.OBJECTS.name(), "spots",
                "019a0000-0000-7000-8000-000000000001", object).result().orElseThrow();

        assertThat(head.path("nextObjectId").intValue()).isEqualTo(1);
        assertThat(stamped.object().path("tmxId").intValue()).isEqualTo(1);
        assertThat(stamped.head().path("nextObjectId").intValue()).isEqualTo(2);
    }

    @Test
    @DisplayName("the declaration has no problems and names the four document types and their formats")
    void declares() {
        final ModuleDefinition definition = TESTER.definition();

        assertThat(definition.id()).isEqualTo(MapApi.ID);
        assertThat(definition.documents()).extracting(document -> (Object) document.type())
                .containsExactly(MapApi.MAP, MapApi.TILESET, MapApi.WORLD, MapApi.TYPES);
        assertThat(definition.documents().get(0).formats()).extracting(DocumentFormat::name)
                .containsExactly("tmx", "tmx-1-9", "tmx-1-8");
        assertThat(definition.documents().get(1).formats()).extracting(DocumentFormat::name)
                .containsExactly("tsx", "tsx-1-9", "tsx-1-8");
        assertThat(definition.documents().get(2).formats()).extracting(DocumentFormat::name)
                .containsExactly("world");
        assertThat(definition.documents().get(3).formats()).extracting(DocumentFormat::name)
                .containsExactly("tiled-project");
    }

    @Test
    @DisplayName("Tiled's files are recognized by extension and content, each by the format of its version")
    void recognizes() {
        assertThat(TESTER.recognize("maps/Harbor.tmx", bytes("<?xml version=\"1.0\"?>\n<map version=\"1.10\">")))
                .containsExactly(new ModuleTester.Recognized(MapApi.MAP, "tmx"));
        assertThat(TESTER.recognize("ground.tsx", bytes("<tileset name=\"ground\">")))
                .containsExactly(new ModuleTester.Recognized(MapApi.TILESET, "tsx"));
        assertThat(TESTER.recognize("sonnenbach.world", bytes("{\n    \"maps\": []\n}")))
                .containsExactly(new ModuleTester.Recognized(MapApi.WORLD, "world"));
        assertThat(TESTER.recognize("game.tiled-project", bytes("{}")))
                .containsExactly(new ModuleTester.Recognized(MapApi.TYPES, "tiled-project"));
        assertThat(TESTER.recognize("notes.tmx", bytes("not a map"))).isEmpty();
        assertThat(TESTER.recognize("ground.tsx", bytes("<map/>"))).isEmpty();
    }

    @Test
    @DisplayName("a file brought in and exported again is the same file, in the shape each format declares")
    void importsAndExports() {
        final byte[] map = bytes("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<map version=\"1.10\" "
                + "orientation=\"orthogonal\" renderorder=\"right-down\" width=\"1\" height=\"1\" tilewidth=\"8\" "
                + "tileheight=\"8\" infinite=\"0\" nextlayerid=\"2\" nextobjectid=\"1\">\n <layer id=\"1\" "
                + "name=\"A\" width=\"1\" height=\"1\">\n  <data encoding=\"csv\">\n7\n</data>\n </layer>\n</map>\n");
        final TileMap read = TESTER.importFile(MapApi.MAP, "a.tmx", map);

        assertThat(TESTER.export(MapApi.MAP, "tmx", read).bytes(TmxFormat.FILE)).isEqualTo(map);
        assertThat(TESTER.export(MapApi.MAP, "tmx-1-8", read).bytes(TmxFormat.FILE)).isNotNull();
        assertThat(TESTER.export(MapApi.TILESET, "tsx", Tileset.empty()).paths()).containsExactly(TsxFormat.FILE);
        assertThat(TESTER.export(MapApi.WORLD, "world", World.empty()).paths()).containsExactly(WorldFormat.FILE);
        final FileSet types = TESTER.export(MapApi.TYPES, "tiled-project", ProjectTypes.empty());
        assertThat(new String(types.bytes(ProjectFormat.FILE), StandardCharsets.UTF_8))
                .isEqualTo("{\n    \"propertyTypes\": [\n    ]\n}\n");
    }

    /**
     * Returns the UTF-8 bytes of a text.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("the module declares its license and copyright")
    void declaresItsLicense() {
        final de.splatgames.parison.module.api.legal.ModuleLegal legal =
                de.splatgames.parison.module.api.ModuleDefinition.of(new MapModule()).legal().orElseThrow();

        org.assertj.core.api.Assertions.assertThat(legal.license()).contains("Apache-2.0");
        org.assertj.core.api.Assertions.assertThat(legal.copyright())
                .contains("2026 Splatgames.de Software and Contributors");
    }
}
