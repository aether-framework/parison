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

package de.splatgames.parison.cutscene.api.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.scene.SceneSettings;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.FormatRefusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a target says about a scene before it is exported.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneTargetTest {

    @Test
    @DisplayName("a scene the target plays is not refused")
    void playableSceneIsNotRefused() {
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("Toy")).plays(CoreSteps.WAIT).build();
        final ExportedScene scene = SampleScene.of(SceneStep.builder("a", CoreSteps.WAIT.step(new Wait(5))).build())
                .exported();
        assertThat(target.findings(scene)).isEmpty();
        assertThat(target.refusal(scene)).isEmpty();
    }

    @Test
    @DisplayName("a refusal names what is missing, the steps that have it and the format that has everything")
    void refusalNamesSteps() {
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("Toy")).plays(CoreSteps.WAIT).build();
        final FormatRefusal refusal = target.refusal(SampleScene.of(
                SceneStep.builder("a", CoreSteps.WAIT.step(new Wait(5))).length(5).build(),
                SceneStep.builder("b", ToyFormat.DANCE.step(new ToyFormat.Dance(1, Optional.empty()))).build(),
                SceneStep.builder("c", CoreSteps.WAIT.step(new Wait(5))).length(5).build()).exported()).orElseThrow();
        assertThat(refusal.reason().in("en")).startsWith("Toy does not play: ").contains("(steps 1, 3)", "(step 2)");
        assertThat(refusal.reason().in("de")).startsWith("Toy spielt nicht ab: ").contains("(Schritte 1, 3)");
        assertThat(refusal.toString()).contains("parison-scene");
    }

    @Test
    @DisplayName("what is left out is a warning with its reason and refuses nothing")
    void leftOutWarns() {
        final LocalizedText why = LocalizedText.of("Toy has no lengths");
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("Toy")).plays(CoreSteps.WAIT)
                .leavesOut(SceneFeature.EXACT_LENGTH, why).build();
        final ExportedScene scene = SampleScene.of(SceneStep.builder("a", CoreSteps.WAIT.step(new Wait(5))).length(5)
                .build()).exported();
        assertThat(target.findings(scene)).singleElement().satisfies(finding -> {
            assertThat(finding.why()).contains(why);
            assertThat(finding.steps()).containsExactly("a");
            assertThat(finding.refuses()).isFalse();
        });
        assertThat(target.refusal(scene)).isEmpty();
    }

    @Test
    @DisplayName("a step of a newer version is refused, never dropped")
    void newerContentIsRefused() {
        final var newer = StepType
                .of(CoreSteps.WAIT.payload(), 9, Wait.class);
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("Toy")).plays(CoreSteps.WAIT).build();
        assertThat(target.refusal(SampleScene.of(SceneStep.builder("a", newer.step(new Wait(5))).build())
                .exported())).isPresent();
    }

    @Test
    @DisplayName("a refusal with very much in it fits its field in every language and counts the rest")
    void longRefusalFits() {
        final List<SceneStep> steps = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            steps.add(SceneStep.builder("s" + index, ToyFormat.DANCE.step(new ToyFormat.Dance(1, Optional.empty())))
                    .length(5).holds(false).build());
            steps.add(SceneStep.builder("w" + index, CoreSteps.WAIT.step(new Wait(5))).build());
        }
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("T".repeat(90),
                Map.of("de", "Ä".repeat(199)))).plays(CoreSteps.END).build();
        final LocalizedText text = target.refusal(SampleScene.of(steps.toArray(SceneStep[]::new)).exported())
                .orElseThrow().reason();
        assertThat(text.in("en")).hasSizeLessThanOrEqualTo(200).endsWith(" more");
        assertThat(text.in("de")).hasSizeLessThanOrEqualTo(200).endsWith("…");
        assertThat(text.in("ja")).hasSizeLessThanOrEqualTo(200);
    }

    @Test
    @DisplayName("a target that contradicts itself is refused where it is built")
    void contradictionsAreRefused() {
        final LocalizedText text = LocalizedText.of("Toy");
        assertThatIllegalArgumentException().isThrownBy(() -> SceneTarget.of("toy", text)
                        .supports(SceneFeature.VOICE).leavesOut(SceneFeature.VOICE, text).build())
                .withMessage("The target \"toy\" both supports and leaves out SceneFeature.VOICE; keep one");
        assertThatIllegalArgumentException().isThrownBy(() -> SceneTarget.of("toy", text).maxAnswers(0))
                .withMessage("A choice has 1 answer or more, not at most 0");
        assertThatIllegalArgumentException().isThrownBy(() -> SceneTarget.of(" ", text))
                .withMessage("The name of a format is not blank");
    }

    @Test
    @DisplayName("an engine may say how large its picture is; without it the size is not known")
    void pictureIsOffered() {
        final LocalizedText text = LocalizedText.of("Toy");
        assertThat(SceneTarget.of("toy", text).build().picture()).isEmpty();
        assertThat(SceneTarget.of("toy", text).picture(480, 270).build().picture())
                .contains(new SceneSettings.Picture(480, 270));
        assertThatIllegalArgumentException().isThrownBy(() -> SceneTarget.of("toy", text).picture(0, 270))
                .withMessage("A picture is larger than 0, unlike 0 x 270");
    }
}
