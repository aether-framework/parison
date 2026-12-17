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
import de.splatgames.parison.server.platform.mcp.tool.ToolRegistry;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Serves Parison's tools to clients of the legacy generation (2025-03-26 to 2025-11-25), without sessions.
 *
 * <p>The SDK's stateless transport handles HTTP: the content type, the {@code Accept} header, the request size and
 * the {@code Origin} check. This handler answers the methods, and only these (prompts, resources and completions
 * through {@link LegacyContent}):
 * <ul>
 *   <li>{@code initialize}: the server's capabilities ({@code tools}, {@code prompts}, {@code resources} without
 *       subscriptions, {@code completions}) and the revision: the client's own when this
 *       server speaks it, else {@value Generation#LATEST_LEGACY}. No session is made: every later request stands
 *       alone, as on the modern side.</li>
 *   <li>{@code ping}: an empty result.</li>
 *   <li>{@code tools/list}: the tools the agent may use now, one page; a cursor is unknown.</li>
 *   <li>{@code tools/call}: the arguments are checked against the published schema first, and a mismatch is a tool
 *       error the model can correct, as on the modern side; then the dispatcher runs the call. An unknown or hidden
 *       tool is a protocol error ({@code -32602}).</li>
 *   <li>{@code prompts/list}, {@code prompts/get}, {@code resources/list}, {@code resources/templates/list},
 *       {@code resources/read} and {@code completion/complete}: as {@link LegacyContent} describes.</li>
 *   <li>Every other method is unknown ({@code -32601}). Notifications are accepted and ignored; the endpoint itself
 *       handles {@code notifications/cancelled}.</li>
 * </ul>
 * The handler never throws to the transport, whose own error answer would name the exception's message; anything
 * unexpected is logged and answered as {@code -32603} without detail.
 *
 * <p>Thread-safe; runs on the request's thread, so it acts as the agent the endpoint checked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LegacyHandler implements McpStatelessServerHandler {

    /**
     * Logs unexpected failures.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(LegacyHandler.class);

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
     * Checks arguments against published schemas.
     */
    @NotNull
    private final JsonSchemaValidator validator;

    /**
     * Reads parameters.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * Answers the methods of prompts, resources and completions.
     */
    @NotNull
    private final LegacyContent content;

    /**
     * What the server tells a client about itself.
     */
    @NotNull
    private final McpSchema.Implementation server;

    /**
     * What the server tells the model about itself.
     */
    @NotNull
    private final String instructions;

    /**
     * Creates the handler.
     *
     * @param registry     lists and finds tools
     * @param dispatcher   runs calls
     * @param shapes       writes tools and results
     * @param validator    checks arguments against published schemas
     * @param json         reads parameters
     * @param content      answers the methods of prompts, resources and completions
     * @param server       what the server tells a client about itself
     * @param instructions what the server tells the model about itself
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegacyHandler(@NotNull final ToolRegistry registry,
                         @NotNull final ToolDispatcher dispatcher,
                         @NotNull final ToolShapes shapes,
                         @NotNull final JsonSchemaValidator validator,
                         @NotNull final JsonMapper json,
                         @NotNull final LegacyContent content,
                         @NotNull final McpSchema.Implementation server,
                         @NotNull final String instructions) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.shapes = Objects.requireNonNull(shapes, "shapes");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.json = Objects.requireNonNull(json, "json");
        this.content = Objects.requireNonNull(content, "content");
        this.server = Objects.requireNonNull(server, "server");
        this.instructions = Objects.requireNonNull(instructions, "instructions");
    }

    /**
     * Answers one request.
     *
     * @param transportContext the transport context, carrying the endpoint's {@link McpRequest}
     * @param request          the request
     * @return the response, never an error signal
     */
    @NotNull
    @Override
    public Mono<JSONRPCResponse> handleRequest(@NotNull final McpTransportContext transportContext,
                                               @NotNull final McpSchema.JSONRPCRequest request) {
        return Mono.fromSupplier(() -> {
            try {
                return this.answer(McpRequest.of(transportContext), request);
            } catch (final RuntimeException failure) {
                LOG.error("A legacy MCP request failed inside Parison", failure);
                return JSONRPCResponse.error(request.id(), new JSONRPCError(McpSchema.ErrorCodes.INTERNAL_ERROR,
                        "Internal error", null));
            }
        });
    }

    /**
     * Accepts a notification; the endpoint already acted on cancellations.
     *
     * @param transportContext the transport context
     * @param notification     the notification
     * @return completes at once
     */
    @NotNull
    @Override
    public Mono<Void> handleNotification(@NotNull final McpTransportContext transportContext,
                                         @NotNull final McpSchema.JSONRPCNotification notification) {
        return Mono.empty();
    }

    /**
     * Answers one request on the calling thread.
     *
     * @param request the endpoint's request
     * @param message the JSON-RPC request
     * @return the response
     */
    @NotNull
    private JSONRPCResponse answer(@NotNull final McpRequest request, @NotNull final McpSchema.JSONRPCRequest message) {
        final JsonNode params = message.params() == null ? this.json.createObjectNode()
                : this.json.valueToTree(message.params());
        return switch (message.method()) {
            case McpSchema.METHOD_INITIALIZE -> JSONRPCResponse.result(message.id(), this.initialize(params));
            case McpSchema.METHOD_PING -> JSONRPCResponse.result(message.id(), Map.of());
            case McpSchema.METHOD_TOOLS_LIST -> params.hasNonNull("cursor")
                    ? invalid(message, "Unknown cursor")
                    : JSONRPCResponse.result(message.id(), new McpSchema.ListToolsResult(this.registry
                    .visible(request.actor()).stream().map(this.shapes::legacy).toList(), null, null));
            case McpSchema.METHOD_TOOLS_CALL -> this.call(request, message, params);
            case McpSchema.METHOD_PROMPT_LIST, McpSchema.METHOD_PROMPT_GET, McpSchema.METHOD_RESOURCES_LIST,
                 McpSchema.METHOD_RESOURCES_TEMPLATES_LIST, McpSchema.METHOD_RESOURCES_READ,
                 McpSchema.METHOD_COMPLETION_COMPLETE -> this.content.answer(request, message, params);
            default -> JSONRPCResponse.error(message.id(), new JSONRPCError(McpSchema.ErrorCodes.METHOD_NOT_FOUND,
                    "Method not found: " + message.method(), null));
        };
    }

    /**
     * Answers {@code initialize}.
     *
     * @param params the parameters
     * @return the result
     */
    @NotNull
    private McpSchema.InitializeResult initialize(@NotNull final JsonNode params) {
        final String asked = params.path("protocolVersion").asString("");
        final String version = Generation.LEGACY_VERSIONS.contains(asked) ? asked : Generation.LATEST_LEGACY;
        return new McpSchema.InitializeResult(version, McpSchema.ServerCapabilities.builder().tools(false)
                .prompts(false).resources(false, false).completions().build(),
                this.server, this.instructions, null);
    }

    /**
     * Answers {@code tools/call}.
     *
     * @param request the endpoint's request
     * @param message the JSON-RPC request
     * @param params  the parameters
     * @return the response
     */
    @NotNull
    private JSONRPCResponse call(@NotNull final McpRequest request,
                                 @NotNull final McpSchema.JSONRPCRequest message,
                                 @NotNull final JsonNode params) {
        final String name = params.path("name").asString(null);
        if (name == null) {
            return invalid(message, "params.name is required");
        }
        final Optional<RegisteredTool> tool = this.registry.find(request.actor(), name);
        if (tool.isEmpty()) {
            return invalid(message, "Unknown tool: " + name);
        }
        final JsonNode arguments = params.path("arguments").isObject() ? params.get("arguments")
                : this.json.createObjectNode();
        final JsonSchemaValidator.ValidationResponse valid = this.validator.validate(
                PlainJson.object(tool.get().inputSchema()), PlainJson.object(arguments));
        if (!valid.valid()) {
            return JSONRPCResponse.result(message.id(), new McpSchema.CallToolResult(List.of(
                    new McpSchema.TextContent(null, "Invalid arguments: " + valid.errorMessage(), null)), true, null,
                    null));
        }
        return JSONRPCResponse.result(message.id(), this.shapes.legacy(this.dispatcher.call(request.actor(), name,
                arguments, request.cancellation())));
    }

    /**
     * Answers an invalid request.
     *
     * @param message the request
     * @param why     the message
     * @return the error response
     */
    @NotNull
    private static JSONRPCResponse invalid(@NotNull final McpSchema.JSONRPCRequest message,
                                           @Nullable final String why) {
        return JSONRPCResponse.error(message.id(), new JSONRPCError(McpSchema.ErrorCodes.INVALID_PARAMS,
                Objects.requireNonNullElse(why, "Invalid params"), null));
    }
}
