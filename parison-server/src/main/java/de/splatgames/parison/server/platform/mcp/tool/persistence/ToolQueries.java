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

package de.splatgames.parison.server.platform.mcp.tool.persistence;

import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the little the tool dispatcher needs to know about documents and projects: where a document lies, and what a
 * project is called.
 *
 * <p>The dispatcher asks where each document a tool's edits name lies, so it can check the edit against the
 * caller's access for that place before anything is written; it never reads content here. Whether the caller may see
 * the document at all is the access's question, not this class's: a document of another project is simply not found.
 * The repository is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ToolQueries {

    /**
     * The most ids one query names, so a call with many edits never builds an unbounded {@code IN} list.
     */
    private static final int BATCH = 200;

    /**
     * Runs the queries.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the repository.
     *
     * @param jdbc runs the queries
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public ToolQueries(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns where documents of one project lie.
     *
     * @param projectId the project
     * @param documents the documents
     * @return the place of every named document of the project, by id; a document that does not exist or lies in
     *         another project is absent
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<UUID, DocumentPlace> places(@NotNull final UUID projectId,
                                           @NotNull final Collection<UUID> documents) {
        Objects.requireNonNull(projectId, "projectId");
        final List<UUID> ids = List.copyOf(documents);
        final Map<UUID, DocumentPlace> found = new LinkedHashMap<>();
        for (int start = 0; start < ids.size(); start += BATCH) {
            final List<UUID> batch = ids.subList(start, Math.min(ids.size(), start + BATCH));
            this.jdbc.sql("SELECT id, module_id, type_name, folder_id FROM document "
                            + "WHERE project_id = :project AND id IN (:ids)")
                    .param("project", projectId)
                    .param("ids", batch)
                    .query((row, number) -> new DocumentPlace(projectId, row.getObject("id", UUID.class),
                            row.getString("module_id"), row.getString("type_name"),
                            row.getObject("folder_id", UUID.class)))
                    .list()
                    .forEach(place -> found.put(place.documentId(), place));
        }
        return Map.copyOf(found);
    }

    /**
     * Returns where documents of one project lay when they last went to the trash.
     *
     * <p>A document in the trash is no longer in the project's tree; its module, type and folder are those it had
     * when it was deleted, as its newest deletion kept them. A document deleted more than once has the place of its
     * newest deletion, the one an undo brings back. A document that lay in a folder the same deletion keeps has, as
     * its folder, the first folder above that the deletion does not keep: the folder it lay in comes back below that
     * one, so that is where rights are read.
     *
     * @param projectId the project
     * @param documents the documents
     * @return the place of every named document of the project that the trash holds, by id; a document the trash
     *         does not hold or that lay in another project is absent
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<UUID, DocumentPlace> trashedPlaces(@NotNull final UUID projectId,
                                                  @NotNull final Collection<UUID> documents) {
        Objects.requireNonNull(projectId, "projectId");
        final List<UUID> ids = List.copyOf(documents);
        final Map<UUID, DocumentPlace> found = new LinkedHashMap<>();
        final Map<UUID, UUID> deletions = new HashMap<>();
        for (int start = 0; start < ids.size(); start += BATCH) {
            final List<UUID> batch = ids.subList(start, Math.min(ids.size(), start + BATCH));
            this.jdbc.sql("SELECT d.id, d.module_id, d.type_name, d.folder_id, d.deletion_id FROM trashed_document d "
                            + "JOIN folder_deletion f ON f.id = d.deletion_id "
                            + "WHERE d.project_id = :project AND d.id IN (:ids) ORDER BY f.deleted_at DESC")
                    .param("project", projectId)
                    .param("ids", batch)
                    .query((row, number) -> {
                        final DocumentPlace place = new DocumentPlace(projectId, row.getObject("id", UUID.class),
                                row.getString("module_id"), row.getString("type_name"),
                                row.getObject("folder_id", UUID.class));
                        if (!found.containsKey(place.documentId())) {
                            found.put(place.documentId(), place);
                            deletions.put(place.documentId(), row.getObject("deletion_id", UUID.class));
                        }
                        return place;
                    })
                    .list();
        }
        // A document that lay in a folder its deletion keeps comes back with that folder, below the first folder the
        // deletion does not keep, so its rights are read there.
        final Map<UUID, Map<UUID, Optional<UUID>>> kept = new HashMap<>();
        found.replaceAll((id, place) -> {
            if (place.folderId() == null) {
                return place;
            }
            final Map<UUID, Optional<UUID>> folders = kept.computeIfAbsent(deletions.get(id), this::keptFolders);
            final UUID outside = FolderTrash.outside(folders, place.folderId());
            return Objects.equals(outside, place.folderId()) ? place : new DocumentPlace(place.projectId(),
                    place.documentId(), place.moduleId(), place.typeName(), outside);
        });
        return Map.copyOf(found);
    }

    /**
     * Returns the names of projects.
     *
     * @param projects the projects
     * @return the name of every named project that exists, by id
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<UUID, String> projectNames(@NotNull final Collection<UUID> projects) {
        final List<UUID> ids = List.copyOf(projects);
        final Map<UUID, String> found = new LinkedHashMap<>();
        for (int start = 0; start < ids.size(); start += BATCH) {
            final List<UUID> batch = ids.subList(start, Math.min(ids.size(), start + BATCH));
            this.jdbc.sql("SELECT id, name FROM project WHERE id IN (:ids)")
                    .param("ids", batch)
                    .query((row, number) -> Map.entry(row.getObject("id", UUID.class), row.getString("name")))
                    .list()
                    .forEach(entry -> found.put(entry.getKey(), entry.getValue()));
        }
        return Map.copyOf(found);
    }

    /**
     * Returns the names of objects of one layer of a parted document, as the index of object names holds them.
     *
     * <p>An object the index does not know, or knows without a name, is missing from the answer; the name is what a
     * person reads, never used to decide anything.
     *
     * @param documentId the document
     * @param kind       the object kind, such as {@code objects}
     * @param layer      the layer
     * @param ids        the objects' ids
     * @return the name of every named object found, by id
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<String, String> objectNames(@NotNull final UUID documentId,
                                           @NotNull final String kind,
                                           @NotNull final String layer,
                                           @NotNull final Collection<String> ids) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(layer, "layer");
        final List<String> wanted = List.copyOf(ids);
        final Map<String, String> found = new LinkedHashMap<>();
        for (int start = 0; start < wanted.size(); start += BATCH) {
            final List<String> batch = wanted.subList(start, Math.min(wanted.size(), start + BATCH));
            this.jdbc.sql("SELECT object_id, name, display_name FROM object_name WHERE document_id = :document "
                            + "AND kind = :kind AND layer = :layer AND object_id IN (:ids)")
                    .param("document", documentId)
                    .param("kind", kind)
                    .param("layer", layer)
                    .param("ids", batch)
                    .query((row, number) -> {
                        final String name = row.getString("name");
                        return Map.entry(row.getString("object_id"), name == null || name.isBlank()
                                ? Objects.requireNonNullElse(row.getString("display_name"), "") : name);
                    })
                    .list()
                    .stream().filter(entry -> !entry.getValue().isBlank())
                    .forEach(entry -> found.put(entry.getKey(), entry.getValue()));
        }
        return Map.copyOf(found);
    }

    /**
     * Returns the folders a deletion keeps, each with the folder it lay in.
     *
     * @param deletionId the deletion
     * @return the folder each kept folder lay in, empty for the top, by the kept folder's id
     */
    @NotNull
    private Map<UUID, Optional<UUID>> keptFolders(@NotNull final UUID deletionId) {
        final Map<UUID, Optional<UUID>> kept = new HashMap<>();
        this.jdbc.sql("SELECT id, parent_id FROM trashed_folder WHERE deletion_id = :deletion")
                .param("deletion", deletionId)
                .query((row, number) -> Map.entry(Objects.requireNonNull(row.getObject("id", UUID.class)),
                        Optional.ofNullable(row.getObject("parent_id", UUID.class))))
                .list()
                .forEach(entry -> kept.put(entry.getKey(), entry.getValue()));
        return kept;
    }
}
