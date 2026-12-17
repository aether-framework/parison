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
package de.splatgames.parison.glazz2d;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.glazz2d.calendar.Glazz2dCalendar;
import de.splatgames.parison.glazz2d.cutscene.Glazz2dSceneFormat;
import de.splatgames.parison.glazz2d.calendar.WeatherTerm;
import de.splatgames.parison.glazz2d.font.check.BoxFitCheck;
import de.splatgames.parison.glazz2d.npc.aspect.EngineAspect;
import de.splatgames.parison.glazz2d.npc.check.RigFitCheck;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDependency;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.world.WorldModule;
import de.splatgames.parison.world.api.WorldApi;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the optional integrations with the Characters, the World and the Cutscenes module, with each present and
 * absent.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class Glazz2dIntegrationsTest {

    /**
     * The Characters module's id.
     */
    @NotNull
    private static final ModuleId CHARACTERS = ModuleId.of("core.npc");

    /**
     * The World module's id.
     */
    @NotNull
    private static final ModuleId WORLD = ModuleId.of("core.world");

    @Test
    @DisplayName("Characters, World, Translation and Cutscenes are optional dependencies, so the module loads "
            + "without them")
    void optional() {
        final ModuleDefinition definition = ModuleTester.of(Glazz2dModule.class).definition();

        assertThat(definition.dependencies()).filteredOn(ModuleDependency::optional)
                .extracting(dependency -> dependency.module().value())
                .containsExactlyInAnyOrder("core.npc", "core.world", "core.translation", "core.cutscene");
        assertThat(definition.dependencies()).filteredOn(dependency -> !dependency.optional())
                .extracting(dependency -> dependency.module().value()).containsExactly("core.map");
    }

    @Test
    @DisplayName("with the World module the preset, the weather input and the weather term are accepted")
    void world() {
        final IntegrationOutcome outcome = ModuleTester.of(Glazz2dModule.class)
                .integrate(ModulePresence.of(ModuleTester.of(WorldModule.class).definition()));

        assertThat(outcome.failure()).isEmpty();
        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.contributions()).extracting(contribution -> (Object) contribution.point())
                .containsExactly(WorldApi.CALENDAR_PRESETS, WorldApi.SITUATION_INPUTS, WorldApi.CONDITION_TERMS);
        assertThat(outcome.contributions().get(0).extension()).isEqualTo(Glazz2dCalendar.PRESET);
        assertThat(outcome.contributions().get(1).extension()).isEqualTo(WeatherTerm.INPUT);
        assertThat(outcome.contributions().get(2).extension()).isInstanceOf(WeatherTerm.class);
    }

    @Test
    @DisplayName("with the Characters module the engine aspect is accepted")
    void characters() {
        final IntegrationOutcome outcome = ModuleTester.of(Glazz2dModule.class)
                .integrate(ModulePresence.of(ModuleTester.of(NpcModule.class).definition()));

        assertThat(outcome.failure()).isEmpty();
        assertThat(outcome.contributions()).filteredOn(contribution -> contribution.point().equals(NpcApi.ASPECTS))
                .extracting(contribution -> (Object) contribution.extension())
                .containsExactly(EngineAspect.ASPECT);
    }

    @Test
    @DisplayName("a Characters module that runs contributed checks accepts the rig check and the dialog box check")
    void checks() {
        final IntegrationOutcome outcome = ModuleTester.of(Glazz2dModule.class).integrate(new ModulePresence(
                CHARACTERS, SemanticVersion.parse("0.1.0"), "Characters", List.of(NpcApi.ASPECTS, NpcApi.CHECKS)));

        assertThat(outcome.failure()).isEmpty();
        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.contributions()).filteredOn(contribution -> contribution.point().equals(NpcApi.CHECKS))
                .extracting(contribution -> (Object) contribution.extension().getClass())
                .containsExactly(RigFitCheck.class, BoxFitCheck.class);
    }

    @Test
    @DisplayName("with the Cutscenes module the scene format, with the engine's picture size, is accepted")
    void cutscenes() {
        final IntegrationOutcome outcome = ModuleTester.of(Glazz2dModule.class)
                .integrate(ModulePresence.of(ModuleTester.of(CutsceneModule.class).definition()));
        assertThat(outcome.failure()).isEmpty();
        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.contributions()).singleElement().satisfies(contribution -> {
            assertThat((Object) contribution.point()).isEqualTo(CutsceneApi.FORMATS);
            assertThat(contribution.extension()).isInstanceOf(Glazz2dSceneFormat.class);
        });
    }

    @Test
    @DisplayName("without the Cutscenes module's API the module defines the same manifest, and Cutscenes knows "
            + "nothing of Glazz2D")
    void withoutCutscenes() {
        final ModuleTester tester = ModuleTester.of(Glazz2dModule.class);
        assertThat(tester.withoutModule(CutsceneApi.ID).id()).isEqualTo(Glazz2dModule.ID);
        assertThat(ModuleTester.of(CutsceneModule.class).definition().dependencies())
                .noneMatch(dependency -> dependency.module().equals(Glazz2dModule.ID));
    }

    @Test
    @DisplayName("without the Characters module's API the module defines the same manifest")
    void withoutCharacters() {
        final ModuleTester tester = ModuleTester.of(Glazz2dModule.class);

        assertThat(tester.withoutModule(CHARACTERS).id()).isEqualTo(Glazz2dModule.ID);
    }

    @Test
    @DisplayName("without the World module's API the module defines the same manifest")
    void withoutWorld() {
        final ModuleTester tester = ModuleTester.of(Glazz2dModule.class);

        assertThat(tester.withoutModule(WORLD).id()).isEqualTo(Glazz2dModule.ID);
    }

    @Test
    @DisplayName("the Characters and World modules declare nothing of Glazz2D and load without it")
    void targetsWithoutGlazz2d() {
        final ModuleDefinition npc = ModuleTester.of(NpcModule.class).definition();
        final ModuleDefinition world = ModuleTester.of(WorldModule.class).definition();

        assertThat(npc.dependencies()).noneMatch(dependency -> dependency.module().equals(Glazz2dModule.ID));
        assertThat(world.dependencies()).noneMatch(dependency -> dependency.module().equals(Glazz2dModule.ID));
    }
}
