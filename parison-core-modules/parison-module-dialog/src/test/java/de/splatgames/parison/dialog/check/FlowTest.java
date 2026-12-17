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
package de.splatgames.parison.dialog.check;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.dialog.play.RandomTalk;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.play.Walks;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Subject;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Holds what is said about the ways of a conversation against walks that try every pick.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FlowTest {

    /**
     * Returns the seeds.
     *
     * @return a few of them, or all in the long run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 500).toArray());
    }

    /**
     * Returns the nodes that are said to be reached.
     *
     * @param dialog the conversation
     * @return their ids
     */
    @NotNull
    private static Set<String> reached(@NotNull final DialogDocument dialog) {
        final Outline outline = Talk.outline(dialog);
        final Flow flow = new Flow(outline);
        final Set<String> reached = new HashSet<>(outline.order().stream().map(Outline.Node::id).toList());
        reached.removeIf(id -> !flow.isReached(id));
        return reached;
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("exactly the nodes that some walk reaches are reachable, when each way can be taken")
    void reachableIsWhatWalksReach(final long seed) {
        final Random random = new Random(seed);
        for (int number = 0; number < 40; number++) {
            final DialogDocument dialog = new RandomTalk(random, true).dialog(12);
            assertThat(reached(dialog)).as("%s", dialog.nodes()).isEqualTo(Walks.reached(dialog));
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("no walk reaches a node that is told to be unreachable, whatever the conditions say")
    void walksReachNothingElse(final long seed) {
        final Random random = new Random(seed);
        for (int number = 0; number < 40; number++) {
            final DialogDocument dialog = new RandomTalk(random, false).dialog(12);
            assertThat(reached(dialog)).as("%s", dialog.nodes()).containsAll(Walks.reached(dialog));
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a walk that is stopped in a circle is in one that is told, and nobody leaves one without a way out")
    void circlesAreFound(final long seed) {
        final Random random = new Random(seed);
        for (int number = 0; number < 40; number++) {
            final DialogDocument dialog = new RandomTalk(random, true).dialog(12);
            final Set<String> told = new HashSet<>();
            new Flow(Talk.outline(dialog)).circles().forEach(circle -> {
                told.addAll(circle.nodes());
                if (!circle.leavable()) {
                    assertThat(Walks.isLeft(dialog, circle.nodes())).as("%s %s", circle, dialog.nodes()).isFalse();
                }
            });
            assertThat(told).as("%s", dialog.nodes()).containsAll(Walks.certainLoops(dialog));
        }
    }

    @Test
    @DisplayName("2,000 nodes that all jump to each other, or lie in each other, are read without running out of stack")
    void largeConversations() {
        final DialogDocument ring = Talk.dialog(IntStream.range(0, 2_000)
                .mapToObj(number -> Talk.jump("n" + number, "n" + (number + 1) % 2_000)).toList());
        assertThat(new Flow(Talk.outline(ring)).circles()).singleElement()
                .satisfies(circle -> assertThat(circle.nodes()).hasSize(2_000));

        final DialogDocument deep = Talk.dialog(IntStream.range(0, 2_000).mapToObj(number -> number == 0
                ? Talk.when("n0", Talk.MAYBE)
                : Talk.when("n" + number, Talk.MAYBE).within(Talk.in("n" + (number - 1), Within.THEN))).toList());
        assertThat(reached(deep)).hasSize(2_000);
    }

    @Test
    @DisplayName("a flag and its opposite are always answered, and too many cases are not tried")
    void everyCase() {
        assertThat(Settled.isAnyAlways(List.of(Talk.is(0), new Condition.Not(Talk.is(0))))).contains(true);
        assertThat(Settled.isAnyAlways(List.of(Talk.is(0), new Condition.Not(Talk.is(1))))).contains(false);
        assertThat(Settled.isAnyAlways(List.of())).contains(false);
        assertThat(Settled.isAnyAlways(List.of(Talk.is(0), Condition.ALWAYS))).contains(true);
        assertThat(Settled.isAnyAlways(terms(8))).contains(false);
        assertThat(Settled.isAnyAlways(terms(9))).isEmpty();
        assertThat(Settled.isAnyAlways(IntStream.range(0, 64).mapToObj(part -> Talk.is(0)).toList())).contains(false);
        assertThat(Settled.isAnyAlways(IntStream.range(0, 65).mapToObj(part -> Talk.is(0)).toList())).isEmpty();
    }

    /**
     * Returns conditions that ask for different things.
     *
     * @param size how many
     * @return the conditions
     */
    @NotNull
    private static List<Condition> terms(final int size) {
        return IntStream.range(0, size).<Condition>mapToObj(number -> new Condition.Term("toy.nodes/mood" + number,
                Subject.THIS, Map.of())).toList();
    }
}
