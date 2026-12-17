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

package de.splatgames.parison.module.api.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.fixture.maps.MapsModule;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import de.splatgames.parison.module.api.fixture.npc.NpcMaps;
import de.splatgames.parison.module.api.fixture.npc.NpcModules;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that {@link ModuleTester} runs integrations like the server and catches modules that touch the API of an
 * absent target while they are defined.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterTest {

    /**
     * The map editor as a test describes it, offering spawn kinds major 1.
     */
    private static final ModulePresence MAPS = new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.2.0"), "Maps",
            List.of(MapsApi.SPAWN_KINDS));

    @Test
    @DisplayName("a module whose integration is a lambda loads without its target, and its supplier never runs")
    void lambdaLoadsWithoutTarget() {
        final int created = NpcMaps.CREATED.get();

        final ModuleDefinition alone = ModuleTester.of(NpcModules.WithLambda.class)
                .withoutModule(ModuleId.of("acme.maps"));

        assertThat(alone.id()).isEqualTo(ModuleId.of("acme.npc"));
        assertThat(alone.integrations()).singleElement()
                .satisfies(integration -> assertThat(integration.target()).isEqualTo(MapsApi.ID));
        assertThat(NpcMaps.CREATED.get()).as("integrations created: one to find the API, none without it")
                .isEqualTo(created + 1);
    }

    @Test
    @DisplayName("catches an integration written as a constructor reference to a class that implements the target's "
            + "API")
    void catchesConstructorReference() {
        final ModuleTester tester = ModuleTester.of(NpcModules.WithConstructorReference.class);

        assertThat(tester.integrate(MAPS).contributions()).hasSize(1);
        assertThatThrownBy(() -> tester.withoutModule(ModuleId.of("acme.maps")))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("Module " + NpcModules.WithConstructorReference.class.getName()
                        + " touches the API of acme.maps while acme.maps is absent: java.lang.NoClassDefFoundError: "
                        + SpawnKind.class.getName().replace('.', '/'))
                .hasMessageContaining("Create the integration with a lambda such as () -> new Integration() instead "
                        + "of a constructor reference")
                .hasCauseInstanceOf(NoClassDefFoundError.class);
    }

    @Test
    @DisplayName("catches a module that names its target by a constant of the target's API")
    void catchesApiConstant() {
        assertThatThrownBy(() -> ModuleTester.of(NpcModules.WithApiConstant.class)
                .withoutModule(ModuleId.of("acme.maps")))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("touches the API of acme.maps while acme.maps is absent: "
                        + "java.lang.NoClassDefFoundError: " + MapsApi.class.getName().replace('.', '/'))
                .hasMessageContaining("name the target with ModuleId.of(\"acme.maps\") instead of a constant of its "
                        + "API");
    }

    @Test
    @DisplayName("needs the target's presence for an integration that contributes only to points it is offered")
    void needsPresenceForCautiousIntegration() {
        final ModuleTester tester = ModuleTester.of(NpcModules.WithCautiousIntegration.class);

        assertThatThrownBy(() -> tester.withoutModule(ModuleId.of("acme.maps")))
                .isInstanceOf(AssertionError.class)
                .hasMessage("The integration of acme.npc with acme.maps contributed nothing, so the test cannot tell "
                        + "which classes are the API of acme.maps; pass the target's extension points with "
                        + "withoutModule(ModulePresence)");
        assertThat(tester.withoutModule(MAPS).id()).isEqualTo(ModuleId.of("acme.npc"));
    }

    @Test
    @DisplayName("runs an integration against a described target and checks its contributions")
    void integratesWithDescribedTarget() {
        final IntegrationOutcome outcome = ModuleTester.of(NpcModules.WithLambda.class).integrate(MAPS);

        assertThat(outcome.failed()).isFalse();
        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.contributions()).singleElement().satisfies(contribution -> {
            assertThat(contribution.point()).isEqualTo(MapsApi.SPAWN_KINDS);
            assertThat(contribution.contributor()).isEqualTo(ModuleId.of("acme.npc"));
            assertThat(contribution.call(extension -> ((SpawnKind) extension).label())).contains("NPC");
        });
    }

    @Test
    @DisplayName("an integration against a newer target that offers only another major is refused with the reason")
    void refusesAgainstNewerTarget() {
        final ModulePresence newer = ModulePresence.of(ModuleDefinition.of(new MapsModule()));
        final ModulePresence onlyTwo = new ModulePresence(MapsApi.ID, SemanticVersion.parse("2.0.0"), "Maps",
                List.of(MapsApi.SPAWN_KINDS_2));

        assertThat(ModuleTester.of(NpcModules.WithLambda.class).integrate(newer).contributions()).hasSize(1);
        assertThat(ModuleTester.of(NpcModules.WithLambda.class).integrate(onlyTwo).refused()).containsExactly(
                "The contribution to acme.maps/spawn-kinds@1 was refused: Maps 2.0.0 offers acme.maps/spawn-kinds@2; "
                        + "update acme.npc to a version built for it");
    }

    @Test
    @DisplayName("reports a missing integration, a broken declaration and a module that cannot be created")
    void reportsUnusableModules() {
        assertThatThrownBy(() -> ModuleTester.of(NpcModules.WithoutIntegration.class).integrate(MAPS))
                .isInstanceOf(AssertionError.class)
                .hasMessage("Module acme.npc declares no integration with acme.maps; declare it with "
                        + "module.integration(ModuleId.of(\"acme.maps\"), () -> new ...())");
        assertThatThrownBy(() -> ModuleTester.of(Broken.class).definition())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Missing the module version");
        assertThatThrownBy(() -> ModuleTester.of(Hidden.class).definition())
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("The module " + Hidden.class.getName() + " needs a public no-argument "
                        + "constructor");
        assertThatThrownBy(() -> ModuleTester.of(null)).isInstanceOf(NullPointerException.class);
        assertThat(ModuleTester.of(Broken.class)).hasToString("ModuleTester[" + Broken.class.getName() + "]");
    }

    /**
     * A module whose declaration lacks its version.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Broken implements ParisonModule {

        /**
         * Creates the module.
         */
        public Broken() {
        }

        /**
         * Declares the module without a version.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.broken")).requiresHost("^0.1").displayName("Broken");
        }
    }

    /**
     * A module without a public constructor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Hidden implements ParisonModule {

        /**
         * Creates the module; not public.
         */
        private Hidden() {
        }

        /**
         * Declares nothing.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            // Never called: the module cannot be created.
        }
    }
}
