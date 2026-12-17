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


package de.splatgames.parison.server.platform.mcp.tool.core;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.mcp.tool.Cancellation;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * One call of a {@link CoreTool}.
 *
 * @param actor        the agent, with the call's id, as the history records its edits
 * @param arguments    the arguments, valid against the tool's input schema
 * @param projects     the projects the connection reaches now, in the order of its grant
 * @param cancellation tells whether the client went away
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CoreToolCall(@NotNull Actor actor,
                           @NotNull JsonNode arguments,
                           @NotNull @Unmodifiable List<UUID> projects,
                           @NotNull Cancellation cancellation) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CoreToolCall {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(arguments, "arguments");
        projects = List.copyOf(projects);
        Objects.requireNonNull(cancellation, "cancellation");
    }
}
