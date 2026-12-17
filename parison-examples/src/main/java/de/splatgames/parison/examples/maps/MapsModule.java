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

package de.splatgames.parison.examples.maps;

import de.splatgames.parison.examples.maps.api.MapsApi;
import de.splatgames.parison.examples.tilemap.TilemapData;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import org.jetbrains.annotations.NotNull;

/**
 * An example map editor that opens itself to other modules: they add kinds of spawn points, and its export format
 * writes what they say about each spawn point.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapsModule implements ParisonModule {

    /**
     * The document type of a map.
     */
    public static final DocumentType<SpawnMap> MAP = DocumentType.of(MapsApi.ID, "map", SpawnMap.class);

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public MapsModule() {
    }

    /**
     * Declares the module with its extension point and its map with the export format.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        // @start region="openExtensionPoint"
        module.id(MapsApi.ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Maps")
                .extensionPoint(MapsApi.SPAWN_KINDS);
        // @end
        // @start region="publishService"
        module.service(MapsApi.SPAWNS, "1.0", MapSpawns::new);
        // @end
        // @start region="declareCommentAnchor"
        module.payload(SpawnArea.TYPE, SpawnArea.CURRENT, new SpawnAreaData());
        module.document(MAP)
                .data(TilemapData.CURRENT, new TilemapData())
                .initial(SpawnMap::empty)
                .format(new SpawnListFormat())
                .comments(SpawnArea.ANCHOR);
        // @end
    }
}
