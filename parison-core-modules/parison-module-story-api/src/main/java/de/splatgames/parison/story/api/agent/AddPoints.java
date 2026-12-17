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

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The arguments of {@link StoryAgents#POINTS_ADD}: new points, put together at one spot of the story's order.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param points the new points in the order they come
 * @param after  the point they follow, {@code start} to put them first, absent to put them last
 * @param folder the folder the new documents go into, absent for the top level
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AddPoints(
        @ToolField(value = "The new points in the order they come, 1 to 100", maxItems = 100)
        @NotNull @Unmodifiable List<NewPoint> points,
        @ToolField(value = "The id of the point they follow, or start to put them first; leave out to put them "
                + "after the last point", maxLength = 36) @NotNull Optional<String> after,
        @ToolField(value = "The id of the folder the new points go into; leave out for the top level", maxLength = 36)
        @NotNull Optional<String> folder) {

    /**
     * The word that puts points first.
     */
    @NotNull
    public static final String START = "start";

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AddPoints {
        points = List.copyOf(points);
    }

    /**
     * One new point.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param title   the few words that say what happens
     * @param summary a longer account, absent for none
     * @param slot    the id of the slot of the story's shape it fills, absent for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NewPoint(
            @ToolField(value = "A few words that say what happens", maxLength = 2_000) @NotNull String title,
            @ToolField(value = "A longer account of what happens", maxLength = 100_000)
            @NotNull Optional<String> summary,
            @ToolField(value = "The id of the slot of the story's shape it fills, as story_read lists the slots",
                    maxLength = 36) @NotNull Optional<String> slot) {
    }
}
