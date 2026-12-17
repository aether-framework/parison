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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What running an undo did.
 *
 * @param ran                 {@code true} if it ran; {@code false} if the token no longer matched
 * @param documents           what it did per document; empty when it did not run
 * @param rejectedSuggestions how many open suggestions it rejected; always {@code 0}, since an undo leaves suggestions
 *                            to their own decision
 * @param fresh               the current preview when it did not run, to show instead; {@code null} when it ran
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentRevert#run(de.splatgames.parison.server.common.actor.Actor, RevertScope, String)
 */
public record RevertResult(boolean ran,
                           @NotNull @Unmodifiable List<DocumentRevert> documents,
                           int rejectedSuggestions,
                           @Nullable RevertPreview fresh) {

    /**
     * Validates the components and copies the list.
     *
     * @throws NullPointerException     if {@code documents} or an element is {@code null}
     * @throws IllegalArgumentException if a run carries a fresh preview, or a refused run none
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RevertResult {
        documents = List.copyOf(documents);
        if (ran == (fresh != null)) {
            throw new IllegalArgumentException("A run that did not happen carries a fresh preview, a run none");
        }
    }
}
