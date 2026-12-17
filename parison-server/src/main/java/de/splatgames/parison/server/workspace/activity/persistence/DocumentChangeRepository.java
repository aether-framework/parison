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

import de.splatgames.parison.server.workspace.activity.service.ActivityService;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores the recorded document changes; the queries of the change list live in {@link ActivityService}, because
 * their filters are optional.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentChangeEntity
 */
public interface DocumentChangeRepository extends JpaRepository<DocumentChangeEntity, UUID> {

    /**
     * Returns the changes of a document, oldest first.
     *
     * @param documentId the document
     * @return the changes ordered by time, then by id
     */
    @NotNull
    List<DocumentChangeEntity> findByDocumentIdOrderByChangedAtAscIdAsc(@NotNull final UUID documentId);

    /**
     * Returns the latest change of a document.
     *
     * @param documentId the document
     * @return the change with the latest time, the latest id among equal times; empty if the document has none
     */
    @NotNull
    Optional<DocumentChangeEntity> findFirstByDocumentIdOrderByChangedAtDescIdDesc(@NotNull final UUID documentId);

    /**
     * Moves the place of a document's changes, after the document moved, so they are judged by where it is now.
     *
     * @param documentId the document
     * @param folder     its folder now, or {@code null} for the top of the project
     * @return how many rows changed
     */
    @Modifying(flushAutomatically = true)
    @Query("update DocumentChangeEntity c set c.folderId = :folder where c.documentId = :documentId "
            + "and c.subject = de.splatgames.parison.server.workspace.activity.service.ChangeSubject.DOCUMENT")
    int relocate(@NotNull @Param("documentId") final UUID documentId, @Nullable @Param("folder") final UUID folder);

    /**
     * Moves the place of a file's changes, after the file moved, so they are judged by where it is now.
     *
     * @param fileId the file
     * @param folder its folder now, or {@code null} for the top of the project
     * @return how many rows changed
     */
    @Modifying(flushAutomatically = true)
    @Query("update DocumentChangeEntity c set c.folderId = :folder where c.documentId = :fileId "
            + "and c.subject = de.splatgames.parison.server.workspace.activity.service.ChangeSubject.FILE")
    int relocateFile(@NotNull @Param("fileId") final UUID fileId, @Nullable @Param("folder") final UUID folder);

    /**
     * Moves the place of the changes recorded in some folders to another folder, after those folders were deleted.
     *
     * @param folders the deleted folders
     * @param target  the folder to place the changes in, or {@code null} for the top of the project
     * @return how many rows changed
     */
    @Modifying(flushAutomatically = true)
    @Query("update DocumentChangeEntity c set c.folderId = :target where c.folderId in :folders")
    int relocateFrom(@NotNull @Param("folders") final Collection<UUID> folders,
                     @Nullable @Param("target") final UUID target);
}
