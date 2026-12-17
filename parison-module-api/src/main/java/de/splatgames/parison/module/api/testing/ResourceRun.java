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
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceDefinition;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.internal.ResourceTemplates;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Lists and reads one of a module's kinds of resource in a test, on fixture documents, the way the server does.
 *
 * <p>{@link ModuleTester#resource(de.splatgames.parison.module.api.resource.ResourceRef)} returns a run for a declared
 * kind; each method returns a new run. Besides listing and reading, a run checks the two things the server relies on:
 * that every listed address can be read, and that a document the caller may no longer read is gone from the list and
 * from every read, even after the provider has seen it:
 * {@snippet lang=java id=testResource :
 * final ResourceRun csv = ModuleTester.of(GlossaryModule.class).resource(GlossaryApi.GLOSSARY_CSV)
 *         .documents(weapons, armor);
 * final ResourceContent content = csv.read(
 *         GlossaryApi.GLOSSARY_CSV.uri("test-project", Map.of("glossary", "g1")));
 * csv.assertListedReadable();
 * csv.assertForgets(armor);
 * }
 *
 * <h2>Defaults</h2>
 * The defaults are those of a {@link ToolRun}: the project {@code test-project}, the caller {@code Test person}
 * through {@code Test agent}, no documents and no services.
 *
 * <h2>Failures</h2>
 * A {@link ToolFailure} reaches the test, since it is the answer a client receives for a resource that does not exist.
 * Any other exception, a {@code null} result, and a listed address that is not one of these resources in the run's
 * project, fail the run with an {@link AssertionError}; the server leaves such an address out of every list.
 *
 * <p>Instances are immutable; reads run on the calling thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ResourceRun {

    /**
     * The resources' checked declaration.
     */
    @NotNull
    private final ResourceDefinition definition;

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
     * @param definition the resources' checked declaration
     * @param documents  the fixture documents
     */
    ResourceRun(@NotNull final FixtureModules modules,
                @NotNull final ResourceDefinition definition,
                @NotNull @Unmodifiable final List<ProjectDocument<?>> documents) {
        this(modules, definition, documents, "test-project", new ToolCaller("Test person", "Test agent"),
                Services.none());
    }

    /**
     * Creates a run.
     *
     * @param modules    the module the run belongs to and the modules it reads
     * @param definition the resources' checked declaration
     * @param documents  the fixture documents
     * @param project    the project's id
     * @param caller     who asks
     * @param services   the services of other modules
     */
    private ResourceRun(@NotNull final FixtureModules modules,
                        @NotNull final ResourceDefinition definition,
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
    public ResourceRun documents(@NotNull final ProjectDocument<?>... documents) {
        final List<ProjectDocument<?>> more = new ArrayList<>(this.documents);
        for (final ProjectDocument<?> document : Objects.requireNonNull(documents, "documents")) {
            more.add(Objects.requireNonNull(document, "document"));
        }
        return new ResourceRun(this.modules, this.definition, List.copyOf(more), this.project, this.caller,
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
    public ResourceRun project(@NotNull final String project) {
        return new ResourceRun(this.modules, this.definition, this.documents,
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
    public ResourceRun caller(@NotNull final ToolCaller caller) {
        return new ResourceRun(this.modules, this.definition, this.documents, this.project,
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
    public ResourceRun services(@NotNull final Services services) {
        return new ResourceRun(this.modules, this.definition, this.documents, this.project, this.caller,
                Objects.requireNonNull(services, "services"));
    }

    /**
     * Lists the resources.
     *
     * @return the resources the provider lists
     * @throws AssertionError if the provider throws or returns {@code null}, or lists an address that is not one of
     *                        these resources in the run's project
     */
    @NotNull
    @Unmodifiable
    public List<ResourceEntry> list() {
        final String id = this.definition.ref().id();
        final List<ResourceEntry> entries;
        try {
            entries = this.definition.provider().list(this.call());
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("Listing the resource " + id + " failed with " + error, error);
        }
        if (entries == null) {
            throw new AssertionError("Listing the resource " + id + " returned null");
        }
        for (final ResourceEntry entry : entries) {
            if (entry == null) {
                throw new AssertionError("Listing the resource " + id + " returned a null entry");
            }
            this.variables(entry.uri());
        }
        return List.copyOf(entries);
    }

    /**
     * Reads one resource by the values of its template's variables.
     *
     * @param variables the values of the template's variables by name
     * @return the content
     * @throws NullPointerException if {@code variables} is {@code null}
     * @throws ToolFailure          if the provider reports the resource missing
     * @throws AssertionError       if a variable of the template is missing, or the provider throws anything else or
     *                              returns {@code null}
     */
    @NotNull
    public ResourceContent read(@NotNull final Map<String, String> variables) throws ToolFailure {
        Objects.requireNonNull(variables, "variables");
        for (final String variable : this.definition.ref().variables()) {
            if (!variables.containsKey(variable)) {
                throw new AssertionError("The template " + this.definition.ref().uriTemplate() + " has the variable "
                        + variable + ", which the read does not give");
            }
        }
        final ResourceContent content;
        try {
            content = this.definition.provider().read(this.call(), Map.copyOf(variables));
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("Reading the resource " + this.definition.ref().id() + " failed with " + error,
                    error);
        }
        if (content == null) {
            throw new AssertionError("Reading the resource " + this.definition.ref().id() + " returned null");
        }
        return content;
    }

    /**
     * Reads one resource by its address, as a client asks for it.
     *
     * @param uri the address
     * @return the content
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws ToolFailure          if the provider reports the resource missing
     * @throws AssertionError       if the address is not one of these resources in the run's project, or the read
     *                              fails as {@link #read(Map)} describes
     */
    @NotNull
    public ResourceContent read(@NotNull final ResourceUri uri) throws ToolFailure {
        return this.read(this.variables(Objects.requireNonNull(uri, "uri")));
    }

    /**
     * Checks that every listed resource can be read.
     *
     * @throws AssertionError if listing fails, or a listed resource cannot be read; the message names each one
     */
    public void assertListedReadable() {
        final List<String> unreadable = new ArrayList<>();
        for (final ResourceEntry entry : this.list()) {
            try {
                this.read(entry.uri());
            } catch (final ToolFailure failure) {
                unreadable.add(entry.uri() + " (" + failure.getMessage() + ")");
            }
        }
        if (!unreadable.isEmpty()) {
            throw new AssertionError("The resource " + this.definition.ref().id() + " lists addresses it cannot read: "
                    + unreadable);
        }
    }

    /**
     * Checks that a document the caller may no longer read is gone: first lists and reads everything with the
     * document, then lists and reads again without it, as the server does once the caller loses access. The resources
     * that only the document gave must be left out of the list, and reading them must be a {@link ToolFailure}, as for
     * a resource that never existed; no listed address may still name the document's id as the value of a variable. A
     * provider that keeps what it read, in a cache for example, fails here.
     *
     * @param hidden one of the run's documents
     * @throws NullPointerException if {@code hidden} is {@code null}
     * @throws AssertionError       if {@code hidden} is not one of the run's documents, a read fails as
     *                              {@link #read(Map)} describes, or a resource of the hidden document is still listed
     *                              or readable without it
     */
    public void assertForgets(@NotNull final ProjectDocument<?> hidden) {
        Objects.requireNonNull(hidden, "hidden");
        if (!this.documents.contains(hidden)) {
            throw new AssertionError("The document " + hidden.id() + " is not one of the run's documents");
        }
        final Set<ResourceUri> before = new LinkedHashSet<>();
        for (final ResourceEntry entry : this.list()) {
            before.add(entry.uri());
            try {
                this.read(entry.uri());
            } catch (final ToolFailure ignored) {
                // A listed resource that cannot be read is assertListedReadable's to report.
            }
        }
        final List<ProjectDocument<?>> rest = new ArrayList<>(this.documents);
        rest.remove(hidden);
        final ResourceRun without = new ResourceRun(this.modules, this.definition, List.copyOf(rest), this.project,
                this.caller, this.services);
        final Set<ResourceUri> after = new LinkedHashSet<>();
        for (final ResourceEntry entry : without.list()) {
            after.add(entry.uri());
        }
        final List<String> leaks = new ArrayList<>();
        final Set<ResourceUri> suspects = new LinkedHashSet<>(before);
        suspects.removeAll(after);
        for (final ResourceUri uri : after) {
            if (without.variables(uri).containsValue(hidden.id())) {
                leaks.add(uri + " is still listed");
                suspects.add(uri);
            }
        }
        for (final ResourceUri uri : suspects) {
            try {
                final ResourceContent content = without.read(uri);
                leaks.add(uri + " still reads as " + content);
            } catch (final ToolFailure expected) {
                // As for a resource that never existed.
            }
        }
        if (!leaks.isEmpty()) {
            throw new AssertionError("The resource " + this.definition.ref().id() + " still shows document "
                    + hidden.id() + " after the caller lost access to it: " + leaks);
        }
    }

    /**
     * Returns the resources and the number of fixture documents.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "ResourceRun[" + this.definition.ref().id() + ", " + this.documents.size() + " documents]";
    }

    /**
     * Returns the values of the template's variables in an address of these resources.
     *
     * @param uri the address
     * @return the values by name
     * @throws AssertionError if the address is not one of these resources in the run's project
     */
    @NotNull
    private Map<String, String> variables(@NotNull final ResourceUri uri) {
        final String id = this.definition.ref().id();
        if (!uri.project().equals(this.project)) {
            throw new AssertionError("The resource " + id + " names " + uri + ", an address in another project than "
                    + this.project + "; build addresses with ref.uri(call.project(), ...)");
        }
        if (!uri.module().orElse("").equals(this.definition.ref().module().value())) {
            throw new AssertionError("The resource " + id + " names " + uri + ", which is not an address of module "
                    + this.definition.ref().module() + "; build addresses with ref.uri(call.project(), ...)");
        }
        return ResourceTemplates.match(this.definition.ref(), uri.modulePath().orElse(""))
                .orElseThrow(() -> new AssertionError("The resource " + id + " names " + uri + ", which does not match "
                        + "its template " + this.definition.ref().uriTemplate()
                        + "; build addresses with ref.uri(call.project(), ...)"));
    }

    /**
     * Returns the call the provider receives.
     *
     * @return the call
     * @throws AssertionError if a fixture is of a type the run does not read
     */
    @NotNull
    private ResourceCall call() {
        this.modules.requireReadable(this.documents, "the resource " + this.definition.ref().id());
        return new Call(this.project, this.caller, ProjectDocuments.of(this.documents), this.services, this.modules,
                this.documents);
    }

    /**
     * The call a resource provider receives in a test.
     *
     * @param project   the project's id
     * @param caller    who asks
     * @param documents the fixture documents
     * @param services  the services of other modules
     * @param modules   the module the resources belong to and the modules it reads
     * @param fixtures  the fixture documents, for listing and parts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Call(@NotNull String project,
                        @NotNull ToolCaller caller,
                        @NotNull ProjectDocuments documents,
                        @NotNull Services services,
                        @NotNull FixtureModules modules,
                        @NotNull List<ProjectDocument<?>> fixtures) implements ResourceCall {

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
