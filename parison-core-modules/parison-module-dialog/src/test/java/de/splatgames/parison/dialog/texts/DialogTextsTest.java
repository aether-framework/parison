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

package de.splatgames.parison.dialog.texts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.dialog.play.RandomTalk;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.translation.api.owned.DocumentTexts;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests {@link DialogTexts}: which rows of Translation a conversation keeps in use, sets aside and keeps as they are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogTextsTest {

    /**
     * The kinds of nodes the test modules add.
     */
    @NotNull
    private static final KnownNodes KINDS = KnownNodes.of(() -> Talk.KINDS);

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 400).toArray());
    }

    /**
     * Returns the texts a node certainly has.
     *
     * @param node the node
     * @return the names of its texts that the conversation must keep in use or keep as they are
     */
    @NotNull
    private static List<String> textsOf(@NotNull final DialogNode node) {
        return switch (node.body()) {
            case NodeBody.Said ignored -> List.of("n." + node.id());
            case NodeBody.Asked(var choice) -> choice.answers().stream()
                    .map(answer -> "n." + node.id() + ".a." + answer.id()).toList();
            case NodeBody.Added added -> KINDS.read(added.payload())
                    .map(meaning -> meaning.texts().stream().map(text -> "n." + node.id() + ".x." + text.name())
                            .toList())
                    .orElse(List.of("n." + node.id() + ".x.anything"));
            case NodeBody.Unknown ignored -> List.of("n." + node.id(), "n." + node.id() + ".x.anything");
            default -> List.of();
        };
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every text of every node is in use or kept, wherever the node lies, and each is named once")
    void everyTextIsHeld(final long seed) {
        final DialogDocument dialog = new RandomTalk(new Random(seed), false).dialog(60);
        final DocumentTexts texts = DialogTexts.of(dialog, KINDS);
        for (final DialogNode node : dialog.nodes()) {
            for (final String text : textsOf(node)) {
                assertThat(texts.mayHold(text)).as("seed %d: %s of %s", seed, text, node).isTrue();
            }
        }
        final Set<String> ids = new HashSet<>();
        dialog.nodes().forEach(node -> ids.add(node.id()));
        for (final OwnedSlot slot : texts.slots()) {
            final String node = slot.name().substring(2).split("\\.", 2)[0];
            assertThat(ids).as("seed %d: %s names a node of the conversation", seed, slot.name()).contains(node);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the texts of a deleted line or choice are no longer in use, and are again once it is back")
    void aDeletedNodeSetsItsTextsAside(final long seed) {
        final Random random = new Random(seed);
        final DialogDocument dialog = new RandomTalk(random, false).dialog(40);
        final List<DialogNode> spoken = dialog.nodes().stream()
                .filter(node -> node.body() instanceof NodeBody.Said || node.body() instanceof NodeBody.Asked)
                .toList();
        if (spoken.isEmpty()) {
            return;
        }
        final DialogNode gone = spoken.get(random.nextInt(spoken.size()));
        final List<DialogNode> rest = new ArrayList<>(dialog.nodes());
        rest.remove(gone);
        final DialogDocument without = new DialogDocument(dialog.key(), dialog.note(), dialog.cast(),
                dialog.unread(), rest, dialog.unknown());
        final DocumentTexts after = DialogTexts.of(without, KINDS);
        for (final String text : textsOf(gone)) {
            assertThat(after.mayHold(text)).as("seed %d: %s after deleting %s", seed, text, gone.id()).isFalse();
            assertThat(DialogTexts.of(dialog, KINDS).mayHold(text)).as("seed %d: %s back", seed, text).isTrue();
        }
    }

    @Test
    @DisplayName("translators read the texts in the order of the outline, then those of nodes without a place")
    void readingOrder() {
        final DialogDocument dialog = Talk.dialog(
                Talk.line("c").within(Talk.in("b", "y")),
                Talk.line("lost").within(Talk.in("nowhere", "then")),
                Talk.line("a"),
                Talk.choice("b", Talk.answer("x"), Talk.answer("y")),
                Talk.line("d"));
        assertThat(DialogTexts.of(dialog, KINDS).slots()).extracting(OwnedSlot::name)
                .containsExactly("n.a", "n.b.a.x", "n.b.a.y", "n.c", "n.d", "n.lost");
    }

    @Test
    @DisplayName("a conversation of 5,000 lines and choices names every text, each once")
    void aLongConversation() {
        final List<DialogNode> nodes = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            nodes.add(i % 10 == 9 ? Talk.choice("c" + i, Talk.answer("x"), Talk.answer("y")) : Talk.line("l" + i));
        }
        final DocumentTexts texts = DialogTexts.of(Talk.dialog(nodes), KINDS);
        assertThat(texts.slots()).hasSize(4500 + 2 * 500);
        assertThat(texts.slots()).extracting(OwnedSlot::name).doesNotHaveDuplicates()
                .allMatch(texts::mayHold).contains("n.l0", "n.c4999.a.y");
    }

    @Test
    @DisplayName("the node of a module that is switched off, a broken node and a kind nobody knows keep their texts")
    void whatCannotBeReadIsKept() {
        final DialogDocument dialog = Talk.dialog(Talk.gone("off"), Talk.unknown("dream"),
                DialogNode.of("broken", Talk.gate("g", -1, true).body()), Talk.gate("gate", 2, true));
        final DocumentTexts texts = DialogTexts.of(dialog, KINDS);
        assertThat(texts.mayHold("n.off.x.w0")).isTrue();
        assertThat(texts.mayHold("n.broken.x.w0")).isTrue();
        assertThat(texts.mayHold("n.dream")).isTrue();
        assertThat(texts.mayHold("n.dream.a.q")).isTrue();
        assertThat(texts.mayHold("n.gate.x.w1")).isTrue();
        assertThat(texts.mayHold("n.gate.x.w2")).isFalse();
        assertThat(texts.mayHold("n.dreamer")).as("the kept texts of one node are not another's").isFalse();
        assertThat(texts.slots()).filteredOn(slot -> slot.name().equals("n.gate.x.w0"))
                .extracting(slot -> slot.maxLength().getAsInt()).containsExactly(20);
    }

    @Test
    @DisplayName("a line names the character who says it and the conversation's note; a speaker who left names none")
    void speakerAndNote() {
        final Participant mira = Participant.character("mira", CharacterRef.of("0198d0c0-0000-7000-8000-0000000000aa"));
        final DialogNode said = DialogNode.of("a", new NodeBody.Said(Line.builder().speaker("mira").build()));
        final DialogNode left = DialogNode.of("b", new NodeBody.Said(Line.builder().speaker("ben").build()));
        final DialogDocument dialog = new DialogDocument("talk", Optional.of("At the harbor, at night"),
                List.of(mira), List.of(), List.of(said, left), Map.of());
        final List<OwnedSlot> slots = DialogTexts.of(dialog, KINDS).slots();
        assertThat(slots.get(0).speaker()).map(speaker -> speaker.speaker())
                .contains(DocumentRef.of("0198d0c0-0000-7000-8000-0000000000aa"));
        assertThat(slots.get(0).context()).contains("At the harbor, at night");
        assertThat(slots.get(1).speaker()).isEmpty();
    }
}
