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

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.story.agent.AnswerRoom.Page;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.agent.FoundPoints;
import de.splatgames.parison.story.api.agent.ReadPoints;
import de.splatgames.parison.story.api.point.Note;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.reading.FlagName;
import de.splatgames.parison.story.api.reading.PersonName;
import de.splatgames.parison.story.api.reading.PointReading;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.reading.ProjectSurroundings;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reads points by their ids, from the documents the caller may read. A point hidden from the caller reads like one
 * that does not exist.
 *
 * <p>A call reads the points it names, the story's document and the names of the characters, and no other point, so
 * it costs the same in a short story and in a long one.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PointsReadTool implements ToolProvider<ReadPoints, FoundPoints> {

    /**
     * The room of the text that tells what happens in one point.
     */
    private static final int SUMMARY = 20_000;

    /**
     * The room of the notes of one point together.
     */
    private static final int NOTES = 10_000;

    /**
     * The room of every other list of one point.
     */
    private static final int LIST = 5_000;

    /**
     * Creates the tool.
     */
    PointsReadTool() {
        // Stateless.
    }

    /**
     * Reads the points the input names.
     *
     * @param call the call
     * @return the points in the order of their ids
     * @throws ToolFailure if the input names no point, or one the caller may not read
     */
    @NotNull
    @Override
    public ToolResult<FoundPoints> call(@NotNull final ToolCall<ReadPoints> call) throws ToolFailure {
        final List<String> ids = call.input().ids().stream().distinct().toList();
        if (ids.isEmpty()) {
            throw new ToolFailure("Name at least one point; story_read with only POINTS lists their ids");
        }
        final List<ProjectDocument<PointContent>> points = new ArrayList<>();
        for (final String id : ids) {
            points.add(find(call, id).orElseThrow(() -> new ToolFailure("There is no story point " + id
                    + " you may read; story_read with only POINTS lists those there are")));
        }
        final Reading reading = Reading.of(call.documents().documents(StoryApi.STORY).stream().findFirst()
                .orElse(null), points, List.of(), ProjectSurroundings.of(call.services(),
                call.listed(NpcApi.CHARACTER)));
        final Page<FoundPoints.Point> page = AnswerRoom.page(ids, 0, ids.size(), AnswerRoom.ANSWER,
                id -> found(reading.point(DocumentRef.of(id)).orElseThrow()));
        return ToolResult.of(new FoundPoints(page.entries(), ids.subList(page.entries().size(), ids.size())));
    }

    /**
     * Finds a point.
     *
     * @param call the call
     * @param id   the id as the input has it
     * @return the point, or empty if there is none the caller may read
     */
    @NotNull
    private static Optional<ProjectDocument<PointContent>> find(@NotNull final ToolCall<ReadPoints> call,
                                                                @NotNull final String id) {
        return id.isBlank() || id.length() > ReferenceKind.MAX_TARGET_LENGTH ? Optional.empty()
                : call.find(StoryApi.POINT, DocumentRef.of(id));
    }

    /**
     * Describes a point.
     *
     * @param point the point
     * @return the description, short enough that one point always fits into an answer
     */
    @NotNull
    private static FoundPoints.Point found(@NotNull final PointReading point) {
        final String title = AnswerRoom.clipped(point.title(), AnswerRoom.TEXT);
        final String summary = AnswerRoom.clipped(point.content().summary(), SUMMARY);
        final List<String> written = point.content().notes().stream().map(Note::text).toList();
        final List<Page<String>> lists = List.of(list(point.threads()),
                list(point.people().stream().map(PersonName::label).toList()),
                list(point.sets().stream().map(FlagName::label).toList()),
                list(point.needs().stream().map(FlagName::label).toList()),
                AnswerRoom.page(written, 0, Integer.MAX_VALUE, NOTES,
                        note -> AnswerRoom.clipped(note, AnswerRoom.TEXT)),
                list(point.content().serves().stream().map(served -> served.target().id()).toList()));
        final List<String> notes = lists.get(4).entries();
        final boolean cut = !title.equals(point.title()) || !summary.equals(point.content().summary())
                || lists.stream().anyMatch(list -> list.more() > 0)
                || !notes.equals(written.subList(0, notes.size()));
        return new FoundPoints.Point(point.point().id(), title, summary, point.content().state().key(),
                point.slot(), lists.get(0).entries(), lists.get(1).entries(), lists.get(2).entries(),
                lists.get(3).entries(), notes, lists.get(5).entries(), cut);
    }

    /**
     * Returns the names or ids that fit.
     *
     * @param all the names or ids
     * @return the first ones, and how many follow
     */
    @NotNull
    private static Page<String> list(@NotNull final List<String> all) {
        return AnswerRoom.page(all, 0, Integer.MAX_VALUE, LIST, name -> AnswerRoom.clipped(name, AnswerRoom.TEXT));
    }
}
