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

package de.splatgames.parison.world.term;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.PeriodKind;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.condition.Comparison;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import de.splatgames.parison.world.service.WorldService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.node.JsonNodeFactory;

class BuiltInTermsTest {

    private static final String FESTIVAL = StableIds.next();
    private static final String GOLD = StableIds.next();
    private static final String MOOD = StableIds.next();
    private static final String WORLD_DOC = "world-1";

    /** A day from 05:00 to 29:00 with two weekdays and two seasons. */
    private static final Calendar LATE = new Calendar(new DayWindow(5 * 60, 29 * 60),
            List.of(new Weekday("sun", "Sun"), new Weekday("moon", "Moon")), PeriodKind.SEASONS,
            List.of(new Period("spring", "Spring", 3), new Period("summer", "Summer", 2)));

    private static final WorldSettings SETTINGS = new WorldSettings(LATE,
            List.of(new FlagDeclaration(FESTIVAL, "festival", "The harvest festival runs", false)),
            List.of(new VariableDeclaration(GOLD, "gold", VariableType.INTEGER, "Gold in the town chest",
                    new VariableValue.IntegerValue(10)),
                    new VariableDeclaration(MOOD, "mood", VariableType.TEXT, "The town's mood",
                            new VariableValue.TextValue("calm"))));

    private static final WorldService WORLD = WorldService.of(SETTINGS, Extensions.none());

    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    @NotNull
    private static Truth truth(@NotNull final Condition condition, @NotNull final Situation situation) {
        return WORLD.evaluate(condition, situation, ConditionScope.EMPTY).truth();
    }

    @NotNull
    private static Situation at(final long clockDay, final int clockMinute) {
        return WORLD.situation(GameTime.of(LATE.day(), clockDay, clockMinute));
    }

    @Test
    @DisplayName("a late window holds after midnight on the game day that began the evening before")
    void lateWindowAcrossMidnight() {
        final Condition evening = Terms.time(22 * 60, 26 * 60);

        assertThat(truth(evening, at(3, 60))).isEqualTo(Truth.TRUE);
        assertThat(truth(evening, at(3, 23 * 60))).isEqualTo(Truth.TRUE);
        assertThat(truth(evening, at(3, 3 * 60))).isEqualTo(Truth.FALSE);
        assertThat(truth(evening, at(3, 12 * 60))).isEqualTo(Truth.FALSE);
        assertThat(at(3, 60).weekday()).isEqualTo(at(2, 12 * 60).weekday());
    }

    @Test
    @DisplayName("a window whose start is after its end wraps around midnight in a plain day")
    void wrappingWindow() {
        final WorldService plain = WorldService.of(WorldSettings.EMPTY, Extensions.none());
        final Condition night = Terms.time(22 * 60, 2 * 60);

        assertThat(plain.test(night, plain.situation(new GameTime(0, 23 * 60)), ConditionScope.EMPTY))
                .isEqualTo(Truth.TRUE);
        assertThat(plain.test(night, plain.situation(new GameTime(0, 60)), ConditionScope.EMPTY))
                .isEqualTo(Truth.TRUE);
        assertThat(plain.test(night, plain.situation(new GameTime(0, 12 * 60)), ConditionScope.EMPTY))
                .isEqualTo(Truth.FALSE);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a time window agrees with its definition at every minute of the game day")
    void timeWindowAgreesWithDefinition(final long seed) {
        final Random random = new Random(seed);
        final int from = 5 * 60 + random.nextInt(24 * 60);
        int to = 5 * 60 + random.nextInt(24 * 60);
        if (to == from) {
            to = from + 1;
        }
        final Condition window = Terms.time(from, to);
        for (int round = 0; round < 50; round++) {
            final Situation situation = at(random.nextInt(100), random.nextInt(DayWindow.MINUTES_PER_DAY));
            final int minute = situation.minute();
            final boolean expected = from <= to ? from <= minute && minute < to : minute >= from || minute < to;

            assertThat(truth(window, situation)).as("%d-%d at %d", from, to, minute)
                    .isEqualTo(Truth.of(expected));
        }
    }

    @Test
    @DisplayName("an empty window or one outside the game day cannot be decided and is named by the check")
    void faultyWindows() {
        final Condition empty = new Condition.Term(Terms.TIME, Subject.HERE, Map.of(Terms.FROM_PARAM,
                JsonNodeFactory.instance.numberNode(600), Terms.TO_PARAM, JsonNodeFactory.instance.numberNode(600)));
        final Condition text = new Condition.Term(Terms.TIME, Subject.HERE, Map.of(Terms.FROM_PARAM,
                JsonNodeFactory.instance.stringNode("noon"), Terms.TO_PARAM, JsonNodeFactory.instance.numberNode(9)));
        assertThat(truth(empty, at(0, 600))).isEqualTo(Truth.UNKNOWN);
        assertThat(truth(text, at(0, 600))).isEqualTo(Truth.UNKNOWN);
        assertThat(WORLD.check(text)).isNotEmpty();
        assertThatThrownBy(() -> Terms.time(600, 600)).isInstanceOf(IllegalArgumentException.class);
        assertThat(truth(Terms.time(0, 120), at(0, 600))).isEqualTo(Truth.UNKNOWN);
        assertThat(WORLD.check(Terms.time(0, 120))).hasSize(1);
        assertThat(WORLD.check(Terms.time(22 * 60, 26 * 60))).isEmpty();
    }

    @Test
    @DisplayName("weekday, season and day of season follow the calendar; unknown keys cannot be decided")
    void calendarTerms() {
        final Situation dayThree = WORLD.situation(new GameTime(3, 12 * 60));

        assertThat(dayThree.weekday()).isEqualTo("moon");
        assertThat(truth(Terms.weekdays("moon"), dayThree)).isEqualTo(Truth.TRUE);
        assertThat(truth(Terms.weekdays("sun"), dayThree)).isEqualTo(Truth.FALSE);
        assertThat(truth(Terms.weekdays("mars"), dayThree)).isEqualTo(Truth.UNKNOWN);
        assertThat(truth(Terms.periods("summer"), dayThree)).isEqualTo(Truth.TRUE);
        assertThat(truth(Terms.periods("spring"), dayThree)).isEqualTo(Truth.FALSE);
        assertThat(truth(Terms.periodDays(1, 1), dayThree)).isEqualTo(Truth.TRUE);
        assertThat(truth(Terms.periodDays(2, 2), dayThree)).isEqualTo(Truth.FALSE);
        assertThat(WORLD.check(Terms.weekdays("mars"))).hasSize(1);
    }

    @Test
    @DisplayName("a season term in a world without seasons cannot be decided")
    void seasonsWithoutSeasons() {
        final WorldService plain = WorldService.of(WorldSettings.EMPTY, Extensions.none());
        final Situation start = plain.start();

        assertThat(start.period()).isEmpty();
        assertThat(plain.test(Terms.periods("summer"), start, ConditionScope.EMPTY)).isEqualTo(Truth.UNKNOWN);
        assertThat(plain.test(Terms.periodDays(1, 3), start, ConditionScope.EMPTY)).isEqualTo(Truth.UNKNOWN);
        assertThat(plain.test(Terms.weekdays("monday"), start, ConditionScope.EMPTY)).isEqualTo(Truth.TRUE);
    }

    @Test
    @DisplayName("a flag reads the situation, falls back to its start value and an undeclared flag is unknown")
    void flags() {
        final Condition festival = Terms.flag(FlagRef.of(WORLD_DOC, FESTIVAL));
        final Situation start = WORLD.start();
        final Map<String, Boolean> on = new HashMap<>(start.flags());
        on.put(FESTIVAL, true);
        final Situation running = new Situation(start.minute(), start.weekday(), start.period(),
                start.dayOfPeriod(), on, start.variables(), start.inputs());
        final Situation without = new Situation(start.minute(), start.weekday(), start.period(),
                start.dayOfPeriod(), Map.of(), Map.of(), Map.of());

        assertThat(truth(festival, start)).isEqualTo(Truth.FALSE);
        assertThat(truth(festival, running)).isEqualTo(Truth.TRUE);
        assertThat(truth(festival, without)).isEqualTo(Truth.FALSE);
        assertThat(truth(Terms.flag(FlagRef.of(WORLD_DOC, StableIds.next())), start)).isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("a variable compares by its type; a wrong type or an ordered text comparison is unknown")
    void variables() {
        final Situation start = WORLD.start();
        final VariableRef gold = VariableRef.of(WORLD_DOC, GOLD);
        final VariableRef mood = VariableRef.of(WORLD_DOC, MOOD);

        assertThat(truth(Terms.variable(gold, Comparison.AT_LEAST, new VariableValue.IntegerValue(10)), start))
                .isEqualTo(Truth.TRUE);
        assertThat(truth(Terms.variable(gold, Comparison.GREATER, new VariableValue.IntegerValue(10)), start))
                .isEqualTo(Truth.FALSE);
        assertThat(truth(Terms.variable(gold, Comparison.LESS, new VariableValue.IntegerValue(11)), start))
                .isEqualTo(Truth.TRUE);
        assertThat(truth(Terms.variable(mood, Comparison.EQUALS, new VariableValue.TextValue("calm")), start))
                .isEqualTo(Truth.TRUE);
        assertThat(truth(Terms.variable(mood, Comparison.NOT_EQUALS, new VariableValue.TextValue("calm")), start))
                .isEqualTo(Truth.FALSE);
        assertThat(truth(Terms.variable(gold, Comparison.EQUALS, new VariableValue.TextValue("10")), start))
                .isEqualTo(Truth.UNKNOWN);
        assertThat(truth(Terms.variable(mood, Comparison.LESS, new VariableValue.TextValue("z")), start))
                .isEqualTo(Truth.UNKNOWN);
        assertThat(WORLD.check(Terms.variable(mood, Comparison.LESS, new VariableValue.TextValue("z")))).hasSize(1);
    }

    @Test
    @DisplayName("a place term asks where its subject is, and is unknown when nobody said")
    void places() {
        final LocationRef inn = LocationRef.of("map-1", "inn");
        final LocationRef mill = LocationRef.of("map-1", "mill");
        final DocumentRef bram = DocumentRef.of("npc-bram");
        final Situation start = WORLD.start();

        assertThat(WORLD.test(Terms.at(Subject.HERE, inn), start, ConditionScope.EMPTY.withHere(inn)))
                .isEqualTo(Truth.TRUE);
        assertThat(WORLD.test(Terms.at(Subject.HERE, mill), start, ConditionScope.EMPTY.withHere(inn)))
                .isEqualTo(Truth.FALSE);
        assertThat(WORLD.test(Terms.at(Subject.HERE, inn), start, ConditionScope.EMPTY)).isEqualTo(Truth.UNKNOWN);
        assertThat(WORLD.test(Terms.at(new Subject.Named(bram), inn), start,
                ConditionScope.EMPTY.withCharacterAt(bram, inn))).isEqualTo(Truth.TRUE);
        assertThat(WORLD.test(Terms.at(Subject.PLAYER, inn), start, ConditionScope.EMPTY.withHere(inn)))
                .isEqualTo(Truth.UNKNOWN);
    }
}
