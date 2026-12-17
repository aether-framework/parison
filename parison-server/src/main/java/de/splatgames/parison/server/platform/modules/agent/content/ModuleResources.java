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
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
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
 * Lists and reads the resources modules offer agents.
 *
 * <p>Resources are listed and read inside a {@link ModuleCall}, so a provider sees only what the actor may read. A
 * listed address must be one of the listing resource's own template in the call's project; others are left out and
 * logged against the module, so a provider cannot point a client at another project or another module's resources.
 * An address that matches none of a module's templates, or names a module the actor may not see, reads exactly as a
 * resource that does not exist.
 *
 * <p>The service is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ModuleResources {

    /**
     * Logs failures and strays of module code.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ModuleResources.class);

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
    public ModuleResources(@NotNull final ActiveDefinitions definitions, @NotNull final ModuleCalls calls) {
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.calls = Objects.requireNonNull(calls, "calls");
    }

    /**
     * Returns the message of a resource that does not exist, the same for one the caller may not read.
     *
     * @param uri the address asked for
     * @return the message
     */
    @NotNull
    public static String missing(@NotNull final ResourceUri uri) {
        return "There is no resource " + Objects.requireNonNull(uri, "uri");
    }

    /**
     * Lists the kinds of resource of some modules.
     *
     * @param modules the modules, such as those an actor may see in a project
     * @return the kinds of the active ones among them, sorted by name
     * @throws NullPointerException if {@code modules} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ModuleResource> declared(@NotNull final Collection<ModuleId> modules) {
        final Set<ModuleId> wanted = Set.copyOf(Objects.requireNonNull(modules, "modules"));
        final List<ModuleResource> resources = new ArrayList<>();
        for (final ModuleDefinition definition : this.definitions.active()) {
            if (wanted.contains(definition.id())) {
                definition.resources().forEach(resource -> resources.add(ModuleResource.of(resource)));
            }
        }
        resources.sort((one, other) -> one.name().compareTo(other.name()));
        return List.copyOf(resources);
    }

    /**
     * Lists the resources of every module an actor may see in a project, opening and closing a call per module.
     *
     * @param access    the actor's effective access to the project, computed for this request
     * @param actor     who asks
     * @param projectId the project
     * @return the resources, module by module in the project's order, each module's in its providers' order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ResourceEntry> list(@NotNull final EffectiveAccess access,
                                    @NotNull final Actor actor,
                                    @NotNull final UUID projectId) {
        final List<ResourceEntry> entries = new ArrayList<>();
        for (final ModuleId module : this.calls.visibleModules(access, actor, projectId)) {
            if (this.definitions.find(module).map(definition -> definition.resources().isEmpty()).orElse(true)) {
                continue;
            }
            try (ModuleCall call = this.calls.open(access, actor, projectId, module)) {
                entries.addAll(this.list(call));
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Lists the resources of the call's module.
     *
     * @param call the call
     * @return the resources whose addresses are their kind's own in the call's project, each once; a provider that
     *         fails lists nothing, which is logged against the module
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ResourceEntry> list(@NotNull final ModuleCall call) {
        Objects.requireNonNull(call, "call");
        final Optional<ModuleDefinition> module = this.definitions.find(call.module());
        if (module.isEmpty()) {
            return List.of();
        }
        final Set<ResourceUri> seen = new LinkedHashSet<>();
        final List<ResourceEntry> entries = new ArrayList<>();
        for (final ResourceDefinition resource : module.get().resources()) {
            final List<ResourceEntry> listed;
            try {
                listed = resource.provider().list(callOf(call));
            } catch (final RuntimeException | LinkageError error) {
                LOG.warn("Listing the resource {} failed and lists nothing", resource.ref().id(), error);
                continue;
            }
            if (listed == null) {
                LOG.warn("Listing the resource {} returned null and lists nothing", resource.ref().id());
                continue;
            }
            for (final ResourceEntry entry : listed) {
                if (entry == null || !own(call, resource, entry.uri())) {
                    LOG.warn("The resource {} listed {}, which is not one of its addresses in project {}; it is left "
                            + "out", resource.ref().id(), entry == null ? null : entry.uri(), call.project());
                } else if (seen.add(entry.uri())) {
                    entries.add(entry);
                }
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Reads a module's resource for an actor, opening and closing the call itself.
     *
     * @param access the actor's effective access to the address's project, computed for this request
     * @param actor  who asks
     * @param uri    the address, of a module's resource
     * @return the content
     * @throws NullPointerException if an argument is {@code null}
     * @throws ToolFailure          if there is no such resource the actor may read, with {@link #missing} for an
     *                              address no resource of a module the actor sees matches, or the provider's message
     * @throws ModuleCodeFailure    if the provider fails
     */
    @NotNull
    public ResourceContent read(@NotNull final EffectiveAccess access,
                                @NotNull final Actor actor,
                                @NotNull final ResourceUri uri) throws ToolFailure {
        Objects.requireNonNull(uri, "uri");
        final Optional<String> moduleText = uri.module();
        final UUID projectId;
        try {
            projectId = UUID.fromString(uri.project());
        } catch (final IllegalArgumentException exception) {
            throw new ToolFailure(missing(uri));
        }
        if (moduleText.isEmpty() || !ModuleId.isValid(moduleText.get())) {
            throw new ToolFailure(missing(uri));
        }
        final ModuleId module = ModuleId.of(moduleText.get());
        try {
            if (!this.calls.visibleModules(access, actor, projectId).contains(module)) {
                throw new ToolFailure(missing(uri));
            }
        } catch (final ApiException exception) {
            throw new ToolFailure(missing(uri));
        }
        try (ModuleCall call = this.calls.open(access, actor, projectId, module)) {
            return this.read(call, uri);
        }
    }

    /**
     * Reads one resource of the call's module.
     *
     * @param call the call, opened for the module the address names
     * @param uri  the address
     * @return the content
     * @throws NullPointerException if an argument is {@code null}
     * @throws ToolFailure          with {@link #missing} if the address is not of the call's project and module or
     *                              matches none of its templates, or with the provider's message if the provider
     *                              finds nothing
     * @throws ModuleCodeFailure    if the provider throws anything else or returns {@code null}
     */
    @NotNull
    public ResourceContent read(@NotNull final ModuleCall call, @NotNull final ResourceUri uri) throws ToolFailure {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(uri, "uri");
        if (!uri.project().equals(call.project()) || !uri.module().orElse("").equals(call.module().value())) {
            throw new ToolFailure(missing(uri));
        }
        final Optional<ModuleDefinition> module = this.definitions.find(call.module());
        if (module.isEmpty()) {
            throw new ToolFailure(missing(uri));
        }
        for (final ResourceDefinition resource : module.get().resources()) {
            final Optional<Map<String, String>> variables = ResourceTemplates.match(resource.ref(),
                    uri.modulePath().orElse(""));
            if (variables.isEmpty()) {
                continue;
            }
            final ResourceContent content;
            try {
                content = resource.provider().read(callOf(call), variables.get());
            } catch (final RuntimeException | LinkageError error) {
                throw failed(resource, "Reading the resource " + resource.ref().id() + " failed", error);
            }
            if (content == null) {
                throw failed(resource, "Reading the resource " + resource.ref().id() + " returned nothing", null);
            }
            return content;
        }
        throw new ToolFailure(missing(uri));
    }

    /**
     * Tells whether an address is one of a resource kind's own in the call's project.
     *
     * @param call     the call
     * @param resource the resource kind
     * @param uri      the address
     * @return {@code true} if the address names the call's project and module and matches the kind's template
     */
    private static boolean own(@NotNull final ModuleCall call,
                               @NotNull final ResourceDefinition resource,
                               @NotNull final ResourceUri uri) {
        return uri.project().equals(call.project())
                && uri.module().orElse("").equals(resource.ref().module().value())
                && ResourceTemplates.match(resource.ref(), uri.modulePath().orElse("")).isPresent();
    }

    /**
     * Returns the resource call of a module call.
     *
     * @param call the module call
     * @return the resource call
     */
    @NotNull
    private static ResourceCall callOf(@NotNull final ModuleCall call) {
        return new Call(call);
    }

    /**
     * Logs and returns the failure of a provider.
     *
     * @param resource the resource kind
     * @param message  what failed
     * @param cause    the exception, or {@code null}
     * @return the failure to throw
     */
    @NotNull
    private static ModuleCodeFailure failed(@NotNull final ResourceDefinition resource,
                                            @NotNull final String message,
                                            @Nullable final Throwable cause) {
        LOG.warn("{} (module {})", message, resource.ref().module(), cause);
        return new ModuleCodeFailure(resource.ref().module().value(), message, cause);
    }

    /**
     * The call a resource provider receives, answered by the module call it runs in.
     *
     * @param source the module call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Call(@NotNull ModuleCall source) implements ResourceCall {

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
