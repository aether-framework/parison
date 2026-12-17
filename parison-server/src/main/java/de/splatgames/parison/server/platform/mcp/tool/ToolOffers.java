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

package de.splatgames.parison.server.platform.mcp.tool;

import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells when the server first offered each module tool to agents, so the tool list can tell a writing tool a module
 * added later from one its person already approved.
 *
 * <p>A connection's person approves the writing tools offered when the agent is connected, and again each time they
 * change its grant ({@link de.splatgames.parison.server.identity.agent.service.AgentConnection#toolsApproved()}). A
 * writing tool first offered after that waits until the person lets writing tools that modules add later work at once
 * for the project, or the project's owners do; a reading tool never waits.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostToolRegistry
 */
@FunctionalInterface
public interface ToolOffers {

    /**
     * Offers whose every tool counts as offered from the start, so none waits.
     */
    @NotNull
    ToolOffers FROM_THE_START = tool -> null;

    /**
     * Returns when the server first offered a tool.
     *
     * @param tool the tool's id, such as {@code core.translation.strings_set}
     * @return the time, or {@code null} if the tool counts as offered from the start
     * @throws NullPointerException if {@code tool} is {@code null}
     */
    @Nullable
    Instant firstOffered(@NotNull final String tool);
}
