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

import de.splatgames.parison.story.api.arc.ArcContent;
import de.splatgames.parison.story.api.arc.StoryRole;
import de.splatgames.parison.story.api.point.FlagUse;
import de.splatgames.parison.story.api.point.Note;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.point.PointPerson;
import de.splatgames.parison.story.api.point.PointTarget;
import de.splatgames.parison.story.api.point.PointThread;
import de.splatgames.parison.story.api.reading.ArcReading;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.api.reading.SlotProgress;
import de.splatgames.parison.story.api.reading.SlotReading;
import de.splatgames.parison.story.api.reading.ThreadReading;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.catalog.StarterQuestion;
import de.splatgames.parison.story.catalog.StoryCatalog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes the story bible: everything written about the story, in the order it is told.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BibleWriter {

    /**
     * The headings of the starter questions, by the id of the question.
     */
    private static final Map<String, Label> QUESTIONS = Map.of("logline", Label.LOGLINE, "setting", Label.SETTING,
            "lead", Label.LEAD, "opposition", Label.OPPOSITION, "change", Label.CHANGE, "ending", Label.ENDING);

    /**
     * The page to write on.
     */
    private final StoryPage page;

    /**
     * The names of the story's parts, by the id of the slot.
     */
    private final Map<String, String> parts = new HashMap<>();

    /**
     * The names of the threads, by id.
     */
    private final Map<String, String> threads = new HashMap<>();

    /**
     * Whether the file can tell what the story document says.
     */
    private final boolean story;

    /**
     * Creates a writer.
     *
     * @param page the page to write on
     */
    private BibleWriter(@NotNull final StoryPage page) {
        this.page = page;
        this.story = page.hasStory();
    }

    /**
     * Writes the entries.
     *
     * @param page the page to write on
     */
    static void write(@NotNull final StoryPage page) {
        final BibleWriter writer = new BibleWriter(page);
        if (writer.story) {
            writer.idea();
            writer.parts();
            writer.threads();
        }
        writer.cast();
        writer.moments();
    }

    /**
     * Writes the answers to the starter questions, then the answers this version knows no question for.
     */
    private void idea() {
        final StoryContent head = this.page.source().reading().head();
        final Map<String, String> others = new TreeMap<>(head.answers());
        this.page.section(2, Label.IDEA);
        this.answer("logline", head.logline());
        for (final StarterQuestion question : StoryCatalog.shipped().questions()) {
            final String typed = others.remove(question.id());
            switch (question.id()) {
                case "logline" -> {
                    // Written first: it is what the file is about.
                }
                case "setting" -> this.answer("setting", head.setting());
                case "ending" -> this.answer("ending", this.page.ending().orElse(""));
                case "lead" -> this.person("lead", typed, StoryRole.LEAD);
                case "opposition" -> this.person("opposition", typed, StoryRole.OPPOSITION);
                default -> this.answer(question.id(), typed == null ? "" : typed);
            }
        }
        for (final String typed : others.values()) {
            if (!MarkdownText.isBlank(typed)) {
                this.page.file().add(this.page.entry().heading(3, this.page.words(Label.OTHER_ANSWER)).text(typed));
            }
        }
    }

    /**
     * Writes the answer to a starter question.
     *
     * @param id    the id of the question
     * @param typed the answer, blank if there is none
     */
    private void answer(@NotNull final String id, @NotNull final String typed) {
        this.page.file().add(this.page.answer(this.page.entry()
                .heading(3, this.page.words(QUESTIONS.getOrDefault(id, Label.OTHER_ANSWER))), typed,
                this.page.question(id)));
    }

    /**
     * Writes who the story is about or who stands in the way: what is typed, or else the people whose arcs say so.
     * Nobody is only said to be missing if every arc was read.
     *
     * @param id    the id of the question
     * @param typed the typed answer, or {@code null}
     * @param role  the role
     */
    private void person(@NotNull final String id, @Nullable final String typed, @NotNull final StoryRole role) {
        if (typed != null && !MarkdownText.isBlank(typed)) {
            this.answer(id, typed);
            return;
        }
        final List<ArcReading> arcs = this.page.arcs(role);
        if (arcs.isEmpty() && this.page.source().unreadArcs() > 0) {
            this.page.file().add(this.page.entry().heading(3, this.page.words(QUESTIONS.get(id)))
                    .remark(this.page.words(Label.UNREAD_HERE)));
        } else {
            this.answer(id, this.page.list(arcs.stream().map(this.page::person).toList()));
        }
    }

    /**
     * Writes the shape and what stands in its parts.
     */
    private void parts() {
        final Reading reading = this.page.source().reading();
        reading.slots().forEach(slot -> this.parts.put(slot.slot().id(), this.page.part(slot)));
        this.page.section(2, Label.PARTS);
        if (reading.head().shape().isBlank()) {
            this.page.remark(Label.SHAPE_NONE);
        } else {
            this.page.file().add(this.page.entry().field(Label.SHAPE, this.page.shape()
                    .map(shape -> this.page.words(shape.name())).orElseGet(() ->
                            this.page.words(Label.SHAPE_UNKNOWN))));
        }
        for (final SlotReading part : this.page.parts()) {
            final Optional<String> question = part.question().map(this.page::words);
            final Entry entry = this.page.entry().heading(3, this.page.part(part));
            if (part.progress() == SlotProgress.FILLED) {
                question.ifPresent(entry::remark);
            }
            if (part.progress() == SlotProgress.LATER) {
                entry.remark(this.page.gap(Label.LATER, question));
            } else {
                this.page.answer(entry, part.slot().answer(), question);
            }
            this.page.file().add(entry);
        }
    }

    /**
     * Writes the threads.
     */
    private void threads() {
        this.page.section(2, Label.THREADS);
        final List<ThreadReading> all = this.page.source().reading().threads();
        for (final ThreadReading reading : all) {
            final String name = this.page.named(reading.thread().name(), Label.THREAD_UNNAMED);
            this.threads.put(reading.thread().id(), name);
            this.page.omissions().newer(reading.thread().kept());
            final Entry entry = this.page.entry().heading(3, name);
            PitchWriter.field(this.page, entry, Label.THREAD_QUESTION, reading.thread().question());
            this.page.file().add(entry);
        }
        if (all.isEmpty()) {
            this.page.remark(Label.THREADS_NONE);
        }
    }

    /**
     * Writes everything the arcs say about the characters.
     */
    private void cast() {
        final int unread = this.page.source().unreadArcs();
        final List<ArcReading> arcs = this.page.source().reading().arcs();
        this.page.omissions().count(Label.ARCS_UNREAD, unread);
        this.page.section(2, Label.CAST);
        for (final ArcReading arc : arcs) {
            final ArcContent content = arc.content();
            this.page.omissions().newer(content.kept());
            final Entry entry = this.page.entry().heading(3, this.page.person(arc))
                    .field(Label.ROLE, this.page.role(content.role()));
            PitchWriter.field(this.page, entry, Label.WANT, content.want());
            PitchWriter.field(this.page, entry, Label.LACK, content.lack());
            PitchWriter.field(this.page, entry, Label.FLAW, content.flaw());
            PitchWriter.field(this.page, entry, Label.MATTERS, content.matters());
            PitchWriter.field(this.page, entry, Label.VOICE, content.voice());
            PitchWriter.field(this.page, entry, Label.TURN, content.change());
            this.page.file().add(entry);
        }
        if (arcs.isEmpty()) {
            this.page.remark(unread > 0 ? Label.UNREAD_HERE : Label.CAST_NONE);
        }
    }

    /**
     * Writes the moments in the order of the story.
     */
    private void moments() {
        final int unread = this.page.source().unreadPoints();
        final List<PointReading> points = this.page.source().reading().points();
        this.page.omissions().count(Label.POINTS_UNREAD, unread);
        this.page.section(2, Label.MOMENTS);
        int number = 0;
        for (final PointReading point : points) {
            number++;
            this.page.file().add(this.moment(number, point));
        }
        if (points.isEmpty()) {
            this.page.remark(unread > 0 ? Label.UNREAD_HERE : Label.MOMENTS_NONE);
        }
    }

    /**
     * Writes a moment.
     *
     * @param number its place in the story, from 1
     * @param point  the moment
     * @return the entry
     */
    @NotNull
    private Entry moment(final int number, @NotNull final PointReading point) {
        final PointContent content = point.content();
        this.newer(content);
        final Entry entry = this.page.entry()
                .numbered(3, number, this.page.named(point.title(), Label.UNTITLED))
                .field(Label.STATE, this.page.state(content.state()));
        if (this.story && !content.slotId().isBlank()) {
            entry.field(Label.PART, point.slot().map(this.parts::get)
                    .orElseGet(() -> this.page.words(Label.PART_GONE)));
        }
        entry.field(Label.THREADS, this.threads(content.threads()))
                .field(Label.PEOPLE, this.page.list(point.people().stream().map(this.page::person).toList()))
                .field(Label.SETS, this.page.list(point.sets().stream().map(this.page::flag).toList()))
                .field(Label.NEEDS, this.page.list(point.needs().stream().map(this.page::flag).toList()));
        this.page.answer(entry, content.summary(), Optional.empty());
        for (final Note note : content.notes()) {
            entry.field(Label.NOTE, note.text());
        }
        return entry;
    }

    /**
     * Names the threads of a moment.
     *
     * @param threads the threads
     * @return the names in a line, a thread that is gone as a label; empty if the story could not be read
     */
    @NotNull
    private String threads(@NotNull final List<PointThread> threads) {
        final Set<String> seen = new HashSet<>();
        final List<String> names = new ArrayList<>();
        for (final PointThread thread : this.story ? threads : List.<PointThread>of()) {
            if (seen.add(thread.id())) {
                names.add(this.threads.getOrDefault(thread.id(), this.page.words(Label.THREAD_GONE)));
            }
        }
        return this.page.list(names);
    }

    /**
     * Notes what a newer version wrote into a moment.
     *
     * @param content the moment
     */
    private void newer(@NotNull final PointContent content) {
        final Omissions omissions = this.page.omissions();
        omissions.newer(content.kept());
        content.threads().stream().map(PointThread::kept).forEach(omissions::newer);
        content.people().stream().map(PointPerson::kept).forEach(omissions::newer);
        content.notes().stream().map(Note::kept).forEach(omissions::newer);
        content.serves().stream().map(PointTarget::kept).forEach(omissions::newer);
        for (final FlagUse use : content.flags()) {
            omissions.newer(use.kept());
            if (!use.meaning().isKnown()) {
                omissions.tell(Label.NEWER);
            }
        }
    }
}
