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

package de.splatgames.parison.story.format;

import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * The languages a file can be written in: the ones the catalog's questions are in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum FileLanguage {

    /**
     * English, also the language of a file nobody chose one for.
     */
    ENGLISH("en", ":", ", "),

    /**
     * German.
     */
    GERMAN("de", ":", ", "),

    /**
     * Japanese.
     */
    JAPANESE("ja", "：", "、");

    /**
     * The language tag.
     */
    private final String tag;

    /**
     * What stands between a label and what it labels.
     */
    private final String colon;

    /**
     * What stands between the entries of a list in a line.
     */
    private final String comma;

    /**
     * Creates a language.
     *
     * @param tag   the language tag
     * @param colon what stands after a label
     * @param comma what stands between the entries of a list in a line
     */
    FileLanguage(@NotNull final String tag, @NotNull final String colon, @NotNull final String comma) {
        this.tag = tag;
        this.colon = colon;
        this.comma = comma;
    }

    /**
     * Finds the language for a tag.
     *
     * @param tag a language tag such as {@code de-AT}
     * @return the language the tag begins with, English if no file can be written in it
     */
    @NotNull
    static FileLanguage of(@NotNull final String tag) {
        final String language = tag.split("[-_]", 2)[0].toLowerCase(Locale.ROOT);
        for (final FileLanguage known : values()) {
            if (known.tag.equals(language)) {
                return known;
            }
        }
        return ENGLISH;
    }

    /**
     * Returns the language tag.
     *
     * @return the tag, such as {@code de}
     */
    @NotNull
    String tag() {
        return this.tag;
    }

    /**
     * Returns what stands between a label and what it labels.
     *
     * @return the colon of the language
     */
    @NotNull
    String colon() {
        return this.colon;
    }

    /**
     * Writes a list into a line.
     *
     * @param entries the entries
     * @return the entries with the comma of the language between them
     */
    @NotNull
    String list(@NotNull final List<String> entries) {
        return String.join(this.comma, entries);
    }
}
