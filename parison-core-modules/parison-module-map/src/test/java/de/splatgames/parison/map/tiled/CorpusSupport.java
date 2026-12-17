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

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Copies of map heads with one part changed, for tests that edit a map and write it again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CorpusSupport {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private CorpusSupport() {
    }

    /**
     * Returns a head with other top layers.
     *
     * @param head   the head
     * @param layers the layers
     * @return the copy
     */
    @NotNull
    static MapHead withLayers(@NotNull final MapHead head, @NotNull final Layer... layers) {
        return new MapHead(head.version(), head.tiledVersion(), head.className(), head.orientation(),
                head.renderOrder(), head.compressionLevel(), head.width(), head.height(), head.tileWidth(),
                head.tileHeight(), head.hexSideLength(), head.staggerAxis(), head.staggerIndex(),
                head.parallaxOriginX(), head.parallaxOriginY(), head.backgroundColor(), head.infinite(),
                head.nextLayerId(), head.nextObjectId(), head.properties(), head.editorSettings(), head.tilesets(),
                List.of(layers), head.variants(), head.form(), head.file());
    }

    /**
     * Returns a head with other tilesets.
     *
     * @param head     the head
     * @param tilesets the tilesets
     * @return the copy
     */
    @NotNull
    static MapHead withTilesets(@NotNull final MapHead head, @NotNull final List<TilesetUse> tilesets) {
        return new MapHead(head.version(), head.tiledVersion(), head.className(), head.orientation(),
                head.renderOrder(), head.compressionLevel(), head.width(), head.height(), head.tileWidth(),
                head.tileHeight(), head.hexSideLength(), head.staggerAxis(), head.staggerIndex(),
                head.parallaxOriginX(), head.parallaxOriginY(), head.backgroundColor(), head.infinite(),
                head.nextLayerId(), head.nextObjectId(), head.properties(), head.editorSettings(), tilesets,
                head.layers(), head.variants(), head.form(), head.file());
    }
}
