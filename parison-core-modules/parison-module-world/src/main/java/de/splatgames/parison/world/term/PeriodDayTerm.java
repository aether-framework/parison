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
 * The term {@code core.world/period-day}: the day of the season or month lies between two days, both inclusive,
 * counted from 1.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PeriodDayTerm extends BuiltInTerm {

    /**
     * Creates the term.
     */
    PeriodDayTerm() {
        super("period-day", Texts.of("Day of the season or month", "Tag der Jahreszeit oder des Monats",
                "季節または月の日"), FieldSchema.of(
                Field.of(Terms.FROM_PARAM, Texts.of("From day", "Ab Tag", "開始日"), FieldType.INT)
                        .asMandatory().withBounds(1, Integer.MAX_VALUE),
                Field.of(Terms.TO_PARAM, Texts.of("To day", "Bis Tag", "終了日"), FieldType.INT)
                        .asMandatory().withBounds(1, Integer.MAX_VALUE)));
    }

    /**
     * Finds the faults: a bound missing or below 1, an end before the start, a year without periods.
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
        if (from.isEmpty() || to.isEmpty() || from.getAsInt() < 1 || to.getAsInt() < from.getAsInt()) {
            return List.of("The days need a first and a last day, from 1, the last not before the first");
        }
        if (settings.calendar().periods().isEmpty()) {
            return List.of("The calendar has no seasons or months");
        }
        return List.of();
    }

    /**
     * Decides whether the situation's day of the period lies between the days.
     *
     * @param context the situation and the parameters
     * @return the verdict; unknown in a situation without a period
     */
    @NotNull
    @Override
    Verdict decide(@NotNull final TermContext context) {
        if (context.situation().period().isEmpty()) {
            return Verdict.unknown(Texts.of("The situation has no season or month",
                    "Die Situation hat keine Jahreszeit und keinen Monat", "状況に季節も月もありません"));
        }
        final int from = TermParams.integer(context.params(), Terms.FROM_PARAM).orElseThrow();
        final int to = TermParams.integer(context.params(), Terms.TO_PARAM).orElseThrow();
        final int day = context.situation().dayOfPeriod();
        final String range = from + "-" + to;
        return Verdict.of(from <= day && day <= to,
                Texts.of("Day " + day + " is within days " + range, "Tag " + day + " liegt in den Tagen " + range,
                        day + " 日目は " + range + " 日の間です"),
                Texts.of("Day " + day + " is outside days " + range,
                        "Tag " + day + " liegt außerhalb der Tage " + range, day + " 日目は " + range + " 日の外です"));
    }
}
