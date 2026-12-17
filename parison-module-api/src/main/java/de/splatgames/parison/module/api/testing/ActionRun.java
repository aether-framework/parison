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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.function.Predicate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One test run of a module action, against fixture documents, without a server.
 *
 * <p>Obtain it from {@link ModuleTester#action}. The run decodes the input as the server does, runs the action as the
 * test person, and checks what the action returns the way the host does: an exception other than
 * {@link ActionFailure}, a {@code null} output, an output that does not fit its schema, an edit beyond the declared
 * intent, an edit to a document of another module or an edit of map objects or cells fails the test with an
 * {@link AssertionError}, because the server would refuse the whole call. Map objects and cells change over the live
 * channel, which a person's action does not reach; a module changes them in the browser through the document's parts.
 * {@snippet lang=java :
 * final ActionRunResult<Renamed> result = ModuleTester.of(MyModule.class)
 *         .action(MyModule.RENAME)
 *         .documents(fixture)
 *         .run(new Rename(fixture.id(), "Hero"));
 * assertThat(result.requireOutput().title()).isEqualTo("Hero");
 * }
 *
 * <p>Actions the action runs inside itself through {@link ActionCall#actions()} run against the same fixtures, as
 * deep as {@link Actions#MAX_DEPTH} levels; they may be the module's own or those of the modules added with
 * {@link ModuleTester#reading}. Their edits join the unit's, so an edit a nested action makes to its own module's
 * documents fails the run as an edit to another module; test such an action with that module's tester.
 *
 * <p>A run starts at the top of a person's call, so {@link ActionCall#callingModule()} is empty; {@link #calledBy}
 * runs the action as another module's action runs it, and an action declared
 * {@link de.splatgames.parison.module.api.action.ActionSpec#nestedOnly() nested only} runs only that way. Every
 * nested action sees the module of the action that ran it. {@link ActionCall#rights(DocumentRef)} answers that the
 * test person may change every fixture, and every other document as one of the calling module's; {@link #rights} and
 * {@link #unreadable} state other answers:
 * {@snippet lang=java :
 * final ActionRunResult<OwnedTextResult> refused = ModuleTester.of(TranslationModule.class)
 *         .action(OwnedText.ACTION)
 *         .calledBy(NpcApi.ID)
 *         .rights(character, DocumentRights.read(NpcApi.ID))
 *         .run(OwnedText.retire(character, NpcApi.ID));
 * assertThat(refused.failure()).contains("may not change");
 * }
 *
 * <p>Instances are immutable; every setter returns a new run.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionRunResult
 */
public final class ActionRun<I extends Record, O extends Record> {

    /**
     * The definition of the action under test.
     */
    @NotNull
    private final ActionDefinition<I, O> definition;

    /**
     * The module under test and the modules it reads, whose actions nested calls may run.
     */
    @NotNull
    private final FixtureModules modules;

    /**
     * The tool run that carries the fixtures and applies the edits.
     */
    @NotNull
    private final ToolRun<I, O> run;

    /**
     * Who runs the action and what the test person may do with documents.
     */
    @NotNull
    private final Standing standing;

    /**
     * The standing of the run that is going on in this thread, for the carrier the tool run calls.
     */
    @NotNull
    private static final ScopedValue<Standing> RUNNING = ScopedValue.newInstance();

    /**
     * Creates a run.
     *
     * @param definition the action
     * @param modules    the module and the modules it reads
     * @param run        the tool run that carries the fixtures
     * @param standing   who runs the action and what the test person may do with documents
     */
    private ActionRun(@NotNull final ActionDefinition<I, O> definition,
                      @NotNull final FixtureModules modules,
                      @NotNull final ToolRun<I, O> run,
                      @NotNull final Standing standing) {
        this.definition = definition;
        this.modules = modules;
        this.run = run;
        this.standing = standing;
    }

    /**
     * Returns a run with no fixtures, in the project {@code test-project}, as the person {@code Test person}.
     *
     * @param <I>        the input record
     * @param <O>        the output record
     * @param modules    the module and the modules it reads
     * @param definition the action
     * @return the run
     */
    @NotNull
    static <I extends Record, O extends Record> ActionRun<I, O> of(@NotNull final FixtureModules modules,
                                                                   @NotNull final ActionDefinition<I, O> definition) {
        final ActionRef<I, O> ref = definition.ref();
        final ToolRef<I, O> tool = ToolRef.of(ref.module(), ref.name(), ref.version(), ref.input(), ref.output());
        final ToolDefinition<I, O> carrier = new ToolDefinition<>(tool, definition.title(), definition.title(),
                definition.intent(), definition.documents(), definition.scopes(), false,
                call -> ActionRun.carry(modules, definition, call));
        return new ActionRun<>(definition, modules, ToolRun.of(modules, carrier)
                .caller(new ToolCaller("Test person", null)), new Standing(null, Map.of(), Map.of(),
                        HeldElsewhere.NOWHERE));
    }

    /**
     * Returns the definition of the action under test.
     *
     * @return the definition
     */
    @NotNull
    public ActionDefinition<I, O> definition() {
        return this.definition;
    }

    /**
     * Returns a run with more fixture documents, of the module's types or of the types of modules it reads.
     *
     * @param documents the documents
     * @return a new run
     * @throws NullPointerException if an argument or element is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ActionRun<I, O> documents(@NotNull final ProjectDocument<?>... documents) {
        final Map<String, ModuleId> fixtures = new HashMap<>(this.standing.fixtures());
        for (final ProjectDocument<?> document : Objects.requireNonNull(documents, "documents")) {
            fixtures.put(Objects.requireNonNull(document, "document").id(), document.type().module());
        }
        return new ActionRun<>(this.definition, this.modules, this.run.documents(documents),
                new Standing(this.standing.caller(), fixtures, this.standing.rights(),
                        this.standing.held()));
    }

    /**
     * Returns a run in another project.
     *
     * @param project the project's id
     * @return a new run
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ActionRun<I, O> project(@NotNull final String project) {
        return new ActionRun<>(this.definition, this.modules, this.run.project(project), this.standing);
    }

    /**
     * Returns a run as another person.
     *
     * @param person the person's display name
     * @return a new run
     * @throws NullPointerException     if {@code person} is {@code null}
     * @throws IllegalArgumentException if {@code person} is blank
     */
    @NotNull
    @Contract("_ -> new")
    public ActionRun<I, O> person(@NotNull final String person) {
        return new ActionRun<>(this.definition, this.modules, this.run.caller(new ToolCaller(person, null)),
                this.standing);
    }

    /**
     * Returns a run with another caller, such as an agent acting for a person, as an agent's tool runs the action.
     *
     * <p>{@link #person(String)} runs it as a person in the browser; this method names an agent as well.
     * {@snippet lang=java :
     * final ActionRunResult<OwnedTextResult> result = ModuleTester.of(TranslationModule.class)
     *         .action(OwnedText.ACTION).caller(new ToolCaller("Anna", "Lektor-Bot")).run(request);
     * }
     *
     * @param caller the person and, if one runs the call, the agent
     * @return a new run
     * @throws NullPointerException if {@code caller} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ActionRun<I, O> caller(@NotNull final ToolCaller caller) {
        return new ActionRun<>(this.definition, this.modules, this.run.caller(caller), this.standing);
    }

    /**
     * Returns a run with other services of other modules.
     *
     * @param services the services
     * @return a new run
     * @throws NullPointerException if {@code services} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ActionRun<I, O> services(@NotNull final Services services) {
        return new ActionRun<>(this.definition, this.modules, this.run.services(services), this.standing);
    }

    /**
     * Returns a run in which an action or an agent tool of a module runs the action inside its own call, as
     * {@link ActionCall#actions()} does on the server; {@link ActionCall#callingModule()} then names that module.
     *
     * @param module the calling module
     * @return a new run
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ActionRun<I, O> calledBy(@NotNull final ModuleId module) {
        return new ActionRun<>(this.definition, this.modules, this.run, new Standing(
                Objects.requireNonNull(module, "module"), this.standing.fixtures(), this.standing.rights(),
                this.standing.held()));
    }

    /**
     * Returns a run in which {@link ActionCall#rights(DocumentRef)} answers given rights for a document.
     *
     * @param document the document
     * @param rights   the module it belongs to and whether the test person may change it
     * @return a new run
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public ActionRun<I, O> rights(@NotNull final DocumentRef document, @NotNull final DocumentRights rights) {
        return this.answering(document, Optional.of(Objects.requireNonNull(rights, "rights")));
    }

    /**
     * Returns a run in which a document does not exist for the test person: {@link ActionCall#rights(DocumentRef)}
     * answers empty for it, as the server does for a document in the trash or one the person may not read.
     *
     * @param document the document
     * @return a new run
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ActionRun<I, O> unreadable(@NotNull final DocumentRef document) {
        return this.answering(document, Optional.empty());
    }

    /**
     * Returns a run in which {@link ActionCall#elsewhere} answers a given place, whatever the action asks for, as if a
     * document outside the fixtures held it.
     *
     * @param held where it is held
     * @return a run of the same action over the same documents
     * @throws NullPointerException if {@code held} is {@code null}
     */
    @NotNull
    public ActionRun<I, O> elsewhere(@NotNull final HeldElsewhere held) {
        return new ActionRun<>(this.definition, this.modules, this.run, new Standing(this.standing.caller(),
                this.standing.fixtures(), this.standing.rights(), Objects.requireNonNull(held, "held")));
    }

    /**
     * Returns a run with one more stated answer of {@link ActionCall#rights(DocumentRef)}.
     *
     * @param document the document
     * @param rights   the answer
     * @return a new run
     */
    @NotNull
    private ActionRun<I, O> answering(@NotNull final DocumentRef document,
                                      @NotNull final Optional<DocumentRights> rights) {
        final Map<String, Optional<DocumentRights>> stated = new HashMap<>(this.standing.rights());
        stated.put(Objects.requireNonNull(document, "document").id(), rights);
        return new ActionRun<>(this.definition, this.modules, this.run, new Standing(this.standing.caller(),
                this.standing.fixtures(), stated, this.standing.held()));
    }

    /**
     * Runs the action once.
     *
     * <p>An action declared {@link de.splatgames.parison.module.api.action.ActionSpec#nestedOnly() nested only} that
     * the run does not run {@link #calledBy as a module's} fails without running, as the server refuses browser code
     * that runs it.
     *
     * @param input the input
     * @return the output or the failure, and the edits of the unit
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError       if the action throws anything but an {@link ActionFailure}, returns {@code null},
     *                              returns an output that does not fit its schema, makes edits beyond its declared
     *                              intent, to documents of another module or of map objects or cells, or a fixture
     *                              is not of one of the module's types; the server refuses such a call
     */
    @NotNull
    public ActionRunResult<O> run(@NotNull final I input) {
        Objects.requireNonNull(input, "input");
        final ToolRunResult<O> result = this.definition.nestedOnly() && this.standing.caller() == null
                ? this.run.refused(nestedOnly(this.definition.ref()))
                : ScopedValue.where(RUNNING, this.standing).call(() -> this.run.call(input));
        if (result.failed()) {
            return new ActionRunResult<>(null, result.failure(), List.of(), result.applied());
        }
        return new ActionRunResult<>(result.requireOutput(), null, result.edits(), result.applied());
    }

    /**
     * Returns the refusal the server gives browser code that runs a nested-only action.
     *
     * @param ref the action
     * @return the refusal
     */
    @NotNull
    static String nestedOnly(@NotNull final ActionRef<?, ?> ref) {
        return "The action " + ref.name() + " of the module " + ref.module() + " runs only inside the actions and "
                + "tools of modules; nothing was changed.";
    }

    /**
     * Returns the action and the run's fixtures.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "ActionRun[" + this.definition.ref() + "]";
    }

    /**
     * Runs the action inside the tool run that carries it, as the host runs it inside a call.
     *
     * @param <I>        the input record
     * @param <O>        the output record
     * @param modules    the module and the modules it reads
     * @param definition the action
     * @param call       the carrying tool call
     * @return the output with the unit's edits
     * @throws ToolFailure    if the action fails with an {@link ActionFailure}; it carries the message
     * @throws AssertionError if the action throws anything else, returns {@code null} or changes map objects or cells
     */
    @NotNull
    private static <I extends Record, O extends Record> ToolResult<O> carry(@NotNull final FixtureModules modules,
                                                                          @NotNull final ActionDefinition<I, O>
                                                                                  definition,
                                                                          @NotNull final ToolCall<I> call)
            throws ToolFailure {
        final O output;
        final Standing standing = RUNNING.isBound() ? RUNNING.get()
                : new Standing(null, Map.of(), Map.of(), HeldElsewhere.NOWHERE);
        final Map<Integer, ModuleId> makers = new HashMap<>();
        try {
            output = invoke(modules, definition, call, call.input(), 0, standing.caller(), standing, makers);
        } catch (final ActionFailure failure) {
            throw new ToolFailure(failure.getMessage());
        }
        final ModuleId top = definition.ref().module();
        final List<ToolRun.Placed> placed = ToolRun.placedOf(call);
        final List<Edit> own = new ArrayList<>();
        final List<Edit> all = call.edits().edits();
        for (int index = 0; index < all.size(); index++) {
            final Edit edit = all.get(index);
            if (edit instanceof Edit.ObjectEdit || edit instanceof Edit.CellEdit) {
                throw new AssertionError("The action " + definition.ref().id() + " changes map objects or cells; "
                        + "the server refuses an action of a person that does, and changes nothing. Change map "
                        + "objects and cells in the browser through the document's parts instead");
            }
            final ModuleId maker = makers.getOrDefault(index, top);
            if (maker.equals(top)) {
                own.add(edit);
            } else {
                placed.add(new ToolRun.Placed(own.size(), List.of(new ToolRun.Produced(maker, edit))));
            }
        }
        return new ToolResult<>(output, null, own, call.edits().suggested());
    }

    /**
     * Runs one action, top level or nested, over the carrying call.
     *
     * @param <I>        the input record
     * @param <O>        the output record
     * @param modules    the module and the modules it reads
     * @param definition the action
     * @param base       the carrying tool call
     * @param input      the action's input
     * @param depth      how many actions run around this one
     * @param caller     the module whose action runs this one, or {@code null} at the top of the call
     * @param standing   what the test person may do with documents
     * @param makers     the module that made each edit of the unit a nested action made, by its place in the unit
     * @return the output
     * @throws ActionFailure  if the action reports one
     * @throws AssertionError if the action throws anything else or returns {@code null}
     */
    @NotNull
    private static <I extends Record, O extends Record> O invoke(@NotNull final FixtureModules modules,
                                                               @NotNull final ActionDefinition<I, O> definition,
                                                               @NotNull final ToolCall<?> base,
                                                               @NotNull final I input,
                                                               final int depth,
                                                               @Nullable final ModuleId caller,
                                                               @NotNull final Standing standing,
                                                               @NotNull final Map<Integer, ModuleId> makers)
            throws ActionFailure {
        final String id = definition.ref().id();
        final O output;
        try {
            output = definition.provider().run(new Call<>(input, base, new Nested(modules, base, depth,
                    definition.ref().module(), standing, makers), caller, standing));
        } catch (final ActionFailure failure) {
            throw failure;
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("The action " + id + " failed with " + error + "; the server would end the run "
                    + "as failed, store nothing and report it against the module", error);
        }
        if (output == null) {
            throw new AssertionError("The action " + id + " returned null; return an output record");
        }
        return output;
    }

    /**
     * Encodes a record with its codec and decodes it again, as the input and output cross the wire.
     *
     * @param <R>   the record type
     * @param type  the record class
     * @param value the value
     * @return the decoded value, or the error
     */
    @NotNull
    private static <R extends Record> DataResult<R> roundTrip(@NotNull final Class<R> type, @NotNull final R value) {
        final Codec<R> codec = RecordCodecs.exact(type);
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).flatMap(json -> codec.parse(JsonNodeOps.INSTANCE, json));
    }

    /**
     * The runner of nested actions of one level.
     *
     * @param modules the module and the modules it reads
     * @param base    the carrying tool call
     * @param depth   how many actions run around the nested ones
     * @param module  the module of the action that runs the nested ones
     * @param standing what the test person may do with documents
     * @param makers  the module that made each edit a nested action made, by its place in the unit; the deepest
     *                action that made an edit is its maker, so the host's own-module check sees what the server sees
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Nested(@NotNull FixtureModules modules, @NotNull ToolCall<?> base, int depth,
                          @NotNull ModuleId module, @NotNull Standing standing,
                          @NotNull Map<Integer, ModuleId> makers) implements Actions {

        /**
         * Runs a nested action of the module or of a module it reads.
         *
         * @param <A>    the input record
         * @param <B>    the output record
         * @param action the action
         * @param input  the input
         * @return the output
         * @throws ActionFailure if the nesting is too deep, the module offers no such action, or the action fails
         */
        @NotNull
        @Override
        public <A extends Record, B extends Record> B run(@NotNull final ActionRef<A, B> action,
                                                          @NotNull final A input) throws ActionFailure {
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(input, "input");
            if (this.depth + 1 > Actions.MAX_DEPTH) {
                throw new ActionFailure("The action " + action.id() + " would run deeper than "
                        + Actions.MAX_DEPTH + " levels of nested actions; nothing was changed.");
            }
            final ModuleDefinition module = this.find(action);
            final ActionDefinition<A, B> definition = module.action(action).orElseThrow(() -> new ActionFailure(
                    "The module " + module.id() + " offers no action " + action.name() + "."));
            final DataResult<A> decoded = roundTrip(action.input(), input);
            if (decoded.isError()) {
                throw new AssertionError("The input of the nested action " + action.id() + " does not fit its "
                        + "schema: " + decoded.error().orElse(""));
            }
            final int before = this.base.edits().edits().size();
            final B output;
            try {
                output = invoke(this.modules, definition, this.base, decoded.result().orElseThrow(),
                        this.depth + 1, this.module, this.standing, this.makers);
            } finally {
                final int after = this.base.edits().edits().size();
                for (int index = before; index < after; index++) {
                    this.makers.putIfAbsent(index, action.module());
                }
            }
            final DataResult<B> encoded = roundTrip(action.output(), output);
            if (encoded.isError()) {
                throw new AssertionError("The output of the nested action " + action.id() + " does not fit its "
                        + "schema: " + encoded.error().orElse(""));
            }
            return encoded.result().orElseThrow();
        }

        /**
         * Finds the module that offers a nested action.
         *
         * @param action the action
         * @return the module under test or a module it reads
         * @throws ActionFailure if the action belongs to neither
         */
        @NotNull
        private ModuleDefinition find(@NotNull final ActionRef<?, ?> action) throws ActionFailure {
            if (this.modules.own().id().equals(action.module())) {
                return this.modules.own();
            }
            final Optional<ModuleDefinition> read = this.modules.read().stream()
                    .filter(candidate -> candidate.id().equals(action.module())).findFirst();
            return read.orElseThrow(() -> new ActionFailure("The module " + this.modules.own().id()
                    + " may run actions of its own and of the modules it depends on, and " + action.module()
                    + " is neither; add it to the test with ModuleTester.reading(...) if it is a dependency."));
        }
    }

    /**
     * One action's view of the carrying tool call: its own input and its own runner of nested actions.
     *
     * @param <A>     the input record
     * @param input   the action's input
     * @param base    the carrying tool call
     * @param actions the runner of nested actions
     * @param calling the module whose action runs this one, or {@code null} at the top of the call
     * @param standing what the test person may do with documents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Call<A extends Record>(@NotNull A input, @NotNull ToolCall<?> base, @NotNull Actions actions,
                                          @Nullable ModuleId calling, @NotNull Standing standing)
            implements ActionCall<A> {

        /**
         * Returns the module whose action runs this one.
         *
         * @return the module, or empty at the top of the call
         */
        @NotNull
        @Override
        public Optional<ModuleId> callingModule() {
            return Optional.ofNullable(this.calling);
        }

        /**
         * Tells what the test person may do with a document.
         *
         * @param document the document
         * @return the stated rights, else the fixture's module with change, else the calling module with change, else
         *         empty
         */
        @NotNull
        @Override
        public Optional<DocumentRights> rights(@NotNull final DocumentRef document) {
            return this.standing.rights(Objects.requireNonNull(document, "document"), this.calling);
        }

        /**
         * Returns the stated place.
         *
         * @param <T>   the content type
         * @param type  the type
         * @param holds the question
         * @return where the test says it is held
         */
        @NotNull
        @Override
        public <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                           @NotNull final Predicate<? super T> holds) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(holds, "holds");
            return this.standing.held();
        }

        /**
         * Returns the project's id.
         *
         * @return the project's id
         */
        @NotNull
        @Override
        public String project() {
            return this.base.project();
        }

        /**
         * Returns the test person.
         *
         * @return who runs the action
         */
        @NotNull
        @Override
        public ToolCaller caller() {
            return this.base.caller();
        }

        /**
         * Returns the fixture documents.
         *
         * @return the documents
         */
        @NotNull
        @Override
        public ProjectDocuments documents() {
            return this.base.documents();
        }

        /**
         * Returns the services of other modules.
         *
         * @return the services
         */
        @NotNull
        @Override
        public Services services() {
            return this.base.services();
        }

        /**
         * Returns the unit's edits, shared by every action of the run.
         *
         * @return the edits
         */
        @NotNull
        @Override
        public ToolEdits edits() {
            return this.base.edits();
        }

        /**
         * Lists the fixture documents of one type.
         *
         * @param type the document type
         * @return the documents
         */
        @NotNull
        @Override
        public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
            return this.base.listed(type);
        }

        /**
         * Reads the head of a fixture document.
         *
         * @param <H>      the head type
         * @param document the document
         * @param head     the head class
         * @return the head, or empty
         */
        @NotNull
        @Override
        public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
            return this.base.head(document, head);
        }

        /**
         * Reads parts of a fixture document.
         *
         * @param <P>      the part type
         * @param document the document
         * @param kind     the kind of part
         * @param layer    the layer
         * @return the parts by key
         */
        @NotNull
        @Override
        public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                               @NotNull final PartKind<P> kind,
                                               @NotNull final String layer) {
            return this.base.parts(document, kind, layer);
        }
    }

    /**
     * Who runs an action of a run and what the test person may do with documents.
     *
     * @param caller   the module that runs the action, or {@code null} for browser code
     * @param fixtures the module of every fixture document, by id
     * @param rights   the stated answers of {@link ActionCall#rights(DocumentRef)}, by document id
     * @param held     the answer of {@link ActionCall#elsewhere}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Standing(@Nullable ModuleId caller,
                            @NotNull Map<String, ModuleId> fixtures,
                            @NotNull Map<String, Optional<DocumentRights>> rights,
                            @NotNull HeldElsewhere held) {

        /**
         * Copies the maps.
         *
         * @param caller   the module that runs the action, or {@code null} for browser code
         * @param fixtures the module of every fixture document, by id
         * @param rights   the stated answers of {@link ActionCall#rights(DocumentRef)}, by document id
         * @param held     the answer of {@link ActionCall#elsewhere}
         */
        private Standing {
            fixtures = Map.copyOf(fixtures);
            rights = Map.copyOf(rights);
        }

        /**
         * Answers what the test person may do with a document.
         *
         * @param document the document
         * @param calling  the module that runs the asking action, or {@code null} at the top of the call
         * @return the stated rights, else the fixture's module with change, else the calling module with change, else
         *         empty
         */
        @NotNull
        Optional<DocumentRights> rights(@NotNull final DocumentRef document, @Nullable final ModuleId calling) {
            final Optional<DocumentRights> stated = this.rights.get(document.id());
            if (stated != null) {
                return stated;
            }
            final ModuleId fixture = this.fixtures.get(document.id());
            if (fixture != null) {
                return Optional.of(DocumentRights.change(fixture));
            }
            return Optional.ofNullable(calling).map(DocumentRights::change);
        }
    }
}
