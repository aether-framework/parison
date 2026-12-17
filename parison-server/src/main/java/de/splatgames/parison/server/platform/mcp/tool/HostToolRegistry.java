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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.scope.ScopeDefinition;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.scope.ScopeWords;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTool;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTools;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lists the tools one agent connection may use now, and finds one of them by its published name.
 *
 * <p>The list holds the tools of every active module and every {@link CoreTool} bean. A module's tool is listed when
 * at least one project the connection reaches allows it ({@link ProjectReach#allows}); a reading core tool when the
 * connection reaches any project, a writing one when some project it reaches allows that intent in some module it
 * sees there, and the call then names only those projects. The answer is computed for each request from the
 * connection's grant and the caller's {@link Permissions}, so a narrowed grant, a lost role or a revoked connection
 * takes effect at the next list.
 *
 * <h2>Writing tools a module adds later</h2>
 * A reading tool is listed as soon as a module offers it. A writing tool the server first offered after the
 * connection's person last approved its tools ({@link ToolOffers}, {@link AgentConnection#toolsApproved()}: when the
 * agent was connected or its grant last changed) waits: it is listed only for the projects where the person lets
 * such tools work at once ({@link ProjectGrant#newWriteTools()}) or the project's owners do
 * ({@link de.splatgames.parison.server.identity.agent.policy.AgentPolicy#newWriteTools()}). Until then it is unknown
 * to the agent, as a tool outside its grant is. Parison's own tools never wait; they come with Parison, not with a
 * module.
 *
 * <h2>What the agent reads</h2>
 * A module's tool is published under the name {@link PublishedNames} gives it. Its input schema is the tool's own,
 * with one more required property, {@value #PROJECT}: MCP has no notion of a project, so every module tool call names
 * the project it works in. The property's description names the projects the tool may run in. The host strips the
 * property before the module decodes its input, so a module never sees it; a module whose input record has a
 * component of that name cannot be published and is left out of the list, with a warning in the log. A writing tool
 * gets one more optional property, {@value #REASON}: one line on why, which every suggestion of the call carries for
 * the people who review it; the host strips it as well, unless the module's own input has a property of that name,
 * which then stays the module's. The tools come sorted by published name, so two lists of the same connection are in
 * the same order.
 *
 * <h2>Limits of the scopes</h2>
 * A writing tool that declares scopes, such as the language of a translation, stays listed where the person's own
 * rules or the agent's grant narrow those scopes, with one plain sentence added to its description per such project:
 * which values the agent may change there, and that a call changing others, or values every one of them shares, is
 * refused whole. Hiding the tool instead would need to know which calls of it can never fit the limit, which only the
 * call itself tells: a translation tool limited to Japanese still writes Japanese texts.
 *
 * <h2>Fails closed</h2>
 * While no {@link Permissions} or {@link AgentConnections} is installed, and for a caller who is not an agent, a
 * revoked connection or one whose person cannot reach a granted project, the list is empty and nothing is found.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HostToolRegistry implements ToolRegistry {

    /**
     * The argument every module tool call names its project in.
     */
    public static final String PROJECT = "project";

    /**
     * The optional argument of a writing tool call that carries the agent's reason for the people who review it.
     */
    public static final String REASON = "reason";

    /**
     * What the agent reads about the {@value #REASON} argument.
     */
    @NotNull
    public static final String REASON_DESCRIPTION = "Optional: one short line on why these changes are made, written "
            + "for the people who review them. Every change of this call that waits for review as a suggestion shows "
            + "it; stored changes do not.";

    /**
     * The most projects the {@value #PROJECT} argument's description names.
     */
    private static final int NAMED_PROJECTS = 25;

    /**
     * Where a recursive root schema moves, when the published schema wraps it.
     */
    @NotNull
    private static final String ROOT = "parison_input";

    /**
     * Logs tools left out.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(HostToolRegistry.class);

    /**
     * The tools of the active modules.
     */
    @NotNull
    private final ModuleTools modules;

    /**
     * Parison's own tools.
     */
    @NotNull
    private final ObjectProvider<CoreTool> cores;

    /**
     * Computes the caller's access.
     */
    @NotNull
    private final ObjectProvider<Permissions> permissions;

    /**
     * Finds the connection and its grant.
     */
    @NotNull
    private final ObjectProvider<AgentConnections> connections;

    /**
     * Tells which modules a project offers the caller.
     */
    @NotNull
    private final ModuleCalls calls;

    /**
     * Reads project names.
     */
    @NotNull
    private final ToolQueries queries;

    /**
     * Tells when each module tool was first offered.
     */
    @NotNull
    private final ToolOffers offers;

    /**
     * Reads the projects' agent policies.
     */
    @NotNull
    private final ObjectProvider<AgentPolicyService> policies;

    /**
     * Creates the registry.
     *
     * @param modules     the tools of the active modules
     * @param cores       Parison's own tools
     * @param permissions computes the caller's access
     * @param connections finds the connection and its grant
     * @param calls       tells which modules a project offers the caller
     * @param queries     reads project names
     * @param offers      tells when each module tool was first offered
     * @param policies    reads the projects' agent policies; while none is installed, no project lets a writing tool
     *                    a module added later work at once
     * @throws NullPointerException if an argument is {@code null}
     */
    public HostToolRegistry(@NotNull final ModuleTools modules,
                            @NotNull final ObjectProvider<CoreTool> cores,
                            @NotNull final ObjectProvider<Permissions> permissions,
                            @NotNull final ObjectProvider<AgentConnections> connections,
                            @NotNull final ModuleCalls calls,
                            @NotNull final ToolQueries queries,
                            @NotNull final ToolOffers offers,
                            @NotNull final ObjectProvider<AgentPolicyService> policies) {
        this.modules = Objects.requireNonNull(modules, "modules");
        this.cores = Objects.requireNonNull(cores, "cores");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.queries = Objects.requireNonNull(queries, "queries");
        this.offers = Objects.requireNonNull(offers, "offers");
        this.policies = Objects.requireNonNull(policies, "policies");
    }

    /**
     * Returns the tools the actor may use now, as {@link ToolRegistry#visible} promises.
     *
     * @param actor the agent
     * @return the published tools, sorted by name
     * @throws NullPointerException if {@code actor} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<RegisteredTool> visible(@NotNull final Actor actor) {
        return this.published(actor).stream().map(PublishedTool::published).toList();
    }

    /**
     * Finds a tool the actor may use now by its published name.
     *
     * @param actor the agent
     * @param name  the published name
     * @return the tool, or empty if there is none of that name or the actor may not use it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<RegisteredTool> find(@NotNull final Actor actor, @NotNull final String name) {
        return this.resolve(actor, name).map(PublishedTool::published);
    }

    /**
     * Finds a tool the actor may use now, with what runs it and where.
     *
     * @param actor the agent
     * @param name  the published name
     * @return the tool, or empty if there is none of that name or the actor may not use it
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<PublishedTool> resolve(@NotNull final Actor actor, @NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.published(actor).stream().filter(tool -> tool.published().name().equals(name)).findFirst();
    }

    /**
     * Returns the projects the actor's connection reaches now.
     *
     * @param actor the agent
     * @return the projects, in the order of the grant; empty for anyone but a live agent connection
     * @throws NullPointerException if {@code actor} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ProjectReach> reach(@NotNull final Actor actor) {
        Objects.requireNonNull(actor, "actor");
        return this.connection(actor).map(connection -> this.reach(actor, connection)).orElse(List.of());
    }

    /**
     * Finds the actor's live connection.
     *
     * @param actor the agent
     * @return the connection; empty for anyone but a live agent connection of its person, and while no
     *         {@link AgentConnections} is installed
     */
    @NotNull
    private Optional<AgentConnection> connection(@NotNull final Actor actor) {
        final AgentConnections stored = this.connections.getIfAvailable();
        if (actor.agent() == null || stored == null) {
            return Optional.empty();
        }
        return stored.find(actor.agent().connectionId())
                .filter(found -> !found.isRevoked() && found.personId().equals(actor.person().id()));
    }

    /**
     * Returns the projects a connection reaches now.
     *
     * @param actor      the agent
     * @param connection its live connection
     * @return the projects, in the order of the grant; empty while no {@link Permissions} is installed
     */
    @NotNull
    @Unmodifiable
    private List<ProjectReach> reach(@NotNull final Actor actor, @NotNull final AgentConnection connection) {
        final Permissions installed = this.permissions.getIfAvailable();
        if (installed == null) {
            return List.of();
        }
        final List<ProjectGrant> granted = connection.grant().projects();
        final Map<UUID, String> names = this.queries.projectNames(granted.stream().map(ProjectGrant::project)
                .toList());
        final List<ProjectReach> reached = new ArrayList<>();
        for (final ProjectGrant grant : granted) {
            final String name = names.get(grant.project());
            if (name == null) {
                continue;
            }
            try {
                final EffectiveAccess access = installed.of(grant.project(), actor);
                if (access.role().isEmpty()) {
                    continue;
                }
                final Set<String> modules = new LinkedHashSet<>();
                for (final ModuleId module : this.calls.visibleModules(access, actor, grant.project())) {
                    modules.add(module.value());
                }
                reached.add(new ProjectReach(grant.project(), name, access, modules, grant));
            } catch (final RuntimeException unreachable) {
                LOG.debug("A granted project is out of the agent's reach", unreachable);
            }
        }
        return List.copyOf(reached);
    }

    /**
     * Builds the actor's list.
     *
     * @param actor the agent
     * @return the published tools, sorted by name
     */
    @NotNull
    private List<PublishedTool> published(@NotNull final Actor actor) {
        final Optional<AgentConnection> connection = this.connection(actor);
        final List<ProjectReach> reach = connection.map(found -> this.reach(actor, found)).orElse(List.of());
        if (connection.isEmpty() || reach.isEmpty()) {
            return List.of();
        }
        final Instant approved = connection.get().toolsApproved();
        final Map<UUID, Boolean> newToolsAllowed = new HashMap<>();
        final Map<String, PublishedTool> tools = new LinkedHashMap<>();
        for (final ModuleTool<?, ?> tool : this.modules.all()) {
            final RegisteredTool registered = tool.registered();
            final String module = Objects.requireNonNull(registered.moduleId(), "moduleId");
            final boolean waiting = this.waits(registered, approved);
            final List<ProjectReach> where = reach.stream()
                    .filter(project -> project.allows(module, registered.intent()))
                    .filter(project -> !waiting || newToolsAllowed.computeIfAbsent(project.projectId(),
                            id -> this.newToolsAllowed(project)))
                    .toList();
            final Optional<String> name = PublishedNames.publish(registered.name());
            if (where.isEmpty() || name.isEmpty()) {
                continue;
            }
            final Optional<JsonNode> schema = withProject(registered.inputSchema(), where);
            if (schema.isEmpty()) {
                LOG.warn("The tool {} has an input component named {}, which the host reserves; it is not offered "
                        + "to agents", registered.name(), PROJECT);
                continue;
            }
            final JsonNode published = registered.intent() == ToolIntent.READ ? schema.get()
                    : withReason(schema.get());
            tools.put(name.get(), new PublishedTool(new RegisteredTool(name.get(), registered.title(),
                    registered.description() + this.limits(tool, where), published, registered.outputSchema(),
                    registered.intent(), registered.idempotent(), module), tool, null, where));
        }
        for (final CoreTool core : this.cores.orderedStream().toList()) {
            final RegisteredTool registered = core.registered();
            if (registered.moduleId() != null || PublishedNames.publish(registered.name())
                    .filter(registered.name()::equals).isEmpty() || tools.containsKey(registered.name())) {
                LOG.warn("The core tool {} has a name that cannot be published; it is not offered to agents",
                        registered.name());
                continue;
            }
            final List<ProjectReach> where = registered.intent() == ToolIntent.READ ? reach : reach.stream()
                    .filter(project -> project.modules().stream()
                            .anyMatch(module -> project.allows(module, registered.intent()))).toList();
            if (where.isEmpty()) {
                continue;
            }
            tools.put(registered.name(), new PublishedTool(registered, null, core, where));
        }
        return tools.values().stream().sorted(Comparator.comparing(tool -> tool.published().name())).toList();
    }

    /**
     * Tells whether a module's tool waits for its person: a writing tool first offered after they last approved the
     * connection's tools.
     *
     * @param tool     the tool
     * @param approved when the person last approved the connection's tools
     * @return {@code true} if the tool is listed only where writing tools that modules add later work at once
     */
    private boolean waits(@NotNull final RegisteredTool tool, @NotNull final Instant approved) {
        if (tool.intent() == ToolIntent.READ) {
            return false;
        }
        final Instant offered = this.offers.firstOffered(tool.name());
        return offered != null && offered.isAfter(approved);
    }

    /**
     * Tells whether writing tools that modules add later work at once in a project, by the connection's grant or the
     * project's policy.
     *
     * @param project the project, as the connection reaches it
     * @return {@code true} if the grant or the policy lets them
     */
    private boolean newToolsAllowed(@NotNull final ProjectReach project) {
        if (project.grant().newWriteTools()) {
            return true;
        }
        final AgentPolicyService installed = this.policies.getIfAvailable();
        return installed != null && installed.of(project.projectId()).newWriteTools();
    }

    /**
     * Adds the {@value #PROJECT} argument to a module tool's input schema.
     *
     * @param schema the tool's own schema
     * @param where  the projects the tool may run in
     * @return the published schema, or empty if the tool's input already has a component of that name
     */
    @NotNull
    static Optional<JsonNode> withProject(@NotNull final JsonNode schema, @NotNull final List<ProjectReach> where) {
        if (schema.path("properties").has(PROJECT)) {
            return Optional.empty();
        }
        final ObjectNode published = schema.deepCopy() instanceof final ObjectNode copy ? copy
                : JsonNodeFactory.instance.objectNode();
        if (refersToRoot(published)) {
            final ObjectNode root = published.deepCopy();
            root.remove("$schema");
            root.remove("$defs");
            final ObjectNode definitions = published.get("$defs") instanceof final ObjectNode own ? own
                    : JsonNodeFactory.instance.objectNode();
            definitions.set(ROOT, root);
            published.set("$defs", definitions);
            pointAt(published, "#/$defs/" + ROOT);
        }
        final StringBuilder description = new StringBuilder("The id of the project this call works in. Projects "
                + "this tool can be used in: ");
        for (int index = 0; index < where.size() && index < NAMED_PROJECTS; index++) {
            final ProjectReach project = where.get(index);
            description.append(index == 0 ? "" : "; ").append(project.name()).append(" (")
                    .append(project.projectId()).append(')');
        }
        if (where.size() > NAMED_PROJECTS) {
            description.append("; and ").append(where.size() - NAMED_PROJECTS).append(" more");
        }
        final ObjectNode project = JsonNodeFactory.instance.objectNode();
        project.put("type", "string");
        project.put("description", description.append('.').toString());
        final ObjectNode properties = JsonNodeFactory.instance.objectNode();
        properties.set(PROJECT, project);
        if (published.get("properties") instanceof final ObjectNode own) {
            properties.setAll(own);
        }
        published.set("properties", properties);
        final ArrayNode required = JsonNodeFactory.instance.arrayNode().add(PROJECT);
        if (published.get("required") instanceof final ArrayNode own) {
            required.addAll(own);
        }
        published.set("required", required);
        published.put("type", "object");
        return Optional.of(published);
    }

    /**
     * Adds the optional {@value #REASON} argument to a writing tool's published schema, unless the module's input has a
     * property of that name.
     *
     * @param schema the published schema, with its project argument
     * @return the schema with the argument, or the same schema
     */
    @NotNull
    static JsonNode withReason(@NotNull final JsonNode schema) {
        if (!(schema instanceof final ObjectNode object) || !(object.get("properties") instanceof final ObjectNode own)
                || own.has(REASON)) {
            return schema;
        }
        final ObjectNode reason = JsonNodeFactory.instance.objectNode();
        reason.put("type", "string");
        reason.put("description", REASON_DESCRIPTION);
        own.set(REASON, reason);
        return object;
    }

    /**
     * Tells whether a module's tool takes the host's {@value #REASON} argument: a writing tool whose own input has no
     * property of that name.
     *
     * @param tool the module's tool
     * @return {@code true} if the host strips the argument before the module reads its input
     */
    public static boolean takesReason(@NotNull final ModuleTool<?, ?> tool) {
        final RegisteredTool registered = tool.registered();
        return registered.intent() != ToolIntent.READ && !registered.inputSchema().path("properties").has(REASON);
    }

    /**
     * Says, for each project where the scopes a writing tool declares are narrowed, which values the agent may change
     * there.
     *
     * @param tool  the module's tool
     * @param where the projects the tool may run in
     * @return the sentences, each led by a space, or nothing
     */
    @NotNull
    private String limits(@NotNull final ModuleTool<?, ?> tool, @NotNull final List<ProjectReach> where) {
        if (tool.registered().intent() == ToolIntent.READ || tool.definition().scopes().isEmpty()) {
            return "";
        }
        final String module = tool.module().id().value();
        final StringBuilder sentences = new StringBuilder();
        for (final ProjectReach project : where) {
            for (final ScopeRef scope : tool.definition().scopes()) {
                final Set<String> allowed = allowed(project.access().personScopes(module).get(scope.id()),
                        project.access().agentScopes(module).get(scope.id()));
                if (allowed == null) {
                    continue;
                }
                final String title = tool.module().scopes().stream().filter(declared -> declared.ref().equals(scope))
                        .map(ScopeDefinition::title).findFirst().orElse(scope.id()).toLowerCase(Locale.ROOT);
                sentences.append(" In ").append(project.name()).append(", this agent may change ")
                        .append(allowed.isEmpty() ? "no " + title + " value" : "only "
                                + ScopeWords.values(allowed)).append("; a call that changes other ").append(title)
                        .append(" values, or values every ").append(title).append(" shares, is refused whole.");
            }
        }
        return sentences.toString();
    }

    /**
     * Joins two limits of one scope.
     *
     * @param person the values the person's rules allow, or {@code null} for no limit
     * @param agent  the values the agent's grant allows, or {@code null} for no limit
     * @return the values both allow, or {@code null} when neither limits the scope
     */
    @Nullable
    private static Set<String> allowed(@Nullable final Set<String> person, @Nullable final Set<String> agent) {
        if (person == null) {
            return agent == null ? null : new TreeSet<>(agent);
        }
        final Set<String> both = new TreeSet<>(person);
        if (agent != null) {
            both.retainAll(agent);
        }
        return both;
    }

    /**
     * Tells whether a schema refers to its own root.
     *
     * @param node the schema or a part of it
     * @return {@code true} if a {@code $ref} of {@code #} occurs
     */
    private static boolean refersToRoot(@NotNull final JsonNode node) {
        if (node.isObject() && "#".equals(node.path("$ref").asString(""))) {
            return true;
        }
        for (final JsonNode child : node) {
            if (refersToRoot(child)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Points every {@code $ref} of {@code #} at another place.
     *
     * @param node   the schema or a part of it, changed in place
     * @param target the new reference
     */
    private static void pointAt(@NotNull final JsonNode node, @NotNull final String target) {
        if (node instanceof final ObjectNode object && "#".equals(object.path("$ref").asString(""))) {
            object.put("$ref", target);
        }
        for (final JsonNode child : node) {
            pointAt(child, target);
        }
    }
}
