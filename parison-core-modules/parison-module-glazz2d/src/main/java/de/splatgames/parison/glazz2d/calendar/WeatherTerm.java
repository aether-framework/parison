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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.SituationInput;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The condition term {@code core.glazz2d/weather}: whether the weather is one of a few, such as "it rains or snows".
 *
 * <p>The weather is a {@linkplain #INPUT situation input}: the game decides it day by day, so the editor cannot
 * compute it from the calendar and people pick it in the time control beside the clock and the weekday instead. The
 * term reads that choice. A situation that names no weather makes the term unknown, never false. Its one parameter,
 * {@value #WEATHERS_PARAM}, lists the weathers that make it true:
 * {@snippet lang=json :
 * {"term": "core.glazz2d/weather", "subject": "here", "params": {"weathers": ["rain", "snow"]}}
 * }
 *
 * <p>The weathers are the ones the engine draws: {@code clear}, {@code overcast}, {@code rain} and {@code snow}.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see Glazz2dCalendar
 */
public final class WeatherTerm implements ConditionTerm {

    /**
     * The term's and the input's name within the module.
     */
    @NotNull
    public static final String NAME = "weather";

    /**
     * The input's id, as a situation and a variant binding name it.
     */
    @NotNull
    public static final String INPUT_ID = "core.glazz2d/" + NAME;

    /**
     * The parameter that lists the weathers that make the term true.
     */
    @NotNull
    public static final String WEATHERS_PARAM = "weathers";

    /**
     * The weathers the engine draws, in the order people pick them, each with its name in English, German and
     * Japanese.
     */
    @NotNull
    @Unmodifiable
    public static final Map<String, LocalizedText> WEATHERS = weathers();

    /**
     * The weather input of the time control; it starts at a clear sky.
     */
    @NotNull
    public static final SituationInput INPUT = new SituationInput(NAME, text("Weather", "Wetter", "天気"),
            WEATHERS, "clear");

    /**
     * Creates the term.
     */
    public WeatherTerm() {
        // Stateless.
    }

    /**
     * Returns the term's name.
     *
     * @return {@value #NAME}
     */
    @NotNull
    @Override
    public String name() {
        return NAME;
    }

    /**
     * Returns the term's title.
     *
     * @return "Weather", in English, German and Japanese
     */
    @NotNull
    @Override
    public LocalizedText title() {
        return text("Weather", "Wetter", "天気");
    }

    /**
     * Returns the one mandatory parameter: the weathers that make the term true.
     *
     * @return the schema
     */
    @NotNull
    @Override
    public FieldSchema parameters() {
        return FieldSchema.of(Field.of(WEATHERS_PARAM, text("Weathers", "Wetterlagen", "天気"),
                FieldType.flags(WEATHERS.keySet().toArray(String[]::new))).asMandatory());
    }

    /**
     * Decides whether the situation's weather is one of the listed ones.
     *
     * @param context the situation and the parameters
     * @return true if the weather is listed, false if it is not, unknown if the situation names no weather or the
     *         parameter is broken
     */
    @NotNull
    @Override
    public Verdict evaluate(@NotNull final TermContext context) {
        Objects.requireNonNull(context, "context");
        final Optional<List<String>> listed = listed(context.params());
        if (listed.isEmpty() || listed.get().isEmpty()) {
            return Verdict.unknown(text("The term names no weather", "Der Begriff nennt kein Wetter",
                    "条件に天気が指定されていません"));
        }
        final Optional<String> now = context.input(INPUT_ID);
        if (now.isEmpty()) {
            return Verdict.unknown(text("The weather is not known", "Das Wetter ist nicht bekannt",
                    "天気がわかりません"));
        }
        final LocalizedText weather = WEATHERS.getOrDefault(now.get(), LocalizedText.of(now.get()));
        final String en = names(listed.get(), "en");
        final String de = names(listed.get(), "de");
        final String ja = names(listed.get(), "ja");
        return Verdict.of(listed.get().contains(now.get()),
                text(weather.text() + " is one of " + en, name(weather, "de") + " ist eines von " + de,
                        name(weather, "ja") + "は" + ja + "のいずれかです"),
                text(weather.text() + " is not one of " + en, name(weather, "de") + " ist keines von " + de,
                        name(weather, "ja") + "は" + ja + "のいずれでもありません"));
    }

    /**
     * Finds a missing list and weathers the engine does not draw.
     *
     * @param params   the parameters
     * @param settings the world settings; the weathers do not depend on them
     * @return the faults in English, empty if none
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        Objects.requireNonNull(settings, "settings");
        final Optional<List<String>> listed = listed(Objects.requireNonNull(params, "params"));
        if (listed.isEmpty() || listed.get().isEmpty()) {
            return List.of("The term names no weather");
        }
        final List<String> problems = new ArrayList<>();
        for (final String weather : listed.get()) {
            if (!WEATHERS.containsKey(weather)) {
                problems.add("Glazz2D has no weather \"" + weather + "\"");
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Names the term.
     *
     * @return {@code WeatherTerm[core.glazz2d/weather]}
     */
    @NotNull
    @Override
    public String toString() {
        return "WeatherTerm[" + INPUT_ID + "]";
    }

    /**
     * Reads the listed weathers.
     *
     * @param params the parameters
     * @return the weathers, or empty if the parameter is missing or not an array of strings
     */
    @NotNull
    private static Optional<List<String>> listed(@NotNull final Map<String, JsonNode> params) {
        final JsonNode node = params.get(WEATHERS_PARAM);
        if (node == null || !node.isArray()) {
            return Optional.empty();
        }
        final List<String> weathers = new ArrayList<>();
        for (final JsonNode item : node.values()) {
            if (!item.isString()) {
                return Optional.empty();
            }
            weathers.add(item.asString());
        }
        return Optional.of(List.copyOf(weathers));
    }

    /**
     * Joins the names of weathers in one language.
     *
     * @param weathers the weathers' keys
     * @param language the language tag
     * @return the names, separated by commas
     */
    @NotNull
    private static String names(@NotNull final List<String> weathers, @NotNull final String language) {
        return weathers.stream().map(weather -> name(WEATHERS.getOrDefault(weather, LocalizedText.of(weather)),
                language)).collect(Collectors.joining(", "));
    }

    /**
     * Returns a text in a language, or its English text without a translation.
     *
     * @param text     the text
     * @param language the language tag
     * @return the text
     */
    @NotNull
    private static String name(@NotNull final LocalizedText text, @NotNull final String language) {
        return text.translations().getOrDefault(language, text.text());
    }

    /**
     * Lists the weathers in their order.
     *
     * @return the weathers by key
     */
    @NotNull
    @Unmodifiable
    private static Map<String, LocalizedText> weathers() {
        final Map<String, LocalizedText> weathers = new LinkedHashMap<>();
        weathers.put("clear", text("Clear", "Klar", "晴れ"));
        weathers.put("overcast", text("Overcast", "Bewölkt", "曇り"));
        weathers.put("rain", text("Rain", "Regen", "雨"));
        weathers.put("snow", text("Snow", "Schnee", "雪"));
        return Collections.unmodifiableMap(weathers);
    }

    /**
     * Makes a text in English, German and Japanese.
     *
     * @param english  the English text
     * @param german   the German text
     * @param japanese the Japanese text
     * @return the text
     */
    @NotNull
    static LocalizedText text(@NotNull final String english, @NotNull final String german,
                              @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }
}
