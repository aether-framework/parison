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

package de.splatgames.parison.story.api.agent;

import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.story.api.StoryApi;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * What the Story module offers agents.
 *
 * <p>An agent reads the head of the story with its questions, threads, people, flags and counts with
 * {@link #STORY_READ}, which also lists and narrows the ids of the points, and the points with {@link #POINTS_READ}.
 * Both tools only read: the story is the author's, and no tool writes one. They show what the caller may read and
 * nothing else; a document that is hidden from the caller answers like one that does not exist.
 *
 * <p>The class only holds constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class StoryAgents {

    /**
     * Reads the story without its points, {@code core.story.story_read}.
     */
    @NotNull
    public static final ToolRef<ReadStory, FoundStory> STORY_READ =
            ToolRef.of(StoryApi.ID, "story_read", 1, ReadStory.class, FoundStory.class);

    /**
     * Reads points by their ids, {@code core.story.points_read}.
     */
    @NotNull
    public static final ToolRef<ReadPoints, FoundPoints> POINTS_READ =
            ToolRef.of(StoryApi.ID, "points_read", 1, ReadPoints.class, FoundPoints.class);

    /**
     * Adds points at one spot of the story's order, {@code core.story.points_add}.
     */
    @NotNull
    public static final ToolRef<AddPoints, AddedPoints> POINTS_ADD =
            ToolRef.of(StoryApi.ID, "points_add", 1, AddPoints.class, AddedPoints.class);

    /**
     * Moves points to one spot of the story's order, {@code core.story.points_move}.
     */
    @NotNull
    public static final ToolRef<OrderPoints, OrderedPoints> POINTS_MOVE =
            ToolRef.of(StoryApi.ID, "points_move", 1, OrderPoints.class, OrderedPoints.class);

    /**
     * Begins or changes a character's arc, {@code core.story.arc_change}.
     */
    @NotNull
    public static final ToolRef<ChangeArc, ChangedArc> ARC_CHANGE =
            ToolRef.of(StoryApi.ID, "arc_change", 1, ChangeArc.class, ChangedArc.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private StoryAgents() {
    }
}
