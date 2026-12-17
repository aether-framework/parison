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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The terms {@code core.world/weekday} and {@code core.world/period}: the situation's weekday, or its season or
 * month, is one of a list of calendar keys.
 *
 * <p>A period term in a year without periods is a fault, and a situation without a period leaves it unknown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KeyTerm extends BuiltInTerm {

    /**
     * Whether the term reads the period instead of the weekday.
     */
    private final boolean period;

    /**
     * Creates a term.
     *
     * @param period {@code true} for the period term, {@code false} for the weekday term
     */
    private KeyTerm(final boolean period) {
        super(period ? "period" : "weekday",
                period ? Texts.of("Season or month", "Jahreszeit oder Monat", "季節または月")
                        : Texts.of("Weekday", "Wochentag", "曜日"),
                FieldSchema.of(Field.of(period ? Terms.PERIODS_PARAM : Terms.WEEKDAYS_PARAM,
                        period ? Texts.of("Seasons or months", "Jahreszeiten oder Monate", "季節または月")
                                : Texts.of("Weekdays", "Wochentage", "曜日"),
                        FieldType.custom(period ? "core.world/periods" : "core.world/weekdays")).asMandatory()));
        this.period = period;
    }

    /**
     * Returns the weekday term.
     *
     * @return the term
     */
    @NotNull
    static KeyTerm weekday() {
        return new KeyTerm(false);
    }

    /**
     * Returns the period term.
     *
     * @return the term
     */
    @NotNull
    static KeyTerm period() {
        return new KeyTerm(true);
    }

    /**
     * Returns the parameter's name.
     *
     * @return {@code periods} or {@code weekdays}
     */
    @NotNull
    private String param() {
        return this.period ? Terms.PERIODS_PARAM : Terms.WEEKDAYS_PARAM;
    }

    /**
     * Finds the faults: no keys, keys the calendar does not have, a period term in a year without periods.
     *
     * @param params   the parameters
     * @param settings the world settings
     * @return the faults
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        final Optional<List<String>> keys = TermParams.keys(params, this.param());
        if (keys.isEmpty()) {
            return List.of(this.period ? "The term names no season or month" : "The term names no weekday");
        }
        if (this.period && settings.calendar().periods().isEmpty()) {
            return List.of("The calendar has no seasons or months");
        }
        final Set<String> known = this.period
                ? settings.calendar().periods().stream().map(Period::key).collect(Collectors.toSet())
                : settings.calendar().weekdays().stream().map(Weekday::key).collect(Collectors.toSet());
        final List<String> problems = new ArrayList<>();
        for (final String key : keys.get()) {
            if (!known.contains(key)) {
                problems.add("The calendar has no " + (this.period ? "season or month" : "weekday") + " \""
                        + key + "\"");
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Decides whether the situation's weekday or period is one of the keys.
     *
     * @param context the situation and the parameters
     * @return the verdict; unknown for a period term in a situation without a period
     */
    @NotNull
    @Override
    Verdict decide(@NotNull final TermContext context) {
        final List<String> keys = TermParams.keys(context.params(), this.param()).orElseThrow();
        final Optional<String> now = this.period ? context.situation().period()
                : Optional.of(context.situation().weekday());
        if (now.isEmpty()) {
            return Verdict.unknown(Texts.of("The situation has no season or month",
                    "Die Situation hat keine Jahreszeit und keinen Monat", "状況に季節も月もありません"));
        }
        final String key = now.get();
        final String list = String.join(", ", keys);
        final LocalizedText yes = Texts.of(key + " is one of " + list, key + " ist eines von " + list,
                key + " は " + list + " のいずれかです");
        final LocalizedText no = Texts.of(key + " is not one of " + list, key + " ist keines von " + list,
                key + " は " + list + " のいずれでもありません");
        return Verdict.of(keys.contains(key), yes, no);
    }
}
