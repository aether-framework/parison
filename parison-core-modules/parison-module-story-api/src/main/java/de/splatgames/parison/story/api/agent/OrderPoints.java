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
 * The arguments of {@link StoryAgents#POINTS_MOVE}: points to move, together, to one spot of the story's order.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param version the version of the story order as {@link StoryAgents#STORY_READ} gave it
 * @param points  the ids of the points to move, in the order they come there
 * @param after   the point they follow, {@code start} to put them first, absent to put them last
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record OrderPoints(
        @ToolField(value = "The version of the story order as story_read gave it, or as the last points_add or "
                + "points_move answered", maxLength = 16)
        @NotNull String version,
        @ToolField(value = "The ids of the points to move, in the order they come at the new spot, 1 to 100",
                maxItems = 100) @NotNull @Unmodifiable List<String> points,
        @ToolField(value = "The id of the point they follow once moved, or start to put them first; leave out to put "
                + "them last. It must not be one of the points moved", maxLength = 36)
        @NotNull Optional<String> after) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OrderPoints {
        points = List.copyOf(points);
    }
}
