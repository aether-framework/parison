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

import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTool;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A tool as one connection sees it now: what the agent reads in the list, what runs it, and where it may run.
 *
 * <p>Exactly one of {@link #module()} and {@link #core()} is set.
 *
 * @param published what the agent reads: the published name, and for a module's tool the input schema with the
 *                  host's added argument that names the project
 * @param module    the module's tool, or {@code null} for a core tool
 * @param core      the core tool, or {@code null} for a module's tool
 * @param projects  the projects the tool may run in for this connection; every reached project for a core tool
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostToolRegistry
 */
public record PublishedTool(@NotNull RegisteredTool published,
                            @Nullable ModuleTool<?, ?> module,
                            @Nullable CoreTool core,
                            @NotNull @Unmodifiable List<ProjectReach> projects) {

    /**
     * Validates and copies the components.
     *
     * @throws IllegalArgumentException if not exactly one of {@code module} and {@code core} is set
     * @throws NullPointerException     if {@code published}, {@code projects} or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PublishedTool {
        Objects.requireNonNull(published, "published");
        if ((module == null) == (core == null)) {
            throw new IllegalArgumentException("A tool is either a module's or a core tool");
        }
        projects = List.copyOf(projects);
    }
}
