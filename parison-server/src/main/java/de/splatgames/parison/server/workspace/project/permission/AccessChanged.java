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

package de.splatgames.parison.server.workspace.project.permission;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Published as a Spring application event, inside the changing transaction, whenever what people or agents may do in
 * a project changed: a module or scope rule, or the project's agent policy.
 *
 * <p>Listeners that tell open documents about it (the live channel) listen after the commit, so they read the new
 * rules.
 *
 * @param projectId the project
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AccessChanged(@NotNull UUID projectId) {

    /**
     * Validates the component.
     *
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AccessChanged {
        Objects.requireNonNull(projectId, "projectId");
    }
}
