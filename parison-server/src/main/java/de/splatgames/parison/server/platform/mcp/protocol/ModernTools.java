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

package de.splatgames.parison.server.platform.mcp.protocol;

import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.ToolRegistry;
import io.modelcontextprotocol.modern.McpException;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository;
import io.modelcontextprotocol.modern.server.feature.ToolsPage;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Serves Parison's tools to clients of the modern generation, through the SDK's tool feature.
 *
 * <p>The SDK asks this repository for the list and for one tool by name; both answer for the agent of the request,
 * from {@link ToolRegistry}, so the list and every call are filtered by the connection's grant at that moment. The
 * SDK checks a call's arguments against the tool's published schema before the handler runs and answers a mismatch
 * itself, as a tool error the model can correct; an unknown name is a protocol error. The list is one page in a fixed
 * order; a cursor is never handed out, so any cursor a client sends is unknown.
 *
 * <p>A call whose client asked for progress is answered as a stream, and the call's cancellation then writes a
 * progress notification before the dispatcher's last check, so a client that closed the stream is noticed before
 * anything is written.
 *
 * <p>Thread-safe; runs on the request's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModernTools implements McpSyncToolRepository {

    /**
     * Lists and finds tools.
     */
    @NotNull
    private final ToolRegistry registry;

    /**
     * Runs calls.
     */
    @NotNull
    private final ToolDispatcher dispatcher;

    /**
     * Writes tools and results.
     */
    @NotNull
    private final ToolShapes shapes;

    /**
     * Reads arguments as JSON trees.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * Creates the repository.
     *
     * @param registry   lists and finds tools
     * @param dispatcher runs calls
     * @param shapes     writes tools and results
     * @param json       reads arguments as JSON trees
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModernTools(@NotNull final ToolRegistry registry,
                       @NotNull final ToolDispatcher dispatcher,
                       @NotNull final ToolShapes shapes,
                       @NotNull final JsonMapper json) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.shapes = Objects.requireNonNull(shapes, "shapes");
        this.json = Objects.requireNonNull(json, "json");
    }

    /**
     * Lists the tools the request's agent may use.
     *
     * @param ctx    the request
     * @param cursor the client's cursor; any is unknown
     * @return the tools, one page, not to be cached across connections
     * @throws McpException with {@code -32602} for a cursor
     */
    @NotNull
    @Override
    public ToolsPage list(@NotNull final McpRequestContext ctx, @Nullable final String cursor) {
        if (cursor != null) {
            throw McpException.invalidParams("Unknown cursor");
        }
        final McpRequest request = McpRequest.of(ctx.transportContext());
        return new ToolsPage(this.registry.visible(request.actor()).stream().map(this.shapes::modern).toList(), null,
                0L, McpSchema.CacheScope.PRIVATE);
    }

    /**
     * Finds a tool the request's agent may use.
     *
     * @param ctx  the request
     * @param name the published name
     * @return the tool with its handler, or {@code null} if the agent may use none of that name
     */
    @Nullable
    @Override
    public McpSyncTool find(@NotNull final McpRequestContext ctx, @NotNull final String name) {
        final McpRequest request = McpRequest.of(ctx.transportContext());
        final RegisteredTool tool = this.registry.find(request.actor(), name).orElse(null);
        if (tool == null) {
            return null;
        }
        return McpSyncTool.of(this.shapes.modern(tool), (context, call) -> {
            final JsonNode arguments = this.json.valueToTree(call.arguments() == null ? Map.of() : call.arguments());
            if (context.progressToken() == null) {
                return McpSyncResponse.result(this.shapes.modern(this.run(request, name, arguments)));
            }
            return McpSyncResponse.streaming(notifier -> {
                final AtomicInteger step = new AtomicInteger();
                request.cancellation().probe(() -> notifier.progress(step.incrementAndGet(), null,
                        "Checking the call"));
                try {
                    return this.shapes.modern(this.run(request, name, arguments));
                } finally {
                    request.cancellation().probe(null);
                }
            });
        });
    }

    /**
     * Runs a call through the dispatcher.
     *
     * @param request   the request
     * @param name      the published name
     * @param arguments the arguments
     * @return the outcome
     */
    @NotNull
    private ToolOutcome run(@NotNull final McpRequest request,
                            @NotNull final String name,
                            @NotNull final JsonNode arguments) {
        return this.dispatcher.call(request.actor(), name, arguments, request.cancellation());
    }
}
