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

package de.splatgames.parison.translation.agent;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import org.jetbrains.annotations.NotNull;

/**
 * Makes random translation tables for seeded tests: random languages, strings with every state a text can have,
 * earlier source texts, notes, speakers, length limits and fields this version does not know.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RandomTables {

    /**
     * The languages a random table picks from.
     */
    @NotNull
    static final List<String> LANGUAGES = List.of("en", "de", "ja", "fr", "pt-BR");

    /**
     * The words random texts are made of, with placeholders, markup, joiners and punctuation.
     */
    @NotNull
    private static final List<String> WORDS = List.of("Schwert", "Klinge", "剣", "スタート", "Fire!", "{name}",
            "<b>", "</b>", "Mira", "Sonnenbach", "é", "‍", "\"quoted\"", "a,b", "line\nbreak", "...",
            "Ünïcödé", "😀", "x");

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private RandomTables() {
    }

    /**
     * Makes a random table.
     *
     * @param random the source of randomness
     * @return a valid table with two to five languages and one to ten strings
     */
    @NotNull
    static TranslationTable table(@NotNull final Random random) {
        final List<String> pool = new ArrayList<>(LANGUAGES);
        Collections.shuffle(pool, random);
        final List<String> locales = List.copyOf(pool.subList(0, 2 + random.nextInt(LANGUAGES.size() - 1)));
        final String source = locales.getFirst();
        final List<TranslationTable.Entry> entries = new ArrayList<>();
        final int count = 1 + random.nextInt(10);
        for (int index = 0; index < count; index++) {
            entries.add(entry(random, index, locales, source));
        }
        return new TranslationTable(source, locales, entries, random.nextBoolean(), Map.of());
    }

    /**
     * Returns the stable id of the n-th random entry.
     *
     * @param index the entry's number
     * @return a valid stable id
     */
    @NotNull
    static String id(final int index) {
        return String.format("019a0000-0000-7000-8000-%012x", index + 1);
    }

    /**
     * Makes a random text of one to four words.
     *
     * @param random the source of randomness
     * @return a text that is not blank
     */
    @NotNull
    static String text(@NotNull final Random random) {
        final StringBuilder text = new StringBuilder(WORDS.get(random.nextInt(WORDS.size())));
        final int more = random.nextInt(4);
        for (int index = 0; index < more; index++) {
            text.append(' ').append(WORDS.get(random.nextInt(WORDS.size())));
        }
        return text.toString();
    }

    /**
     * Makes a random entry.
     *
     * @param random  the source of randomness
     * @param index   the entry's number
     * @param locales the table's languages
     * @param source  the source language
     * @return the entry
     */
    @NotNull
    private static TranslationTable.Entry entry(@NotNull final Random random,
                                                final int index,
                                                @NotNull final List<String> locales,
                                                @NotNull final String source) {
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        final Map<String, String> earlier = new LinkedHashMap<>();
        final String sourceText = random.nextInt(10) == 0 ? null : text(random);
        if (sourceText != null) {
            texts.put(source, new TranslationTable.Text(sourceText, Optional.empty(), random.nextInt(8) == 0,
                    Optional.empty(), List.of(), Optional.empty(), Map.of()));
        }
        for (final String locale : locales) {
            if (locale.equals(source) || random.nextInt(4) == 0) {
                continue;
            }
            final String value = text(random);
            final Optional<String> basis;
            final int which = random.nextInt(5);
            if (which < 3 && sourceText != null) {
                basis = Optional.of(TextHash.of(sourceText));
            } else if (which == 3) {
                final String old = "old " + text(random);
                earlier.put(TextHash.of(old), old);
                basis = Optional.of(TextHash.of(old));
            } else {
                basis = Optional.empty();
            }
            final int approval = random.nextInt(10);
            final Optional<String> approved = approval < 3 ? Optional.of(TextHash.of(value))
                    : approval == 3 ? Optional.of(TextHash.of("other")) : Optional.empty();
            texts.put(locale, new TranslationTable.Text(value, basis, random.nextInt(5) == 0, approved,
                    random.nextInt(6) == 0 ? List.of("punctuation") : List.of(),
                    random.nextInt(10) == 0 ? Optional.of("Too formal") : Optional.empty(),
                    random.nextInt(20) == 0 ? Map.of("origin", JsonNodeOps.INSTANCE.createString("vendor"))
                            : Map.of()));
        }
        return new TranslationTable.Entry(id(index), "key." + index, texts,
                random.nextInt(5) < 2 ? Optional.of(text(random)) : Optional.empty(),
                random.nextInt(5) == 0 ? Optional.of("Mira") : Optional.empty(),
                random.nextInt(5) == 0 ? OptionalInt.of(5 + random.nextInt(40)) : OptionalInt.empty(),
                earlier, Map.of());
    }
}
