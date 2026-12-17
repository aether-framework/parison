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

package de.splatgames.parison.server.content.folder.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Reads and writes {@link FolderEntity folders}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface FolderRepository extends JpaRepository<FolderEntity, UUID> {

    /**
     * Lists every folder of a project.
     *
     * @param projectId the project
     * @return the folders, in id order
     */
    @NotNull
    List<FolderEntity> findByProjectIdOrderByIdAsc(@NotNull final UUID projectId);

    /**
     * Lists every folder of several projects.
     *
     * @param projectIds the projects
     * @return their folders, in no particular order
     */
    @NotNull
    List<FolderEntity> findByProjectIdIn(@NotNull final Collection<UUID> projectIds);

    /**
     * Finds a folder of a project.
     *
     * @param id        the folder id
     * @param projectId the project it must belong to
     * @return the folder, or empty if the project has no such folder
     */
    @NotNull
    Optional<FolderEntity> findByIdAndProjectId(@NotNull final UUID id, @NotNull final UUID projectId);
}
