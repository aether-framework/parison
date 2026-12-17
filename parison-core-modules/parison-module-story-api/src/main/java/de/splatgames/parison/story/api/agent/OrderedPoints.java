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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link StoryAgents#POINTS_MOVE} changed.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param order the ids of every point in the new order
 * @param moved how many points took a new rank
 * @param version the version of the story order once the change is stored
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record OrderedPoints(
        @ToolField("The ids of every point you may see, in the order once the change is stored")
        @NotNull @Unmodifiable List<String> order,
        @ToolField("How many points took a new rank") int moved,
        @ToolField("The version of the story order once the change is stored, for the next move;"
                + " if the answer says the change was kept as a suggestion, it is still the version you read")
        @NotNull String version) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OrderedPoints {
        order = List.copyOf(order);
    }
}
