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

package de.splatgames.parison.server.content.document.atlas;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * The test module {@code acme.atlas}: a map editor whose maps declare named work queues for two activities, and
 * whose tilesets report progress only and therefore get the default queues.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AtlasModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.atlas");

    /**
     * The map document type.
     */
    public static final DocumentType<AtlasMap> MAP = DocumentType.of(ID, "map", AtlasMap.class);

    /**
     * The tileset document type.
     */
    public static final DocumentType<AtlasTiles> TILESET = DocumentType.of(ID, "tileset", AtlasTiles.class);

    /**
     * Creates the module.
     */
    public AtlasModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Atlas");
        module.activity("paint-maps").displayName("Paint maps").displayName("de", "Karten malen")
                .description("Lay out terrain on the tile layers").areas(MAP, TILESET);
        module.activity("place-objects").displayName("Place objects").areas(MAP);
        module.document(MAP).data(Data.CURRENT, new Data()).initial(AtlasMap::empty)
                .progress(map -> List.of(ProgressFacet.of("spawns", 0, map.unplacedSpawns().size())))
                .queue(WorkQueue.of("unplaced-spawns", ProgressState.PROBLEM, "Unplaced spawn points")
                        .named("de", "Nicht platzierte Spawnpunkte").forActivities("place-objects"))
                .queue(WorkQueue.of("holes", ProgressState.MISSING, "Tiles to paint").forActivities("paint-maps"))
                .work(AtlasModule::work);
        module.document(TILESET).data(Data.CURRENT, new Data()).initial(AtlasTiles::empty)
                .progress(tiles -> List.of(ProgressFacet.of("tiles", Map.of(ProgressState.DONE, tiles.drawn(),
                        ProgressState.MISSING, tiles.missing()))));
    }

    /**
     * Counts a map, and misbehaves on purpose as its {@link AtlasMap#trouble()} says.
     *
     * @param map the map
     * @return the counts
     * @throws IllegalStateException if the map asks the function to throw
     */
    @NotNull
    private static List<WorkCount> work(@NotNull final AtlasMap map) {
        if (map.trouble().equals("throw")) {
            throw new IllegalStateException("The atlas work fails on purpose");
        }
        final List<WorkCount> counts = new ArrayList<>();
        counts.add(WorkCount.of("unplaced-spawns", map.unplacedSpawns().size()));
        new TreeMap<>(map.holes()).forEach((region, holes) ->
                counts.add(WorkCount.of("holes", WorkScope.of(region), holes)));
        if (map.trouble().equals("stray")) {
            counts.add(WorkCount.of("lost", 1));
        }
        return counts;
    }

    /**
     * The data versions of maps and tilesets: one schema, no fixes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Data implements DataFixerBootstrap {

        /**
         * The current data version.
         */
        public static final DataVersion CURRENT = new DataVersion(1);

        /**
         * Creates the bootstrap.
         */
        public Data() {
        }

        /**
         * Registers the schema of version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // The first data version has nothing to migrate.
        }
    }
}
