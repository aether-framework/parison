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
 * Something a file shows as a whole or not at all, such as one moment with everything written about it.
 *
 * <p>Every text goes through {@link MarkdownText} here, so whoever writes a file never writes markup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Entry {

    /**
     * The most characters of a heading. A longer one is shortened, and the whole text follows below it.
     */
    static final int HEADING = 200;

    /**
     * The language of the labels.
     */
    private final FileLanguage language;

    /**
     * The Markdown so far, without a line end at its end.
     */
    private final StringBuilder markdown = new StringBuilder();

    /**
     * Creates an empty entry.
     *
     * @param language the language of the labels
     */
    Entry(@NotNull final FileLanguage language) {
        this.language = language;
    }

    /**
     * Adds a heading.
     *
     * @param level the level, from 1
     * @param text  what it says
     * @return this entry
     */
    @NotNull
    Entry heading(final int level, @NotNull final String text) {
        return this.heading(level, "", text);
    }

    /**
     * Adds a heading with a number before it.
     *
     * @param level  the level, from 1
     * @param number the number
     * @param text   what it says
     * @return this entry
     */
    @NotNull
    Entry numbered(final int level, final int number, @NotNull final String text) {
        return this.heading(level, number + ". ", text);
    }

    /**
     * Adds a text with its paragraphs and line ends.
     *
     * @param typed the typed text
     * @return this entry
     */
    @NotNull
    Entry text(@NotNull final String typed) {
        MarkdownText.paragraphs(typed).forEach(this::block);
        return this;
    }

    /**
     * Adds a text with a label before its first line, or nothing if the text is blank.
     *
     * @param label the label
     * @param typed the typed text
     * @return this entry
     */
    @NotNull
    Entry field(@NotNull final Label label, @NotNull final String typed) {
        if (MarkdownText.isBlank(typed)) {
            return this;
        }
        final List<String> paragraphs = MarkdownText.paragraphs(typed);
        this.block(this.bold(label.in(this.language)) + " " + paragraphs.getFirst());
        paragraphs.subList(1, paragraphs.size()).forEach(this::block);
        return this;
    }

    /**
     * Adds a label with a remark of the file after it, set apart from what people typed.
     *
     * @param label  the label
     * @param remark the remark
     * @return this entry
     */
    @NotNull
    Entry remark(@NotNull final Label label, @NotNull final String remark) {
        return this.block(this.bold(label.in(this.language)) + " " + italic(remark));
    }

    /**
     * Adds a remark of the file, set apart from what people typed.
     *
     * @param remark the remark
     * @return this entry
     */
    @NotNull
    Entry remark(@NotNull final String remark) {
        return this.block(italic(remark));
    }

    /**
     * Adds a label with a list below it.
     *
     * @param label the label
     * @param items the text of the items
     * @return this entry
     */
    @NotNull
    Entry list(@NotNull final Label label, @NotNull final List<String> items) {
        this.block(this.bold(label.in(this.language)));
        return this.block(items.stream().map(item -> "- " + MarkdownText.line(item)).collect(Collectors.joining("\n")));
    }

    /**
     * Returns the Markdown.
     *
     * @return the blocks with an empty line between them
     */
    @NotNull
    String markdown() {
        return this.markdown.toString();
    }

    /**
     * Writes a label with the colon of the language.
     *
     * @param label the words
     * @return the Markdown
     */
    @NotNull
    private String bold(@NotNull final String label) {
        return bold(label, this.language);
    }

    /**
     * Writes a label with the colon of a language.
     *
     * @param label    the words, not blank
     * @param language the language
     * @return the Markdown
     */
    @NotNull
    static String bold(@NotNull final String label, @NotNull final FileLanguage language) {
        return "**" + MarkdownText.line(label) + language.colon() + "**";
    }

    /**
     * Writes a remark.
     *
     * @param remark the words, not blank
     * @return the Markdown
     */
    @NotNull
    private static String italic(@NotNull final String remark) {
        return "_" + MarkdownText.line(remark) + "_";
    }

    /**
     * Adds a heading, and below it the whole text if it is too long for one.
     *
     * @param level  the level
     * @param number what stands before the text
     * @param text   what it says
     * @return this entry
     */
    @NotNull
    private Entry heading(final int level, @NotNull final String number, @NotNull final String text) {
        this.block("#".repeat(level) + " " + number + MarkdownText.shortened(text, HEADING));
        return MarkdownText.isLonger(text, HEADING) ? this.text(text) : this;
    }

    /**
     * Adds a block.
     *
     * @param block the Markdown
     * @return this entry
     */
    @NotNull
    private Entry block(@NotNull final String block) {
        if (!this.markdown.isEmpty()) {
            this.markdown.append("\n\n");
        }
        this.markdown.append(block);
        return this;
    }
}
