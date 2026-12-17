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

import de.splatgames.parison.server.common.actor.Actor;
import org.jetbrains.annotations.NotNull;

/**
 * Undoes an agent's work, with a preview first.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RevertScope
 */
public interface AgentRevert {

    /**
     * Computes what an undo would do.
     *
     * @param person the person who undoes; the agent's person or someone who may change the places
     * @param scope  what to undo
     * @return the preview
     */
    @NotNull
    RevertPreview preview(@NotNull final Actor person, @NotNull final RevertScope scope);

    /**
     * Runs an undo shown in a preview.
     *
     * @param person the person who undoes
     * @param scope  what to undo, as previewed
     * @param token  the preview's token
     * @return what it did, or a fresh preview when the token no longer matches
     */
    @NotNull
    RevertResult run(@NotNull final Actor person, @NotNull final RevertScope scope, @NotNull final String token);
}
