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

package de.splatgames.parison.server.workspace.activity.persistence;

import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores when users last opened or changed documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RecentDocumentEntity
 */
public interface RecentDocumentRepository extends JpaRepository<RecentDocumentEntity, UUID> {

    /**
     * Returns the row of a user and a document.
     *
     * @param userId     the user
     * @param documentId the document
     * @return the row, or empty if the user never opened or changed the document
     */
    @NotNull
    Optional<RecentDocumentEntity> findByUserIdAndDocumentId(@NotNull final UUID userId,
                                                            @NotNull final UUID documentId);
}
