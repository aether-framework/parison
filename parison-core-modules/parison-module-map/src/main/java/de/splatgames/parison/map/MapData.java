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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import org.jetbrains.annotations.NotNull;

/**
 * The data versions of maps, tilesets, worlds and project types.
 *
 * <p>Every type is in its first data version, so there is nothing to migrate yet. When the stored form of one of them
 * changes, its version rises, a schema for the new version is added, and a fix migrates what was written before: for a
 * map, the head under the map type's reference and the chunks and buckets under the part kinds' references
 * ({@code core.map:map/tiles}, {@code core.map:map/objects}, {@code core.map:map/data}).
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapData implements DataFixerBootstrap {

    /**
     * The current data version of every type of the module.
     */
    @NotNull
    public static final DataVersion CURRENT = new DataVersion(1);

    /**
     * Creates the bootstrap.
     */
    public MapData() {
        // No state: the bootstrap only registers schemas and fixes.
    }

    /**
     * Registers the schema of the current version.
     *
     * @param schemas the registry of schemas
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
    }

    /**
     * Registers no fixes: the first data version has nothing to migrate.
     *
     * @param fixes the registrar of fixes
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        // The first data version has nothing to migrate.
    }
}
