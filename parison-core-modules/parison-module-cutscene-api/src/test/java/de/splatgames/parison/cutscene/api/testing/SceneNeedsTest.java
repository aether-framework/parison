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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.export.SceneFeature;
import de.splatgames.parison.cutscene.api.export.SceneFinding;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.SceneTrigger;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * A scene that is not finished, names what is gone or changes what the engine does not know is refused with the reason,
 * and steps of other modules are looked at like Parison's own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneNeedsTest {

    private static final StepType<Hug> HUG = StepType.of(PayloadType.of(ModuleId.of("toy.steps"), "hug"), 1, Hug.class);

    private static final String GONE = "01890000-0000-7000-8000-000000000009";

    private static final StepKind KIND = hugs(List.of());

    @Test
    @DisplayName("an unfinished step is refused with the labels of its empty fields, not as something unknown")
    void unfinished() {
        assertThat(refused(hug("{\"at\": \"\"}"))).containsExactlyInAnyOrder("\"Hug\" without \"Who\"",
                "\"Hug\" without \"Where\"");
        assertThat(findings(KIND, hug("{\"at\": null}")).getFirst().what().in("de"))
                .isEqualTo("„Umarmen“ ohne „Wer“");
    }

    @Test
    @DisplayName("data of a newer version is something a newer version wrote, data that makes no sense is broken")
    void newerOrBroken() {
        assertThat(refused(new ContributedPayload(HUG.payload(), new DataVersion(2),
                JsonMapper.shared().readTree("{}")))).singleElement().asString().contains("newer version");
        assertThat(refused(hug("{\"who\": \"mira\", \"at\": 5}"))).containsExactly("Data that cannot be read");
    }

    @Test
    @DisplayName("a module's step that names somebody or a place that is gone is refused")
    void goneFromForm() {
        assertThat(findings(KIND, HUG.step(new Hug("mira", Spot.cell(SampleScene.MAP, 1, 1))))).isEmpty();
        assertThat(refused(HUG.step(new Hug("eve", Spot.cell(SampleScene.MAP, 1, 1)))))
                .containsExactly("Somebody who is gone");
        assertThat(refused(HUG.step(new Hug("mira", Spot.place(LocationRef.of(GONE, GONE))))))
                .containsExactly("A place that is gone");
    }

    @Test
    @DisplayName("a memory that names somebody or a place that is gone is refused")
    void goneFromMemory() {
        assertThat(refused(memory(Map.of("mira", "young"), Map.of("tom", Spot.cell(SampleScene.MAP, 1, 1))))).isEmpty();
        assertThat(refused(memory(Map.of("eve", "young"), Map.of()))).containsExactly("Somebody who is gone");
        assertThat(refused(memory(Map.of(), Map.of("eve", Spot.cell(SampleScene.MAP, 1, 1)))))
                .containsExactly("Somebody who is gone");
        assertThat(refused(memory(Map.of(), Map.of("mira", Spot.place(LocationRef.of(GONE, GONE))))))
                .containsExactly("A place that is gone");
    }

    @Test
    @DisplayName("what \"only if\" asks is its own value, so a target needs no conditions at answers for it")
    void conditionOfItsOwn() {
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("Toy")).plays(CoreSteps.IF).build();

        assertThat(target.findings(SampleScene.of(SceneStep.builder("s1", CoreSteps.IF.step(new If(
                Terms.time(480, 720)))).build()).exported())).isEmpty();
    }

    @NotNull
    private static ContributedPayload memory(@NotNull final Map<String, String> looks,
                                             @NotNull final Map<String, Spot> places) {
        return CoreSteps.MEMORY.step(new Memory(Optional.empty(), Optional.empty(), Optional.empty(), Map.of(), looks,
                places));
    }

    @Test
    @DisplayName("Parison's own steps that name somebody who is gone are refused, and so is a trigger")
    void goneFromCore() {
        assertThat(refused(CoreSteps.WALK.step(Walk.of("eve", Spot.cell(SampleScene.MAP, 1, 1)))))
                .containsExactly("Somebody who is gone");
        assertThat(refused(CoreSteps.WALK.step(Walk.of("mira", Spot.near("eve")))))
                .containsExactly("Somebody who is gone");
        assertThat(refused(CoreSteps.LINE.step(Line.builder().speaker("eve").build())))
                .containsExactly("Somebody who is gone");
        for (final String who : List.of("mira", "eve")) {
            final Scene.Builder scene = SampleScene.of(wait("s1")).scene().toBuilder().trigger(SceneTrigger.talk(who));
            assertThat(target().build().findings(SampleScene.of().with(scene).exported())).as(who)
                    .hasSize(who.equals("eve") ? 1 : 0);
        }
    }

    @Test
    @DisplayName("the conditions and changes of a module's outcomes are compared like those of answers")
    void outcomesOfModules() {
        final SceneChange change = SceneChange.world(Effect.fact(FactKey.count("toy.steps:hug", "mira"),
                Effect.Change.ADD, new VariableValue.IntegerValue(1)));
        final StepKind kind = hugs(List.of(Outcome.of("yes").changes(List.of(change)), Outcome.of("no")));
        final ContributedPayload step = HUG.step(new Hug("mira", Spot.cell(SampleScene.MAP, 1, 1)));
        final SceneTarget.Builder bare = SceneTarget.of("toy", LocalizedText.of("Toy")).plays(CoreSteps.WAIT, HUG);
        assertThat(texts(bare.build(), kind, step)).containsExactly(SceneFeature.ANSWER_CHANGES.title().in("en"));
        assertThat(texts(target().build(), kind, step)).containsExactly("Changing a fact");
        assertThat(texts(target().effects(Effect.FACT).build(), kind, step)).isEmpty();
    }

    @Test
    @DisplayName("a kind brings its declaration, and one above version 1 has to say how older data becomes it")
    void declaration() {
        assertThat(KIND.declaration()).hasValueSatisfying(brought -> assertThat(brought.type())
                .isEqualTo(HUG.payload()));
        assertThatIllegalArgumentException().isThrownBy(() -> hugs(StepType.of(HUG.payload(), 2, Hug.class),
                List.of())).withMessageContaining("withFixes(");
    }

    @NotNull
    private static SceneStep wait(@NotNull final String id) {
        return SceneStep.builder(id, CoreSteps.WAIT.step(new Wait(5))).build();
    }

    @NotNull
    private static ContributedPayload hug(@NotNull final String data) {
        return new ContributedPayload(HUG.payload(), HUG.version(), JsonMapper.shared().readTree(data));
    }

    @NotNull
    private static StepKind hugs(@NotNull final List<Outcome> outcomes) {
        return hugs(HUG, outcomes);
    }

    @NotNull
    private static StepKind hugs(@NotNull final StepType<Hug> type, @NotNull final List<Outcome> outcomes) {
        final StepKind.Draft<Hug> draft = StepKind.of(type, LocalizedText.of("Hug", Map.of("de", "Umarmen")))
                .fields(FieldSchema.of(
                        Field.of("who", LocalizedText.of("Who", Map.of("de", "Wer")), CutsceneFields.CAST_MEMBER)
                                .asMandatory(),
                        Field.of("at", LocalizedText.of("Where"), CutsceneFields.SPOT).asMandatory()));
        return outcomes.isEmpty() ? draft.changesNothing() : draft.outcomes(hug -> outcomes);
    }

    @NotNull
    private static SceneTarget.Builder target() {
        return SceneTarget.of("toy", LocalizedText.of("Toy"))
                .plays(CoreSteps.WAIT, CoreSteps.WALK, CoreSteps.MEMORY, CoreSteps.LINE, HUG)
                .supports(SceneFeature.TRIGGER, SceneFeature.NEAR, SceneFeature.ANSWER_CHANGES).effects(Effect.FLAG);
    }

    @NotNull
    private static List<SceneFinding> findings(@NotNull final StepKind kind, @NotNull final ContributedPayload step) {
        return target().build().findings(SampleScene.of(SceneStep.builder("s1", step).build())
                .withKinds(List.of(kind)).exported());
    }

    @NotNull
    private static List<String> refused(@NotNull final ContributedPayload step) {
        return findings(KIND, step).stream().map(finding -> finding.what().in("en")).toList();
    }

    @NotNull
    private static List<String> texts(@NotNull final SceneTarget target, @NotNull final StepKind kind,
                                      @NotNull final ContributedPayload step) {
        return target.findings(SampleScene.of(SceneStep.builder("s1", step).build()).withKinds(List.of(kind))
                .exported()).stream().map(finding -> finding.what().in("en")).toList();
    }

    /**
     * The data of the step.
     *
     * @param who who is hugged
     * @param at  where
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Hug(@NotNull String who, @NotNull Spot at) {
    }
}
