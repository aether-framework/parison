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

package de.splatgames.parison.examples.parts;

import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import org.jetbrains.annotations.NotNull;

/**
 * The data versions of the example board: the first release has one schema and no fixes, for the head and the tile
 * chunks alike.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BoardData implements DataFixerBootstrap {

    /**
     * Creates the bootstrap.
     */
    public BoardData() {
        // No state: the bootstrap only registers schemas and fixes.
    }

    /**
     * Registers the schema of version 1.
     *
     * @param schemas the registry to register into
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(BoardParts.CURRENT, new SimpleTypeRegistry()));
    }

    /**
     * Registers no fixes: there is no older version to migrate from yet.
     *
     * @param fixes the registrar to register into
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        // The first data version has nothing to migrate.
    }
}
