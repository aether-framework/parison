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

package de.splatgames.parison.module.api;

import de.splatgames.parison.module.api.work.ProgressFacet;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A short text that a module writes once and may translate, such as a display name or a one-line description.
 *
 * <p>The {@link #text() text} is the module's own wording, usually English, and is what users see when no translation
 * fits. {@link #translations()} holds the same text in other languages by BCP 47 language tag. The web interface
 * shows the text in the language the user has chosen, with {@link #in(String)} as the rule:
 * {@snippet lang=java id=localizedText :
 * final LocalizedText name = LocalizedText.of("Dialogue", Map.of("de", "Dialoge", "ja", "会話"));
 * final String forAustrians = name.in("de-AT");
 * }
 * Here {@code forAustrians} is {@code Dialoge}: no translation matches {@code de-AT}, so the lookup falls back to
 * {@code de}.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The text and every translation are not blank, have at most {@value #MAX_LENGTH} characters and contain no
 *       control character such as a line break.</li>
 *   <li>Every translation is keyed by a well-formed BCP 47 language tag, see
 *       {@link ProgressFacet#isLanguageTag(String)}. The tags are kept as written; two tags that differ only in case
 *       count as the same tag and are rejected.</li>
 * </ul>
 * A module declares texts through {@link ModuleSpec#displayName(String, String)} and its siblings; they apply the
 * same rules and report a violation together with the other problems of the declaration.
 *
 * <p>Instances are immutable and thread-safe. Two texts are equal when the text and all translations are equal.
 *
 * @param text         the text in the module's own language
 * @param translations the translations by language tag, sorted by tag; empty if the text is not translated
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleSpec#displayName(String, String)
 */
public record LocalizedText(@NotNull String text, @NotNull @Unmodifiable Map<String, String> translations) {

    /**
     * The maximum number of characters of the text and of each translation.
     */
    public static final int MAX_LENGTH = 200;

    /**
     * Validates the components and copies the translations.
     *
     * @throws NullPointerException if {@code text}, {@code translations}, a tag or a translation is {@code null}
     * @throws IllegalArgumentException if a text is blank, longer than {@value #MAX_LENGTH} characters or contains a
     *                                  control character, a tag is not a well-formed language tag, or two tags differ
     *                                  only in case; the message names the offending tag or text
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LocalizedText {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(translations, "translations");
        checkText("The text", text);
        final TreeMap<String, String> sorted = new TreeMap<>();
        final Map<String, String> lowerCased = new TreeMap<>();
        for (final Map.Entry<String, String> entry : translations.entrySet()) {
            final String tag = Objects.requireNonNull(entry.getKey(), "tag");
            final String translated = Objects.requireNonNull(entry.getValue(), "translation");
            if (!ProgressFacet.isLanguageTag(tag)) {
                throw new IllegalArgumentException("The translation tag \"" + tag + "\" is not a well-formed BCP 47 "
                        + "language tag; use a tag such as de, ja or pt-BR");
            }
            checkText("The translation for \"" + tag + "\"", translated);
            final String previous = lowerCased.put(tag.toLowerCase(Locale.ROOT), tag);
            if (previous != null) {
                throw new IllegalArgumentException("The translations \"" + previous + "\" and \"" + tag
                        + "\" are for the same language; keep one");
            }
            sorted.put(tag, translated);
        }
        translations = Collections.unmodifiableMap(sorted);
    }

    /**
     * Returns a text without translations.
     *
     * @param text the text in the module's own language
     * @return the text
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text is blank, too long or contains a control character
     */
    @NotNull
    @Contract("_ -> new")
    public static LocalizedText of(@NotNull final String text) {
        return new LocalizedText(text, Map.of());
    }

    /**
     * Returns a text with translations.
     *
     * @param text         the text in the module's own language
     * @param translations the translations by language tag
     * @return the text
     * @throws NullPointerException if an argument, a tag or a translation is {@code null}
     * @throws IllegalArgumentException under the same conditions as the canonical constructor
     */
    @NotNull
    @Contract("_, _ -> new")
    public static LocalizedText of(@NotNull final String text, @NotNull final Map<String, String> translations) {
        return new LocalizedText(text, translations);
    }

    /**
     * Returns the text for a language.
     *
     * <p>The lookup tries the tag as given, ignoring case, then the tag with its last subtag removed, and so on down
     * to the language, so {@code zh-Hant-TW} finds {@code zh-Hant} and then {@code zh}. If nothing matches, the result
     * is {@link #text()}.
     *
     * @param languageTag the BCP 47 tag of the user's language, for example {@code de} or {@code pt-BR}
     * @return the translation that fits best, or {@link #text()}
     * @throws NullPointerException if {@code languageTag} is {@code null}
     */
    @NotNull
    public String in(@NotNull final String languageTag) {
        Objects.requireNonNull(languageTag, "languageTag");
        String candidate = languageTag;
        while (!candidate.isEmpty()) {
            for (final Map.Entry<String, String> entry : this.translations.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(candidate)) {
                    return entry.getValue();
                }
            }
            final int cut = candidate.lastIndexOf('-');
            candidate = cut < 0 ? "" : candidate.substring(0, cut);
        }
        return this.text;
    }

    /**
     * Checks one text of the record.
     *
     * @param what  what the text is, for the message
     * @param value the text
     * @throws IllegalArgumentException if the text breaks a rule
     */
    private static void checkText(@NotNull final String what, @NotNull final String value) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " is blank");
        }
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(what + " is " + value.length() + " characters long, the maximum is "
                    + MAX_LENGTH);
        }
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(what + " contains a control character such as a line break");
        }
    }
}
