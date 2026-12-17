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

package de.splatgames.parison.story.agent;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.story.agent.AnswerRoom.Page;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.FoundStory;
import de.splatgames.parison.story.api.agent.ReadStory;
import de.splatgames.parison.story.api.agent.ReadStory.Section;
import de.splatgames.parison.story.api.reading.ArcReading;
import de.splatgames.parison.story.api.reading.Finding;
import de.splatgames.parison.story.api.reading.FlagReading;
import de.splatgames.parison.story.api.reading.PersonReading;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.api.reading.SlotReading;
import de.splatgames.parison.story.api.reading.ThreadReading;
import de.splatgames.parison.story.reading.ProjectStory;
import de.splatgames.parison.story.reading.ProjectSurroundings;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads the story without what happens in its points, from the documents the caller may read. Every list is as long
 * as fits into the answer and can be read on.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryReadTool implements ToolProvider<ReadStory, FoundStory> {

    /**
     * The room of each list while all of them are in one answer; together less than {@link AnswerRoom#ANSWER}.
     */
    @NotNull
    @Unmodifiable
    private static final Map<Section, Integer> SHARES = Map.of(Section.PARTS, 14_000, Section.THREADS, 10_000,
            Section.PEOPLE, 16_000, Section.FLAGS, 8_000, Section.POINTS, 14_000, Section.HINTS, 8_000);

    /**
     * Creates the tool.
     */
    StoryReadTool() {
        // Stateless.
    }

    /**
     * Reads the story.
     *
     * @param call the call
     * @return the story
     * @throws ToolFailure if {@code skip} comes without {@code only}, or the thread, the part, the character or the
     *                     flag names nothing in the story the caller may read
     */
    @NotNull
    @Override
    public ToolResult<FoundStory> call(@NotNull final ToolCall<ReadStory> call) throws ToolFailure {
        final ReadStory input = call.input();
        if (input.skip().orElse(0) > 0 && input.only().isEmpty()) {
            throw new ToolFailure("skip reads on in one list; name that list in only");
        }
        final String language = input.language().filter(tag -> !tag.isBlank()).orElse("en");
        final Reading reading = ProjectStory.read(call.documents(), ProjectSurroundings.of(call.services(),
                call.listed(NpcApi.CHARACTER)));
        final List<PointReading> matching = matching(reading, input);
        final Page<FoundStory.Part> parts = page(input, Section.PARTS, reading.slots(),
                slot -> part(slot, language));
        final Page<FoundStory.Strand> threads = page(input, Section.THREADS, reading.threads(),
                StoryReadTool::strand);
        final Page<FoundStory.Person> people = page(input, Section.PEOPLE, reading.people(),
                person -> person(person, reading));
        final Page<FoundStory.Flag> flags = page(input, Section.FLAGS, reading.flags(), StoryReadTool::flag);
        final Page<String> points = page(input, Section.POINTS, matching, point -> point.point().id());
        final Page<FoundStory.Hint> hints = page(input, Section.HINTS, reading.findings(),
                finding -> hint(finding, language));
        return ToolResult.of(new FoundStory(reading.story().map(DocumentRef::id), reading.counts(),
                input.only().isPresent() ? Optional.empty() : Optional.of(new FoundStory.About(
                        text(reading.head().logline()), text(reading.head().setting()),
                        text(reading.head().ending()))),
                parts.entries(), threads.entries(), people.entries(), flags.entries(), points.entries(),
                ReadVersions.order(call.documents().documents(StoryApi.POINT)), hints.entries(),
                new FoundStory.More(parts.more(), threads.more(), people.more(), flags.more(), points.more(),
                        hints.more())));
    }

    /**
     * Returns the part of a list the input asks for.
     *
     * @param <S>      the type of what is described
     * @param <T>      the type of an entry
     * @param input    the input
     * @param section  the list
     * @param all      everything the list could hold
     * @param describe makes an entry
     * @return the entries; none, and none following, if the input asks for another list
     */
    @NotNull
    private static <S, T> Page<T> page(@NotNull final ReadStory input,
                                       @NotNull final Section section,
                                       @NotNull final List<S> all,
                                       @NotNull final Function<S, T> describe) {
        if (input.only().filter(only -> only != section).isPresent()) {
            return new Page<>(List.of(), 0);
        }
        return AnswerRoom.page(all, input.skip().orElse(0), input.limit().orElse(Integer.MAX_VALUE),
                input.only().isPresent() ? AnswerRoom.ANSWER : SHARES.get(section), describe);
    }

    /**
     * Returns the points the input narrows the list to.
     *
     * @param reading the story
     * @param input   the input
     * @return the points in story order
     * @throws ToolFailure if the input names something that is not in the story
     */
    @NotNull
    @Unmodifiable
    private static List<PointReading> matching(@NotNull final Reading reading, @NotNull final ReadStory input)
            throws ToolFailure {
        require(input.thread(), reading.threads().stream().map(thread -> thread.thread().id()).toList(), "thread",
                Section.THREADS);
        require(input.part(), reading.slots().stream().map(slot -> slot.slot().id()).toList(), "part",
                Section.PARTS);
        require(input.person(), reading.people().stream().map(person -> person.person().id()).toList(), "person",
                Section.PEOPLE);
        require(input.flag(), reading.flags().stream().map(flag -> flag.flag().key()).toList(), "flag",
                Section.FLAGS);
        return reading.points().stream()
                .filter(point -> input.thread().isEmpty() || point.threads().contains(input.thread().get()))
                .filter(point -> input.part().isEmpty() || point.slot().equals(input.part()))
                .filter(point -> input.person().isEmpty() || point.people().stream()
                        .anyMatch(person -> person.id().equals(input.person().get())))
                .filter(point -> input.flag().isEmpty() || point.sets().stream()
                        .anyMatch(flag -> flag.key().equals(input.flag().get())) || point.needs().stream()
                        .anyMatch(flag -> flag.key().equals(input.flag().get())))
                .toList();
    }

    /**
     * Refuses a name the story does not have.
     *
     * @param asked   what the input names; empty if it names nothing
     * @param known   what the story has
     * @param field   the input's field
     * @param section the list that shows what the story has
     * @throws ToolFailure if the name is not in the story the caller may read
     */
    private static void require(@NotNull final Optional<String> asked,
                                @NotNull final List<String> known,
                                @NotNull final String field,
                                @NotNull final Section section) throws ToolFailure {
        if (asked.isPresent() && !known.contains(asked.get())) {
            throw new ToolFailure("The story you may read has no " + field + " " + asked.get()
                    + "; story_read with only " + section.name() + " lists what it has");
        }
    }

    /**
     * Describes a part.
     *
     * @param slot     the part
     * @param language the language of its name and question
     * @return the description
     */
    @NotNull
    private static FoundStory.Part part(@NotNull final SlotReading slot, @NotNull final String language) {
        return new FoundStory.Part(slot.slot().id(),
                text(slot.label().map(label -> label.in(language)).orElse(slot.slot().shapeSlot())),
                slot.question().map(question -> question.in(language)), key(slot.progress()),
                text(slot.slot().answer()), slot.points().size());
    }

    /**
     * Describes a thread.
     *
     * @param thread the thread
     * @return the description
     */
    @NotNull
    private static FoundStory.Strand strand(@NotNull final ThreadReading thread) {
        return new FoundStory.Strand(thread.thread().id(), text(thread.thread().name()),
                text(thread.thread().question()), thread.points().size());
    }

    /**
     * Describes somebody of the story.
     *
     * @param person  the person
     * @param reading the story
     * @return the description
     */
    @NotNull
    private static FoundStory.Person person(@NotNull final PersonReading person, @NotNull final Reading reading) {
        return new FoundStory.Person(person.person().id(), person.person().name(),
                key(person.person().presence()), person.points().size(),
                person.arc().flatMap(arc -> reading.arcs().stream()
                        .filter(candidate -> candidate.arc().equals(arc)).findFirst()).map(StoryReadTool::arc));
    }

    /**
     * Describes an arc.
     *
     * @param arc the arc
     * @return the description
     */
    @NotNull
    private static FoundStory.Arc arc(@NotNull final ArcReading arc) {
        return new FoundStory.Arc(arc.arc().id(), ReadVersions.arc(arc.content()),
                arc.content().role().key(), text(arc.content().want()),
                text(arc.content().lack()), text(arc.content().flaw()), text(arc.content().matters()),
                text(arc.content().voice()), text(arc.content().change()));
    }

    /**
     * Describes a flag.
     *
     * @param flag the flag
     * @return the description
     */
    @NotNull
    private static FoundStory.Flag flag(@NotNull final FlagReading flag) {
        return new FoundStory.Flag(flag.flag().key(), key(flag.flag().presence()), flag.flag().start(),
                flag.setBy().size(), flag.neededBy().size());
    }

    /**
     * Describes a hint.
     *
     * @param finding  the hint
     * @param language the language of the sentence
     * @return the description
     */
    @NotNull
    private static FoundStory.Hint hint(@NotNull final Finding finding, @NotNull final String language) {
        return new FoundStory.Hint(finding.kind().code(), finding.place().document().id(),
                text(finding.text(language)));
    }

    /**
     * Shortens a text of the author to what a list has room for.
     *
     * @param text the text
     * @return the text, or its beginning with an ellipsis
     */
    @NotNull
    private static String text(@NotNull final String text) {
        return AnswerRoom.clipped(text, AnswerRoom.TEXT);
    }

    /**
     * Returns a constant as agents read it.
     *
     * @param constant the constant
     * @return its name in lower case
     */
    @NotNull
    private static String key(@NotNull final Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT);
    }
}
