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

package de.splatgames.parison.server.content.document.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentEntity
 */
public interface DocumentRepository extends JpaRepository<DocumentEntity, UUID> {

    /**
     * Returns the documents of a project.
     *
     * @param projectId the project
     * @return the documents ordered by module, type and name
     */
    @NotNull
    List<DocumentEntity> findByProjectIdOrderByModuleIdAscTypeNameAscNameAsc(@NotNull final UUID projectId);

    /**
     * Returns the documents of one type in a project.
     *
     * @param projectId the project
     * @param moduleId  the module of the type
     * @param typeName  the type's name within the module
     * @return the documents ordered by id
     */
    @NotNull
    List<DocumentEntity> findByProjectIdAndModuleIdAndTypeNameOrderByIdAsc(@NotNull final UUID projectId,
                                                                          @NotNull final String moduleId,
                                                                          @NotNull final String typeName);

    /**
     * Returns a document of a project.
     *
     * @param id        the document id
     * @param projectId the project the document must belong to
     * @return the document, or empty if the project has no document with that id
     */
    @NotNull
    Optional<DocumentEntity> findByIdAndProjectId(@NotNull final UUID id, @NotNull final UUID projectId);

    /**
     * Tells whether a folder holds a document whose name has a key, other than one document.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @param nameKey   the key of the name
     * @param except    the document to leave out, such as the one being renamed
     * @return {@code true} if such a document exists
     */
    boolean existsByProjectIdAndFolderIdAndNameKeyAndIdNot(@NotNull final UUID projectId,
                                                          @NotNull final UUID folderId,
                                                          @NotNull final String nameKey,
                                                          @NotNull final UUID except);

    /**
     * Tells whether the top of a project holds a document whose name has a key, other than one document.
     *
     * @param projectId the project
     * @param nameKey   the key of the name
     * @param except    the document to leave out, such as the one being renamed
     * @return {@code true} if such a document exists
     */
    boolean existsByProjectIdAndFolderIdIsNullAndNameKeyAndIdNot(@NotNull final UUID projectId,
                                                                @NotNull final String nameKey,
                                                                @NotNull final UUID except);

    /**
     * Lists the documents in some folders.
     *
     * @param folderIds the folders
     * @return the documents, in id order
     */
    @NotNull
    List<DocumentEntity> findByFolderIdInOrderByIdAsc(@NotNull final Collection<UUID> folderIds);

    /**
     * Lists the documents at the top of a project.
     *
     * @param projectId the project
     * @return the documents, in id order
     */
    @NotNull
    List<DocumentEntity> findByProjectIdAndFolderIdIsNullOrderByIdAsc(@NotNull final UUID projectId);

    /**
     * Stores computed progress and open work in a row whose stored values are missing or unreadable, if the row still
     * has the given version.
     *
     * <p>The bulk update bypasses the optimistic lock: it neither checks nor raises the version beyond the guard in
     * its condition, so a client's next change based on that version still succeeds.
     *
     * @param id       the document id
     * @param version  the version the values were computed from
     * @param progress the progress as compact JSON
     * @param work     the open work as compact JSON
     * @return the number of updated rows, 0 if the document changed in the meantime
     */
    @Modifying
    @Query("update DocumentEntity d set d.progress = :progress, d.work = :work "
            + "where d.id = :id and d.version = :version")
    int storeMeasures(@NotNull @Param("id") final UUID id,
                      @Param("version") final long version,
                      @NotNull @Param("progress") final String progress,
                      @NotNull @Param("work") final String work);

    /**
     * Counts the stored documents of every module, type and data version, on every project.
     *
     * @return one count per module, type name and data version, sorted by them
     */
    @NotNull
    @Query("select new de.splatgames.parison.server.content.document.persistence.DataVersionCount("
            + "d.moduleId, d.typeName, d.dataVersion, count(d)) from DocumentEntity d "
            + "group by d.moduleId, d.typeName, d.dataVersion "
            + "order by d.moduleId, d.typeName, d.dataVersion")
    List<DataVersionCount> countDataVersions();

    /**
     * Returns which of some documents are in a project, without reading their content.
     *
     * @param projectId the project
     * @param ids       the documents to look for
     * @return the ids of those that are documents of the project
     */
    @NotNull
    @Query("select d.id from DocumentEntity d where d.projectId = :projectId and d.id in :ids")
    List<UUID> idsInProject(@NotNull @Param("projectId") final UUID projectId,
                            @NotNull @Param("ids") final Collection<UUID> ids);

    /**
     * Locks the row of a document until the transaction ends.
     *
     * <p>Whoever writes something that belongs to a document but leaves the document's version alone, such as a
     * person's preferences of it, holds this lock while writing; moving the document to the trash holds it while it
     * copies what belongs to the document, so no such write falls between the copy and the deletion.
     *
     * @param id the document id
     * @return one entry if the document exists, none if it does not
     */
    @NotNull
    @Query(value = "select 1 from document where id = :id for update", nativeQuery = true)
    List<Integer> lockRow(@NotNull @Param("id") final UUID id);
}
