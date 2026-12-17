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

package de.splatgames.parison.server.identity.agent.grant;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a connection may reach in one project.
 *
 * <p>A module not listed in {@link #modules()} is not reached at all. Folders and documents narrow on top of the
 * modules: a document is reached when its module is, and it lies in a listed folder (or below one) or is listed
 * itself, or both lists are absent.
 *
 * @param projectId     the project's id, in canonical text form
 * @param folders       the ids of the folders reached, with everything below them; empty for every folder
 * @param documents     the ids of single documents reached; empty for every document the other limits allow
 * @param modules       what the connection may do per module, by module id
 * @param newWriteTools whether writing tools a module adds later are available at once; reading tools always are
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConnectionGrant
 */
public record ProjectGrant(@NotNull String projectId,
                           @NotNull Optional<List<String>> folders,
                           @NotNull Optional<List<String>> documents,
                           @NotNull @Unmodifiable Map<String, ModuleGrant> modules,
                           boolean newWriteTools) {

    /**
     * Validates the components and brings them into canonical form.
     *
     * @throws NullPointerException     if a component, an element, a key or a value is {@code null}
     * @throws IllegalArgumentException if an id is not a UUID in lower-case canonical form
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectGrant {
        GrantIds.id(projectId, "project");
        folders = Objects.requireNonNull(folders, "folders").map(ids -> GrantIds.ids(ids, "folder"));
        documents = Objects.requireNonNull(documents, "documents").map(ids -> GrantIds.ids(ids, "document"));
        final TreeMap<String, ModuleGrant> sorted = new TreeMap<>();
        Objects.requireNonNull(modules, "modules").forEach((module, grant) ->
                sorted.put(Objects.requireNonNull(module, "module"), Objects.requireNonNull(grant, "grant")));
        modules = Collections.unmodifiableMap(sorted);
    }

    /**
     * Returns the project's id.
     *
     * @return the id
     */
    @NotNull
    public UUID project() {
        return UUID.fromString(this.projectId);
    }

    /**
     * Returns the folders reached as ids.
     *
     * @return the folders, or empty for every folder
     */
    @NotNull
    public Optional<@Unmodifiable Set<UUID>> folderIds() {
        return this.folders.map(ProjectGrant::uuids);
    }

    /**
     * Returns the single documents reached as ids.
     *
     * @return the documents, or empty for every document the other limits allow
     */
    @NotNull
    public Optional<@Unmodifiable Set<UUID>> documentIds() {
        return this.documents.map(ProjectGrant::uuids);
    }

    /**
     * Reads canonical id texts.
     *
     * @param ids the texts
     * @return the ids in the same order
     */
    @NotNull
    private static Set<UUID> uuids(@NotNull final List<String> ids) {
        final Set<UUID> result = new LinkedHashSet<>();
        ids.forEach(id -> result.add(UUID.fromString(id)));
        return Collections.unmodifiableSet(result);
    }
}
