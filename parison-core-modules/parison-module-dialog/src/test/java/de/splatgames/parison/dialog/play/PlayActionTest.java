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

import de.splatgames.parison.dialog.DialogModule;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.NodeKinds;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Plays conversations as the browser asks for it: stored and from the screen, at every limit and one over, and without
 * a word of what the person may not see.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PlayActionTest {

    /**
     * The id of the stored conversation.
     */
    private static final String TALK = "0198d0c0-0000-7000-8000-0000000000d1";

    /**
     * The id of a quest the person may not see.
     */
    private static final String SECRET = "0198d0c0-0000-7000-8000-0000000000e1";

    /**
     * The id of a quest the person may see.
     */
    private static final String OPEN = "0198d0c0-0000-7000-8000-0000000000e2";

    /**
     * The module under test.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(DialogModule.class);

    /**
     * Returns a run of the play action with a world the person may read and the kinds of nodes of {@link Talk}.
     *
     * @return the run
     */
    @NotNull
    private static ActionRun<PlayRequest, Played> playing() {
        return TESTER.action(PlayAction.PLAY).services(TalkServices.playing())
                .rights(DocumentRef.of("world"), DocumentRights.read(WorldApi.ID));
    }

    /**
     * Returns what the browser sends for nodes on its screen.
     *
     * @param nodes the nodes
     * @return the conversation
     */
    @NotNull
    private static Sent sent(@NotNull final List<DialogNode> nodes) {
        return new Sent((ObjectNode) DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, Talk.dialog(nodes))
                .result().orElseThrow());
    }

    /**
     * Asks for a play from the start.
     *
     * @param nodes the nodes on the screen
     * @return the question
     */
    @NotNull
    private static PlayRequest ask(@NotNull final DialogNode... nodes) {
        return new PlayRequest(Optional.empty(), Optional.of(sent(List.of(nodes))), Optional.empty(), List.of(),
                Optional.empty());
    }

    /**
     * Asks for a play with something assumed about the world.
     *
     * @param world what is assumed
     * @param nodes the nodes on the screen
     * @return the question
     */
    @NotNull
    private static PlayRequest ask(@NotNull final WorldOverride world, @NotNull final DialogNode... nodes) {
        return new PlayRequest(Optional.empty(), Optional.of(sent(List.of(nodes))), Optional.empty(), List.of(),
                Optional.of(new Sent((ObjectNode) WorldOverride.CODEC.encodeStart(JsonNodeOps.INSTANCE, world).result()
                        .orElseThrow())));
    }

    /**
     * Returns why a play is refused.
     *
     * @param question the question
     * @return the reason
     */
    @NotNull
    private static String refused(@NotNull final PlayRequest question) {
        return String.valueOf(playing().run(question).failure());
    }

    /**
     * Returns lines.
     *
     * @param count how many
     * @return the nodes
     */
    @NotNull
    private static DialogNode[] lines(final int count) {
        return IntStream.range(0, count).mapToObj(number -> Talk.line("n" + number)).toArray(DialogNode[]::new);
    }

    /**
     * Returns nodes of which each lies in the one before.
     *
     * @param levels how many
     * @return the nodes
     */
    @NotNull
    private static DialogNode[] nested(final int levels) {
        return IntStream.range(0, levels).mapToObj(level -> level == 0 ? Talk.when("d0", Talk.is(0))
                : Talk.when("d" + level, Talk.is(0)).within(Talk.in("d" + (level - 1), Within.THEN)))
                .toArray(DialogNode[]::new);
    }

    @Test
    @DisplayName("a stored conversation and the same one on the screen are played alike, with what changed")
    void storedAndSent() {
        final DialogNode[] nodes = {Talk.line("hello"), Talk.changes("set", Talk.set(0, true), Talk.earn(3))};
        final Played stored = playing().documents(new ProjectDocument<>(DialogApi.TYPE, TALK, "Talk",
                Talk.dialog(nodes))).run(new PlayRequest(Optional.of(TALK), Optional.empty(), Optional.empty(),
                List.of(), Optional.empty())).requireOutput();

        assertThat(playing().run(ask(nodes)).requireOutput()).isEqualTo(stored);
        assertThat(stored.stop().why()).isEqualTo("over");
        assertThat(stored.changed()).containsExactly("flag:" + Talk.FLAGS.getFirst(), "variable:" + Talk.COINS);
        assertThat(stored.now()).containsEntry("variable:" + Talk.COINS, new IntegerValue(3));
        assertThat(stored.before()).containsEntry("flag:" + Talk.FLAGS.getFirst(), new IntegerValue(0));
        assertThat(playing().run(ask(lines(1))).requireOutput().of()).isNotEqualTo(stored.of());
    }

    @Test
    @DisplayName("a conversation that does not exist is refused, whatever its id looks like")
    void missing() {
        for (final String id : List.of(SECRET, "not an id")) {
            assertThat(playing().run(new PlayRequest(Optional.of(id), Optional.empty(), Optional.empty(), List.of(),
                    Optional.empty())).failure()).isEqualTo("There is no such dialog outside the trash");
            assertThat(TESTER.action(PlayAction.WAYS).services(TalkServices.playing()).run(new WaysRequest(
                    Optional.of(id), Optional.empty())).failure()).isEqualTo(
                    "There is no such dialog outside the trash");
        }
    }

    @Test
    @DisplayName("what is assumed about a document the person may not see is not told back")
    void hidesFacts() {
        final WorldOverride world = WorldOverride.builder().fact(FactKey.count("toy.quest:stage", SECRET),
                new IntegerValue(1)).fact(FactKey.count("toy.quest:stage", OPEN), new IntegerValue(2)).build();
        final Played played = playing().unreadable(DocumentRef.of(SECRET)).rights(DocumentRef.of(OPEN),
                DocumentRights.read(DialogApi.ID)).run(ask(world, lines(1))).requireOutput();

        assertThat(played.toString()).contains(OPEN).doesNotContain(SECRET);
    }

    @Test
    @DisplayName("a dialog id sent beside the content opens nothing, also when the person may not read that dialog")
    void idBesideContent() {
        final Played played = playing().documents(new ProjectDocument<>(DialogApi.TYPE, SECRET, "Hidden",
                        Talk.dialog(Talk.line("hidden-line")))).unreadable(DocumentRef.of(SECRET))
                .run(new PlayRequest(Optional.of(SECRET), Optional.of(sent(List.of(Talk.line("mine")))),
                        Optional.empty(), List.of(), Optional.empty())).requireOutput();

        assertThat(played.toString()).doesNotContain("hidden-line");
        assertThat(played.steps()).isNotEmpty();
    }

    @Test
    @DisplayName("2,000 nodes, 8 answers, 8 levels and 100 changes are played, and one more is refused")
    void limits() {
        final Answer[] answers = IntStream.range(0, 9).mapToObj(number -> Talk.answer("a" + number))
                .toArray(Answer[]::new);
        final Effect[] changes = Collections.nCopies(101, Talk.earn(1)).toArray(Effect[]::new);
        final List<DialogNode> most = new ArrayList<>(List.of(nested(8)));
        most.add(Talk.changes("set", List.of(changes).subList(0, 100).toArray(Effect[]::new)));
        most.add(Talk.choice("ask", List.of(answers).subList(0, 8).toArray(Answer[]::new)));
        most.addAll(List.of(lines(1_990)));
        assertThat(playing().run(ask(most.toArray(DialogNode[]::new))).requireOutput().stop().node()).contains("ask");

        assertThat(refused(ask(lines(2_001)))).isEqualTo(
                "This dialog has 2,001 nodes. Up to 2,000 can be played; split it into several dialogs");
        assertThat(refused(ask(Talk.choice("ask", answers)))).isEqualTo("A choice of this dialog has 9 answers. Up to "
                + "8 can be played; move some into a second choice");
        assertThat(refused(ask(nested(9)))).isEqualTo("The nodes of this dialog lie more than 8 levels deep. Move the "
                + "inner ones up, or behind a jump");
        assertThat(refused(ask(Talk.changes("set", changes)))).isEqualTo("One node of this dialog changes 101 things. "
                + "Up to 100 can be played; spread them over several nodes");
    }

    @Test
    @DisplayName("1,000 picks and 2,000 assumptions are taken, and one more is refused")
    void limitsOfTheQuestion() {
        for (final int count : new int[]{1_000, 1_001}) {
            final PlayRequest question = new PlayRequest(Optional.empty(), Optional.of(sent(List.of(Talk.line("a")))),
                    Optional.empty(), Collections.nCopies(count, new PlayRequest.Pick("a", "b")), Optional.empty());
            assertThat(refused(question)).isEqualTo(count == 1_000 ? "null" : "This play has 1,001 picks. Up to 1,000 "
                    + "can be played; start again, or start further down");
        }
        for (final int count : new int[]{2_000, 2_001}) {
            final WorldOverride.Builder world = WorldOverride.builder();
            IntStream.range(0, count).forEach(number -> world.input("toy.quest/i" + number, "x"));
            assertThat(refused(ask(world.build(), lines(1)))).isEqualTo(count == 2_000 ? "null" : "These are 2,001 "
                    + "assumptions about the world. Up to 2,000 can be played with");
        }
    }

    @Test
    @DisplayName("199,999 values may be sent, and 200,001 are refused before the conversation is read")
    void limitOfTheSize() {
        for (final int values : new int[]{199_999, 200_001}) {
            final ObjectNode json = JsonNodeFactory.instance.objectNode();
            // Each value counts one when it is listed and one when it is looked at, except the object itself.
            final ArrayNode list = json.putArray("later");
            IntStream.range(0, 99_998).forEach(list::add);
            if (values > 200_000) {
                list.add(0);
            }
            final String answer = refused(new PlayRequest(Optional.empty(), Optional.of(new Sent(json)),
                    Optional.empty(), List.of(), Optional.empty()));
            assertThat(answer).isEqualTo(values == 199_999 ? "null"
                    : "This dialog holds more than 200,000 values. Split it into several dialogs");
        }
    }

    @Test
    @DisplayName("what cannot be read is refused with one sentence, and so is a project without a world")
    void refusals() {
        final ObjectNode odd = JsonNodeFactory.instance.objectNode().put("nodes", 5);
        assertThat(refused(new PlayRequest(Optional.empty(), Optional.of(new Sent(odd)), Optional.empty(), List.of(),
                Optional.empty()))).isEqualTo("The dialog cannot be read");
        assertThat(refused(new PlayRequest(Optional.empty(), Optional.of(sent(List.of())), Optional.empty(), List.of(),
                Optional.of(new Sent(odd.objectNode().put("minute", "noon")))))).isEqualTo(
                "What was assumed about the world cannot be read");
        assertThat(TESTER.action(PlayAction.PLAY).services(TalkServices.playing().without(WorldApi.WORLD_SERVICE))
                .run(ask(lines(1))).failure()).isEqualTo(
                "Playing a dialog needs the Dialogs and the World module in this project");
    }

    /**
     * Asks for the ways of nodes.
     *
     * @param services the services of the project
     * @param nodes    the nodes
     * @return the ways by the id of the node
     */
    @NotNull
    private static Map<String, Ways.Told> ways(@NotNull final TalkServices services,
                                               @NotNull final List<DialogNode> nodes) {
        return TESTER.action(PlayAction.WAYS).services(services).run(new WaysRequest(Optional.empty(),
                Optional.of(sent(nodes)))).requireOutput().nodes();
    }

    @Test
    @DisplayName("every node of another module tells its ways with their titles, or why nobody knows them")
    void tellsWays() {
        final Map<String, Ways.Told> ways = ways(TalkServices.playing(), List.of(Talk.line("hello"),
                Talk.gate("two", 2, true), Talk.script("run"), Talk.gone("gone"), Talk.gate("broken", -1, false),
                Talk.gate("most", 64, false), Talk.gate("more", 65, false)));

        assertThat(ways.keySet()).containsExactly("two", "run", "gone", "broken", "most", "more");
        assertThat(ways.get("two")).isEqualTo(new Ways.Told("known", List.of(
                new Ways.Way("w0", Optional.of(LocalizedText.of("Way 0", Map.of("de", "Weg 0"))),
                        Optional.of("n.two.x.w0")),
                new Ways.Way("w1", Optional.of(LocalizedText.of("Way 1", Map.of("de", "Weg 1"))),
                        Optional.of("n.two.x.w1")))));
        assertThat(ways.get("run")).isEqualTo(new Ways.Told("known", List.of()));
        assertThat(ways.get("gone")).isEqualTo(new Ways.Told("module-off", List.of()));
        assertThat(ways.get("broken")).isEqualTo(new Ways.Told("unreadable", List.of()));
        assertThat(ways.get("most").ways()).hasSize(64);
        assertThat(ways.get("more")).isEqualTo(new Ways.Told("unreadable", List.of()));
    }

    @Test
    @DisplayName("2,000 nodes with 64 ways each do not make the answer larger than 2,000,000 letters")
    void boundsWays() {
        final Map<String, Ways.Told> ways = ways(TalkServices.playing(), IntStream.range(0, 2_000)
                .mapToObj(number -> Talk.gate("g" + number, 64, true)).toList());

        assertThat(ways).hasSize(2_000);
        assertThat(ways.get("g0").state()).isEqualTo("known");
        assertThat(ways.get("g1999")).isEqualTo(new Ways.Told("too-many", List.of()));
        assertThat(ways.values().stream().flatMap(told -> told.ways().stream()).mapToLong(way -> 32
                + way.outcome().length() + way.text().orElseThrow().length() + way.title().orElseThrow().text().length()
                + way.title().orElseThrow().in("de").length()).sum()).isBetween(1_990_000L, 2_000_000L);
    }

    @Test
    @DisplayName("the kinds of nodes that are switched on are what the module tells others")
    void kinds() {
        final NodeKinds known = () -> List.copyOf(KnownNodes.of(() -> List.of(Talk.KINDS.getFirst(),
                Talk.KINDS.getFirst())).all());
        assertThat(known.all()).hasSize(1);
        assertThat(Talk.gone("a").body()).isInstanceOfSatisfying(NodeBody.Added.class, added ->
                assertThat(KnownNodes.of(known).isKnown(added.payload())).isFalse());
    }

    @Test
    @DisplayName("what is true where it stands still starts the next play, which goes on from there")
    void goesOn() {
        final DialogNode[] nodes = {Talk.changes("set", Talk.set(0, true), Talk.earn(3)),
            Talk.choice("ask", Talk.answer("a"))};
        final Played first = playing().run(ask(nodes)).requireOutput();
        final Played next = playing().run(new PlayRequest(Optional.empty(), Optional.of(sent(List.of(nodes))),
                Optional.empty(), List.of(), Optional.of(first.start()))).requireOutput();

        assertThat(next.before()).containsEntry("variable:" + Talk.COINS, new IntegerValue(3));
        assertThat(next.now()).containsEntry("variable:" + Talk.COINS, new IntegerValue(6))
                .containsEntry("flag:" + Talk.FLAGS.getFirst(), new IntegerValue(1));
        assertThat(next.changed()).containsExactly("variable:" + Talk.COINS);
    }
}
