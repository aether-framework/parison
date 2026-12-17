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


package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Tells who may read what is left of a document that is no longer in its project, such as the rows another document
 * holds for it.
 *
 * <p>A document in the trash is judged as if it were still where it was: by the folders it lay in, with the rules they
 * have now or, for a folder in the trash, had when it was deleted, and by the rules of its module. A document that is
 * gone for good, or whose way up the folders can no longer be followed, has no rights left to ask: only the people who
 * administer the project read what is left of it.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class TrashSight {

    /**
     * Holds the deleted documents and folders.
     */
    @NotNull
    private final FolderTrash trash;

    /**
     * Judges the reader's access.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Creates the component.
     *
     * @param trash holds the deleted documents and folders
     * @param guard judges the reader's access
     * @throws NullPointerException if an argument is {@code null}
     */
    public TrashSight(@NotNull final FolderTrash trash, @NotNull final DocumentGuard guard) {
        this.trash = Objects.requireNonNull(trash, "trash");
        this.guard = Objects.requireNonNull(guard, "guard");
    }

    /**
     * Tells whether somebody may read what is left of a document that is not in the project.
     *
     * @param access     the reader's access
     * @param projectId  the project
     * @param documentId the document
     * @return {@code true} if the document is in the trash and the reader could read it before, or if the reader
     *         administers the project
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean reads(@NotNull final EffectiveAccess access,
                         @NotNull final UUID projectId,
                         @NotNull final UUID documentId) {
        Objects.requireNonNull(access, "access");
        final Optional<FolderTrash.Kept> kept = this.trash.document(Objects.requireNonNull(projectId, "projectId"),
                Objects.requireNonNull(documentId, "documentId"));
        return kept.map(document -> this.reads(access, projectId, document))
                .orElseGet(() -> access.folders().exempt());
    }

    /**
     * Tells whether somebody may read a document as it was before it went to the trash, or as it is in the project.
     *
     * @param access    the reader's access
     * @param projectId the project
     * @param document  the document
     * @return {@code true} if the reader may read it
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean reads(@NotNull final EffectiveAccess access,
                         @NotNull final UUID projectId,
                         @NotNull final FolderTrash.Kept document) {
        final FolderLens lens = Objects.requireNonNull(access, "access").folders();
        final Set<UUID> visited = new HashSet<>();
        @Nullable UUID folder = document.folderId();
        while (folder != null && lens.folder(folder) == null) {
            final Optional<FolderTrash.Trashed> copy = visited.add(folder) ? this.trash.trashed(projectId, folder)
                    : Optional.empty();
            if (copy.isEmpty()) {
                return lens.exempt();
            }
            if (!lens.sawTrashed(copy.get().viewRestricted(), copy.get().viewers())) {
                return false;
            }
            folder = copy.get().parentId();
        }
        return lens.seesDocument(folder, document.id()) && this.guard.allows(access, new DocumentPlace(projectId,
                document.id(), document.moduleId(), document.typeName(), folder), Action.READ);
    }
}
