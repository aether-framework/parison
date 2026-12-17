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

import de.splatgames.parison.dialog.DialogModule;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.UnreadParticipant;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.play.TalkServices;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Finds every problem of a conversation once, at the right node and in three languages, and none where there is none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DialogCheckTest {

    /**
     * The module under test.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(DialogModule.class);

    /**
     * The id of the document that declares the world.
     */
    @NotNull
    private static final String WORLD = "0198d0c0-0000-7000-8000-0000000000cc";

    /**
     * The id of a flag and a variable the world does not declare.
     */
    @NotNull
    private static final String GONE = "0198d0c0-0000-7000-8000-0000000000dd";

    /**
     * Checks a conversation in a project with a world and the kinds of nodes of {@link Talk}.
     *
     * @param dialog   the conversation
     * @param services the services of the project
     * @return the problems
     */
    @NotNull
    private static List<Problem> check(@NotNull final DialogDocument dialog, @NotNull final TalkServices services) {
        return TESTER.checks().documents(new ProjectDocument<>(DialogApi.TYPE, "talk", "Talk", dialog))
                .services(services).extensions(Extensions.from(Talk.KINDS.stream()
                        .map(kind -> Contributed.of(DialogApi.NODE_KINDS, ModuleId.of("toy.nodes"), kind)).toList()))
                .problems();
    }

    /**
     * Checks nodes and describes what was found.
     *
     * @param nodes the nodes
     * @return each problem as {@code severity code path}
     */
    @NotNull
    private static List<String> found(@NotNull final DialogNode... nodes) {
        return check(Talk.dialog(nodes), TalkServices.playing()).stream().map(DialogCheckTest::told).toList();
    }

    /**
     * Describes a problem.
     *
     * @param problem the problem
     * @return {@code severity code path}
     */
    @NotNull
    private static String told(@NotNull final Problem problem) {
        return problem.severity() + " " + problem.code() + " " + problem.place().path();
    }

    /**
     * Checks that nodes have exactly one problem, with its words.
     *
     * @param told     the problem as {@code severity code path}
     * @param en       the English words
     * @param de       the German words
     * @param ja       the Japanese words
     * @param problems what was found
     */
    private static void only(@NotNull final String told, @NotNull final String en, @NotNull final String de,
                             @NotNull final String ja, @NotNull final List<Problem> problems) {
        assertThat(problems).extracting(DialogCheckTest::told).containsExactly(told);
        assertThat(problems.getFirst().message()).isEqualTo(en);
        assertThat(problems.getFirst().translations()).containsExactlyInAnyOrderEntriesOf(Map.of("de", de, "ja", ja));
    }

    /**
     * Keeps the problems of one kind.
     *
     * @param code     the kind
     * @param problems the problems
     * @return those of the kind
     */
    @NotNull
    private static List<Problem> named(@NotNull final String code, @NotNull final List<Problem> problems) {
        return problems.stream().filter(problem -> problem.code().equals(code)).toList();
    }

    /**
     * Returns a change of a newer version.
     *
     * @return the change
     */
    @NotNull
    private static Effect unknownChange() {
        return Effect.CODEC.parse(JsonNodeOps.INSTANCE, JsonNodeFactory.instance.objectNode().put("set", "weather")
                .put("value", "rain")).result().orElseThrow();
    }

    /**
     * Returns the problems of some nodes.
     *
     * @param nodes the nodes
     * @return the problems
     */
    @NotNull
    private static List<Problem> of(@NotNull final DialogNode... nodes) {
        return check(Talk.dialog(nodes), TalkServices.playing());
    }

    /**
     * Returns a line somebody says.
     *
     * @param id      the id of the node
     * @param speaker the id of the participant
     * @return the node
     */
    @NotNull
    private static DialogNode said(@NotNull final String id, @NotNull final String speaker) {
        return DialogNode.of(id, new NodeBody.Said(Line.builder().speaker(speaker).build()));
    }

    /**
     * Returns answers without a condition.
     *
     * @param count how many
     * @return the answers
     */
    @NotNull
    private static Answer[] answers(final int count) {
        return IntStream.range(0, count).mapToObj(number -> Talk.answer("a" + number)).toArray(Answer[]::new);
    }

    /**
     * Returns changes.
     *
     * @param count how many
     * @return the changes
     */
    @NotNull
    private static Effect[] earnings(final int count) {
        return IntStream.range(0, count).mapToObj(number -> Talk.earn(1)).toArray(Effect[]::new);
    }

    /**
     * Returns a choice with two answers of one id, as it is stored.
     *
     * @return the node
     */
    @NotNull
    private static DialogNode twice() {
        final ObjectNode raw = JsonNodeFactory.instance.objectNode().put("kind", "choice");
        final var answers = raw.putObject("choice").putArray("answers");
        answers.addObject().put("id", "a");
        answers.addObject().put("id", "a");
        return DialogNode.of("ask", new NodeBody.Unknown(raw));
    }

    @Test
    @DisplayName("a conversation without a fault, with every kind of node and all texts, has no problem")
    void cleanDialog() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"), Talk.choice("ask", Talk.answer("yes"),
                        Talk.answer("no", Talk.is(0))), Talk.changes("set", Talk.earn(1)).within(Talk.in("ask", "yes")),
                Talk.jump("again", "hello").within(Talk.in("ask", "yes")), Talk.when("if", Talk.is(0)),
                Talk.end("stop").within(Talk.in("if", "then")), Talk.gate("gate", 2, true), Talk.script("run"));

        assertThat(check(dialog, TalkServices.playing().with(Map.of("n.hello", Map.of("en", "Hi"),
                "n.ask.a.yes", Map.of("de", "Ja"), "n.ask.a.no", Map.of("en", "No"),
                "n.gate.x.w0", Map.of("en", "A"), "n.gate.x.w1", Map.of("en", "B"))))).isEmpty();
        assertThat(found()).isEmpty();
    }

    @Test
    @DisplayName("a conversation of more than 2,000 nodes is told once, and nothing else is looked at")
    void tooManyNodes() {
        only("ERROR too-many-nodes /nodes",
                "This dialog has more than 2000 nodes, so it cannot be played or checked. Move a part of it "
                        + "into a second dialog.",
                "Dieser Dialog hat mehr als 2000 Knoten und lässt sich deshalb weder abspielen noch prüfen. "
                        + "Verschiebe einen Teil in einen zweiten Dialog.",
                "この会話には2000個を超えるノードがあるため、再生も検査もできません。一部を別の会話に移してください。",
                check(Talk.dialog(IntStream.rangeClosed(0, 2_000)
                        .mapToObj(number -> Talk.unknown("n" + number)).toList()), TalkServices.playing()));
    }

    @Test
    @DisplayName("a participant nobody can read is told, and their lines have a speaker")
    void unreadParticipant() {
        only("WARNING participant-unreadable /cast",
                "A participant cannot be read here, perhaps because a newer Parison wrote it. It is kept as "
                        + "it is; update Parison, or add the participant again.",
                "Ein Teilnehmer lässt sich hier nicht lesen, vielleicht weil ein neueres Parison ihn "
                        + "geschrieben hat. Er bleibt, wie er ist; aktualisiere Parison oder füge ihn neu hinzu.",
                "読み取れない参加者がいます。新しい Parison で書かれた可能性があります。内容はそのまま残ります。Parison を更新するか、参加者を追加し直してください。",
                check(new DialogDocument("talk", Optional.empty(), List.of(), List.of(new UnreadParticipant(0, "odd",
                        JsonNodeFactory.instance.objectNode().put("id", "odd"))), List.of(said("a", "odd")),
                        Map.of()), TalkServices.playing()));
    }

    @Test
    @DisplayName("a line of somebody who was taken out of the cast is told, one of nobody is not")
    void missingSpeaker() {
        only("ERROR speaker-missing /nodes/{a}",
                "Whoever says this line does not take part in the dialog anymore. Choose who says it.",
                "Wer diese Zeile sagt, nimmt nicht mehr am Dialog teil. Wähle, wer sie sagt.",
                "このセリフの話し手は会話の参加者ではなくなっています。話し手を選んでください。",
                of(said("a", "ghost"), Talk.line("b")));
    }

    @Test
    @DisplayName("a choice whose answers share an id is told as that, and not as something unknown")
    void answerTwice() {
        only("ERROR answer-twice /nodes/{ask}",
                "Two answers of this choice have the same id, so the choice cannot be played. Add one of "
                        + "them again and delete the old one.",
                "Zwei Antworten dieser Auswahl haben dieselbe Kennung, deshalb lässt sie sich nicht "
                        + "abspielen. Füge eine davon neu hinzu und lösche die alte.",
                "この選択肢には同じ ID の答えが2つあるため再生できません。片方を追加し直し、古い方を削除してください。",
                of(twice()));
    }

    @Test
    @DisplayName("a node nobody can read is told")
    void unreadableNode() {
        only("WARNING node-unreadable /nodes/{a}",
                "This node cannot be read here, perhaps because a newer Parison wrote it. It is kept and "
                        + "skipped in play; update Parison, or replace the node.",
                "Dieser Knoten lässt sich hier nicht lesen, vielleicht weil ein neueres Parison ihn "
                        + "geschrieben hat. Er bleibt und wird beim Abspielen übergangen; aktualisiere Parison oder "
                        + "ersetze den Knoten.",
                "このノードは読み取れません。新しい Parison で書かれた可能性があります。内容は残り、再生では飛ばされます。Parison を更新するか、ノードを置き換えてください。",
                of(Talk.unknown("a")));
    }

    @Test
    @DisplayName("a node its own module fails over is told with the name of the module")
    void moduleCannotRead() {
        only("WARNING module-cannot-read /nodes/{a}",
                "The module toy.nodes cannot read this node of its own. It is kept and skipped in play; "
                        + "update the module, or replace the node.",
                "Das Modul toy.nodes kann diesen eigenen Knoten nicht lesen. Er bleibt und wird beim "
                        + "Abspielen übergangen; aktualisiere das Modul oder ersetze den Knoten.",
                "モジュール toy.nodes は自身のこのノードを読み取れません。内容は残り、再生では飛ばされます。モジュールを更新するか、ノードを置き換えてください。",
                of(Talk.gate("a", -1, false)));
    }

    @Test
    @DisplayName("a node of a module that is not switched on is told with the name of the module")
    void moduleOff() {
        only("WARNING module-off /nodes/{a}",
                "The module toy.gone, which added this node, is not switched on in this project. The node is "
                        + "kept and skipped in play; switch the module on, or delete the node.",
                "Das Modul toy.gone, das diesen Knoten hinzugefügt hat, ist in diesem Projekt nicht "
                        + "eingeschaltet. Der Knoten bleibt und wird beim Abspielen übergangen; schalte das Modul ein "
                        + "oder lösche den Knoten.",
                "このノードを追加したモジュール toy.gone はこのプロジェクトで有効になっていません。ノードは残り、再生では飛ばされます。モジュールを有効にするか、ノードを削除してください。",
                of(Talk.gone("a")));
    }

    @Test
    @DisplayName("a choice with nine answers cannot be played")
    void tooManyAnswers() {
        only("ERROR too-many-answers /nodes/{ask}",
                "This choice has 9 answers, and a dialog with more than 8 in one choice cannot be played. "
                        + "Move some into a second choice.",
                "Diese Auswahl hat 9 Antworten; mit mehr als 8 in einer Auswahl lässt sich ein Dialog nicht "
                        + "abspielen. Verschiebe einige in eine zweite Auswahl.",
                "この選択肢には答えが9個あります。1つの選択肢に8個を超える会話は再生できません。一部を別の選択肢に移してください。",
                of(Talk.choice("ask", answers(9))));
    }

    @Test
    @DisplayName("a choice with five answers is hard to take in")
    void manyAnswers() {
        only("INFO many-answers /nodes/{ask}",
                "This choice has 5 answers. More than 4 are hard to take in; see whether it can be asked in "
                        + "two steps.",
                "Diese Auswahl hat 5 Antworten. Mehr als 4 sind schwer zu überblicken; schau, ob sich in "
                        + "zwei Schritten fragen lässt.",
                "この選択肢には答えが5個あります。4個を超えると把握しにくくなります。2段階で尋ねられないか検討してください。",
                of(Talk.choice("ask", answers(5))));
    }

    @Test
    @DisplayName("more than 100 changes in one node are told")
    void tooManyChanges() {
        only("ERROR too-many-changes /nodes/{set}",
                "More than 100 things change here at once, so the dialog cannot be played. Spread them over "
                        + "several nodes.",
                "Hier ändern sich mehr als 100 Dinge auf einmal, deshalb lässt sich der Dialog nicht "
                        + "abspielen. Verteile sie auf mehrere Knoten.",
                "ここでは一度に100個を超える変更があるため、会話を再生できません。複数のノードに分けてください。",
                of(Talk.changes("set", earnings(101))));
    }

    @Test
    @DisplayName("more than 100 changes in one answer are told at the choice")
    void tooManyChangesOfAnAnswer() {
        only("ERROR too-many-changes /nodes/{ask}",
                "More than 100 things change here at once, so the dialog cannot be played. Spread them over "
                        + "several nodes.",
                "Hier ändern sich mehr als 100 Dinge auf einmal, deshalb lässt sich der Dialog nicht "
                        + "abspielen. Verteile sie auf mehrere Knoten.",
                "ここでは一度に100個を超える変更があるため、会話を再生できません。複数のノードに分けてください。",
                of(Talk.choice("ask", Answer.builder("a").effects(List.of(earnings(101))).build())));
    }

    @Test
    @DisplayName("a node on the ninth level is told")
    void tooDeep() {
        only("ERROR too-deep /nodes/{d8}",
                "This node lies more than 8 levels deep, so the dialog cannot be played. Move it further out "
                        + "and lead there with a jump.",
                "Dieser Knoten liegt mehr als 8 Ebenen tief, deshalb lässt sich der Dialog nicht abspielen. "
                        + "Verschiebe ihn weiter nach außen und führe mit einem Sprung dorthin.",
                "このノードは8階層より深いため、会話を再生できません。外側に移し、ジャンプでつないでください。",
                of(IntStream.range(0, 9).mapToObj(depth -> depth == 0
                        ? Talk.when("d0", Talk.is(0)) : Talk.when("d" + depth, Talk.is(0))
                        .within(Talk.in("d" + (depth - 1), Within.THEN))).toArray(DialogNode[]::new)));
    }

    @Test
    @DisplayName("a node whose answer is gone is told")
    void noPlace() {
        only("WARNING no-place /nodes/{lost}",
                "The answer or branch this node lay in is gone, so it is never played. Move it to where it "
                        + "belongs, or delete it.",
                "Die Antwort oder der Zweig, in dem dieser Knoten lag, ist weg, deshalb wird er nie "
                        + "abgespielt. Verschiebe ihn dorthin, wo er hingehört, oder lösche ihn.",
                "このノードが入っていた答えや分岐がなくなったため、再生されることはありません。正しい場所に移すか、削除してください。",
                of(Talk.choice("ask", Talk.answer("a")), Talk.line("lost").within(Talk.in("ask", "b"))));
    }

    @Test
    @DisplayName("a jump to a node that was deleted is told")
    void jumpToNothing() {
        only("ERROR jump-nowhere /nodes/{go}",
                "This jump leads to a node that is gone. Choose where the dialog goes on, or delete the jump.",
                "Dieser Sprung führt zu einem Knoten, den es nicht mehr gibt. Wähle, wo der Dialog "
                        + "weitergeht, oder lösche den Sprung.",
                "このジャンプの先のノードはもうありません。会話の続く先を選ぶか、ジャンプを削除してください。",
                of(Talk.jump("go", "gone")));
    }

    @Test
    @DisplayName("a jump to a node without a place is told in other words, next to that node")
    void jumpToUnplayed() {
        only("ERROR jump-nowhere /nodes/{go}",
                "This jump leads to a node that is not played, because it has no place or lies in something "
                        + "that cannot be read. Move that node, or choose another one.",
                "Dieser Sprung führt zu einem Knoten, der nicht abgespielt wird, weil er keinen Platz hat "
                        + "oder in etwas liegt, das sich nicht lesen lässt. Verschiebe jenen Knoten oder wähle einen "
                        + "anderen.",
                "このジャンプの先は再生されないノードです。場所がないか、読み取れないものの中にあります。そのノードを移すか、別のノードを選んでください。",
                named("jump-nowhere", of(Talk.jump("go", "lost"), Talk.line("lost").within(Talk.in("gone", "a")))));
    }

    @Test
    @DisplayName("only the first node behind an end is told")
    void afterEnd() {
        only("WARNING after-end /nodes/{b}",
                "This node stands behind an end and is never reached. Move it before the end, lead to it "
                        + "with a jump, or delete it.",
                "Dieser Knoten steht hinter einem Ende und wird nie erreicht. Verschiebe ihn vor das Ende, "
                        + "führe mit einem Sprung zu ihm oder lösche ihn.",
                "このノードは終了の後ろにあり、到達することがありません。終了の前に移すか、ジャンプでつなぐか、削除してください。",
                of(Talk.end("a"), Talk.line("b"), Talk.line("c")));
    }

    @Test
    @DisplayName("only the first node behind a jump is told")
    void afterJump() {
        only("WARNING unreachable /nodes/{b}",
                "This node stands behind a jump and is never reached. Move it before the jump, lead to it "
                        + "with another jump, or delete it.",
                "Dieser Knoten steht hinter einem Sprung und wird nie erreicht. Verschiebe ihn vor den "
                        + "Sprung, führe mit einem anderen Sprung zu ihm oder lösche ihn.",
                "このノードはジャンプの後ろにあり、到達することがありません。ジャンプの前に移すか、別のジャンプでつなぐか、削除してください。",
                of(Talk.jump("a", "d"), Talk.line("b"), Talk.line("c"), Talk.line("d")));
    }

    @Test
    @DisplayName("only the first node in a way that can never be taken is told")
    void noWay() {
        only("WARNING unreachable /nodes/{b}",
                "No way leads to this node: every way before it ends, jumps elsewhere or can never be taken. "
                        + "Lead to it with a jump, or delete it.",
                "Zu diesem Knoten führt kein Weg: Jeder Weg davor endet, springt woandershin oder kann nie "
                        + "genommen werden. Führe mit einem Sprung zu ihm oder lösche ihn.",
                "このノードに至る道がありません。手前の道はすべて終わるか、別の場所へ移るか、選ばれることがありません。ジャンプでつなぐか、削除してください。",
                of(Talk.when("a", new Condition.Not(Condition.ALWAYS)), Talk.line("b").within(Talk.in("a", "then")),
                        Talk.line("c").within(Talk.in("a", "then"))));
    }

    @Test
    @DisplayName("a choice without an answer that can be given is told")
    void noAnswer() {
        only("WARNING no-answer /nodes/{ask}",
                "This choice offers no answer, so the dialog passes over it. Add an answer, or delete the "
                        + "choice.",
                "Diese Auswahl bietet keine Antwort an, deshalb geht der Dialog über sie hinweg. Füge eine "
                        + "Antwort hinzu oder lösche die Auswahl.",
                "この選択肢には選べる答えがないため、会話はそのまま先へ進みます。答えを追加するか、選択肢を削除してください。",
                of(Talk.choice("ask", Talk.answer("a", new Condition.Not(Condition.ALWAYS)))));
    }

    @Test
    @DisplayName("a choice whose only lasting answer has a condition is told as possible")
    void perhapsNoAnswer() {
        only("INFO maybe-no-answer /nodes/{ask}",
                "It can happen that this choice offers no answer, and the dialog then passes over it. Add an "
                        + "answer without a condition that can be given again, unless one of the conditions is always "
                        + "true.",
                "Es kann vorkommen, dass diese Auswahl keine Antwort anbietet; der Dialog geht dann über sie "
                        + "hinweg. Füge eine Antwort ohne Bedingung hinzu, die sich wiederholen lässt, außer eine der "
                        + "Bedingungen stimmt immer.",
                "この選択肢では答えが1つも出ない場合があり、そのとき会話はそのまま先へ進みます。いずれかの条件が必ず成り立つのでなければ、条件がなく何度でも選べる答えを追加してください。",
                of(Talk.choice("ask", Talk.once("a"), Talk.answer("b", Talk.is(0)))));
    }

    @Test
    @DisplayName("a circle without a way out is told at the node that closes it")
    void circle() {
        only("ERROR circle /nodes/{b}",
                "The dialog goes round here forever, because no way leads out and the player is never asked. "
                        + "Lead out of the circle, or ask the player.",
                "Der Dialog geht hier ewig im Kreis, weil kein Weg hinausführt und der Spieler nie gefragt "
                        + "wird. Führe aus dem Kreis hinaus oder frage den Spieler.",
                "会話がここで永遠に回り続けます。抜け出す道がなく、プレイヤーに尋ねることもないためです。輪の外へ出る道を作るか、プレイヤーに尋ねてください。",
                of(Talk.line("a"), Talk.jump("b", "a")));
    }

    @Test
    @DisplayName("a circle whose condition can never change its mind is told")
    void circleWithoutChange() {
        only("WARNING circle /nodes/{back}",
                "The dialog can go round here forever: nothing in the circle changes, so its condition never "
                        + "gets another answer. Change something in it, or ask the player.",
                "Der Dialog kann hier ewig im Kreis gehen: Nichts im Kreis ändert sich, also fällt seine "
                        + "Bedingung nie anders aus. Ändere darin etwas oder frage den Spieler.",
                "会話がここで永遠に回り続ける可能性があります。この輪の中では何も変わらないため、条件の答えも変わりません。中で何かを変えるか、プレイヤーに尋ねてください。",
                of(Talk.when("if", Talk.is(0)), Talk.line("a").within(Talk.in("if", "then")),
                        Talk.jump("back", "if").within(Talk.in("if", "then"))));
    }

    @Test
    @DisplayName("a condition that can never be answered is told with its reason")
    void faultyCondition() {
        only("ERROR condition-fault /nodes/{if}",
                "A condition here can never be answered (The value to of core.world/time: A value is "
                        + "required). Open the condition and set it again.",
                "Eine Bedingung hier lässt sich nie beantworten (The value to of core.world/time: A value is "
                        + "required). Öffne die Bedingung und stelle sie neu ein.",
                "ここには答えの出ない条件があります（The value to of core.world/time: A value is required）。条件を開いて設定し直してください。",
                of(Talk.when("if", new Condition.Term(Terms.TIME, Subject.THIS,
                        Map.of("from", JsonNodeFactory.instance.numberNode(60))))));
    }

    @Test
    @DisplayName("a flag that was deleted is told once for a node that asks for it and changes it")
    void goneFlag() {
        only("ERROR flag-gone /nodes/{ask}",
                "A condition or a change here uses a flag that was deleted. Choose another flag.",
                "Eine Bedingung oder Änderung hier nutzt einen Schalter, den es nicht mehr gibt. Wähle einen anderen "
                        + "Schalter.",
                "ここの条件または変更は、削除されたフラグを使っています。別のフラグを選んでください。",
                of(Talk.choice("ask", Talk.answer("a"), Answer.builder("b").when(new Condition.Term(Terms.FLAG,
                        Subject.THIS, Map.of(Terms.FLAG_PARAM, reference("flag")))).effects(List.of(Effect.flag(
                        FlagRef.of(WORLD, GONE), true))).build())));
        assertThat(found(Talk.when("if", new Condition.Term(Terms.FLAG, Subject.THIS, Map.of(Terms.FLAG_PARAM,
                reference("flag")))))).containsExactly("ERROR flag-gone /nodes/{if}");
        assertThat(found(Talk.changes("set", Effect.flag(FlagRef.of(WORLD, GONE), true))))
                .containsExactly("ERROR flag-gone /nodes/{set}");
    }

    @Test
    @DisplayName("a flag that was deleted is told for a node of another module too, in its ways and changes")
    void goneFlagInAddedNode() {
        assertThat(found(Talk.ward("ward"))).containsExactly("ERROR flag-gone /nodes/{ward}");
        assertThat(found(Talk.charm("charm"))).containsExactly("ERROR flag-gone /nodes/{charm}");
        assertThat(found(Talk.gate("gate", 2, false))).isEmpty();
    }

    @Test
    @DisplayName("a variable that was deleted is told")
    void goneVariable() {
        only("ERROR variable-gone /nodes/{if}",
                "A condition or a change here uses a variable that was deleted. Choose another variable.",
                "Eine Bedingung oder Änderung hier nutzt eine Variable, die es nicht mehr gibt. Wähle eine andere "
                        + "Variable.",
                "ここの条件または変更は、削除された変数を使っています。別の変数を選んでください。",
                of(Talk.when("if", new Condition.Term(Terms.VARIABLE, Subject.THIS, Map.of(Terms.VARIABLE_PARAM,
                        reference("variable"))))));
    }

    /**
     * Returns a reference to something the world does not declare.
     *
     * @param kind {@code flag} or {@code variable}
     * @return the reference as a condition holds it
     */
    @NotNull
    private static ObjectNode reference(@NotNull final String kind) {
        final ObjectNode reference = JsonNodeFactory.instance.objectNode().put(kind, GONE);
        reference.putObject("world").put("document", WORLD);
        return reference;
    }

    @Test
    @DisplayName("a condition no module of the project offers is told once with the name of the module")
    void conditionOfAnotherModule() {
        only("WARNING condition-module-off /nodes/{if}",
                "A condition here comes from the module toy.nodes, which does not offer it in this project, "
                        + "so nobody knows its answer. Switch the module on or update it, or set another condition.",
                "Eine Bedingung hier stammt vom Modul toy.nodes, das sie in diesem Projekt nicht anbietet, "
                        + "deshalb kennt niemand ihre Antwort. Schalte das Modul ein, aktualisiere es oder stelle eine "
                        + "andere Bedingung ein.",
                "ここにはモジュール toy.nodes の条件がありますが、このプロジェクトでは提供されていないため、答えが分かりません。モジュールを有効にするか更新するか、"
                        + "別の条件を設定してください。",
                of(Talk.when("if", new Condition.All(List.of(Talk.MAYBE, Talk.MAYBE)))));
    }

    @Test
    @DisplayName("a change nobody can read is told")
    void unreadableChange() {
        only("WARNING change-unreadable /nodes/{set}",
                "Something that changes here cannot be read, perhaps because a newer Parison wrote it. It is "
                        + "kept; update Parison, or set the change again.",
                "Etwas, das sich hier ändert, lässt sich nicht lesen, vielleicht weil ein neueres Parison es "
                        + "geschrieben hat. Es bleibt; aktualisiere Parison oder stelle die Änderung neu ein.",
                "ここでの変更の一部が読み取れません。新しい Parison で書かれた可能性があります。内容は残ります。Parison を更新するか、変更を設定し直してください。",
                of(Talk.changes("set", unknownChange())));
    }

    @Test
    @DisplayName("a line nobody has written in any language is told")
    void emptyText() {
        only("WARNING text-empty /nodes/{a}",
                "Nobody has written what is said here yet. Write the text, or delete what has none.",
                "Hier hat noch niemand geschrieben, was gesagt wird. Schreibe den Text oder lösche, was "
                        + "keinen hat.",
                "ここで話す内容がまだ書かれていません。テキストを書くか、テキストのないものを削除してください。",
                check(Talk.dialog(Talk.line("a")), TalkServices.playing().with(Map.of("n.a", Map.of("en", " ")))));
    }

    @Test
    @DisplayName("a text longer than its place is told with both numbers")
    void longText() {
        only("ERROR text-too-long /nodes/{gate}",
                "The text in de has 21 characters, and only 20 fit here. Shorten it.",
                "Der Text in de hat 21 Zeichen, und nur 20 passen hier hinein. Kürze ihn.",
                "de のテキストは21文字ですが、ここに入るのは20文字までです。短くしてください。",
                check(Talk.dialog(Talk.gate("gate", 1, true)), TalkServices.playing().with(Map.of("n.gate.x.w0",
                        Map.of("de", "x".repeat(21))))));
    }

    @Test
    @DisplayName("what is as large as allowed has no problem")
    void atTheLimits() {
        final List<DialogNode> nodes = new ArrayList<>();
        nodes.add(Talk.choice("ask", answers(4)));
        nodes.add(Talk.changes("set", earnings(100)));
        nodes.add(Talk.when("d1", Talk.is(0)));
        for (int depth = 2; depth <= 8; depth++) {
            nodes.add(Talk.when("d" + depth, Talk.is(0)).within(Talk.in("d" + (depth - 1), Within.THEN)));
        }
        IntStream.range(nodes.size(), 2_000).forEach(number -> nodes.add(Talk.line("n" + number)));
        assertThat(check(Talk.dialog(nodes), TalkServices.playing())).isEmpty();
        assertThat(found(Talk.choice("ask", answers(8)))).containsExactly("INFO many-answers /nodes/{ask}");
    }

    @Test
    @DisplayName("only the outermost of the nodes that lie too deep is told")
    void deeperStill() {
        final DialogNode[] nodes = IntStream.range(0, 12).mapToObj(depth -> depth == 0 ? Talk.when("d0", Talk.is(0))
                : Talk.when("d" + depth, Talk.is(0)).within(Talk.in("d" + (depth - 1), Within.THEN)))
                .toArray(DialogNode[]::new);
        assertThat(found(nodes)).containsExactly("ERROR too-deep /nodes/{d8}");
    }

    @Test
    @DisplayName("300 problems are all listed, and from the 301st on one line says that there are more")
    void boundedList() {
        final DialogNode[] many = IntStream.range(0, 300).mapToObj(number -> Talk.unknown("n" + number))
                .toArray(DialogNode[]::new);
        assertThat(found(many)).hasSize(300).doesNotContain("INFO more-problems ");
        final DialogNode[] more = IntStream.range(0, 302).mapToObj(number -> Talk.unknown("n" + number))
                .toArray(DialogNode[]::new);
        final List<Problem> problems = of(more);
        assertThat(problems).hasSize(301);
        only("INFO more-problems ",
                "This dialog has more than 300 problems; only the first ones are listed. Solve some of them "
                        + "to see the rest.",
                "Dieser Dialog hat mehr als 300 Probleme; nur die ersten stehen in der Liste. Löse einige, "
                        + "um den Rest zu sehen.",
                "この会話には300件を超える問題があり、最初の分だけを表示しています。いくつか解決すると残りが表示されます。",
                problems.subList(300, 301));
    }

    @Test
    @DisplayName("nobody misses a text where the project has no module for texts")
    void withoutTexts() {
        assertThat(found(Talk.line("hello"), Talk.choice("ask", Talk.answer("a")))).isEmpty();
    }

    @Test
    @DisplayName("a text of 20 letters fits where 20 are allowed, and each longer language is told")
    void textLengths() {
        final Map<String, Map<String, String>> texts = new HashMap<>();
        texts.put("n.gate.x.w0", Map.of("en", "x".repeat(20)));
        final DialogDocument dialog = Talk.dialog(Talk.gate("gate", 1, true));
        assertThat(check(dialog, TalkServices.playing().with(texts))).isEmpty();
        texts.put("n.gate.x.w0", Map.of("en", "x".repeat(21), "de", "x".repeat(22), "ja", "x"));
        assertThat(check(dialog, TalkServices.playing().with(texts))).extracting(Problem::message).containsExactly(
                "The text in de has 22 characters, and only 20 fit here. Shorten it.",
                "The text in en has 21 characters, and only 20 fit here. Shorten it.");
    }

    @Test
    @DisplayName("what lies in a node nobody can read is not told to have lost its place")
    void nodesInsideWhatNobodyCanRead() {
        assertThat(found(Talk.unknown("dream"), Talk.line("inside").within(Talk.in("dream", "a")),
                Talk.line("deeper").within(Talk.in("inside", "b"))))
                .containsExactly("WARNING node-unreadable /nodes/{dream}", "WARNING no-place /nodes/{deeper}");
        assertThat(found(Talk.gone("gone"), Talk.line("inside").within(Talk.in("gone", "w0"))))
                .containsExactly("WARNING module-off /nodes/{gone}");
    }

    @Test
    @DisplayName("a circle that asks the player, calls a scene or ends in something unknown is no problem")
    void harmlessCircles() {
        for (final DialogNode asks : List.of(Talk.choice("ask", Talk.answer("a")), Talk.call("ask"),
                Talk.gate("ask", 2, false))) {
            assertThat(found(Talk.line("a"), asks, Talk.jump("back", "a"))).isEmpty();
        }
        assertThat(found(Talk.line("a"), Talk.unknown("ask"), Talk.jump("back", "a")))
                .containsExactly("WARNING node-unreadable /nodes/{ask}");
        assertThat(found(Talk.when("if", Talk.is(0)), Talk.changes("set", Talk.set(0, false))
                .within(Talk.in("if", "then")), Talk.jump("back", "if").within(Talk.in("if", "then")))).isEmpty();
    }
}
