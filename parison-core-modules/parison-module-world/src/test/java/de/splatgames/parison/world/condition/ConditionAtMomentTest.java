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
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Comparison;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import de.splatgames.parison.world.api.effect.WorldMoment;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import de.splatgames.parison.world.term.BuiltInTerms;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that terms see the facts and the changes of a moment, and answer unknown for what it does not know.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionAtMomentTest {

    private static final FactKey BREAD = FactKey.count("test.stub:item", "bread");

    private static final Condition HAS_BREAD = new Condition.Term("test.stub/has-bread", Subject.PLAYER, Map.of());

    private static final String COINS = StableIds.next();

    private static final VariableRef COINS_REF = VariableRef.of("world-1", COINS);

    private static final WorldSettings SETTINGS = new WorldSettings(Calendar.PLAIN, List.of(),
            List.of(new VariableDeclaration(COINS, "coins", VariableType.INTEGER, "", new IntegerValue(0))), List.of());

    private static final Condition RICH = Terms.variable(COINS_REF, Comparison.AT_LEAST, new IntegerValue(5));

    @NotNull
    private static WorldMoment moment() {
        return WorldMoment.of(new GameTime(0, 600), new Situation(600, "monday",
                Optional.empty(), 1, Map.of(), Map.of(), Map.of()));
    }

    @NotNull
    private static Explanation explain(@NotNull final Condition condition, @NotNull final WorldMoment moment) {
        final Map<String, ConditionTerm> terms = new HashMap<>();
        BuiltInTerms.all().forEach(term -> terms.put("core.world/" + term.name(), term));
        terms.put("test.stub/has-bread", new HasBread());
        return new ConditionEvaluator(terms, SETTINGS, Services.none()).evaluate(condition, moment,
                ConditionScope.EMPTY);
    }

    @Test
    @DisplayName("a term asks a fact of the moment; without one it is not known, also when negated or in a situation")
    void termsSeeFacts() {
        final WorldMoment after = moment().apply(Effect.fact(BREAD, Effect.Change.ADD, new IntegerValue(1)));
        final WorldMoment none = moment().apply(Effect.fact(BREAD, Effect.Change.SET, new IntegerValue(0)));

        assertThat(explain(new Condition.All(List.of(HAS_BREAD)), after).truth()).isEqualTo(Truth.TRUE);
        assertThat(explain(HAS_BREAD, none).truth()).isEqualTo(Truth.FALSE);
        assertThat(explain(HAS_BREAD, moment()).truth()).isEqualTo(Truth.UNKNOWN);
        assertThat(explain(new Condition.Not(HAS_BREAD), moment()).truth()).isEqualTo(Truth.UNKNOWN);
        assertThat(new HasBread().evaluate(TermContext.of(after.situation(), SETTINGS, Subject.PLAYER, Map.of(),
                ConditionScope.EMPTY)).truth()).isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("a variable a change left unknown is not known, instead of its start value")
    void unresolvedVariableIsUnknown() {
        final Effect add = Effect.variable(COINS_REF, Effect.Change.ADD, new IntegerValue(9));

        assertThat(explain(RICH, moment()).truth()).isEqualTo(Truth.FALSE);
        final Explanation unknown = explain(RICH, moment().apply(add));
        assertThat(unknown.truth()).isEqualTo(Truth.UNKNOWN);
        assertThat(unknown.reason().text()).isEqualTo("What coins is now is not known");
        assertThat(explain(RICH, moment().apply(Effect.variable(COINS_REF, Effect.Change.SET, new IntegerValue(0)))
                .apply(add)).truth()).isEqualTo(Truth.TRUE);
    }

    /**
     * A term that asks how many loaves the player holds.
     */
    private record HasBread() implements ConditionTerm {

        /**
         * Names the term.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String name() {
            return "has-bread";
        }

        /**
         * Titles the term.
         *
         * @return the title
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of("Has bread");
        }

        /**
         * Tells whether the player holds at least one loaf.
         *
         * @param context the moment and whom it asks about
         * @return whether it holds
         */
        @NotNull
        @Override
        public Verdict evaluate(@NotNull final TermContext context) {
            return switch (context.fact(BREAD).atLeast(1)) {
                case TRUE -> Verdict.holds(LocalizedText.of("yes"));
                case FALSE -> Verdict.fails(LocalizedText.of("no"));
                case UNKNOWN -> Verdict.unknown(LocalizedText.of("not known"));
            };
        }
    }
}
