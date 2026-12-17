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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Reads Markdown back the way a reader of it would, knowing only the specification and nothing of the writer.
 *
 * <p>It refuses every character that could mean something, so a text that comes back from it unchanged shows as
 * exactly that text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShownMarkdown {

    /**
     * What ends a typed line.
     */
    static final String LINE_ENDS = "\r\n|\r|\n|\u000B|\f|\u0085|\u2028|\u2029";

    /**
     * A line that would begin something other than a paragraph.
     */
    private static final Pattern BLOCK = Pattern.compile("^(?:[-+=:#>|`~*_]|[0-9]+[.)]|[ \\t]).*", Pattern.DOTALL);

    /**
     * What begins an entity.
     */
    private static final Pattern ENTITY = Pattern.compile("&(?:#32|#9|lt|gt|amp);");

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ShownMarkdown() {
    }

    /**
     * Returns the text one line of Markdown shows.
     *
     * @param markdown the line
     * @return the text
     * @throws AssertionError if a character of the line would mean something
     */
    @NotNull
    static String text(@NotNull final String markdown) {
        final StringBuilder out = new StringBuilder();
        for (int index = 0; index < markdown.length(); index++) {
            final char character = markdown.charAt(index);
            if (character == '\\') {
                index++;
                if (index == markdown.length() || !isPunctuation(markdown.charAt(index))) {
                    throw new AssertionError("A backslash escapes nothing in: " + markdown);
                }
                out.append(markdown.charAt(index));
            } else if (character == '&') {
                final Matcher entity = ENTITY.matcher(markdown).region(index, markdown.length());
                if (entity.lookingAt()) {
                    out.append(switch (entity.group()) {
                        case "&#32;" -> ' ';
                        case "&#9;" -> '\t';
                        case "&lt;" -> '<';
                        case "&gt;" -> '>';
                        default -> '&';
                    });
                    index = entity.end() - 1;
                } else if (markdown.substring(index + 1).matches("(?s)[#A-Za-z].*")) {
                    throw new AssertionError("An entity nobody wrote in: " + markdown);
                } else {
                    out.append('&');
                }
            } else if ("`*_[]{}|~$^#<>\r\n".indexOf(character) >= 0) {
                throw new AssertionError("A bare " + character + " in: " + markdown);
            } else {
                out.append(character);
            }
        }
        return out.toString();
    }

    /**
     * Returns the lines a paragraph shows.
     *
     * @param paragraph the Markdown of the paragraph
     * @return the lines
     * @throws AssertionError if the paragraph would not be shown as one, or a character in it would mean something
     */
    @NotNull
    static List<String> lines(@NotNull final String paragraph) {
        final List<String> lines = new ArrayList<>();
        final String[] written = paragraph.split("\n", -1);
        for (int index = 0; index < written.length; index++) {
            String line = written[index];
            if (index < written.length - 1) {
                if (!line.endsWith("\\")) {
                    throw new AssertionError("A line end that is not shown in: " + paragraph);
                }
                line = line.substring(0, line.length() - 1);
            }
            if (line.isEmpty() || BLOCK.matcher(line).matches() || line.matches("(?s).*[ \t]")) {
                throw new AssertionError("Not the line of a paragraph: " + line);
            }
            lines.add(text(line));
        }
        return lines;
    }

    /**
     * Returns the paragraphs a typed text should show as: its lines in groups between the empty ones.
     *
     * @param typed the typed text
     * @return the lines of each paragraph
     */
    @NotNull
    static List<List<String>> expected(@NotNull final String typed) {
        final List<List<String>> paragraphs = new ArrayList<>();
        List<String> paragraph = new ArrayList<>();
        for (final String line : typed.split(LINE_ENDS, -1)) {
            if (line.matches("[ \t]*")) {
                if (!paragraph.isEmpty()) {
                    paragraphs.add(paragraph);
                    paragraph = new ArrayList<>();
                }
            } else {
                paragraph.add(printable(line));
            }
        }
        if (!paragraph.isEmpty()) {
            paragraphs.add(paragraph);
        }
        return paragraphs;
    }

    /**
     * Returns what a file can show of a line: control characters and halves of pairs as U+FFFD.
     *
     * @param line the line
     * @return the line
     */
    @NotNull
    static String printable(@NotNull final String line) {
        final StringBuilder out = new StringBuilder();
        line.codePoints().forEach(point -> out.appendCodePoint(
                (point < 32 && point != 9) || (point >= 127 && point < 160) || (point >= 0xD800 && point < 0xE000)
                        ? 0xFFFD : point));
        return out.toString();
    }

    /**
     * Tells whether Markdown lets a backslash escape a character.
     *
     * @param character the character
     * @return whether it is ASCII punctuation
     */
    private static boolean isPunctuation(final char character) {
        return character > ' ' && character < 127 && !Character.isLetterOrDigit(character);
    }
}
