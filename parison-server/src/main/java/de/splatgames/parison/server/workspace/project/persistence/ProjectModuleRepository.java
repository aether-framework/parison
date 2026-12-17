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
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores which modules projects use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectModuleEntity
 */
public interface ProjectModuleRepository extends JpaRepository<ProjectModuleEntity, UUID> {

    /**
     * Returns the modules a project uses, in the order they were enabled.
     *
     * @param projectId the project
     * @return the module records, oldest first
     */
    @NotNull
    List<ProjectModuleEntity> findByProjectIdOrderByEnabledAtAscModuleIdAsc(@NotNull final UUID projectId);

    /**
     * Returns the record that a project uses a module.
     *
     * @param projectId the project
     * @param moduleId  the module id
     * @return the record, or empty if the project does not use the module
     */
    @NotNull
    Optional<ProjectModuleEntity> findByProjectIdAndModuleId(@NotNull final UUID projectId,
                                                              @NotNull final String moduleId);
}
