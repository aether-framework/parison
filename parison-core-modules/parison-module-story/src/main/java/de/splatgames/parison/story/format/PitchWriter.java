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

import de.splatgames.parison.story.api.arc.StoryRole;
import de.splatgames.parison.story.api.reading.ArcReading;
import de.splatgames.parison.story.api.reading.SlotProgress;
import de.splatgames.parison.story.api.reading.SlotReading;
import de.splatgames.parison.story.api.story.StoryContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Writes the pitch: what the story is about, for somebody who has a minute.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PitchWriter {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private PitchWriter() {
    }

    /**
     * Writes the entries.
     *
     * @param page the page to write on
     */
    static void write(@NotNull final StoryPage page) {
        final boolean story = page.hasStory();
        page.omissions().count(Label.ARCS_UNREAD, page.source().unreadArcs());
        final StoryContent head = page.source().reading().head();
        if (story) {
            page.section(2, Label.LOGLINE);
            page.file().add(page.answer(page.entry(), head.logline(), page.question("logline")));
            page.section(2, Label.SETTING);
            page.file().add(page.answer(page.entry(), head.setting(), page.question("setting")));
        }
        people(page, story, Label.LEAD, "lead", StoryRole.LEAD);
        people(page, story, Label.OPPOSITION, "opposition", StoryRole.OPPOSITION);
        if (story) {
            parts(page);
            page.ending().ifPresent(ending -> {
                page.section(2, Label.ENDING);
                page.file().add(page.entry().text(ending));
            });
        }
    }

    /**
     * Writes what is known about the characters with a role.
     *
     * @param page     the page to write on
     * @param story    whether the file can tell what the story document says
     * @param heading  the heading
     * @param question the id of the starter question about them
     * @param role     the role
     */
    private static void people(@NotNull final StoryPage page,
                               final boolean story,
                               @NotNull final Label heading,
                               @NotNull final String question,
                               @NotNull final StoryRole role) {
        final String typed = page.source().reading().head().answers().getOrDefault(question, "");
        final List<ArcReading> arcs = page.arcs(role);
        final boolean answered = !MarkdownText.isBlank(typed);
        if (!answered && arcs.isEmpty() && !story && page.source().unreadArcs() == 0) {
            return;
        }
        page.section(2, heading);
        if (answered) {
            page.file().add(page.entry().text(typed));
        }
        for (final ArcReading arc : arcs) {
            page.omissions().newer(arc.content().kept());
            final Entry entry = page.entry().heading(3, page.person(arc));
            field(page, entry, Label.WANT, arc.content().want());
            field(page, entry, Label.FLAW, arc.content().flaw());
            page.file().add(entry);
        }
        if (!answered && arcs.isEmpty()) {
            if (page.source().unreadArcs() > 0) {
                page.remark(Label.UNREAD_HERE);
            } else {
                page.file().add(page.answer(page.entry(), "", page.question(question)));
            }
        }
    }

    /**
     * Adds an answer about a character, or says that it is not yet written.
     *
     * @param page  the page to write on
     * @param entry the entry of the character
     * @param label what the answer is about
     * @param typed the typed answer
     */
    static void field(@NotNull final StoryPage page,
                      @NotNull final Entry entry,
                      @NotNull final Label label,
                      @NotNull final String typed) {
        if (MarkdownText.isBlank(typed)) {
            entry.remark(label, page.words(Label.NOT_WRITTEN));
        } else {
            entry.field(label, typed);
        }
    }

    /**
     * Writes the parts somebody has written, one line for each.
     *
     * @param page the page to write on
     */
    private static void parts(@NotNull final StoryPage page) {
        final List<String> items = new ArrayList<>();
        for (final SlotReading part : page.parts()) {
            if (part.progress() == SlotProgress.FILLED) {
                items.add(page.item(page.part(part), part.slot().answer()));
            }
        }
        page.section(2, Label.PARTS);
        if (items.isEmpty()) {
            page.file().add(page.entry().remark(page.gap(Label.NOT_WRITTEN, Optional.empty())));
        }
        page.file().items(items);
    }
}
