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

package de.splatgames.parison.world.api.effect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * Checks the laws of changing a moment: what a change names changes, all else stays, and what cannot be known is
 * said, never guessed and never forgotten.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorldMomentTest {

    private static final FactKey CARROTS = FactKey.count("acme.shops:item", "carrot");

    private static final FactKey MOOD = FactKey.of("acme.shops:mood", "mira");

    private static final String ID = RandomEffects.IDS.getFirst();

    private static final FlagRef FLAG = FlagRef.of("world-1", ID);

    private static final VariableRef COINS = VariableRef.of("world-1", ID);

    private static final WorldMoment START = moment(Map.of());

    @NotNull
    static LongStream seeds() {
        return Seeds.of(50, LongStream.range(1, 1001).toArray());
    }

    @NotNull
    private static WorldMoment moment(@NotNull final Map<String, VariableValue> variables) {
        return WorldMoment.of(new GameTime(3, 600), new Situation(600, "mon", Optional.of("spring"), 4, Map.of(),
                variables, Map.of()));
    }

    /**
     * Returns what a moment says about every name, for comparing moments name by name.
     */
    @NotNull
    private static Map<Object, Object> answers(@NotNull final WorldMoment moment) {
        final Map<Object, Object> answers = new LinkedHashMap<>();
        answers.put("day", moment.time().day());
        answers.put("minute", moment.time().minute());
        answers.put("weekday", moment.situation().weekday());
        answers.put("period", moment.situation().period());
        answers.put("dayOfPeriod", moment.situation().dayOfPeriod());
        answers.put("inputs", moment.situation().inputs());
        for (final String id : RandomEffects.IDS) {
            answers.put("flag " + id, Optional.ofNullable(moment.situation().flags().get(id)));
            answers.put("variable " + id, Optional.ofNullable(moment.situation().variables().get(id)));
        }
        for (final FactKey key : RandomEffects.FACTS) {
            answers.put(key, moment.fact(key));
        }
        return answers;
    }

    @NotNull
    private static Object target(@NotNull final Effect effect) {
        return effect.as(Effect.FLAG).<Object>map(flag -> "flag " + flag.flag().flag())
                .or(() -> effect.as(Effect.VARIABLE).map(variable -> "variable " + variable.variable().variable()))
                .or(() -> effect.as(Effect.INPUT).map(input -> "inputs"))
                .or(() -> effect.as(Effect.TIME).map(time -> "minute"))
                .or(() -> effect.as(Effect.FACT).map(FactChange::fact))
                .orElse("nothing");
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a change touches only what it names, leaves the moment it starts from alone and never throws")
    void applyChangesOnlyItsTarget(final long seed) {
        final Random random = new Random(seed);
        WorldMoment moment = RandomEffects.moment(random);
        for (int step = 0; step < 40; step++) {
            final Effect effect = RandomEffects.effect(random);
            final Map<Object, Object> before = answers(moment);
            final Set<Effect> unresolved = moment.unresolved();

            final WorldMoment after = moment.apply(effect);

            assertThat(answers(moment)).isEqualTo(before);
            assertThat(after).isEqualTo(moment.apply(effect)).hasSameHashCodeAs(moment.apply(effect));
            final Map<Object, Object> expected = new LinkedHashMap<>(before);
            final Map<Object, Object> answers = answers(after);
            expected.remove(target(effect));
            answers.remove(target(effect));
            assertThat(answers).as("all that %s does not name", effect).isEqualTo(expected);
            assertThat(after.situation().minute()).isEqualTo(after.time().minute());
            if (!effect.isKnown()) {
                assertThat(after.unresolved()).contains(effect).containsAll(unresolved);
            }
            moment = after;
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the last value set wins, and setting it twice is setting it once")
    void lastSetWins(final long seed) {
        final Random random = new Random(seed);
        WorldMoment moment = RandomEffects.moment(random);
        for (int step = 0; step < 40; step++) {
            final Effect effect = RandomEffects.effect(random);
            final WorldMoment after = moment.apply(effect);
            final boolean sets = effect.as(Effect.VARIABLE).map(change -> change.change() == Effect.Change.SET)
                    .or(() -> effect.as(Effect.FACT).map(change -> change.change() == Effect.Change.SET))
                    .orElse(true);
            if (sets) {
                assertThat(after.apply(effect)).isEqualTo(after);
                final Effect other = RandomEffects.effect(random);
                if (effect.isKnown() && target(other).equals(target(effect))) {
                    assertThat(moment.apply(other).apply(effect)).isEqualTo(after);
                }
            }
            moment = after;
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("changes of different things may come in either order")
    void independentChangesCommute(final long seed) {
        final Random random = new Random(seed);
        final WorldMoment moment = RandomEffects.moment(random);
        for (int step = 0; step < 40; step++) {
            final Effect one = RandomEffects.effect(random);
            final Effect two = RandomEffects.effect(random);
            if (!target(one).equals(target(two)) || !one.isKnown()) {
                assertThat(moment.apply(one).apply(two)).isEqualTo(moment.apply(two).apply(one));
            }
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an override sets what it names and nothing else, and setting it twice is setting it once")
    void underSetsOnlyWhatItNames(final long seed) {
        final Random random = new Random(seed);
        WorldMoment moment = RandomEffects.moment(random);
        for (int step = 0; step < 20; step++) {
            moment = moment.apply(RandomEffects.effect(random));
            final WorldOverride override = RandomEffects.override(random);
            final Map<Object, Object> expected = answers(moment);
            override.minute().ifPresent(minute -> expected.put("minute", minute));
            override.weekday().ifPresent(weekday -> expected.put("weekday", weekday));
            override.period().ifPresent(period -> expected.put("period", Optional.of(period)));
            override.dayOfPeriod().ifPresent(day -> expected.put("dayOfPeriod", day));
            override.flags().forEach((flag, value) -> expected.put("flag " + flag.flag(), Optional.of(value)));
            override.variables().forEach((variable, value) -> expected.put("variable " + variable.variable(),
                    Optional.of(value)));
            override.facts().forEach((key, value) -> expected.put(key, FactValue.of(value)));
            if (!override.inputs().isEmpty()) {
                expected.put("inputs", override.inputs());
            }

            final WorldMoment under = moment.under(override);

            assertThat(answers(under)).isEqualTo(expected);
            assertThat(under.under(override)).isEqualTo(under);
            assertThat(moment.under(WorldOverride.EMPTY)).isEqualTo(moment);
            assertThat(under.unresolved().stream().filter(effect -> !effect.isKnown()))
                    .containsExactlyInAnyOrderElementsOf(
                            moment.unresolved().stream().filter(effect -> !effect.isKnown()).toList());
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("what a count nobody knew is said to be at least is never more than the game has")
    void countsAreNeverOverstated(final long seed) {
        final Random random = new Random(seed);
        for (int walk = 0; walk < 20; walk++) {
            long real = random.nextInt(6);
            WorldMoment moment = START;
            for (int step = 0; step < 12; step++) {
                final int amount = random.nextInt(11) - 5;
                final boolean set = random.nextInt(8) == 0;
                real = set ? Math.abs(amount) : Math.max(0, real + amount);
                moment = moment.apply(Effect.fact(CARROTS, set ? Effect.Change.SET : Effect.Change.ADD,
                        new IntegerValue(set ? Math.abs(amount) : amount)));
                final FactValue told = moment.fact(CARROTS);
                for (long asked = 0; asked < 12; asked++) {
                    assertThat(told.atLeast(asked)).isIn(Truth.of(real >= asked), Truth.UNKNOWN);
                    assertThat(told.is(new IntegerValue(asked))).isIn(Truth.of(real == asked), Truth.UNKNOWN);
                }
                assertThat(told.minimum().orElseThrow()).isLessThanOrEqualTo(real);
            }
        }
    }

    @Test
    @DisplayName("after getting one item there is at least one, even if nobody knows how many there were")
    void oneItemIsAtLeastOne() {
        final WorldMoment after = START.apply(Effect.fact(CARROTS, Effect.Change.ADD, new IntegerValue(1)));

        assertThat(START.fact(CARROTS).atLeast(0)).isEqualTo(Truth.TRUE);
        assertThat(START.fact(CARROTS).atLeast(1)).isEqualTo(Truth.UNKNOWN);
        assertThat(after.fact(CARROTS).atLeast(1)).isEqualTo(Truth.TRUE);
        assertThat(after.fact(CARROTS).atLeast(2)).isEqualTo(Truth.UNKNOWN);
        assertThat(after.fact(CARROTS).is(new IntegerValue(0))).isEqualTo(Truth.FALSE);
        assertThat(after.fact(CARROTS).value()).isEmpty();
    }

    @Test
    @DisplayName("a fact nobody set is not known, and neither is one that was only added to")
    void unknownFactStaysUnknown() {
        final WorldMoment after = START.apply(Effect.fact(MOOD, Effect.Change.ADD, new IntegerValue(2)));

        assertThat(START.facts()).isEmpty();
        assertThat(after.facts()).containsOnlyKeys(MOOD);
        assertThat(after.fact(MOOD).value()).isEmpty();
        assertThat(after.fact(MOOD).is(new IntegerValue(2))).isEqualTo(Truth.UNKNOWN);
        assertThat(after.fact(MOOD).atLeast(0)).isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("adding to a variable whose value is not known is reported until the variable is set")
    void unknownVariableIsReported() {
        final Effect add = Effect.variable(COINS, Effect.Change.ADD, new IntegerValue(5));
        final Effect set = Effect.variable(COINS, Effect.Change.SET, new IntegerValue(7));

        final WorldMoment after = START.apply(add);

        assertThat(after.unresolved()).containsExactly(add);
        assertThat(after.isResolved(ID)).isFalse();
        assertThat(after.situation().variables()).isEmpty();
        assertThat(after.apply(set)).isEqualTo(START.apply(set));
        assertThat(after.under(WorldOverride.builder().variable(COINS, new IntegerValue(7)).build()))
                .isEqualTo(START.apply(set));
    }

    @Test
    @DisplayName("a sum that does not fit, or of two types, is not known instead of wrong")
    void impossibleSums() {
        final Effect one = Effect.variable(COINS, Effect.Change.ADD, new IntegerValue(1));
        final List<VariableValue> values = new ArrayList<>(List.of(new IntegerValue(Long.MAX_VALUE),
                new VariableValue.DecimalValue(1), new VariableValue.TextValue("many")));
        for (final VariableValue value : values) {
            final WorldMoment after = moment(Map.of(ID, value)).apply(one);
            assertThat(after.unresolved()).containsExactly(one);
            assertThat(after.situation().variables()).isEmpty();
        }
        final WorldMoment full = START.apply(Effect.fact(CARROTS, Effect.Change.SET,
                new IntegerValue(Long.MAX_VALUE))).apply(Effect.fact(CARROTS, Effect.Change.ADD, new IntegerValue(1)));
        assertThat(full.fact(CARROTS).value()).isEmpty();
        assertThat(full.fact(CARROTS).atLeast(Long.MAX_VALUE)).isEqualTo(Truth.TRUE);
    }

    @Test
    @DisplayName("known values are changed: a flag is set, coins are added, the clock moves on the same day")
    void knownValues() {
        final WorldMoment after = moment(Map.of(ID, new IntegerValue(10))).apply(Effect.flag(FLAG, true))
                .apply(Effect.variable(COINS, Effect.Change.ADD, new IntegerValue(-4))).apply(Effect.time(1140))
                .apply(Effect.input("acme.weather/sky", "snow"));

        assertThat(after.situation().flags()).isEqualTo(Map.of(ID, true));
        assertThat(after.situation().variables()).isEqualTo(Map.of(ID, new IntegerValue(6)));
        assertThat(after.situation().inputs()).isEqualTo(Map.of("acme.weather/sky", "snow"));
        assertThat(after.time()).isEqualTo(new GameTime(3, 1140));
        assertThat(new HashSet<>(List.of(after, after.apply(Effect.flag(FLAG, true))))).hasSize(1);
    }

    @Test
    @DisplayName("numbers compare by size across integer and decimal, a text has no size")
    void factValues() {
        final FactValue three = FactValue.of(new IntegerValue(3));

        assertThat(three.is(new VariableValue.DecimalValue(3.0))).isEqualTo(Truth.TRUE);
        assertThat(three.is(new VariableValue.TextValue("3"))).isEqualTo(Truth.FALSE);
        assertThat(three.atLeast(4)).isEqualTo(Truth.FALSE);
        assertThat(FactValue.of(new VariableValue.DecimalValue(2.5)).atLeast(3)).isEqualTo(Truth.FALSE);
        assertThat(FactValue.of(new IntegerValue(Long.MAX_VALUE)).is(new VariableValue.DecimalValue(0x1p63)))
                .isEqualTo(Truth.FALSE);
        assertThat(FactValue.of(new VariableValue.TextValue("glad")).atLeast(0)).isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("a change that can never hold is refused where it is written")
    void refusesImpossibleChanges() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> Effect.fact(CARROTS, Effect.Change.SET, new IntegerValue(-1)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> Effect.fact(CARROTS, Effect.Change.ADD, new VariableValue.DecimalValue(0.5)));
        assertThatIllegalArgumentException().isThrownBy(
                () -> Effect.fact(MOOD, Effect.Change.ADD, new VariableValue.TextValue("glad")));
        assertThatIllegalArgumentException().isThrownBy(
                () -> Effect.variable(COINS, Effect.Change.ADD, new VariableValue.TextValue("a")));
        assertThatIllegalArgumentException().isThrownBy(() -> Effect.time(2880));
        assertThatIllegalArgumentException().isThrownBy(() -> Effect.input("sky", "rain"));
        assertThatIllegalArgumentException().isThrownBy(() -> FactKey.of("item", "carrot"));
        assertThatIllegalArgumentException().isThrownBy(() -> FactKey.of("acme.shops:item", " "));
        assertThatIllegalArgumentException().isThrownBy(() -> WorldMoment.of(new GameTime(3, 601),
                START.situation()));
        assertThatIllegalArgumentException().isThrownBy(
                () -> WorldOverride.builder().fact(CARROTS, new IntegerValue(-1)));
    }
}
