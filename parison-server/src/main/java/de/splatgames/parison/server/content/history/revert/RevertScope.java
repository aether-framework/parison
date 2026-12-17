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

package de.splatgames.parison.server.content.history.revert;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What to undo: an agent's work in a window, across the project or in one document.
 *
 * @param connectionId the agent's connection
 * @param window       how far back
 * @param documentId   one document, or {@code null} for everything
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentRevert
 */
public record RevertScope(@NotNull UUID connectionId, @NotNull RevertWindow window, @Nullable UUID documentId) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code connectionId} or {@code window} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RevertScope {
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(window, "window");
    }
}
