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

import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Checks the changes of one write of a module's document against the writer's access, down to module scopes.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WriteRefused
 */
public interface WriteGuard {

    /**
     * Checks a write.
     *
     * @param access  the writer's access to the project
     * @param place   the document written
     * @param changes the changes the write is about to store
     * @throws WriteRefused if the writer may not make one of the changes; it lists every such change
     */
    void check(@NotNull final EffectiveAccess access,
               @NotNull final DocumentPlace place,
               @NotNull final List<DocumentChange> changes);
}
