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


package de.splatgames.parison.server.platform.mcp.tool.core;

import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import org.jetbrains.annotations.NotNull;

/**
 * A tool Parison itself offers agents, for every module: listing projects, reading any document, generic changes.
 *
 * <p>Implementations are Spring beans; the registry lists every one of them for a connection that reaches at least
 * one project, under its own name, and the dispatcher hands calls to it after the connection's call budget took the
 * call. A core tool checks access itself, with the
 * {@link de.splatgames.parison.server.workspace.project.permission.Permissions} of the project its arguments name,
 * and writes nothing itself: it hands the edits it wants to
 * {@link de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter}, which routes them by the connection's
 * mode as it does a module tool's.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #registered()} returns the same tool on every call. Its name has no dot and no {@code __}, so it never
 *       reads as a module's tool, and its {@link RegisteredTool#moduleId()} is {@code null}.</li>
 *   <li>{@link #call(CoreToolCall)} receives arguments that already passed the tool's input schema. A failure the
 *       agent can act on is a result with {@link ToolOutcome#error()} set and a plain sentence, never an
 *       exception; an exception is reported to the agent as a failure of Parison and logged.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CoreToolCall
 */
public interface CoreTool {

    /**
     * Returns the tool as agents see it.
     *
     * @return the tool
     */
    @NotNull
    RegisteredTool registered();

    /**
     * Runs one call.
     *
     * @param call the call
     * @return what the agent reads
     */
    @NotNull
    ToolOutcome call(@NotNull final CoreToolCall call);
}
