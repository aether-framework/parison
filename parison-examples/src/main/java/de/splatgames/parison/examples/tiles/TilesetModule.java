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

package de.splatgames.parison.examples.tiles;

import de.splatgames.parison.examples.tilemap.TilemapData;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import org.jetbrains.annotations.NotNull;

/**
 * The example tile editor: tilesets that name their image and maps that name their tileset, each by a relative path
 * in its file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TilesetModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.tiles");

    /**
     * The tileset document type.
     */
    @NotNull
    public static final DocumentType<Tileset> TILESET = DocumentType.of(ID, "tileset", Tileset.class);

    /**
     * The map document type.
     */
    @NotNull
    public static final DocumentType<TiledMap> MAP = DocumentType.of(ID, "map", TiledMap.class);

    /**
     * Creates the module.
     */
    public TilesetModule() {
    }

    /**
     * Declares the module, its two document types and their formats.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Tiles");
        module.document(TILESET).data(TilemapData.CURRENT, new TilemapData()).initial(Tileset::empty)
                .format(new TsxFormat());
        module.document(MAP).data(TilemapData.CURRENT, new TilemapData()).initial(TiledMap::empty)
                .format(new TmxFormat());
    }
}
