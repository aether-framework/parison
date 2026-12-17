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

package de.splatgames.parison.server.common.change;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Published in the transaction that put files at places of the tree: an upload or import, a file moved or renamed, a
 * folder renamed or moved with the files below it, files brought back from the trash. Listeners react after it
 * committed; documents that waited for a file at such a place are pointed at it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param projectId the project
 * @param folderId  the folder the place lies in, or below which places changed; {@code null} for the top
 * @param fileName  the name of the one file placed in the folder, or {@code null} when any place below the folder may
 *                  have changed
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FilesPlaced(@NotNull UUID projectId, @Nullable UUID folderId, @Nullable String fileName) {

    /**
     * Validates the project.
     *
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FilesPlaced {
        Objects.requireNonNull(projectId, "projectId");
    }

    /**
     * Describes one file put at its place.
     *
     * @param projectId the project
     * @param folderId  its folder, or {@code null} for the top
     * @param fileName  its name
     * @return the event
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static FilesPlaced file(@NotNull final UUID projectId,
                                   @Nullable final UUID folderId,
                                   @NotNull final String fileName) {
        return new FilesPlaced(projectId, folderId, Objects.requireNonNull(fileName, "fileName"));
    }

    /**
     * Describes files that may have reached any place below a folder.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the whole project
     * @return the event
     */
    @NotNull
    @Contract("_, _ -> new")
    public static FilesPlaced below(@NotNull final UUID projectId, @Nullable final UUID folderId) {
        return new FilesPlaced(projectId, folderId, null);
    }
}
