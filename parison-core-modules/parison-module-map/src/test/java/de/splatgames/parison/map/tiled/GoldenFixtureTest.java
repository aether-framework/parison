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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The golden fixtures of data version 1, one per document type: each decodes in the current version, encodes back to
 * the same JSON, and writes the Tiled file it was read from, byte for byte.
 *
 * <p>Version 1 is the current version, so there is nothing to migrate yet; a later version keeps these fixtures and
 * migrates them here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GoldenFixtureTest {

    /**
     * Reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("the map of version 1 decodes, encodes back the same, and writes its TMX file")
    void map() throws IOException {
        final JsonNode golden = json("/golden/map-v1.json");
        final DocumentParts<TileMap, ?> parts = cast(ModuleTester.of(MapModule.class).definition().documents().get(0)
                .requireParts());
        final TileMap map = parts.fromJson(golden).result().orElseThrow();

        assertThat(normalized(parts.toJson(map).result().orElseThrow())).isEqualTo(golden);
        assertThat(new TmxFormat(Target.CURRENT).write(map).bytes(TmxFormat.FILE))
                .isEqualTo(bytes("/corpus/features/isometric.tmx"));
    }

    @Test
    @DisplayName("the tileset of version 1 decodes, encodes back the same, and writes its TSX file")
    void tileset() throws IOException {
        check(MapModule.TILESET_CODEC, new TsxFormat(Target.CURRENT), "/golden/tileset-v1.json",
                "/corpus/features/collection.tsx");
    }

    @Test
    @DisplayName("the world of version 1 decodes, encodes back the same, and writes its world file")
    void world() throws IOException {
        check(MapModule.WORLD_CODEC, new WorldFormat(), "/golden/world-v1.json", "/corpus/features/patterns.world");
    }

    @Test
    @DisplayName("the project types of version 1 decode, encode back the same, and write their project file")
    void types() throws IOException {
        check(MapModule.TYPES_CODEC, new ProjectFormat(), "/golden/types-v1.json",
                "/corpus/features/types.tiled-project");
    }

    /**
     * Checks one fixture of a type stored whole.
     *
     * @param <T>    the content type
     * @param codec  the type's codec
     * @param format the type's format
     * @param golden the fixture's resource
     * @param file   the Tiled file the fixture was read from
     * @throws IOException if a resource cannot be read
     */
    private static <T> void check(@NotNull final Codec<T> codec,
                                  @NotNull final DocumentFormat<T> format,
                                  @NotNull final String golden,
                                  @NotNull final String file) throws IOException {
        final JsonNode node = json(golden);
        final T content = codec.parse(JsonNodeOps.INSTANCE, node).result().orElseThrow();

        assertThat(normalized(codec.encodeStart(JsonNodeOps.INSTANCE, content).result().orElseThrow())).isEqualTo(node);
        assertThat(format.write(content).bytes(format.shape().path().orElseThrow())).isEqualTo(bytes(file));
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
     * @param resource the resource
     * @return the JSON
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static JsonNode json(@NotNull final String resource) throws IOException {
        return JSON.readTree(new String(bytes(resource), StandardCharsets.UTF_8));
    }

    /**
     * Reads a resource.
     *
     * @param resource the resource
     * @return its bytes
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static byte[] bytes(@NotNull final String resource) throws IOException {
        try (InputStream in = Objects.requireNonNull(GoldenFixtureTest.class.getResourceAsStream(resource),
                resource)) {
            return in.readAllBytes();
        }
    }

    /**
     * Casts a declaration of parts to the map's.
     *
     * @param parts the declaration
     * @return the same declaration, typed
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static DocumentParts<TileMap, ?> cast(@NotNull final DocumentParts<?, ?> parts) {
        return (DocumentParts<TileMap, ?>) parts;
    }
}
