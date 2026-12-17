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

package de.splatgames.parison.examples.shops;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import org.jetbrains.annotations.NotNull;

/**
 * The data versions of the {@link ShopsModule#SHOP} aspect. There is one so far; a change of the shape adds a version
 * and a fix here, and the aspect follows it, because the characters module stamps new aspects with the version the
 * payload is declared in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShopData implements DataFixerBootstrap {

    /**
     * The current data version.
     */
    @NotNull
    public static final DataVersion CURRENT = new DataVersion(1);

    /**
     * Creates the bootstrap.
     */
    public ShopData() {
        // No state: the bootstrap only registers schemas and fixes.
    }

    /**
     * Registers the schema of the only version.
     *
     * @param schemas the registry
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
    }

    /**
     * Registers no fix: there is one version.
     *
     * @param fixes the registrar
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        // One version, nothing to fix yet.
    }
}
