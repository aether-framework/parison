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

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.PublicOrigin;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.content.ContentCalls;
import de.splatgames.parison.server.platform.mcp.content.prompt.HostPromptRegistry;
import de.splatgames.parison.server.platform.mcp.content.resource.HostResourceRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.platform.system.service.SystemVersion;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.McpServer;
import io.modelcontextprotocol.modern.server.feature.PromptsFeature;
import io.modelcontextprotocol.modern.server.feature.ResourcesFeature;
import io.modelcontextprotocol.modern.server.feature.ToolsFeature;
import io.modelcontextprotocol.modern.server.transport.HttpServletMcpTransport;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import java.time.Clock;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Serves the agents' endpoint {@code /mcp} with the MCP Java SDK: one adapter per protocol generation behind one
 * routing servlet.
 *
 * <p>This package is the only one that imports types of the SDK. The adapters list and run Parison's tools through
 * {@link ToolRegistry} and {@link ToolDispatcher}, and serve prompts and resources through
 * {@link HostPromptRegistry} and {@link HostResourceRegistry}, so swapping the SDK for another protocol layer touches
 * nothing outside it. Both adapters use the SDK's own JSON mapper, so its records read and write exactly as the SDK
 * expects, and its default transport check, which refuses every request that carries an {@code Origin} header:
 * browsers never call {@code /mcp}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class McpEndpointConfiguration {

    /**
     * The server's name in the protocol.
     */
    @NotNull
    public static final String SERVER_NAME = "parison";

    /**
     * What the server tells the model about itself: facts, never instructions.
     */
    @NotNull
    public static final String INSTRUCTIONS = "Parison holds the data of game projects: documents of modules such as "
            + "translation tables and maps. Each module tool works in one project, which its project argument names. "
            + "Depending on the settings of this connection, a change is stored at once or waits for review in Parison "
            + "as a suggestion; every result says which.";

    /**
     * Creates the configuration.
     */
    public McpEndpointConfiguration() {
    }

    /**
     * Returns the calls running now.
     *
     * @return the registry
     */
    @NotNull
    @Bean
    public InFlightCalls inFlightCalls() {
        return new InFlightCalls();
    }

    /**
     * Returns the writer of tools and results.
     *
     * @return the writer
     */
    @NotNull
    @Bean
    public ToolShapes toolShapes() {
        return new ToolShapes();
    }

    /**
     * Returns the endpoint, registered at {@code /mcp} behind the security chain of that path.
     *
     * @param actors      finds the acting person and agent
     * @param connections records connections' use
     * @param clock       tells the time
     * @param registry    lists and finds tools
     * @param dispatcher  runs calls
     * @param shapes      writes tools and results
     * @param running     the calls running now
     * @param json        the server's JSON mapper
     * @param prompts     lists, renders and completes prompts
     * @param resources   lists, reads and completes resources
     * @param settings    knows the public address, which with the local addresses of this machine names the
     *                    only origins a browser request may come from
     * @param budgets     takes the calls of each connection's budget
     * @param log         writes the requests no later layer records into the call log
     * @param build       the build's facts, whose version the handshake reports, if the build wrote them
     * @return the registration
     */
    @NotNull
    @Bean
    public ServletRegistrationBean<McpEndpoint> endpoint(@NotNull final Actors actors,
                                                         @NotNull final ObjectProvider<AgentConnections> connections,
                                                         @NotNull final Clock clock,
                                                         @NotNull final ToolRegistry registry,
                                                         @NotNull final ToolDispatcher dispatcher,
                                                         @NotNull final ToolShapes shapes,
                                                         @NotNull final InFlightCalls running,
                                                         @NotNull final JsonMapper json,
                                                         @NotNull final HostPromptRegistry prompts,
                                                         @NotNull final HostResourceRegistry resources,
                                                         @NotNull final ServerSettings settings,
                                                         @NotNull final CallBudgets budgets,
                                                         @NotNull final ContentCalls log,
                                                         @NotNull final ObjectProvider<BuildProperties> build) {
        final McpJsonMapper mapper = McpJsonDefaults.getMapper();
        final String version = version(build.getIfAvailable());
        final McpSchema.Implementation server = McpSchema.Implementation.builder(SERVER_NAME, version).build();
        final McpServer modern = McpServer.builder()
                .serverInfo(server)
                .instructions(INSTRUCTIONS)
                .jsonMapper(mapper)
                .supportedVersions(List.copyOf(Generation.MODERN_VERSIONS))
                .discoverCache(0L, McpSchema.CacheScope.PRIVATE)
                .feature(ToolsFeature.ofSync(new ModernTools(registry, dispatcher, shapes, json), mapper,
                        McpJsonDefaults.getSchemaValidator(), 0L, McpSchema.CacheScope.PRIVATE))
                .feature(PromptsFeature.ofSync(new ModernPrompts(prompts), mapper, 0L, McpSchema.CacheScope.PRIVATE))
                .feature(ResourcesFeature.ofSync(new ModernResources(resources), mapper, 0L,
                        McpSchema.CacheScope.PRIVATE))
                .build();
        final HttpServletMcpTransport modernTransport = HttpServletMcpTransport.builder(modern)
                .jsonMapper(mapper)
                .endpoint(AgentEndpoints.MCP)
                .contextExtractor(McpRequest::context)
                .maxRequestSize(McpEndpoint.MAX_BODY)
                .build();
        final HttpServletStatelessServerTransport legacyTransport = HttpServletStatelessServerTransport.builder()
                .jsonMapper(mapper)
                .messageEndpoint(AgentEndpoints.MCP)
                .contextExtractor(McpRequest::context)
                .maxRequestSize(McpEndpoint.MAX_BODY)
                .build();
        legacyTransport.setMcpHandler(new LegacyHandler(registry, dispatcher, shapes,
                McpJsonDefaults.getSchemaValidator(), json, new LegacyContent(prompts, resources),
                new io.modelcontextprotocol.spec.McpSchema.Implementation(SERVER_NAME, null, version, null, null,
                        null), INSTRUCTIONS));
        final ServletRegistrationBean<McpEndpoint> registration = new ServletRegistrationBean<>(new McpEndpoint(
                () -> actors.currentIfAny().filter(Actor::isAgent), connection -> connections.ifAvailable(found ->
                found.touch(connection, clock.instant())), modernTransport, legacyTransport, running, json,
                new McpGuards(request -> PublicOrigin.own(settings, request, request.getHeader("Origin")),
                        budgets::takeCall, (agent, method, name, outcome, started) ->
                        log.record(agent, method, name, null, outcome, started), clock)), AgentEndpoints.MCP);
        registration.setName("mcpEndpoint");
        registration.setLoadOnStartup(1);
        return registration;
    }

    /**
     * Returns Parison's version as the handshake reports it: the one the build wrote into its build facts, the one in
     * the jar's manifest without them, and {@value SystemVersion#UNKNOWN} without either, as the server's other
     * answers say it.
     *
     * @param build the build's facts, or {@code null} when the build wrote none
     * @return the version
     */
    @NotNull
    static String version(@Nullable final BuildProperties build) {
        final String built = SystemVersion.of(build);
        if (!SystemVersion.UNKNOWN.equals(built)) {
            return built;
        }
        final String manifest = McpEndpointConfiguration.class.getPackage().getImplementationVersion();
        return manifest == null || manifest.isBlank() ? SystemVersion.UNKNOWN : manifest;
    }
}
