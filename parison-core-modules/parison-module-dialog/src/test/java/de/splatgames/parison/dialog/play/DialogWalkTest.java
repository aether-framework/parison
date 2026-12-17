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
import static org.assertj.core.api.Assertions.tuple;

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Plays conversations one by one: where each stands still, what it tells, and where it ends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogWalkTest {

    /**
     * A greeting with two answers, of which the first leads into a line.
     */
    @NotNull
    private static final DialogDocument GREETING = Talk.dialog(Talk.line("hello"),
            Talk.choice("ask", Talk.answer("yes"), Talk.answer("no", Talk.is(0))),
            Talk.line("glad").within(Talk.in("ask", "yes")), Talk.line("bye"));

    /**
     * Returns where a walk stands still.
     *
     * @param walked the walk
     * @return the reason, and the node if there is one
     */
    @NotNull
    private static String stop(@NotNull final DialogWalk.Walked walked) {
        return walked.stop().why() + walked.stop().node().map(node -> " " + node).orElse("");
    }

    /**
     * Returns the nodes a walk passed.
     *
     * @param walked the walk
     * @return their ids
     */
    @NotNull
    private static List<String> nodes(@NotNull final DialogWalk.Walked walked) {
        return walked.steps().stream().map(Played.Step::node).toList();
    }

    /**
     * Returns what a walk notes.
     *
     * @param walked the walk
     * @return each as {@code why node}
     */
    @NotNull
    private static List<String> notes(@NotNull final DialogWalk.Walked walked) {
        return walked.notes().stream().map(note -> note.why() + " " + note.node()).toList();
    }

    @Test
    @DisplayName("a choice names every answer with its text and why it is not offered, and goes on behind itself")
    void answers() {
        final DialogWalk.Walked asked = Talk.play(GREETING);

        assertThat(stop(asked)).isEqualTo("choice ask");
        assertThat(asked.stop().options()).extracting(Played.Option::outcome, Played.Option::state,
                        Played.Option::text)
                .containsExactly(tuple("yes", "offered", Optional.of("n.ask.a.yes")),
                        tuple("no", "not-now", Optional.of("n.ask.a.no")));
        assertThat(asked.stop().options().getFirst().explanation()).isEmpty();
        assertThat(asked.stop().options().getLast().explanation()).isPresent();

        final DialogWalk.Walked done = Talk.play(GREETING, "ask:yes");
        assertThat(nodes(done)).containsExactly("hello", "ask", "glad", "bye");
        assertThat(stop(done)).isEqualTo("over");
        assertThat(done.sure()).isTrue();
        assertThat(done.notes()).isEmpty();
    }

    @Test
    @DisplayName("a pick that does not fit anymore is left out, with everything after it, and the walk tells so")
    void oldPicks() {
        for (final String[] picks : new String[][]{{"ask:no", "ask:yes"}, {"ask:gone"}, {"bye:yes"}}) {
            final DialogWalk.Walked walked = Talk.play(GREETING, picks);
            assertThat(walked.used()).isZero();
            assertThat(stop(walked)).isEqualTo("choice ask");
        }
    }

    @Test
    @DisplayName("an answer that can be given once is taken the second time")
    void onceOnly() {
        final DialogDocument dialog = Talk.dialog(Talk.choice("ask", Talk.once("secret"), Talk.answer("bye")),
                Talk.jump("again", "ask").within(Talk.in("ask", "secret")));

        final DialogWalk.Walked second = Talk.play(dialog, "ask:secret");
        assertThat(second.stop().options()).extracting(Played.Option::state).containsExactly("taken", "offered");
        assertThat(second.taken()).containsExactly(new Played.Step("ask", Optional.of("secret")));
        assertThat(Talk.play(dialog, "ask:secret", "ask:secret").used()).isEqualTo(1);
    }

    @Test
    @DisplayName("a condition nobody can decide lets the person say how it goes on, and their word is noted")
    void undecidable() {
        final DialogDocument dialog = Talk.dialog(Talk.when("mood", Talk.MAYBE),
                Talk.line("good").within(Talk.in("mood", "then")), Talk.line("bad").within(Talk.in("mood",
                        "otherwise")));

        final DialogWalk.Walked asked = Talk.play(dialog);
        assertThat(stop(asked)).isEqualTo("ask mood");
        assertThat(asked.steps()).isEmpty();
        assertThat(asked.stop().options()).allSatisfy(option -> {
            assertThat(option.state()).isEqualTo("maybe");
            assertThat(option.explanation()).isPresent();
        });
        final DialogWalk.Walked bad = Talk.play(dialog, "mood:otherwise");
        assertThat(nodes(bad)).containsExactly("mood", "bad");
        assertThat(notes(bad)).containsExactly("picked-maybe mood");
    }

    @Test
    @DisplayName("where it is not certain that there is an answer, going on without one can be picked")
    void perhapsNoAnswer() {
        final DialogDocument dialog = Talk.dialog(Talk.choice("ask", Talk.answer("a", Talk.MAYBE)), Talk.line("bye"));

        assertThat(Talk.play(dialog).stop().options()).extracting(Played.Option::outcome).containsExactly("a", "*none");
        assertThat(nodes(Talk.play(dialog, "ask:*none"))).containsExactly("ask", "bye");
    }

    @Test
    @DisplayName("a choice without an offered answer is passed over, and noted")
    void noAnswer() {
        final DialogWalk.Walked walked = Talk.play(Talk.dialog(Talk.choice("ask", Talk.answer("a", Talk.is(0))),
                Talk.choice("empty"), Talk.line("bye")));

        assertThat(nodes(walked)).containsExactly("ask", "empty", "bye");
        assertThat(notes(walked)).containsExactly("no-answer ask", "no-answer empty");
    }

    @Test
    @DisplayName("a called scene stands still, and what is asked of the world afterwards is noted as unsure")
    void callsScene() {
        final DialogDocument dialog = Talk.dialog(Talk.call("scene"), Talk.when("flag", Talk.is(0)), Talk.line("bye"));

        assertThat(stop(Talk.play(dialog))).isEqualTo("call scene");
        final DialogWalk.Walked walked = Talk.play(dialog, "scene:*continue");
        assertThat(notes(walked)).containsExactly("call scene", "unsure flag");
        assertThat(walked.sure()).isFalse();
    }

    @Test
    @DisplayName("nodes nobody can play are passed over, each with its reason, and nothing inside them is played")
    void passesOver() {
        final DialogWalk.Walked walked = Talk.play(Talk.dialog(Talk.unknown("dream"), Talk.gone("gone"),
                Talk.gate("broken", -1, false), Talk.script("script"),
                Talk.line("inside").within(Talk.in("dream", "a")), Talk.line("held").within(Talk.in("gone", "w0"))));

        assertThat(nodes(walked)).containsExactly("dream", "gone", "broken", "script");
        assertThat(notes(walked)).containsExactly("unknown-node dream", "module-off gone", "unreadable broken",
                "unknown-change script");
        assertThat(walked.notes().getLast().reason()).map(LocalizedText::text).contains("Runs a script");
        assertThat(walked.sure()).isFalse();
    }

    @Test
    @DisplayName("a container of another module with one silent way is entered, with several the person says which")
    void containers() {
        final DialogDocument one = Talk.dialog(Talk.gate("gate", 1, false), Talk.line("in").within(Talk.in("gate",
                "w0")), Talk.when("flag", Talk.is(2)), Talk.line("set").within(Talk.in("flag", "then")));
        assertThat(nodes(Talk.play(one))).containsExactly("gate", "in", "flag", "set");

        final DialogDocument two = Talk.dialog(Talk.gate("gate", 2, false));
        assertThat(stop(Talk.play(two))).isEqualTo("ask gate");
        final DialogWalk.Walked spoken = Talk.play(Talk.dialog(Talk.gate("gate", 1, true)));
        assertThat(stop(spoken)).isEqualTo("choice gate");
        assertThat(spoken.stop().options().getFirst().text()).contains("n.gate.x.w0");
    }

    @Test
    @DisplayName("a jump to a node that is gone or without a place stands still there")
    void jumpToNowhere() {
        final DialogNode lost = Talk.line("lost").within(Talk.in("gone", "a"));
        for (final String target : List.of("gone", "lost")) {
            final DialogWalk.Walked walked = Talk.play(Talk.dialog(Talk.jump("go", target), Talk.line("bye"), lost));
            assertThat(stop(walked)).isEqualTo("nowhere go");
            assertThat(nodes(walked)).containsExactly("go");
        }
        assertThat(stop(Talk.play(GREETING, Optional.of("gone"), List.of()))).isEqualTo("nowhere gone");
    }

    @Test
    @DisplayName("a circle in which nothing changes is stopped at the jump, one that changes something is not")
    void circles() {
        assertThat(stop(Talk.play(Talk.dialog(Talk.line("a"), Talk.jump("b", "a"))))).isEqualTo("loop b");
        assertThat(stop(Talk.play(Talk.dialog(Talk.jump("self", "self"))))).isEqualTo("loop self");
        final DialogWalk.Walked once = Talk.play(Talk.dialog(Talk.when("if", Talk.is(0)),
                Talk.end("stop").within(Talk.in("if", "then")), Talk.changes("set", Talk.set(0, true)),
                Talk.jump("back", "if")));
        assertThat(stop(once)).isEqualTo("end stop");
    }

    @Test
    @DisplayName("a conversation that goes on and on stands still after 500 lines, and goes on when told to")
    void endless() {
        final DialogDocument dialog = Talk.dialog(Talk.line("more"), Talk.changes("coin", Talk.earn(1)),
                Talk.jump("back", "more"));

        final DialogWalk.Walked walked = Talk.play(dialog);
        assertThat(stop(walked)).isEqualTo("too-long coin");
        assertThat(nodes(walked)).filteredOn("more"::equals).hasSize(500);
        final List<PlayRequest.Pick> on = new ArrayList<>();
        DialogWalk.Walked last = walked;
        while (!last.stop().options().isEmpty()) {
            on.add(new PlayRequest.Pick(last.stop().node().orElseThrow(), "*continue"));
            last = Talk.play(dialog, Optional.empty(), on);
            assertThat(on).hasSizeLessThan(20);
        }
        assertThat(stop(last)).startsWith("too-long");
        assertThat(last.steps()).hasSize(10_000);
    }

    @Test
    @DisplayName("the work grows with what is played, not with its square, and stops at its limit")
    void workIsBounded() {
        final long small = Talk.play(Talk.dialog(chain(500))).work();
        final long large = Talk.play(Talk.dialog(chain(1_900))).work();
        assertThat(large).isBetween(small * 3, small * 4);

        final Answer[] heavy = IntStream.range(0, 8).mapToObj(number -> Talk.answer("a" + number,
                new Condition.All(IntStream.range(0, 200)
                        .mapToObj(part -> Talk.is(0)).toList()))).toArray(Answer[]::new);
        final DialogWalk.Walked walked = Talk.play(Talk.dialog(Talk.changes("coin", Talk.earn(1)),
                Talk.choice("ask", heavy), Talk.jump("back", "coin")));
        assertThat(stop(walked)).startsWith("too-long").satisfies(stop -> assertThat(walked.stop().options())
                .isEmpty());
        assertThat(walked.work()).isBetween(200_000L, 200_000L + 8 * 201 + 10);
    }

    /**
     * Returns nodes that change something, one after the other.
     *
     * @param size how many
     * @return the nodes
     */
    @NotNull
    private static List<DialogNode> chain(final int size) {
        return IntStream.range(0, size).mapToObj(number -> Talk.changes("n" + number, Talk.earn(1))).toList();
    }
}
