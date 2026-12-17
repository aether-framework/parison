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

package de.splatgames.parison.world.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.calendar.Period;
import de.splatgames.parison.world.api.calendar.PeriodKind;
import de.splatgames.parison.world.api.calendar.Weekday;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.declaration.VariableType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.SituationInput;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WorldServiceTest {

    private static final ModuleId WEATHER = ModuleId.of("acme.weather");
    private static final String FESTIVAL = StableIds.next();
    private static final String GOLD = StableIds.next();
    private static final ServiceRef<BooleanSupplier> SHOP = ServiceRef.of(ModuleId.of("acme.shops"), "shop", 1,
            BooleanSupplier.class);

    private static final Calendar SEASONS = new Calendar(DayWindow.WHOLE_DAY,
            List.of(new Weekday("sun", "Sun"), new Weekday("moon", "Moon")), PeriodKind.SEASONS,
            List.of(new Period("spring", "Spring", 2), new Period("autumn", "Autumn", 2)));

    /**
     * A term that rains when the weather input says so.
     */
    private record Raining() implements ConditionTerm {

        /**
         * Names the term.
         *
         * @return the answer
         */
        @NotNull
        @Override
        public String name() {
            return "raining";
        }

        /**
         * Titles the term.
         *
         * @return the answer
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of("It rains");
        }

        /**
         * Decides the term.
         *
         * @param context the context
         * @return the answer
         */
        @NotNull
        @Override
        public Verdict evaluate(@NotNull final TermContext context) {
            return context.input("acme.weather/weather")
                    .map(weather -> Verdict.of("rain".equals(weather), LocalizedText.of("rain"),
                            LocalizedText.of("dry")))
                    .orElseGet(() -> Verdict.unknown(LocalizedText.of("no weather")));
        }
    }

    /**
     * A term that breaks.
     */
    private record Broken() implements ConditionTerm {

        /**
         * Names the term.
         *
         * @return the answer
         */
        @NotNull
        @Override
        public String name() {
            return "broken";
        }

        /**
         * Titles the term.
         *
         * @return the answer
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of("Broken");
        }

        /**
         * Decides the term.
         *
         * @param context the context
         * @return the answer
         */
        @NotNull
        @Override
        public Verdict evaluate(@NotNull final TermContext context) {
            throw new IllegalStateException("broken on purpose");
        }
    }

    /**
     * A term that asks another module's service whether the shop is open.
     */
    private record ShopOpen() implements ConditionTerm {

        /**
         * Names the term.
         * @return the answer
         */
        @NotNull
        @Override
        public String name() {
            return "shopopen";
        }

        /**
         * Titles the term.
         * @return the answer
         */
        @NotNull
        @Override
        public LocalizedText title() {
            return LocalizedText.of("The shop is open");
        }

        /**
         * Decides the term by the shop service, unknown without it.
         * @param context the context
         * @return the answer
         */
        @NotNull
        @Override
        public Verdict evaluate(@NotNull final TermContext context) {
            return context.services().find(SHOP)
                    .map(shop -> Verdict.of(shop.getAsBoolean(), LocalizedText.of("open"),
                            LocalizedText.of("closed")))
                    .orElseGet(() -> Verdict.unknown(LocalizedText.of("no shop")));
        }
    }

    @NotNull
    private static SituationInput weather() {
        final Map<String, LocalizedText> choices = new LinkedHashMap<>();
        choices.put("sun", LocalizedText.of("Sun"));
        choices.put("rain", LocalizedText.of("Rain"));
        return new SituationInput("weather", LocalizedText.of("Weather"), choices, "sun");
    }

    @NotNull
    private static Extensions contributions() {
        return Extensions.from(List.of(
                Contributed.of(WorldApi.CONDITION_TERMS, WEATHER, new Raining()),
                Contributed.of(WorldApi.CONDITION_TERMS, WEATHER, new Broken()),
                Contributed.of(WorldApi.SITUATION_INPUTS, WEATHER, weather()),
                Contributed.of(WorldApi.CALENDAR_PRESETS, WEATHER, new CalendarPreset("farming",
                        LocalizedText.of("Farming year"), SEASONS))));
    }

    @NotNull
    private static WorldSettings settings() {
        return new WorldSettings(SEASONS,
                List.of(new FlagDeclaration(FESTIVAL, "festival", "The festival runs", true)),
                List.of(new VariableDeclaration(GOLD, "gold", VariableType.INTEGER, "Gold",
                        new VariableValue.IntegerValue(7))),
                List.of(new VariantBinding("season", VariantSource.PERIOD, Optional.empty()),
                        new VariantBinding("day", VariantSource.WEEKDAY, Optional.empty()),
                        new VariantBinding("weather", VariantSource.INPUT, Optional.of("acme.weather/weather")),
                        new VariantBinding("fest", VariantSource.FLAG, Optional.of(FESTIVAL))));
    }

    @Test
    @DisplayName("a situation carries the date, the start values and the initial choice of every input")
    void situations() {
        final WorldService world = WorldService.of(settings(), contributions());

        final Situation situation = world.situation(new GameTime(2, 600));

        assertThat(situation.minute()).isEqualTo(600);
        assertThat(situation.weekday()).isEqualTo("sun");
        assertThat(situation.period()).contains("autumn");
        assertThat(situation.dayOfPeriod()).isEqualTo(1);
        assertThat(situation.flags()).containsEntry(FESTIVAL, true);
        assertThat(situation.variables()).containsEntry(GOLD, new VariableValue.IntegerValue(7));
        assertThat(situation.inputs()).containsEntry("acme.weather/weather", "sun");
        assertThat(world.start()).isEqualTo(world.situation(new GameTime(0, 0)));
    }

    @Test
    @DisplayName("terms, inputs and presets are offered under their contributor, the plain calendar first")
    void contributionsAreOffered() {
        final WorldService world = WorldService.of(settings(), contributions());

        assertThat(world.terms()).containsKeys("core.world/time", "core.world/weekday", "core.world/period",
                "core.world/period-day", "core.world/flag", "core.world/variable", "core.world/at",
                "acme.weather/raining", "acme.weather/broken");
        assertThat(world.inputs()).containsOnlyKeys("acme.weather/weather");
        assertThat(world.presets()).extracting(CalendarPreset::name).containsExactly("plain", "farming");
        assertThat(world.presets().getFirst().calendar()).isEqualTo(Calendar.PLAIN);
        assertThat(WorldService.of(WorldSettings.EMPTY, Extensions.none()).presets()).containsExactly(
                WorldService.PLAIN);
    }

    @Test
    @DisplayName("a contributed term decides by the situation's inputs; a broken one is unknown, never thrown")
    void contributedTerms() {
        final WorldService world = WorldService.of(settings(), contributions());
        final Situation start = world.start();
        final Map<String, String> rain = Map.of("acme.weather/weather", "rain");
        final Situation rainy = new Situation(start.minute(), start.weekday(), start.period(), start.dayOfPeriod(),
                start.flags(), start.variables(), rain);
        final Condition raining = new Condition.Term("acme.weather/raining", Subject.HERE, Map.of());

        assertThat(world.test(raining, start, ConditionScope.EMPTY)).isEqualTo(Truth.FALSE);
        assertThat(world.test(raining, rainy, ConditionScope.EMPTY)).isEqualTo(Truth.TRUE);
        final Explanation broken = world.evaluate(new Condition.Term("acme.weather/broken", Subject.HERE, Map.of()),
                start, ConditionScope.EMPTY);
        assertThat(broken.truth()).isEqualTo(Truth.UNKNOWN);
        assertThat(broken.reason().text()).isNotBlank();
        assertThat(WorldService.of(settings(), Extensions.none()).test(raining, start, ConditionScope.EMPTY))
                .isEqualTo(Truth.UNKNOWN);
    }

    @Test
    @DisplayName("a contributed term reads project data through the services of the call that opened the world")
    void termsReadServices() {
        final Extensions terms = Extensions.from(List.of(Contributed.of(WorldApi.CONDITION_TERMS, WEATHER,
                new ShopOpen())));
        final ServiceCall call = ServiceCall.of("project-1", new ServiceCaller("person-1", WEATHER),
                ProjectDocuments.of(List.of()), terms);
        final Services open = Services.of(call, List.of(ServiceDefinition.of(SHOP, "1.0", ignored -> () -> true)));
        final Condition shopOpen = new Condition.Term("acme.weather/shopopen", Subject.HERE, Map.of());

        final WorldService served = WorldService.open(call.withServices(open));
        assertThat(served.test(shopOpen, served.start(), ConditionScope.EMPTY)).isEqualTo(Truth.TRUE);
        final WorldService bare = WorldService.open(call);
        assertThat(bare.evaluate(shopOpen, bare.start(), ConditionScope.EMPTY).truth())
                .as("without the service the term is unknown, never false").isEqualTo(Truth.UNKNOWN);
        final TermContext direct = TermContext.of(served.start(), WorldSettings.EMPTY, Subject.HERE, Map.of(),
                ConditionScope.EMPTY, open);
        assertThat(new ShopOpen().evaluate(direct).truth()).isEqualTo(Truth.TRUE);
        assertThat(TermContext.of(served.start(), WorldSettings.EMPTY, Subject.HERE, Map.of(),
                ConditionScope.EMPTY).services().find(SHOP)).isEmpty();
    }

    @Test
    @DisplayName("variant values follow the bindings: season, weekday, input choice and flag on or off")
    void variantValues() {
        final WorldService world = WorldService.of(settings(), contributions());

        assertThat(world.variantValues(world.situation(new GameTime(0, 0)))).isEqualTo(VariantValues.of(Map.of(
                "season", "spring", "day", "sun", "weather", "sun", "fest", "on")));
        final Situation start = world.start();
        final Situation quiet = new Situation(start.minute(), start.weekday(), start.period(), start.dayOfPeriod(),
                Map.of(FESTIVAL, false), start.variables(), Map.of());
        assertThat(world.variantValues(quiet).values()).containsEntry("fest", "off").doesNotContainKey("weather");
        assertThat(WorldService.of(WorldSettings.EMPTY, Extensions.none()).variantValues(start))
                .isEqualTo(VariantValues.BASE);
    }
}
