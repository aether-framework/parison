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

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What an undo would do, shown before it runs.
 *
 * @param token               binds a run to this preview, the person and the connection; useless to anyone else
 * @param documents           what it does per document
 * @param suggestionsToReject how many open suggestions of the agent it rejects; always {@code 0}, since an undo leaves
 *                            suggestions to their own decision
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentRevert
 */
public record RevertPreview(@NotNull String token,
                            @NotNull @Unmodifiable List<DocumentRevert> documents,
                            int suggestionsToReject) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if {@code suggestionsToReject} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RevertPreview {
        Objects.requireNonNull(token, "token");
        documents = List.copyOf(documents);
        if (suggestionsToReject < 0) {
            throw new IllegalArgumentException("A count is not negative");
        }
    }
}
