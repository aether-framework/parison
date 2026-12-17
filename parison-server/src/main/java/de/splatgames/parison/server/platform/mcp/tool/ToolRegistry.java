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

package de.splatgames.parison.server.platform.mcp.tool;

import de.splatgames.parison.server.common.actor.Actor;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Lists the tools an actor may use: the core tools and the tools of the modules enabled where the actor's grant
 * reaches.
 *
 * <p>Implementations are thread-safe and answer from the current modules and the actor's current grant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RegisteredTool
 */
public interface ToolRegistry {

    /**
     * Lists the tools an actor may use.
     *
     * @param actor the agent and its person
     * @return the tools, sorted by name
     */
    @NotNull
    @Unmodifiable
    List<RegisteredTool> visible(@NotNull final Actor actor);

    /**
     * Finds one tool an actor may use.
     *
     * @param actor the agent and its person
     * @param name  the published name
     * @return the tool, or empty if there is none of that name or the actor may not use it
     */
    @NotNull
    Optional<RegisteredTool> find(@NotNull final Actor actor, @NotNull final String name);
}
