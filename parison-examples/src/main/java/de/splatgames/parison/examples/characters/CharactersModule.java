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

package de.splatgames.parison.examples.characters;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.payload.PayloadType;
import org.jetbrains.annotations.NotNull;

/**
 * An example module of characters that extends maps when the Map module is installed, and loads without it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharactersModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.characters");

    /**
     * The collision masks the module keeps on tiles, in data version 1.
     */
    @NotNull
    public static final PayloadType MASK = PayloadType.of(ID, "mask");

    /**
     * Creates the module.
     */
    public CharactersModule() {
        // Stateless.
    }

    /**
     * Declares the module, its payload type and its integration with the Map module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Characters");
        module.payload(MASK, MaskData.CURRENT, new MaskData());
        final ModuleId maps = ModuleId.of("core.map");
        module.optionalDependency(maps, "^0.1")
                .integration(maps, () -> new CharactersOnMaps());
    }

    /**
     * The data versions of the collision masks: one, without fixes yet.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class MaskData implements DataFixerBootstrap {

        /**
         * The current data version.
         */
        @NotNull
        public static final DataVersion CURRENT = new DataVersion(1);

        /**
         * Creates the bootstrap.
         */
        public MaskData() {
            // No state: the bootstrap only registers the schema.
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
         * Registers no fixes: there is only one version.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // Version 1 is the first; fixes come with version 2.
        }
    }
}
