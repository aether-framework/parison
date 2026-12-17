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

package de.splatgames.parison.module.api.fixture;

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
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Bootstraps for the module declaration tests: one that is correct and some that break one rule each.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestBootstraps {

    /**
     * Prevents instantiation; the class only offers factories.
     */
    private TestBootstraps() {
    }

    /**
     * Returns a bootstrap that registers schemas for the given versions and a fix between consecutive ones.
     *
     * @param fixType  the type reference the fixes are registered under
     * @param versions the schema versions in ascending order
     * @return the bootstrap
     */
    @NotNull
    public static DataFixerBootstrap schemas(@NotNull final TypeReference fixType, final int... versions) {
        return new Versions(fixType, Arrays.stream(versions).boxed().toList());
    }

    /**
     * Returns a bootstrap whose schema registration fails.
     *
     * @return the bootstrap
     */
    @NotNull
    public static DataFixerBootstrap failing() {
        return new Failing();
    }

    /**
     * Registers an empty schema per version and a fix between each pair of consecutive versions.
     *
     * @param fixType  the type reference the fixes are registered under
     * @param versions the schema versions in ascending order
     */
    private record Versions(@NotNull TypeReference fixType, @NotNull List<Integer> versions)
            implements DataFixerBootstrap {

        /**
         * Registers an empty schema per version.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            for (final int version : this.versions) {
                schemas.register(new Schema(new DataVersion(version), new SimpleTypeRegistry()));
            }
        }

        /**
         * Registers a fix between each pair of consecutive versions.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            for (int index = 1; index < this.versions.size(); index++) {
                fixes.register(this.fixType, new Rename("v" + this.versions.get(index), this.versions.get(index - 1),
                        this.versions.get(index)));
            }
        }
    }

    /**
     * Fails while registering its schemas.
     */
    private static final class Failing implements DataFixerBootstrap {

        /**
         * Fails.
         *
         * @param schemas the registry
         * @throws IllegalStateException always
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            throw new IllegalStateException("broken");
        }

        /**
         * Registers nothing.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            fixes.registerAll(new TypeReference("unused"), List.of());
        }
    }

    /**
     * A fix that changes nothing, enough to test the declared version bounds.
     *
     * @param name the fix name
     * @param from the version the fix starts at
     * @param to   the version the fix leads to
     */
    private record Rename(@NotNull String name, int from, int to) implements DataFix<Object> {

        /**
         * Returns the version the fix starts at.
         *
         * @return the start version
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return new DataVersion(this.from);
        }

        /**
         * Returns the version the fix leads to.
         *
         * @return the target version
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return new DataVersion(this.to);
        }

        /**
         * Returns the input unchanged.
         *
         * @param type    the type of the input
         * @param input   the input
         * @param context the fixer context
         * @return the input
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return input;
        }
    }
}
