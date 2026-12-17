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

import de.splatgames.parison.server.workspace.project.service.AccessSource;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * One way a person reaches a project, as module and scope rules name it: a direct membership or a team's assignment.
 *
 * <p>A rule attaches to a way, so a narrowing travels with the role it narrows. The way of an organization's owners is
 * never named: they own the project and are exempt from rules.
 *
 * @param source   {@link AccessSource#DIRECT} or {@link AccessSource#TEAM}
 * @param sourceId the id of the {@code project_member} row for a direct membership, of the {@code team_project} row
 *                 for a team
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleRule
 * @see ScopeRule
 */
public record AccessWay(@NotNull AccessSource source, @NotNull UUID sourceId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code source} is {@link AccessSource#ORGANIZATION}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AccessWay {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(sourceId, "sourceId");
        if (source == AccessSource.ORGANIZATION) {
            throw new IllegalArgumentException("An organization's owners are exempt from rules; a rule attaches to a "
                    + "direct membership or a team's assignment");
        }
    }
}
