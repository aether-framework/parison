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

package de.splatgames.parison.dialog.example;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.TextNames;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.dialog.play.RandomTalk;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.Participant;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests {@link ExampleCopy}: a copy never touches what the conversation had, and copying twice gives two copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ExampleCopy")
final class ExampleCopyTest {

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 300).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("copying twice into any conversation keeps its steps and adds two whole, separate copies")
    void twiceGivesTwo(final long seed) {
        final Random random = new Random(seed);
        final DialogDocument target = random.nextInt(4) == 0 ? Talk.dialog(List.of())
                : new RandomTalk(random, false).dialog(40);
        final List<DialogExample> all = List.of(DialogExample.values());
        final DialogExample example = all.get(random.nextInt(all.size()));
        final ExampleCopy first = ExampleCopy.into(target, example, "de", numbered());
        final ExampleCopy second = ExampleCopy.into(first.dialog(), example, "de", numbered());

        final List<DialogNode> nodes = second.dialog().nodes();
        assertThat(nodes.subList(0, target.nodes().size())).isEqualTo(target.nodes());
        assertThat(nodes).hasSize(target.nodes().size() + 2 * example.nodes().size());
        assertThat(second.dialog().cast().subList(0, target.cast().size())).isEqualTo(target.cast());
        assertThat(second.dialog().cast()).isEqualTo(first.dialog().cast());
        assertThat(second.dialog().key()).isEqualTo(target.key());
        final Set<String> before = refs(target);
        assertThat(first.added()).doesNotContainAnyElementsOf(before).doesNotContainAnyElementsOf(second.added());
        assertThat(second.added()).doesNotContainAnyElementsOf(before);
        final Outline outline = Talk.outline(second.dialog());
        final Set<String> placed = new HashSet<>();
        outline.order().forEach(node -> placed.add(node.id()));
        assertThat(placed).containsAll(first.added()).containsAll(second.added());
        for (final ExampleCopy copy : List.of(first, second)) {
            assertThat(copy.texts()).hasSameSizeAs(example.texts());
            assertThat(copy.texts().keySet()).allMatch(slot -> copy.added().stream()
                    .anyMatch(id -> slot.equals(TextNames.ofLine(id)) || slot.startsWith(TextNames.ofLine(id) + ".")));
            assertThat(copy.texts().values()).noneMatch(String::isBlank);
        }
        assertThat(first.texts().keySet()).doesNotContainAnyElementsOf(second.texts().keySet());
    }

    @ParameterizedTest
    @EnumSource(DialogExample.class)
    @DisplayName("every line and answer of an example has words in English, German and Japanese")
    void everyTextIsWritten(@NotNull final DialogExample example) {
        for (final DialogNode node : example.nodes()) {
            switch (node.body()) {
                case NodeBody.Said ignored -> assertThat(example.texts()).containsKey(TextNames.ofLine(node.id()));
                case NodeBody.Asked(var choice) -> choice.answers().forEach(answer ->
                        assertThat(example.texts()).containsKey(TextNames.ofAnswer(node.id(), answer.id())));
                default -> {
                    // No words.
                }
            }
        }
        example.texts().values().forEach(words -> assertThat(words.translations()).containsOnlyKeys("de", "ja"));
    }

    @Test
    @DisplayName("a step lying in a step that is gone is not adopted by the copy, and the player stays one")
    void astrayStepsStayAstray() {
        final DialogDocument target = new DialogDocument("talk", java.util.Optional.empty(),
                List.of(Participant.player("me")), List.of(), List.of(Talk.line("lost").within(Talk.in("hello",
                "then"))), java.util.Map.of());
        final ExampleCopy copy = ExampleCopy.into(target, DialogExample.GREETING, "fr", numbered());

        assertThat(copy.added()).first().isEqualTo("hello_2");
        assertThat(copy.dialog().cast()).hasSize(2).filteredOn(Participant::isPlayer).hasSize(1);
        assertThat(copy.texts()).containsEntry("n.hello_2", "Halt! Who goes there at this hour?");
        assertThat(copy.dialog().nodes()).filteredOn(node -> node.body() instanceof NodeBody.Said)
                .filteredOn(node -> node.id().equals("traveler_2"))
                .allMatch(node -> ((NodeBody.Said) node.body()).line().speaker().orElseThrow().equals("me"));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("copying, deleting the copy and copying again never names a step after one that had words before")
    void deletedCopiesKeepTheirNames(final long seed) {
        final Random random = new Random(seed);
        final Supplier<String> tails = ExampleCopy.randomTails(random);
        final List<DialogExample> all = List.of(DialogExample.values());
        final Set<String> slots = new HashSet<>();
        final Set<String> ids = new HashSet<>();
        DialogDocument target = Talk.dialog(List.of());
        for (int round = 0; round < 30; round++) {
            final ExampleCopy copy = ExampleCopy.into(target, all.get(random.nextInt(all.size())), "en", tails);

            // Translation keeps the rows of deleted steps set aside under their names, so no name may come back.
            assertThat(copy.texts()).isNotEmpty();
            assertThat(copy.texts().keySet()).noneMatch(slots::contains);
            assertThat(copy.added()).noneMatch(ids::contains).allMatch(id -> id.matches("[a-z0-9_]+"));
            slots.addAll(copy.texts().keySet());
            ids.addAll(copy.added());
            target = random.nextBoolean() ? Talk.dialog(List.of()) : copy.dialog();
        }
    }

    @Test
    @DisplayName("a tail that is taken is passed over for the next one")
    void takenTailsArePassedOver() {
        final ExampleCopy first = ExampleCopy.into(Talk.dialog(List.of()), DialogExample.GREETING, "en",
                List.of("_a", "_b").iterator()::next);
        final ExampleCopy second = ExampleCopy.into(first.dialog(), DialogExample.GREETING, "en",
                List.of("_a", "_b").iterator()::next);

        assertThat(first.added()).first().isEqualTo("hello_a");
        assertThat(second.added()).first().isEqualTo("hello_b");
    }

    /**
     * Returns the tails {@code ""}, {@code "_2"}, {@code "_3"} and so on, for ids that are easy to read in a test.
     *
     * @return a new supplier of the tails
     */
    @NotNull
    static Supplier<String> numbered() {
        final int[] next = {1};
        return () -> {
            final int number = next[0]++;
            return number == 1 ? "" : "_" + number;
        };
    }

    /**
     * Returns every step id a conversation has or points at.
     *
     * @param dialog the conversation
     * @return the ids
     */
    @NotNull
    private static Set<String> refs(@NotNull final DialogDocument dialog) {
        final Set<String> ids = new HashSet<>();
        dialog.nodes().forEach(node -> {
            ids.add(node.id());
            node.in().ifPresent(in -> ids.add(in.node()));
            if (node.body() instanceof NodeBody.Jump(var to)) {
                ids.add(to);
            }
        });
        return ids;
    }
}
