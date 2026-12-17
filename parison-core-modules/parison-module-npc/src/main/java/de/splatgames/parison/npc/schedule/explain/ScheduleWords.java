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

package de.splatgames.parison.npc.schedule.explain;

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.calendar.CalendarNames;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.calendar.GameDate;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Names what a schedule talks about in the person's words: characters by their document names, places by their
 * object and map names, days by weekday and period, times as a clock and variant values by the names the world gives
 * them.
 *
 * <p>Words made {@linkplain #mentioning for a check} name other documents only through mention slots, since a
 * check sees documents its problems' readers may not: they write a slot for each character and place, keep the words
 * as a {@link Mention}, and {@link #problem} turns a message into a problem carrying the mentions its slots use.
 *
 * <p>Instances read the world, the maps and the documents they were made from; words made for a check also keep the
 * mentions they wrote and are confined to the check's thread, the others are thread-safe as far as what they read is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScheduleWords {

    /**
     * What a reader reads for a character they may not read.
     */
    @NotNull
    public static final String HIDDEN_CHARACTER = "a character you cannot see";

    /**
     * What a reader reads for a place on a map they may not read.
     */
    @NotNull
    public static final String HIDDEN_PLACE = "a place on a map you cannot see";

    /**
     * A mention slot these words write.
     */
    @NotNull
    private static final Pattern SLOT = Pattern.compile("\\{(m[0-9]+)\\}");

    /**
     * The properties an object's display name is read from, in order.
     */
    @NotNull
    private static final List<String> DISPLAY_PROPERTIES = List.of("displayName", "display_name", "title", "label");

    /**
     * An importer's building prefix on an object's name, such as {@code bld_}.
     */
    @NotNull
    private static final Pattern BUILDING_PREFIX = Pattern.compile("^(?:bld|bldg)[_\\-.\\s]+(?=\\S)",
            Pattern.CASE_INSENSITIVE);

    /**
     * The world whose calendar and flags name days and values.
     */
    @NotNull
    private final World world;

    /**
     * The maps whose objects name places.
     */
    @NotNull
    private final Maps maps;

    /**
     * The document names by document id.
     */
    @NotNull
    private final Map<String, String> names;

    /**
     * The mentions written so far by their slot keys, or {@code null} for words that write names themselves.
     */
    @Nullable
    private final Map<String, Mention> mentions;

    /**
     * The slot key of each document and words already written, so the same words reuse their slot.
     */
    @NotNull
    private final Map<List<String>, String> slots = new HashMap<>();

    /**
     * Creates the words.
     *
     * @param world    the world
     * @param maps     the maps
     * @param names    the document names by document id
     * @param mentions where to keep the mentions written, or {@code null} to write names themselves
     */
    private ScheduleWords(@NotNull final World world, @NotNull final Maps maps,
                          @NotNull final Map<String, String> names,
                          @Nullable final Map<String, Mention> mentions) {
        this.world = world;
        this.maps = maps;
        this.names = names;
        this.mentions = mentions;
    }

    /**
     * Returns the words of a project.
     *
     * @param documents the documents whose names name characters and archetypes
     * @param world     the world
     * @param maps      the maps
     * @return the words
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ScheduleWords of(@NotNull final ProjectDocuments documents, @NotNull final World world,
                                   @NotNull final Maps maps) {
        return of(documents, world, maps, null);
    }

    /**
     * Returns the words of a project for a check: characters and places are written as mention slots, never by
     * name, so a problem names them only to readers who may read them.
     *
     * @param documents the documents whose names name characters and archetypes
     * @param world     the world
     * @param maps      the maps
     * @return the words
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ScheduleWords mentioning(@NotNull final ProjectDocuments documents, @NotNull final World world,
                                           @NotNull final Maps maps) {
        return of(documents, world, maps, new LinkedHashMap<>());
    }

    /**
     * Returns the words of a project.
     *
     * @param documents the documents whose names name characters and archetypes
     * @param world     the world
     * @param maps      the maps
     * @param mentions  where to keep the mentions written, or {@code null} to write names themselves
     * @return the words
     * @throws NullPointerException if an argument other than {@code mentions} is {@code null}
     */
    @NotNull
    private static ScheduleWords of(@NotNull final ProjectDocuments documents, @NotNull final World world,
                                    @NotNull final Maps maps, @Nullable final Map<String, Mention> mentions) {
        final Map<String, String> names = new HashMap<>();
        for (final ProjectDocument<?> document : documents.documents(NpcApi.CHARACTER)) {
            names.putIfAbsent(document.id(), document.name());
        }
        for (final ProjectDocument<?> document : documents.documents(NpcApi.ARCHETYPE)) {
            names.putIfAbsent(document.id(), document.name());
        }
        return new ScheduleWords(Objects.requireNonNull(world, "world"), Objects.requireNonNull(maps, "maps"), names,
                mentions);
    }

    /**
     * Returns words that belong to another document: the words themselves, or for a check a mention slot that shows
     * them only to readers who may read the document.
     *
     * @param document the document the words belong to
     * @param text     the words, in English
     * @param hidden   what a reader who may not read the document reads instead
     * @return the words, or the slot
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Words mention(@NotNull final DocumentRef document, @NotNull final String text,
                         @NotNull final String hidden) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(hidden, "hidden");
        if (this.mentions == null) {
            return Words.same(Objects.requireNonNull(text, "text"));
        }
        final String shown = clip(text);
        final String key = this.slots.computeIfAbsent(List.of(document.id(), shown), slot -> {
            final String made = "m" + this.mentions.size();
            this.mentions.put(made, Mention.of(made, document, shown, hidden));
            return made;
        });
        return Words.same("{" + key + "}");
    }

    /**
     * Returns a problem whose message may hold mention slots these words wrote: the message is shortened to fit,
     * and the problem carries the mentions of the slots it still holds. Slots beyond
     * {@value Problem#MAX_MENTIONS} are written with their hidden words.
     *
     * @param code     the problem's code
     * @param severity its severity
     * @param message  its message, in English
     * @param place    where it lies
     * @return the problem
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the code or the message breaks the rules of a problem
     */
    @NotNull
    public Problem problem(@NotNull final String code, @NotNull final Severity severity,
                           @NotNull final String message, @NotNull final Place place) {
        return this.problem(code, severity, List.of(Map.entry("en", Objects.requireNonNull(message, "message"))),
                place);
    }

    /**
     * Returns a problem in English, German and Japanese whose messages may hold mention slots these words wrote;
     * each reader reads the message of their language. Every message is shortened to fit, and the problem carries
     * the mentions whose slots all three still hold; any other slot, and slots beyond
     * {@value Problem#MAX_MENTIONS}, are written with their hidden words.
     *
     * @param code     the problem's code
     * @param severity its severity
     * @param message  its message in the three languages
     * @param place    where it lies
     * @return the problem
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the code or a message breaks the rules of a problem
     */
    @NotNull
    public Problem problem(@NotNull final String code, @NotNull final Severity severity,
                           @NotNull final Words message, @NotNull final Place place) {
        Objects.requireNonNull(message, "message");
        return this.problem(code, severity, List.of(Map.entry("en", message.en()), Map.entry("de", message.de()),
                Map.entry("ja", message.ja())), place);
    }

    /**
     * Returns a problem from its messages by language, the English one first.
     *
     * @param code     the problem's code
     * @param severity its severity
     * @param messages the messages by language tag, English first
     * @param place    where it lies
     * @return the problem
     */
    @NotNull
    private Problem problem(@NotNull final String code, @NotNull final Severity severity,
                            @NotNull final List<Map.Entry<String, String>> messages, @NotNull final Place place) {
        if (this.mentions == null) {
            Problem problem = new Problem(code, severity, fit(messages.get(0).getValue()), place, List.of());
            for (final Map.Entry<String, String> message : messages.subList(1, messages.size())) {
                problem = problem.translated(message.getKey(), fit(message.getValue()));
            }
            return problem;
        }
        final Map<String, Mention> used = new LinkedHashMap<>();
        for (final Map.Entry<String, String> message : messages) {
            final Matcher slot = SLOT.matcher(message.getValue());
            while (slot.find()) {
                final Mention mention = this.mentions.get(slot.group(1));
                if (mention != null && (used.containsKey(mention.key()) || used.size() < Problem.MAX_MENTIONS)) {
                    used.put(mention.key(), mention);
                }
            }
        }
        // A shortened message may lose a slot another language keeps; such a mention is written out everywhere.
        Set<String> kept = new HashSet<>(used.keySet());
        List<String> fitted;
        while (true) {
            final Set<String> keep = kept;
            fitted = messages.stream().map(message -> fit(this.hide(message.getValue(), keep))).toList();
            final List<String> written = fitted;
            final Set<String> present = keep.stream()
                    .filter(key -> written.stream().allMatch(text -> text.contains("{" + key + "}")))
                    .collect(Collectors.toSet());
            if (present.equals(keep)) {
                break;
            }
            kept = present;
        }
        final Set<String> slots = kept;
        Problem problem = new Problem(code, severity, fitted.get(0), place, List.of(), List.of());
        for (int index = 1; index < messages.size(); index++) {
            problem = problem.translated(messages.get(index).getKey(), fitted.get(index));
        }
        for (final Mention mention : used.values()) {
            if (slots.contains(mention.key())) {
                problem = problem.mentioning(mention);
            }
        }
        return problem;
    }

    /**
     * Writes the slots of a message whose mentions are not kept with the mentions' hidden words.
     *
     * @param message the message
     * @param kept    the keys of the mentions whose slots stay
     * @return the message
     */
    @NotNull
    private String hide(@NotNull final String message, @NotNull final Set<String> kept) {
        final Map<String, Mention> written = Objects.requireNonNull(this.mentions);
        final StringBuilder out = new StringBuilder();
        final Matcher slot = SLOT.matcher(message);
        while (slot.find()) {
            final Mention mention = written.get(slot.group(1));
            final String replacement = mention == null || kept.contains(mention.key()) ? slot.group()
                    : Objects.requireNonNull(mention.hidden());
            slot.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        slot.appendTail(out);
        return out.toString();
    }

    /**
     * Fits a message into a problem: at most {@value Problem#MAX_MESSAGE_LENGTH} characters.
     *
     * @param message the message
     * @return the message, shortened with an ellipsis if needed
     */
    @NotNull
    @Contract(pure = true)
    public static String fit(@NotNull final String message) {
        return message.length() <= Problem.MAX_MESSAGE_LENGTH ? message
                : message.substring(0, Problem.MAX_MESSAGE_LENGTH - 1) + "…";
    }

    /**
     * Shortens words to the most a mention holds.
     *
     * @param text the words
     * @return the words, shortened with an ellipsis if needed
     */
    @NotNull
    @Contract(pure = true)
    private static String clip(@NotNull final String text) {
        return text.length() <= Mention.MAX_TEXT_LENGTH ? text : text.substring(0, Mention.MAX_TEXT_LENGTH - 1) + "…";
    }

    /**
     * Returns a character's or archetype's name.
     *
     * @param id the document id
     * @return its document name, or a placeholder if the document is unknown
     */
    @NotNull
    public Words character(@NotNull final String id) {
        final String name = this.names.get(Objects.requireNonNull(id, "id"));
        return name == null ? new Words("a character that no longer exists", "eine Figur, die es nicht mehr gibt",
                "存在しないキャラクター") : this.mention(DocumentRef.of(id), "'" + name + "'", HIDDEN_CHARACTER);
    }

    /**
     * Returns a place's name: its object's name as people read it and its map's name, such as {@code House 2 (Town)}.
     * The words are the same in every language but for a place whose object has no name, which is named by its cell,
     * such as {@code cell 3,4 (Town)}. An object that is no longer a place is named the same way: it is still there.
     *
     * <p>The German words stand after a preposition with the dative, as in "bei Zelle 3,4 (Town)": that is the only
     * place a sentence has for them.
     *
     * @param ref the place
     * @return the words
     */
    @NotNull
    public Words place(@NotNull final LocationRef ref) {
        final Optional<Location> location = this.maps.object(Objects.requireNonNull(ref, "ref"));
        if (location.isEmpty()) {
            return new Words("a place that no longer exists", "einem nicht mehr vorhandenen Ort", "存在しない場所");
        }
        final String object = nameOf(location.get().object());
        final String map = location.get().mapName().strip();
        if (object.isEmpty()) {
            final String cell = location.get().cell().x() + "," + location.get().cell().y();
            final Words at = this.mention(ref.map(), cell + " (" + map + ")", HIDDEN_PLACE);
            return new Words("cell " + at.en(), "Zelle " + at.de(), "セル " + at.ja());
        }
        return this.mention(ref.map(), object + " (" + map + ")", HIDDEN_PLACE);
    }

    /**
     * Returns the name people read for a map object, the way the place picker shows it: the value of its first
     * non-blank display property ({@code displayName}, {@code display_name}, {@code title} or {@code label}), else
     * its stored name made readable without an importer's building prefix, so {@code bld_house_2} reads
     * {@code House 2}.
     *
     * @param object the object
     * @return the name, empty for an object without any
     */
    @NotNull
    static String nameOf(@NotNull final MapObject object) {
        for (final String key : DISPLAY_PROPERTIES) {
            for (final Property property : object.properties()) {
                if (property.name().equals(key) && !property.value().isBlank()) {
                    return property.value().strip();
                }
            }
        }
        final String name = object.name().strip();
        return name.isEmpty() ? "" : humanize(BUILDING_PREFIX.matcher(name).replaceFirst(""));
    }

    /**
     * Makes a stored name readable: words split at case changes, underscores and hyphens, the first letter capital.
     *
     * @param name the name
     * @return the readable name, the name itself if it holds no words
     */
    @NotNull
    private static String humanize(@NotNull final String name) {
        final String words = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replaceAll("[_-]+", " ")
                .replaceAll("\\s+", " ").strip();
        return words.isEmpty() ? name : words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }

    /**
     * Returns a game day: its number, weekday and period.
     *
     * <p>Days are counted from one, as the world clock shows them, while the game counts them from zero.
     *
     * @param day the game day, counted from zero
     * @return the words, such as "day 13 (Monday, Winter)" for day 12
     */
    @NotNull
    public Words day(final long day) {
        final Calendar calendar = this.world.settings().calendar();
        final GameDate date = calendar.date(day);
        final Words weekday = this.weekday(date.weekday());
        final Words when = date.period().map(key -> {
            final Words period = this.period(key);
            return new Words(weekday.en() + ", " + period.en(), weekday.de() + ", " + period.de(),
                    weekday.ja() + "、" + period.ja());
        }).orElse(weekday);
        final long shown = day + 1;
        return new Words("day " + shown + " (" + when.en() + ")", "Tag " + shown + " (" + when.de() + ")",
                shown + "日目（" + when.ja() + "）");
    }

    /**
     * Returns a minute of a game day as a clock time; a minute past midnight reads as the next morning's time.
     *
     * @param minute the minute on the day's axis, 0 to 2879
     * @return the words, such as "08:05"
     */
    @NotNull
    @Contract(pure = true)
    public static Words clock(final int minute) {
        final int time = Math.floorMod(minute, DayWindow.MINUTES_PER_DAY);
        return Words.same(String.format("%02d:%02d", time / 60, time % 60));
    }

    /**
     * Returns variant values by the names the world gives them: a period's or weekday's name, a flag's key with on
     * or off, the dimension made readable with its value otherwise.
     *
     * @param values the values
     * @return the words, such as "Winter, Weather: rain"; "ordinary conditions" for no values, in German as they
     *         stand after "mit" and "unter"
     */
    @NotNull
    public Words values(@NotNull final VariantValues values) {
        return this.values(values, true);
    }

    /**
     * Returns the variant values a day's date does not already name: those the world reads from the period or the
     * weekday are left out.
     *
     * @param values the values
     * @return the words, empty if every value comes from the date
     */
    @NotNull
    public Optional<Words> valuesBesidesDate(@NotNull final VariantValues values) {
        final Words words = this.values(values, false);
        return words.en().isEmpty() ? Optional.empty() : Optional.of(words);
    }

    /**
     * Returns variant values by the names the world gives them.
     *
     * @param values the values
     * @param dated  whether values read from the period or the weekday are named
     * @return the words; "ordinary conditions" for no values at all, empty if every value is left out
     */
    @NotNull
    private Words values(@NotNull final VariantValues values, final boolean dated) {
        if (values.values().isEmpty()) {
            return new Words("ordinary conditions", "gewöhnlichen Bedingungen", "通常の条件");
        }
        final List<Words> parts = new ArrayList<>();
        values.values().forEach((dimension, value) -> {
            final Optional<VariantSource> source = this.binding(dimension).map(VariantBinding::source);
            if (dated || source.filter(from -> from == VariantSource.PERIOD || from == VariantSource.WEEKDAY)
                    .isEmpty()) {
                parts.add(this.value(dimension, value));
            }
        });
        return Words.join(parts);
    }

    /**
     * Returns the world's binding of a variant dimension.
     *
     * @param dimension the dimension
     * @return the binding, empty if the world binds the dimension to nothing
     */
    @NotNull
    private Optional<VariantBinding> binding(@NotNull final String dimension) {
        return this.world.settings().bindings().stream()
                .filter(candidate -> candidate.dimension().equals(dimension)).findFirst();
    }

    /**
     * Returns one variant value by its name.
     *
     * @param dimension the dimension
     * @param value     the value
     * @return the words
     */
    @NotNull
    private Words value(@NotNull final String dimension, @NotNull final String value) {
        final Optional<VariantBinding> binding = this.binding(dimension);
        if (binding.isEmpty()) {
            return Words.same(humanize(dimension) + ": " + value);
        }
        return switch (binding.get().source()) {
            case PERIOD -> this.period(value);
            case WEEKDAY -> this.weekday(value);
            case FLAG -> {
                final String flag = binding.get().name().flatMap(this.world.settings()::flag)
                        .map(FlagDeclaration::key).orElse(dimension);
                yield "on".equals(value) ? new Words(flag + " is on", flag + " ist an", flag + "がオン")
                        : new Words(flag + " is off", flag + " ist aus", flag + "がオフ");
            }
            case INPUT -> Words.same(humanize(dimension) + ": " + value);
        };
    }

    /**
     * Returns a period's name in each language: a stock season name reads in the language, a name the author set
     * stays as it is.
     *
     * @param key the period's key
     * @return its name, or the key if the calendar has no such period
     */
    @NotNull
    private Words period(@NotNull final String key) {
        return this.world.settings().calendar().periods().stream().filter(p -> p.key().equals(key)).findFirst()
                .map(p -> new Words(CalendarNames.period(p, "en"), CalendarNames.period(p, "de"),
                        CalendarNames.period(p, "ja")))
                .orElse(Words.same(key));
    }

    /**
     * Returns a weekday's name in each language: a stock weekday name reads in the language, a name the author set
     * stays as it is.
     *
     * @param key the weekday's key
     * @return its name, or the key if the calendar has no such weekday
     */
    @NotNull
    private Words weekday(@NotNull final String key) {
        return this.world.settings().calendar().weekdays().stream().filter(w -> w.key().equals(key)).findFirst()
                .map(w -> new Words(CalendarNames.weekday(w, "en"), CalendarNames.weekday(w, "de"),
                        CalendarNames.weekday(w, "ja")))
                .orElse(Words.same(key));
    }
}
