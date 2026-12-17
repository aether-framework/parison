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
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Reads and writes {@link FolderRuleEntity folder rules}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface FolderRuleRepository extends JpaRepository<FolderRuleEntity, UUID> {

    /**
     * Lists the rules of some folders.
     *
     * @param folderIds the folders
     * @return their rules, in no particular order
     */
    @NotNull
    List<FolderRuleEntity> findByFolderIdIn(@NotNull final Collection<UUID> folderIds);

    /**
     * Lists the rules of one folder.
     *
     * @param folderId the folder
     * @return its rules, in no particular order
     */
    @NotNull
    List<FolderRuleEntity> findByFolderId(@NotNull final UUID folderId);

    /**
     * Deletes the rules of one folder.
     *
     * @param folderId the folder
     * @return how many rules were deleted
     */
    @Modifying
    @Query("delete from FolderRuleEntity r where r.folderId = :folderId")
    int deleteByFolder(@NotNull @Param("folderId") final UUID folderId);
}
