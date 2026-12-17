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

import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.Within;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Truth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Checks where a conversation goes: jumps to nowhere, nodes nobody can reach, choices without an answer and circles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlowCheck {

    /**
     * Not instantiable.
     */
    private FlowCheck() {
    }

    /**
     * Checks a conversation.
     *
     * @param dialog   the conversation
     * @param outline  its nodes with their places
     * @param findings gets the problems
     */
    static void check(@NotNull final DialogDocument dialog, @NotNull final Outline outline,
                      @NotNull final Findings findings) {
        final Set<String> ids = new HashSet<>(dialog.nodes().stream().map(DialogNode::id).toList());
        final Flow flow = new Flow(outline);
        final Map<Optional<Within>, DialogNode> last = new HashMap<>();
        for (final Outline.Node node : outline.order()) {
            if (node.node().body() instanceof NodeBody.Jump(var target) && outline.find(target).isEmpty()) {
                jump(node.id(), ids.contains(target), findings);
            }
            final Optional<Within> way = node.node().in().map(in -> Within.of(in.node(), in.outcome()));
            final DialogNode before = last.put(way, node.node());
            if (flow.isReached(node.id())) {
                if (node.node().body() instanceof NodeBody.Asked(var choice)) {
                    silent(node.id(), choice, findings);
                }
            } else if (flow.isReached(before != null ? before.id()
                    : way.map(Within::node).orElse(node.id()))) {
                // Only the first of a row is told: with it, the others are reached too.
                unreached(node.id(), before, findings);
            }
        }
        for (final Flow.Circle circle : flow.circles()) {
            circle(circle, findings);
        }
    }

    /**
     * Reports a jump to nowhere.
     *
     * @param id       the id of the jump
     * @param isThere  whether the node it leads to still exists
     * @param findings gets the problem
     */
    private static void jump(@NotNull final String id, final boolean isThere, @NotNull final Findings findings) {
        findings.error("jump-nowhere", id, isThere ? new Words(
                "This jump leads to a node that is not played, because it has no place or lies in something that "
                        + "cannot be read. Move that node, or choose another one.",
                "Dieser Sprung führt zu einem Knoten, der nicht abgespielt wird, weil er keinen Platz hat oder in "
                        + "etwas liegt, das sich nicht lesen lässt. Verschiebe jenen Knoten oder wähle einen anderen.",
                "このジャンプの先は再生されないノードです。場所がないか、読み取れないものの中にあります。"
                        + "そのノードを移すか、別のノードを選んでください。") : new Words(
                "This jump leads to a node that is gone. Choose where the dialog goes on, or delete the jump.",
                "Dieser Sprung führt zu einem Knoten, den es nicht mehr gibt. Wähle, wo der Dialog weitergeht, oder "
                        + "lösche den Sprung.",
                "このジャンプの先のノードはもうありません。会話の続く先を選ぶか、ジャンプを削除してください。"));
    }

    /**
     * Reports a node nobody can reach.
     *
     * @param id       the id of the node
     * @param before   the neighbor before it, or {@code null} if it is the first one on its way
     * @param findings gets the problem
     */
    private static void unreached(@NotNull final String id, @Nullable final DialogNode before,
                                  @NotNull final Findings findings) {
        if (before != null && before.body() instanceof NodeBody.End) {
            findings.warning("after-end", id, new Words(
                    "This node stands behind an end and is never reached. Move it before the end, lead to it with a "
                            + "jump, or delete it.",
                    "Dieser Knoten steht hinter einem Ende und wird nie erreicht. Verschiebe ihn vor das Ende, führe "
                            + "mit einem Sprung zu ihm oder lösche ihn.",
                    "このノードは終了の後ろにあり、到達することがありません。終了の前に移すか、ジャンプでつなぐか、削除してください。"));
        } else if (before != null && before.body() instanceof NodeBody.Jump) {
            findings.warning("unreachable", id, new Words(
                    "This node stands behind a jump and is never reached. Move it before the jump, lead to it with "
                            + "another jump, or delete it.",
                    "Dieser Knoten steht hinter einem Sprung und wird nie erreicht. Verschiebe ihn vor den Sprung, "
                            + "führe mit einem anderen Sprung zu ihm oder lösche ihn.",
                    "このノードはジャンプの後ろにあり、到達することがありません。ジャンプの前に移すか、別のジャンプでつなぐか、削除してください。"));
        } else {
            findings.warning("unreachable", id, new Words(
                    "No way leads to this node: every way before it ends, jumps elsewhere or can never be taken. Lead "
                            + "to it with a jump, or delete it.",
                    "Zu diesem Knoten führt kein Weg: Jeder Weg davor endet, springt woandershin oder kann nie "
                            + "genommen werden. Führe mit einem Sprung zu ihm oder lösche ihn.",
                    "このノードに至る道がありません。手前の道はすべて終わるか、別の場所へ移るか、選ばれることがありません。"
                            + "ジャンプでつなぐか、削除してください。"));
        }
    }

    /**
     * Finds a choice the player may have no answer to.
     *
     * @param id       the id of the choice
     * @param choice   the choice
     * @param findings gets the problem
     */
    private static void silent(@NotNull final String id, @NotNull final Choice choice,
                               @NotNull final Findings findings) {
        if (choice.answers().stream().allMatch(answer -> Settled.truth(answer.when()) == Truth.FALSE)) {
            findings.warning("no-answer", id, new Words(
                    "This choice offers no answer, so the dialog passes over it. Add an answer, or delete the choice.",
                    "Diese Auswahl bietet keine Antwort an, deshalb geht der Dialog über sie hinweg. Füge eine Antwort "
                            + "hinzu oder lösche die Auswahl.",
                    "この選択肢には選べる答えがないため、会話はそのまま先へ進みます。答えを追加するか、選択肢を削除してください。"));
            return;
        }
        final List<Condition> lasting = choice.answers().stream().filter(answer -> !answer.once()).map(Answer::when)
                .toList();
        if (Settled.isAnyAlways(lasting).filter(always -> always).isEmpty()) {
            findings.info("maybe-no-answer", id, new Words(
                    "It can happen that this choice offers no answer, and the dialog then passes over it. Add an "
                            + "answer without a condition that can be given again, unless one of the conditions is "
                            + "always true.",
                    "Es kann vorkommen, dass diese Auswahl keine Antwort anbietet; der Dialog geht dann über sie "
                            + "hinweg. Füge eine Antwort ohne Bedingung hinzu, die sich wiederholen lässt, außer eine "
                            + "der Bedingungen stimmt immer.",
                    "この選択肢では答えが1つも出ない場合があり、そのとき会話はそのまま先へ進みます。"
                            + "いずれかの条件が必ず成り立つのでなければ、条件がなく何度でも選べる答えを追加してください。"));
        }
    }

    /**
     * Reports a circle at the jump that closes it.
     *
     * @param circle   the circle
     * @param findings gets the problem
     */
    private static void circle(@NotNull final Flow.Circle circle, @NotNull final Findings findings) {
        // The order ends with the node that leads back, since nothing but a jump goes up.
        final String closing = circle.nodes().getLast();
        if (circle.leavable()) {
            findings.warning("circle", closing, new Words(
                    "The dialog can go round here forever: nothing in the circle changes, so its condition never gets "
                            + "another answer. Change something in it, or ask the player.",
                    "Der Dialog kann hier ewig im Kreis gehen: Nichts im Kreis ändert sich, also fällt seine Bedingung "
                            + "nie anders aus. Ändere darin etwas oder frage den Spieler.",
                    "会話がここで永遠に回り続ける可能性があります。この輪の中では何も変わらないため、条件の答えも変わりません。"
                            + "中で何かを変えるか、プレイヤーに尋ねてください。"));
        } else {
            findings.error("circle", closing, new Words(
                    "The dialog goes round here forever, because no way leads out and the player is never asked. Lead "
                            + "out of the circle, or ask the player.",
                    "Der Dialog geht hier ewig im Kreis, weil kein Weg hinausführt und der Spieler nie gefragt wird. "
                            + "Führe aus dem Kreis hinaus oder frage den Spieler.",
                    "会話がここで永遠に回り続けます。抜け出す道がなく、プレイヤーに尋ねることもないためです。"
                            + "輪の外へ出る道を作るか、プレイヤーに尋ねてください。"));
        }
    }
}
