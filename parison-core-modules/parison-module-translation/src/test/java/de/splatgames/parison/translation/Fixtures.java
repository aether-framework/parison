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

package de.splatgames.parison.translation;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;

/**
 * Tables shared by the Translation tests, with fixed ids so expected output is literal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Fixtures {

    /**
     * The id of the {@code menu.start} entry.
     */
    public static final String START_ID = "019a0000-0000-7000-8000-000000000001";

    /**
     * The id of the {@code menu.quit} entry.
     */
    public static final String QUIT_ID = "019a0000-0000-7000-8000-000000000002";

    /**
     * Prevents instantiation; the class only offers fixtures.
     */
    private Fixtures() {
    }

    /**
     * Returns a table with English as source, German and Japanese, and two entries.
     *
     * @return the table
     */
    @NotNull
    public static TranslationTable table() {
        return new TranslationTable("en", List.of("en", "de", "ja"), List.of(
                new TranslationTable.Entry(START_ID, "menu.start", texts("en", "Start, now", "de", "Los \"jetzt\"",
                        "ja", "スタート"), Optional.of("Main menu button")),
                new TranslationTable.Entry(QUIT_ID, "menu.quit", texts("en", "Quit"), Optional.empty())));
    }

    /**
     * The id of the {@code dialog.fire} entry of {@link #stateful()}.
     */
    public static final String FIRE_ID = "019a0000-0000-7000-8000-000000000003";

    /**
     * Returns a table that asks for reviews, with a text in every state: done and approved, outdated with its earlier
     * source, a draft, sent back, waiting for review, a dismissed warning, a problem, and unknown fields on a text.
     *
     * @return the table
     */
    @NotNull
    public static TranslationTable stateful() {
        final String start = TextHash.of("Start");
        final String fire = TextHash.of("Fire!");
        final String oldFire = TextHash.of("Fire");
        final Map<String, TranslationTable.Text> startTexts = new LinkedHashMap<>();
        startTexts.put("en", TranslationTable.Text.of("Start"));
        startTexts.put("de", new TranslationTable.Text("Starten", Optional.of(start), false,
                Optional.of(TextHash.of("Starten")), List.of(), Optional.empty(), Map.of()));
        startTexts.put("ja", new TranslationTable.Text("スタート", Optional.of(start), true, Optional.empty(), List.of(),
                Optional.of("Use the katakana of the logo"), Map.of("origin", JsonNodeOps.INSTANCE
                .createString("vendor"))));
        final Map<String, TranslationTable.Text> fireTexts = new LinkedHashMap<>();
        fireTexts.put("en", TranslationTable.Text.of("Fire!"));
        fireTexts.put("de", new TranslationTable.Text("Feuer", Optional.of(fire), false, Optional.empty(),
                List.of("punctuation"), Optional.empty(), Map.of()));
        fireTexts.put("ja", new TranslationTable.Text("火を灯せ", Optional.of(oldFire), false, Optional.empty(),
                List.of(), Optional.empty(), Map.of()));
        return new TranslationTable("en", List.of("en", "de", "ja"), List.of(
                new TranslationTable.Entry(START_ID, "menu.start", startTexts, Optional.of("Main menu button"),
                        Optional.empty(), OptionalInt.of(12), Map.of(), Map.of()),
                new TranslationTable.Entry(QUIT_ID, "menu.quit", texts("en", "Quit", "de", "Beenden  "),
                        Optional.empty()),
                new TranslationTable.Entry(FIRE_ID, "dialog.fire", fireTexts, Optional.empty(), Optional.of("Mira"),
                        OptionalInt.empty(), Map.of(oldFire, "Fire"), Map.of())),
                true, Map.of());
    }

    /**
     * Returns an ordered text map from alternating locales and texts, each a confirmed text without basis.
     *
     * @param pairs locale, text, locale, text, ...
     * @return the map in argument order
     */
    @NotNull
    public static Map<String, TranslationTable.Text> texts(@NotNull final String... pairs) {
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            texts.put(pairs[index], TranslationTable.Text.of(pairs[index + 1]));
        }
        return texts;
    }
}
