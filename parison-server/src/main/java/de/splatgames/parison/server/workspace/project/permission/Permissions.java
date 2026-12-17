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

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Computes what an actor may do: the one question every check asks, for people and agents alike.
 *
 * <p>Implementations are thread-safe and compute every answer anew from the stored roles and rules; they never keep an
 * answer under a key that leaves out the agent's connection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EffectiveAccess
 */
public interface Permissions {

    /**
     * Computes an actor's access to a project.
     *
     * @param projectId the project
     * @param actor     who acts
     * @return the access; one that allows nothing when the actor may not see the project
     */
    @NotNull
    EffectiveAccess of(@NotNull final UUID projectId, @NotNull final Actor actor);

    /**
     * Returns the rows of a recorded table an actor sees, for queries across documents such as search and history.
     *
     * @param actor     who acts
     * @param projectId the project, or {@code null} for every project the actor sees
     * @return the scope, with the modules hidden from the actor
     */
    @NotNull
    FolderAccess.RowScope rows(@NotNull final Actor actor, @Nullable final UUID projectId);
}
