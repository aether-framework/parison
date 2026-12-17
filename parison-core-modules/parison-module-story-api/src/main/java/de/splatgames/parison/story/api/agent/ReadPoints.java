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
 * Which points {@link StoryAgents#POINTS_READ} reads.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param ids the ids of the points, as {@link StoryAgents#STORY_READ} lists them; at least one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReadPoints(
        @ToolField(value = "Ids of the points to read, at least one; story_read lists them, all or those of a thread, "
                + "a part, a character or a flag", maxItems = LIMIT)
        @NotNull @Unmodifiable List<String> ids) {

    /**
     * The most points one call reads.
     */
    public static final int LIMIT = 50;

    /**
     * Copies the ids.
     *
     * @throws NullPointerException if {@code ids} or an id is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReadPoints {
        ids = List.copyOf(ids);
    }
}
