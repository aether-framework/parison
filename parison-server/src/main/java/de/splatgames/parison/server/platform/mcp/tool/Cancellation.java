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

/**
 * Tells a running call whether its client went away.
 *
 * <p>A call checks it before it applies anything; a cancelled call applies nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolDispatcher
 */
@FunctionalInterface
public interface Cancellation {

    /**
     * Tells whether the call was cancelled.
     *
     * @return {@code true} if the client cancelled the call or closed its stream
     */
    boolean cancelled();
}
