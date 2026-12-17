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

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A sentence or phrase in the three languages Parison speaks: English, German and Japanese.
 *
 * <p>German addresses the reader as "du". Instances are immutable and thread-safe.
 *
 * @param en the English text
 * @param de the German text
 * @param ja the Japanese text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Words(@NotNull String en, @NotNull String de, @NotNull String ja) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Words {
        Objects.requireNonNull(en, "en");
        Objects.requireNonNull(de, "de");
        Objects.requireNonNull(ja, "ja");
    }

    /**
     * Returns the same text in every language, for names and numbers.
     *
     * @param text the text
     * @return the words
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Words same(@NotNull final String text) {
        return new Words(text, text, text);
    }

    /**
     * Returns the text in a language: German for a tag starting with {@code de}, Japanese for {@code ja}, English
     * otherwise.
     *
     * @param language a language tag such as {@code de} or {@code ja-JP}
     * @return the text
     * @throws NullPointerException if {@code language} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public String in(@NotNull final String language) {
        final String tag = Objects.requireNonNull(language, "language").toLowerCase(Locale.ROOT);
        if (tag.equals("de") || tag.startsWith("de-")) {
            return this.de;
        }
        if (tag.equals("ja") || tag.startsWith("ja-")) {
            return this.ja;
        }
        return this.en;
    }

    /**
     * Joins phrases into a list, with the separator of each language.
     *
     * @param parts the phrases
     * @return the joined words, empty texts for no phrases
     * @throws NullPointerException if {@code parts} or a phrase is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Words join(@NotNull final List<Words> parts) {
        return new Words(String.join(", ", parts.stream().map(Words::en).toList()),
                String.join(", ", parts.stream().map(Words::de).toList()),
                String.join("、", parts.stream().map(Words::ja).toList()));
    }
}
