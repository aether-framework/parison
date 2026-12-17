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

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Turn;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;

/**
 * Makes up what several people write at the same time: steps that all start with the same one, of somebody else each,
 * between a step before and one that waits for them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MergedSteps {

    /**
     * How many people play.
     */
    private static final int PEOPLE = 6;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private MergedSteps() {
    }

    /**
     * Returns who plays.
     *
     * @return the cast
     */
    @NotNull
    static List<CastMember> cast() {
        return IntStream.range(0, PEOPLE).mapToObj(who -> Stage.member("p" + who, CastStart.at(Stage.cell(who, 0))))
                .toList();
    }

    /**
     * Makes the steps up.
     *
     * @param random where the numbers come from
     * @return the steps: the one before, those together with it, and the one after them
     */
    @NotNull
    static List<SceneStep> of(@NotNull final Random random) {
        final List<SceneStep> steps = new ArrayList<>();
        steps.add(Stage.step("first", CoreSteps.WALK, Walk.of("p0", Stage.cell(4, 4)).pace(100)).build());
        for (int who = 0; who < PEOPLE; who++) {
            final StepStart start = random.nextInt(3) == 0 ? StepStart.after("first") : StepStart.with("first");
            final SceneStep.Builder step = random.nextInt(4) == 0
                    ? Stage.step("wait" + who, CoreSteps.WAIT, new Wait(random.nextInt(5_000)))
                    : random.nextInt(3) == 0 ? Stage.step("turn" + who, CoreSteps.TURN, new Turn("p" + who,
                            Optional.of(Facing.EAST), Optional.empty())).length(random.nextInt(900))
                            : Stage.step("walk" + who, CoreSteps.WALK, Walk.of("p" + who,
                                    Stage.cell(random.nextInt(11), random.nextInt(11))).pace(50));
            steps.add(step.start(start.withDelay(random.nextInt(5) * 100)).holds(random.nextInt(4) > 0).build());
        }
        steps.add(Stage.step("last", CoreSteps.WALK, Walk.of("p1", Stage.cell(9, 9)).pace(100)).build());
        return steps;
    }
}
