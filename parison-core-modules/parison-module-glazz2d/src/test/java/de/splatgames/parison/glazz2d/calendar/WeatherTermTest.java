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
package de.splatgames.parison.glazz2d.calendar;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests the weather term and the weather input against a model: the term holds exactly when the situation's weather
 * is one it lists, and is unknown when either side is missing.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class WeatherTermTest {

    /**
     * The checks of one seed.
     */
    private static final int ROUNDS = 200;

    /**
     * The term under test.
     */
    @NotNull
    private static final WeatherTerm TERM = new WeatherTerm();

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the term holds exactly when the weather is listed and is unknown without a weather or a list")
    void model(final long seed) {
        final Random random = new Random(seed);
        final List<String> weathers = List.copyOf(WeatherTerm.WEATHERS.keySet());
        for (int round = 0; round < ROUNDS; round++) {
            final List<String> listed = new ArrayList<>();
            for (final String weather : weathers) {
                if (random.nextBoolean()) {
                    listed.add(weather);
                }
            }
            final boolean withList = random.nextInt(8) != 0;
            final Optional<String> current = random.nextInt(6) == 0 ? Optional.empty()
                    : Optional.of(weathers.get(random.nextInt(weathers.size())));

            final Verdict verdict = TERM.evaluate(context(current, withList ? Optional.of(listed) : Optional.empty()));

            final Truth expected = !withList || listed.isEmpty() || current.isEmpty() ? Truth.UNKNOWN
                    : Truth.of(listed.contains(current.get()));
            assertThat(verdict.truth()).as("seed %d round %d: %s in %s", seed, round, current, listed)
                    .isEqualTo(expected);
            assertThat(verdict.reason().translations()).containsKeys("de", "ja");
        }
    }

    @Test
    @DisplayName("the input offers the four weathers of the engine, starts clear and is read by the term")
    void input() {
        assertThat(WeatherTerm.INPUT.choices()).containsOnlyKeys("clear", "overcast", "rain", "snow");
        assertThat(WeatherTerm.INPUT.initial()).isEqualTo("clear");
        assertThat(WeatherTerm.INPUT_ID).isEqualTo("core.glazz2d/" + WeatherTerm.INPUT.name());
        assertThat(WeatherTerm.INPUT.choices().values())
                .allSatisfy(text -> assertThat(text.translations()).containsKeys("de", "ja"));
        assertThat(TERM.title().translations()).containsEntry("de", "Wetter").containsEntry("ja", "天気");
    }

    @Test
    @DisplayName("a weather the engine does not know and a missing list are each one problem")
    void problems() {
        final ArrayNode list = JsonNodeFactory.instance.arrayNode().add("rain").add("hail").add("snow");

        assertThat(TERM.problems(Map.of(WeatherTerm.WEATHERS_PARAM, list), WorldSettings.EMPTY))
                .singleElement().asString().contains("hail");
        assertThat(TERM.problems(Map.of(), WorldSettings.EMPTY)).hasSize(1);
        assertThat(TERM.problems(Map.of(WeatherTerm.WEATHERS_PARAM,
                JsonNodeFactory.instance.arrayNode().add("rain")), WorldSettings.EMPTY)).isEmpty();
    }

    /**
     * Makes a context of a situation with or without a weather and of the term's parameters.
     *
     * @param weather the current weather, or empty if the situation names none
     * @param listed  the weathers the term lists, or empty for no parameter
     * @return the context
     */
    @NotNull
    private static TermContext context(@NotNull final Optional<String> weather,
                                       @NotNull final Optional<List<String>> listed) {
        final Situation situation = new Situation(720, "mon", Optional.of("spring"), 1, Map.of(), Map.of(),
                weather.map(value -> Map.of(WeatherTerm.INPUT_ID, value)).orElse(Map.of()));
        final Map<String, JsonNode> params = listed.map(values -> {
            final ArrayNode array = JsonNodeFactory.instance.arrayNode();
            values.forEach(array::add);
            return Map.<String, JsonNode>of(WeatherTerm.WEATHERS_PARAM, array);
        }).orElse(Map.of());
        return TermContext.of(situation, WorldSettings.EMPTY, Subject.HERE, params, ConditionScope.EMPTY);
    }
}
