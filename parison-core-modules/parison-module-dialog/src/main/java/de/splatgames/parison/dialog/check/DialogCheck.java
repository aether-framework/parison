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

import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.document.UnreadParticipant;
import de.splatgames.parison.dialog.play.DialogLimits;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.WorldApi;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Checks a conversation: its size, the places of its nodes, who speaks, what can be reached, its conditions and its
 * texts.
 *
 * <p>Nothing here keeps a conversation from being saved. A node that another module added and that cannot be read here
 * is reported and otherwise left out, because nobody knows what it does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogCheck implements DocumentCheck<Dialog> {

    /**
     * From how many answers on a choice is hard to take in.
     */
    static final int MANY_ANSWERS = 4;

    /**
     * Creates the check.
     */
    public DialogCheck() {
        // Stateless.
    }

    /**
     * Checks one conversation.
     *
     * @param document the conversation
     * @param context  gets the problems
     */
    @Override
    public void check(@NotNull final ProjectDocument<Dialog> document, @NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final DialogDocument dialog = DialogDocuments.of(document.content());
        final Findings findings = new Findings(document, context);
        if (dialog.nodes().size() > DialogLimits.MAX_NODES) {
            findings.add(Findings.Kind.ERROR, "too-many-nodes", DocumentPath.ROOT.property("nodes"), new Words(
                    "This dialog has more than " + DialogLimits.MAX_NODES + " nodes, so it cannot be played or checked."
                            + " Move a part of it into a second dialog.",
                    "Dieser Dialog hat mehr als " + DialogLimits.MAX_NODES + " Knoten und lässt sich deshalb weder "
                            + "abspielen noch prüfen. Verschiebe einen Teil in einen zweiten Dialog.",
                    "この会話には" + DialogLimits.MAX_NODES + "個を超えるノードがあるため、再生も検査もできません。"
                            + "一部を別の会話に移してください。"));
            return;
        }
        final KnownNodes kinds = KnownNodes.of(context.extensions());
        final Outline outline = Outline.of(dialog, kinds);
        cast(dialog, findings);
        for (final DialogNode node : dialog.nodes()) {
            readable(node, kinds, findings);
            size(node, findings);
        }
        places(outline, findings);
        FlowCheck.check(dialog, outline, findings);
        context.services().find(WorldApi.WORLD_SERVICE)
                .ifPresent(world -> new ConditionCheck(world, findings).check(outline));
        TextCheck.check(document, outline, context, findings);
    }

    /**
     * Finds participants that cannot be read, and lines of somebody who does not take part.
     *
     * @param dialog   the conversation
     * @param findings gets the problems
     */
    private static void cast(@NotNull final DialogDocument dialog, @NotNull final Findings findings) {
        final Set<String> cast = new HashSet<>(dialog.cast().stream().map(Participant::id).toList());
        for (final UnreadParticipant unread : dialog.unread()) {
            cast.add(unread.id());
            findings.add(Findings.Kind.WARNING, "participant-unreadable", DocumentPath.ROOT.property("cast"), new Words(
                    "A participant cannot be read here, perhaps because a newer Parison wrote it. It is kept as it is;"
                            + " update Parison, or add the participant again.",
                    "Ein Teilnehmer lässt sich hier nicht lesen, vielleicht weil ein neueres Parison ihn geschrieben "
                            + "hat. Er bleibt, wie er ist; aktualisiere Parison oder füge ihn neu hinzu.",
                    "読み取れない参加者がいます。新しい Parison で書かれた可能性があります。内容はそのまま残ります。Parison を更新するか、参加者を追加し直してください。"));
        }
        for (final DialogNode node : dialog.nodes()) {
            if (node.body() instanceof NodeBody.Said(var line)
                    && line.speaker().filter(speaker -> !cast.contains(speaker)).isPresent()) {
                findings.error("speaker-missing", node.id(), new Words(
                        "Whoever says this line does not take part in the dialog anymore. Choose who says it.",
                        "Wer diese Zeile sagt, nimmt nicht mehr am Dialog teil. Wähle, wer sie sagt.",
                        "このセリフの話し手は会話の参加者ではなくなっています。話し手を選んでください。"));
            }
        }
    }

    /**
     * Finds out whether a node can be understood.
     *
     * @param node     the node
     * @param kinds    the kinds of nodes other modules add
     * @param findings gets the problems
     */
    private static void readable(@NotNull final DialogNode node, @NotNull final KnownNodes kinds,
                                 @NotNull final Findings findings) {
        if (node.body() instanceof NodeBody.Unknown(var raw)) {
            if (hasAnswerTwice(raw)) {
                findings.error("answer-twice", node.id(), new Words(
                        "Two answers of this choice have the same id, so the choice cannot be played. Add one of them "
                                + "again and delete the old one.",
                        "Zwei Antworten dieser Auswahl haben dieselbe Kennung, deshalb lässt sie sich nicht abspielen. "
                                + "Füge eine davon neu hinzu und lösche die alte.",
                        "この選択肢には同じ ID の答えが2つあるため再生できません。片方を追加し直し、古い方を削除してください。"));
            } else {
                findings.warning("node-unreadable", node.id(), new Words(
                        "This node cannot be read here, perhaps because a newer Parison wrote it. It is kept and "
                                + "skipped in play; update Parison, or replace the node.",
                        "Dieser Knoten lässt sich hier nicht lesen, vielleicht weil ein neueres Parison ihn geschrieben"
                                + " hat. Er bleibt und wird beim Abspielen übergangen; aktualisiere Parison oder "
                                + "ersetze den Knoten.",
                        "このノードは読み取れません。新しい Parison で書かれた可能性があります。内容は残り、再生では飛ばされます。"
                                + "Parison を更新するか、ノードを置き換えてください。"));
            }
        } else if (node.body() instanceof NodeBody.Added(var payload) && kinds.read(payload).isEmpty()) {
            final String module = payload.type().module().value();
            if (kinds.isKnown(payload)) {
                findings.warning("module-cannot-read", node.id(), new Words(
                        "The module " + module + " cannot read this node of its own. It is kept and skipped in play; "
                                + "update the module, or replace the node.",
                        "Das Modul " + module + " kann diesen eigenen Knoten nicht lesen. Er bleibt und wird beim "
                                + "Abspielen übergangen; aktualisiere das Modul oder ersetze den Knoten.",
                        "モジュール " + module + " は自身のこのノードを読み取れません。内容は残り、再生では飛ばされます。"
                                + "モジュールを更新するか、ノードを置き換えてください。"));
            } else {
                findings.warning("module-off", node.id(), new Words(
                        "The module " + module + ", which added this node, is not switched on in this project. The "
                                + "node is kept and skipped in play; switch the module on, or delete the node.",
                        "Das Modul " + module + ", das diesen Knoten hinzugefügt hat, ist in diesem Projekt nicht "
                                + "eingeschaltet. Der Knoten bleibt und wird beim Abspielen übergangen; schalte das "
                                + "Modul ein oder lösche den Knoten.",
                        "このノードを追加したモジュール " + module + " はこのプロジェクトで有効になっていません。"
                                + "ノードは残り、再生では飛ばされます。モジュールを有効にするか、ノードを削除してください。"));
            }
        }
    }

    /**
     * Tells whether a choice cannot be read because two of its answers have one id.
     *
     * @param raw the node as it is stored
     * @return whether an id comes twice
     */
    private static boolean hasAnswerTwice(@NotNull final JsonNode raw) {
        if (!"choice".equals(raw.path("kind").stringValue(""))) {
            return false;
        }
        final Set<String> ids = new HashSet<>();
        for (final JsonNode answer : raw.path("choice").path("answers")) {
            final String id = answer.path("id").stringValue("");
            if (!id.isEmpty() && !ids.add(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds nodes that are larger than can be played or taken in.
     *
     * @param node     the node
     * @param findings gets the problems
     */
    private static void size(@NotNull final DialogNode node, @NotNull final Findings findings) {
        if (node.body() instanceof NodeBody.Asked(var choice)) {
            final int count = choice.answers().size();
            if (count > DialogLimits.MAX_ANSWERS) {
                findings.error("too-many-answers", node.id(), new Words(
                        "This choice has " + count + " answers, and a dialog with more than " + DialogLimits.MAX_ANSWERS
                                + " in one choice cannot be played. Move some into a second choice.",
                        "Diese Auswahl hat " + count + " Antworten; mit mehr als " + DialogLimits.MAX_ANSWERS
                                + " in einer Auswahl lässt sich ein Dialog nicht abspielen. Verschiebe einige in eine "
                                + "zweite Auswahl.",
                        "この選択肢には答えが" + count + "個あります。1つの選択肢に" + DialogLimits.MAX_ANSWERS
                                + "個を超える会話は再生できません。一部を別の選択肢に移してください。"));
            } else if (count > MANY_ANSWERS) {
                findings.info("many-answers", node.id(), new Words(
                        "This choice has " + count + " answers. More than " + MANY_ANSWERS + " are hard to take in; "
                                + "see whether it can be asked in two steps.",
                        "Diese Auswahl hat " + count + " Antworten. Mehr als " + MANY_ANSWERS + " sind schwer zu "
                                + "überblicken; schau, ob sich in zwei Schritten fragen lässt.",
                        "この選択肢には答えが" + count + "個あります。" + MANY_ANSWERS
                                + "個を超えると把握しにくくなります。2段階で尋ねられないか検討してください。"));
            }
            if (choice.answers().stream().anyMatch(answer -> answer.effects().size() > DialogLimits.MAX_CHANGES)) {
                changes(node, findings);
            }
        } else if (node.body() instanceof NodeBody.Changes(var effects)
                && effects.size() > DialogLimits.MAX_CHANGES) {
            changes(node, findings);
        }
    }

    /**
     * Reports a node that changes too much at once.
     *
     * @param node     the node
     * @param findings gets the problem
     */
    private static void changes(@NotNull final DialogNode node, @NotNull final Findings findings) {
        findings.error("too-many-changes", node.id(), new Words(
                "More than " + DialogLimits.MAX_CHANGES + " things change here at once, so the dialog cannot be played."
                        + " Spread them over several nodes.",
                "Hier ändern sich mehr als " + DialogLimits.MAX_CHANGES + " Dinge auf einmal, deshalb lässt sich der "
                        + "Dialog nicht abspielen. Verteile sie auf mehrere Knoten.",
                "ここでは一度に" + DialogLimits.MAX_CHANGES + "個を超える変更があるため、会話を再生できません。"
                        + "複数のノードに分けてください。"));
    }

    /**
     * Finds nodes that lie too deep, and nodes without a place.
     *
     * @param outline  the nodes with their places
     * @param findings gets the problems
     */
    private static void places(@NotNull final Outline outline, @NotNull final Findings findings) {
        for (final Outline.Node node : outline.order()) {
            // What lies inside it is too deep as well, and is fine again once this one is.
            if (node.depth() == DialogLimits.MAX_DEPTH + 1) {
                findings.error("too-deep", node.id(), new Words(
                        "This node lies more than " + DialogLimits.MAX_DEPTH + " levels deep, so the dialog cannot be "
                                + "played. Move it further out and lead there with a jump.",
                        "Dieser Knoten liegt mehr als " + DialogLimits.MAX_DEPTH + " Ebenen tief, deshalb lässt sich "
                                + "der Dialog nicht abspielen. Verschiebe ihn weiter nach außen und führe mit einem "
                                + "Sprung dorthin.",
                        "このノードは" + DialogLimits.MAX_DEPTH + "階層より深いため、会話を再生できません。"
                                + "外側に移し、ジャンプでつないでください。"));
            }
        }
        for (final DialogNode node : outline.astray()) {
            findings.warning("no-place", node.id(), new Words(
                    "The answer or branch this node lay in is gone, so it is never played. Move it to where it "
                            + "belongs, or delete it.",
                    "Die Antwort oder der Zweig, in dem dieser Knoten lag, ist weg, deshalb wird er nie abgespielt. "
                            + "Verschiebe ihn dorthin, wo er hingehört, oder lösche ihn.",
                    "このノードが入っていた答えや分岐がなくなったため、再生されることはありません。正しい場所に移すか、削除してください。"));
        }
    }

    /**
     * Names the check.
     *
     * @return {@code DialogCheck}
     */
    @NotNull
    @Override
    public String toString() {
        return "DialogCheck";
    }
}
