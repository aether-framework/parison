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

package de.splatgames.parison.server.identity.profile.persistence;

import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores the profiles of people in projects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface ProjectProfileRepository extends JpaRepository<ProjectProfileEntity, UUID> {

    /**
     * Returns the profile of a person in a project.
     *
     * @param projectId the project
     * @param userId    the person
     * @return the profile, or empty if the person has none in the project yet
     */
    @NotNull
    Optional<ProjectProfileEntity> findByProjectIdAndUserId(@NotNull final UUID projectId,
                                                            @NotNull final UUID userId);
}
