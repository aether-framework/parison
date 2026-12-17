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

package de.splatgames.parison.server.platform.mcp.core.history;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.platform.mcp.audit.AgentCall;
import de.splatgames.parison.server.platform.mcp.audit.AgentCallPage;
import de.splatgames.parison.server.platform.mcp.audit.AgentCalls;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code agent_calls_read}: what this agent did, call by call, newest first: which tool, prompt or
 * resource, in which project, with what outcome and how many changes were stored, suggested or refused.
 *
 * <p>The log is the connection's own: an agent sees its own calls and no other connection's, even of the same person.
 * The cursor the log hands out reads only this connection's calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AgentCallsReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "agent_calls_read";

    /**
     * The calls one page holds by default.
     */
    public static final int PAGE = 50;

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "Read what this agent did",
            "Lists this agent's own calls, newest first: the tool, prompt or resource, the project, the outcome, how "
                    + "long it took, and how many changes were stored, became suggestions or were refused.",
            Schemas.object()
                    .string("cursor", "The cursor of the previous page, to read the next one.", false, 1024)
                    .integer("limit", "The most calls to return.", false, 1, 200)
                    .build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * The call log, when it is installed.
     */
    @NotNull
    private final ObjectProvider<AgentCalls> calls;

    /**
     * Creates the tool.
     *
     * @param context what every core tool needs
     * @param calls   the call log, when it is installed
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentCallsReadTool(@NotNull final CoreContext context, @NotNull final ObjectProvider<AgentCalls> calls) {
        this.context = Objects.requireNonNull(context, "context");
        this.calls = Objects.requireNonNull(calls, "calls");
    }

    /**
     * Returns the tool as agents see it.
     *
     * @return the tool
     */
    @NotNull
    @Override
    public RegisteredTool registered() {
        return this.tool;
    }

    /**
     * Reads one page of the agent's calls.
     *
     * @param call the call
     * @return the calls, or a refusal
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final AgentCalls log = this.calls.getIfAvailable();
        if (log == null) {
            return CoreContext.refused("This server keeps no log of agents' calls.");
        }
        final AgentCallPage page;
        try {
            page = log.of(Objects.requireNonNull(call.actor().agent()).connectionId(),
                    CoreContext.text(call, "cursor"), call.arguments().path("limit").asInt(PAGE));
        } catch (final IllegalArgumentException unknown) {
            return CoreContext.refused("Unknown cursor; start again without one.");
        }
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final ArrayNode list = result.putArray("calls");
        for (final AgentCall logged : page.calls()) {
            final ObjectNode entry = list.addObject();
            entry.put("at", logged.at().toString());
            entry.put("method", logged.method());
            entry.put("name", logged.name());
            entry.put("project", logged.projectId() == null ? null : logged.projectId().toString());
            entry.put("outcome", logged.outcome());
            entry.put("stored", logged.edits().stored());
            entry.put("suggested", logged.edits().suggested());
            entry.put("refused", logged.edits().refused());
            entry.put("tookMs", logged.took().toMillis());
        }
        if (page.next() != null) {
            result.put("cursor", page.next());
        }
        return this.context.answer(result);
    }
}
