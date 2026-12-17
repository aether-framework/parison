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

package de.splatgames.parison.translation.table;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checks of a translated text against its source text, which tell translators what is likely wrong.
 *
 * <p>Checks are computed, never stored. An {@linkplain Severity#ERROR error} keeps a text from counting as done until
 * it is fixed; a {@linkplain Severity#WARNING warning} does too, unless the translator dismissed it for that text
 * ({@link TranslationTable.Text#dismissed()}). Lengths count code points, so {@code "𠮷"} is one character.
 *
 * <h2>The checks</h2>
 * <ul>
 *   <li>{@link Check#MAX_LENGTH}: the text has more code points than the entry's maximum length. For a source text
 *       it is a warning, since the source is where the length is often still being worked out;</li>
 *   <li>{@link Check#PLACEHOLDER_MISSING} and {@link Check#PLACEHOLDER_EXTRA}: the placeholders of the two texts
 *       differ, counted with repetition, so a source with {@code %s} twice needs both in the translation;</li>
 *   <li>{@link Check#TAGS}: the tags of the two texts differ, counted with repetition, or the translation nests them
 *       wrongly while the source nests them correctly;</li>
 *   <li>{@link Check#WHITESPACE}: the leading or trailing white space differs;</li>
 *   <li>{@link Check#PUNCTUATION}: the punctuation at the end differs, where {@code .} and {@code 。}, {@code !} and
 *       {@code ！}, {@code ?} and {@code ？}, and {@code …} and {@code ...} count as equal, and so do the full-width
 *       forms of {@code . : ; ,} and the ideographic comma {@code 、} with {@code ,};</li>
 *   <li>{@link Check#DOUBLE_SPACE}: the text has two spaces in a row and the source has none;</li>
 *   <li>{@link Check#LINE_BREAKS}: the number of line breaks differs, where {@code \r\n}, {@code \r} and {@code \n}
 *       each count as one.</li>
 * </ul>
 * When the source text is missing, only the maximum length is checked: the text is a problem anyway, and comparing it
 * with nothing says nothing.
 *
 * <h2>Placeholders and tags</h2>
 * The text is scanned from the start; at each position the first of these that matches is taken, and scanning goes
 * on after it:
 * <ul>
 *   <li>{@code %%}, an escaped percent sign, which is not a placeholder;</li>
 *   <li>{@code {{name}}}, where a name starts with an ASCII letter or {@code _} and goes on with letters, digits,
 *       {@code _} and {@code .};</li>
 *   <li>{@code {name}} and {@code {0}};</li>
 *   <li>printf placeholders {@code %s %d %f %i}, with an optional position {@code 1$} and an optional width and
 *       precision, such as {@code %1$s} or {@code %.2f};</li>
 *   <li>tags {@code <name>}, {@code </name>} and {@code <name/>}, where the name starts with an ASCII letter and goes
 *       on with letters, digits, {@code _} and {@code -}, and may be followed by a space or {@code =} and attributes,
 *       such as {@code <color=#ff0000>} or {@code <link id="a">}.</li>
 * </ul>
 * Two tags or placeholders are the same when they are written the same.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TranslationTable#state(TranslationTable.Entry, String)
 */
public final class TranslationChecks {

    /**
     * An escaped percent sign.
     */
    private static final Pattern PERCENT = Pattern.compile("%%");

    /**
     * A placeholder in double braces.
     */
    private static final Pattern DOUBLE_BRACES = Pattern.compile("\\{\\{[A-Za-z_][A-Za-z0-9_.]*}}");

    /**
     * A placeholder in single braces, named or numbered.
     */
    private static final Pattern BRACES = Pattern.compile("\\{(?:[A-Za-z_][A-Za-z0-9_.]*|[0-9]+)}");

    /**
     * A printf placeholder.
     */
    private static final Pattern PRINTF = Pattern.compile("%(?:[1-9][0-9]*\\$)?[0-9]*(?:\\.[0-9]+)?[sdfi]");

    /**
     * A tag: opening, closing or self-closing.
     */
    private static final Pattern TAG = Pattern.compile("</?[A-Za-z][A-Za-z0-9_-]*(?:[ =][^<>]*)?/?>");

    /**
     * The name of a tag, after its {@code <} or {@code </}.
     */
    private static final Pattern TAG_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_-]*");

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private TranslationChecks() {
    }

    /**
     * Checks a translated text against its source text.
     *
     * @param source    the source text, or {@code null} if the entry has none; a blank source counts as none
     * @param text      the translated text, not blank
     * @param maxLength the maximum length of the entry's texts in code points, or empty
     * @return the failed checks in the order of {@link Check}, each with the check's severity; empty if every check
     *         passes
     * @throws NullPointerException if {@code text} or {@code maxLength} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Finding> target(@Nullable final String source,
                                       @NotNull final String text,
                                       @NotNull final OptionalInt maxLength) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(maxLength, "maxLength");
        final List<Finding> findings = new ArrayList<>();
        if (tooLong(text, maxLength)) {
            findings.add(new Finding(Check.MAX_LENGTH, Severity.ERROR));
        }
        if (source == null || source.isBlank()) {
            return List.copyOf(findings);
        }
        final Tokens sourceTokens = Tokens.of(source);
        final Tokens textTokens = Tokens.of(text);
        if (!containsAll(textTokens.placeholders(), sourceTokens.placeholders())) {
            findings.add(new Finding(Check.PLACEHOLDER_MISSING, Severity.ERROR));
        }
        if (!containsAll(sourceTokens.placeholders(), textTokens.placeholders())) {
            findings.add(new Finding(Check.PLACEHOLDER_EXTRA, Severity.ERROR));
        }
        if (!sorted(sourceTokens.tags()).equals(sorted(textTokens.tags()))
                || (balanced(sourceTokens.tags()) && !balanced(textTokens.tags()))) {
            findings.add(new Finding(Check.TAGS, Severity.ERROR));
        }
        if (!leadingWhitespace(source).equals(leadingWhitespace(text))
                || !trailingWhitespace(source).equals(trailingWhitespace(text))) {
            findings.add(new Finding(Check.WHITESPACE, Severity.WARNING));
        }
        if (!endingPunctuation(source).equals(endingPunctuation(text))) {
            findings.add(new Finding(Check.PUNCTUATION, Severity.WARNING));
        }
        if (text.contains("  ") && !source.contains("  ")) {
            findings.add(new Finding(Check.DOUBLE_SPACE, Severity.WARNING));
        }
        if (lineBreaks(source) != lineBreaks(text)) {
            findings.add(new Finding(Check.LINE_BREAKS, Severity.WARNING));
        }
        return List.copyOf(findings);
    }

    /**
     * Checks a source text: only its length, as a warning.
     *
     * @param text      the source text, not blank
     * @param maxLength the maximum length of the entry's texts in code points, or empty
     * @return {@link Check#MAX_LENGTH} as a warning if the text is too long, otherwise empty
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Finding> source(@NotNull final String text, @NotNull final OptionalInt maxLength) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(maxLength, "maxLength");
        return tooLong(text, maxLength) ? List.of(new Finding(Check.MAX_LENGTH, Severity.WARNING)) : List.of();
    }

    /**
     * Tells whether a text is longer than a maximum length.
     *
     * @param text      the text
     * @param maxLength the maximum length in code points, or empty
     * @return {@code true} if there is a maximum and the text exceeds it
     */
    private static boolean tooLong(@NotNull final String text, @NotNull final OptionalInt maxLength) {
        return maxLength.isPresent() && text.codePointCount(0, text.length()) > maxLength.getAsInt();
    }

    /**
     * Tells whether one list holds every element of another as often as the other does.
     *
     * @param container the list that must hold the elements
     * @param required  the elements, with repetition
     * @return {@code true} if every element of {@code required} is in {@code container} at least as often
     */
    private static boolean containsAll(@NotNull final List<String> container, @NotNull final List<String> required) {
        final List<String> remaining = new ArrayList<>(container);
        for (final String token : required) {
            if (!remaining.remove(token)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a sorted copy of a list of tokens, for comparing them with repetition but without order.
     *
     * @param tokens the tokens
     * @return the sorted copy
     */
    @NotNull
    private static List<String> sorted(@NotNull final List<String> tokens) {
        final List<String> copy = new ArrayList<>(tokens);
        Collections.sort(copy);
        return copy;
    }

    /**
     * Tells whether tags nest correctly: every opening tag is closed by a closing tag of the same name, innermost
     * first. Self-closing tags stand alone.
     *
     * @param tags the tags in text order
     * @return {@code true} if they nest correctly
     */
    private static boolean balanced(@NotNull final List<String> tags) {
        final Deque<String> open = new ArrayDeque<>();
        for (final String tag : tags) {
            if (tag.endsWith("/>")) {
                continue;
            }
            final boolean closing = tag.startsWith("</");
            final Matcher name = TAG_NAME.matcher(tag);
            name.find(closing ? 2 : 1);
            if (!closing) {
                open.push(name.group());
            } else if (open.isEmpty() || !open.pop().equals(name.group())) {
                return false;
            }
        }
        return open.isEmpty();
    }

    /**
     * Returns the white space a text starts with.
     *
     * @param text the text
     * @return the leading white space, possibly empty
     */
    @NotNull
    private static String leadingWhitespace(@NotNull final String text) {
        int end = 0;
        while (end < text.length() && Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        return text.substring(0, end);
    }

    /**
     * Returns the white space a text ends with.
     *
     * @param text the text
     * @return the trailing white space, possibly empty
     */
    @NotNull
    private static String trailingWhitespace(@NotNull final String text) {
        int start = text.length();
        while (start > 0 && Character.isWhitespace(text.charAt(start - 1))) {
            start--;
        }
        return text.substring(start);
    }

    /**
     * Returns the punctuation a text ends with, before its trailing white space, with equivalent marks written alike.
     *
     * @param text the text
     * @return the normalized ending punctuation, possibly empty
     */
    @NotNull
    private static String endingPunctuation(@NotNull final String text) {
        final String trimmed = text.substring(0, text.length() - trailingWhitespace(text).length());
        final StringBuilder ending = new StringBuilder();
        for (int index = trimmed.length() - 1; index >= 0; index--) {
            final String normalized = normalizePunctuation(trimmed.charAt(index));
            if (normalized == null) {
                break;
            }
            ending.insert(0, normalized);
        }
        return ending.toString();
    }

    /**
     * Writes a punctuation mark the way it is compared.
     *
     * @param mark the character
     * @return the mark in its compared form, or {@code null} if the character is not ending punctuation
     */
    @Nullable
    private static String normalizePunctuation(final char mark) {
        return switch (mark) {
            case '.', '。', '．' -> ".";
            case '!', '！' -> "!";
            case '?', '？' -> "?";
            case '…' -> "...";
            case ':', '：' -> ":";
            case ';', '；' -> ";";
            case ',', '，', '、' -> ",";
            default -> null;
        };
    }

    /**
     * Counts the line breaks of a text.
     *
     * @param text the text
     * @return the number of {@code \r\n}, lone {@code \r} and lone {@code \n}
     */
    private static int lineBreaks(@NotNull final String text) {
        int count = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\n') {
                count++;
            } else if (character == '\r') {
                count++;
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
            }
        }
        return count;
    }

    /**
     * The severity of a failed check.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Severity {

        /**
         * The text must be fixed before it can be confirmed; it can still be saved.
         */
        ERROR("error"),

        /**
         * The text is likely wrong; the translator can dismiss the warning for this text.
         */
        WARNING("warning");

        /**
         * The name in stored and shared data.
         */
        @NotNull
        private final String id;

        /**
         * Creates a severity.
         *
         * @param id the name in stored and shared data
         */
        Severity(@NotNull final String id) {
            this.id = id;
        }

        /**
         * Returns the name in stored and shared data.
         *
         * @return {@code error} or {@code warning}
         */
        @NotNull
        public String id() {
            return this.id;
        }
    }

    /**
     * One check, with the id that {@link TranslationTable.Text#dismissed()} stores.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Check {

        /**
         * The text is longer than the entry's maximum length.
         */
        MAX_LENGTH("maxLength", Severity.ERROR),

        /**
         * A placeholder of the source is missing in the text.
         */
        PLACEHOLDER_MISSING("placeholderMissing", Severity.ERROR),

        /**
         * The text has a placeholder the source does not have.
         */
        PLACEHOLDER_EXTRA("placeholderExtra", Severity.ERROR),

        /**
         * The tags differ from the source, or are nested wrongly.
         */
        TAGS("tags", Severity.ERROR),

        /**
         * The leading or trailing white space differs from the source.
         */
        WHITESPACE("whitespace", Severity.WARNING),

        /**
         * The punctuation at the end differs from the source.
         */
        PUNCTUATION("punctuation", Severity.WARNING),

        /**
         * The text has two spaces in a row where the source has none.
         */
        DOUBLE_SPACE("doubleSpace", Severity.WARNING),

        /**
         * The number of line breaks differs from the source.
         */
        LINE_BREAKS("lineBreaks", Severity.WARNING);

        /**
         * The id in stored and shared data.
         */
        @NotNull
        private final String id;

        /**
         * The severity for a translated text.
         */
        @NotNull
        private final Severity severity;

        /**
         * Creates a check.
         *
         * @param id       the id in stored and shared data
         * @param severity the severity for a translated text
         */
        Check(@NotNull final String id, @NotNull final Severity severity) {
            this.id = id;
            this.severity = severity;
        }

        /**
         * Returns the id in stored and shared data, for example {@code placeholderMissing}.
         *
         * @return the id
         */
        @NotNull
        public String id() {
            return this.id;
        }

        /**
         * Returns the severity of the check for a translated text; {@link #MAX_LENGTH} of a source text is a warning.
         *
         * @return the severity
         */
        @NotNull
        public Severity severity() {
            return this.severity;
        }
    }

    /**
     * One failed check of a text.
     *
     * @param check    the check
     * @param severity how serious it is; the check's own severity, except for the length of a source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Finding(@NotNull Check check, @NotNull Severity severity) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Finding {
            Objects.requireNonNull(check, "check");
            Objects.requireNonNull(severity, "severity");
        }

        /**
         * Tells whether the finding blocks confirming the text.
         *
         * @return {@code true} for an error
         */
        @Contract(pure = true)
        public boolean isError() {
            return this.severity == Severity.ERROR;
        }
    }

    /**
     * The placeholders and tags of a text, in text order.
     *
     * @param placeholders the placeholders, without escaped percent signs
     * @param tags         the tags
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Tokens(@NotNull List<String> placeholders, @NotNull List<String> tags) {

        /**
         * Scans a text as described on {@link TranslationChecks}.
         *
         * @param text the text
         * @return its tokens
         */
        @NotNull
        static Tokens of(@NotNull final String text) {
            final List<String> placeholders = new ArrayList<>();
            final List<String> tags = new ArrayList<>();
            final Matcher percent = PERCENT.matcher(text);
            final Matcher doubleBraces = DOUBLE_BRACES.matcher(text);
            final Matcher braces = BRACES.matcher(text);
            final Matcher printf = PRINTF.matcher(text);
            final Matcher tag = TAG.matcher(text);
            int index = 0;
            while (index < text.length()) {
                final char character = text.charAt(index);
                if (character == '%' && at(percent, index)) {
                    index = percent.end();
                } else if (character == '{' && at(doubleBraces, index)) {
                    placeholders.add(doubleBraces.group());
                    index = doubleBraces.end();
                } else if (character == '{' && at(braces, index)) {
                    placeholders.add(braces.group());
                    index = braces.end();
                } else if (character == '%' && at(printf, index)) {
                    placeholders.add(printf.group());
                    index = printf.end();
                } else if (character == '<' && at(tag, index)) {
                    tags.add(tag.group());
                    index = tag.end();
                } else {
                    index++;
                }
            }
            return new Tokens(placeholders, tags);
        }

        /**
         * Tells whether a pattern matches at a position.
         *
         * <p>The region always ends at the end of the text, so only its start moves.
         *
         * @param matcher the matcher of the pattern on the text
         * @param index   the position
         * @return {@code true} if the pattern matches starting exactly at {@code index}
         */
        private static boolean at(@NotNull final Matcher matcher, final int index) {
            matcher.region(index, matcher.regionEnd());
            return matcher.lookingAt();
        }
    }
}
