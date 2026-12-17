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
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Runs one tool call: checks the grant, runs the tool, routes and applies its edits as one unit, and records the
 * call.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolOutcome
 */
public interface ToolDispatcher {

    /**
     * Runs a call.
     *
     * @param actor        the agent and its person, with the call's id
     * @param name         the tool's published name
     * @param arguments    the arguments as the client sent them
     * @param cancellation tells whether the client went away
     * @return the outcome; a refused or failed call is an outcome with {@code error}, never an exception
     */
    @NotNull
    ToolOutcome call(@NotNull final Actor actor,
                     @NotNull final String name,
                     @NotNull final JsonNode arguments,
                     @NotNull final Cancellation cancellation);
}
