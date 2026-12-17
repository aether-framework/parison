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
package de.splatgames.parison.server.platform.legal.document.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The rules for the text of a legal document: how it is normalized, how its hash is computed and how placeholders
 * are found.
 *
 * <p>The hash is what an agreement records: the SHA-256 of the normalized Markdown in lower-case hex. Normalizing
 * turns CRLF and CR line ends into LF and strips leading and trailing white space, so the same text saved from two
 * editors has the same hash.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LegalTexts {

    /**
     * A placeholder of a template, such as {@code [[operator]]}.
     */
    @NotNull
    private static final Pattern PLACEHOLDER = Pattern.compile("\\[\\[([^\\]\\n]{1,64})]]");

    /**
     * The deepest nesting of quotes and lists a published text may have.
     */
    private static final int MAX_NESTING = 100;

    /**
     * The limit of the squared numbers of emphasis marks, summed over the paragraphs: what one paragraph with 2,000
     * marks has. Matching the marks of a paragraph costs a reader's page about the square of their number.
     */
    private static final long MAX_EMPHASIS_COST = 4_000_000;

    /**
     * Not instantiable.
     */
    private LegalTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Normalizes a text: LF line ends, no leading or trailing white space.
     *
     * @param text the text
     * @return the normalized text
     */
    @NotNull
    public static String normalize(@NotNull final String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n').strip();
    }

    /**
     * Computes the hash of a text after normalizing it.
     *
     * @param text the text
     * @return the SHA-256 of the normalized text in lower-case hex
     */
    @NotNull
    public static String sha256(@NotNull final String text) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalize(text).getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("every Java runtime has SHA-256", impossible);
        }
    }

    /**
     * Tells whether a text is too much work for the page that shows it: quotes and lists nested deeper than 100
     * levels, or paragraphs with thousands of emphasis marks. Markdown readers nest and match without a limit, so such
     * a text ends their stack or holds the page for seconds, for everyone who has to agree to it.
     *
     * <p>An estimate from above: it may count white space inside a code block as nesting, never too little. The
     * editor's preview counts the same way.
     *
     * @param text the text
     * @return {@code true} if a reader's page may fail to show it
     */
    public static boolean tooComplex(@NotNull final String text) {
        long cost = 0;
        long marks = 0;
        for (final String line : normalize(text).split("\n", -1)) {
            if (line.isBlank()) {
                cost += marks * marks;
                marks = 0;
                continue;
            }
            if (nesting(line) > MAX_NESTING) {
                return true;
            }
            marks += emphasisMarks(line);
        }
        return cost + marks * marks > MAX_EMPHASIS_COST;
    }

    /**
     * Counts the levels a line can open or continue: its quote and list markers, and one for every two columns of
     * white space before them.
     *
     * @param line the line
     * @return the levels, counted no further than just above the limit; {@code 0} for a line without markers
     */
    private static int nesting(@NotNull final String line) {
        int markers = 0;
        int columns = 0;
        int at = 0;
        while (at < line.length() && markers <= MAX_NESTING) {
            final char sign = line.charAt(at);
            if (sign == ' ' || sign == '\t') {
                columns += sign == ' ' ? 1 : 4;
                at++;
                continue;
            }
            final int end = markerEnd(line, at);
            if (end < 0) {
                break;
            }
            markers++;
            // The one space after a marker belongs to it.
            at = end < line.length() && line.charAt(end) == ' ' ? end + 1 : end;
        }
        return markers == 0 ? 0 : markers + columns / 2;
    }

    /**
     * Finds the end of a quote or list marker.
     *
     * @param line the line
     * @param at   where the marker would begin
     * @return the place after the marker, or {@code -1} if there is none
     */
    private static int markerEnd(@NotNull final String line, final int at) {
        final char sign = line.charAt(at);
        if (sign == '>') {
            return at + 1;
        }
        int end = at;
        if (sign == '-' || sign == '*' || sign == '+') {
            if (sign != '+' && onlyRule(line, at, sign)) {
                return -1;
            }
            end++;
        } else {
            while (end < line.length() && end - at < 9 && line.charAt(end) >= '0' && line.charAt(end) <= '9') {
                end++;
            }
            if (end == at || end == line.length() || (line.charAt(end) != '.' && line.charAt(end) != ')')) {
                return -1;
            }
            end++;
        }
        return end == line.length() || line.charAt(end) == ' ' || line.charAt(end) == '\t' ? end : -1;
    }

    /**
     * Tells whether the rest of a line is a thematic break, such as {@code - - -}, and no list.
     *
     * @param line the line
     * @param from where the rest begins
     * @param sign the sign of the break
     * @return {@code true} if nothing but three or more of the sign and white space follows
     */
    private static boolean onlyRule(@NotNull final String line, final int from, final char sign) {
        int count = 0;
        for (int at = from; at < line.length(); at++) {
            if (line.charAt(at) == sign) {
                count++;
            } else if (line.charAt(at) != ' ' && line.charAt(at) != '\t') {
                return false;
            }
        }
        return count >= 3;
    }

    /**
     * Counts the runs of emphasis signs in a line: {@code **bold**} has two.
     *
     * @param line the line
     * @return the number of runs of {@code *}, {@code _} and {@code ~}
     */
    private static int emphasisMarks(@NotNull final String line) {
        int runs = 0;
        char before = ' ';
        for (int at = 0; at < line.length(); at++) {
            final char sign = line.charAt(at);
            if (sign != before && (sign == '*' || sign == '_' || sign == '~')) {
                runs++;
            }
            before = sign;
        }
        return runs;
    }

    /**
     * Finds the placeholders in a text.
     *
     * @param text the text
     * @return the distinct placeholder names without brackets, in order of appearance
     */
    @NotNull
    @Unmodifiable
    public static List<String> placeholders(@NotNull final String text) {
        final Set<String> found = new LinkedHashSet<>();
        final Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1).strip());
        }
        return List.copyOf(new ArrayList<>(found));
    }
}
