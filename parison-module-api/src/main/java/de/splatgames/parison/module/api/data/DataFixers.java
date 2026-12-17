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
package de.splatgames.parison.module.api.data;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Ready-made {@link DataFixerBootstrap data fixer bootstraps}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DataFixers {

    /**
     * Not instantiable.
     */
    private DataFixers() {
        throw new UnsupportedOperationException("No instances");
    }

    /**
     * Returns the bootstrap of data that has no older version to migrate from yet, for a payload type in its first
     * version:
     * {@snippet lang=java :
     * module.payload(SHOP, Shop.CURRENT, DataFixers.none(Shop.CURRENT), Shop.CODEC);
     * }
     *
     * <p>Once the data gets a second version, replace it by a bootstrap of your own that registers the schemas of both
     * versions and the fix between them. Data of an older version than {@code current} is not migrated by this one, so
     * it is only right while there is none.
     *
     * @param current the current data version, the only one
     * @return a bootstrap with the schema of that version and no fixes
     * @throws NullPointerException if {@code current} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DataFixerBootstrap none(@NotNull final DataVersion current) {
        return new NoFixes(current);
    }

    /**
     * Registers one schema and no fixes.
     *
     * @param current the only data version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NoFixes(@NotNull DataVersion current) implements DataFixerBootstrap {

        /**
         * Checks the component.
         *
         * @throws NullPointerException if {@code current} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private NoFixes {
            Objects.requireNonNull(current, "current");
        }

        /**
         * Registers the schema of the only version.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(this.current, new SimpleTypeRegistry()));
        }

        /**
         * Registers nothing: there is no older version to migrate from.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // The only version has nothing to migrate.
        }
    }
}
