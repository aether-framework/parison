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
package de.splatgames.parison.server.platform.modules.agent.content;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.prompt.ArgumentCompleter;
import de.splatgames.parison.module.api.prompt.PromptCall;
import de.splatgames.parison.module.api.prompt.PromptDefinition;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.internal.PromptArguments;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Lists, renders and completes the prompts modules offer agents.
 *
 * <p>A prompt is rendered inside a {@link ModuleCall}, so it reads only what the actor may read. The arguments a client
 * sends are text; they become the prompt's argument record as the module test kit turns them, with the same messages
 * for what is missing or unknown.
 *
 * <p>The service is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ModulePrompts {

    /**
     * The most suggestions a completion returns.
     */
    public static final int MAX_COMPLETIONS = 100;

    /**
     * Logs failures of module code.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ModulePrompts.class);

    /**
     * The definitions of the active modules.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Opens calls to module code.
     */
    @NotNull
    private final ModuleCalls calls;

    /**
     * Creates the service.
     *
     * @param definitions the definitions of the active modules
     * @param calls       opens calls to module code
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModulePrompts(@NotNull final ActiveDefinitions definitions, @NotNull final ModuleCalls calls) {
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.calls = Objects.requireNonNull(calls, "calls");
    }

    /**
     * Lists the prompts of some modules.
     *
     * @param modules the modules, such as those an actor may see in a project
     * @return the prompts of the active ones among them, sorted by name
     * @throws NullPointerException if {@code modules} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ModulePrompt> declared(@NotNull final Collection<ModuleId> modules) {
        final Set<ModuleId> wanted = Set.copyOf(Objects.requireNonNull(modules, "modules"));
        final List<ModulePrompt> prompts = new ArrayList<>();
        for (final ModuleDefinition definition : this.definitions.active()) {
            if (wanted.contains(definition.id())) {
                definition.prompts().forEach(prompt -> prompts.add(ModulePrompt.of(prompt)));
            }
        }
        prompts.sort((one, other) -> one.name().compareTo(other.name()));
        return List.copyOf(prompts);
    }

    /**
     * Finds a prompt of an active module by its published name.
     *
     * @param name the published name, {@code <module>.<name>}
     * @return the prompt, or empty if no active module offers it
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<ModulePrompt> find(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final ModuleDefinition definition : this.definitions.active()) {
            for (final PromptDefinition<?> prompt : definition.prompts()) {
                if (prompt.ref().id().equals(name)) {
                    return Optional.of(ModulePrompt.of(prompt));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Renders a prompt for an actor in a project, opening and closing the call itself.
     *
     * @param access    the actor's effective access to the project, computed for this request
     * @param actor     who asks
     * @param projectId the project
     * @param name      the prompt's published name
     * @param arguments the arguments as the client sent them
     * @return the messages
     * @throws NullPointerException     if an argument, a name or a value is {@code null}
     * @throws IllegalArgumentException if no module the actor may see in the project offers the prompt, or the
     *                                  arguments are refused; the message is for the person
     * @throws ToolFailure              if the prompt reports that an argument names nothing
     * @throws ModuleCodeFailure        if the prompt's code fails
     */
    @NotNull
    public PromptMessages render(@NotNull final EffectiveAccess access,
                                 @NotNull final Actor actor,
                                 @NotNull final UUID projectId,
                                 @NotNull final String name,
                                 @NotNull final Map<String, String> arguments) throws ToolFailure {
        final ModulePrompt prompt = this.visible(access, actor, projectId, name);
        try (ModuleCall call = this.calls.open(access, actor, projectId, ModuleId.of(prompt.moduleId()))) {
            return this.render(call, prompt, arguments);
        }
    }

    /**
     * Renders a prompt inside an open call to its module.
     *
     * @param call      the call, opened for the prompt's module
     * @param prompt    the prompt
     * @param arguments the arguments as the client sent them
     * @return the messages, at least one, every attached resource in the call's project
     * @throws NullPointerException     if an argument, a name or a value is {@code null}
     * @throws IllegalArgumentException if the call belongs to another module, or the arguments are refused
     * @throws ToolFailure              if the prompt reports that an argument names nothing
     * @throws ModuleCodeFailure        if the prompt's code throws anything else, returns no message, or attaches a
     *                                  resource of another project
     */
    @NotNull
    public PromptMessages render(@NotNull final ModuleCall call,
                                 @NotNull final ModulePrompt prompt,
                                 @NotNull final Map<String, String> arguments) throws ToolFailure {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(prompt, "prompt");
        requireModule(call, prompt.moduleId());
        return this.render(call, prompt.definition(), arguments);
    }

    /**
     * Suggests values for one argument of a prompt while the person types, opening and closing the call itself.
     *
     * @param access    the actor's effective access to the project, computed for this request
     * @param actor     who asks
     * @param projectId the project
     * @param name      the prompt's published name
     * @param argument  the argument's name
     * @param prefix    what the person typed so far
     * @return at most {@value #MAX_COMPLETIONS} suggestions, best first; none if the argument has no completer or the
     *         completer fails
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if no module the actor may see in the project offers the prompt
     */
    @NotNull
    @Unmodifiable
    public List<String> complete(@NotNull final EffectiveAccess access,
                                 @NotNull final Actor actor,
                                 @NotNull final UUID projectId,
                                 @NotNull final String name,
                                 @NotNull final String argument,
                                 @NotNull final String prefix) {
        final ModulePrompt prompt = this.visible(access, actor, projectId, name);
        try (ModuleCall call = this.calls.open(access, actor, projectId, ModuleId.of(prompt.moduleId()))) {
            return this.complete(call, prompt, argument, prefix);
        }
    }

    /**
     * Suggests values for one argument of a prompt inside an open call to its module.
     *
     * @param call     the call, opened for the prompt's module
     * @param prompt   the prompt
     * @param argument the argument's name
     * @param prefix   what the person typed so far
     * @return at most {@value #MAX_COMPLETIONS} suggestions, best first, without {@code null}; none if the argument has
     *         no completer or the completer fails, which is logged against the module
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the call belongs to another module
     */
    @NotNull
    @Unmodifiable
    public List<String> complete(@NotNull final ModuleCall call,
                                 @NotNull final ModulePrompt prompt,
                                 @NotNull final String argument,
                                 @NotNull final String prefix) {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(prompt, "prompt");
        Objects.requireNonNull(argument, "argument");
        Objects.requireNonNull(prefix, "prefix");
        requireModule(call, prompt.moduleId());
        final ArgumentCompleter completer = prompt.definition().completers().get(argument);
        if (completer == null) {
            return List.of();
        }
        final List<String> values;
        try {
            values = completer.complete(prefix, call.documents());
        } catch (final RuntimeException | LinkageError error) {
            LOG.warn("The completer of argument {} of prompt {} failed and offers nothing", argument, prompt.name(),
                    error);
            return List.of();
        }
        if (values == null) {
            LOG.warn("The completer of argument {} of prompt {} returned null and offers nothing", argument,
                    prompt.name());
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).limit(MAX_COMPLETIONS).toList();
    }

    /**
     * Finds a prompt an actor may use in a project.
     *
     * @param access    the actor's effective access
     * @param actor     who asks
     * @param projectId the project
     * @param name      the prompt's published name
     * @return the prompt
     * @throws IllegalArgumentException if no module the actor may see in the project offers it
     */
    @NotNull
    private ModulePrompt visible(@NotNull final EffectiveAccess access,
                                 @NotNull final Actor actor,
                                 @NotNull final UUID projectId,
                                 @NotNull final String name) {
        final Optional<ModulePrompt> prompt = this.find(name);
        if (prompt.isEmpty() || !this.calls.visibleModules(access, actor, projectId)
                .contains(ModuleId.of(prompt.get().moduleId()))) {
            throw new IllegalArgumentException("There is no prompt " + name + " in this project");
        }
        return prompt.get();
    }

    /**
     * Renders a checked prompt with the client's arguments.
     *
     * @param <A>        the argument record
     * @param call       the call
     * @param definition the prompt's declaration
     * @param arguments  the arguments as text
     * @return the messages
     * @throws ToolFailure if the prompt reports that an argument names nothing
     */
    @NotNull
    private <A extends Record> PromptMessages render(@NotNull final ModuleCall call,
                                                     @NotNull final PromptDefinition<A> definition,
                                                     @NotNull final Map<String, String> arguments)
            throws ToolFailure {
        final String name = definition.ref().id();
        final A input = PromptArguments.decode(definition.ref().arguments(), arguments);
        final PromptMessages messages;
        try {
            messages = definition.provider().render(new Call<>(input, call));
        } catch (final RuntimeException | LinkageError error) {
            throw failed(definition, "The prompt " + name + " failed", error);
        }
        if (messages == null || messages.messages().isEmpty()) {
            throw failed(definition, "The prompt " + name + " returned no message", null);
        }
        for (final PromptMessage message : messages.messages()) {
            if (message.resource() != null && !message.resource().project().equals(call.project())) {
                throw failed(definition, "The prompt " + name + " attaches a resource of another project", null);
            }
        }
        return messages;
    }

    /**
     * Logs and returns the failure of a prompt's code.
     *
     * @param definition the prompt
     * @param message    what failed
     * @param cause      the exception, or {@code null}
     * @return the failure to throw
     */
    @NotNull
    private static ModuleCodeFailure failed(@NotNull final PromptDefinition<?> definition,
                                            @NotNull final String message,
                                            @Nullable final Throwable cause) {
        LOG.warn("{} (module {})", message, definition.ref().module(), cause);
        return new ModuleCodeFailure(definition.ref().module().value(), message, cause);
    }

    /**
     * Checks that a call belongs to a module.
     *
     * @param call     the call
     * @param moduleId the module
     * @throws IllegalArgumentException if the call belongs to another module
     */
    private static void requireModule(@NotNull final ModuleCall call, @NotNull final String moduleId) {
        if (!call.module().value().equals(moduleId)) {
            throw new IllegalArgumentException("The call is opened for module " + call.module() + ", not for "
                    + moduleId);
        }
    }

    /**
     * The call a prompt receives, answered by the module call it runs in.
     *
     * @param <A>    the argument record
     * @param input  the arguments
     * @param source the module call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Call<A extends Record>(@NotNull A input, @NotNull ModuleCall source) implements PromptCall<A> {

        /**
         * Returns the project's id.
         *
         * @return the project
         */
        @NotNull
        @Override
        public String project() {
            return this.source.project();
        }

        /**
         * Returns who asks.
         *
         * @return the caller
         */
        @NotNull
        @Override
        public ToolCaller caller() {
            return this.source.caller();
        }

        /**
         * Returns the module's documents the caller may read.
         *
         * @return the documents
         */
        @NotNull
        @Override
        public ProjectDocuments documents() {
            return this.source.documents();
        }

        /**
         * Returns the services of other modules.
         *
         * @return the services
         */
        @NotNull
        @Override
        public Services services() {
            return this.source.services();
        }

        /**
         * Lists the module's documents of one type the caller may read, without content.
         *
         * @param type the document type
         * @return the documents
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
            return this.source.listed(type);
        }

        /**
         * Returns the head of a readable document stored in parts, without its parts.
         *
         * @param <H>      the Java type of the head
         * @param document the document
         * @param head     the class of the head
         * @return the head; empty if the document is missing or unreadable
         */
        @NotNull
        @Override
        public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
            return this.source.head(document, head);
        }

        /**
         * Returns the parts of one kind and layer of a readable document stored in parts.
         *
         * @param <P>      the Java type of the kind's content
         * @param document the document
         * @param kind     the kind
         * @param layer    the layer
         * @return the parts by key
         */
        @NotNull
        @Unmodifiable
        @Override
        public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                               @NotNull final PartKind<P> kind,
                                               @NotNull final String layer) {
            return this.source.parts(document, kind, layer);
        }
    }
}
