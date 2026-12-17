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

package de.splatgames.parison.examples.cutscene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.ExportedCastMember;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.ExportedSpot;
import de.splatgames.parison.cutscene.api.export.ExportedText;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFinding;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneNames;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneTrigger;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.testing.StepKinds;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The example module for cutscenes works as it is written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneExamplesTest {

    @NotNull
    private static final ModulePresence CUTSCENES = new ModulePresence(CutsceneApi.ID, SemanticVersion.parse("0.1.0"),
            "Cutscenes", List.of(CutsceneApi.STEP_KINDS, CutsceneApi.FORMATS));

    /**
     * Finds no names; the scenes of these tests have no cast, no steps and no place that starts them.
     */
    @NotNull
    private static final SceneNames NO_NAMES = new NoNames();

    /**
     * Returns the context of an export in a project whose Cutscenes offers the given formats.
     *
     * @param formats the formats of the modules turned on in the project
     * @return the context
     */
    @NotNull
    private static FormatContext exporting(@NotNull final SceneFormat... formats) {
        final ServiceCall call = ServiceCall.of("project", new ServiceCaller("person-1", AcmeModule.ID),
                ProjectDocuments.none());
        final SceneExports exports = () -> List.of(formats);
        final Services services = Services.of(call, List.of(ServiceDefinition.of(CutsceneApi.EXPORTS, "1.0",
                opened -> exports)));
        return FormatContext.of(Extensions.none(), ProjectDocuments.none(), services);
    }

    /**
     * Returns a scene as an export sees it, with no cast and no steps.
     *
     * @param trigger what starts the scene
     * @return the scene
     */
    @NotNull
    private static ExportedScene scene(@NotNull final SceneTrigger trigger) {
        final Scene scene = Scene.builder("meeting").trigger(trigger).build();
        return new ExportedScene("01890000-0000-7000-8000-000000000004", "Meeting", scene, List.of(), List.of(),
                NO_NAMES);
    }

    @Test
    @DisplayName("the lookup of the Acme format names what Acme leaves out of a scene, and refuses nothing it plays")
    void findingsOfTheAcmeFormat() {
        final FormatContext context = exporting(new AcmeSceneFormat());

        final List<SceneFinding> started = SceneExamples.acmeFindings(context, scene(SceneTrigger.arrive()));
        final List<SceneFinding> named = SceneExamples.acmeFindings(context, scene(SceneTrigger.named()));

        assertThat(started).as("a scene started on arrival").isNotEmpty().noneMatch(SceneFinding::refuses)
                .anySatisfy(finding -> assertThat(finding.why()).hasValueSatisfying(why ->
                        assertThat(why.text()).isEqualTo("Start the scene from your own code")));
        assertThat(named).as("a scene started by name").noneMatch(finding -> finding.why().map(why -> why.text()
                .equals("Start the scene from your own code")).orElse(false));
        assertThat(started).as("the findings are the target's own")
                .isEqualTo(new AcmeSceneFormat().target().findings(scene(SceneTrigger.arrive())));
    }

    @Test
    @DisplayName("the lookup finds nothing without Cutscenes, and nothing when no module offers the Acme format")
    void findingsWithoutTheFormat() {
        final ExportedScene started = scene(SceneTrigger.arrive());

        assertThat(SceneExamples.acmeFindings(FormatContext.empty(), started)).isEmpty();
        assertThat(SceneExamples.acmeFindings(exporting(), started)).isEmpty();
    }

    @Test
    @DisplayName("the example's export writes what its target names")
    void formatFitsTarget() {
        assertThatCode(SceneExamples::checkFormat).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the example's steps work with real ones")
    void kindsWork() {
        assertThatCode(SceneExamples::checkKind).doesNotThrowAnyException();
        assertThatCode(() -> StepKinds.check(CoinToss.kind(), CoinToss.TYPE.step(new CoinToss(50))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the module with the optional dependency can be declared without Cutscenes")
    void townNeedsNoCutscenes() {
        assertThatCode(() -> ModuleTester.of(AcmeTown.class).withoutModule(CUTSCENES)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Cutscenes takes every contribution, and the steps bring their own declarations")
    void contributionsAreTaken() {
        final IntegrationOutcome scenes = ModuleTester.of(AcmeModule.class).integrate(CUTSCENES);
        assertThat(scenes.failure()).isEmpty();
        assertThat(scenes.refused()).isEmpty();
        assertThat(scenes.payloads()).extracting(PayloadDefinition::type)
                .containsExactly(GiveItem.TYPE.payload(), CoinToss.TYPE.payload());
        final IntegrationOutcome town = ModuleTester.of(AcmeTown.class).integrate(CUTSCENES);
        assertThat(town.refused()).isEmpty();
        assertThat(town.payloads()).extracting(PayloadDefinition::type).containsExactly(RingBell.TYPE.payload());
        assertThatCode(() -> StepKinds.check(RingBell.kind(), RingBell.TYPE.step(new RingBell(3))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the step is written and read as the same value, and its form has a field for each part")
    void stepFitsItsForm() {
        final GiveItem give = new GiveItem("mira", "apple", 3);
        assertThat(GiveItem.TYPE.read(GiveItem.TYPE.step(give))).contains(give);
        final StepKind kind = GiveItem.kind();
        assertThat(kind.fields().fields()).hasSize(3);
        assertThat(kind.length().millis()).hasValue(1200);
        assertThat(GiveItem.held("apple").toString()).contains("apple");
    }

    @Test
    @DisplayName("the module can be declared and names what it depends on")
    void moduleIsDeclared() {
        final ModuleDefinition definition = ModuleDefinition.of(new AcmeModule());
        assertThat(definition.id()).isEqualTo(AcmeModule.ID);
        assertThat(definition.dependencies().toString()).contains(CutsceneApi.ID.value());
    }

    /**
     * Names nothing; the scenes of these tests have no cast, no steps and no place that starts them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NoNames implements SceneNames {

        /**
         * Creates the names.
         */
        NoNames() {
            // Stateless.
        }

        /**
         * Finds no spot.
         *
         * @param spot the spot
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<ExportedSpot> spot(@NotNull final Spot spot) {
            return Optional.empty();
        }

        /**
         * Finds no member of the cast.
         *
         * @param id the member's id
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<ExportedCastMember> member(@NotNull final String id) {
            return Optional.empty();
        }

        /**
         * Is never asked; the scenes have no steps.
         *
         * @param step the step's id
         * @param slot the text's place in the step
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public ExportedText text(@NotNull final String step, @NotNull final String slot) {
            throw new IllegalStateException("The scene has no steps with texts.");
        }

        /**
         * Names a flag by its reference.
         *
         * @param flag the flag
         * @return its reference as text
         */
        @NotNull
        @Override
        public String key(@NotNull final FlagRef flag) {
            return flag.toString();
        }

        /**
         * Names a variable by its reference.
         *
         * @param variable the variable
         * @return its reference as text
         */
        @NotNull
        @Override
        public String key(@NotNull final VariableRef variable) {
            return variable.toString();
        }
    }
}
