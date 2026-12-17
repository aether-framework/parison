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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Turns text a person typed into Markdown that shows exactly this text and nothing else.
 *
 * <p>Every character that CommonMark or a common extension of it gives a meaning is written so that it only stands for
 * itself, so a typed text never starts a heading, a list, a table, a link, an image or HTML. A web address or an
 * e-mail address stays readable and does not become a link. Marks that turn the direction of writing keep working
 * inside the line they were typed in and end with it, so they cannot turn what follows around.
 *
 * <p>What cannot be shown in a text file, a control character or half of a surrogate pair, becomes the replacement
 * character U+FFFD. Every other character is kept.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkdownText {

    /**
     * What stands at the end of a shortened text.
     */
    static final char ELLIPSIS = '…';

    /**
     * Every way a typed text ends a line.
     */
    private static final Pattern LINE_END = Pattern.compile("\r\n|[\r\n\u000B\f\u0085\u2028\u2029]");

    /**
     * The characters that are written with a backslash wherever they stand.
     */
    private static final String ESCAPED = "\\`*_[]{}|~$^#";

    /**
     * The characters that only mean something at the start of a line.
     */
    private static final String ESCAPED_FIRST = "+-=:";

    /**
     * A number at the start of a line that would begin a numbered list.
     */
    private static final Pattern NUMBERED = Pattern.compile("^([0-9]+)([.)])");

    /**
     * What many readers of Markdown turn into a link without any markup.
     */
    private static final Pattern ADDRESS = Pattern.compile("(?i)(?<!\\\\):(?=//)|(?<=www)\\.|@");

    /**
     * Begins a piece of text that overrides or embeds a direction of writing, ended by {@link #POP_DIRECTION}.
     */
    private static final String EMBEDDINGS = "\u202A\u202B\u202D\u202E";

    /**
     * Begins a piece of text with its own direction of writing, ended by {@link #POP_ISOLATE}.
     */
    private static final String ISOLATES = "\u2066\u2067\u2068";

    /**
     * Ends an embedding.
     */
    private static final char POP_DIRECTION = '\u202C';

    /**
     * Ends an isolate.
     */
    private static final char POP_ISOLATE = '\u2069';

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private MarkdownText() {
    }

    /**
     * Tells whether there is nothing to show of a text.
     *
     * @param text the typed text
     * @return whether it has nothing but white space and line ends
     */
    static boolean isBlank(@NotNull final String text) {
        return trimmed(text).isBlank();
    }

    /**
     * Returns a text as one line of Markdown; its line ends become spaces.
     *
     * @param text the typed text
     * @return the Markdown without a line end, empty if the text has nothing but spaces, tabs and line ends
     */
    @NotNull
    static String line(@NotNull final String text) {
        return escaped(trimmed(text));
    }

    /**
     * Prepares a text to stand between others in one line: it has no line end, and turns the direction of writing only
     * for itself. It is not Markdown yet.
     *
     * @param text the typed text
     * @return the text for a part of a line
     */
    @NotNull
    static String part(@NotNull final String text) {
        return balanced(trimmed(text));
    }

    /**
     * Returns the first characters of a text as one line of Markdown.
     *
     * @param text the typed text
     * @param most the most characters of the text to keep, an ellipsis not counted
     * @return the Markdown without a line end, with an ellipsis if something is missing
     */
    @NotNull
    static String shortened(@NotNull final String text, final int most) {
        final String line = trimmed(text);
        return isLonger(text, most)
                ? escaped(trimmed(line.substring(0, line.offsetByCodePoints(0, most))) + ELLIPSIS)
                : escaped(line);
    }

    /**
     * Tells whether {@link #shortened(String, int)} leaves something out.
     *
     * @param text the typed text
     * @param most the most characters to keep
     * @return whether the text is longer
     */
    static boolean isLonger(@NotNull final String text, final int most) {
        final String line = trimmed(text);
        return line.codePointCount(0, line.length()) > most;
    }

    /**
     * Returns a text as paragraphs of Markdown: an empty line starts a new paragraph, every other line end stays a
     * line end.
     *
     * @param text the typed text
     * @return the paragraphs, none of them empty and none with an empty line; empty if the text has no visible line
     */
    @NotNull
    static List<String> paragraphs(@NotNull final String text) {
        final List<String> paragraphs = new ArrayList<>();
        final StringBuilder paragraph = new StringBuilder();
        for (final String line : LINE_END.split(text, -1)) {
            if (isEmpty(line)) {
                finish(paragraph, paragraphs);
                continue;
            }
            if (!paragraph.isEmpty()) {
                paragraph.append("\\\n");
            }
            paragraph.append(escaped(line));
        }
        finish(paragraph, paragraphs);
        return List.copyOf(paragraphs);
    }

    /**
     * Ends a paragraph.
     *
     * @param paragraph  the paragraph being written, empty afterwards
     * @param paragraphs where it goes unless it is empty
     */
    private static void finish(@NotNull final StringBuilder paragraph, @NotNull final List<String> paragraphs) {
        if (!paragraph.isEmpty()) {
            paragraphs.add(paragraph.toString());
            paragraph.setLength(0);
        }
    }

    /**
     * Puts a text on one line without spaces and tabs around it.
     *
     * @param text the typed text
     * @return the line
     */
    @NotNull
    private static String trimmed(@NotNull final String text) {
        final String line = LINE_END.matcher(text).replaceAll(" ");
        int start = 0;
        int end = line.length();
        while (start < end && isGap(line.charAt(start))) {
            start++;
        }
        while (end > start && isGap(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(start, end);
    }

    /**
     * Tells whether Markdown takes a line for an empty one.
     *
     * @param line the line
     * @return whether it has nothing but spaces and tabs
     */
    private static boolean isEmpty(@NotNull final String line) {
        return line.chars().allMatch(MarkdownText::isGap);
    }

    /**
     * Tells whether Markdown drops a character at the start and the end of a line.
     *
     * @param character the character
     * @return whether it is a space or a tab
     */
    private static boolean isGap(final int character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Writes one line so that it only stands for itself.
     *
     * @param raw the line, without line ends
     * @return the Markdown
     */
    @NotNull
    private static String escaped(@NotNull final String raw) {
        final String line = balanced(printable(raw));
        final StringBuilder out = new StringBuilder(line.length() + 16);
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (isGap(character) && (index == 0 || index == line.length() - 1)) {
                out.append("&#").append((int) character).append(';');
            } else if (character == '<') {
                out.append("&lt;");
            } else if (character == '>') {
                out.append("&gt;");
            } else if (character == '&' && startsEntity(line, index + 1)) {
                out.append("&amp;");
            } else {
                if (ESCAPED.indexOf(character) >= 0 || (index == 0 && ESCAPED_FIRST.indexOf(character) >= 0)) {
                    out.append('\\');
                }
                out.append(character);
            }
        }
        final String unlinked = ADDRESS.matcher(out).replaceAll(found -> "\\\\" + found.group());
        return NUMBERED.matcher(unlinked).replaceFirst("$1\\\\$2");
    }

    /**
     * Tells whether an ampersand could begin an entity.
     *
     * @param line  the line
     * @param after the place after the ampersand
     * @return whether a letter or a number sign follows
     */
    private static boolean startsEntity(@NotNull final String line, final int after) {
        if (after >= line.length()) {
            return false;
        }
        final char next = line.charAt(after);
        return next == '#' || (next >= 'a' && next <= 'z') || (next >= 'A' && next <= 'Z');
    }

    /**
     * Replaces what has no place in a text file.
     *
     * @param line the line
     * @return the line, as long as before
     */
    @NotNull
    private static String printable(@NotNull final String line) {
        final StringBuilder out = new StringBuilder(line);
        for (int index = 0; index < out.length(); index++) {
            final char character = out.charAt(index);
            if (Character.isHighSurrogate(character) && index + 1 < out.length()
                    && Character.isLowSurrogate(out.charAt(index + 1))) {
                index++;
            } else if (Character.isSurrogate(character) || (Character.isISOControl(character)
                    && character != '\t')) {
                out.setCharAt(index, '�');
            }
        }
        return out.toString();
    }

    /**
     * Ends every change of the direction of writing that a line begins and does not end itself.
     *
     * @param line the line
     * @return the line with what it lacks at its end
     */
    @NotNull
    private static String balanced(@NotNull final String line) {
        final Deque<Character> open = new ArrayDeque<>();
        int isolates = 0;
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (EMBEDDINGS.indexOf(character) >= 0) {
                open.push(POP_DIRECTION);
            } else if (ISOLATES.indexOf(character) >= 0) {
                open.push(POP_ISOLATE);
                isolates++;
            } else if (character == POP_DIRECTION && !open.isEmpty() && open.peek() == POP_DIRECTION) {
                open.pop();
            } else if (character == POP_ISOLATE && isolates > 0) {
                isolates--;
                while (open.pop() != POP_ISOLATE) {
                    // An isolate that ends also ends the embeddings inside it.
                }
            }
        }
        final StringBuilder out = new StringBuilder(line);
        open.forEach(out::append);
        return out.toString();
    }
}
