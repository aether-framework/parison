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

package de.splatgames.parison.server.workspace.project.permission;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where a document sits, as far as permissions care: its project, module, type and folder.
 *
 * @param projectId  the project
 * @param documentId the document
 * @param moduleId   the id of the module the document belongs to
 * @param typeName   the name of the document type inside its module
 * @param folderId   the folder, or {@code null} at the top of the project
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EffectiveAccess
 */
public record DocumentPlace(@NotNull UUID projectId,
                            @NotNull UUID documentId,
                            @NotNull String moduleId,
                            @NotNull String typeName,
                            @Nullable UUID folderId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code folderId} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentPlace {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(typeName, "typeName");
    }
}
