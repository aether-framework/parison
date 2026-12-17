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

package de.splatgames.parison.server.platform.mcp.content.prompt;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.internal.PromptArguments;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.mcp.content.ContentCalls;
import de.splatgames.parison.server.platform.mcp.content.PromptArgument;
import de.splatgames.parison.server.platform.mcp.content.PromptRegistry;
import de.splatgames.parison.server.platform.mcp.content.RegisteredPrompt;
import de.splatgames.parison.server.platform.mcp.content.RenderedPrompt;
import de.splatgames.parison.server.platform.mcp.content.ResourceRegistry;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.PublishedNames;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import de.splatgames.parison.server.platform.modules.agent.content.ModulePrompt;
import de.splatgames.parison.server.platform.modules.agent.content.ModulePrompts;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The prompts agents use: every prompt of a module the agent sees in some project it reaches, published under the
 * name {@link PublishedNames} gives tools, with the project as an argument of the host.
 *
 * <h2>Where the project comes from</h2>
 * The protocol's prompts know no project, but a module's prompt always renders in one. Every published prompt
 * therefore carries a first argument {@value #PROJECT}, which names the project by its id or by its exact name
 * (regardless of case). It is required when more than one reached project offers the prompt; when exactly one does,
 * it may be left out and the prompt renders there. The registry takes it out of the arguments before the module sees
 * them, since a module refuses names it does not declare. A module's prompt with an argument of that name of its own
 * could never be told apart from the host's, so it is not offered, with a warning in the log.
 *
 * <h2>What an agent sees</h2>
 * A prompt renders as the agent, through {@link ModulePrompts}, whose module code sees only documents the agent may
 * read. Every resource a rendered prompt attaches is read through {@link ResourceRegistry} with the same check as any
 * read, and one the agent may not read fails the whole prompt exactly as a missing one, so a prompt can never carry
 * what the agent could not read itself. Everything is computed per request.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class HostPromptRegistry implements PromptRegistry {

    /**
     * The name of the host's argument that names the project.
     */
    @NotNull
    public static final String PROJECT = "project";

    /**
     * The protocol method of a rendering, as the call log names it.
     */
    @NotNull
    public static final String GET = "prompts/get";

    /**
     * The most values one completion answers.
     */
    public static final int MAX_COMPLETIONS = 100;

    /**
     * The most projects the description of the project argument names.
     */
    private static final int NAMED_PROJECTS = 25;

    /**
     * Logs prompts that cannot be offered.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(HostPromptRegistry.class);

    /**
     * Tells which projects an agent reaches and with what access.
     */
    @NotNull
    private final HostToolRegistry reach;

    /**
     * Lists and renders modules' prompts.
     */
    @NotNull
    private final ModulePrompts prompts;

    /**
     * Reads the resources prompts attach.
     */
    @NotNull
    private final ResourceRegistry resources;

    /**
     * Logs renderings.
     */
    @NotNull
    private final ContentCalls log;

    /**
     * Creates the registry.
     *
     * @param reach     tells which projects an agent reaches and with what access
     * @param prompts   lists and renders modules' prompts
     * @param resources reads the resources prompts attach
     * @param log       logs renderings
     * @throws NullPointerException if an argument is {@code null}
     */
    public HostPromptRegistry(@NotNull final HostToolRegistry reach,
                              @NotNull final ModulePrompts prompts,
                              @NotNull final ResourceRegistry resources,
                              @NotNull final ContentCalls log) {
        this.reach = Objects.requireNonNull(reach, "reach");
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.log = Objects.requireNonNull(log, "log");
    }

    /**
     * Lists the prompts an agent may use, each with the host's project argument first.
     *
     * @param actor the agent and its person
     * @return the prompts, sorted by published name; none for an agent that reaches no project
     * @throws NullPointerException if {@code actor} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<RegisteredPrompt> visible(@NotNull final Actor actor) {
        return this.offered(actor).values().stream().map(Offered::registered).toList();
    }

    /**
     * Renders a prompt; the resources it attaches stay addresses. Use {@link #resolve} to read them under the
     * agent's check.
     *
     * @param actor     the agent and its person
     * @param name      the prompt's published name
     * @param arguments the arguments by name, the project among them where needed
     * @return the rendered prompt
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if there is no such prompt for the agent, the project is missing or unknown,
     *                                  or the module refuses the arguments; the message is for the person
     * @throws ModuleCodeFailure        if the module's code fails
     */
    @NotNull
    @Override
    public RenderedPrompt render(@NotNull final Actor actor,
                                 @NotNull final String name,
                                 @NotNull final Map<String, String> arguments) {
        final Offered offered = this.find(actor, name);
        final ProjectReach project = choose(offered, arguments.get(PROJECT));
        final Map<String, String> rest = new LinkedHashMap<>(arguments);
        rest.remove(PROJECT);
        final PromptMessages rendered;
        try {
            rendered = this.prompts.render(project.access(), actor, project.projectId(), offered.prompt.name(),
                    rest);
        } catch (final ToolFailure refused) {
            throw new IllegalArgumentException(Objects.requireNonNullElse(refused.getMessage(), "The prompt "
                    + name + " cannot be rendered with these arguments"), refused);
        }
        final List<RenderedPrompt.Message> messages = new ArrayList<>();
        for (final PromptMessage message : rendered.messages()) {
            messages.add(new RenderedPrompt.Message(message.role() == PromptMessage.Role.ASSISTANT, message.text(),
                    message.resource() == null ? null : URI.create(message.resource().value())));
        }
        return new RenderedPrompt(offered.registered.description(), messages);
    }

    /**
     * Renders a prompt and reads every resource it attaches as the agent.
     *
     * @param actor     the agent and its person
     * @param name      the prompt's published name
     * @param arguments the arguments by name, the project among them where needed
     * @return the prompt with its resources' content
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException as {@link #render} does, or if an attached resource cannot be read by the
     *                                  agent, worded exactly as a missing resource
     * @throws ModuleCodeFailure        if the module's code fails
     */
    @NotNull
    public ResolvedPrompt resolve(@NotNull final Actor actor,
                                  @NotNull final String name,
                                  @NotNull final Map<String, String> arguments) {
        final Instant started = this.log.start();
        String outcome = "invalid";
        UUID project = null;
        try {
            final Offered offered = this.find(actor, name);
            project = choose(offered, arguments.get(PROJECT)).projectId();
            final RenderedPrompt rendered = this.render(actor, name, arguments);
            final List<ResolvedPrompt.Message> messages = new ArrayList<>();
            for (final RenderedPrompt.Message message : rendered.messages()) {
                messages.add(message.resource() == null
                        ? new ResolvedPrompt.Message(message.assistant(), message.text(), null)
                        : new ResolvedPrompt.Message(message.assistant(), null,
                        this.resources.read(actor, message.resource())));
            }
            outcome = "ok";
            return new ResolvedPrompt(name, rendered.description(), messages);
        } catch (final ModuleCodeFailure failed) {
            outcome = "failed";
            throw failed;
        } finally {
            this.log.record(actor, GET, name, project, outcome, started);
        }
    }

    /**
     * Suggests values for an argument: reached projects for the host's argument, the module's completer for the
     * module's arguments in the project the other arguments name.
     *
     * @param actor     the agent and its person
     * @param name      the prompt's published name
     * @param argument  the argument's name
     * @param prefix    what the person typed so far
     * @param arguments the values of the other arguments already known
     * @return at most {@value #MAX_COMPLETIONS} values; none for an unknown prompt, an unresolved project or a
     *         failing completer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> complete(@NotNull final Actor actor,
                                 @NotNull final String name,
                                 @NotNull final String argument,
                                 @NotNull final String prefix,
                                 @NotNull final Map<String, String> arguments) {
        Objects.requireNonNull(argument, "argument");
        Objects.requireNonNull(prefix, "prefix");
        final Offered offered = this.offered(actor).get(Objects.requireNonNull(name, "name"));
        if (offered == null) {
            return List.of();
        }
        if (PROJECT.equals(argument)) {
            final String lower = prefix.toLowerCase(Locale.ROOT);
            final List<String> values = new ArrayList<>();
            for (final ProjectReach project : offered.projects) {
                if (project.name().toLowerCase(Locale.ROOT).startsWith(lower)
                        || project.projectId().toString().startsWith(lower)) {
                    values.add(unique(offered, project) ? project.name() : project.projectId().toString());
                }
            }
            return List.copyOf(values.subList(0, Math.min(values.size(), MAX_COMPLETIONS)));
        }
        final ProjectReach project;
        try {
            project = choose(offered, arguments.get(PROJECT));
        } catch (final IllegalArgumentException unresolved) {
            return List.of();
        }
        try {
            return this.prompts.complete(project.access(), actor, project.projectId(), offered.prompt.name(),
                    argument, prefix);
        } catch (final IllegalArgumentException | ModuleCodeFailure failed) {
            return List.of();
        }
    }

    /**
     * Finds a prompt the agent may use.
     *
     * @param actor the agent and its person
     * @param name  the published name
     * @return the prompt
     * @throws IllegalArgumentException if the agent may use no prompt of that name
     */
    @NotNull
    private Offered find(@NotNull final Actor actor, @NotNull final String name) {
        final Offered offered = this.offered(actor).get(Objects.requireNonNull(name, "name"));
        if (offered == null) {
            throw new IllegalArgumentException("There is no prompt " + name + " this agent may use");
        }
        return offered;
    }

    /**
     * Computes the prompts an agent may use, with the projects that offer each.
     *
     * @param actor the agent and its person
     * @return the prompts by published name, sorted
     */
    @NotNull
    private Map<String, Offered> offered(@NotNull final Actor actor) {
        final List<ProjectReach> reached = this.reach.reach(actor);
        final Set<ModuleId> visible = new LinkedHashSet<>();
        reached.forEach(project -> project.modules().forEach(module -> visible.add(ModuleId.of(module))));
        final Map<String, Offered> offered = new TreeMap<>();
        for (final ModulePrompt prompt : this.prompts.declared(visible)) {
            final Optional<String> published = PublishedNames.publish(prompt.name());
            if (published.isEmpty()) {
                LOG.warn("The prompt {} has a name that cannot be published; it is not offered to agents",
                        prompt.name());
                continue;
            }
            if (prompt.arguments().stream().anyMatch(argument -> PROJECT.equals(argument.name()))) {
                LOG.warn("The prompt {} has an argument named {}, which the host reserves; it is not offered to "
                        + "agents", prompt.name(), PROJECT);
                continue;
            }
            final List<ProjectReach> where = reached.stream()
                    .filter(project -> project.modules().contains(prompt.moduleId())).toList();
            if (where.isEmpty()) {
                continue;
            }
            offered.put(published.get(), new Offered(prompt, where, registered(published.get(), prompt, where)));
        }
        return offered;
    }

    /**
     * Builds a prompt as agents see it, the host's project argument first.
     *
     * @param published the published name
     * @param prompt    the module's prompt
     * @param where     the projects that offer it
     * @return the prompt
     */
    @NotNull
    private static RegisteredPrompt registered(@NotNull final String published,
                                               @NotNull final ModulePrompt prompt,
                                               @NotNull final List<ProjectReach> where) {
        final StringBuilder description = new StringBuilder("The project, by its id or its name: ");
        for (int index = 0; index < where.size() && index < NAMED_PROJECTS; index++) {
            description.append(index == 0 ? "" : "; ").append(where.get(index).name()).append(" (")
                    .append(where.get(index).projectId()).append(')');
        }
        if (where.size() > NAMED_PROJECTS) {
            description.append("; and ").append(where.size() - NAMED_PROJECTS).append(" more");
        }
        description.append(where.size() == 1 ? ". May be left out: it is the only one." : ".");
        final List<PromptArgument> arguments = new ArrayList<>();
        arguments.add(new PromptArgument(PROJECT, description.toString(), where.size() != 1));
        for (final PromptArguments.Argument argument : prompt.arguments()) {
            arguments.add(new PromptArgument(argument.name(), argument.description(), argument.required()));
        }
        return new RegisteredPrompt(published, prompt.title(), prompt.description(), arguments, prompt.moduleId());
    }

    /**
     * Chooses the project a prompt renders in.
     *
     * @param offered the prompt
     * @param named   the project argument, or {@code null} if absent
     * @return the project
     * @throws IllegalArgumentException if the argument is needed and missing, or names no project that offers the
     *                                  prompt, or a name that several do
     */
    @NotNull
    private static ProjectReach choose(@NotNull final Offered offered, @Nullable final String named) {
        if (named == null || named.isBlank()) {
            if (offered.projects.size() == 1) {
                return offered.projects.getFirst();
            }
            throw new IllegalArgumentException("The prompt needs the argument " + PROJECT + ": one of "
                    + names(offered.projects));
        }
        final String wanted = named.strip();
        for (final ProjectReach project : offered.projects) {
            if (project.projectId().toString().equalsIgnoreCase(wanted)) {
                return project;
            }
        }
        final List<ProjectReach> byName = offered.projects.stream()
                .filter(project -> project.name().equalsIgnoreCase(wanted)).toList();
        if (byName.size() == 1) {
            return byName.getFirst();
        }
        throw new IllegalArgumentException(byName.isEmpty()
                ? "There is no project \"" + wanted + "\" this prompt can be used in; it can be used in "
                + names(offered.projects)
                : "Several projects are named \"" + wanted + "\"; name one by its id: " + names(byName));
    }

    /**
     * Tells whether a project's name names it alone among the projects that offer a prompt.
     *
     * @param offered the prompt
     * @param project the project
     * @return {@code true} if no other project offering it has the same name
     */
    private static boolean unique(@NotNull final Offered offered, @NotNull final ProjectReach project) {
        return offered.projects.stream().filter(other -> other.name().equalsIgnoreCase(project.name())).count() == 1;
    }

    /**
     * Names projects for a sentence.
     *
     * @param projects the projects
     * @return their names with their ids
     */
    @NotNull
    private static String names(@NotNull final List<ProjectReach> projects) {
        final List<String> names = new ArrayList<>();
        for (int index = 0; index < projects.size() && index < NAMED_PROJECTS; index++) {
            names.add(projects.get(index).name() + " (" + projects.get(index).projectId() + ")");
        }
        return String.join("; ", names) + (projects.size() > NAMED_PROJECTS ? "; and more" : "");
    }

    /**
     * A prompt an agent may use, with the projects that offer it.
     *
     * @param prompt     the module's prompt
     * @param projects   the projects that offer it, in the order of the grant
     * @param registered the prompt as agents see it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Offered(@NotNull ModulePrompt prompt,
                           @NotNull List<ProjectReach> projects,
                           @NotNull RegisteredPrompt registered) {
    }
}
