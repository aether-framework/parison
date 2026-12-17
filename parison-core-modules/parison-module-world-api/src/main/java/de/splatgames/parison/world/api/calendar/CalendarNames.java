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

package de.splatgames.parison.world.api.calendar;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Shows the stock names of weekdays and seasons in a person's language without touching the names an author set.
 *
 * <p>A calendar stores one name per weekday and period. The calendars Parison and its modules start a project with
 * name them in English, so a German project would read "Monday" and "Spring" everywhere. This class tells such a
 * stock name from an author's own by comparing it with the English name that belongs to its key: a weekday keyed
 * {@code monday} or {@code mon} that is still called "Monday" shows as "Montag" in German and as "月曜日" in Japanese,
 * while a weekday the author renamed, even to "Monday" under another key, keeps its name. Nothing is rewritten in the
 * stored calendar, so renaming a day in the settings always wins.
 * {@snippet lang=java :
 * String shown = CalendarNames.weekday(new Weekday("mon", "Monday"), "de"); // "Montag"
 * String kept = CalendarNames.weekday(new Weekday("mon", "Moonday"), "de"); // "Moonday"
 * }
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CalendarNames {

    /**
     * The stock weekday names by key: English, German, Japanese.
     */
    @NotNull
    private static final Map<String, String[]> WEEKDAYS = Map.ofEntries(
            Map.entry("monday", new String[] {"Monday", "Montag", "月曜日"}),
            Map.entry("mon", new String[] {"Monday", "Montag", "月曜日"}),
            Map.entry("tuesday", new String[] {"Tuesday", "Dienstag", "火曜日"}),
            Map.entry("tue", new String[] {"Tuesday", "Dienstag", "火曜日"}),
            Map.entry("wednesday", new String[] {"Wednesday", "Mittwoch", "水曜日"}),
            Map.entry("wed", new String[] {"Wednesday", "Mittwoch", "水曜日"}),
            Map.entry("thursday", new String[] {"Thursday", "Donnerstag", "木曜日"}),
            Map.entry("thu", new String[] {"Thursday", "Donnerstag", "木曜日"}),
            Map.entry("friday", new String[] {"Friday", "Freitag", "金曜日"}),
            Map.entry("fri", new String[] {"Friday", "Freitag", "金曜日"}),
            Map.entry("saturday", new String[] {"Saturday", "Samstag", "土曜日"}),
            Map.entry("sat", new String[] {"Saturday", "Samstag", "土曜日"}),
            Map.entry("sunday", new String[] {"Sunday", "Sonntag", "日曜日"}),
            Map.entry("sun", new String[] {"Sunday", "Sonntag", "日曜日"}));

    /**
     * The stock season names by key: English, German, Japanese.
     */
    @NotNull
    private static final Map<String, String[]> SEASONS = Map.of(
            "spring", new String[] {"Spring", "Frühling", "春"},
            "summer", new String[] {"Summer", "Sommer", "夏"},
            "fall", new String[] {"Fall", "Herbst", "秋"},
            "autumn", new String[] {"Autumn", "Herbst", "秋"},
            "winter", new String[] {"Winter", "Winter", "冬"});

    /**
     * Not instantiable.
     */
    private CalendarNames() {
    }

    /**
     * Returns how a weekday reads in a language: its stock name in that language while the author has kept the
     * English stock name of its key, otherwise its own name.
     *
     * @param weekday  the weekday
     * @param language the language tag, such as {@code de} or {@code de-CH}
     * @return the name to show
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String weekday(@NotNull final Weekday weekday, @NotNull final String language) {
        Objects.requireNonNull(weekday, "weekday");
        return shown(WEEKDAYS, weekday.key(), weekday.name(), language);
    }

    /**
     * Returns how a period reads in a language: its stock name in that language while the author has kept the
     * English stock name of its key, otherwise its own name. Only seasons have stock names; months keep theirs.
     *
     * @param period   the period
     * @param language the language tag, such as {@code de} or {@code de-CH}
     * @return the name to show
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String period(@NotNull final Period period, @NotNull final String language) {
        Objects.requireNonNull(period, "period");
        return shown(SEASONS, period.key(), period.name(), language);
    }

    /**
     * Returns the stock name of a key in a language if the stored name is still the English stock name.
     *
     * @param stock    the stock names by key
     * @param key      the key
     * @param name     the stored name
     * @param language the language tag
     * @return the name to show
     */
    @NotNull
    private static String shown(@NotNull final Map<String, String[]> stock, @NotNull final String key,
                                @NotNull final String name, @NotNull final String language) {
        Objects.requireNonNull(language, "language");
        final String[] names = stock.get(key);
        if (names == null || !names[0].equals(name)) {
            return name;
        }
        final String primary = language.toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
        return switch (primary) {
            case "de" -> names[1];
            case "ja" -> names[2];
            default -> name;
        };
    }
}
