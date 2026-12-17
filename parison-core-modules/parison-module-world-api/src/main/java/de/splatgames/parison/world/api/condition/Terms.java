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

package de.splatgames.parison.world.api.condition;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The world's own condition terms: their ids, their parameters, and factories that build them.
 *
 * <p>The calendar and declaration terms ({@link #TIME}, {@link #WEEKDAY}, {@link #PERIOD}, {@link #PERIOD_DAY},
 * {@link #FLAG}, {@link #VARIABLE}) read the world, not a subject; their factories name {@link Subject#HERE}. The
 * location term {@link #AT} asks where its subject is. A module combines them with its own terms:
 * {@snippet lang=java :
 * Condition workday = new Condition.All(List.of(
 *         Terms.weekdays("monday", "tuesday", "wednesday", "thursday", "friday"),
 *         Terms.time(8 * 60, 18 * 60),
 *         new Condition.Not(Terms.flag(festival))));
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Terms {

    /**
     * The time-of-day term: the minute of the game day lies in {@code from} (inclusive) to {@code to} (exclusive),
     * both from 0 to 2880 counted like {@link de.splatgames.parison.world.api.situation.Situation#minute()}.
     */
    @NotNull
    public static final String TIME = "core.world/time";

    /**
     * The weekday term: the day is one of {@code weekdays}, a list of weekday keys.
     */
    @NotNull
    public static final String WEEKDAY = "core.world/weekday";

    /**
     * The period term: the season or month is one of {@code periods}, a list of period keys.
     */
    @NotNull
    public static final String PERIOD = "core.world/period";

    /**
     * The day-of-period term: the day of the season or month lies in {@code from} to {@code to}, both inclusive
     * and counted from 1.
     */
    @NotNull
    public static final String PERIOD_DAY = "core.world/period-day";

    /**
     * The flag term: the flag {@code flag}, a {@link FlagRef}, is on.
     */
    @NotNull
    public static final String FLAG = "core.world/flag";

    /**
     * The variable term: the variable {@code variable}, a {@link VariableRef}, compares to {@code value}, a
     * {@link VariableValue}, as {@code comparison} says, a {@link Comparison#wire()} name.
     */
    @NotNull
    public static final String VARIABLE = "core.world/variable";

    /**
     * The location term: the subject is at {@code location}, a {@link LocationRef}.
     */
    @NotNull
    public static final String AT = "core.world/at";

    /**
     * The parameter that opens a range.
     */
    @NotNull
    public static final String FROM_PARAM = "from";

    /**
     * The parameter that closes a range.
     */
    @NotNull
    public static final String TO_PARAM = "to";

    /**
     * The weekday term's list of weekday keys.
     */
    @NotNull
    public static final String WEEKDAYS_PARAM = "weekdays";

    /**
     * The period term's list of period keys.
     */
    @NotNull
    public static final String PERIODS_PARAM = "periods";

    /**
     * The flag term's flag.
     */
    @NotNull
    public static final String FLAG_PARAM = "flag";

    /**
     * The variable term's variable.
     */
    @NotNull
    public static final String VARIABLE_PARAM = "variable";

    /**
     * The variable term's comparison.
     */
    @NotNull
    public static final String COMPARISON_PARAM = "comparison";

    /**
     * The variable term's value.
     */
    @NotNull
    public static final String VALUE_PARAM = "value";

    /**
     * The location term's place.
     */
    @NotNull
    public static final String LOCATION_PARAM = "location";

    /**
     * Makes the JSON nodes.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Not instantiated.
     */
    private Terms() {
    }

    /**
     * Builds a time-of-day term. Minutes count from midnight of the day the game day starts on, so a day from 05:00
     * to 29:00 says 01:00 at night as {@code 25 * 60}. A window whose start lies after its end wraps around
     * midnight: {@code time(22 * 60, 2 * 60)} holds from 22:00 to 02:00 in a 00:00-24:00 day.
     *
     * @param from the first minute, 0 to 2880
     * @param to   the minute the window ends before, 0 to 2880 and not {@code from}
     * @return the term
     * @throws IllegalArgumentException if the window is empty or a minute lies outside 0 to 2880
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Condition time(final int from, final int to) {
        final int last = 2 * DayWindow.MINUTES_PER_DAY;
        if (from < 0 || from > last || to < 0 || to > last || from == to) {
            throw new IllegalArgumentException("A time window lies within 0 to 2880 and is not empty, unlike "
                    + from + ".." + to);
        }
        return term(TIME, Subject.HERE, Map.of(FROM_PARAM, NODES.numberNode(from), TO_PARAM, NODES.numberNode(to)));
    }

    /**
     * Builds a weekday term.
     *
     * @param weekdays the weekday keys, at least one
     * @return the term
     * @throws NullPointerException     if a key is {@code null}
     * @throws IllegalArgumentException if no key is given
     */
    @NotNull
    @Contract("_ -> new")
    public static Condition weekdays(@NotNull final String... weekdays) {
        return term(WEEKDAY, Subject.HERE, Map.of(WEEKDAYS_PARAM, keys(weekdays)));
    }

    /**
     * Builds a period term.
     *
     * @param periods the period keys, at least one
     * @return the term
     * @throws NullPointerException     if a key is {@code null}
     * @throws IllegalArgumentException if no key is given
     */
    @NotNull
    @Contract("_ -> new")
    public static Condition periods(@NotNull final String... periods) {
        return term(PERIOD, Subject.HERE, Map.of(PERIODS_PARAM, keys(periods)));
    }

    /**
     * Builds a day-of-period term.
     *
     * @param from the first day, from 1
     * @param to   the last day, at least {@code from}
     * @return the term
     * @throws IllegalArgumentException if the range is empty or starts before day 1
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Condition periodDays(final int from, final int to) {
        if (from < 1 || to < from) {
            throw new IllegalArgumentException("A range of days runs forward from day 1, unlike " + from + ".." + to);
        }
        return term(PERIOD_DAY, Subject.HERE, Map.of(FROM_PARAM, NODES.numberNode(from), TO_PARAM,
                NODES.numberNode(to)));
    }

    /**
     * Builds a flag term: the flag is on.
     *
     * @param flag the flag
     * @return the term
     * @throws NullPointerException if {@code flag} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Condition flag(@NotNull final FlagRef flag) {
        return term(FLAG, Subject.HERE, Map.of(FLAG_PARAM, json(FlagRef.CODEC, flag)));
    }

    /**
     * Builds a variable term.
     *
     * @param variable   the variable
     * @param comparison how it compares
     * @param value      the value it is compared with
     * @return the term
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Condition variable(@NotNull final VariableRef variable, @NotNull final Comparison comparison,
                                     @NotNull final VariableValue value) {
        final Map<String, JsonNode> params = new LinkedHashMap<>();
        params.put(VARIABLE_PARAM, json(VariableRef.CODEC, variable));
        params.put(COMPARISON_PARAM, NODES.stringNode(Objects.requireNonNull(comparison, "comparison").wire()));
        params.put(VALUE_PARAM, json(VariableValue.CODEC, value));
        return term(VARIABLE, Subject.HERE, params);
    }

    /**
     * Builds a location term: the subject is at a place.
     *
     * @param subject  who
     * @param location the place
     * @return the term
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Condition at(@NotNull final Subject subject, @NotNull final LocationRef location) {
        return term(AT, subject, Map.of(LOCATION_PARAM, json(LocationRef.CODEC, location)));
    }

    /**
     * Builds a term.
     *
     * @param id      the term's id
     * @param subject the subject
     * @param params  the parameters
     * @return the term
     */
    @NotNull
    private static Condition term(@NotNull final String id, @NotNull final Subject subject,
                                  @NotNull final Map<String, JsonNode> params) {
        return new Condition.Term(id, subject, params);
    }

    /**
     * Writes keys as a JSON array.
     *
     * @param keys the keys
     * @return the array
     */
    @NotNull
    private static ArrayNode keys(@NotNull final String[] keys) {
        if (keys.length == 0) {
            throw new IllegalArgumentException("A term names at least one key");
        }
        final ArrayNode array = NODES.arrayNode();
        List.of(keys).forEach(array::add);
        return array;
    }

    /**
     * Encodes a value with its codec.
     *
     * @param <A>   the value type
     * @param codec the codec
     * @param value the value
     * @return the JSON
     */
    @NotNull
    private static <A> JsonNode json(@NotNull final Codec<A> codec, @NotNull final A value) {
        Objects.requireNonNull(value, "value");
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result().orElseThrow();
    }
}
