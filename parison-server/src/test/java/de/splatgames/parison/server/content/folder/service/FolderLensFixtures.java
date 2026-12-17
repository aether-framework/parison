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

package de.splatgames.parison.server.content.folder.service;

import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Builds folder lenses for tests outside the folder package, which cannot reach the lens's constructor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FolderLensFixtures {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private FolderLensFixtures() {
    }

    /**
     * Creates a person's lens as {@link FolderAccess} would.
     *
     * @param projectId  the project
     * @param role       the person's role
     * @param folders    every folder of the project, by id
     * @param visible    the folders the person sees
     * @param changeable the folders folder rules let the person change
     * @return the lens
     */
    @NotNull
    public static FolderLens of(@NotNull final UUID projectId,
                                @NotNull final ProjectRole role,
                                @NotNull final Map<UUID, FolderEntity> folders,
                                @NotNull final Set<UUID> visible,
                                @NotNull final Set<UUID> changeable) {
        return new FolderLens(projectId, role, folders, visible, changeable);
    }
}
