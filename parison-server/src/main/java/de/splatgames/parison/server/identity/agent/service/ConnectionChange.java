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

package de.splatgames.parison.server.identity.agent.service;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import org.jetbrains.annotations.Nullable;

/**
 * A change of a connection by its person; a {@code null} component leaves that part as it is.
 *
 * @param name           the new name, or {@code null}
 * @param ownParticipant the new appearance, or {@code null}
 * @param mode           the new mode, or {@code null}
 * @param grant          the new grant, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentConnections#change(de.splatgames.parison.server.common.actor.Actor, java.util.UUID, ConnectionChange)
 */
public record ConnectionChange(@Nullable String name,
                               @Nullable Boolean ownParticipant,
                               @Nullable AgentMode mode,
                               @Nullable ConnectionGrant grant) {
}
