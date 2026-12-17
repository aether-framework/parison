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

package de.splatgames.parison.npc.api.export;

import de.splatgames.parison.translation.api.StringStatus;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A text of an exported character, such as its name: the translation string it lives in, and its text per language
 * as far as the project knows it.
 *
 * <p>A game that loads its strings from the translation export links to the text by {@link #key()} (or by {@link
 * #table()} and {@link #entry()}); a readable export prints {@link #texts()}. {@link #texts()} holds at least the
 * source text once the string has one; it never holds a language whose text is missing. {@link #status()} tells, per
 * language, how far the translation is. Both are empty when the Translation module is not installed or the string is
 * gone.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param table        the id of the translation table
 * @param entry        the stable id of the string in the table
 * @param key          the string's key, or empty if the string is not found
 * @param sourceLocale the language the string is written in, or empty if the string is not found
 * @param texts        the text per language tag, in a stable order
 * @param status       the translation status per language tag, in a stable order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedText(@NotNull String table,
                           @NotNull String entry,
                           @NotNull Optional<String> key,
                           @NotNull Optional<String> sourceLocale,
                           @NotNull @Unmodifiable Map<String, String> texts,
                           @NotNull @Unmodifiable Map<String, StringStatus> status) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component, a language or a text is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedText {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(sourceLocale, "sourceLocale");
        texts = copy(texts, "texts");
        status = copy(status, "status");
    }

    /**
     * Copies a map into an unmodifiable one that keeps its order.
     *
     * @param <V>  the value type
     * @param map  the map
     * @param what the component's name, for the message
     * @return the copy
     */
    @NotNull
    @Unmodifiable
    private static <V> Map<String, V> copy(@NotNull final Map<String, V> map, @NotNull final String what) {
        final Map<String, V> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, V> each : Objects.requireNonNull(map, what).entrySet()) {
            copy.put(Objects.requireNonNull(each.getKey(), "language"), Objects.requireNonNull(each.getValue(),
                    what));
        }
        return Collections.unmodifiableMap(copy);
    }
}
