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

import de.splatgames.parison.server.platform.mcp.content.ListedResource;
import de.splatgames.parison.server.platform.mcp.content.PromptArgument;
import de.splatgames.parison.server.platform.mcp.content.RegisteredPrompt;
import de.splatgames.parison.server.platform.mcp.content.RegisteredResourceTemplate;
import de.splatgames.parison.server.platform.mcp.content.ResourcePage;
import de.splatgames.parison.server.platform.mcp.content.ResourceRead;
import de.splatgames.parison.server.platform.mcp.content.prompt.HostPromptRegistry;
import de.splatgames.parison.server.platform.mcp.content.prompt.ResolvedPrompt;
import de.splatgames.parison.server.platform.mcp.content.resource.HostResourceRegistry;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse.JSONRPCError;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Serves Parison's prompts and resources to clients of the legacy generation (2025-03-26 to 2025-11-25), with
 * completions, for {@link LegacyHandler}.
 *
 * <p>The methods are {@code prompts/list}, {@code prompts/get}, {@code resources/list},
 * {@code resources/templates/list}, {@code resources/read} and {@code completion/complete}. Every answer is the
 * request's agent's own, from the same registries the modern generation uses, so both generations show exactly the
 * same. A resource the agent may not read is not found ({@code -32002}), exactly as one that does not exist; a prompt
 * it may not use, arguments a prompt refuses and a cursor this server did not give the agent are invalid
 * ({@code -32602}); a failing module is an internal error that names the module and nothing of its failure.
 *
 * <p>Thread-safe; runs on the request's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LegacyContent {

    /**
     * The methods this class answers.
     */
    @NotNull
    public static final Set<String> METHODS = Set.of(McpSchema.METHOD_PROMPT_LIST, McpSchema.METHOD_PROMPT_GET,
            McpSchema.METHOD_RESOURCES_LIST, McpSchema.METHOD_RESOURCES_TEMPLATES_LIST,
            McpSchema.METHOD_RESOURCES_READ, McpSchema.METHOD_COMPLETION_COMPLETE);

    /**
     * Lists, renders and completes prompts.
     */
    @NotNull
    private final HostPromptRegistry prompts;

    /**
     * Lists, reads and completes resources.
     */
    @NotNull
    private final HostResourceRegistry resources;

    /**
     * Creates the handler.
     *
     * @param prompts   lists, renders and completes prompts
     * @param resources lists, reads and completes resources
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegacyContent(@NotNull final HostPromptRegistry prompts, @NotNull final HostResourceRegistry resources) {
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.resources = Objects.requireNonNull(resources, "resources");
    }

    /**
     * Answers one request of a method in {@link #METHODS}.
     *
     * @param request the endpoint's request
     * @param message the JSON-RPC request
     * @param params  its parameters, an object
     * @return the response
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the method is not one of {@link #METHODS}
     */
    @NotNull
    public JSONRPCResponse answer(@NotNull final McpRequest request,
                                  @NotNull final McpSchema.JSONRPCRequest message,
                                  @NotNull final JsonNode params) {
        try {
            return switch (message.method()) {
                case McpSchema.METHOD_PROMPT_LIST -> params.hasNonNull("cursor")
                        ? error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "Unknown cursor")
                        : JSONRPCResponse.result(message.id(), McpSchema.ListPromptsResult.builder(this.prompts
                        .visible(request.actor()).stream().map(LegacyContent::prompt).toList()).build());
                case McpSchema.METHOD_PROMPT_GET -> this.get(request, message, params);
                case McpSchema.METHOD_RESOURCES_LIST -> this.list(request, message, params);
                case McpSchema.METHOD_RESOURCES_TEMPLATES_LIST -> params.hasNonNull("cursor")
                        ? error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "Unknown cursor")
                        : JSONRPCResponse.result(message.id(), McpSchema.ListResourceTemplatesResult.builder(
                        this.resources.templates(request.actor()).stream()
                                .map(template -> this.template(request, template)).toList()).build());
                case McpSchema.METHOD_RESOURCES_READ -> this.read(request, message, params);
                case McpSchema.METHOD_COMPLETION_COMPLETE -> this.complete(request, message, params);
                default -> throw new IllegalArgumentException("Not a method of prompts or resources: "
                        + message.method());
            };
        } catch (final ModuleCodeFailure failed) {
            return error(message, McpSchema.ErrorCodes.INTERNAL_ERROR, "The module " + failed.moduleId()
                    + " failed while it answered " + message.method());
        }
    }

    /**
     * Answers {@code prompts/get}.
     *
     * @param request the endpoint's request
     * @param message the JSON-RPC request
     * @param params  the parameters
     * @return the response
     */
    @NotNull
    private JSONRPCResponse get(@NotNull final McpRequest request,
                                @NotNull final McpSchema.JSONRPCRequest message,
                                @NotNull final JsonNode params) {
        final String name = params.path("name").asString(null);
        if (name == null) {
            return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "params.name is required");
        }
        final ResolvedPrompt resolved;
        try {
            resolved = this.prompts.resolve(request.actor(), name, texts(params.path("arguments")));
        } catch (final IllegalArgumentException refused) {
            return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, Objects.requireNonNullElse(
                    refused.getMessage(), "Invalid params"));
        }
        final List<McpSchema.PromptMessage> messages = new ArrayList<>();
        for (final ResolvedPrompt.Message part : resolved.messages()) {
            final McpSchema.Role role = part.assistant() ? McpSchema.Role.ASSISTANT : McpSchema.Role.USER;
            final McpSchema.Content content = part.text() != null ? McpSchema.TextContent.builder(part.text()).build()
                    : McpSchema.EmbeddedResource.builder(contents(Objects.requireNonNull(part.resource()))).build();
            messages.add(new McpSchema.PromptMessage(role, content));
        }
        return JSONRPCResponse.result(message.id(), McpSchema.GetPromptResult.builder(messages)
                .description(resolved.description()).build());
    }

    /**
     * Answers {@code resources/list}.
     *
     * @param request the endpoint's request
     * @param message the JSON-RPC request
     * @param params  the parameters
     * @return the response
     */
    @NotNull
    private JSONRPCResponse list(@NotNull final McpRequest request,
                                 @NotNull final McpSchema.JSONRPCRequest message,
                                 @NotNull final JsonNode params) {
        final ResourcePage page;
        try {
            page = this.resources.list(request.actor(), params.path("cursor").asString(null));
        } catch (final IllegalArgumentException unknown) {
            return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, Objects.requireNonNullElse(
                    unknown.getMessage(), "Unknown cursor"));
        }
        final List<McpSchema.Resource> listed = new ArrayList<>();
        for (final ListedResource resource : page.resources()) {
            listed.add(McpSchema.Resource.builder(resource.uri().toString(), resource.name())
                    .mimeType(resource.mimeType()).build());
        }
        return JSONRPCResponse.result(message.id(), McpSchema.ListResourcesResult.builder(listed)
                .nextCursor(page.next()).build());
    }

    /**
     * Answers {@code resources/read}.
     *
     * @param request the endpoint's request
     * @param message the JSON-RPC request
     * @param params  the parameters
     * @return the response
     */
    @NotNull
    private JSONRPCResponse read(@NotNull final McpRequest request,
                                 @NotNull final McpSchema.JSONRPCRequest message,
                                 @NotNull final JsonNode params) {
        final String uri = params.path("uri").asString(null);
        if (uri == null) {
            return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "params.uri is required");
        }
        final ResourceRead read;
        try {
            read = this.resources.read(request.actor(), new URI(uri));
        } catch (final URISyntaxException malformed) {
            return error(message, McpSchema.ErrorCodes.RESOURCE_NOT_FOUND, "There is no resource " + uri);
        } catch (final IllegalArgumentException refused) {
            return error(message, McpSchema.ErrorCodes.RESOURCE_NOT_FOUND, Objects.requireNonNullElse(
                    refused.getMessage(), "There is no resource " + uri));
        }
        return JSONRPCResponse.result(message.id(), McpSchema.ReadResourceResult.builder(List.of(contents(read)))
                .build());
    }

    /**
     * Answers {@code completion/complete} for a prompt's argument or a template's variable.
     *
     * @param request the endpoint's request
     * @param message the JSON-RPC request
     * @param params  the parameters
     * @return the response
     */
    @NotNull
    private JSONRPCResponse complete(@NotNull final McpRequest request,
                                     @NotNull final McpSchema.JSONRPCRequest message,
                                     @NotNull final JsonNode params) {
        final JsonNode ref = params.path("ref");
        final String argument = params.path("argument").path("name").asString(null);
        final String value = params.path("argument").path("value").asString("");
        if (argument == null) {
            return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "params.argument.name is required");
        }
        final Map<String, String> known = texts(params.path("context").path("arguments"));
        final List<String> values;
        switch (ref.path("type").asString("")) {
            case "ref/prompt" -> {
                final String name = ref.path("name").asString("");
                if (this.prompts.visible(request.actor()).stream().noneMatch(prompt -> prompt.name().equals(name))) {
                    return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "There is no prompt " + name
                            + " this agent may use");
                }
                values = this.prompts.complete(request.actor(), name, argument, value, known);
            }
            case "ref/resource" -> {
                final String template = ref.path("uri").asString("");
                if (this.resources.templates(request.actor()).stream()
                        .noneMatch(found -> found.uriTemplate().equals(template))) {
                    return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "There is no resource template "
                            + template);
                }
                values = this.resources.complete(request.actor(), template, argument, value, known);
            }
            default -> {
                return error(message, McpSchema.ErrorCodes.INVALID_PARAMS, "params.ref names neither a prompt nor a "
                        + "resource template");
            }
        }
        return JSONRPCResponse.result(message.id(), new McpSchema.CompleteResult(
                new McpSchema.CompleteResult.CompleteCompletion(values, values.size(), false)));
    }

    /**
     * Writes a template as the legacy generation reads it.
     *
     * @param request  the endpoint's request
     * @param template the template
     * @return the template
     */
    @NotNull
    private McpSchema.ResourceTemplate template(@NotNull final McpRequest request,
                                               @NotNull final RegisteredResourceTemplate template) {
        final HostResourceRegistry.Described described = this.resources.describe(request.actor(), template);
        return McpSchema.ResourceTemplate.builder(template.uriTemplate(), template.name()).title(described.title())
                .description(described.description()).mimeType(template.mimeType()).build();
    }

    /**
     * Writes a prompt as the legacy generation reads it.
     *
     * @param prompt the prompt
     * @return the prompt
     */
    @NotNull
    private static McpSchema.Prompt prompt(@NotNull final RegisteredPrompt prompt) {
        final List<McpSchema.PromptArgument> arguments = new ArrayList<>();
        for (final PromptArgument argument : prompt.arguments()) {
            arguments.add(new McpSchema.PromptArgument(argument.name(), null, argument.description(),
                    argument.required()));
        }
        return McpSchema.Prompt.builder(prompt.name()).title(prompt.title()).description(prompt.description())
                .arguments(arguments).build();
    }

    /**
     * Writes a resource's content as the legacy generation reads it.
     *
     * @param read the content
     * @return the contents: text, or bytes in Base64
     */
    @NotNull
    private static McpSchema.ResourceContents contents(@NotNull final ResourceRead read) {
        final String uri = read.uri().toString();
        if (read.text() != null) {
            return McpSchema.TextResourceContents.builder(uri, read.text()).mimeType(read.mimeType()).build();
        }
        return McpSchema.BlobResourceContents.builder(uri, Base64.getEncoder().encodeToString(
                Objects.requireNonNull(read.bytes()))).mimeType(read.mimeType()).build();
    }

    /**
     * Reads an object of text values, leaving out values that are not text.
     *
     * @param node the object, or anything else for none
     * @return the values by name
     */
    @NotNull
    private static Map<String, String> texts(@NotNull final JsonNode node) {
        final Map<String, String> texts = new LinkedHashMap<>();
        if (node.isObject()) {
            for (final Map.Entry<String, JsonNode> entry : node.properties()) {
                if (entry.getValue().isString()) {
                    texts.put(entry.getKey(), entry.getValue().asString());
                }
            }
        }
        return texts;
    }

    /**
     * Answers an error.
     *
     * @param message the request
     * @param code    the error code
     * @param why     the message
     * @return the error response
     */
    @NotNull
    private static JSONRPCResponse error(@NotNull final McpSchema.JSONRPCRequest message,
                                         final int code,
                                         @NotNull final String why) {
        return JSONRPCResponse.error(message.id(), new JSONRPCError(code, why, null));
    }
}
