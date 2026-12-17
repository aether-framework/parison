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

package de.splatgames.parison.server.identity.agent.grant;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Everything one agent connection may reach: the projects it was granted, each with its folders, documents and
 * modules.
 *
 * <p>A project not listed is not reached at all. The grant is stored as JSON with {@link #CODEC}: an object with the
 * field {@code projects}, a list of project grants sorted by project id, each with the project's id, optional
 * {@code folders} and {@code documents}, {@code modules} by module id and {@code newWriteTools}; a module grant has
 * {@code types}, {@code actions}, {@code scopes} and {@code suggest}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param projects the granted projects, sorted by project id, each once
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectGrant
 */
public record ConnectionGrant(@NotNull @Unmodifiable List<ProjectGrant> projects) {

    /**
     * The codec of the stored grant, derived from the records.
     */
    @NotNull
    public static final Codec<ConnectionGrant> CODEC = RecordCodecs.derive(ConnectionGrant.class);

    /**
     * Validates the projects and sorts them by id.
     *
     * @throws NullPointerException     if {@code projects} or one of them is {@code null}
     * @throws IllegalArgumentException if a project is granted twice
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConnectionGrant {
        final List<ProjectGrant> sorted = new ArrayList<>(Objects.requireNonNull(projects, "projects"));
        sorted.forEach(project -> Objects.requireNonNull(project, "project"));
        sorted.sort(Comparator.comparing(ProjectGrant::projectId));
        for (int index = 1; index < sorted.size(); index++) {
            if (sorted.get(index).projectId().equals(sorted.get(index - 1).projectId())) {
                throw new IllegalArgumentException("The project " + sorted.get(index).projectId()
                        + " is granted twice");
            }
        }
        projects = List.copyOf(sorted);
    }

    /**
     * Returns a grant of nothing.
     *
     * @return the grant
     */
    @NotNull
    public static ConnectionGrant none() {
        return new ConnectionGrant(List.of());
    }

    /**
     * Returns what the grant allows in one project.
     *
     * @param projectId the project
     * @return the project's grant, or empty if the project is not granted
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @NotNull
    public Optional<ProjectGrant> project(@NotNull final UUID projectId) {
        final String id = Objects.requireNonNull(projectId, "projectId").toString();
        return this.projects.stream().filter(project -> project.projectId().equals(id)).findFirst();
    }
}
