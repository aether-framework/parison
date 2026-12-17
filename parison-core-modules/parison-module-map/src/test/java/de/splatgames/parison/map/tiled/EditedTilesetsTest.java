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

package de.splatgames.parison.map.tiled;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.FileSet;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
 * Tilesets edited in the browser are written in the order and form Tiled 1.11.2's writer uses for the same content.
 *
 * <p>Each case of {@code edited/cases.json} starts from a file of Starely's corpus. The browser's tests apply the
 * case's edits to {@code <case>.before.json} and must arrive at {@code <case>.after.json}; this test checks that the
 * before state is what the server stores for the file, and that the after state is written as {@code <case>.tsx}.
 * The expected files were not saved by Tiled: they were written by hand from Starely's own files and checked against
 * the order in which Tiled 1.11.2's {@code mapwriter.cpp} writes tiles, frames, collision groups and terrain sets,
 * so they show the writer keeps that order, not that Tiled produced the same bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditedTilesetsTest {

    /**
     * Reads and writes JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Names the cases.
     *
     * @return the case names
     * @throws IOException if the list cannot be read
     */
    @NotNull
    static Stream<String> cases() throws IOException {
        final List<String> names = new ArrayList<>();
        for (final JsonNode entry : json("/edited/cases.json")) {
            names.add(entry.get("name").asString());
        }
        return names.stream();
    }

    @ParameterizedTest
    @MethodSource("cases")
    @DisplayName("the state the browser edits is what the server stores for the file")
    void beforeIsTheStoredFile(@NotNull final String name) throws IOException {
        final String source = source(name);
        final Tileset read = new TsxFormat(Target.CURRENT).readNew(FileSet.builder().add(TsxFormat.FILE,
                bytes("/" + source)).build(), Tileset.empty()).result().orElseThrow();
        final JsonNode stored = MapModule.TILESET_CODEC.encodeStart(JsonNodeOps.INSTANCE, read).result()
                .orElseThrow();

        assertThat(withoutLayerIds(normalized(stored))).isEqualTo(withoutLayerIds(json("/edited/" + name
                + ".before.json")));
    }

    @ParameterizedTest
    @MethodSource("cases")
    @DisplayName("the edited state is written as Tiled writes the edited file")
    void afterIsWrittenAsTiledWould(@NotNull final String name) throws IOException {
        final Tileset edited = MapModule.TILESET_CODEC.parse(JsonNodeOps.INSTANCE, json("/edited/" + name
                + ".after.json")).result().orElseThrow();

        final byte[] written = new TsxFormat(Target.CURRENT).write(edited).bytes(TsxFormat.FILE);

        assertThat(new String(Objects.requireNonNull(written), StandardCharsets.UTF_8))
                .isEqualTo(new String(bytes("/edited/" + name + ".tsx"), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("a new terrain set with classes and properties is written in the order Tiled 1.11.2's writer uses")
    void newWangSetFormsTakeTiledsOrder() throws IOException {
        final ObjectNode stored = (ObjectNode) json("/edited/ground.after.json");
        final ArrayNode sets = stored.putArray("wangSets");
        sets.add(JSON.readTree("""
                {"name": "Paths", "className": "Road", "type": "corner", "tile": -1,
                 "properties": [{"name": "note", "value": "roads"}],
                 "colors": [{"name": "Dirt", "className": "Ground", "color": "#ff0000", "tile": -1,
                             "probability": 1, "properties": [{"name": "speed", "type": "float", "value": "0.5"}]}],
                 "tiles": [{"tileId": 16, "wangId": "0,1,0,1,0,1,0,1"}]}"""));
        final Tileset edited = MapModule.TILESET_CODEC.parse(JsonNodeOps.INSTANCE, stored).result().orElseThrow();

        final String written = new String(Objects.requireNonNull(new TsxFormat(Target.CURRENT).write(edited)
                .bytes(TsxFormat.FILE)), StandardCharsets.UTF_8);

        // mapwriter.cpp: name, class, type, tile; each color with its properties inside; the tiles by id; then the
        // set's own properties last.
        assertThat(written).contains(String.join("\r\n",
                " <wangsets>",
                "  <wangset name=\"Paths\" class=\"Road\" type=\"corner\" tile=\"-1\">",
                "   <wangcolor name=\"Dirt\" class=\"Ground\" color=\"#ff0000\" tile=\"-1\" probability=\"1\">",
                "    <properties>",
                "     <property name=\"speed\" type=\"float\" value=\"0.5\"/>",
                "    </properties>",
                "   </wangcolor>",
                "   <wangtile tileid=\"16\" wangid=\"0,1,0,1,0,1,0,1\"/>",
                "   <properties>",
                "    <property name=\"note\" value=\"roads\"/>",
                "   </properties>",
                "  </wangset>",
                " </wangsets>"));
    }

    @Test
    @DisplayName("a probability with more digits than Tiled's six keeps them all, where Tiled would round")
    void probabilityKeepsEveryDigit() throws IOException {
        final ObjectNode stored = (ObjectNode) json("/edited/ground.after.json");
        ((ObjectNode) stored.withArray("tiles").get(1)).put("probability", 0.123456789);
        final Tileset edited = MapModule.TILESET_CODEC.parse(JsonNodeOps.INSTANCE, stored).result().orElseThrow();

        final String written = new String(Objects.requireNonNull(new TsxFormat(Target.CURRENT).write(edited)
                .bytes(TsxFormat.FILE)), StandardCharsets.UTF_8);

        // Tiled's QString::number writes 0.123457 and loses the rest; Parison writes the value exactly instead.
        assertThat(written).contains("<tile id=\"5\" type=\"Grass\" probability=\"0.123456789\">");
    }

    /**
     * Returns the corpus file a case starts from.
     *
     * @param name the case
     * @return the resource path below the test resources
     * @throws IOException if the list cannot be read
     */
    @NotNull
    private static String source(@NotNull final String name) throws IOException {
        for (final JsonNode entry : json("/edited/cases.json")) {
            if (entry.get("name").asString().equals(name)) {
                return entry.get("source").asString();
            }
        }
        throw new IllegalArgumentException("No case " + name);
    }

    /**
     * Removes the stable ids of collision groups, which the reader makes anew on every read.
     *
     * @param tileset the stored tileset
     * @return the same tileset without them
     */
    @NotNull
    private static JsonNode withoutLayerIds(@NotNull final JsonNode tileset) {
        final JsonNode copy = tileset.deepCopy();
        for (final JsonNode tile : copy.path("tiles")) {
            final JsonNode layer = tile.path("collision").path("layer");
            if (layer instanceof final ObjectNode object) {
                object.remove("id");
            }
        }
        return copy;
    }

    /**
     * Writes JSON as text and reads it again, so its numbers have the node types a parser gives them.
     *
     * @param node the JSON
     * @return the same JSON as parsed
     */
    @NotNull
    private static JsonNode normalized(@NotNull final JsonNode node) {
        return JSON.readTree(node.toString());
    }

    /**
     * Reads a JSON resource.
     *
     * @param path the resource path
     * @return the JSON
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static JsonNode json(@NotNull final String path) throws IOException {
        return JSON.readTree(new String(bytes(path), StandardCharsets.UTF_8));
    }

    /**
     * Reads a resource's bytes.
     *
     * @param path the resource path
     * @return the bytes
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static byte[] bytes(@NotNull final String path) throws IOException {
        try (InputStream in = Objects.requireNonNull(EditedTilesetsTest.class.getResourceAsStream(path), path)) {
            return in.readAllBytes();
        }
    }
}
