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

import de.splatgames.parison.server.platform.mcp.content.PromptArgument;
import de.splatgames.parison.server.platform.mcp.content.RegisteredPrompt;
import de.splatgames.parison.server.platform.mcp.content.ResourceRead;
import de.splatgames.parison.server.platform.mcp.content.prompt.HostPromptRegistry;
import de.splatgames.parison.server.platform.mcp.content.prompt.ResolvedPrompt;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import io.modelcontextprotocol.modern.McpException;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncPrompt;
import io.modelcontextprotocol.modern.server.feature.McpSyncPromptRepository;
import io.modelcontextprotocol.modern.server.feature.PromptsPage;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Serves Parison's prompts to clients of the modern generation, through the SDK's prompt feature, with completions of
 * their arguments.
 *
 * <p>Every answer is the request's agent's own, from {@link HostPromptRegistry}: the list, a rendering with its
 * attached resources read under the agent's check, and completions. A prompt the agent may not use is unknown
 * ({@code -32602}), as are arguments the prompt refuses and a resource it attaches that the agent may not read, with
 * the registry's sentence. A failing module is an internal error that names the module and nothing of its failure.
 * The list is one page; any cursor is unknown.
 *
 * <p>Thread-safe; runs on the request's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModernPrompts implements McpSyncPromptRepository {

    /**
     * Lists, renders and completes prompts.
     */
    @NotNull
    private final HostPromptRegistry registry;

    /**
     * Creates the repository.
     *
     * @param registry lists, renders and completes prompts
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    public ModernPrompts(@NotNull final HostPromptRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Lists the prompts the request's agent may use.
     *
     * @param ctx    the request
     * @param cursor the client's cursor; any is unknown
     * @return the prompts, one page, not to be cached across connections
     * @throws McpException with {@code -32602} for a cursor
     */
    @NotNull
    @Override
    public PromptsPage list(@NotNull final McpRequestContext ctx, @Nullable final String cursor) {
        if (cursor != null) {
            throw McpException.invalidParams("Unknown cursor");
        }
        final McpRequest request = McpRequest.of(ctx.transportContext());
        return new PromptsPage(this.registry.visible(request.actor()).stream().map(ModernPrompts::prompt).toList(),
                null, 0L, McpSchema.CacheScope.PRIVATE);
    }

    /**
     * Finds a prompt the request's agent may use.
     *
     * @param ctx  the request
     * @param name the published name
     * @return the prompt with its handler and completer, or {@code null} if the agent may use none of that name
     */
    @Nullable
    @Override
    public McpSyncPrompt find(@NotNull final McpRequestContext ctx, @NotNull final String name) {
        final McpRequest request = McpRequest.of(ctx.transportContext());
        final RegisteredPrompt found = this.registry.visible(request.actor()).stream()
                .filter(prompt -> prompt.name().equals(name)).findFirst().orElse(null);
        if (found == null) {
            return null;
        }
        return McpSyncPrompt.of(prompt(found), (context, get) -> {
            final ResolvedPrompt resolved;
            try {
                resolved = this.registry.resolve(request.actor(), name, get.arguments() == null ? Map.of()
                        : get.arguments());
            } catch (final IllegalArgumentException refused) {
                throw McpException.invalidParams(Objects.requireNonNullElse(refused.getMessage(), "Invalid params"));
            } catch (final ModuleCodeFailure failed) {
                throw new McpException(McpSchema.ErrorCodes.INTERNAL_ERROR, "The module " + failed.moduleId()
                        + " could not render the prompt " + name);
            }
            final List<McpSchema.PromptMessage> messages = new ArrayList<>();
            for (final ResolvedPrompt.Message message : resolved.messages()) {
                final McpSchema.Role role = message.assistant() ? McpSchema.Role.ASSISTANT : McpSchema.Role.USER;
                final McpSchema.Content content = message.text() != null
                        ? McpSchema.TextContent.builder(message.text()).build()
                        : McpSchema.EmbeddedResource.builder(contents(Objects.requireNonNull(message.resource())))
                        .build();
                messages.add(McpSchema.PromptMessage.builder(role, content).build());
            }
            return McpSyncResponse.result(McpSchema.GetPromptResult.builder(messages)
                    .description(resolved.description()).build());
        }).withCompletionHandler((context, complete) -> {
            final Map<String, String> known = complete.context() == null || complete.context().arguments() == null
                    ? Map.of() : complete.context().arguments();
            final List<String> values = this.registry.complete(request.actor(), name, complete.argument().name(),
                    Objects.requireNonNullElse(complete.argument().value(), ""), known);
            return McpSchema.CompleteResult.of(new McpSchema.CompleteResult.Completion(values, values.size(),
                    false));
        });
    }

    /**
     * Tells the SDK that prompts' arguments complete.
     *
     * @return {@code true}
     */
    @Override
    public boolean supportsCompletion() {
        return true;
    }

    /**
     * Writes a prompt as the modern generation reads it.
     *
     * @param prompt the prompt
     * @return the prompt
     */
    @NotNull
    private static McpSchema.Prompt prompt(@NotNull final RegisteredPrompt prompt) {
        final List<McpSchema.PromptArgument> arguments = new ArrayList<>();
        for (final PromptArgument argument : prompt.arguments()) {
            arguments.add(McpSchema.PromptArgument.builder(argument.name()).description(argument.description())
                    .required(argument.required()).build());
        }
        return McpSchema.Prompt.builder(prompt.name()).title(prompt.title()).description(prompt.description())
                .arguments(arguments).build();
    }

    /**
     * Writes a resource's content as the modern generation reads it.
     *
     * @param read the content
     * @return the contents: text, or bytes in Base64
     */
    @NotNull
    static McpSchema.ResourceContents contents(@NotNull final ResourceRead read) {
        final String uri = read.uri().toString();
        if (read.text() != null) {
            return McpSchema.TextResourceContents.builder(uri, read.text()).mimeType(read.mimeType()).build();
        }
        return McpSchema.BlobResourceContents.builder(uri, Base64.getEncoder().encodeToString(Objects.requireNonNull(
                read.bytes()))).mimeType(read.mimeType()).build();
    }
}
