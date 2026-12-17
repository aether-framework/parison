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

package de.splatgames.parison.server.content.asset.persistence;

import de.splatgames.parison.server.common.names.EntryNames;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Stores the files documents refer to before they exist, in the {@code pending_file} table: a reserved file id and the
 * place in the tree where the file is expected.
 *
 * <p>A place is the names of its folders and of the file, joined by {@code /}; it is found by its key, the same names
 * in {@link EntryNames#key(String)} form, so it matches a file whose name differs only as the tree's comparison of
 * names allows. A project has at most one reserved id per place. Every statement runs in the caller's transaction; the
 * store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class PendingFileStore {

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * The most folders a walk up from a folder passes, a guard against a cycle the tree never has.
     */
    private static final int MAX_DEPTH = 256;

    /**
     * Creates the store.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public PendingFileStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns the key of a place, as the table keeps it.
     *
     * @param names the names of the folders and of the file, from the top
     * @return the names' keys joined by {@code /}
     */
    @NotNull
    public static String keyOf(@NotNull final List<String> names) {
        final List<String> keys = new ArrayList<>(names.size());
        for (final String name : names) {
            keys.add(EntryNames.key(name));
        }
        return String.join("/", keys);
    }

    /**
     * Reserves an id for a place, or returns the id already reserved there.
     *
     * @param projectId the project
     * @param id        the id to reserve if the place has none; an id no file has
     * @param names     the names of the place's folders and of the file, from the top
     * @return the id reserved for the place
     */
    @NotNull
    public UUID reserve(@NotNull final UUID projectId, @NotNull final UUID id, @NotNull final List<String> names) {
        final String key = keyOf(names);
        final Optional<UUID> reserved = this.at(projectId, key);
        if (reserved.isPresent()) {
            return reserved.get();
        }
        this.jdbc.update("insert into pending_file (id, project_id, path, path_key) values (:id, :project, :path, "
                + ":key)", new MapSqlParameterSource().addValue("id", id).addValue("project", projectId)
                .addValue("path", String.join("/", names)).addValue("key", key));
        return id;
    }

    /**
     * Finds the id reserved for a place.
     *
     * @param projectId the project
     * @param key       the place's key, from {@link #keyOf(List)}
     * @return the id, or empty if the place has none
     */
    @NotNull
    public Optional<UUID> at(@NotNull final UUID projectId, @NotNull final String key) {
        return this.jdbc.query("select id from pending_file where project_id = :project and path_key = :key",
                new MapSqlParameterSource().addValue("project", projectId).addValue("key", key),
                (row, number) -> row.getObject(1, UUID.class)).stream().findFirst();
    }

    /**
     * Lists the reserved ids of a project.
     *
     * @param projectId the project
     * @return the reservations in id order
     */
    @NotNull
    @Unmodifiable
    public List<Pending> inProject(@NotNull final UUID projectId) {
        return List.copyOf(this.jdbc.query("select id, path, path_key from pending_file where project_id = :project "
                + "order by id", new MapSqlParameterSource("project", projectId), (row, number) -> new Pending(
                row.getObject(1, UUID.class), row.getString(2), row.getString(3))));
    }

    /**
     * Removes a reservation.
     *
     * @param id the reserved id
     * @return {@code true} if it was there
     */
    public boolean remove(@NotNull final UUID id) {
        return this.jdbc.update("delete from pending_file where id = :id", new MapSqlParameterSource("id", id)) == 1;
    }

    /**
     * Lists the reservations at places below a folder.
     *
     * @param projectId the project
     * @param names     the names of the folder and the folders above it, from the top; empty for the whole project
     * @return the reservations whose place lies below the folder, at any depth, in id order
     */
    @NotNull
    @Unmodifiable
    public List<Pending> below(@NotNull final UUID projectId, @NotNull final List<String> names) {
        if (names.isEmpty()) {
            return this.inProject(projectId);
        }
        final String prefix = keyOf(names) + "/";
        return List.copyOf(this.jdbc.query("select id, path, path_key from pending_file where project_id = :project "
                + "and left(path_key, :length) = :prefix order by id", new MapSqlParameterSource("project", projectId)
                .addValue("length", prefix.length()).addValue("prefix", prefix), (row, number) -> new Pending(
                row.getObject(1, UUID.class), row.getString(2), row.getString(3))));
    }

    /**
     * Returns the names of a folder and the folders above it.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @return the names from the top down to the folder; empty for the top, or if the folder is not the project's
     */
    @NotNull
    @Unmodifiable
    public List<String> folderNames(@NotNull final UUID projectId, @Nullable final UUID folderId) {
        final List<String> names = new ArrayList<>();
        UUID current = folderId;
        while (current != null && names.size() <= MAX_DEPTH) {
            final List<Map<String, Object>> found = this.jdbc.queryForList("select name, parent_id from folder where "
                    + "project_id = :project and id = :id", new MapSqlParameterSource("project", projectId)
                    .addValue("id", current));
            if (found.isEmpty()) {
                return List.of();
            }
            names.addFirst((String) found.getFirst().get("name"));
            current = (UUID) found.getFirst().get("parent_id");
        }
        return List.copyOf(names);
    }

    /**
     * Lists the folders of a place that exist, from the top down, stopping at the first that does not.
     *
     * @param projectId the project
     * @param key       the place's key, from {@link #keyOf(List)}
     * @return the ids of the folders above the place that exist in the tree, in order; empty if the first is missing
     *         or the place lies at the top
     */
    @NotNull
    @Unmodifiable
    public List<UUID> foldersAlong(@NotNull final UUID projectId, @NotNull final String key) {
        final String[] names = key.split("/", -1);
        final List<UUID> folders = new ArrayList<>();
        UUID folder = null;
        for (int index = 0; index < names.length - 1; index++) {
            final List<UUID> found = this.jdbc.query("select id from folder where project_id = :project and "
                    + (folder == null ? "parent_id is null" : "parent_id = :parent") + " and name_key = :key",
                    new MapSqlParameterSource("project", projectId).addValue("parent", folder)
                            .addValue("key", names[index]), (row, number) -> row.getObject(1, UUID.class));
            if (found.isEmpty()) {
                break;
            }
            folder = found.getFirst();
            folders.add(folder);
        }
        return List.copyOf(folders);
    }

    /**
     * Finds the file that lies at a place of the tree now.
     *
     * @param projectId the project
     * @param key       the place's key, from {@link #keyOf(List)}
     * @return the file's id, or empty if no file lies there
     */
    @NotNull
    public Optional<UUID> fileAt(@NotNull final UUID projectId, @NotNull final String key) {
        final String[] names = key.split("/", -1);
        final List<UUID> along = this.foldersAlong(projectId, key);
        if (along.size() != names.length - 1) {
            return Optional.empty();
        }
        final UUID folder = along.isEmpty() ? null : along.getLast();
        return this.jdbc.query("select id from asset where project_id = :project and " + (folder == null
                ? "folder_id is null" : "folder_id = :folder") + " and name_key = :key", new MapSqlParameterSource(
                "project", projectId).addValue("folder", folder).addValue("key", names[names.length - 1]),
                (row, number) -> row.getObject(1, UUID.class)).stream().findFirst();
    }

    /**
     * An id reserved for a place.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id   the reserved id
     * @param path the place's names joined by {@code /}
     * @param key  the place's key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pending(@NotNull UUID id, @NotNull String path, @NotNull String key) {
    }
}
