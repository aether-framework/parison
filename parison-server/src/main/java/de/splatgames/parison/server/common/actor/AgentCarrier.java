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

import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Marks a sign-in that carries an agent: the authentication of a request at the agents' endpoint, its details or its
 * principal.
 *
 * <p>{@link Actors} and {@link ActingAs} look for this type on the current authentication, on its details and on its
 * principal, in that order, and take the agent from the first they find. The person it names must be the signed-in
 * person; a carrier naming another person is ignored, so a mixed-up authentication can never lend an agent to someone
 * else's rows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActingAs#agentFor(UUID)
 */
public interface AgentCarrier {

    /**
     * Returns the account id of the person the agent acts for.
     *
     * @return the person's account id
     */
    @NotNull
    UUID personId();

    /**
     * Returns the agent of this sign-in, with the tool call it is working on if there is one.
     *
     * @return the agent
     */
    @NotNull
    AgentRef agent();
}
