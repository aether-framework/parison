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

package de.splatgames.parison.server.workspace.project.permission.model;

import de.splatgames.parison.server.workspace.project.permission.AccessWay;
import de.splatgames.parison.server.workspace.project.service.AccessSource;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One way a person reaches a project, with the role it gives: a row of the {@code project_access} view.
 *
 * @param source   the kind of way
 * @param sourceId the {@code project_member} row, the {@code team_project} row, or the organization membership
 * @param role     the role the way gives
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PersonWay(@NotNull AccessSource source, @NotNull UUID sourceId, @NotNull ProjectRole role) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PersonWay {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(role, "role");
    }

    /**
     * Returns the way as rules name it.
     *
     * @return the way, or {@code null} for an organization's owners, whom no rule names
     */
    @Nullable
    public AccessWay way() {
        return this.source == AccessSource.ORGANIZATION ? null : new AccessWay(this.source, this.sourceId);
    }
}
