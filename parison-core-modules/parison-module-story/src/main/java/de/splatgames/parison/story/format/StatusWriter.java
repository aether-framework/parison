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

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.reading.Counts;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Presence;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.api.reading.SlotReading;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Writes the status overview: what is settled, what is open and what is worth a look.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StatusWriter {

    /**
     * The page to write on.
     */
    private final StoryPage page;

    /**
     * Creates a writer.
     *
     * @param page the page to write on
     */
    private StatusWriter(@NotNull final StoryPage page) {
        this.page = page;
    }

    /**
     * Writes the entries.
     *
     * @param page the page to write on
     */
    static void write(@NotNull final StoryPage page) {
        final StatusWriter writer = new StatusWriter(page);
        final boolean story = page.hasStory();
        page.omissions().count(Label.POINTS_UNREAD, page.source().unreadPoints());
        page.omissions().count(Label.ARCS_UNREAD, page.source().unreadArcs());
        final List<SlotReading> parts = story ? page.parts() : List.of();
        writer.counts(story, parts);
        if (story) {
            writer.parts(parts);
        }
        writer.findings();
        writer.moments();
        writer.people();
    }

    /**
     * Writes how much there is of everything.
     *
     * @param story whether the file can tell what the story document says
     * @param parts the parts of the story
     */
    private void counts(final boolean story, @NotNull final List<SlotReading> parts) {
        final Counts counts = this.page.source().reading().counts();
        final List<List<String>> rows = new ArrayList<>();
        this.row(rows, Label.COUNT_MOMENTS, counts.points());
        this.row(rows, Label.STATE_IDEA, counts.ideas());
        this.row(rows, Label.STATE_DRAFTED, counts.drafted());
        this.row(rows, Label.STATE_AGREED, counts.agreed());
        this.row(rows, Label.COUNT_IN_GAME, counts.planned());
        if (story) {
            this.row(rows, Label.COUNT_PARTS, parts.size());
            this.row(rows, Label.THREADS, counts.threads());
        }
        this.row(rows, Label.COUNT_PEOPLE, counts.people());
        this.row(rows, Label.COUNT_ARCS, counts.arcs());
        this.page.section(2, Label.COUNTS);
        this.page.file().table(List.of(this.page.words(Label.COUNTED), this.page.words(Label.COUNT)), rows);
    }

    /**
     * Adds a count.
     *
     * @param rows  the rows so far
     * @param label what is counted
     * @param count how many there are
     */
    private void row(@NotNull final List<List<String>> rows, @NotNull final Label label, final int count) {
        rows.add(List.of(this.page.words(label), Integer.toString(count)));
    }

    /**
     * Writes which parts of the story are written.
     *
     * @param parts the parts
     */
    private void parts(@NotNull final List<SlotReading> parts) {
        this.page.section(2, Label.PARTS);
        if (parts.isEmpty()) {
            this.page.remark(Label.SHAPE_NONE);
            return;
        }
        this.page.file().table(List.of(this.page.words(Label.PART), this.page.words(Label.PROGRESS)),
                parts.stream().map(part -> List.of(this.page.part(part), this.page.words(switch (part.progress()) {
                    case FILLED -> Label.WRITTEN;
                    case LATER -> Label.LATER;
                    case OPEN -> Label.OPEN;
                }))).toList());
    }

    /**
     * Writes what is worth a look. Nothing is checked against a story of which a part is unknown.
     */
    private void findings() {
        final Reading reading = this.page.source().reading();
        this.page.section(2, Label.FINDINGS);
        if (!this.page.source().isWhole()) {
            this.page.remark(Label.NOT_CHECKED);
        } else if (reading.findings().isEmpty()) {
            this.page.remark(Label.FINDINGS_NONE);
        } else {
            this.page.file().items(reading.findings().stream()
                    .map(finding -> MarkdownText.line(finding.text(this.page.language().tag()))).toList());
        }
    }

    /**
     * Writes the moments that are not settled and then the ones that are, both in the order of the story.
     */
    private void moments() {
        final List<PointReading> points = this.page.source().reading().points();
        final boolean unread = this.page.source().unreadPoints() > 0;
        final List<PointReading> settled = points.stream()
                .filter(point -> point.content().state().equals(Agreement.AGREED)).toList();
        final List<PointReading> open = points.stream()
                .filter(point -> !point.content().state().equals(Agreement.AGREED)).toList();
        this.page.section(2, Label.UNSETTLED);
        if (open.isEmpty()) {
            this.page.remark(unread ? Label.UNREAD_HERE : points.isEmpty() ? Label.MOMENTS_NONE
                    : Label.UNSETTLED_NONE);
        } else {
            this.table(open, true);
        }
        this.page.section(2, Label.SETTLED);
        if (settled.isEmpty()) {
            this.page.remark(unread ? Label.UNREAD_HERE : Label.SETTLED_NONE);
        } else {
            this.table(settled, false);
        }
    }

    /**
     * Writes a table of moments.
     *
     * @param points the moments
     * @param states whether to say how settled each one is
     */
    private void table(@NotNull final List<PointReading> points, final boolean states) {
        final boolean days = !this.page.source().changed().isEmpty();
        final List<String> head = new ArrayList<>(List.of(this.page.words(Label.MOMENT)));
        if (states) {
            head.add(this.page.words(Label.STATE));
        }
        if (days) {
            head.add(this.page.words(Label.CHANGED));
        }
        final List<List<String>> rows = new ArrayList<>();
        for (final PointReading point : points) {
            final List<String> row = new ArrayList<>(List.of(this.page.named(point.title(), Label.UNTITLED)));
            if (states) {
                row.add(this.page.state(point.content().state()));
            }
            if (days) {
                final DocumentRef document = point.point();
                row.add(Optional.ofNullable(this.page.source().changed().get(document.id()))
                        .map(LocalDate::toString).orElse(""));
            }
            rows.add(row);
        }
        this.page.file().table(head, rows);
    }

    /**
     * Writes the characters somebody could still write an arc for.
     */
    private void people() {
        this.page.section(2, Label.WITHOUT_ARC);
        if (this.page.source().unreadArcs() > 0 || this.page.source().unreadPoints() > 0) {
            this.page.remark(Label.NOT_CHECKED);
            return;
        }
        final List<String> names = this.page.source().reading().people().stream()
                .filter(person -> person.arc().isEmpty())
                .filter(person -> person.person().presence() != Presence.GONE)
                .map(person -> MarkdownText.line(this.page.person(person.person()))).toList();
        if (names.isEmpty()) {
            this.page.remark(Label.WITHOUT_ARC_NONE);
        } else {
            this.page.file().items(names);
        }
    }
}
