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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionIssue;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Evaluates random conditions against a reference model of Kleene's logic: whatever cannot be decided - a term no
 * module provides, a term that throws, answers nothing or gets parameters its schema refuses - stays unknown, and
 * negation never turns unknown into an answer.
 */
class ConditionUnknownTest {

    private static final Situation NOON = new Situation(720, "monday", Optional.empty(), 1, Map.of(), Map.of(),
            Map.of());

    /**
     * The leaves the generator draws from, each with the truth the model expects.
     */
    private enum Leaf {
        TRUE("test.stub/true", Truth.TRUE),
        FALSE("test.stub/false", Truth.FALSE),
        UNKNOWN("test.stub/unknown", Truth.UNKNOWN),
        THROWS("test.stub/throws", Truth.UNKNOWN),
        ERROR("test.stub/error", Truth.UNKNOWN),
        NULL("test.stub/null", Truth.UNKNOWN),
        MISSING("test.stub/missing", Truth.UNKNOWN),
        SCHEMA_HOLDS("test.stub/needs", Truth.TRUE),
        SCHEMA_REFUSED("test.stub/needs", Truth.UNKNOWN);

        private final String id;
        private final Truth expected;

        Leaf(@NotNull final String id, @NotNull final Truth expected) {
            this.id = id;
            this.expected = expected;
        }
    }

    /**
     * A term that answers as told.
     */
    private record Stub(@NotNull String name, @Nullable Truth answer, boolean throwing, boolean error,
                        boolean needsNumber) implements ConditionTerm {

        /**
         * Titles the term.
         *
         * @return the answer
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of(this.name);
        }

        /**
         * Describes the parameters.
         *
         * @return the answer
         */
        @NotNull
        @Override
        public FieldSchema parameters() {
            return this.needsNumber
                    ? FieldSchema.of(Field.of("n", LocalizedText.of("Number"), FieldType.INT).asMandatory())
                    : FieldSchema.of();
        }

        /**
         * Decides the term.
         *
         * @param context the context
         * @return the answer
         */
        @Nullable
        @Override
        public Verdict evaluate(@NotNull final TermContext context) {
            if (this.throwing) {
                throw new IllegalStateException("broken");
            }
            if (this.error) {
                throw new StackOverflowError("deep");
            }
            if (this.answer == null) {
                return null;
            }
            return new Verdict(this.answer, LocalizedText.of(this.answer.name()));
        }
    }

    private static final Map<String, ConditionTerm> TERMS = terms();

    @NotNull
    private static Map<String, ConditionTerm> terms() {
        final Map<String, ConditionTerm> terms = new LinkedHashMap<>();
        terms.put("test.stub/true", new Stub("true", Truth.TRUE, false, false, false));
        terms.put("test.stub/false", new Stub("false", Truth.FALSE, false, false, false));
        terms.put("test.stub/unknown", new Stub("unknown", Truth.UNKNOWN, false, false, false));
        terms.put("test.stub/throws", new Stub("throws", Truth.TRUE, true, false, false));
        terms.put("test.stub/error", new Stub("error", Truth.TRUE, false, true, false));
        terms.put("test.stub/null", new Stub("null", null, false, false, false));
        terms.put("test.stub/needs", new Stub("needs", Truth.TRUE, false, false, true));
        return Map.copyOf(terms);
    }

    @NotNull
    static LongStream seeds() {
        return Seeds.of(30, LongStream.range(1, 2001).toArray());
    }

    /**
     * A generated condition with the truth the model gives it.
     */
    private record Case(@NotNull Condition condition, @NotNull Truth expected) {
    }

    @NotNull
    private static Case generate(@NotNull final Random random, final int depth) {
        final int pick = depth >= 6 ? 3 : random.nextInt(4);
        return switch (pick) {
            case 0, 1 -> {
                final List<Condition> parts = new ArrayList<>();
                final List<Truth> truths = new ArrayList<>();
                final int size = random.nextInt(4);
                for (int index = 0; index < size; index++) {
                    final Case part = generate(random, depth + 1);
                    parts.add(part.condition());
                    truths.add(part.expected());
                }
                yield pick == 0
                        ? new Case(new Condition.All(parts), model(truths, true))
                        : new Case(new Condition.Any(parts), model(truths, false));
            }
            case 2 -> {
                final Case inner = generate(random, depth + 1);
                final Truth negated = switch (inner.expected()) {
                    case TRUE -> Truth.FALSE;
                    case FALSE -> Truth.TRUE;
                    case UNKNOWN -> Truth.UNKNOWN;
                };
                yield new Case(new Condition.Not(inner.condition()), negated);
            }
            default -> {
                final Leaf leaf = List.of(Leaf.values()).get(random.nextInt(Leaf.values().length));
                final Map<String, JsonNode> params = switch (leaf) {
                    case SCHEMA_HOLDS -> Map.of("n", JsonNodeFactory.instance.numberNode(random.nextInt(9)));
                    case SCHEMA_REFUSED -> random.nextBoolean() ? Map.of()
                            : Map.of("n", JsonNodeFactory.instance.stringNode("nine"));
                    default -> Map.of();
                };
                yield new Case(new Condition.Term(leaf.id, Subject.THIS, params), leaf.expected);
            }
        };
    }

    /**
     * Folds truths the way the reference model does: all is false if any part is false, true if every part is
     * true and unknown otherwise; any mirrors it.
     */
    @NotNull
    private static Truth model(@NotNull final List<Truth> truths, final boolean all) {
        final Truth decisive = all ? Truth.FALSE : Truth.TRUE;
        if (truths.contains(decisive)) {
            return decisive;
        }
        return truths.contains(Truth.UNKNOWN) ? Truth.UNKNOWN : decisive.not();
    }

    private static void assertMirrors(@NotNull final Condition condition, @NotNull final Explanation explanation) {
        switch (condition) {
            case Condition.All all -> {
                assertThat(explanation.term()).isEmpty();
                assertThat(explanation.parts()).hasSameSizeAs(all.conditions());
                for (int index = 0; index < all.conditions().size(); index++) {
                    assertMirrors(all.conditions().get(index), explanation.parts().get(index));
                }
            }
            case Condition.Any any -> {
                assertThat(explanation.term()).isEmpty();
                assertThat(explanation.parts()).hasSameSizeAs(any.conditions());
                for (int index = 0; index < any.conditions().size(); index++) {
                    assertMirrors(any.conditions().get(index), explanation.parts().get(index));
                }
            }
            case Condition.Not not -> {
                assertThat(explanation.parts()).hasSize(1);
                assertThat(explanation.truth()).isEqualTo(explanation.parts().getFirst().truth().not());
                assertMirrors(not.condition(), explanation.parts().getFirst());
            }
            case Condition.Term term -> {
                assertThat(explanation.term()).contains(term.term());
                assertThat(explanation.parts()).isEmpty();
            }
        }
        assertThat(explanation.reason().text()).isNotBlank();
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a random condition evaluates like the model, and its explanation mirrors it part by part")
    void evaluatesLikeTheModel(final long seed) {
        final Random random = new Random(seed);
        final ConditionEvaluator evaluator = new ConditionEvaluator(TERMS, WorldSettings.EMPTY);
        for (int round = 0; round < 25; round++) {
            final Case generated = generate(random, 0);

            final Explanation explanation = evaluator.evaluate(generated.condition(), NOON, ConditionScope.EMPTY);

            assertThat(explanation.truth()).as("%s", generated.condition()).isEqualTo(generated.expected());
            assertMirrors(generated.condition(), explanation);
        }
    }

    @Test
    @DisplayName("negating what cannot be decided stays undecided, however often it is negated")
    void negationKeepsUnknown() {
        final ConditionEvaluator evaluator = new ConditionEvaluator(TERMS, WorldSettings.EMPTY);
        Condition condition = new Condition.Term("test.stub/missing", Subject.HERE, Map.of());
        for (int level = 0; level < 5; level++) {
            assertThat(evaluator.evaluate(condition, NOON, ConditionScope.EMPTY).truth()).isEqualTo(Truth.UNKNOWN);
            condition = new Condition.Not(condition);
        }
    }

    @Test
    @DisplayName("an unknown part decides nothing when another part already decides all or any")
    void decisivePartsWin() {
        final ConditionEvaluator evaluator = new ConditionEvaluator(TERMS, WorldSettings.EMPTY);
        final Condition missing = new Condition.Term("test.stub/missing", Subject.THIS, Map.of());
        final Condition no = new Condition.Term("test.stub/false", Subject.THIS, Map.of());
        final Condition yes = new Condition.Term("test.stub/true", Subject.THIS, Map.of());

        assertThat(evaluator.evaluate(new Condition.All(List.of(missing, no)), NOON, ConditionScope.EMPTY).truth())
                .isEqualTo(Truth.FALSE);
        assertThat(evaluator.evaluate(new Condition.Any(List.of(missing, yes)), NOON, ConditionScope.EMPTY).truth())
                .isEqualTo(Truth.TRUE);
        assertThat(evaluator.evaluate(new Condition.All(List.of(missing, yes)), NOON, ConditionScope.EMPTY).truth())
                .isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("a condition nested past the limit is unknown instead of overflowing the stack")
    void deepNestingIsUnknown() {
        Condition condition = new Condition.Term("test.stub/true", Subject.THIS, Map.of());
        for (int level = 0; level < ConditionEvaluator.MAX_DEPTH + 10; level++) {
            condition = new Condition.All(List.of(condition));
        }
        final ConditionEvaluator evaluator = new ConditionEvaluator(TERMS, WorldSettings.EMPTY);

        assertThat(evaluator.evaluate(condition, NOON, ConditionScope.EMPTY).truth()).isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("a check names the place of every term no module provides and every refused parameter")
    void checkNamesPlaces() {
        final ConditionEvaluator evaluator = new ConditionEvaluator(TERMS, WorldSettings.EMPTY);
        final Condition condition = new Condition.All(List.of(
                new Condition.Term("test.stub/true", Subject.THIS, Map.of()),
                new Condition.Not(new Condition.Term("test.stub/missing", Subject.THIS, Map.of())),
                new Condition.Any(List.of(new Condition.Term("test.stub/needs", Subject.THIS, Map.of())))));

        final List<ConditionIssue> issues = evaluator.check(condition);

        assertThat(issues).extracting(ConditionIssue::path).containsExactly("all[1].not", "all[2].any[0]");
        assertThat(evaluator.check(new Condition.Term("test.stub/throws", Subject.THIS, Map.of()))).isEmpty();
    }
}
