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
 * Reads a file back as a person sees it, without any code of the writer: one string for each line that is shown, with
 * what it is in front.
 *
 * <p>A heading is {@code "## text"} or {@code "### 1. text"}, a label is {@code "**label:**"} and stands before what it
 * names, a remark is {@code "_text_"}, an entry of a list {@code "- text"} and a row of a table {@code "| a | b |"}.
 * Everything else is a typed line. A character that would mean something else is an error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShownFile {

    /**
     * Text in which every character with a meaning is escaped.
     */
    private static final String PLAIN = "((?:[^\\\\\\n]|\\\\.)*?)";

    /**
     * A heading.
     */
    private static final Pattern HEADING = Pattern.compile("(#{1,3} (?:[0-9]+\\. )?)" + PLAIN);

    /**
     * A label with what it names.
     */
    private static final Pattern LABEL = Pattern.compile("\\*\\*" + PLAIN + "[:：]\\*\\*(?: (.*))?", Pattern.DOTALL);

    /**
     * A remark.
     */
    private static final Pattern REMARK = Pattern.compile("_" + PLAIN + "_");

    /**
     * What turns the direction of writing.
     */
    private static final Pattern DIRECTIONS = Pattern.compile("[\u202A-\u202E\u2066-\u2069]");

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ShownFile() {
    }

    /**
     * Reads a file.
     *
     * @param markdown the file
     * @return what is shown, line by line, without marks for the direction of writing
     * @throws AssertionError if something in it has a meaning the writer never uses
     */
    @NotNull
    static List<String> read(@NotNull final String markdown) {
        if (!markdown.endsWith("\n") || markdown.endsWith("\n\n")) {
            throw new AssertionError("A file ends with one line end");
        }
        final List<String> shown = new ArrayList<>();
        for (final String block : markdown.substring(0, markdown.length() - 1).split("\n\n", -1)) {
            final Matcher heading = HEADING.matcher(block);
            if (heading.matches()) {
                shown.add(heading.group(1) + ShownMarkdown.text(heading.group(2)));
            } else if (block.startsWith("- ")) {
                for (final String item : block.split("\n", -1)) {
                    if (!item.startsWith("- ")) {
                        throw new AssertionError("Not an entry of a list: " + item);
                    }
                    shown.add("- " + String.join(" ", labeled(item.substring(2))));
                }
            } else if (block.startsWith("| ")) {
                for (final String row : block.split("\n", -1)) {
                    shown.add(row(row));
                }
            } else {
                shown.addAll(labeled(block));
            }
        }
        return shown.stream().map(ShownFile::undirected).toList();
    }

    /**
     * Drops the marks for the direction of writing.
     *
     * @param text a text
     * @return the text without them
     */
    @NotNull
    static String undirected(@NotNull final String text) {
        return DIRECTIONS.matcher(text).replaceAll("");
    }

    /**
     * Reads a paragraph, which may begin with a label and may be a remark.
     *
     * @param block the paragraph
     * @return what is shown
     */
    @NotNull
    private static List<String> labeled(@NotNull final String block) {
        final List<String> shown = new ArrayList<>();
        final Matcher label = LABEL.matcher(block);
        String rest = block;
        if (label.matches()) {
            shown.add("**" + ShownMarkdown.text(label.group(1)) + ":**");
            rest = label.group(2);
        }
        if (rest != null) {
            final Matcher remark = REMARK.matcher(rest);
            if (remark.matches()) {
                shown.add("_" + ShownMarkdown.text(remark.group(1)) + "_");
            } else {
                shown.addAll(ShownMarkdown.lines(rest));
            }
        }
        return shown;
    }

    /**
     * Reads a row of a table.
     *
     * @param row the row
     * @return its cells
     */
    @NotNull
    private static String row(@NotNull final String row) {
        if (!row.startsWith("| ") || !row.endsWith(" |")) {
            throw new AssertionError("Not a row of a table: " + row);
        }
        final StringBuilder shown = new StringBuilder("|");
        for (final String cell : row.substring(2, row.length() - 2).split(" \\| ", -1)) {
            shown.append(' ').append(ShownMarkdown.text(cell)).append(" |");
        }
        return shown.toString();
    }
}
