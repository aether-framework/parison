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

package de.splatgames.parison.server.content.document.patch;

import de.splatgames.parison.server.common.actor.Actor;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Applies base-checked patches to whole documents, all or nothing.
 *
 * <p>Implementations are thread-safe and store through the documents' existing versioned save, checked for the actor
 * like any other save.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PathEdit
 */
public interface DocumentPatches {

    /**
     * Applies a patch.
     *
     * @param actor who changes the documents
     * @param edits the edits, in order; they may span several documents of one project
     * @return what became of every edit
     */
    @NotNull
    PatchResult apply(@NotNull final Actor actor, @NotNull final List<PathEdit> edits);
}
