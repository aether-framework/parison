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

package de.splatgames.parison.module.api.fixture.npc;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import org.jetbrains.annotations.NotNull;

/**
 * Variants of the fixture NPC module {@code acme.npc}, which integrates with the map editor {@code acme.maps}: one
 * written as intended and several with the mistakes the test kit catches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcModules {

    /**
     * The id of the map editor, written as text so that no class of its API loads.
     */
    static final String MAPS = "acme.maps";

    /**
     * Prevents instantiation; the class only holds the variants.
     */
    private NpcModules() {
    }

    /**
     * Declares the identity and the optional dependency every variant shares.
     *
     * @param module the specification
     * @return the id of the map editor
     */
    @NotNull
    static ModuleId identity(@NotNull final ModuleSpec module) {
        final ModuleId maps = ModuleId.of(MAPS);
        module.id(ModuleId.of("acme.npc")).version("1.0.0").requiresHost("^0.1").displayName("Characters")
                .optionalDependency(maps, "^1.0");
        return maps;
    }

    /**
     * The NPC module as intended: its integration is created by a lambda.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class WithLambda implements ParisonModule {

        /**
         * Creates the module.
         */
        public WithLambda() {
        }

        /**
         * Declares the module with its integration.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            final ModuleId maps = identity(module);
            module.integration(maps, () -> new NpcMaps());
        }
    }

    /**
     * The NPC module with its integration written as a constructor reference.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class WithConstructorReference implements ParisonModule {

        /**
         * Creates the module.
         */
        public WithConstructorReference() {
        }

        /**
         * Declares the module with its integration.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            final ModuleId maps = identity(module);
            module.integration(maps, NpcMaps::new);
        }
    }

    /**
     * The NPC module naming the map editor by a constant of its API.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class WithApiConstant implements ParisonModule {

        /**
         * Creates the module.
         */
        public WithApiConstant() {
        }

        /**
         * Declares the module with its integration.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            identity(module);
            module.integration(MapsApi.ID, () -> new NpcMaps());
        }
    }

    /**
     * The NPC module whose integration contributes only after asking the target for the point.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class WithCautiousIntegration implements ParisonModule {

        /**
         * Creates the module.
         */
        public WithCautiousIntegration() {
        }

        /**
         * Declares the module with its integration.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            final ModuleId maps = identity(module);
            module.integration(maps, () -> new Cautious());
        }
    }

    /**
     * The NPC module without any integration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class WithoutIntegration implements ParisonModule {

        /**
         * Creates the module.
         */
        public WithoutIntegration() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            identity(module);
        }
    }

    /**
     * An integration that contributes only to a point the target offers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Cautious implements ModuleIntegration {

        /**
         * Creates the integration.
         */
        Cautious() {
        }

        /**
         * Contributes the NPC spawn kind if the target offers the point.
         *
         * @param spec the specification
         */
        @Override
        public void define(@NotNull final IntegrationSpec spec) {
            if (spec.target().offers(MapsApi.SPAWN_KINDS)) {
                spec.contribute(MapsApi.SPAWN_KINDS, () -> "NPC");
            }
        }
    }
}
