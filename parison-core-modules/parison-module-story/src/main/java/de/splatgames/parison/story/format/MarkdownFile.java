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
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * A Markdown file that grows entry by entry up to a limit.
 *
 * <p>An entry is in the file whole or not at all. After the first one without room nothing further is written, so the
 * file ends at a clear place and not with holes; {@link #left()} counts what is missing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkdownFile {

    /**
     * The most characters of a table's cell. A longer text is shortened.
     */
    static final int CELL = 200;

    /**
     * The most characters of the entries together.
     */
    private final int most;

    /**
     * The entries so far.
     */
    private final StringBuilder body = new StringBuilder();

    /**
     * How many entries had no room.
     */
    private int left;

    /**
     * Whether something had no room, so nothing further is written.
     */
    private boolean full;

    /**
     * Creates an empty file.
     *
     * @param most the most characters of the entries together
     */
    MarkdownFile(final int most) {
        this.most = most;
    }

    /**
     * Adds an entry if there is room.
     *
     * @param entry the entry
     */
    void add(@NotNull final Entry entry) {
        if (!this.fits(entry.markdown(), "\n\n")) {
            this.left++;
        }
    }

    /**
     * Adds a heading, which is not counted if there is no room.
     *
     * @param heading the entry with the heading
     */
    void section(@NotNull final Entry heading) {
        this.fits(heading.markdown(), "\n\n");
    }

    /**
     * Adds a list, each item an entry of its own.
     *
     * @param items the Markdown of the items
     */
    void items(@NotNull final List<String> items) {
        String before = "\n\n";
        for (final String item : items) {
            if (this.fits("- " + item, before)) {
                before = "\n";
            } else {
                this.left++;
            }
        }
    }

    /**
     * Adds a table, each row an entry of its own.
     *
     * @param head the text of the column headings
     * @param rows the text of the cells, as many in every row as there are columns
     */
    void table(@NotNull final List<String> head, @NotNull final List<List<String>> rows) {
        final String columns = row(head) + "\n" + "| --- ".repeat(head.size()) + "|";
        if (!this.fits(columns, "\n\n")) {
            this.left += rows.size();
            return;
        }
        for (final List<String> row : rows) {
            if (!this.fits(row(row), "\n")) {
                this.left++;
            }
        }
    }

    /**
     * Returns how many entries had no room.
     *
     * @return the number, 0 if the file has everything
     */
    int left() {
        return this.left;
    }

    /**
     * Returns the file with what goes before its entries.
     *
     * @param top the entry at the top
     * @return the text of the file, ending with one line end
     */
    @NotNull
    String below(@NotNull final Entry top) {
        return top.markdown() + this.body + "\n";
    }

    /**
     * Writes a row of a table.
     *
     * @param cells the text of the cells
     * @return the Markdown
     */
    @NotNull
    private static String row(@NotNull final List<String> cells) {
        return cells.stream().map(cell -> MarkdownText.shortened(cell, CELL))
                .collect(Collectors.joining(" | ", "| ", " |"));
    }

    /**
     * Writes something if nothing was left out before it and there is room.
     *
     * @param markdown what to write
     * @param before   the line ends before it
     * @return whether it is in the file
     */
    private boolean fits(@NotNull final String markdown, @NotNull final String before) {
        this.full |= this.body.length() + before.length() + markdown.length() > this.most;
        if (this.full) {
            return false;
        }
        this.body.append(before).append(markdown);
        return true;
    }
}
