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

package de.splatgames.parison.server.content.document.rules.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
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
 * The rows of the unique keys of documents, table {@code document_key}.
 *
 * <p>Each row says that a document of a project holds a key in a key space under a name. A key space is the
 * document's type, {@code <module>:<type>}, or, for a key that several types of a module share, the first of the
 * group's types by name, so the group is one namespace. The table's unique constraint over project, space, name and
 * key is what keeps two documents from holding the same key when two saves race: the
 * second insert fails, and its transaction is rolled back. Rows have no foreign key to their document, so a document in
 * the trash keeps its keys reserved; {@link #holder(UUID, String, String, String)} reports where a holder is.
 *
 * <p>Every method runs in the caller's transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class KeyStore {

    /**
     * The JDBC access.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc the JDBC access
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public KeyStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns the keys a document holds.
     *
     * @param documentId the document
     * @return its keys, sorted by name and key
     */
    @NotNull
    @Unmodifiable
    public List<Key> of(@NotNull final UUID documentId) {
        return List.copyOf(this.jdbc.query("select document_type, key_name, key_value from document_key "
                        + "where document_id = :document order by document_type, key_name, key_value",
                new MapSqlParameterSource("document", documentId), (row, number) -> new Key(
                        row.getString("document_type"), row.getString("key_name"), row.getString("key_value"))));
    }

    /**
     * Returns who holds a key, if anyone does.
     *
     * @param projectId    the project
     * @param documentType the key space, {@code <module>:<type>}
     * @param name         the key's name
     * @param value        the key
     * @return the holder, with where it is; empty if no row holds the key
     */
    @NotNull
    public Optional<Holder> holder(@NotNull final UUID projectId,
                                   @NotNull final String documentType,
                                   @NotNull final String name,
                                   @NotNull final String value) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("project", projectId)
                .addValue("type", documentType).addValue("name", name).addValue("value", value);
        final List<Holder> found = this.jdbc.query("select k.document_id, d.name as live_name, d.module_id as "
                + "live_module, d.type_name as live_type, d.folder_id as live_folder, "
                + "(select t.name from trashed_document t where t.id = k.document_id order by t.deletion_id "
                + "fetch first 1 rows only) as trashed_name, "
                + "(select t.module_id from trashed_document t where t.id = k.document_id order by t.deletion_id "
                + "fetch first 1 rows only) as trashed_module, "
                + "(select t.type_name from trashed_document t where t.id = k.document_id order by t.deletion_id "
                + "fetch first 1 rows only) as trashed_type, "
                + "(select t.folder_id from trashed_document t where t.id = k.document_id order by t.deletion_id "
                + "fetch first 1 rows only) as trashed_folder "
                + "from document_key k left join document d on d.id = k.document_id "
                + "where k.project_id = :project and k.document_type = :type and k.key_name = :name "
                + "and k.key_value = :value", parameters, (row, number) -> {
                    final String live = row.getString("live_name");
                    final String trashed = row.getString("trashed_name");
                    if (live != null) {
                        return new Holder(row.getObject("document_id", UUID.class), live, Place.PROJECT,
                                row.getString("live_module"), row.getString("live_type"),
                                row.getObject("live_folder", UUID.class));
                    }
                    if (trashed != null) {
                        return new Holder(row.getObject("document_id", UUID.class), trashed, Place.TRASH,
                                row.getString("trashed_module"), row.getString("trashed_type"),
                                row.getObject("trashed_folder", UUID.class));
                    }
                    return new Holder(row.getObject("document_id", UUID.class), null, Place.GONE, null, null, null);
                });
        return found.stream().findFirst();
    }

    /**
     * Adds keys to a document.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param keys       the keys to add, each in its space, which no row holds yet
     * @throws org.springframework.dao.DataIntegrityViolationException if a concurrent transaction added one of them
     */
    public void add(@NotNull final UUID projectId,
                    @NotNull final UUID documentId,
                    @NotNull final Collection<Key> keys) {
        if (keys.isEmpty()) {
            return;
        }
        final List<MapSqlParameterSource> rows = new ArrayList<>();
        for (final Key key : keys) {
            rows.add(new MapSqlParameterSource("project", projectId).addValue("type", key.space())
                    .addValue("name", key.name()).addValue("value", key.value()).addValue("document", documentId));
        }
        this.jdbc.batchUpdate("insert into document_key (project_id, document_type, key_name, key_value, document_id) "
                + "values (:project, :type, :name, :value, :document)", rows.toArray(MapSqlParameterSource[]::new));
    }

    /**
     * Removes keys from a document.
     *
     * @param documentId the document
     * @param keys       the keys to remove
     */
    public void remove(@NotNull final UUID documentId, @NotNull final Collection<Key> keys) {
        if (keys.isEmpty()) {
            return;
        }
        final List<MapSqlParameterSource> rows = new ArrayList<>();
        for (final Key key : keys) {
            rows.add(new MapSqlParameterSource("document", documentId).addValue("type", key.space())
                    .addValue("name", key.name()).addValue("value", key.value()));
        }
        this.jdbc.batchUpdate("delete from document_key where document_id = :document and document_type = :type "
                + "and key_name = :name and key_value = :value", rows.toArray(MapSqlParameterSource[]::new));
    }

    /**
     * Removes a row whose document is gone for good, so its key is free again.
     *
     * <p>The row is removed only if its document is still neither in the project nor in the trash, so a concurrent
     * undo is never robbed of its key.
     *
     * @param projectId  the project
     * @param documentId the former holder
     * @param key        the key, in its space
     * @return whether the row was removed
     */
    public boolean release(@NotNull final UUID projectId,
                           @NotNull final UUID documentId,
                           @NotNull final Key key) {
        return this.jdbc.update("delete from document_key where project_id = :project and document_type = :type "
                + "and key_name = :name and key_value = :value and document_id = :document "
                + "and not exists (select 1 from document d where d.id = :document) "
                + "and not exists (select 1 from trashed_document t where t.id = :document)",
                new MapSqlParameterSource("project", projectId).addValue("type", key.space())
                        .addValue("name", key.name()).addValue("value", key.value())
                        .addValue("document", documentId)) > 0;
    }

    /**
     * Moves the rows of one unique key from one key space to another, where a key now shares a space with other
     * types. A row whose value the target space already holds stays where it is, so no row is lost and no value is
     * held twice in the target.
     *
     * @param from the space the rows are in
     * @param to   the space they belong in
     * @param name the key's name
     * @return the number of rows moved
     */
    public int move(@NotNull final String from, @NotNull final String to, @NotNull final String name) {
        return this.jdbc.update("update document_key set document_type = :to where document_type = :from "
                + "and key_name = :name and not exists (select 1 from document_key held "
                + "where held.project_id = document_key.project_id and held.document_type = :to "
                + "and held.key_name = document_key.key_name and held.key_value = document_key.key_value)",
                new MapSqlParameterSource("from", from).addValue("to", to).addValue("name", name));
    }

    /**
     * Counts the rows of one unique key in one key space.
     *
     * @param space the space
     * @param name  the key's name
     * @return the number of rows
     */
    public int count(@NotNull final String space, @NotNull final String name) {
        final Integer counted = this.jdbc.queryForObject("select count(*) from document_key "
                + "where document_type = :space and key_name = :name",
                new MapSqlParameterSource("space", space).addValue("name", name), Integer.class);
        return counted == null ? 0 : counted;
    }

    /**
     * A key a document holds.
     *
     * @param space the key space, {@code <module>:<type>}: the document's type, or the type that names the group of
     *              types sharing the key
     * @param name  the key's name
     * @param value the key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Key(@NotNull String space, @NotNull String name, @NotNull String value) implements Comparable<Key> {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Key {
            Objects.requireNonNull(space, "space");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
        }

        /**
         * Orders keys by space, then by name, then by key, so rows are always written in the same order and two saves
         * never wait on each other crosswise.
         *
         * @param other the other key
         * @return the order
         */
        @Override
        public int compareTo(@NotNull final Key other) {
            final int bySpace = this.space.compareTo(other.space);
            if (bySpace != 0) {
                return bySpace;
            }
            final int byName = this.name.compareTo(other.name);
            return byName != 0 ? byName : this.value.compareTo(other.value);
        }
    }

    /**
     * Where the holder of a key is.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Place {

        /**
         * In the project.
         */
        PROJECT,

        /**
         * In the trash, from which an undo can bring it back.
         */
        TRASH,

        /**
         * Gone for good: the trash was emptied; the key is free.
         */
        GONE
    }

    /**
     * The document that holds a key.
     *
     * <p>The module, the type and the folder say where the document sits, so a refusal can tell whether the writer
     * may read it before it names it.
     *
     * @param documentId the document
     * @param name       its name, or {@code null} if it is gone
     * @param place      where it is
     * @param moduleId   its module, or {@code null} if it is gone
     * @param typeName   its type, or {@code null} if it is gone
     * @param folderId   its folder, or {@code null} at the top of the project or if it is gone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Holder(@NotNull UUID documentId, @Nullable String name,
                         @NotNull Place place, @Nullable String moduleId, @Nullable String typeName,
                         @Nullable UUID folderId) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if the document or the place is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Holder {
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(place, "place");
        }
    }
}
