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

package de.splatgames.parison.server.content.suggestion.service;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Says that the suggestions of a document, or the proposed creations of a project, changed: one was made, decided,
 * cleared or turned stale. Published as an application event; the live channel tells the people who look once the
 * change committed.
 *
 * @param projectId  the project
 * @param documentId the document, or {@code null} for a proposed creation
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SuggestionsChanged(@NotNull UUID projectId, @Nullable UUID documentId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SuggestionsChanged {
        Objects.requireNonNull(projectId, "projectId");
    }
}
