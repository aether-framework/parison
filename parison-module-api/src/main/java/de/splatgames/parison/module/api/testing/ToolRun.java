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
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.Actions;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolDefinition;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import de.splatgames.parison.module.api.tool.internal.EditApplier;
import de.splatgames.parison.module.api.tool.internal.GuardTargets;
import de.splatgames.parison.module.api.tool.internal.JsonEditApplier;
import de.splatgames.parison.module.api.tool.internal.ModuleEditContext;
import de.splatgames.parison.module.api.tool.internal.RecordedEdits;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Runs one of a module's tools in a test, on fixture documents, the way the server calls it.
 *
 * <p>{@link ModuleTester#tool(de.splatgames.parison.module.api.tool.ToolRef)} returns a run for a declared tool; each
 * method returns a new run, and {@link #call(Record)} calls the tool:
 * {@snippet lang=java id=testTool :
 * final ToolRunResult<SetResult> result = ModuleTester.of(GlossaryModule.class)
 *         .tool(GlossaryApi.TERMS_CHANGE)
 *         .documents(new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons", glossary))
 *         .call(new SetTerms("g1", List.of(new SetTerms.Item("sword", "ja", Optional.empty(), "剣"))));
 * }
 *
 * <h2>Defaults</h2>
 * The project is {@code test-project}, the caller {@code Test person} through {@code Test agent}, not narrowed by any
 * scope, the documents none and the services none, as in {@link Services#none()}.
 *
 * <h2>A caller narrowed by scopes</h2>
 * {@link #narrowedTo} runs the tool for a caller who may change only some values of the module's scopes, such as a
 * translator of Japanese alone. The run then reports, in {@link AppliedEdits#outOfScope()}, every changed value the
 * server's write guard would refuse for that caller, computed with the server's own walk and the module's scope
 * resolver; the server stores nothing of such a call:
 * {@snippet lang=java id=testNarrowedCaller :
 * final List<DocumentPath> refused = ModuleTester.of(GlossaryModule.class)
 *         .tool(GlossaryApi.TERMS_CHANGE)
 *         .narrowedTo(GlossaryApi.LANGUAGE, "ja")
 *         .documents(new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons", glossary))
 *         .call(new SetTerms("g1", List.of(new SetTerms.Item("sword", "de", Optional.of("Schwert"), "Degen"))))
 *         .applied()
 *         .outOfScope();
 * }
 *
 * <h2>Failures</h2>
 * A {@link ToolFailure} is part of the result, since it is an answer the agent receives. Every other exception of the
 * tool, a {@code null} result, and edits from a tool declared {@link ToolIntent#READ}, fail the run with an
 * {@link AssertionError} that names the tool, as the server would refuse the call.
 *
 * <p>Instances are immutable; a call runs on the calling thread.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolRunResult
 */
public final class ToolRun<I extends Record, O extends Record> {

    /**
     * The module that offers the tool and the modules whose documents it reads, for their document types.
     */
    @NotNull
    private final FixtureModules modules;

    /**
     * The tool's checked declaration.
     */
    @NotNull
    private final ToolDefinition<I, O> definition;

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
     * Who calls.
     */
    @NotNull
    private final ToolCaller caller;

    /**
     * The services of other modules.
     */
    @NotNull
    private final Services services;

    /**
     * The scope values the caller is narrowed to, by scope id; empty for a caller narrowed by no scope.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, Set<String>> narrowing;

    /**
     * Where {@link ToolCall#elsewhere} finds what the tool asks for.
     */
    @NotNull
    private final HeldElsewhere held;

    /**
     * Creates a run.
     *
     * @param modules    the module that offers the tool and the modules it reads
     * @param definition the tool's checked declaration
     * @param documents  the fixture documents
     * @param project    the project's id
     * @param caller     who calls
     * @param services   the services of other modules
     * @param narrowing  the scope values the caller is narrowed to, by scope id
     * @param held       where {@link ToolCall#elsewhere} finds what the tool asks for
     */
    private ToolRun(@NotNull final FixtureModules modules,
                    @NotNull final ToolDefinition<I, O> definition,
                    @NotNull @Unmodifiable final List<ProjectDocument<?>> documents,
                    @NotNull final String project,
                    @NotNull final ToolCaller caller,
                    @NotNull final Services services,
                    @NotNull @Unmodifiable final Map<String, Set<String>> narrowing,
                    @NotNull final HeldElsewhere held) {
        this.modules = modules;
        this.definition = definition;
        this.documents = documents;
        this.project = project;
        this.caller = caller;
        this.services = services;
        this.narrowing = narrowing;
        this.held = held;
    }

    /**
     * Returns a run of a tool with the defaults.
     *
     * @param <I>        the input record
     * @param <O>        the output record
     * @param modules    the module that offers the tool and the modules it reads
     * @param definition the tool's checked declaration
     * @return the run
     */
    @NotNull
    static <I extends Record, O extends Record> ToolRun<I, O> of(@NotNull final FixtureModules modules,
                                                                 @NotNull final ToolDefinition<I, O> definition) {
        return new ToolRun<>(modules, definition, List.of(), "test-project",
                new ToolCaller("Test person", "Test agent"), Services.none(), Map.of(), HeldElsewhere.NOWHERE);
    }

    /**
     * Returns the tool's checked declaration.
     *
     * @return the declaration
     */
    @NotNull
    public ToolDefinition<I, O> definition() {
        return this.definition;
    }

    /**
     * Returns a run that also sees these documents.
     *
     * @param documents the fixture documents, of the module's own types or of a module the tester reads
     *                  ({@link ModuleTester#reading(Class)})
     * @return the new run
     * @throws NullPointerException if {@code documents} or one of them is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ToolRun<I, O> documents(@NotNull final ProjectDocument<?>... documents) {
        final List<ProjectDocument<?>> more = new ArrayList<>(this.documents);
        for (final ProjectDocument<?> document : Objects.requireNonNull(documents, "documents")) {
            more.add(Objects.requireNonNull(document, "document"));
        }
        return new ToolRun<>(this.modules, this.definition, List.copyOf(more), this.project, this.caller,
                this.services, this.narrowing, this.held);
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
    public ToolRun<I, O> project(@NotNull final String project) {
        return new ToolRun<>(this.modules, this.definition, this.documents, Objects.requireNonNull(project, "project"),
                this.caller, this.services, this.narrowing, this.held);
    }

    /**
     * Returns a run with another caller.
     *
     * @param caller who calls
     * @return the new run
     * @throws NullPointerException if {@code caller} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ToolRun<I, O> caller(@NotNull final ToolCaller caller) {
        return new ToolRun<>(this.modules, this.definition, this.documents, this.project,
                Objects.requireNonNull(caller, "caller"), this.services, this.narrowing, this.held);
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
    public ToolRun<I, O> services(@NotNull final Services services) {
        return new ToolRun<>(this.modules, this.definition, this.documents, this.project, this.caller,
                Objects.requireNonNull(services, "services"), this.narrowing, this.held);
    }

    /**
     * Returns a run for a caller narrowed by one of the module's scopes: they may change only values of the scope
     * that touch the given values, and none that touch the scope as a whole. Narrowing by several scopes takes one
     * call per scope; naming a scope again replaces its values.
     *
     * <p>The tool runs as before, and {@link ToolRunResult#applied()} still shows what accepting the call stores;
     * {@link AppliedEdits#outOfScope()} lists the changed values the server's write guard refuses for this caller,
     * which makes the server store nothing of the call.
     *
     * @param scope  the scope, declared by the module that offers the tool
     * @param values the values the caller may change; none for a caller who may change no value of the scope
     * @return the new run
     * @throws NullPointerException     if an argument or a value is {@code null}
     * @throws IllegalArgumentException if the module declares no such scope
     */
    @NotNull
    @Contract("_, _ -> new")
    public ToolRun<I, O> narrowedTo(@NotNull final ScopeRef scope, @NotNull final String... values) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(values, "values");
        final ModuleDefinition own = this.modules.own();
        if (own.scopes().stream().noneMatch(declared -> declared.ref().equals(scope))) {
            throw new IllegalArgumentException("The module " + own.id() + " declares no scope " + scope
                    + "; declare it with module.scope(...)");
        }
        final Set<String> allowed = new TreeSet<>();
        for (final String value : values) {
            allowed.add(Objects.requireNonNull(value, "value"));
        }
        final Map<String, Set<String>> narrowed = new TreeMap<>(this.narrowing);
        narrowed.put(scope.id(), Collections.unmodifiableSet(allowed));
        return new ToolRun<>(this.modules, this.definition, this.documents, this.project, this.caller,
                this.services, Collections.unmodifiableMap(narrowed), this.held);
    }

    /**
     * Returns a run in which {@link ToolCall#elsewhere} answers a given place, whatever the tool or an action it runs
     * asks for, as if a document outside the fixtures held it: one in the trash, one in a folder the caller cannot
     * open, or one stored by somebody else while the call ran.
     *
     * @param held where it is held
     * @return the new run
     * @throws NullPointerException if {@code held} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ToolRun<I, O> elsewhere(@NotNull final HeldElsewhere held) {
        return new ToolRun<>(this.modules, this.definition, this.documents, this.project, this.caller,
                this.services, this.narrowing, Objects.requireNonNull(held, "held"));
    }

    /**
     * Calls the tool once, as the server does: the input travels through its JSON form, the tool runs, its output
     * must fit its schema, and its edits are applied to the fixtures.
     *
     * <p>The input is encoded and decoded again with the codec derived from its record, so the tool receives what it
     * would receive from an agent, and an input outside the {@link de.splatgames.parison.module.api.tool.ToolField}
     * bounds is refused before the tool runs, as a failure in the result.
     *
     * @param input the input, as the agent would send it
     * @return what the tool returned, and the fixtures after the host applied its edits
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError       if the tool throws anything but a {@link ToolFailure}, returns {@code null}, returns
     *                              an output that does not fit its schema, returns edits beyond its declared intent
     *                              or to documents of another module, or a fixture is not of one of the module's
     *                              types; the server refuses such a call
     */
    @NotNull
    public ToolRunResult<O> call(@NotNull final I input) {
        Objects.requireNonNull(input, "input");
        final String tool = this.definition.ref().id();
        final Map<DocumentRef, JsonNode> fixtures = this.encodedFixtures(tool);
        final DataResult<I> decoded = roundTrip(this.definition.ref().input(), input);
        if (decoded.isError()) {
            return new ToolRunResult<>(null, null, "The input does not fit the tool's schema: "
                    + decoded.error().orElse(""), List.of(), false, this.unchanged(fixtures));
        }
        final RecordedEdits edits = new RecordedEdits();
        final List<Placed> placed = new ArrayList<>();
        final ProjectDocuments readable = ProjectDocuments.of(this.documents);
        final Call<I> call = new Call<>(decoded.result().orElseThrow(), this.project, this.caller, readable,
                this.services, edits, this.modules, this.documents, new KitActions(this.modules, this.project,
                this.caller, readable, this.services, this.documents, () -> edits.edits().size(), placed, 0,
                this.definition.ref().module(), this.held), null, this.held);
        final ToolResult<O> result;
        try {
            result = this.definition.provider().call(call);
        } catch (final ToolFailure failure) {
            return new ToolRunResult<>(null, null, failure.getMessage(), List.of(), false, this.unchanged(fixtures));
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("The tool " + tool + " failed with " + error + "; the server would end the "
                    + "call as failed and report it against the module", error);
        }
        if (result == null) {
            throw new AssertionError("The tool " + tool + " returned null; return ToolResult.of(...)");
        }
        final List<Produced> produced = interleave(this.modules.own().id(), result.edits(), placed);
        if (this.definition.intent() == ToolIntent.READ && !result.edits().isEmpty()) {
            throw new AssertionError("The tool " + tool + " is declared ToolIntent.READ but returned "
                    + result.edits().size() + " edits; the server refuses such a call");
        }
        if (this.definition.intent() == ToolIntent.READ && !produced.isEmpty()) {
            throw new AssertionError("The tool " + tool + " is declared ToolIntent.READ but the actions it ran "
                    + "made " + produced.size() + " edits; the server refuses such a call");
        }
        if (result.output() != null) {
            final DataResult<O> output = roundTrip(this.definition.ref().output(), result.output());
            if (output.isError()) {
                throw new AssertionError("The output of tool " + tool + " does not fit its schema: "
                        + output.error().orElse("") + "; the server could not send it");
            }
        }
        final List<Edit> all = new ArrayList<>(produced.size());
        final Map<DocumentRef, ModuleId> sources = new HashMap<>();
        for (final Produced edit : produced) {
            this.checkEdit(tool, edit);
            all.add(edit.edit());
            final DocumentRef target = target(edit.edit());
            if (target != null) {
                sources.putIfAbsent(target, edit.module());
            }
        }
        return new ToolRunResult<>(result.output(), result.text(), null, List.copyOf(all), result.suggested(),
                this.apply(fixtures, all, sources));
    }

    /**
     * Checks an edit against the declaration, as the host does before it applies anything.
     *
     * @param tool     the tool's id, for messages
     * @param produced the edit, with the module whose tool or action made it
     * @throws AssertionError if the edit goes beyond the declared intent, or creates or changes a document of another
     *                        module than the one that made it
     */
    private void checkEdit(@NotNull final String tool, @NotNull final Produced produced) {
        final Edit edit = produced.edit();
        final ModuleId maker = produced.module();
        if (!this.definition.intent().includes(edit.intent())) {
            throw new AssertionError("The tool " + tool + " is declared ToolIntent." + this.definition.intent()
                    + " but returned an edit that needs ToolIntent." + edit.intent() + ": " + edit
                    + "; the server refuses such a call");
        }
        if (edit instanceof final Edit.DocumentEdit document && document.type() != null
                && !document.type().module().equals(maker)) {
            throw new AssertionError("The tool " + tool + " creates a document of type " + document.type().id()
                    + " of another module; a tool changes only its own module's documents");
        }
        final DocumentRef target = target(edit);
        if (target == null) {
            return;
        }
        for (final ProjectDocument<?> fixture : this.documents) {
            if (fixture.id().equals(target.id()) && !fixture.type().module().equals(maker)) {
                throw new AssertionError("The tool " + tool + " returned an edit to " + fixture.id() + ", a "
                        + fixture.type().id() + " of the module " + fixture.type().module() + ": a tool reads the "
                        + "documents of the modules its module depends on but changes only its own module's; the "
                        + "server refuses the whole call. Change it with that module's tools: " + edit);
            }
        }
    }

    /**
     * Returns the result of a call the host refuses before the tool or action runs: nothing is changed.
     *
     * @param failure the refusal people read
     * @return a failed result whose documents are the fixtures as they were
     */
    @NotNull
    ToolRunResult<O> refused(@NotNull final String failure) {
        return new ToolRunResult<>(null, null, failure, List.of(), false,
                this.unchanged(this.encodedFixtures(this.definition.ref().id())));
    }

    /**
     * Encodes the fixture documents as the server holds them.
     *
     * @param tool the tool's id, for messages
     * @return the fixtures as JSON by reference
     * @throws AssertionError if a fixture is not of a type of the module or of a module it reads, or does not encode
     */
    @NotNull
    private Map<DocumentRef, JsonNode> encodedFixtures(@NotNull final String tool) {
        final Map<DocumentRef, JsonNode> encoded = new LinkedHashMap<>();
        for (final ProjectDocument<?> fixture : this.documents) {
            encoded.put(DocumentRef.of(fixture.id()), this.encode(tool, fixture));
        }
        return encoded;
    }

    /**
     * Encodes one fixture with its type's codec.
     *
     * @param <T>     the Java type of the content
     * @param tool    the tool's id, for messages
     * @param fixture the fixture
     * @return its content as JSON
     * @throws AssertionError if the fixture is not of a type of the module or of a module it reads, or does not encode
     */
    @NotNull
    private <T> JsonNode encode(@NotNull final String tool, @NotNull final ProjectDocument<T> fixture) {
        final DocumentDefinition<T> type = this.modules.document(fixture.type()).orElseThrow(() -> new AssertionError(
                "The fixture " + fixture.id() + " is a " + fixture.type().id() + ", which " + this.modules.describe()
                        + " does not declare; the tool " + tool + " sees only its own module's documents and those "
                        + "of the modules its test reads with ModuleTester.reading(...)"));
        final DataResult<JsonNode> encoded = type.codec().encodeStart(JsonNodeOps.INSTANCE, fixture.content());
        return encoded.result().orElseThrow(() -> new AssertionError("The fixture " + fixture.id()
                + " does not encode: " + encoded.error().orElse("")));
    }

    /**
     * Applies edits to the fixtures with the server's applier.
     *
     * @param fixtures the fixtures as JSON
     * @param edits    the edits
     * @param sources  the module that made the first edit of each document, whose source the document's guard sees
     * @return the documents after the host applied the edits, all or nothing
     */
    @NotNull
    private AppliedEdits apply(@NotNull final Map<DocumentRef, JsonNode> fixtures, @NotNull final List<Edit> edits,
                               @NotNull final Map<DocumentRef, ModuleId> sources) {
        final Map<DocumentRef, DocumentType<?>> types = new HashMap<>();
        for (final ProjectDocument<?> fixture : this.documents) {
            types.put(DocumentRef.of(fixture.id()), fixture.type());
        }
        int creations = 0;
        for (final Edit edit : edits) {
            if (edit instanceof final Edit.DocumentEdit document && document.action().creates()
                    && document.type() != null) {
                creations++;
                types.putIfAbsent(document.document() != null ? document.document()
                        : JsonEditApplier.WHOLE.created(document, creations), document.type());
            }
        }
        final EditApplier.Applied applied = new JsonEditApplier(ModuleEditContext.of(this.modules.own(), types::get))
                .apply(fixtures, edits);
        final List<Edit> refused = new ArrayList<>();
        final List<Edit> already = new ArrayList<>();
        for (final EditApplier.Outcome outcome : applied.outcomes()) {
            if (outcome.kind() == EditApplier.Kind.REFUSED) {
                refused.add(outcome.edit());
            } else if (outcome.kind() == EditApplier.Kind.ALREADY) {
                already.add(outcome.edit());
            }
        }
        if (!refused.isEmpty()) {
            return new AppliedEdits(fixtures, List.of(), refused, already, this::codecOf, List.of(),
                    ScopeTouch.none(), List.of());
        }
        final List<String> guardRefusals = new ArrayList<>();
        for (final Map.Entry<DocumentRef, JsonNode> document : applied.documents().entrySet()) {
            final JsonNode before = fixtures.get(document.getKey());
            final DocumentType<?> type = types.get(document.getKey());
            // A creation is asked as a change from the type's initial content, as the host asks it.
            if (type != null && (before == null || !document.getValue().equals(before))) {
                final String sentence = this.modules.document(type)
                        .map(definition -> guardRefusal(definition, document.getKey(), before,
                                document.getValue(), EditSource.of(sources.getOrDefault(document.getKey(),
                                        this.modules.own().id())),
                                ProjectDocuments.of(this.documents)))
                        .orElse(null);
                if (sentence != null) {
                    guardRefusals.add(sentence);
                }
            }
        }
        if (!guardRefusals.isEmpty()) {
            return new AppliedEdits(fixtures, List.of(), edits, already, this::codecOf, List.of(),
                    ScopeTouch.none(), guardRefusals);
        }
        final List<DocumentRef> created = applied.documents().keySet().stream()
                .filter(ref -> !fixtures.containsKey(ref))
                .sorted(Comparator.comparing(DocumentRef::id))
                .toList();
        final List<DocumentPath> outOfScope = new ArrayList<>();
        ScopeTouch touched = ScopeTouch.none();
        for (final Map.Entry<DocumentRef, JsonNode> document : applied.documents().entrySet()) {
            final DocumentType<?> type = types.get(document.getKey());
            final JsonNode before = fixtures.get(document.getKey());
            if (type == null || document.getValue().equals(before)) {
                continue;
            }
            touched = touched.plus(this.guard(type, before, document.getValue(), outOfScope));
        }
        return new AppliedEdits(applied.documents(), created, List.of(), already, this::codecOf, outOfScope,
                touched, List.of());
    }

    /**
     * Judges the change of one document as the server's write guard does: each changed leaf (of the head, for a
     * document stored in parts) and each changed part is resolved by the module's scope resolver, and a touch the
     * caller's narrowing does not admit is out of scope.
     *
     * @param type       the document's type
     * @param before     its content before the call, or {@code null} for a created document
     * @param after      its content after the call
     * @param outOfScope receives the paths of the changes the guard refuses; a changed part as {@code /parts/<key>}
     * @return what the changes touch together
     */
    @NotNull
    private ScopeTouch guard(@NotNull final DocumentType<?> type,
                             @Nullable final JsonNode before,
                             @NotNull final JsonNode after,
                             @NotNull final List<DocumentPath> outOfScope) {
        final Optional<? extends DocumentDefinition<?>> definition = this.modules.document(type);
        final ScopeResolver resolver = definition.map(DocumentDefinition::scopes).orElse(null);
        if (resolver == null || !type.module().equals(this.modules.own().id())) {
            return ScopeTouch.none();
        }
        final ScopeRun<?> scopes = scopeRun(definition.get(), resolver, this.modules.own().scopes().stream()
                .map(declared -> declared.ref().id()).collect(Collectors.toUnmodifiableSet()));
        final Map<DocumentPath, ScopeTarget> targets = new LinkedHashMap<>();
        if (definition.get().storedInParts()) {
            final DocumentPath head = DocumentPath.ROOT.property(DocumentParts.HEAD);
            for (final DocumentPath leaf : GuardTargets.leaves(head, before == null ? null
                    : before.get(DocumentParts.HEAD), after.get(DocumentParts.HEAD))) {
                targets.put(leaf, new ScopeTarget.Leaf(leaf));
            }
            final JsonNode was = before == null ? null : before.get(DocumentParts.PARTS);
            final JsonNode is = after.get(DocumentParts.PARTS);
            final Set<String> keys = new TreeSet<>();
            for (final JsonNode parts : new JsonNode[] {was, is}) {
                if (parts != null) {
                    parts.properties().forEach(part -> keys.add(part.getKey()));
                }
            }
            for (final String key : keys) {
                if (!Objects.equals(was == null ? null : was.get(key), is == null ? null : is.get(key))) {
                    targets.put(DocumentPath.ROOT.property(DocumentParts.PARTS).property(key),
                            GuardTargets.part(key, null));
                }
            }
        } else {
            for (final DocumentPath leaf : GuardTargets.leaves(DocumentPath.ROOT, before, after)) {
                targets.put(leaf, new ScopeTarget.Leaf(leaf));
            }
        }
        ScopeTouch touched = ScopeTouch.none();
        for (final Map.Entry<DocumentPath, ScopeTarget> target : targets.entrySet()) {
            final ScopeTouch touch = scopes.resolve(target.getValue());
            touched = touched.plus(touch);
            if (!this.admits(touch)) {
                outOfScope.add(target.getKey());
            }
        }
        return touched;
    }

    /**
     * Asks a document type's edit guard about a change, as the host does before it stores one. A document the call
     * creates is judged as a change from the type's initial content, marked as a creation.
     *
     * @param <T>        the Java type of the content
     * @param definition the document type
     * @param document   the changed or created document
     * @param before     its content before the call, or {@code null} when the call creates it
     * @param after      its content after the call
     * @param source     the module whose tool or action produced the change
     * @param documents  the fixture documents as stored before the call
     * @return the guard's sentence, or {@code null} if the type has no guard or the guard lets the change pass
     * @throws AssertionError if a content does not decode
     */
    @Nullable
    private static <T> String guardRefusal(@NotNull final DocumentDefinition<T> definition,
                                           @NotNull final DocumentRef document,
                                           @Nullable final JsonNode before,
                                           @NotNull final JsonNode after,
                                           @NotNull final EditSource source,
                                           @NotNull final ProjectDocuments documents) {
        final Optional<ProjectGuard<T>> guard = definition.guard();
        if (guard.isEmpty()) {
            return null;
        }
        final T was = before == null ? definition.newContent() : definition.codec().parse(JsonNodeOps.INSTANCE,
                before).result().orElseThrow(() -> new AssertionError("The stored " + definition.type().id()
                + " does not decode"));
        final T is = definition.codec().parse(JsonNodeOps.INSTANCE, after).result().orElseThrow(() ->
                new AssertionError("The changed " + definition.type().id() + " does not decode"));
        return guard.get().refusal(new GuardedEdit<>(document, was, is, source, documents, before == null));
    }

    /**
     * Returns the test kit's run of a document type's scope resolver, which checks what it reports.
     *
     * @param <T>        the Java type of the content
     * @param definition the document type
     * @param resolver   its scope resolver
     * @param declared   the ids of the scopes the module declares
     * @return the run
     */
    @NotNull
    private static <T> ScopeRun<T> scopeRun(@NotNull final DocumentDefinition<T> definition,
                                            @NotNull final ScopeResolver resolver,
                                            @NotNull final Set<String> declared) {
        return new ScopeRun<>(definition, resolver, declared);
    }

    /**
     * Tells whether the caller's narrowing admits a touch, as the server's rule says: for each scope the caller is
     * narrowed by, the touch names only values it may change and does not touch the scope as a whole.
     *
     * @param touch the touch
     * @return {@code true} if the caller may make the change
     */
    private boolean admits(@NotNull final ScopeTouch touch) {
        for (final Map.Entry<String, Set<String>> narrowed : this.narrowing.entrySet()) {
            if (touch.whole().contains(narrowed.getKey())
                    || !narrowed.getValue().containsAll(touch.values().getOrDefault(narrowed.getKey(), Set.of()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the fixtures unchanged, for a call that stores nothing.
     *
     * @param fixtures the fixtures as JSON
     * @return the result
     */
    @NotNull
    private AppliedEdits unchanged(@NotNull final Map<DocumentRef, JsonNode> fixtures) {
        return new AppliedEdits(fixtures, List.of(), List.of(), List.of(), this::codecOf, List.of(),
                ScopeTouch.none(), List.of());
    }

    /**
     * Returns the codec of a document type of the module or of a module it reads.
     *
     * @param type the type
     * @return its codec, or {@code null} if none of those modules declares it
     */
    @Nullable
    private Codec<?> codecOf(@NotNull final DocumentType<?> type) {
        return this.modules.document(type).map(DocumentDefinition::codec).orElse(null);
    }

    /**
     * Sends a record through its JSON form with the codec derived from its type, as between the server and an agent.
     *
     * @param <R>   the record type
     * @param type  the record class
     * @param value the record
     * @return the record decoded again, or the error of encoding or decoding
     */
    @NotNull
    private static <R extends Record> DataResult<R> roundTrip(@NotNull final Class<R> type, @NotNull final R value) {
        final Codec<R> codec = RecordCodecs.exact(type);
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).flatMap(json -> codec.parse(JsonNodeOps.INSTANCE, json));
    }

    /**
     * Returns the tool and the number of fixture documents.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "ToolRun[" + this.definition.ref() + ", " + this.documents.size() + " documents]";
    }

    /**
     * Returns the document an edit targets.
     *
     * @param edit the edit
     * @return the document; {@code null} for a creation without a chosen id
     */
    @Nullable
    private static DocumentRef target(@NotNull final Edit edit) {
        return switch (edit) {
            case final Edit.PathEdit path -> path.document();
            case final Edit.ObjectEdit object -> object.document();
            case final Edit.CellEdit cell -> cell.document();
            case final Edit.DocumentEdit document -> document.document();
        };
    }

    /**
     * Puts the edits of nested actions in their place among a caller's own edits, as the server does.
     *
     * @param owner  the caller's module
     * @param own    the caller's own edits
     * @param placed the edits of the actions it ran, each with how many own edits came before
     * @return all edits in the order they were made, each with the module that made it
     */
    @NotNull
    static List<Produced> interleave(@NotNull final ModuleId owner, @NotNull final List<Edit> own,
                                             @NotNull final List<Placed> placed) {
        final List<Produced> all = new ArrayList<>(own.size());
        int next = 0;
        for (final Placed nested : placed) {
            final int until = Math.min(nested.after(), own.size());
            while (next < until) {
                all.add(new Produced(owner, own.get(next++)));
            }
            all.addAll(nested.edits());
        }
        while (next < own.size()) {
            all.add(new Produced(owner, own.get(next++)));
        }
        return all;
    }

    /**
     * An edit with the module whose tool or action made it.
     *
     * @param module the module
     * @param edit   the edit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Produced(@NotNull ModuleId module, @NotNull Edit edit) {
    }

    /**
     * The edits of one nested action, with how many of its caller's own edits were recorded when it returned.
     *
     * @param after the caller's own edits before these
     * @param edits the action's edits, its own nested ones in place
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Placed(int after, @NotNull List<Produced> edits) {
    }

    /**
     * Returns where the actions a tool call runs leave their edits, so that the runner of an action under test puts
     * the edits of its nested actions in place for the module that made them, as {@link KitActions} does.
     *
     * @param call the carrying tool call this class opened
     * @return the list the call's nested actions add their edits to
     * @throws IllegalStateException if the call was not opened by this class
     */
    @NotNull
    static List<Placed> placedOf(@NotNull final ToolCall<?> call) {
        if (call instanceof final Call<?> opened && opened.actions() instanceof final KitActions actions) {
            return actions.placed();
        }
        throw new IllegalStateException("The call " + call + " was not opened by the tester");
    }

    /**
     * The actions a tool, or an action it runs, may run in a test: its module's own and those of the modules the
     * test reads, against the same fixtures, as deep as {@link Actions#MAX_DEPTH} with the tool as the outermost
     * caller. Each action records its own edits; a refused action leaves none.
     *
     * @param modules   the module under test and the modules it reads
     * @param project   the project's id
     * @param caller    who calls
     * @param documents the fixture documents
     * @param services  the services of other modules
     * @param fixtures  the fixture documents, for heads and parts
     * @param own       counts the caller's own edits so far
     * @param placed    receives the edits of each action that returned
     * @param depth     how many callers run around the actions run here
     * @param module    the module whose tool or action runs the actions run here
     * @param held      where {@link ToolCall#elsewhere} finds what an action run here asks for
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record KitActions(@NotNull FixtureModules modules,
                              @NotNull String project,
                              @NotNull ToolCaller caller,
                              @NotNull ProjectDocuments documents,
                              @NotNull Services services,
                              @NotNull List<ProjectDocument<?>> fixtures,
                              @NotNull IntSupplier own,
                              @NotNull List<Placed> placed,
                              int depth,
                              @NotNull ModuleId module,
                              @NotNull HeldElsewhere held) implements Actions {

        /**
         * Runs an action of the module or of a module the test reads.
         *
         * @param <A>    the input record
         * @param <B>    the output record
         * @param action the action
         * @param input  the input
         * @return the output
         * @throws ActionFailure  if the action is out of reach or too deep, or refused
         * @throws AssertionError if the action breaks, returns nothing, does not fit its schema or changes more than
         *                        it declares, as the server would fail the call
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
                throw new AssertionError("The input of the action " + action.id() + " does not fit its schema: "
                        + decoded.error().orElse(""));
            }
            final RecordedEdits mine = new RecordedEdits();
            final List<Placed> inner = new ArrayList<>();
            final B output;
            try {
                output = definition.provider().run(new Call<>(decoded.result().orElseThrow(), this.project,
                        this.caller, this.documents, this.services, mine, this.modules, this.fixtures,
                        new KitActions(this.modules, this.project, this.caller, this.documents, this.services,
                                this.fixtures, () -> mine.edits().size(), inner, this.depth + 1, action.module(),
                                this.held),
                        this.module, this.held));
            } catch (final ActionFailure refused) {
                throw refused;
            } catch (final RuntimeException | LinkageError error) {
                throw new AssertionError("The action " + action.id() + " failed with " + error + "; the server "
                        + "would end the call as failed, store nothing and report it against the module", error);
            }
            if (output == null) {
                throw new AssertionError("The action " + action.id() + " returned null; return an output record");
            }
            for (final Edit edit : mine.edits()) {
                if (!definition.intent().includes(edit.intent())) {
                    throw new AssertionError("The action " + action.id() + " is declared ToolIntent."
                            + definition.intent() + " but made an edit that needs ToolIntent." + edit.intent()
                            + "; the server refuses such a call");
                }
            }
            this.placed.add(new Placed(this.own.getAsInt(), interleave(module.id(), mine.edits(), inner)));
            final DataResult<B> encoded = roundTrip(action.output(), output);
            if (encoded.isError()) {
                throw new AssertionError("The output of the action " + action.id() + " does not fit its schema: "
                        + encoded.error().orElse(""));
            }
            return encoded.result().orElseThrow();
        }

        /**
         * Finds the module that offers an action.
         *
         * @param action the action
         * @return the module under test or a module the test reads
         * @throws ActionFailure if it is neither
         */
        @NotNull
        private ModuleDefinition find(@NotNull final ActionRef<?, ?> action) throws ActionFailure {
            if (this.modules.own().id().equals(action.module())) {
                return this.modules.own();
            }
            return this.modules.read().stream().filter(candidate -> candidate.id().equals(action.module()))
                    .findFirst().orElseThrow(() -> new ActionFailure("The module " + this.modules.own().id()
                            + " may run actions of its own and of the modules it depends on, and " + action.module()
                            + " is neither; add it to the test with ModuleTester.reading(...) if it is a "
                            + "dependency."));
        }
    }

    /**
     * The call a tool or one of the actions it runs receives in a test.
     *
     * @param <I>       the input record
     * @param input     the input
     * @param project   the project's id
     * @param caller    who calls
     * @param documents the fixture documents
     * @param services  the services of other modules
     * @param edits     the call's edits
     * @param modules   the module that offers the tool and the modules it reads
     * @param fixtures  the fixture documents, for reading heads and parts
     * @param actions   the actions the tool or action may run
     * @param calling   the module whose tool or action runs this action, or {@code null} for the tool itself
     * @param held      where {@link #elsewhere} finds what the tool or action asks for
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Call<I extends Record>(@NotNull I input,
                                          @NotNull String project,
                                          @NotNull ToolCaller caller,
                                          @NotNull ProjectDocuments documents,
                                          @NotNull Services services,
                                          @NotNull ToolEdits edits,
                                          @NotNull FixtureModules modules,
                                          @NotNull List<ProjectDocument<?>> fixtures,
                                          @NotNull Actions actions,
                                          @Nullable ModuleId calling,
                                          @NotNull HeldElsewhere held) implements ActionCall<I> {

        /**
         * Tells where the test says the project holds what the tool or action asks for.
         *
         * @param <T>   the content type
         * @param type  a document type of the module's own
         * @param holds tells whether a document's complete content holds it; never called here
         * @return where the test says it is held
         */
        @NotNull
        @Override
        public <T> HeldElsewhere elsewhere(@NotNull final DocumentType<T> type,
                                           @NotNull final Predicate<? super T> holds) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(holds, "holds");
            return this.held;
        }

        /**
         * Returns the module whose tool or action runs this action.
         *
         * @return the module, or empty for the tool itself
         */
        @NotNull
        @Override
        public Optional<ModuleId> callingModule() {
            return Optional.ofNullable(this.calling);
        }

        /**
         * Tells what the test person may do with a document: change every fixture document.
         *
         * @param document the document
         * @return the fixture's module with change rights, or empty for a document that is no fixture
         * @throws NullPointerException if {@code document} is {@code null}
         */
        @NotNull
        @Override
        public Optional<DocumentRights> rights(@NotNull final DocumentRef document) {
            Objects.requireNonNull(document, "document");
            return this.fixtures.stream().filter(fixture -> fixture.id().equals(document.id())).findFirst()
                    .map(fixture -> DocumentRights.change(fixture.type().module()));
        }

        /**
         * Lists the fixture documents of one type of the module or of a module the run reads.
         *
         * @param type the document type
         * @return the documents ordered by name and then id; empty for a type of any other module
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        @Override
        public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
            return FixtureContent.listed(this.modules, this.fixtures, type);
        }

        /**
         * Splits the fixture with the document's id and returns its head.
         *
         * @param <H>      the Java type of the head
         * @param document the document
         * @param head     the class of the head
         * @return the head; empty if no fixture of a module the run reads has the id
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if the document is stored whole or its head is not of that class
         */
        @NotNull
        @Override
        public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
            return FixtureContent.head(this.modules, this.fixtures, document, head);
        }

        /**
         * Splits the fixture with the document's id and returns the parts of one kind and layer.
         *
         * @param <P>      the Java type of the kind's content
         * @param document the document
         * @param kind     the kind of the parts
         * @param layer    the layer
         * @return the parts by key; empty if no fixture of a module the run reads has the id
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if the document is not stored in parts or its type has no such kind
         */
        @NotNull
        @Override
        public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                               @NotNull final PartKind<P> kind,
                                               @NotNull final String layer) {
            return FixtureContent.parts(this.modules, this.fixtures, document, kind, layer);
        }
    }
}
