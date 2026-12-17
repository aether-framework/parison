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
package de.splatgames.parison.dialog.play;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Compares the walk with {@link SlowTalk} on random conversations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogWalkModelTest {

    /**
     * How many conversations each seed makes up.
     */
    private static final int DIALOGS = 60;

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
     * Writes the steps of a walk like the model does.
     *
     * @param steps the steps
     * @return each as {@code node} or {@code node:way}
     */
    @NotNull
    private static List<String> written(@NotNull final List<Played.Step> steps) {
        return steps.stream().map(step -> step.node() + step.outcome().map(way -> ":" + way).orElse("")).toList();
    }

    /**
     * Compares one walk with the model.
     *
     * @param dialog the conversation
     * @param picks  what is picked
     * @return the walk
     */
    @NotNull
    private static DialogWalk.Walked compare(@NotNull final DialogDocument dialog,
                                             @NotNull final List<PlayRequest.Pick> picks) {
        final SlowTalk model = new SlowTalk(dialog);
        final int used = model.play(picks);
        final DialogWalk.Walked walked = Talk.play(dialog, Optional.empty(), picks);

        assertThat(written(walked.steps())).isEqualTo(model.steps);
        assertThat(walked.stop().why() + walked.stop().node().map(node -> "@" + node).orElse("")).isEqualTo(model.stop);
        final Map<String, String> options = new LinkedHashMap<>();
        walked.stop().options().forEach(option -> options.put(option.outcome(), option.state()));
        assertThat(options).isEqualTo(model.options);
        assertThat(walked.used()).isEqualTo(used);
        final Set<String> on = new HashSet<>(Talk.FLAGS);
        on.removeIf(flag -> !walked.moment().situation().flags().getOrDefault(flag, false));
        assertThat(on).isEqualTo(model.on);
        assertThat(walked.moment().situation().variables().get(Talk.COINS)).isEqualTo(new IntegerValue(model.coins));
        return walked;
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every pick leads where the model says, with the same world, and a walk always stands still")
    void walksLikeTheModel(final long seed) {
        final Random random = new Random(seed);
        int picked = 0;
        for (int number = 0; number < DIALOGS; number++) {
            final DialogDocument dialog = new RandomTalk(random, false).dialog(30);
            final List<PlayRequest.Pick> picks = new ArrayList<>();
            for (int turn = 0; turn < 12; turn++) {
                final DialogWalk.Walked walked = compare(dialog, picks);
                final List<Played.Option> options = walked.stop().options();
                if (options.isEmpty()) {
                    break;
                }
                // Sometimes a way that cannot be picked, which must change nothing.
                picks.subList(walked.used(), picks.size()).clear();
                picks.add(new PlayRequest.Pick(walked.stop().node().orElseThrow(),
                        options.get(random.nextInt(options.size())).outcome()));
                picked++;
            }
        }
        assertThat(picked).isGreaterThan(20);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every node has a place or is listed as one without, each once, and nothing else is there")
    void noNodeIsLost(final long seed) {
        final Random random = new Random(seed);
        for (int number = 0; number < DIALOGS; number++) {
            final DialogDocument dialog = new RandomTalk(random, false).dialog(30);
            final Outline outline = Talk.outline(dialog);
            final List<String> placed = outline.order().stream().map(Outline.Node::id).toList();
            final List<String> all = new ArrayList<>(placed);
            outline.held().forEach(node -> all.add(node.id()));
            outline.astray().forEach(node -> all.add(node.id()));

            assertThat(all).containsExactlyInAnyOrderElementsOf(dialog.nodes().stream().map(DialogNode::id).toList());
            assertThat(placed).as("%s", dialog.nodes())
                    .containsExactlyInAnyOrderElementsOf(new SlowTalk(dialog).played());
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("picking one after the other gives the same world as sending all picks at once")
    void everyStepIsAReplay(final long seed) {
        final Random random = new Random(seed);
        for (int number = 0; number < DIALOGS; number++) {
            final DialogDocument dialog = new RandomTalk(random, false).dialog(30);
            final List<PlayRequest.Pick> picks = new ArrayList<>();
            DialogWalk.Walked before = Talk.play(dialog);
            for (int turn = 0; turn < 8 && !before.stop().options().isEmpty(); turn++) {
                final Played.Option option = before.stop().options().getFirst();
                picks.add(new PlayRequest.Pick(before.stop().node().orElseThrow(), option.outcome()));
                final DialogWalk.Walked after = Talk.play(dialog, Optional.empty(), picks);
                assertThat(after).isEqualTo(Talk.play(dialog, Optional.empty(), picks));
                assertThat(after.steps().subList(0, before.steps().size())).isEqualTo(before.steps());
                before = after;
            }
        }
    }
}
