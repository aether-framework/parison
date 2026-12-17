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
import de.splatgames.parison.map.api.tilemap.TileMap;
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
 * The map after a session of layer changes made in the map editor, as the browser stores it
 * ({@code edited/layers.after.json}, which the browser's own tests produce from the golden map): the server takes it,
 * and writes the TMX file Tiled writes for the same changes, with the new layers' Tiled ids, names and attributes, the
 * moved layers in their groups, a duplicate with its objects renumbered, and everything else of the file as it was.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditedLayersTest {

    /**
     * Reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("the layers changed in the editor decode, encode back the same, and are written as Tiled writes them")
    void layersAreWrittenAsTiledWould() throws IOException {
        final JsonNode edited = JSON.readTree(new String(bytes("/edited/layers.after.json"), StandardCharsets.UTF_8));
        final DocumentParts<TileMap, ?> parts = cast(ModuleTester.of(MapModule.class).definition().documents().get(0)
                .requireParts());
        final TileMap map = parts.fromJson(edited).result().orElseThrow();

        // Nothing the browser wrote is lost on the way through the server's records.
        assertThat(parts.fromJson(parts.toJson(map).result().orElseThrow()).result().orElseThrow()).isEqualTo(map);
        assertThat(map.head().nextLayerId()).isEqualTo(12);
        assertThat(new String(new TmxFormat(Target.CURRENT).write(map).bytes(TmxFormat.FILE), StandardCharsets.UTF_8))
                .isEqualTo(new String(bytes("/edited/layers.after.tmx"), StandardCharsets.UTF_8));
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
        try (InputStream in = Objects.requireNonNull(EditedLayersTest.class.getResourceAsStream(resource),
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
