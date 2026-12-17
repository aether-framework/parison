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

package de.splatgames.parison.translation.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One string of a translation table as {@link TranslationStrings} shows it to another module: where it is, its source
 * text, and how far each language is.
 *
 * <p>A dialogue or item module uses it to show a line's text next to its own data, or to tell a writer that a line is
 * still untranslated somewhere. It is a snapshot taken when the service answered.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param table        the stable id of the table the string is in
 * @param tableName    the table's name as people see it
 * @param entry        the stable id of the string within its table, the {@link EntryView#id()} of the export
 *                     columns
 * @param key          the key the game looks the string up by, for example {@code quest.greeting}
 * @param sourceLocale the language texts are written in first, for example {@code en}
 * @param source       the source text; empty while nobody has written it
 * @param status       how far each other language of the table is, in the table's order of languages
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationStrings
 */
public record StringInfo(@NotNull String table,
                         @NotNull String tableName,
                         @NotNull String entry,
                         @NotNull String key,
                         @NotNull String sourceLocale,
                         @NotNull Optional<String> source,
                         @NotNull @Unmodifiable Map<String, StringStatus> status) {

    /**
     * Validates the components and copies the states in their order.
     *
     * @throws NullPointerException if a component is {@code null} or {@code status} has a {@code null} key or value
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StringInfo {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(tableName, "tableName");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(sourceLocale, "sourceLocale");
        Objects.requireNonNull(source, "source");
        final Map<String, StringStatus> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, StringStatus> each : Objects.requireNonNull(status, "status").entrySet()) {
            copy.put(Objects.requireNonNull(each.getKey(), "locale"), Objects.requireNonNull(each.getValue(),
                    "status"));
        }
        status = Collections.unmodifiableMap(copy);
    }
}
