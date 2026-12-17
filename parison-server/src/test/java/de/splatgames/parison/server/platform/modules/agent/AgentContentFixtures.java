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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.notes.Notes;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Builds the pieces the tests of module calls, scopes, prompts and resources share: the shelf module's definition,
 * an effective access whose answers a test sets, documents held in memory, and calls opened on them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentContentFixtures {

    /**
     * The definitions of the fixture modules: only the shelf.
     */
    @NotNull
    public static final ActiveDefinitions DEFINITIONS = new Fixed(List.of(ModuleDefinition.of(new ShelfModule())));

    /**
     * Prevents instantiation; the class only has static members.
     */
    private AgentContentFixtures() {
    }

    /**
     * Encodes notes as the shelf module stores them.
     *
     * @param lines the lines
     * @return the stored content
     */
    @NotNull
    public static JsonNode content(@NotNull final String... lines) {
        return ModuleDefinition.of(new ShelfModule()).document(ShelfModule.NOTES).orElseThrow().codec()
                .encodeStart(JsonNodeOps.INSTANCE, new Notes(List.of(lines)))
                .getOrThrow(message -> new IllegalStateException("The notes cannot be encoded: " + message));
    }

    /**
     * Definitions that a test fixes.
     *
     * @param active the definitions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Fixed(@NotNull @Unmodifiable List<ModuleDefinition> active) implements ActiveDefinitions {

        /**
         * Copies the definitions.
         *
         * @throws NullPointerException if {@code active} or one of them is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fixed {
            active = List.copyOf(active);
        }
    }

    /**
     * An effective access whose answers a test sets: per module an access, and the documents the actor may read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Access implements EffectiveAccess {

        /**
         * The access per module; a module not named is {@link ModuleAccess#NONE}.
         */
        @NotNull
        private final Map<String, ModuleAccess> modules = new LinkedHashMap<>();

        /**
         * The documents the actor may read.
         */
        @NotNull
        private final Set<UUID> readable = new LinkedHashSet<>();

        /**
         * Every place asked about, in order.
         */
        @NotNull
        private final List<DocumentPlace> asked = new ArrayList<>();

        /**
         * Creates an access that allows nothing.
         */
        public Access() {
            // Allows nothing until a test says otherwise.
        }

        /**
         * Sets the access to a module.
         *
         * @param moduleId the module
         * @param access   the access
         * @return this access
         */
        @NotNull
        public Access module(@NotNull final ModuleId moduleId, @NotNull final ModuleAccess access) {
            this.modules.put(moduleId.value(), access);
            return this;
        }

        /**
         * Lets the actor read documents.
         *
         * @param documents the documents
         * @return this access
         */
        @NotNull
        public Access read(@NotNull final UUID... documents) {
            Collections.addAll(this.readable, documents);
            return this;
        }

        /**
         * Returns every place asked about.
         *
         * @return the places, in order
         */
        @NotNull
        public List<DocumentPlace> asked() {
            return List.copyOf(this.asked);
        }

        /**
         * Returns no role.
         *
         * @return empty
         */
        @NotNull
        @Override
        public Optional<ProjectRole> role() {
            return Optional.empty();
        }

        /**
         * Returns the access set for a module.
         *
         * @param moduleId the module's id
         * @return the access, {@link ModuleAccess#NONE} if none was set
         */
        @NotNull
        @Override
        public ModuleAccess module(@NotNull final String moduleId) {
            return this.modules.getOrDefault(moduleId, ModuleAccess.NONE);
        }

        /**
         * Allows reading the readable documents and nothing else.
         *
         * @param action the action
         * @param place  the document
         * @return {@code true} for a read of a readable document
         */
        @Override
        public boolean may(@NotNull final Action action, @NotNull final DocumentPlace place) {
            this.asked.add(place);
            return action == Action.READ && this.readable.contains(place.documentId())
                    && this.module(place.moduleId()) != ModuleAccess.NONE;
        }

        /**
         * Allows every touch.
         *
         * @param place the document
         * @param touch the touch
         * @return {@code true}
         */
        @Override
        public boolean mayTouch(@NotNull final DocumentPlace place, @NotNull final ScopeTouch touch) {
            return true;
        }

        /**
         * Refuses, since the tests never ask.
         *
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public FolderLens folders() {
            throw new UnsupportedOperationException("The fixture access has no folder lens");
        }

        /**
         * Returns no agent.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public AgentRef agent() {
            return null;
        }

        /**
         * Never asks for a suggestion.
         *
         * @param action the action
         * @param place  the document
         * @return {@code false}
         */
        @Override
        public boolean mustSuggest(@NotNull final Action action, @NotNull final DocumentPlace place) {
            return false;
        }
    }

    /**
     * Documents held in memory, as the person may read them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Memory implements CappedDocuments.Source {

        /**
         * The listed documents.
         */
        @NotNull
        private final List<CappedDocuments.Stored> listed = new ArrayList<>();

        /**
         * The contents by document.
         */
        @NotNull
        private final Map<UUID, JsonNode> contents = new LinkedHashMap<>();

        /**
         * The parts by document and key.
         */
        @NotNull
        private final Map<UUID, Map<String, JsonNode>> parts = new LinkedHashMap<>();

        /**
         * How often the documents were listed.
         */
        private int listings;

        /**
         * How often one document was looked up alone.
         */
        private int lookups;

        /**
         * The documents whose content was read, in order.
         */
        @NotNull
        private final List<UUID> reads = new ArrayList<>();

        /**
         * Creates an empty source.
         */
        public Memory() {
            // Filled by the test.
        }

        /**
         * Adds a document.
         *
         * @param id       the document
         * @param moduleId its module
         * @param typeName its type
         * @param name     its name
         * @param content  its content, or {@code null} for one that cannot be read
         * @return this source
         */
        @NotNull
        public Memory add(@NotNull final UUID id,
                          @NotNull final String moduleId,
                          @NotNull final String typeName,
                          @NotNull final String name,
                          @Nullable final JsonNode content) {
            this.listed.add(new CappedDocuments.Stored(id, moduleId, typeName, name, null));
            if (content != null) {
                this.contents.put(id, content);
            }
            return this;
        }

        /**
         * Adds a part to a document.
         *
         * @param id      the document
         * @param key     the part's key
         * @param content the part's content
         * @return this source
         */
        @NotNull
        public Memory part(@NotNull final UUID id, @NotNull final String key, @NotNull final JsonNode content) {
            this.parts.computeIfAbsent(id, document -> new TreeMap<>()).put(key, content);
            return this;
        }

        /**
         * Returns how often the documents were listed.
         *
         * @return the count
         */
        public int listings() {
            return this.listings;
        }

        /**
         * Returns how often one document was looked up alone, as the server's source does without listing.
         *
         * @return the count
         */
        public int lookups() {
            return this.lookups;
        }

        /**
         * Returns the documents whose content was read.
         *
         * @return the documents in the order of the reads
         */
        @NotNull
        public List<UUID> reads() {
            return List.copyOf(this.reads);
        }

        /**
         * Lists the documents.
         *
         * @return the documents
         */
        @NotNull
        @Override
        public List<CappedDocuments.Stored> list() {
            this.listings++;
            return List.copyOf(this.listed);
        }

        /**
         * Looks one document up without listing, as the server's source does.
         *
         * @param documentId the document
         * @return the document without its content, or empty if there is none
         */
        @NotNull
        @Override
        public Optional<CappedDocuments.Stored> find(@NotNull final UUID documentId) {
            this.lookups++;
            return this.listed.stream().filter(stored -> stored.id().equals(documentId)).findFirst();
        }

        /**
         * Reads a document.
         *
         * @param documentId the document
         * @return the content
         * @throws IllegalStateException for a document that cannot be read
         */
        @NotNull
        @Override
        public JsonNode read(@NotNull final UUID documentId) {
            this.reads.add(documentId);
            final JsonNode content = this.contents.get(documentId);
            if (content == null) {
                throw new IllegalStateException("The document " + documentId + " cannot be read");
            }
            return content;
        }

        /**
         * Reads the parts of a document whose keys start with a prefix.
         *
         * @param documentId the document
         * @param prefix     the start of the keys
         * @return the parts, sorted by key
         */
        @NotNull
        @Override
        public List<Map.Entry<String, JsonNode>> parts(@NotNull final UUID documentId, @NotNull final String prefix) {
            return this.parts.getOrDefault(documentId, Map.of()).entrySet().stream()
                    .filter(part -> part.getKey().startsWith(prefix)).map(part -> Map.entry(part.getKey(),
                            part.getValue())).toList();
        }
    }

    /**
     * Opens calls over documents in memory, for the modules a test enables.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Calls implements ModuleCalls {

        /**
         * The project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The modules enabled in the project.
         */
        @NotNull
        private final Set<ModuleId> enabled;

        /**
         * The documents.
         */
        @NotNull
        private final Memory memory;

        /**
         * Every call opened, to check that each was closed.
         */
        @NotNull
        private final List<ModuleCall> opened = new ArrayList<>();

        /**
         * Creates the calls.
         *
         * @param projectId the project
         * @param enabled   the modules enabled in the project
         * @param memory    the documents
         */
        public Calls(@NotNull final UUID projectId,
                     @NotNull final Set<ModuleId> enabled,
                     @NotNull final Memory memory) {
            this.projectId = projectId;
            this.enabled = Set.copyOf(enabled);
            this.memory = memory;
        }

        /**
         * Returns every call opened so far.
         *
         * @return the calls
         */
        @NotNull
        public List<ModuleCall> opened() {
            return List.copyOf(this.opened);
        }

        /**
         * Returns the enabled modules the access does not hide, as the server's calls do.
         *
         * @param access    the access
         * @param actor     who acts
         * @param projectId the project
         * @return the modules
         */
        @NotNull
        @Override
        public Set<ModuleId> visibleModules(@NotNull final EffectiveAccess access,
                                            @NotNull final Actor actor,
                                            @NotNull final UUID projectId) {
            if (!projectId.equals(this.projectId)) {
                return Set.of();
            }
            final Set<ModuleId> visible = new LinkedHashSet<>();
            for (final ModuleId module : this.enabled) {
                if (access.module(module.value()) != ModuleAccess.NONE && DEFINITIONS.find(module).isPresent()) {
                    visible.add(module);
                }
            }
            return visible;
        }

        /**
         * Opens a call as the server's calls do, over the documents in memory.
         *
         * @param access    the access
         * @param actor     who acts
         * @param projectId the project
         * @param module    the module
         * @return the call
         */
        @NotNull
        @Override
        public ModuleCall open(@NotNull final EffectiveAccess access,
                               @NotNull final Actor actor,
                               @NotNull final UUID projectId,
                               @NotNull final ModuleId module) {
            final Set<ModuleId> visible = this.visibleModules(access, actor, projectId);
            if (!visible.contains(module)) {
                throw new IllegalArgumentException("The module " + module + " is not available");
            }
            final ModuleCall.Lifetime lifetime = new ModuleCall.Lifetime();
            final CappedDocuments documents = new CappedDocuments(projectId, visible, access, DEFINITIONS,
                    this.memory, lifetime::isOpen);
            final ModuleCall call = new ModuleCall(projectId, module, new ToolCaller(actor.person().displayName(),
                    actor.agent() == null ? null : Objects.requireNonNull(actor.agent()).name()),
                    documents.only(module), Services.none(), lifetime);
            this.opened.add(call);
            return call;
        }
    }
}
