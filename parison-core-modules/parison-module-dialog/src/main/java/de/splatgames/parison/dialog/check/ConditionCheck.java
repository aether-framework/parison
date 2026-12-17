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

import de.splatgames.parison.dialog.api.Outcome;
import de.splatgames.parison.dialog.document.NodeBody;
import de.splatgames.parison.dialog.play.Outline;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionIssue;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Checks what a conversation asks and changes in the world: terms no module answers, values that do not fit, and
 * changes nobody can read.
 *
 * <p>A flag or a variable that was deleted is told here, because references to them name no list of what there is, so
 * Parison itself finds only the world that is gone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionCheck {

    /**
     * How long the reason of the world may be to fit into a message.
     */
    private static final int MAX_REASON = 200;

    /**
     * The world of the project.
     */
    @NotNull
    private final World world;

    /**
     * Gets the problems.
     */
    @NotNull
    private final Findings findings;

    /**
     * Creates the check.
     *
     * @param world    the world of the project
     * @param findings gets the problems
     */
    ConditionCheck(@NotNull final World world, @NotNull final Findings findings) {
        this.world = world;
        this.findings = findings;
    }

    /**
     * Checks every node that has a place.
     *
     * @param outline the nodes
     */
    void check(@NotNull final Outline outline) {
        for (final Outline.Node node : outline.order()) {
            switch (node.node().body()) {
                case NodeBody.IfBlock(var when) -> this.check(node.id(), List.of(when), List.of());
                case NodeBody.Asked(var choice) -> this.check(node.id(), choice.answers().stream().map(Answer::when)
                        .toList(), choice.answers().stream().flatMap(answer -> answer.effects().stream()).toList());
                case NodeBody.Changes(var effects) -> this.check(node.id(), List.of(), effects);
                case NodeBody.Added ignored -> node.meaning().ifPresent(meaning -> this.check(node.id(),
                        meaning.outcomes().stream().map(Outcome::when).toList(),
                        Stream.concat(meaning.changes().stream().flatMap(List::stream),
                                meaning.outcomes().stream().flatMap(outcome -> outcome.changes().stream())).toList()));
                default -> {
                    // Neither asks nor changes anything, or its module checks it.
                }
            }
        }
    }

    /**
     * Checks one node.
     *
     * @param node       the id of the node
     * @param conditions its conditions
     * @param effects    its changes
     */
    private void check(@NotNull final String node, @NotNull final List<Condition> conditions,
                       @NotNull final List<Effect> effects) {
        final EnumSet<Gone> gone = EnumSet.noneOf(Gone.class);
        this.conditions(node, conditions, gone);
        this.changes(node, effects, gone);
        gone.forEach(what -> this.findings.error(what.code, node, what.words()));
    }

    /**
     * Checks the conditions of a node.
     *
     * @param node       the id of the node
     * @param conditions its conditions
     * @param gone       gets what they ask for although it was deleted
     */
    private void conditions(@NotNull final String node, @NotNull final List<Condition> conditions,
                            @NotNull final Set<Gone> gone) {
        final Deque<Condition> open = new ArrayDeque<>(conditions);
        final Set<String> told = new HashSet<>();
        while (!open.isEmpty()) {
            switch (open.pop()) {
                case Condition.All(var parts) -> parts.reversed().forEach(open::push);
                case Condition.Any(var parts) -> parts.reversed().forEach(open::push);
                case Condition.Not(var part) -> open.push(part);
                case final Condition.Term term -> {
                    final String module = term.term().substring(0, term.term().indexOf('/'));
                    if (!this.world.terms().containsKey(term.term())) {
                        if (told.add(module)) {
                            this.off(node, module);
                        }
                    } else {
                        final Optional<Gone> missing = this.gone(term);
                        missing.ifPresent(gone::add);
                        if (missing.isEmpty()) {
                            this.world.check(term).stream().map(ConditionIssue::message).filter(told::add)
                                    .forEach(reason -> this.fault(node, reason));
                        }
                    }
                }
            }
        }
    }

    /**
     * Returns what a term asks for although it was deleted.
     *
     * @param term the term
     * @return what is gone, or empty if it is there or the term names nothing
     */
    @NotNull
    private Optional<Gone> gone(@NotNull final Condition.Term term) {
        return switch (term.term()) {
            case Terms.FLAG -> named(term, Terms.FLAG_PARAM).flatMap(this::goneFlag);
            case Terms.VARIABLE -> named(term, Terms.VARIABLE_PARAM).flatMap(this::goneVariable);
            default -> Optional.empty();
        };
    }

    /**
     * Returns the id of what a term names.
     *
     * @param term  the term
     * @param param the parameter with the reference, which holds the id under its own name
     * @return the id, or empty if there is none
     */
    @NotNull
    private static Optional<String> named(@NotNull final Condition.Term term, @NotNull final String param) {
        final JsonNode reference = term.params().get(param);
        return Optional.ofNullable(reference).map(value -> value.path(param).stringValue(""))
                .filter(id -> !id.isEmpty());
    }

    /**
     * Looks for a flag.
     *
     * @param id the id of the flag
     * @return that a flag is gone, or empty if it is there
     */
    @NotNull
    private Optional<Gone> goneFlag(@NotNull final String id) {
        return this.world.settings().flag(id).isPresent() ? Optional.empty() : Optional.of(Gone.FLAG);
    }

    /**
     * Looks for a variable.
     *
     * @param id the id of the variable
     * @return that a variable is gone, or empty if it is there
     */
    @NotNull
    private Optional<Gone> goneVariable(@NotNull final String id) {
        return this.world.settings().variable(id).isPresent() ? Optional.empty() : Optional.of(Gone.VARIABLE);
    }

    /**
     * Reports a condition no module of the project knows.
     *
     * @param node   the id of the node
     * @param module the id of the module the condition names
     */
    private void off(@NotNull final String node, @NotNull final String module) {
        this.findings.warning("condition-module-off", node, new Words(
                "A condition here comes from the module " + module + ", which does not offer it in this project, so "
                        + "nobody knows its answer. Switch the module on or update it, or set another condition.",
                "Eine Bedingung hier stammt vom Modul " + module + ", das sie in diesem Projekt nicht anbietet, deshalb"
                        + " kennt niemand ihre Antwort. Schalte das Modul ein, aktualisiere es oder stelle eine andere "
                        + "Bedingung ein.",
                "ここにはモジュール " + module + " の条件がありますが、このプロジェクトでは提供されていないため、答えが分かりません。"
                        + "モジュールを有効にするか更新するか、別の条件を設定してください。"));
    }

    /**
     * Reports a fault of a condition.
     *
     * @param node   the id of the node
     * @param reason what is wrong, in the words of the world
     */
    private void fault(@NotNull final String node, @NotNull final String reason) {
        final String plain = reason.strip().replaceAll("\\p{Cntrl}+", " ");
        final String told = plain.length() > MAX_REASON ? plain.substring(0, MAX_REASON) + "…" : plain;
        this.findings.error("condition-fault", node, new Words(
                "A condition here can never be answered (" + told + "). Open the condition and set it again.",
                "Eine Bedingung hier lässt sich nie beantworten (" + told + "). Öffne die Bedingung und stelle sie neu "
                        + "ein.",
                "ここには答えの出ない条件があります（" + told + "）。条件を開いて設定し直してください。"));
    }

    /**
     * Finds changes that cannot be read, and changes of something that was deleted.
     *
     * @param node    the id of the node
     * @param effects its changes
     * @param gone    gets what they change although it was deleted
     */
    private void changes(@NotNull final String node, @NotNull final List<Effect> effects,
                         @NotNull final Set<Gone> gone) {
        for (final Effect effect : effects) {
            effect.as(Effect.FLAG).flatMap(change -> this.goneFlag(change.flag().flag())).ifPresent(gone::add);
            effect.as(Effect.VARIABLE).flatMap(change -> this.goneVariable(change.variable().variable()))
                    .ifPresent(gone::add);
        }
        if (effects.stream().anyMatch(effect -> !effect.isKnown())) {
            this.findings.warning("change-unreadable", node, new Words(
                    "Something that changes here cannot be read, perhaps because a newer Parison wrote it. It is kept; "
                            + "update Parison, or set the change again.",
                    "Etwas, das sich hier ändert, lässt sich nicht lesen, vielleicht weil ein neueres Parison es "
                            + "geschrieben hat. Es bleibt; aktualisiere Parison oder stelle die Änderung neu ein.",
                    "ここでの変更の一部が読み取れません。新しい Parison で書かれた可能性があります。内容は残ります。"
                            + "Parison を更新するか、変更を設定し直してください。"));
        }
    }

    /**
     * Names the check.
     *
     * @return {@code ConditionCheck}
     */
    @NotNull
    @Override
    public String toString() {
        return "ConditionCheck";
    }

    /**
     * Something a world declares and a conversation can go on naming after it was deleted there.
     */
    private enum Gone {

        /**
         * A flag.
         */
        FLAG("flag-gone",
                "A condition or a change here uses a flag that was deleted. Choose another flag.",
                "Eine Bedingung oder Änderung hier nutzt einen Schalter, den es nicht mehr gibt. Wähle einen anderen "
                        + "Schalter.",
                "ここの条件または変更は、削除されたフラグを使っています。別のフラグを選んでください。"),

        /**
         * A variable.
         */
        VARIABLE("variable-gone",
                "A condition or a change here uses a variable that was deleted. Choose another variable.",
                "Eine Bedingung oder Änderung hier nutzt eine Variable, die es nicht mehr gibt. Wähle eine andere "
                        + "Variable.",
                "ここの条件または変更は、削除された変数を使っています。別の変数を選んでください。");

        /**
         * The code of the problem.
         */
        @NotNull
        private final String code;

        /**
         * What a person is told in English.
         */
        @NotNull
        private final String en;

        /**
         * What a person is told in German.
         */
        @NotNull
        private final String de;

        /**
         * What a person is told in Japanese.
         */
        @NotNull
        private final String ja;

        /**
         * Describes something that can be gone.
         *
         * @param code the code of the problem
         * @param en   what a person is told in English
         * @param de   what a person is told in German
         * @param ja   what a person is told in Japanese
         */
        Gone(@NotNull final String code, @NotNull final String en, @NotNull final String de,
             @NotNull final String ja) {
            this.code = code;
            this.en = en;
            this.de = de;
            this.ja = ja;
        }

        /**
         * Returns what a person is told.
         *
         * @return the words in every language
         */
        @NotNull
        private Words words() {
            return new Words(this.en, this.de, this.ja);
        }
    }
}
