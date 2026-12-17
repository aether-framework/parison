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
package de.splatgames.parison.server.platform.modules.agent;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.action.HeldElsewhere;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.loading.ProjectServices;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Opens the calls through which module code serves an actor, on the server's projects and documents.
 *
 * <p>The documents of a call are those the person may read, narrowed by the actor's effective access, as
 * {@link CappedDocuments} describes; the services of other modules see the same narrowed documents of their own
 * module. The caller is named by the person's display name and the agent's name, never by account.
 *
 * <p>The service is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ModuleCallService implements ModuleCalls {

    /**
     * Logs failures of other modules' services and contributions inside a call.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ModuleCallService.class);

    /**
     * Parses the content of parts.
     */
    @NotNull
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The server's modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The definitions of the active modules.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Checks projects and the modules they use.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Lists and reads documents as a person may.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds documents of any module outside the trash, for the rights an action asks about.
     */
    @NotNull
    private final DocumentRepository stored;

    /**
     * Decides what an actor may do with a document.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Looks through documents the actor cannot read and those in the trash.
     */
    @NotNull
    private final HeldLookup held;

    /**
     * Creates the service.
     *
     * @param registry    the server's modules
     * @param definitions the definitions of the active modules
     * @param projects    checks projects and the modules they use
     * @param documents   lists and reads documents as a person may
     * @param stored      finds documents of any module outside the trash
     * @param guard       decides what an actor may do with a document
     * @param held        looks through documents the actor cannot read and those in the trash
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleCallService(@NotNull final ModuleRegistry registry,
                             @NotNull final ActiveDefinitions definitions,
                             @NotNull final ProjectService projects,
                             @NotNull final DocumentService documents,
                             @NotNull final DocumentRepository stored,
                             @NotNull final DocumentGuard guard,
                             @NotNull final HeldLookup held) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.stored = Objects.requireNonNull(stored, "stored");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.held = Objects.requireNonNull(held, "held");
    }

    /**
     * Returns the modules an actor may see in a project: enabled there, active on the server, and not
     * {@link ModuleAccess#NONE} for the actor.
     *
     * @param access    the actor's effective access to the project
     * @param actor     who acts
     * @param projectId the project
     * @return the modules in the order the project enabled them
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.parison.server.common.web.ApiException with status 404 if the project does not exist or
     *                                                              the person is no member
     */
    @NotNull
    @Unmodifiable
    @Override
    public Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                        @NotNull final Actor actor,
                                        @NotNull final UUID projectId) {
        Objects.requireNonNull(access, "access");
        final List<ProjectModuleEntity> enabled = this.projects.modules(Objects.requireNonNull(projectId, "projectId"),
                Objects.requireNonNull(actor, "actor").person());
        final Set<ModuleId> visible = new LinkedHashSet<>();
        for (final ProjectModuleEntity module : enabled) {
            final String id = module.moduleId();
            if (ModuleId.isValid(id) && this.definitions.find(id).isPresent()
                    && access.module(id) != ModuleAccess.NONE) {
                visible.add(ModuleId.of(id));
            }
        }
        return Collections.unmodifiableSet(visible);
    }

    /**
     * Opens a call to one module's code for an actor.
     *
     * @param access    the actor's effective access to the project, computed for this request
     * @param actor     who acts
     * @param projectId the project
     * @param module    the module whose code is called
     * @return the call, open on the calling thread until closed
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the actor may not see the module in the project
     * @throws de.splatgames.parison.server.common.web.ApiException with status 404 if the project does not exist or
     *                                                              the person is no member
     */
    @NotNull
    @Override
    public ModuleCall open(@NotNull final EffectiveAccess access,
                           @NotNull final Actor actor,
                           @NotNull final UUID projectId,
                           @NotNull final ModuleId module) {
        Objects.requireNonNull(module, "module");
        final Set<ModuleId> visible = this.visibleModules(access, actor, projectId);
        if (!visible.contains(module)) {
            throw new IllegalArgumentException("The module " + module + " is not available to "
                    + actor.person().displayName() + " in project " + projectId);
        }
        final UserEntity person = actor.person();
        final ModuleCall.Lifetime lifetime = new ModuleCall.Lifetime();
        final CappedDocuments all = new CappedDocuments(projectId, visible, access, this.definitions,
                new PersonDocuments(projectId, person, actor.agent() == null ? null : access), lifetime::isOpen);
        final Extensions extensions = this.registry.extensions(visible, failure -> LOG.warn(
                "A contribution failed in a call of module {} in project {}: {}", module, projectId,
                failure.message(), failure.cause()));
        final Services services = new ProjectServices(this.registry, visible, projectId.toString(),
                new ServiceCaller(person.id().toString(), module), all::only, extensions,
                failure -> LOG.warn("A service failed in a call of module {} in project {}: {}", module, projectId,
                        failure.message(), failure.cause()), lifetime::isOpen, this.held.bind(access, projectId));
        final ToolCaller caller = new ToolCaller(person.displayName(),
                actor.agent() == null ? null : actor.agent().name());
        return new ModuleCall(projectId, module, caller, all.only(readable(this.definitions, module, visible)),
                services, lifetime, document -> this.rights(access, projectId, document),
                new BoundLookup(this.held, access, projectId, module));
    }

    /**
     * Tells which module a document belongs to and whether an actor may change it, as the document services judge
     * reading and changing it.
     *
     * @param access    the actor's effective access to the project
     * @param projectId the project
     * @param document  the document
     * @return the rights; empty if the id names no document of the project outside the trash or the actor may not
     *         read it
     */
    @NotNull
    private Optional<DocumentRights> rights(@NotNull final EffectiveAccess access,
                                            @NotNull final UUID projectId,
                                            @NotNull final DocumentRef document) {
        final UUID id;
        try {
            id = UUID.fromString(document.id());
        } catch (final IllegalArgumentException notAnId) {
            return Optional.empty();
        }
        final Optional<DocumentEntity> found = this.stored.findByIdAndProjectId(id, projectId);
        if (found.isEmpty() || !ModuleId.isValid(found.get().moduleId())) {
            return Optional.empty();
        }
        final DocumentEntity entity = found.get();
        if (!access.folders().seesDocument(entity.folderId(), entity.id())
                || !this.guard.allows(access, DocumentGuard.place(entity), Action.READ)) {
            return Optional.empty();
        }
        final boolean change = access.folders().changes(entity.folderId())
                && this.guard.allows(access, DocumentGuard.place(entity), Action.CHANGE);
        return Optional.of(new DocumentRights(ModuleId.of(entity.moduleId()), change));
    }

    /**
     * Returns the modules whose documents a module's code reads: the module itself and the modules it depends on,
     * required or optional, that the actor may see in the project. It reads them and changes only its own.
     *
     * @param definitions the definitions of the active modules
     * @param module      the module whose code is called
     * @param visible     the modules the actor may see in the project
     * @return the modules
     */
    @NotNull
    static Set<ModuleId> readable(@NotNull final ActiveDefinitions definitions,
                                  @NotNull final ModuleId module,
                                  @NotNull final Set<ModuleId> visible) {
        final Set<ModuleId> readable = new HashSet<>();
        readable.add(module);
        definitions.find(module).ifPresent(definition -> definition.dependencies().forEach(dependency -> {
            if (visible.contains(dependency.module())) {
                readable.add(dependency.module());
            }
        }));
        return Set.copyOf(readable);
    }

    /**
     * Returns the documents a person may read in a project, as a call's documents read them before the actor's own
     * narrowing.
     *
     * @param projectId the project
     * @param person    the person
     * @return the source
     */
    @NotNull
    CappedDocuments.Source personDocuments(@NotNull final UUID projectId, @NotNull final UserEntity person) {
        return new PersonDocuments(projectId, person, null);
    }

    /**
     * The documents a person may read in a project, through the document service.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class PersonDocuments implements CappedDocuments.Source {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The person.
         */
        @NotNull
        private final UserEntity person;

        /**
         * The agent's access when an agent calls, which narrows the rows its person sees once more; {@code null}
         * when the person calls.
         */
        @Nullable
        private final EffectiveAccess agent;

        /**
         * Creates the source.
         *
         * @param projectId the project
         * @param person    the person
         * @param agent     the agent's access when an agent calls, or {@code null} when the person calls
         */
        PersonDocuments(@NotNull final UUID projectId,
                        @NotNull final UserEntity person,
                        @Nullable final EffectiveAccess agent) {
            this.projectId = projectId;
            this.person = person;
            this.agent = agent;
        }

        /**
         * Lists the documents the person sees, folder rules applied.
         *
         * @return the documents without content
         */
        @NotNull
        @Override
        public List<CappedDocuments.Stored> list() {
            return ModuleCallService.this.documents.list(this.projectId, this.person).stream()
                    .map(stored -> new CappedDocuments.Stored(stored.id(), stored.moduleId(), stored.typeName(),
                            stored.name(), stored.folderId())).toList();
        }

        /**
         * Finds one document the person sees, without listing the project.
         *
         * @param documentId the document
         * @return the document without its content, or empty if the person does not see it
         */
        @NotNull
        @Override
        public Optional<CappedDocuments.Stored> find(@NotNull final UUID documentId) {
            final DocumentEntity stored;
            try {
                stored = ModuleCallService.this.documents.read(this.projectId, documentId, this.person, true)
                        .document();
            } catch (final ApiException refused) {
                return Optional.empty();
            }
            return Optional.of(new CappedDocuments.Stored(stored.id(), stored.moduleId(), stored.typeName(),
                    stored.name(), stored.folderId()));
        }

        /**
         * Reads one document in the current data version, with the rows its reader sees: the person's, narrowed to
         * the agent's when an agent calls.
         *
         * @param documentId the document
         * @return the content
         */
        @NotNull
        @Override
        public JsonNode read(@NotNull final UUID documentId) {
            final DocumentContent read = ModuleCallService.this.documents.read(this.projectId, documentId,
                    this.person);
            return this.agent == null ? read.content()
                    : ModuleCallService.this.documents.shownTo(this.projectId, read, this.agent);
        }

        /**
         * Reads the head of a document stored in parts alone, in the current data version, without any part, so a
         * large map's head costs no more than an empty one's.
         *
         * @param documentId the document, stored in parts
         * @return the head
         */
        @NotNull
        @Override
        public JsonNode head(@NotNull final UUID documentId) {
            return PartedStorage.headOf(ModuleCallService.this.documents.read(this.projectId, documentId, this.person,
                    true).content());
        }

        /**
         * Reads the parts whose keys start with a prefix, page by page and within the read budget.
         *
         * @param documentId the document, stored in parts
         * @param prefix     the start of the keys
         * @return the parts as key and content, sorted by key
         */
        @NotNull
        @Override
        public List<Map.Entry<String, JsonNode>> parts(@NotNull final UUID documentId, @NotNull final String prefix) {
            final DocumentService service = ModuleCallService.this.documents;
            final List<String> keys = new ArrayList<>();
            final String end = prefix.substring(0, prefix.length() - 1) + "0";
            String after = prefix.substring(0, prefix.length() - 1);
            boolean more = true;
            while (more) {
                final PartedDocument.Index page = service.partIndex(this.projectId, documentId, after, null,
                        this.person);
                for (final PartedDocument.Part part : page.parts()) {
                    if (part.key().startsWith(prefix)) {
                        keys.add(part.key());
                    }
                }
                more = page.next() != null && page.next().compareTo(end) < 0;
                after = page.next();
            }
            final List<Map.Entry<String, JsonNode>> parts = new ArrayList<>();
            List<String> left = keys;
            while (!left.isEmpty()) {
                final List<String> asked = left.subList(0, Math.min(left.size(), PartedDocument.MAX_READ_KEYS));
                final PartedDocument.Read read = service.readParts(this.projectId, documentId, asked, false,
                        this.person);
                for (final PartedDocument.Part part : read.parts()) {
                    if (part.content() != null) {
                        parts.add(Map.entry(part.key(), MAPPER.readTree(part.content())));
                    }
                }
                final List<String> next = new ArrayList<>(read.omitted());
                next.addAll(left.subList(asked.size(), left.size()));
                if (next.size() >= left.size()) {
                    throw new IllegalStateException("The parts of document " + documentId + " do not fit one read");
                }
                left = next;
            }
            parts.sort(Map.Entry.comparingByKey());
            return List.copyOf(parts);
        }
    }

    /**
     * The lookup of one call, for its actor, project and called module.
     *
     * @param held      looks through the documents
     * @param access    the actor's effective access to the project
     * @param projectId the project
     * @param module    the module whose code is called
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BoundLookup(@NotNull HeldLookup held,
                               @NotNull EffectiveAccess access,
                               @NotNull UUID projectId,
                               @NotNull ModuleId module) implements ModuleCall.Lookup {

        /**
         * Looks through every document of a type.
         *
         * @param <T>   the content type
         * @param type  the type
         * @param holds the question
         * @return where it is held
         */
        @NotNull
        @Override
        public <T> HeldElsewhere find(@NotNull final DocumentType<T> type,
                                      @NotNull final Predicate<? super T> holds) {
            return this.held.find(this.access, this.projectId, this.module, type, holds);
        }
    }
}
