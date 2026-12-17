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

package de.splatgames.parison.server.common.actor;

import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reads the actor of the current request from the security context.
 *
 * <p>A request signed in with a cookie or a personal token gives a person alone; a request at the agents' endpoint
 * gives the person with the agent of its connection. The answer is only valid on the request's thread: code that hands
 * work to another thread passes the {@link Actor} along instead of asking again there.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Actor
 */
public interface Actors {

    /**
     * Returns the actor of the current request.
     *
     * @return the actor
     * @throws IllegalStateException if no person is signed in on this thread
     */
    @NotNull
    Actor current();

    /**
     * Returns the actor of the current request, if a person is signed in.
     *
     * @return the actor, or empty outside a signed-in request
     */
    @NotNull
    Optional<Actor> currentIfAny();
}
