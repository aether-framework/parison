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

package de.splatgames.parison.server.workspace.project.persistence;

import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.repository.Repository;

/**
 * Reads the ways people reach projects; the view behind it cannot be written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectAccessEntity
 */
public interface ProjectAccessRepository extends Repository<ProjectAccessEntity, ProjectAccessEntity.Key> {

    /**
     * Returns every way a person reaches a project.
     *
     * @param projectId the project
     * @param userId    the person
     * @return the ways in no particular order; empty if the person cannot see the project
     */
    @NotNull
    List<ProjectAccessEntity> findByProjectIdAndUserId(@NotNull final UUID projectId, @NotNull final UUID userId);

    /**
     * Returns every way anybody reaches a project.
     *
     * @param projectId the project
     * @return the ways in no particular order
     */
    @NotNull
    List<ProjectAccessEntity> findByProjectId(@NotNull final UUID projectId);

    /**
     * Returns every way a person reaches any project.
     *
     * @param userId the person
     * @return the ways in no particular order
     */
    @NotNull
    List<ProjectAccessEntity> findByUserId(@NotNull final UUID userId);
}
