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

package de.splatgames.parison.world.condition;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.FieldViolation;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionIssue;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import de.splatgames.parison.world.term.Texts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Evaluates conditions by three-valued logic and finds their faults.
 *
 * <p>Unknown is never turned into false: a term no active module provides, a parameter its schema or its term
 * refuses, a term that throws or answers {@code null}, and a condition nested deeper than {@value #MAX_DEPTH} levels
 * are unknown, and unknown combines by Kleene's rules: all of true and unknown is unknown, any of false and unknown is
 * unknown, not unknown is unknown. Every part is evaluated, so the explanation tells about each.
 *
 * <p>Instances are immutable and thread-safe if the terms are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConditionEvaluator {

    /**
     * The deepest nesting evaluated; deeper parts are unknown.
     */
    public static final int MAX_DEPTH = 64;

    /**
     * The terms by id.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, ConditionTerm> terms;

    /**
     * The world settings.
     */
    @NotNull
    private final WorldSettings settings;

    /**
     * The services every term's context answers with.
     */
    @NotNull
    private final Services services;

    /**
     * Creates an evaluator whose terms read no services.
     *
     * @param terms    the terms by id, {@code <module id>/<name>}
     * @param settings the world settings
     * @throws NullPointerException if an argument is {@code null}
     */
    public ConditionEvaluator(@NotNull final Map<String, ConditionTerm> terms, @NotNull final WorldSettings settings) {
        this(terms, settings, Services.none());
    }

    /**
     * Creates an evaluator whose terms read project data through services.
     *
     * @param terms    the terms by id, {@code <module id>/<name>}
     * @param settings the world settings
     * @param services the services every term's context answers with
     * @throws NullPointerException if an argument is {@code null}
     */
    public ConditionEvaluator(@NotNull final Map<String, ConditionTerm> terms, @NotNull final WorldSettings settings,
                              @NotNull final Services services) {
        this.terms = Map.copyOf(terms);
        this.settings = Objects.requireNonNull(settings, "settings");
        this.services = Objects.requireNonNull(services, "services");
    }

    /**
     * Evaluates a condition and explains the outcome.
     *
     * @param condition the condition
     * @param situation the situation
     * @param scope     who and where
     * @return the explanation in the shape of the condition
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Explanation evaluate(@NotNull final Condition condition, @NotNull final Situation situation,
                                @NotNull final ConditionScope scope) {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(situation, "situation");
        Objects.requireNonNull(scope, "scope");
        return this.evaluate(condition, term -> TermContext.of(situation, this.settings, term.subject(), term.params(),
                scope, this.services), 0);
    }

    /**
     * Evaluates a condition at a moment, whose facts the terms can ask for, and explains the outcome.
     *
     * @param condition the condition
     * @param moment    the moment
     * @param scope     who and where
     * @return the explanation in the shape of the condition
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Explanation evaluate(@NotNull final Condition condition, @NotNull final WorldMoment moment,
                                @NotNull final ConditionScope scope) {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(moment, "moment");
        Objects.requireNonNull(scope, "scope");
        return this.evaluate(condition, term -> TermContext.of(moment, this.settings, term.subject(), term.params(),
                scope, this.services), 0);
    }

    /**
     * Finds the faults of a condition that need no situation.
     *
     * @param condition the condition
     * @return the faults in the order of the condition
     * @throws NullPointerException if {@code condition} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ConditionIssue> check(@NotNull final Condition condition) {
        final List<ConditionIssue> issues = new ArrayList<>();
        this.check(Objects.requireNonNull(condition, "condition"), "", 0, issues);
        return List.copyOf(issues);
    }

    /**
     * Evaluates one level.
     *
     * @param condition the condition
     * @param contexts  makes what a term decides on
     * @param depth     the nesting so far
     * @return the explanation
     */
    @NotNull
    private Explanation evaluate(@NotNull final Condition condition,
                                 @NotNull final Function<Condition.Term, TermContext> contexts, final int depth) {
        if (depth >= MAX_DEPTH) {
            return new Explanation(Truth.UNKNOWN, Texts.of("The condition is nested too deeply to decide",
                    "Die Bedingung ist zu tief verschachtelt", "条件の入れ子が深すぎて判定できません"),
                    Optional.empty(), List.of());
        }
        return switch (condition) {
            case Condition.All all -> {
                final List<Explanation> parts = this.parts(all.conditions(), contexts, depth);
                final Truth truth = Truth.all(truths(parts));
                yield new Explanation(truth, allReason(truth, parts), Optional.empty(), parts);
            }
            case Condition.Any any -> {
                final List<Explanation> parts = this.parts(any.conditions(), contexts, depth);
                final Truth truth = Truth.any(truths(parts));
                yield new Explanation(truth, anyReason(truth, parts), Optional.empty(), parts);
            }
            case Condition.Not not -> {
                final Explanation part = this.evaluate(not.condition(), contexts, depth + 1);
                final LocalizedText inner = part.reason();
                yield new Explanation(part.truth().not(), Texts.of("Negated: " + inner.text(),
                        "Verneint: " + inner.in("de"), "否定: " + inner.in("ja")), Optional.empty(), List.of(part));
            }
            case Condition.Term term -> {
                final Verdict verdict = this.decide(term, contexts);
                yield new Explanation(verdict.truth(), verdict.reason(), Optional.of(term.term()), List.of());
            }
        };
    }

    /**
     * Evaluates the parts of all or any, every one of them.
     *
     * @param conditions the parts
     * @param contexts   makes what a term decides on
     * @param depth      the nesting of the combination
     * @return the explanations in order
     */
    @NotNull
    private List<Explanation> parts(@NotNull final List<Condition> conditions,
                                    @NotNull final Function<Condition.Term, TermContext> contexts,
                                    final int depth) {
        final List<Explanation> parts = new ArrayList<>(conditions.size());
        for (final Condition part : conditions) {
            parts.add(this.evaluate(part, contexts, depth + 1));
        }
        return parts;
    }

    /**
     * Decides a term, containing every failure as unknown.
     *
     * @param term      the term
     * @param contexts  makes what a term decides on
     * @return the verdict
     */
    @NotNull
    private Verdict decide(@NotNull final Condition.Term term,
                           @NotNull final Function<Condition.Term, TermContext> contexts) {
        final ConditionTerm known = this.terms.get(term.term());
        final String id = term.term();
        if (known == null) {
            return Verdict.unknown(Texts.of("No active module provides the term " + id,
                    "Kein aktives Modul stellt die Bedingung " + id + " bereit",
                    "条件 " + id + " を提供する有効なモジュールがありません"));
        }
        try {
            final List<FieldViolation> violations = known.parameters().check(object(term.params()));
            if (!violations.isEmpty()) {
                final String message = violations.getFirst().message();
                return Verdict.unknown(Texts.of("Cannot be decided: " + message, "Nicht entscheidbar: " + message,
                        "判定できません: " + message));
            }
            final Verdict verdict = known.evaluate(contexts.apply(term));
            if (verdict != null) {
                return verdict;
            }
        } catch (final RuntimeException | LinkageError | StackOverflowError failure) {
            // A broken term must not decide the outcome; it is unknown, like a missing one.
        }
        return Verdict.unknown(Texts.of("The term " + id + " failed", "Die Bedingung " + id + " ist fehlgeschlagen",
                "条件 " + id + " が失敗しました"));
    }

    /**
     * Finds the faults of one level.
     *
     * @param condition the condition
     * @param path      where it lies, empty at the top
     * @param depth     the nesting so far
     * @param issues    receives the faults
     */
    private void check(@NotNull final Condition condition, @NotNull final String path, final int depth,
                       @NotNull final List<ConditionIssue> issues) {
        if (depth >= MAX_DEPTH) {
            issues.add(new ConditionIssue(path, "The condition is nested deeper than " + MAX_DEPTH + " levels"));
            return;
        }
        switch (condition) {
            case Condition.All all -> this.checkParts(all.conditions(), path, "all", depth, issues);
            case Condition.Any any -> this.checkParts(any.conditions(), path, "any", depth, issues);
            case Condition.Not not -> this.check(not.condition(), join(path, "not"), depth + 1, issues);
            case Condition.Term term -> this.checkTerm(term, path, issues);
        }
    }

    /**
     * Finds the faults of the parts of all or any.
     *
     * @param conditions the parts
     * @param path       where the combination lies
     * @param name       {@code all} or {@code any}
     * @param depth      the nesting of the combination
     * @param issues     receives the faults
     */
    private void checkParts(@NotNull final List<Condition> conditions, @NotNull final String path,
                            @NotNull final String name, final int depth, @NotNull final List<ConditionIssue> issues) {
        for (int index = 0; index < conditions.size(); index++) {
            this.check(conditions.get(index), join(path, name + "[" + index + "]"), depth + 1, issues);
        }
    }

    /**
     * Finds the faults of a term: an unknown term, parameters its schema or its term refuses.
     *
     * @param term   the term
     * @param path   where it lies
     * @param issues receives the faults
     */
    private void checkTerm(@NotNull final Condition.Term term, @NotNull final String path,
                           @NotNull final List<ConditionIssue> issues) {
        final ConditionTerm known = this.terms.get(term.term());
        if (known == null) {
            issues.add(new ConditionIssue(path, "No active module provides the term " + term.term()));
            return;
        }
        try {
            final List<FieldViolation> violations = known.parameters().check(object(term.params()));
            if (!violations.isEmpty()) {
                for (final FieldViolation violation : violations) {
                    issues.add(new ConditionIssue(path, violation.path().isEmpty() ? violation.message()
                            : "The value " + violation.path() + " of " + term.term() + ": " + violation.message()));
                }
                return;
            }
            final List<String> problems = known.problems(term.params(), this.settings);
            for (final String problem : problems) {
                if (problem != null && !problem.isBlank()) {
                    issues.add(new ConditionIssue(path, problem));
                }
            }
        } catch (final RuntimeException | LinkageError | StackOverflowError failure) {
            issues.add(new ConditionIssue(path, "The term " + term.term() + " failed to check its parameters"));
        }
    }

    /**
     * Returns the truths of explanations.
     *
     * @param parts the explanations
     * @return their truths in order
     */
    @NotNull
    private static List<Truth> truths(@NotNull final List<Explanation> parts) {
        return parts.stream().map(Explanation::truth).toList();
    }

    /**
     * Counts the parts of a truth.
     *
     * @param parts the explanations
     * @param truth the truth
     * @return how many have it
     */
    private static long count(@NotNull final List<Explanation> parts, @NotNull final Truth truth) {
        return parts.stream().filter(part -> part.truth() == truth).count();
    }

    /**
     * Explains the outcome of all.
     *
     * @param truth the outcome
     * @param parts the parts
     * @return the sentence
     */
    @NotNull
    private static LocalizedText allReason(@NotNull final Truth truth, @NotNull final List<Explanation> parts) {
        final int size = parts.size();
        if (size == 0) {
            return Texts.of("Always", "Immer", "常に");
        }
        return switch (truth) {
            case TRUE -> Texts.of("All " + size + " hold", "Alle " + size + " treffen zu", size + " 件すべて成立");
            case FALSE -> {
                final long failed = count(parts, Truth.FALSE);
                yield Texts.of(failed + " of " + size + " do not hold", failed + " von " + size + " treffen nicht zu",
                        size + " 件中 " + failed + " 件が不成立");
            }
            case UNKNOWN -> {
                final long open = count(parts, Truth.UNKNOWN);
                yield Texts.of(open + " of " + size + " are unknown", open + " von " + size + " sind unbekannt",
                        size + " 件中 " + open + " 件が不明");
            }
        };
    }

    /**
     * Explains the outcome of any.
     *
     * @param truth the outcome
     * @param parts the parts
     * @return the sentence
     */
    @NotNull
    private static LocalizedText anyReason(@NotNull final Truth truth, @NotNull final List<Explanation> parts) {
        final int size = parts.size();
        if (size == 0) {
            return Texts.of("Never", "Nie", "常に不成立");
        }
        return switch (truth) {
            case TRUE -> {
                final long held = count(parts, Truth.TRUE);
                yield Texts.of(held + " of " + size + " hold", held + " von " + size + " treffen zu",
                        size + " 件中 " + held + " 件が成立");
            }
            case FALSE -> Texts.of("None of " + size + " holds", "Keine von " + size + " trifft zu",
                    size + " 件すべて不成立");
            case UNKNOWN -> {
                final long open = count(parts, Truth.UNKNOWN);
                yield Texts.of("None holds, " + open + " of " + size + " are unknown",
                        "Keine trifft zu, " + open + " von " + size + " sind unbekannt",
                        "成立なし、" + size + " 件中 " + open + " 件が不明");
            }
        };
    }

    /**
     * Joins a path and a step.
     *
     * @param path the path, empty at the top
     * @param step the step
     * @return the joined path
     */
    @NotNull
    private static String join(@NotNull final String path, @NotNull final String step) {
        return path.isEmpty() ? step : path + "." + step;
    }

    /**
     * Turns parameters into the JSON object a schema checks.
     *
     * @param params the parameters
     * @return the object
     */
    @NotNull
    private static ObjectNode object(@NotNull final Map<String, JsonNode> params) {
        final ObjectNode object = JsonNodeFactory.instance.objectNode();
        params.forEach(object::set);
        return object;
    }
}
