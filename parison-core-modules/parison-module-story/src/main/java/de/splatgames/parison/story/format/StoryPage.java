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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.story.api.arc.StoryRole;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.reading.ArcReading;
import de.splatgames.parison.story.api.reading.FlagName;
import de.splatgames.parison.story.api.reading.PersonName;
import de.splatgames.parison.story.api.reading.SlotProgress;
import de.splatgames.parison.story.api.reading.SlotReading;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.api.story.StorySlot;
import de.splatgames.parison.story.catalog.Ending;
import de.splatgames.parison.story.catalog.Shape;
import de.splatgames.parison.story.catalog.ShapeSlot;
import de.splatgames.parison.story.catalog.StarterQuestion;
import de.splatgames.parison.story.catalog.StoryCatalog;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * One file being written: the source, the language, the entries so far and what is missing, with the words every file
 * has in common.
 *
 * <p>A character or a flag that has no name here is named by a fixed label, never by its id, and noted as missing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryPage {

    /**
     * What the file is written from.
     */
    private final StorySource source;

    /**
     * The language of everything nobody typed.
     */
    private final FileLanguage language;

    /**
     * The entries so far.
     */
    private final MarkdownFile file;

    /**
     * What is missing so far.
     */
    private final Omissions omissions = new Omissions();

    /**
     * Creates an empty page.
     *
     * @param source   what the file is written from
     * @param language the language of everything nobody typed
     * @param most     the most characters of the entries together
     */
    StoryPage(@NotNull final StorySource source, @NotNull final FileLanguage language, final int most) {
        this.source = source;
        this.language = language;
        this.file = new MarkdownFile(most);
    }

    /**
     * Returns what the file is written from.
     *
     * @return the source
     */
    @NotNull
    StorySource source() {
        return this.source;
    }

    /**
     * Returns the language of everything nobody typed.
     *
     * @return the language
     */
    @NotNull
    FileLanguage language() {
        return this.language;
    }

    /**
     * Returns the entries so far, to add to them.
     *
     * @return the file
     */
    @NotNull
    MarkdownFile file() {
        return this.file;
    }

    /**
     * Returns what is missing so far, to add to it.
     *
     * @return the omissions
     */
    @NotNull
    Omissions omissions() {
        return this.omissions;
    }

    /**
     * Begins an entry.
     *
     * @return the empty entry
     */
    @NotNull
    Entry entry() {
        return new Entry(this.language);
    }

    /**
     * Adds a heading of the file.
     *
     * @param level the level
     * @param label what it says
     */
    void section(final int level, @NotNull final Label label) {
        this.file.section(this.entry().heading(level, this.words(label)));
    }

    /**
     * Adds a remark as an entry of its own.
     *
     * @param label what it says
     */
    void remark(@NotNull final Label label) {
        this.file.add(this.entry().remark(this.words(label)));
    }

    /**
     * Returns a label in the language of the file.
     *
     * @param label the label
     * @return the words
     */
    @NotNull
    String words(@NotNull final Label label) {
        return label.in(this.language);
    }

    /**
     * Returns words of the catalog in the language of the file.
     *
     * @param text the words
     * @return the words in this language
     */
    @NotNull
    String words(@NotNull final LocalizedText text) {
        return text.in(this.language.tag());
    }

    /**
     * Returns a name, or what stands for one nobody typed.
     *
     * @param typed   the typed name
     * @param without the label for a blank one
     * @return the words
     */
    @NotNull
    String named(@NotNull final String typed, @NotNull final Label without) {
        return MarkdownText.isBlank(typed) ? this.words(without) : typed;
    }

    /**
     * Writes an item of a list with a label before it.
     *
     * @param label the label
     * @param typed the typed text, shown in one line
     * @return the Markdown of the item
     */
    @NotNull
    String item(@NotNull final String label, @NotNull final String typed) {
        return Entry.bold(label, this.language) + " " + MarkdownText.line(typed);
    }

    /**
     * Writes a list into a line. An entry that turns the direction of writing does so only for itself.
     *
     * @param entries the entries
     * @return the line
     */
    @NotNull
    String list(@NotNull final List<String> entries) {
        return this.language.list(entries.stream().map(MarkdownText::part).toList());
    }

    /**
     * Says that nobody has answered a question yet.
     *
     * @param label    how this is said, such as {@link Label#NOT_WRITTEN}
     * @param question the question, if it is known
     * @return the words
     */
    @NotNull
    String gap(@NotNull final Label label, @NotNull final Optional<String> question) {
        return this.words(label) + question.map(words -> this.language.colon() + " " + words).orElse("");
    }

    /**
     * Finds a starter question of the catalog.
     *
     * @param id the id of the question
     * @return its words, if the catalog has it
     */
    @NotNull
    Optional<String> question(@NotNull final String id) {
        return StoryCatalog.shipped().question(id).map(StarterQuestion::question).map(this::words);
    }

    /**
     * Adds the answer to an entry, or says that it is not yet written.
     *
     * @param entry    the entry
     * @param typed    the typed answer
     * @param question the question, if it is known
     * @return the entry
     */
    @NotNull
    Entry answer(@NotNull final Entry entry, @NotNull final String typed, @NotNull final Optional<String> question) {
        return MarkdownText.isBlank(typed) ? entry.remark(this.gap(Label.NOT_WRITTEN, question)) : entry.text(typed);
    }

    /**
     * Names a character.
     *
     * @param person the character
     * @return the name, or what stands for a character that has none here
     */
    @NotNull
    String person(@NotNull final PersonName person) {
        this.omissions.person(person);
        return switch (person.presence()) {
            case FOUND -> MarkdownText.isBlank(person.name()) ? this.words(Label.PERSON_UNNAMED) : person.name();
            case GONE -> this.words(Label.PERSON_GONE);
            case UNAVAILABLE -> this.words(Label.PERSON_UNAVAILABLE);
        };
    }

    /**
     * Names the character of an arc.
     *
     * @param arc the arc
     * @return the name, or what stands for it
     */
    @NotNull
    String person(@NotNull final ArcReading arc) {
        return arc.person().map(this::person).orElseGet(() -> this.words(Label.PERSON_NONE));
    }

    /**
     * Names a flag.
     *
     * @param flag the flag
     * @return the key, or what stands for a flag that has none here
     */
    @NotNull
    String flag(@NotNull final FlagName flag) {
        this.omissions.flag(flag);
        return switch (flag.presence()) {
            case FOUND -> this.named(flag.key(), Label.OTHER_VERSION);
            case GONE -> this.words(Label.FLAG_GONE);
            case UNAVAILABLE -> this.words(Label.FLAG_UNAVAILABLE);
        };
    }

    /**
     * Says how settled a moment is.
     *
     * @param state the state
     * @return the words
     */
    @NotNull
    String state(@NotNull final Agreement state) {
        if (state.equals(Agreement.IDEA)) {
            return this.words(Label.STATE_IDEA);
        }
        if (state.equals(Agreement.DRAFTED)) {
            return this.words(Label.STATE_DRAFTED);
        }
        return state.equals(Agreement.AGREED) ? this.words(Label.STATE_AGREED) : this.otherVersion();
    }

    /**
     * Says which part a character has in the story.
     *
     * @param role the role
     * @return the words
     */
    @NotNull
    String role(@NotNull final StoryRole role) {
        if (role.equals(StoryRole.LEAD)) {
            return this.words(Label.ROLE_LEAD);
        }
        if (role.equals(StoryRole.OPPOSITION)) {
            return this.words(Label.ROLE_OPPOSITION);
        }
        if (role.equals(StoryRole.ALLY)) {
            return this.words(Label.ROLE_ALLY);
        }
        return role.equals(StoryRole.OTHER) ? this.words(Label.ROLE_OTHER) : this.otherVersion();
    }

    /**
     * Says how the story ends.
     *
     * @return the words, or nothing while nobody decided it
     */
    @NotNull
    Optional<String> ending() {
        final String chosen = this.source.reading().head().ending();
        if (chosen.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(StoryCatalog.shipped().endings().stream().filter(ending -> ending.id().equals(chosen))
                .findFirst().map(Ending::label).map(this::words).orElseGet(this::otherVersion));
    }

    /**
     * Returns the arcs with a role.
     *
     * @param role the role
     * @return the arcs, in the order of the reading
     */
    @NotNull
    List<ArcReading> arcs(@NotNull final StoryRole role) {
        return this.source.reading().arcs().stream().filter(arc -> arc.content().role().equals(role)).toList();
    }

    /**
     * Returns the parts of the story to show. A part of an earlier shape is only shown if something is written in it,
     * so nobody reads it as a gap.
     *
     * @return the parts, in stored order
     */
    @NotNull
    List<SlotReading> parts() {
        final List<SlotReading> all = this.source.reading().slots();
        final Set<String> written = new HashSet<>();
        for (final SlotReading slot : all) {
            final StorySlot stored = slot.slot();
            this.omissions.newer(stored.kept());
            if (slot.progress() == SlotProgress.FILLED) {
                written.add(stored.shapeSlot());
            } else if (!stored.state().isKnown()) {
                this.omissions.tell(Label.NEWER);
            }
        }
        final Set<String> wanted = new HashSet<>(this.shape().map(shape -> shape.slots().stream().map(ShapeSlot::id)
                .toList()).orElse(List.of()));
        wanted.removeAll(written);
        final List<SlotReading> parts = new ArrayList<>();
        for (final SlotReading slot : all) {
            if (slot.progress() == SlotProgress.FILLED || wanted.remove(slot.slot().shapeSlot())) {
                parts.add(slot);
            }
        }
        return parts;
    }

    /**
     * Finds the chosen shape.
     *
     * @return the shape, if one is chosen that the catalog has
     */
    @NotNull
    Optional<Shape> shape() {
        return StoryCatalog.shipped().shape(this.source.reading().head().shape());
    }

    /**
     * Names a part of the story.
     *
     * @param part the part
     * @return the label of the catalog, or what stands for it
     */
    @NotNull
    String part(@NotNull final SlotReading part) {
        return part.label().map(this::words).orElseGet(() -> this.words(Label.PART_UNKNOWN));
    }

    /**
     * Notes what the story document lacks, and tells whether there is one.
     *
     * @return whether the file can tell what the story document says
     */
    boolean hasStory() {
        if (this.source.reading().story().isEmpty()) {
            this.omissions.tell(this.source.unreadStories() > 0 ? Label.STORY_UNREAD : Label.STORY_MISSING);
            return false;
        }
        final StoryContent head = this.source.reading().head();
        this.omissions.newer(head.kept());
        if (!head.shape().isBlank() && this.shape().isEmpty()) {
            this.omissions.tell(Label.NEWER);
        }
        return true;
    }

    /**
     * Ends the file.
     *
     * @param title the title
     * @return the text, and whether it has everything
     */
    @NotNull
    Written finish(@NotNull final Label title) {
        this.omissions.count(Label.LEFT_OUT, this.file.left());
        final List<String> missing = this.omissions.lines(this.language);
        final Entry top = this.entry().heading(1, this.words(title)).remark(this.words(Label.SEEN));
        if (!missing.isEmpty()) {
            top.list(Label.INCOMPLETE, missing);
        }
        return new Written(this.file.below(top), missing.isEmpty());
    }

    /**
     * Says that a newer version decided something this one has no words for.
     *
     * @return the words
     */
    @NotNull
    private String otherVersion() {
        this.omissions.tell(Label.NEWER);
        return this.words(Label.OTHER_VERSION);
    }

    /**
     * A file that is done.
     *
     * @param text     the text, with {@code \n} as the line end
     * @param complete whether nothing is missing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Written(@NotNull String text, boolean complete) {
    }
}
