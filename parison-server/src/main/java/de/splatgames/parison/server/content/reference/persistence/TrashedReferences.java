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

package de.splatgames.parison.server.content.reference.persistence;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Reads the documents the trash keeps and replaces the reference rows of their content, for the start-up job that
 * indexes documents again after their modules changed what they find.
 *
 * <p>The trash keeps a copy of each deleted document's rows, so the uses of a target count while the document can be
 * restored. A copy made before its module found what it finds now misses rows; this store lets the job write them.
 * The rows of comments ({@value ReferenceStore#COMMENTS}) are the comments' own and are never touched.
 *
 * <p>Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class TrashedReferences {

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
    public TrashedReferences(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Lists every document the trash keeps, with what indexed its copy.
     *
     * @return the documents, ordered by project, deletion and id
     */
    @NotNull
    @Unmodifiable
    public List<Kept> indexed() {
        return List.copyOf(this.jdbc.query("select t.deletion_id, t.id, t.module_id, t.type_name, i.mark, "
                + "t.project_id from trashed_document t left join trashed_reference_indexed i on i.deletion_id = "
                + "t.deletion_id and i.document_id = t.id order by t.project_id, t.deletion_id, t.id",
                new MapSqlParameterSource(), (row, number) -> new Kept(row.getObject(1, UUID.class),
                        row.getObject(2, UUID.class), row.getString(3), row.getString(4), row.getString(5),
                        row.getObject(6, UUID.class))));
    }

    /**
     * Locks a deletion until the transaction ends, as an undo of it does, and reads one document it keeps.
     *
     * @param deletionId the deletion
     * @param documentId the document
     * @return the document's stored head or whole content, or empty if the deletion was undone or pruned meanwhile
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<Stored> lock(@NotNull final UUID deletionId, @NotNull final UUID documentId) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("deletion",
                Objects.requireNonNull(deletionId, "deletionId")).addValue("document",
                Objects.requireNonNull(documentId, "documentId"));
        if (this.jdbc.queryForList("select id from folder_deletion where id = :deletion for update", parameters,
                UUID.class).isEmpty()) {
            return Optional.empty();
        }
        return this.jdbc.query("select '', data_version, content from trashed_document where deletion_id = "
                + ":deletion and id = :document", parameters, (row, number) -> new Stored(row.getString(1),
                row.getInt(2), row.getString(3))).stream().findFirst();
    }

    /**
     * Reads a page of the parts of a document the trash keeps.
     *
     * @param deletionId the deletion
     * @param documentId the document
     * @param after      the part key the page starts after; the empty text for the first page
     * @param limit      how many parts a page holds at most
     * @return the parts, ordered by part key
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Stored> parts(@NotNull final UUID deletionId,
                              @NotNull final UUID documentId,
                              @NotNull final String after,
                              final int limit) {
        return List.copyOf(this.jdbc.query("select part_key, data_version, content from trashed_document_part where "
                + "deletion_id = :deletion and document_id = :document and part_key > :after order by part_key "
                + "fetch first " + limit + " rows only", new MapSqlParameterSource("deletion",
                Objects.requireNonNull(deletionId, "deletionId")).addValue("document",
                Objects.requireNonNull(documentId, "documentId")).addValue("after", Objects.requireNonNull(after,
                "after")), (row, number) -> new Stored(row.getString(1), row.getInt(2), row.getString(3))));
    }

    /**
     * Reads the rows of a kept document's content, without those of its comments.
     *
     * @param deletionId the deletion
     * @param documentId the document
     * @return the rows, ordered by part key and path
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ReferenceStore.Row> ofContent(@NotNull final UUID deletionId, @NotNull final UUID documentId) {
        return List.copyOf(this.jdbc.query("select part_key, path, target_kind, target_id, revision from "
                + "trashed_reference where deletion_id = :deletion and document_id = :document and part_key <> "
                + ":comments order by part_key, path", new MapSqlParameterSource("deletion",
                Objects.requireNonNull(deletionId, "deletionId")).addValue("document",
                Objects.requireNonNull(documentId, "documentId")).addValue("comments", ReferenceStore.COMMENTS),
                (row, number) -> new ReferenceStore.Row(row.getString(1), row.getString(2), row.getString(3),
                        row.getString(4), row.getObject(5, Integer.class))));
    }

    /**
     * Replaces the rows of a kept document's content and the mark of its copy; the rows of its comments stay.
     *
     * @param kept the document
     * @param rows its content's rows
     * @param mark what indexed them
     * @throws NullPointerException if an argument is {@code null}
     */
    public void replace(@NotNull final Kept kept, @NotNull final List<ReferenceStore.Row> rows,
                        @NotNull final String mark) {
        Objects.requireNonNull(rows, "rows");
        final MapSqlParameterSource parameters = new MapSqlParameterSource("deletion", kept.deletionId())
                .addValue("document", kept.documentId()).addValue("comments", ReferenceStore.COMMENTS)
                .addValue("mark", Objects.requireNonNull(mark, "mark"));
        this.jdbc.update("delete from trashed_reference where deletion_id = :deletion and document_id = :document "
                + "and part_key <> :comments", parameters);
        this.jdbc.batchUpdate("insert into trashed_reference (deletion_id, project_id, document_id, part_key, path, "
                + "target_kind, target_id, revision) values (:deletion, :project, :document, :part, :path, :kind, "
                + ":target, :revision)", rows.stream().map(row -> new MapSqlParameterSource()
                .addValue("deletion", kept.deletionId()).addValue("project", kept.projectId())
                .addValue("document", kept.documentId()).addValue("part", row.partKey()).addValue("path", row.path())
                .addValue("kind", row.kind()).addValue("target", row.target()).addValue("revision", row.revision()))
                .toArray(SqlParameterSource[]::new));
        if (this.jdbc.update("update trashed_reference_indexed set mark = :mark where deletion_id = :deletion and "
                + "document_id = :document", parameters) == 0) {
            this.jdbc.update("insert into trashed_reference_indexed (deletion_id, document_id, mark) values "
                    + "(:deletion, :document, :mark)", parameters);
        }
    }

    /**
     * A document the trash keeps, with what indexed its copy.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param deletionId the deletion that keeps it
     * @param documentId the document
     * @param moduleId   its module
     * @param typeName   its type
     * @param mark       the mark of its copy's index, or {@code null} if it has none
     * @param projectId  its project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Kept(@NotNull UUID deletionId,
                       @NotNull UUID documentId,
                       @NotNull String moduleId,
                       @NotNull String typeName,
                       @Nullable String mark,
                       @NotNull UUID projectId) {
    }

    /**
     * A piece of a kept document as stored: its whole content or head, or one of its parts.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param partKey     the part key; the empty text for the whole content or head
     * @param dataVersion the data version the piece is stored in
     * @param content     the stored JSON
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stored(@NotNull String partKey, int dataVersion, @NotNull String content) {
    }
}
