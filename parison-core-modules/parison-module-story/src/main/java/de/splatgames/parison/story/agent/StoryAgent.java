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

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.story.api.agent.StoryAgents;
import org.jetbrains.annotations.NotNull;

/**
 * Declares what the Story module offers agents: two tools that read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StoryAgent {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private StoryAgent() {
    }

    /**
     * Declares the tools.
     *
     * @param module the module's declaration
     */
    public static void declare(@NotNull final ModuleSpec module) {
        module.tool(StoryAgents.STORY_READ, new StoryReadTool())
                .title("Read the story")
                .description("Reads what the game's story is about: counts, its premise, the parts of its shape with "
                        + "their questions and the author's answers, its threads, its people with their arcs, the "
                        + "flags its points set and need, the ids of its points in story order, and hints about what "
                        + "the author may want to look at. Without only, every list starts with as many entries as "
                        + "fit and more tells how many follow; only and skip read one list on, and limit asks for "
                        + "fewer entries. thread, part, person and flag narrow the ids of the points. points_read "
                        + "returns the points themselves. A text that ends with an ellipsis is longer; document_read "
                        + "returns it whole.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(StoryAgents.POINTS_READ, new PointsReadTool())
                .title("Read story points")
                .description("Reads points of the story by the ids story_read lists, at most 50 at once: what happens, "
                        + "who is there, the flags they set and need, how settled they are, the notes, and the "
                        + "documents that bring them into the game. What does not fit into one answer is named in "
                        + "left.")
                .intent(ToolIntent.READ)
                .idempotent(true);
    }
}
