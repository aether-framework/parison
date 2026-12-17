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

package de.splatgames.parison.cutscene.replay;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneWays;
import de.splatgames.parison.cutscene.replay.fold.Thing;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.IntUnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Keeps the ways through a scene few, however many choices it has.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SceneWaysTest {

    /**
     * The number the answers change.
     */
    @NotNull
    private static final Thing COINS = new Thing(Thing.Kind.VARIABLE, Stage.COINS);

    /**
     * Returns a scene of choices one after another, each between nothing and some coins.
     *
     * @param choices how many there are
     * @param coins   how many coins the second answer gives, by the number of the choice
     * @return the scene, read
     */
    @NotNull
    private static SceneFold choices(final int choices, @NotNull final IntUnaryOperator coins) {
        final List<SceneStep> steps = new ArrayList<>();
        for (int number = 0; number < choices; number++) {
            steps.add(Stage.step("c" + number, CoreSteps.CHOICE, Choice.builder().answers(List.of(
                    Answer.builder("no").build(), Answer.builder("yes")
                            .effects(List.of(Stage.add(coins.applyAsInt(number)))).build())).build()).build());
        }
        return Stage.fold(Stage.scene(List.of(), steps.toArray(SceneStep[]::new)));
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    @DisplayName("40 choices one after another are read completely, because ways that lead to the same are one")
    void fortyChoices() {
        final SceneWays ways = choices(40, number -> 1).ways();

        assertThat(ways.isComplete()).isTrue();
        assertThat(ways.before("c39", COINS)).hasSize(40).contains(Optional.of(new IntegerValue(0)),
                Optional.of(new IntegerValue(39)));
        assertThat(ways.after(COINS)).hasSize(41);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    @DisplayName("where every way leads somewhere else, reading stops at a bound and says that it is not complete")
    void tooManyWays() {
        final SceneWays ways = choices(25, number -> 1 << number).ways();

        assertThat(ways.isComplete()).isFalse();
        assertThat(ways.after()).hasSizeBetween(1, SceneWays.MAX_WAYS);
        assertThat(ways.isReached("c24")).isTrue();
    }

    @Test
    @DisplayName("steps that lie inside each other are never played, and the rest of the scene is")
    void stepsInsideEachOther() {
        final If on = new If(Stage.is(Stage.FLAGS.getFirst()));
        final SceneFold fold = Stage.fold(Stage.scene(List.of(),
                Stage.step("a", CoreSteps.IF, on).inside(Stage.inside("b", If.THEN)).build(),
                Stage.step("b", CoreSteps.IF, on).inside(Stage.inside("a", If.THEN)).build(),
                Stage.step("self", CoreSteps.WAIT, new Wait(1)).inside(Stage.inside("self", If.THEN)).build(),
                Stage.step("nowhere", CoreSteps.WAIT, new Wait(1)).inside(Stage.inside("gone", If.THEN)).build(),
                Stage.step("rest", CoreSteps.CHANGE, Changes.of(List.of(
                        Stage.add(1)))).length(0).build()));

        assertThat(fold.outline().lost()).extracting(SceneStep::id)
                .containsExactlyInAnyOrder("a", "b", "self", "nowhere");
        assertThat(fold.run(Map.of()).steps()).containsOnlyKeys("rest");
        assertThat(fold.ways().after(COINS)).containsExactly(Optional.of(new IntegerValue(1)));
        assertThat(fold.ways().isReached("a")).isFalse();
    }

    @Test
    @DisplayName("what stands behind the end on every way is never reached, and behind one way it is")
    void behindTheEnd() {
        final SceneFold fold = Stage.fold(Stage.scene(List.of(),
                Stage.step("ask", CoreSteps.CHOICE, Choice.builder().answers(List.of(Answer.builder("stay").build(),
                        Answer.builder("leave").build())).build()).build(),
                Stage.step("stop", CoreSteps.END, new End()).inside(Stage.inside("ask", "leave")).length(0).build(),
                Stage.step("never", CoreSteps.WAIT, new Wait(1)).inside(Stage.inside("ask", "leave")).build(),
                Stage.step("on", CoreSteps.WAIT, new Wait(1)).build()));

        assertThat(fold.ways().isReached("never")).isFalse();
        assertThat(fold.ways().isReached("on")).isTrue();
        assertThat(fold.run(Map.of("ask", "leave")).steps().get("on").reached()).isFalse();
        assertThat(fold.run(Map.of("ask", "stay")).steps().get("on").reached()).isTrue();
    }
}
