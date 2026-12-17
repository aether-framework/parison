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

package de.splatgames.parison.server.content.document.release.persistence;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.document.release.ContentDelta;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps what a deletion changed in the documents that stayed, in the {@code released_document} table, and reads
 * documents from the trash.
 *
 * <p>The rows go with their deletion, when it is undone or can no longer be.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ReleasedDocumentStore {

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public ReleasedDocumentStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Records what a deletion changed in a document that stayed. Nothing is recorded if the deletion has a record of
     * the document already.
     *
     * @param deletion the deletion
     * @param released the document and its changes
     */
    public void record(@NotNull final UUID deletion, @NotNull final Released released) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("deletion", deletion)
                .addValue("document", released.documentId());
        if (!this.jdbc.queryForList("select document_id from released_document where deletion_id = :deletion and "
                + "document_id = :document", parameters, UUID.class).isEmpty()) {
            return;
        }
        final ArrayNode changes = JsonNodeFactory.instance.arrayNode();
        for (final ContentDelta.Change change : released.changes()) {
            final ObjectNode written = changes.addObject().put("path", change.path().toString());
            if (change.before() != null) {
                written.set("before", change.before());
            }
            if (change.after() != null) {
                written.set("after", change.after());
            }
        }
        this.jdbc.update("insert into released_document (deletion_id, document_id, data_version, keeps_rows, changes) "
                + "values (:deletion, :document, :version, :rows, :changes)", parameters
                .addValue("version", released.dataVersion()).addValue("rows", released.keepsRows())
                .addValue("changes", JsonText.write(changes)));
    }

    /**
     * Lists what a deletion changed in documents that stayed.
     *
     * @param deletion the deletion
     * @return the documents with their changes, ordered by id
     */
    @NotNull
    @Unmodifiable
    public List<Released> of(@NotNull final UUID deletion) {
        return List.copyOf(this.jdbc.query("select document_id, data_version, keeps_rows, changes from "
                + "released_document where deletion_id = :deletion order by document_id", new MapSqlParameterSource(
                "deletion", deletion), (row, number) -> {
                    final List<ContentDelta.Change> changes = new ArrayList<>();
                    for (final JsonNode change : JsonText.read(row.getString(4))) {
                        changes.add(new ContentDelta.Change(DocumentPath.parse(change.get("path").stringValue()),
                                change.get("before"), change.get("after")));
                    }
                    return new Released(row.getObject(1, UUID.class), row.getInt(2), row.getBoolean(3), changes);
                }));
    }

    /**
     * Reads a document from the trash, as its latest deletion keeps it.
     *
     * @param projectId  the project
     * @param documentId the document
     * @return the document, or empty if no deletion that can still be undone keeps it
     */
    @NotNull
    public Optional<Trashed> trashed(@NotNull final UUID projectId, @NotNull final UUID documentId) {
        return this.jdbc.query("select t.deletion_id, t.module_id, t.type_name, t.data_version, t.content from "
                + "trashed_document t join folder_deletion d on d.id = t.deletion_id where t.project_id = :project and "
                + "t.id = :document order by d.deleted_at desc, d.id desc fetch first 1 rows only",
                new MapSqlParameterSource("project", projectId).addValue("document", documentId), (row, number) ->
                new Trashed(row.getObject(1, UUID.class), row.getString(2), row.getString(3), row.getInt(4),
                        row.getString(5))).stream().findFirst();
    }

    /**
     * A document that stayed, with what a deletion changed in it.
     *
     * @param documentId  the document
     * @param dataVersion the data version the changes are written in
     * @param keepsRows   whether the document keeps rows for others, and got copies of some
     * @param changes     the changes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Released(@NotNull UUID documentId,
                           int dataVersion,
                           boolean keepsRows,
                           @NotNull @Unmodifiable List<ContentDelta.Change> changes) {

        /**
         * Copies the list.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Released {
            Objects.requireNonNull(documentId, "documentId");
            changes = List.copyOf(changes);
        }
    }

    /**
     * A document in the trash.
     *
     * @param deletion    the deletion that keeps it
     * @param moduleId    its module
     * @param typeName    its type
     * @param dataVersion the data version of its content
     * @param content     its content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Trashed(@NotNull UUID deletion,
                          @NotNull String moduleId,
                          @NotNull String typeName,
                          int dataVersion,
                          @NotNull String content) {
    }
}
