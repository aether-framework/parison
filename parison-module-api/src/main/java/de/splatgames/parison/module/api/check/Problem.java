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


package de.splatgames.parison.module.api.check;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.work.ProgressFacet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Something wrong in a project's data that a check found: what it is, how much it matters, where it sits and how to
 * repair it.
 *
 * <p>A check reports problems through {@link CheckContext#report(Problem)}. Parison keeps them in one problems list per
 * project, for every module, with the module that found them; it replaces a check's problems each time the check
 * runs again, so a check reports everything it finds every time and never remembers what it reported before.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The code names the kind of problem within the module, so people can filter by it and the module's tests can
 *       expect it: 1 to {@value #MAX_CODE_LENGTH} lower-case letters, digits and single inner hyphens, starting with a
 *       letter, for example {@code portrait-missing}. It stays the same across releases.</li>
 *   <li>The message says what is wrong in the person's terms, naming the thing by its name, not its id: not blank, at
 *       most {@value #MAX_MESSAGE_LENGTH} characters, no line breaks.</li>
 *   <li>A problem has at most {@value #MAX_FIXES} fixes.</li>
 *   <li>The message never writes the name or anything else of a document other than the one the problem lies in:
 *       the problems list is shown to people and agents who may not read every document. It writes a slot
 *       {@code {key}} and adds a {@link Mention} for it, which Parison fills for each reader; a problem has at most
 *       {@value #MAX_MENTIONS} mentions, each with its own key and its slot in the message.</li>
 *   <li>The message is written in the module's own language, usually English. {@link #translated(String, String)}
 *       adds the same message in another language, by BCP 47 language tag; Parison shows each person the
 *       translation that fits the language they chose, with {@link #messageIn(String)} as the rule, and the message
 *       when none fits. A translation follows the rules of the message and holds the slot of every mention; at most
 *       {@value #MAX_TRANSLATIONS} translations.</li>
 * </ul>
 *
 * <pre>{@code
 * context.report(Problem.warning("shared-key", Place.of(character), "The key boss is also held by {holder}.")
 *         .mentioning(Mention.of("holder", holder, "another archetype")));
 * }</pre>
 *
 * <p>A check that speaks the person's language adds a translation per language it knows. The values a message
 * names, such as a count or a size, go into every translation; the slots stay slots:
 * {@snippet lang=java id=translatedProblem :
 * final Problem problem = Problem.warning("frame-size", Place.of(character),
 *                 "The rig {rig} draws frames of " + width + " × " + height
 *                         + " pixels; set Frame size to 48 × 48")
 *         .translated("de", "Das Rig {rig} hat Frames von " + width + " × " + height
 *                 + " Pixeln; stelle die Frame-Größe auf 48 × 48")
 *         .translated("ja", "リグ {rig} のフレームは " + width + " × " + height
 *                 + " ピクセルです。フレームサイズを 48 × 48 にしてください")
 *         .mentioning(Mention.of("rig", rig, rigName, "a rig"));
 * final String forGerman = problem.messageIn("de-AT");
 * }
 * Here {@code forGerman} is the German message: no translation matches {@code de-AT}, so the lookup falls back to
 * {@code de}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param code         the kind of problem within the module, for example {@code portrait-missing}
 * @param severity     how much the problem stands in the way
 * @param message      what is wrong, for the person, in the module's own language
 * @param place        where the problem sits
 * @param fixes        the repairs offered, in the order they are shown
 * @param mentions     the words of other documents the message's slots hold, filled for each reader
 * @param translations the message in other languages by BCP 47 language tag, sorted by tag; empty if the message is
 *                     not translated
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentCheck
 * @see ProjectCheck
 * @see Mention
 */
public record Problem(@NotNull String code,
                      @NotNull Severity severity,
                      @NotNull String message,
                      @NotNull Place place,
                      @NotNull @Unmodifiable List<Fix> fixes,
                      @NotNull @Unmodifiable List<Mention> mentions,
                      @NotNull @Unmodifiable Map<String, String> translations) {

    /**
     * The most characters of a problem's code.
     */
    public static final int MAX_CODE_LENGTH = 48;

    /**
     * The most characters of a problem's message.
     */
    public static final int MAX_MESSAGE_LENGTH = 500;

    /**
     * The most fixes of one problem.
     */
    public static final int MAX_FIXES = 4;

    /**
     * The most mentions of one problem.
     */
    public static final int MAX_MENTIONS = 8;

    /**
     * The most translations of one problem's message.
     */
    public static final int MAX_TRANSLATIONS = 16;

    /**
     * The form of a code.
     */
    @NotNull
    private static final Pattern CODE = Pattern.compile("[a-z](?:-?[a-z0-9])*");

    /**
     * Validates the components and copies the fixes, the mentions and the translations.
     *
     * @throws NullPointerException     if a component, a fix, a mention, a tag or a translation is {@code null}
     * @throws IllegalArgumentException if the code, the message, the number of fixes, a mention or a translation
     *                                  breaks the rules; the message names the offending part
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Problem {
        Objects.requireNonNull(code, "code");
        if (code.length() > MAX_CODE_LENGTH || !CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Invalid problem code \"" + code + "\": use 1 to " + MAX_CODE_LENGTH
                    + " lower-case letters, digits and single inner hyphens, starting with a letter, for example "
                    + "portrait-missing");
        }
        Objects.requireNonNull(severity, "severity");
        checkText(Objects.requireNonNull(message, "message"), "problem message", MAX_MESSAGE_LENGTH);
        Objects.requireNonNull(place, "place");
        fixes = List.copyOf(fixes);
        if (fixes.size() > MAX_FIXES) {
            throw new IllegalArgumentException("The problem " + code + " offers " + fixes.size() + " fixes; the "
                    + "maximum is " + MAX_FIXES);
        }
        mentions = List.copyOf(mentions);
        if (mentions.size() > MAX_MENTIONS) {
            throw new IllegalArgumentException("The problem " + code + " has " + mentions.size() + " mentions; the "
                    + "maximum is " + MAX_MENTIONS);
        }
        final Set<String> keys = new HashSet<>();
        for (final Mention mention : mentions) {
            if (!keys.add(mention.key())) {
                throw new IllegalArgumentException("The problem " + code + " has two mentions with the key "
                        + mention.key());
            }
            if (!mention.placedIn(message)) {
                throw new IllegalArgumentException("The message of the problem " + code + " has no slot {"
                        + mention.key() + "} for its mention");
            }
        }
        translations = translations(code, Objects.requireNonNull(translations, "translations"), mentions);
    }

    /**
     * Creates a problem without translations.
     *
     * @param code     the kind of problem within the module
     * @param severity how much the problem stands in the way
     * @param message  what is wrong, for the person
     * @param place    where the problem sits
     * @param fixes    the repairs offered, in the order they are shown
     * @param mentions the words of other documents the message's slots hold
     * @throws NullPointerException     if an argument, a fix or a mention is {@code null}
     * @throws IllegalArgumentException if the code, the message, the number of fixes or a mention breaks the rules
     */
    public Problem(@NotNull final String code,
                   @NotNull final Severity severity,
                   @NotNull final String message,
                   @NotNull final Place place,
                   @NotNull final List<Fix> fixes,
                   @NotNull final List<Mention> mentions) {
        this(code, severity, message, place, fixes, mentions, Map.of());
    }

    /**
     * Creates a problem without mentions.
     *
     * @param code     the kind of problem within the module
     * @param severity how much the problem stands in the way
     * @param message  what is wrong, for the person
     * @param place    where the problem sits
     * @param fixes    the repairs offered, in the order they are shown
     * @throws NullPointerException     if an argument or a fix is {@code null}
     * @throws IllegalArgumentException if the code, the message or the number of fixes breaks the rules
     */
    public Problem(@NotNull final String code,
                   @NotNull final Severity severity,
                   @NotNull final String message,
                   @NotNull final Place place,
                   @NotNull final List<Fix> fixes) {
        this(code, severity, message, place, fixes, List.of(), Map.of());
    }

    /**
     * Returns an error without fixes.
     *
     * @param code    the kind of problem within the module
     * @param place   where it sits
     * @param message what is wrong, for the person
     * @return the problem
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the code or the message breaks the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Problem error(@NotNull final String code, @NotNull final Place place, @NotNull final String message) {
        return new Problem(code, Severity.ERROR, message, place, List.of(), List.of(), Map.of());
    }

    /**
     * Returns a warning without fixes.
     *
     * @param code    the kind of problem within the module
     * @param place   where it sits
     * @param message what is wrong, for the person
     * @return the problem
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the code or the message breaks the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Problem warning(@NotNull final String code,
                                  @NotNull final Place place,
                                  @NotNull final String message) {
        return new Problem(code, Severity.WARNING, message, place, List.of(), List.of(), Map.of());
    }

    /**
     * Returns a hint without fixes.
     *
     * @param code    the kind of problem within the module
     * @param place   where it sits
     * @param message what is worth knowing, for the person
     * @return the problem
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the code or the message breaks the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Problem info(@NotNull final String code, @NotNull final Place place, @NotNull final String message) {
        return new Problem(code, Severity.INFO, message, place, List.of(), List.of(), Map.of());
    }

    /**
     * Returns this problem with one more fix, offered after the ones it has.
     *
     * @param fix the fix
     * @return a new problem
     * @throws NullPointerException     if {@code fix} is {@code null}
     * @throws IllegalArgumentException if the problem would have more than {@value #MAX_FIXES} fixes
     */
    @NotNull
    @Contract("_ -> new")
    public Problem withFix(@NotNull final Fix fix) {
        final List<Fix> more = new ArrayList<>(this.fixes);
        more.add(Objects.requireNonNull(fix, "fix"));
        return new Problem(this.code, this.severity, this.message, this.place, more, this.mentions, this.translations);
    }

    /**
     * Returns this problem with one more mention, whose slot the message holds.
     *
     * @param mention the mention
     * @return a new problem
     * @throws NullPointerException     if {@code mention} is {@code null}
     * @throws IllegalArgumentException if the message or a translation has no slot for it, another mention has its
     *                                  key, or the problem would have more than {@value #MAX_MENTIONS} mentions
     */
    @NotNull
    @Contract("_ -> new")
    public Problem mentioning(@NotNull final Mention mention) {
        final List<Mention> more = new ArrayList<>(this.mentions);
        more.add(Objects.requireNonNull(mention, "mention"));
        return new Problem(this.code, this.severity, this.message, this.place, this.fixes, more, this.translations);
    }

    /**
     * Returns the message as a reader who may read every document reads it: each slot filled with its mention's
     * text. This is what a module's tests compare.
     *
     * @return the message with its slots filled
     */
    @NotNull
    public String text() {
        return Mention.render(this.message, this.mentions, document -> true).orElseThrow();
    }

    /**
     * Returns the message as one reader reads it: each slot filled with its mention's text if the reader may read
     * the mention's document, with its hidden words otherwise.
     *
     * @param reads tells whether the reader may read a document
     * @return the message, or empty if the problem is withheld from the reader
     * @throws NullPointerException if {@code reads} is {@code null}
     */
    @NotNull
    public Optional<String> text(@NotNull final Predicate<DocumentRef> reads) {
        return Mention.render(this.message, this.mentions, reads);
    }

    /**
     * Returns this problem with its message in one more language.
     *
     * <p>Add the translations before the mentions or after them, in any order; every translation must hold the slot
     * of every mention the problem has or gets.
     *
     * @param languageTag the BCP 47 tag of the language, for example {@code de} or {@code pt-BR}
     * @param message     what is wrong, in that language
     * @return a new problem
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the tag is not a well-formed language tag or already has a translation
     *                                  (ignoring case), the message breaks the rules of a message, lacks the slot of
     *                                  a mention, or the problem would have more than {@value #MAX_TRANSLATIONS}
     *                                  translations
     */
    @NotNull
    @Contract("_, _ -> new")
    public Problem translated(@NotNull final String languageTag, @NotNull final String message) {
        Objects.requireNonNull(languageTag, "languageTag");
        Objects.requireNonNull(message, "message");
        for (final String tag : this.translations.keySet()) {
            if (tag.equalsIgnoreCase(languageTag)) {
                throw new IllegalArgumentException("The problem " + this.code + " already has a translation for \""
                        + tag + "\"; keep one");
            }
        }
        final Map<String, String> more = new TreeMap<>(this.translations);
        more.put(languageTag, message);
        return new Problem(this.code, this.severity, this.message, this.place, this.fixes, this.mentions, more);
    }

    /**
     * Returns this problem with its message in more languages.
     *
     * @param translations the messages by BCP 47 language tag
     * @return a new problem
     * @throws NullPointerException     if {@code translations}, a tag or a message is {@code null}
     * @throws IllegalArgumentException under the conditions of {@link #translated(String, String)}
     */
    @NotNull
    @Contract("_ -> new")
    public Problem translated(@NotNull final Map<String, String> translations) {
        Problem result = this;
        for (final Map.Entry<String, String> entry : new TreeMap<>(Objects.requireNonNull(translations,
                "translations")).entrySet()) {
            result = result.translated(entry.getKey(), entry.getValue());
        }
        return result;
    }

    /**
     * Returns the message, slots unfilled, in the language that fits a person best.
     *
     * <p>The lookup tries the tag as given, ignoring case, then the tag with its last subtag removed, and so on down
     * to the language, so {@code zh-Hant-TW} finds {@code zh-Hant} and then {@code zh}. If nothing matches, the result
     * is {@link #message()}.
     *
     * @param languageTag the BCP 47 tag of the person's language
     * @return the translation that fits best, or {@link #message()}
     * @throws NullPointerException if {@code languageTag} is {@code null}
     */
    @NotNull
    public String messageIn(@NotNull final String languageTag) {
        return in(this.message, this.translations, Objects.requireNonNull(languageTag, "languageTag"));
    }

    /**
     * Returns the message in a language, as a reader who may read every document reads it. This is what a module's
     * tests compare for a translation.
     *
     * @param languageTag the BCP 47 tag of the person's language
     * @return the message that fits the language best, with its slots filled
     * @throws NullPointerException if {@code languageTag} is {@code null}
     */
    @NotNull
    public String text(@NotNull final String languageTag) {
        return Mention.render(this.messageIn(languageTag), this.mentions, document -> true).orElseThrow();
    }

    /**
     * Finds the text for a language among translations, by the rule of {@link #messageIn(String)}.
     *
     * @param text         the text in the module's own language
     * @param translations the translations by tag
     * @param languageTag  the language asked for
     * @return the translation that fits best, or {@code text}
     */
    @NotNull
    public static String in(@NotNull final String text,
                            @NotNull final Map<String, String> translations,
                            @NotNull final String languageTag) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(translations, "translations");
        String candidate = Objects.requireNonNull(languageTag, "languageTag");
        while (!candidate.isEmpty()) {
            for (final Map.Entry<String, String> entry : translations.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(candidate)) {
                    return entry.getValue();
                }
            }
            final int cut = candidate.lastIndexOf('-');
            candidate = cut < 0 ? "" : candidate.substring(0, cut);
        }
        return text;
    }

    /**
     * Validates and copies the translations of a problem.
     *
     * @param code         the problem's code, for the messages
     * @param translations the translations by tag
     * @param mentions     the problem's mentions, whose slots each translation holds
     * @return the translations, sorted by tag and unmodifiable
     * @throws NullPointerException     if a tag or a translation is {@code null}
     * @throws IllegalArgumentException if a translation breaks the rules
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> translations(@NotNull final String code,
                                                    @NotNull final Map<String, String> translations,
                                                    @NotNull final List<Mention> mentions) {
        if (translations.size() > MAX_TRANSLATIONS) {
            throw new IllegalArgumentException("The problem " + code + " has " + translations.size()
                    + " translations; the maximum is " + MAX_TRANSLATIONS);
        }
        final Map<String, String> sorted = new TreeMap<>();
        final Set<String> lowerCased = new HashSet<>();
        for (final Map.Entry<String, String> entry : translations.entrySet()) {
            final String tag = Objects.requireNonNull(entry.getKey(), "tag");
            final String translated = Objects.requireNonNull(entry.getValue(), "translation");
            if (!ProgressFacet.isLanguageTag(tag)) {
                throw new IllegalArgumentException("The translation tag \"" + tag + "\" of the problem " + code
                        + " is not a well-formed BCP 47 language tag; use a tag such as de, ja or pt-BR");
            }
            if (!lowerCased.add(tag.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("The problem " + code + " has two translations for \"" + tag
                        + "\"; keep one");
            }
            checkText(translated, "problem message for \"" + tag + "\"", MAX_MESSAGE_LENGTH);
            for (final Mention mention : mentions) {
                if (!mention.placedIn(translated)) {
                    throw new IllegalArgumentException("The \"" + tag + "\" message of the problem " + code
                            + " has no slot {" + mention.key() + "} for its mention");
                }
            }
            sorted.put(tag, translated);
        }
        return Collections.unmodifiableMap(sorted);
    }

    /**
     * Checks a text a person reads in one line.
     *
     * @param text      the text
     * @param what      what the text is, for the message
     * @param maxLength the most characters
     * @throws IllegalArgumentException if the text is blank, too long or has a line break
     */
    static void checkText(@NotNull final String text, @NotNull final String what, final int maxLength) {
        if (text.isBlank()) {
            throw new IllegalArgumentException("The " + what + " is blank");
        }
        if (text.length() > maxLength) {
            throw new IllegalArgumentException("The " + what + " has " + text.length() + " characters; the maximum is "
                    + maxLength);
        }
        if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("The " + what + " contains a line break");
        }
    }
}
