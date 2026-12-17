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
package de.splatgames.parison.module.api.testing;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Renders one of a module's prompts in a test, on fixture documents, the way the server renders it.
 *
 * <p>{@link ModuleTester#prompt(de.splatgames.parison.module.api.prompt.PromptRef)} returns a run for a declared
 * prompt; each method returns a new run. A prompt is rendered from its record, or from the text a client sends, and
 * its completers are asked as a client asks them while the person types:
 * {@snippet lang=java id=testPrompt :
 * final PromptRun<ReviewArguments> review = ModuleTester.of(GlossaryModule.class).prompt(GlossaryApi.REVIEW)
 *         .documents(weapons);
 * final PromptMessages messages = review.render(Map.of("glossary", "g1", "language", "ja"));
 * }
 *
 * <h2>Defaults</h2>
 * The defaults are those of a {@link ToolRun}: the project {@code test-project}, the caller {@code Test person}
 * through {@code Test agent}, no documents and no services.
 *
 * <h2>Failures</h2>
 * A {@link ToolFailure} reaches the test, since the person sees its message. Any other exception, a {@code null} or
 * empty result, and a message that attaches a resource of another project fail the run with an {@link AssertionError},
 * as the server would refuse to hand such a prompt out.
 *
 * <p>Instances are immutable; rendering runs on the calling thread.
 *
 * @param <A> the argument record
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PromptRun<A extends Record> {

    /**
     * The most values a completer may suggest.
     */
    public static final int MAX_COMPLETIONS = 100;

    /**
     * The prompt's checked declaration.
     */
    @NotNull
    private final PromptDefinition<A> definition;

    /**
     * The module the run belongs to and the modules whose documents it reads.
     */
    @NotNull
    private final FixtureModules modules;

    /**
     * The fixture documents.
     */
    @NotNull
    @Unmodifiable
    private final List<ProjectDocument<?>> documents;

    /**
     * The project's id.
     */
    @NotNull
    private final String project;

    /**
     * Who asks.
     */
    @NotNull
    private final ToolCaller caller;

    /**
     * The services of other modules.
     */
    @NotNull
    private final Services services;

    /**
     * Creates a run with the defaults.
     *
     * @param modules    the module the run belongs to and the modules it reads
     * @param definition the prompt's checked declaration
     * @param documents  the fixture documents
     */
    PromptRun(@NotNull final FixtureModules modules,
              @NotNull final PromptDefinition<A> definition,
              @NotNull @Unmodifiable final List<ProjectDocument<?>> documents) {
        this(modules, definition, documents, "test-project", new ToolCaller("Test person", "Test agent"),
                Services.none());
    }

    /**
     * Creates a run.
     *
     * @param modules    the module the run belongs to and the modules it reads
     * @param definition the prompt's checked declaration
     * @param documents  the fixture documents
     * @param project    the project's id
     * @param caller     who asks
     * @param services   the services of other modules
     */
    private PromptRun(@NotNull final FixtureModules modules,
                      @NotNull final PromptDefinition<A> definition,
                      @NotNull @Unmodifiable final List<ProjectDocument<?>> documents,
                      @NotNull final String project,
                      @NotNull final ToolCaller caller,
                      @NotNull final Services services) {
        this.modules = modules;
        this.definition = definition;
        this.documents = documents;
        this.project = project;
        this.caller = caller;
        this.services = services;
    }

    /**
     * Returns a run that also sees these documents.
     *
     * @param documents the fixture documents, of the module's own types
     * @return the new run
     * @throws NullPointerException if {@code documents} or one of them is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public PromptRun<A> documents(@NotNull final ProjectDocument<?>... documents) {
        final List<ProjectDocument<?>> more = new ArrayList<>(this.documents);
        for (final ProjectDocument<?> document : Objects.requireNonNull(documents, "documents")) {
            more.add(Objects.requireNonNull(document, "document"));
        }
        return new PromptRun<>(this.modules, this.definition, List.copyOf(more), this.project, this.caller,
                this.services);
    }

    /**
     * Returns a run in another project.
     *
     * @param project the project's id
     * @return the new run
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public PromptRun<A> project(@NotNull final String project) {
        return new PromptRun<>(this.modules, this.definition, this.documents,
                Objects.requireNonNull(project, "project"), this.caller, this.services);
    }

    /**
     * Returns a run with another caller.
     *
     * @param caller who asks
     * @return the new run
     * @throws NullPointerException if {@code caller} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public PromptRun<A> caller(@NotNull final ToolCaller caller) {
        return new PromptRun<>(this.modules, this.definition, this.documents, this.project,
                Objects.requireNonNull(caller, "caller"), this.services);
    }

    /**
     * Returns a run with the services of other modules, such as fakes.
     *
     * @param services the services
     * @return the new run
     * @throws NullPointerException if {@code services} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public PromptRun<A> services(@NotNull final Services services) {
        return new PromptRun<>(this.modules, this.definition, this.documents, this.project, this.caller,
                Objects.requireNonNull(services, "services"));
    }

    /**
     * Renders the prompt once from its argument record.
     *
     * @param arguments the arguments
     * @return the messages
     * @throws NullPointerException if {@code arguments} is {@code null}
     * @throws ToolFailure          if the prompt reports that an argument names nothing
     * @throws AssertionError       as the class comment describes
     */
    @NotNull
    public PromptMessages render(@NotNull final A arguments) throws ToolFailure {
        Objects.requireNonNull(arguments, "arguments");
        final String prompt = this.definition.ref().id();
        this.modules.requireReadable(this.documents, "the prompt " + prompt);
        final PromptCall<A> call = new Call<>(arguments, this.project, this.caller,
                ProjectDocuments.of(this.documents), this.services, this.modules, this.documents);
        final PromptMessages messages;
        try {
            messages = this.definition.provider().render(call);
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("The prompt " + prompt + " failed with " + error + "; the server would answer "
                    + "with an error and report it against the module", error);
        }
        if (messages == null || messages.messages().isEmpty()) {
            throw new AssertionError("The prompt " + prompt + " returned " + (messages == null ? "null" : "no message")
                    + "; return at least one, for example PromptMessages.user(\"...\")");
        }
        for (final PromptMessage message : messages.messages()) {
            if (message.resource() != null && !message.resource().project().equals(this.project)) {
                throw new AssertionError("The prompt " + prompt + " attaches " + message.resource() + ", a resource "
                        + "of another project than " + this.project + "; attach resources of call.project()");
            }
        }
        return messages;
    }

    /**
     * Renders the prompt once from the text a client sends, as the server does.
     *
     * @param arguments the arguments by name, as a client sends them
     * @return the messages
     * @throws NullPointerException     if {@code arguments}, a name or a value is {@code null}
     * @throws IllegalArgumentException if a required argument is missing or blank, an argument is unknown or too long,
     *                                  or the argument record refuses the values; the server answers the client with
     *                                  its message
     * @throws ToolFailure              if the prompt reports that an argument names nothing
     * @throws AssertionError           as the class comment describes
     */
    @NotNull
    public PromptMessages render(@NotNull final Map<String, String> arguments) throws ToolFailure {
        return this.render(PromptArguments.decode(this.definition.ref().arguments(), arguments));
    }

    /**
     * Asks the completer of an argument for suggestions, as a client does while the person types.
     *
     * @param argument the argument's name
     * @param prefix   what the person typed so far, possibly empty
     * @return the suggestions, best first
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError       if the prompt declares no completer for the argument, or the completer throws,
     *                              returns {@code null} or more than {@value #MAX_COMPLETIONS} values; the server
     *                              would offer nothing
     */
    @NotNull
    @Unmodifiable
    public List<String> complete(@NotNull final String argument, @NotNull final String prefix) {
        Objects.requireNonNull(argument, "argument");
        Objects.requireNonNull(prefix, "prefix");
        final String prompt = this.definition.ref().id();
        final ArgumentCompleter completer = this.definition.completers().get(argument);
        if (completer == null) {
            throw new AssertionError("The prompt " + prompt + " declares no completer for " + argument
                    + "; it declares completers for " + this.definition.completers().keySet());
        }
        final List<String> values;
        try {
            values = completer.complete(prefix, ProjectDocuments.of(this.documents));
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("The completer of " + argument + " of prompt " + prompt + " failed with " + error,
                    error);
        }
        if (values == null) {
            throw new AssertionError("The completer of " + argument + " of prompt " + prompt + " returned null");
        }
        for (final String value : values) {
            if (value == null) {
                throw new AssertionError("The completer of " + argument + " of prompt " + prompt
                        + " returned a null value");
            }
        }
        if (values.size() > MAX_COMPLETIONS) {
            throw new AssertionError("The completer of " + argument + " of prompt " + prompt + " returned "
                    + values.size() + " values; the most are " + MAX_COMPLETIONS);
        }
        return List.copyOf(values);
    }

    /**
     * Returns the prompt and the number of fixture documents.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "PromptRun[" + this.definition.ref().id() + ", " + this.documents.size() + " documents]";
    }

    /**
     * The call a prompt receives in a test.
     *
     * @param <A>       the argument record
     * @param input     the arguments
     * @param project   the project's id
     * @param caller    who asks
     * @param documents the fixture documents
     * @param services  the services of other modules
     * @param modules   the module the prompt belongs to and the modules it reads
     * @param fixtures  the fixture documents, for listing and parts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Call<A extends Record>(@NotNull A input,
                                          @NotNull String project,
                                          @NotNull ToolCaller caller,
                                          @NotNull ProjectDocuments documents,
                                          @NotNull Services services,
                                          @NotNull FixtureModules modules,
                                          @NotNull List<ProjectDocument<?>> fixtures) implements PromptCall<A> {

        /**
         * Lists the fixture documents of one type of the module or of a module the run reads.
         *
         * @param type the type
         * @return the documents ordered by name and then id
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
            return FixtureContent.listed(this.modules, this.fixtures, type);
        }

        /**
         * Returns the head of a fixture document stored in parts.
         *
         * @param <H>      the Java type of the head
         * @param document the document
         * @param head     the class of the head
         * @return the head; empty if no fixture of a module the run reads has the id
         */
        @NotNull
        @Override
        public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
            return FixtureContent.head(this.modules, this.fixtures, document, head);
        }

        /**
         * Returns the parts of one kind and layer of a fixture document stored in parts.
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
            return FixtureContent.parts(this.modules, this.fixtures, document, kind, layer);
        }
    }
}
