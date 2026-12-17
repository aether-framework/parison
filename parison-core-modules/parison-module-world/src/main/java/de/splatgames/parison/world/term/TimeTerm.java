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

import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The term {@code core.world/time}: the time of day lies in a window, from inclusive to exclusive, in minutes after
 * the midnight the game day starts on.
 *
 * <p>A window whose start lies after its end wraps around midnight: {@code 22:00-02:00} of a 00:00-24:00 day holds
 * late in the evening and early in the morning of the same game day. In a day that runs from 05:00 to 29:00 the same
 * night is written {@code 22:00-26:00}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TimeTerm extends BuiltInTerm {

    /**
     * The largest minute a window names, the end of the latest possible game day.
     */
    private static final int LAST = 2 * DayWindow.MINUTES_PER_DAY;

    /**
     * Creates the term.
     */
    TimeTerm() {
        super("time", Texts.of("Time of day", "Tageszeit", "時刻"), FieldSchema.of(
                Field.of(Terms.FROM_PARAM, Texts.of("From", "Von", "開始"), FieldType.INT)
                        .asMandatory().withBounds(0, LAST),
                Field.of(Terms.TO_PARAM, Texts.of("To", "Bis", "終了"), FieldType.INT)
                        .asMandatory().withBounds(0, LAST)));
    }

    /**
     * Tells whether a minute lies in a window.
     *
     * @param from   the window's start, inclusive
     * @param to     the window's end, exclusive
     * @param minute the minute
     * @return whether the window holds the minute, around midnight if it wraps
     */
    static boolean holds(final int from, final int to, final int minute) {
        return from <= to ? from <= minute && minute < to : minute >= from || minute < to;
    }

    /**
     * Finds the faults of the window: a bound missing or out of range, an empty window, a window outside the game
     * day.
     *
     * @param params   the parameters
     * @param settings the world settings
     * @return the faults
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        final OptionalInt from = TermParams.integer(params, Terms.FROM_PARAM);
        final OptionalInt to = TermParams.integer(params, Terms.TO_PARAM);
        if (from.isEmpty() || to.isEmpty()) {
            return List.of("The time window needs a start and an end in whole minutes");
        }
        final int start = from.getAsInt();
        final int end = to.getAsInt();
        if (start < 0 || start > LAST || end < 0 || end > LAST) {
            return List.of("The time window lies from 00:00 to 48:00, unlike " + start + " to " + end);
        }
        if (start == end) {
            return List.of("The time window " + Texts.clock(start) + "-" + Texts.clock(end) + " is empty");
        }
        final DayWindow day = settings.calendar().day();
        final boolean meets = start < end ? start < day.end() && end > day.start()
                : start < day.end() || end > day.start();
        if (!meets) {
            return List.of("The time window " + Texts.clock(start) + "-" + Texts.clock(end)
                    + " lies outside the game day " + Texts.clock(day.start()) + "-" + Texts.clock(day.end()));
        }
        return List.of();
    }

    /**
     * Decides whether the situation's minute lies in the window.
     *
     * @param context the situation and the parameters
     * @return the verdict
     */
    @NotNull
    @Override
    Verdict decide(@NotNull final TermContext context) {
        final int from = TermParams.integer(context.params(), Terms.FROM_PARAM).orElseThrow();
        final int to = TermParams.integer(context.params(), Terms.TO_PARAM).orElseThrow();
        final int minute = context.situation().minute();
        final String now = Texts.clock(minute);
        final String window = Texts.clock(from) + "-" + Texts.clock(to);
        return Verdict.of(holds(from, to, minute),
                Texts.of(now + " is within " + window, now + " liegt in " + window, now + " は " + window + " の間です"),
                Texts.of(now + " is outside " + window, now + " liegt außerhalb von " + window,
                        now + " は " + window + " の外です"));
    }
}
