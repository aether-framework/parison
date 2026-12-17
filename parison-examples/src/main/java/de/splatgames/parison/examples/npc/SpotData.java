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

package de.splatgames.parison.examples.npc;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import org.jetbrains.annotations.NotNull;

/**
 * The data versions of the example characters module's {@link NpcModule#SPOT} payloads: version 1 named the
 * character {@code npc}, version 2 names it {@code character}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SpotData implements DataFixerBootstrap {

    /**
     * The current data version of spot payloads.
     */
    public static final DataVersion CURRENT = new DataVersion(2);

    /**
     * The first data version, which named the character {@code npc}.
     */
    static final DataVersion FIRST = new DataVersion(1);

    /**
     * Creates the bootstrap.
     */
    public SpotData() {
        // No state: the bootstrap only registers schemas and fixes.
    }

    /**
     * Registers the schemas of both versions.
     *
     * @param schemas the registry to register into
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(FIRST, new SimpleTypeRegistry()));
        schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
    }

    /**
     * Registers the fix from version 1 to 2 under the payload type.
     *
     * @param fixes the registrar to register into
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        fixes.register(NpcModule.SPOT.typeReference(), new RenameNpc());
    }

    /**
     * Renames the field {@code npc} to {@code character}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RenameNpc implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        RenameNpc() {
        }

        /**
         * Names the fix.
         *
         * @return {@code rename-npc}
         */
        @NotNull
        @Override
        public String name() {
            return "rename-npc";
        }

        /**
         * Returns the version the fix starts from.
         *
         * @return version 1
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return FIRST;
        }

        /**
         * Returns the version the fix leads to.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return CURRENT;
        }

        /**
         * Renames the field.
         *
         * @param type    the payload type's reference
         * @param input   the payload's data in version 1
         * @param context the fixer's context
         * @return the data in version 2
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return input.getOptional("npc").map(npc -> input.remove("npc").set("character", npc)).orElse(input);
        }
    }
}
