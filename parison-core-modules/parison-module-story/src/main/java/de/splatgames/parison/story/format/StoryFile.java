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

import de.splatgames.parison.story.format.StoryPage.Written;
import org.jetbrains.annotations.NotNull;

/**
 * The files a story can be handed on as.
 *
 * <p>A file only depends on its source and the language: the same story gives the same text on every machine, whatever
 * its time zone, its language settings or the order its documents were loaded in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum StoryFile {

    /**
     * What the story is about, on a page.
     */
    PITCH("pitch.md"),

    /**
     * Everything written about the story.
     */
    BIBLE("story-bible.md"),

    /**
     * What is settled, what is open and what is worth a look.
     */
    STATUS("status.md");

    /**
     * The most characters the entries of a file have together.
     */
    static final int MOST = 4_000_000;

    /**
     * The name of the file.
     */
    private final String path;

    /**
     * Creates a file.
     *
     * @param path its name
     */
    StoryFile(@NotNull final String path) {
        this.path = path;
    }

    /**
     * Returns the name of the file.
     *
     * @return the name, the same in every language
     */
    @NotNull
    String path() {
        return this.path;
    }

    /**
     * Writes the file.
     *
     * @param source   what it is written from
     * @param language the language of everything nobody typed
     * @return the text, and whether it has everything
     */
    @NotNull
    Written write(@NotNull final StorySource source, @NotNull final FileLanguage language) {
        return this.write(source, language, MOST);
    }

    /**
     * Writes the file up to a length.
     *
     * @param source   what it is written from
     * @param language the language of everything nobody typed
     * @param most     the most characters of its entries together
     * @return the text, and whether it has everything
     */
    @NotNull
    Written write(@NotNull final StorySource source, @NotNull final FileLanguage language, final int most) {
        final StoryPage page = new StoryPage(source, language, most);
        return switch (this) {
            case PITCH -> {
                PitchWriter.write(page);
                yield page.finish(Label.PITCH);
            }
            case BIBLE -> {
                BibleWriter.write(page);
                yield page.finish(Label.BIBLE);
            }
            case STATUS -> {
                StatusWriter.write(page);
                yield page.finish(Label.STATUS);
            }
        };
    }
}
