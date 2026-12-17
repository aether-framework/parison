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

package de.splatgames.parison.server.platform.mcp.audit;

import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records and lists agents' calls.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentCall
 */
public interface AgentCalls {

    /**
     * Records a call.
     *
     * @param call the call
     */
    void record(@NotNull final AgentCall call);

    /**
     * Lists one page of a connection's calls.
     *
     * @param connectionId the connection
     * @param cursor       the cursor of the page, or {@code null} for the first
     * @param limit        the most calls on the page
     * @return the page
     */
    @NotNull
    AgentCallPage of(@NotNull final UUID connectionId, @Nullable final String cursor, final int limit);
}
