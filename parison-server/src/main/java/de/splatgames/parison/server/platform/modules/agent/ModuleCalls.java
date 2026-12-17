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
package de.splatgames.parison.server.platform.modules.agent;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Opens the calls through which module code serves an actor: tools, prompts and resource providers all read the
 * project through a {@link ModuleCall} from here, so they never disagree on what a caller may see.
 *
 * <p>The documents of a call are those the person may read, narrowed by the actor's effective access, as
 * {@link CappedDocuments} describes; the services of other modules see the same narrowed documents of their own
 * module. The caller is named by the person's display name and the agent's name, never by account.
 *
 * <p>Implementations are thread-safe; the calls they open are confined to the opening thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleCallService
 */
public interface ModuleCalls {

    /**
     * Returns the modules an actor may see in a project: enabled there, active on the server, and not
     * {@link de.splatgames.parison.server.workspace.project.permission.ModuleAccess#NONE} for the actor.
     *
     * @param access    the actor's effective access to the project
     * @param actor     who acts
     * @param projectId the project
     * @return the modules in the order the project enabled them
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                 @NotNull final Actor actor,
                                 @NotNull final UUID projectId);

    /**
     * Opens a call to one module's code for an actor.
     *
     * @param access    the actor's effective access to the project, computed for this request
     * @param actor     who acts
     * @param projectId the project
     * @param module    the module whose code is called
     * @return the call, open on the calling thread until closed
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the actor may not see the module in the project
     */
    @NotNull
    ModuleCall open(@NotNull final EffectiveAccess access,
                    @NotNull final Actor actor,
                    @NotNull final UUID projectId,
                    @NotNull final ModuleId module);
}
