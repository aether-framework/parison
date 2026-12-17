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
import de.splatgames.parison.server.platform.mcp.content.RegisteredResourceTemplate;
import de.splatgames.parison.server.platform.mcp.content.ResourcePage;
import de.splatgames.parison.server.platform.mcp.content.ResourceRead;
import de.splatgames.parison.server.platform.mcp.content.resource.HostResourceRegistry;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import io.modelcontextprotocol.modern.McpException;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncResource;
import io.modelcontextprotocol.modern.server.feature.McpSyncResourceRepository;
import io.modelcontextprotocol.modern.server.feature.McpSyncResourceTemplate;
import io.modelcontextprotocol.modern.server.feature.ResourceTemplatesPage;
import io.modelcontextprotocol.modern.server.feature.ResourcesPage;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Serves Parison's resources to clients of the modern generation, through the SDK's resource feature, with
 * completions of the templates' variables.
 *
 * <p>Every answer is the request's agent's own, from {@link HostResourceRegistry}: the list in pages with cursors
 * sealed to the agent, the templates, reads and completions. A resource the agent may not read is not found, exactly
 * as one that does not exist: {@code -32602} with the registry's sentence, as the modern generation answers a missing
 * resource. A failing module is an internal error that names the module and nothing of its failure. Nothing is
 * cached across connections, and resources have no subscriptions.
 *
 * <p>Thread-safe; runs on the request's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModernResources implements McpSyncResourceRepository {

    /**
     * Lists, reads and completes resources.
     */
    @NotNull
    private final HostResourceRegistry registry;

    /**
     * Creates the repository.
     *
     * @param registry lists, reads and completes resources
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    public ModernResources(@NotNull final HostResourceRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Lists one page of the resources the request's agent may read.
     *
     * @param ctx    the request
     * @param cursor the cursor of the page, or {@code null} for the first
     * @return the page, not to be cached across connections
     * @throws McpException with {@code -32602} for a cursor this server did not give the agent
     */
    @NotNull
    @Override
    public ResourcesPage list(@NotNull final McpRequestContext ctx, @Nullable final String cursor) {
        final McpRequest request = McpRequest.of(ctx.transportContext());
        final ResourcePage page;
        try {
            page = this.registry.list(request.actor(), cursor);
        } catch (final IllegalArgumentException unknown) {
            throw McpException.invalidParams(Objects.requireNonNullElse(unknown.getMessage(), "Unknown cursor"));
        }
        return new ResourcesPage(page.resources().stream().map(ModernResources::resource).toList(), page.next(), 0L,
                McpSchema.CacheScope.PRIVATE);
    }

    /**
     * Lists the address templates.
     *
     * @param ctx    the request
     * @param cursor the client's cursor; any is unknown
     * @return the templates, one page
     * @throws McpException with {@code -32602} for a cursor
     */
    @NotNull
    @Override
    public ResourceTemplatesPage listTemplates(@NotNull final McpRequestContext ctx, @Nullable final String cursor) {
        if (cursor != null) {
            throw McpException.invalidParams("Unknown cursor");
        }
        final McpRequest request = McpRequest.of(ctx.transportContext());
        return new ResourceTemplatesPage(this.registry.templates(request.actor()).stream()
                .map(template -> this.template(request, template)).toList(), null, 0L,
                McpSchema.CacheScope.PRIVATE);
    }

    /**
     * Returns the reader of an address; whether the agent may read it is decided when it is read.
     *
     * @param ctx the request
     * @param uri the address
     * @return the reader
     */
    @NotNull
    @Override
    public McpSyncResource find(@NotNull final McpRequestContext ctx, @NotNull final String uri) {
        final McpRequest request = McpRequest.of(ctx.transportContext());
        return McpSyncResource.of((context, read) -> {
            final ResourceRead content;
            try {
                content = this.registry.read(request.actor(), new URI(uri));
            } catch (final URISyntaxException | IllegalArgumentException refused) {
                throw McpException.invalidParams(refused instanceof IllegalArgumentException
                        && refused.getMessage() != null ? refused.getMessage() : "There is no resource " + uri);
            } catch (final ModuleCodeFailure failed) {
                throw new McpException(McpSchema.ErrorCodes.INTERNAL_ERROR, "The module " + failed.moduleId()
                        + " could not provide the resource " + uri);
            }
            return McpSyncResponse.result(McpSchema.ReadResourceResult.builder(List.of(ModernPrompts.contents(
                    content))).ttlMs(0L).cacheScope(McpSchema.CacheScope.PRIVATE).build());
        });
    }

    /**
     * Finds a template the agent may use, with the completer of its variables.
     *
     * @param ctx         the request
     * @param uriTemplate the template
     * @return the template, or {@code null} if the agent has none such
     */
    @Nullable
    @Override
    public McpSyncResourceTemplate findTemplate(@NotNull final McpRequestContext ctx,
                                                @NotNull final String uriTemplate) {
        final McpRequest request = McpRequest.of(ctx.transportContext());
        return this.registry.templates(request.actor()).stream()
                .filter(template -> template.uriTemplate().equals(uriTemplate)).findFirst()
                .map(template -> McpSyncResourceTemplate.of(this.template(request, template))
                        .withCompletionHandler((context, complete) -> {
                            final Map<String, String> known = complete.context() == null
                                    || complete.context().arguments() == null ? Map.of()
                                    : complete.context().arguments();
                            final List<String> values = this.registry.complete(request.actor(), uriTemplate,
                                    complete.argument().name(), Objects.requireNonNullElse(
                                            complete.argument().value(), ""), known);
                            return McpSchema.CompleteResult.of(new McpSchema.CompleteResult.Completion(values,
                                    values.size(), false));
                        }))
                .orElse(null);
    }

    /**
     * Tells the SDK that resources have no subscriptions.
     *
     * @return {@code false}
     */
    @Override
    public boolean supportsSubscribe() {
        return false;
    }

    /**
     * Tells the SDK that templates' variables complete.
     *
     * @return {@code true}
     */
    @Override
    public boolean supportsCompletion() {
        return true;
    }

    /**
     * Writes a template as the modern generation reads it.
     *
     * @param request  the request
     * @param template the template
     * @return the template
     */
    @NotNull
    private McpSchema.ResourceTemplate template(@NotNull final McpRequest request,
                                               @NotNull final RegisteredResourceTemplate template) {
        final HostResourceRegistry.Described described = this.registry.describe(request.actor(), template);
        return McpSchema.ResourceTemplate.builder(template.uriTemplate(), template.name()).title(described.title())
                .description(described.description()).mimeType(template.mimeType()).build();
    }

    /**
     * Writes a listed resource as the modern generation reads it.
     *
     * @param resource the resource
     * @return the resource
     */
    @NotNull
    private static McpSchema.Resource resource(@NotNull final ListedResource resource) {
        return McpSchema.Resource.builder(resource.uri().toString(), resource.name()).mimeType(resource.mimeType())
                .build();
    }
}
