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

package de.splatgames.parison.server.content.folder.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Keeps what a folder deletion removed, so the deletion can be undone, in the {@code folder_deletion} and
 * {@code trashed_*} tables.
 *
 * <p>The rows are copied with SQL, column for column, before they are deleted, and copied back on an undo with their
 * ids, versions and history, so every reference to a restored document or folder still holds. The agent columns
 * travel with them: a restored row still names the agent that wrote it, and the deletion itself names the agent that
 * deleted for its person. A
 * {@code folder_deletion} row removes its copies when it is deleted. The callers run inside the transaction of the
 * deletion or the undo and flush the persistence context first, since these statements bypass it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class FolderTrash {

    /**
     * The columns of a folder row.
     */
    private static final String FOLDER_COLUMNS = "id, project_id, parent_id, name, name_key, view_restricted, "
            + "change_restricted, created_at, updated_at, updated_by, version, " + Attribution.COLUMNS;

    /**
     * The columns of a rule row.
     */
    private static final String RULE_COLUMNS = "id, folder_id, scope, principal_kind, principal_id";

    /**
     * The columns of a document row.
     */
    private static final String DOCUMENT_COLUMNS = "id, project_id, module_id, type_name, name, name_key, folder_id, "
            + "data_version, content, progress, work, created_at, updated_at, updated_by, version, head_revision, "
            + "save_id, save_version, head_save_id, " + Attribution.COLUMNS;

    /**
     * The columns of a part row of a document stored in parts.
     */
    private static final String PART_COLUMNS = "document_id, part_key, data_version, content, revision, content_hash, "
            + "content_bytes, save_id";

    /**
     * The columns of a stored state of a part, without the person, whose account may be gone when it comes back.
     */
    private static final String PART_STATE_COLUMNS = "id, document_id, part_key, revision, data_version, content, "
            + "changed_at, kind, time_window, stroke_id, " + Attribution.COLUMNS;

    /**
     * The columns of a row of the reference index.
     */
    private static final String REFERENCE_COLUMNS = "project_id, document_id, part_key, path, target_kind, target_id, "
            + "revision";

    /**
     * The columns of a row of the name index of objects.
     */
    private static final String OBJECT_NAME_COLUMNS = "document_id, part_key, object_id, kind, layer, x, y, name, "
            + "object_type, display_name, search_text";

    /**
     * Stands for no folder in {@link #restoreFolders(UUID, UUID, UUID, String, String)}, so every kept folder comes
     * back as it is in the trash; no folder has this id.
     */
    @NotNull
    private static final UUID NO_ROOT = new UUID(0L, 0L);

    /**
     * The columns of a content history row.
     */
    private static final String HISTORY_COLUMNS = "id, project_id, document_id, revision, data_version, path, "
            + "old_value, old_size, new_value, new_size, user_id, changed_at, kind, " + Attribution.COLUMNS
            + ", suggestion_id";

    /**
     * The columns of the stroke journal but the person, kept with the documents they belong to; the person is copied
     * apart, so an account deleted while the document was in the trash comes back as {@code null}.
     */
    private static final String STROKE_COLUMNS = "id, project_id, document_id, stroke, kind, target, cell_count, "
            + "min_x, min_y, max_x, max_y, revision, first_revision, started_at, changed_at, " + Attribution.COLUMNS
            + ", suggestion_id";

    /**
     * The columns of a comment but its people, kept with the documents they belong to; the people are copied apart, so
     * an account deleted while the document was in the trash comes back as {@code null}.
     */
    private static final String COMMENT_COLUMNS = "id, project_id, document_id, thread_id, body, anchor, images, "
            + "created_at, edited_at, deleted, resolved_at, resolved_connection, " + Attribution.COLUMNS;

    /**
     * The columns of a person's preferences of a document, kept with the document; a person deleted while the document
     * was in the trash is left out of the undo.
     */
    private static final String PREFERENCE_COLUMNS = "id, user_id, project_id, document_id, scope_key, namespace, "
            + "preferences, changes, updated_at, version";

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
    public FolderTrash(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Records a deletion, with the agent acting for its person if there is one.
     *
     * @param deletion the deletion
     */
    public void begin(@NotNull final Deletion deletion) {
        this.jdbc.update("insert into folder_deletion (id, project_id, folder_id, user_id, mode, deleted_at, "
                + Attribution.COLUMNS + ") values (:id, :project, :folder, :user, :mode, :at, " + Attribution.VALUES
                + ")", Attribution.forPerson(deletion.userId()).bind(new MapSqlParameterSource())
                .addValue("id", deletion.id()).addValue("project", deletion.projectId())
                .addValue("folder", deletion.folderId()).addValue("user", deletion.userId())
                .addValue("mode", deletion.mode()).addValue("at", time(deletion.deletedAt())));
    }

    /**
     * Copies a folder and its rules into the trash.
     *
     * @param deletion the deletion
     * @param folderId the folder
     * @param depth    its depth below the deleted folder: 0 for the deleted folder itself
     */
    public void keepFolder(@NotNull final UUID deletion, @NotNull final UUID folderId, final int depth) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("deletion", deletion)
                .addValue("folder", folderId).addValue("depth", depth);
        this.jdbc.update("insert into trashed_folder (deletion_id, " + FOLDER_COLUMNS + ", depth) select :deletion, "
                + FOLDER_COLUMNS + ", :depth from folder where id = :folder", parameters);
        this.jdbc.update("insert into trashed_folder_rule (deletion_id, " + RULE_COLUMNS + ") select :deletion, "
                + RULE_COLUMNS + " from folder_rule where folder_id = :folder", parameters);
    }

    /**
     * Copies documents into the trash with their content history, the parts and part states of documents stored in
     * parts, their rows in the reference index, which keep guarding the files they use while they are there, their
     * rows in the name index of objects, their comments, and each person's preferences of them.
     *
     * <p>The documents' rows are locked first, in id order, until the transaction ends. Whoever writes something that
     * belongs to a document, such as a comment or a person's preferences of it, locks its row too; so a write that
     * began before the copy is in the copy, and one that comes after it waits and finds the document gone. Without
     * the lock, a write committed between the copy and the deletion of the documents would be deleted with them and
     * be missing from the trash.
     *
     * @param deletion    the deletion
     * @param documentIds the documents
     */
    public void keepDocuments(@NotNull final UUID deletion, @NotNull final Collection<UUID> documentIds) {
        if (documentIds.isEmpty()) {
            return;
        }
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("deletion", deletion)
                .addValue("documents", documentIds);
        this.jdbc.queryForList("select id from document where id in (:documents) order by id for update", parameters,
                UUID.class);
        this.jdbc.update("insert into trashed_document (deletion_id, " + DOCUMENT_COLUMNS + ") select :deletion, "
                + DOCUMENT_COLUMNS + " from document where id in (:documents)", parameters);
        this.jdbc.update("insert into trashed_content_change (deletion_id, " + HISTORY_COLUMNS + ") select "
                + ":deletion, " + HISTORY_COLUMNS + " from content_change where document_id in (:documents)",
                parameters);
        this.jdbc.update("insert into trashed_document_part (deletion_id, " + PART_COLUMNS + ") select :deletion, "
                + PART_COLUMNS + " from document_part where document_id in (:documents)", parameters);
        this.jdbc.update("insert into trashed_document_part_revision (deletion_id, " + PART_STATE_COLUMNS
                + ", user_id) select :deletion, " + PART_STATE_COLUMNS + ", user_id from document_part_revision where "
                + "document_id in (:documents)", parameters);
        this.jdbc.update("insert into trashed_reference (deletion_id, " + REFERENCE_COLUMNS + ") select :deletion, "
                + REFERENCE_COLUMNS + " from reference where document_id in (:documents)", parameters);
        this.jdbc.update("insert into trashed_reference_indexed (deletion_id, document_id, mark) select :deletion, "
                + "document_id, mark from reference_indexed where document_id in (:documents)", parameters);
        this.jdbc.update("insert into trashed_document_stroke (deletion_id, " + STROKE_COLUMNS + ", user_id) select "
                + ":deletion, " + STROKE_COLUMNS + ", user_id from document_stroke where document_id in (:documents)",
                parameters);
        this.jdbc.update("insert into trashed_object_name (deletion_id, " + OBJECT_NAME_COLUMNS + ") select "
                + ":deletion, " + OBJECT_NAME_COLUMNS + " from object_name where document_id in (:documents)",
                parameters);
        this.jdbc.update("insert into trashed_object_name_indexed (deletion_id, document_id, mark) select :deletion, "
                + "document_id, mark from object_name_indexed where document_id in (:documents)", parameters);
        this.jdbc.update("insert into trashed_document_comment (deletion_id, " + COMMENT_COLUMNS + ", author_id, "
                + "resolved_by) select :deletion, " + COMMENT_COLUMNS + ", author_id, resolved_by from "
                + "document_comment where document_id in (:documents)", parameters);
        this.jdbc.update("insert into trashed_preference_set (deletion_id, " + PREFERENCE_COLUMNS + ") select "
                + ":deletion, " + PREFERENCE_COLUMNS + " from preference_set where document_id in (:documents)",
                parameters);
    }

    /**
     * Records that a deletion moved something to the parent folder.
     *
     * @param deletion   the deletion
     * @param subject    {@code FOLDER} or {@code DOCUMENT}
     * @param subjectId  what moved
     * @param formerName the name it had if it was renamed to avoid a clash, or {@code null}
     * @param givenName  the name it has where it moved, which the undo checks is still its name before it gives back
     *                   the former one
     */
    public void recordMove(@NotNull final UUID deletion,
                           @NotNull final String subject,
                           @NotNull final UUID subjectId,
                           @Nullable final String formerName,
                           @NotNull final String givenName) {
        this.jdbc.update("insert into trashed_move (deletion_id, subject, subject_id, former_name, given_name) values "
                + "(:deletion, :subject, :id, :former, :given)", new MapSqlParameterSource()
                .addValue("deletion", deletion).addValue("subject", subject).addValue("id", subjectId)
                .addValue("former", formerName).addValue("given", givenName));
    }

    /**
     * Finds a deletion of a project and locks its row until the transaction ends.
     *
     * <p>Undoing a deletion holds the lock while it brings everything back, so a pruning of old deletions in another
     * project's transaction waits for it, and never removes the trash, or releases the content of its files, while
     * the undo still reads it.
     *
     * @param id        the deletion id
     * @param projectId the project it must belong to
     * @return the deletion, or empty if there is none or it was pruned
     */
    @NotNull
    public Optional<Deletion> find(@NotNull final UUID id, @NotNull final UUID projectId) {
        return this.jdbc.query("select id, project_id, folder_id, user_id, mode, deleted_at from folder_deletion "
                + "where id = :id and project_id = :project for update",new MapSqlParameterSource().addValue("id", id)
                .addValue("project", projectId), (row, number) -> new Deletion(row.getObject(1, UUID.class),
                row.getObject(2, UUID.class), row.getObject(3, UUID.class), row.getObject(4, UUID.class),
                row.getString(5), row.getObject(6, OffsetDateTime.class).toInstant())).stream().findFirst();
    }

    /**
     * Returns how deep the folders a deletion keeps go.
     *
     * @param deletion the deletion
     * @return the deepest depth kept, or {@code -1} if none
     */
    public int deepest(@NotNull final UUID deletion) {
        final Integer deepest = this.jdbc.queryForObject("select max(depth) from trashed_folder where deletion_id = "
                + ":deletion", new MapSqlParameterSource("deletion", deletion), Integer.class);
        return deepest == null ? -1 : deepest;
    }

    /**
     * Copies the kept folders and their rules back, the deleted folder under a parent and name chosen now.
     *
     * @param deletion the deletion
     * @param root     the deleted folder
     * @param parent   the parent to restore it into, or {@code null} for the top of the project
     * @param name     the name to restore it with
     * @param nameKey  the key of {@code name}
     */
    public void restoreFolders(@NotNull final UUID deletion,
                               @NotNull final UUID root,
                               @Nullable final UUID parent,
                               @NotNull final String name,
                               @NotNull final String nameKey) {
        final int deepest = this.deepest(deletion);
        for (int depth = 0; depth <= deepest; depth++) {
            this.jdbc.update("insert into folder (" + FOLDER_COLUMNS + ") select id, project_id, case when id = :root "
                    + "then :parent else parent_id end, case when id = :root then :name else name end, case when id "
                    + "= :root then :nameKey else name_key end, view_restricted, change_restricted, created_at, "
                    + "updated_at, updated_by, version, " + Attribution.COLUMNS + " from trashed_folder where "
                    + "deletion_id = :deletion and depth = "
                    + ":depth", new MapSqlParameterSource().addValue("deletion", deletion).addValue("root", root)
                    .addValue("parent", parent).addValue("name", name).addValue("nameKey", nameKey)
                    .addValue("depth", depth));
        }
        this.jdbc.update("insert into folder_rule (" + RULE_COLUMNS + ") select " + RULE_COLUMNS + " from "
                + "trashed_folder_rule where deletion_id = :deletion", new MapSqlParameterSource("deletion", deletion));
    }

    /**
     * Copies the kept folders and their rules back as they are in the trash, for a deletion of a selection whose
     * folders were placed with {@link #placeFolder(UUID, UUID, UUID, String, String)} first.
     *
     * @param deletion the deletion
     */
    public void restoreFolders(@NotNull final UUID deletion) {
        this.restoreFolders(deletion, NO_ROOT, null, "", "");
    }

    /**
     * Counts the folders a deletion keeps, at every depth.
     *
     * @param deletion the deletion
     * @return how many folders it keeps
     */
    public int folderCount(@NotNull final UUID deletion) {
        final Integer count = this.jdbc.queryForObject("select count(*) from trashed_folder where deletion_id = "
                + ":deletion", new MapSqlParameterSource("deletion", deletion), Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * Counts what a deletion holds: the folders and documents it keeps, the files it keeps and the entries it moved
     * out of a deleted folder that its undo moves back.
     *
     * @param deletion the deletion
     * @return the counts
     */
    @NotNull
    public Size size(@NotNull final UUID deletion) {
        return Objects.requireNonNull(this.jdbc.queryForObject("select (select count(*) from trashed_folder where "
                + "deletion_id = :deletion), (select count(*) from trashed_document where deletion_id = :deletion), "
                + "(select count(*) from trashed_asset where deletion_id = :deletion), (select count(*) from "
                + "trashed_move where deletion_id = :deletion)", new MapSqlParameterSource("deletion", deletion),
                (row, number) -> new Size(row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4))), "size");
    }

    /**
     * Lists the folders a deletion keeps, at every depth, each with the folder it lay in.
     *
     * @param deletion the deletion
     * @return the folder each kept folder lay in, empty for the top, by the kept folder's id
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, Optional<UUID>> keptFolders(@NotNull final UUID deletion) {
        final Map<UUID, Optional<UUID>> kept = new LinkedHashMap<>();
        this.jdbc.query("select id, parent_id from trashed_folder where deletion_id = :deletion",
                new MapSqlParameterSource("deletion", deletion), row -> {
                    kept.put(Objects.requireNonNull(row.getObject(1, UUID.class)),
                            Optional.ofNullable(row.getObject(2, UUID.class)));
                });
        return Collections.unmodifiableMap(kept);
    }

    /**
     * Finds the first folder above a place that a deletion does not keep: where what lay in a kept folder comes back
     * as far as rights go, since the kept folders come back with it below that folder.
     *
     * @param kept   the folders the deletion keeps, from {@link #keptFolders(UUID)}
     * @param folder the folder something lay in, or {@code null} for the top
     * @return the place itself if the deletion does not keep it, else the folder its kept folders lay in, or
     *         {@code null} for the top
     */
    @Nullable
    public static UUID outside(@NotNull final Map<UUID, Optional<UUID>> kept, @Nullable final UUID folder) {
        UUID current = folder;
        int steps = 0;
        while (current != null && kept.containsKey(current) && steps++ <= kept.size()) {
            current = kept.get(current).orElse(null);
        }
        return current;
    }

    /**
     * Lists the folders a deletion of a selection took, without the folders below them.
     *
     * @param deletion the deletion
     * @return the folders at depth 0, with the folder each was in and its name, in id order
     */
    @NotNull
    @Unmodifiable
    public List<Loose> roots(@NotNull final UUID deletion) {
        return List.copyOf(this.jdbc.query("select id, parent_id, name from trashed_folder where deletion_id = "
                + ":deletion and depth = 0 order by id", new MapSqlParameterSource("deletion", deletion),
                (row, number) -> new Loose(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                        row.getString(3))));
    }

    /**
     * Lists the documents a deletion of a selection took on their own, not inside one of its folders.
     *
     * @param deletion the deletion
     * @return the documents, with the folder each was in and its name, in id order
     */
    @NotNull
    @Unmodifiable
    public List<Loose> looseDocuments(@NotNull final UUID deletion) {
        return List.copyOf(this.jdbc.query("select id, folder_id, name from trashed_document where deletion_id = "
                + ":deletion and (folder_id is null or folder_id not in (select id from trashed_folder where "
                + "deletion_id = :deletion)) order by id", new MapSqlParameterSource("deletion", deletion),
                (row, number) -> new Loose(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                        row.getString(3))));
    }

    /**
     * Chooses where a folder of a deletion comes back, and under which name, before it is restored.
     *
     * @param deletion the deletion
     * @param folderId the folder, one at depth 0
     * @param parent   the folder to restore it into, or {@code null} for the top
     * @param name     the name to restore it with
     * @param nameKey  the key of {@code name}
     */
    public void placeFolder(@NotNull final UUID deletion,
                            @NotNull final UUID folderId,
                            @Nullable final UUID parent,
                            @NotNull final String name,
                            @NotNull final String nameKey) {
        this.jdbc.update("update trashed_folder set parent_id = :parent, name = :name, name_key = :key where "
                + "deletion_id = :deletion and id = :id", new MapSqlParameterSource().addValue("deletion", deletion)
                .addValue("id", folderId).addValue("parent", parent).addValue("name", name).addValue("key", nameKey));
    }

    /**
     * Chooses where a document of a deletion comes back, and under which name, before it is restored.
     *
     * @param deletion   the deletion
     * @param documentId the document, one the deletion took on its own
     * @param folder     the folder to restore it into, or {@code null} for the top
     * @param name       the name to restore it with
     * @param nameKey    the key of {@code name}
     */
    public void placeDocument(@NotNull final UUID deletion,
                              @NotNull final UUID documentId,
                              @Nullable final UUID folder,
                              @NotNull final String name,
                              @NotNull final String nameKey) {
        this.jdbc.update("update trashed_document set folder_id = :folder, name = :name, name_key = :key where "
                + "deletion_id = :deletion and id = :id", new MapSqlParameterSource().addValue("deletion", deletion)
                .addValue("id", documentId).addValue("folder", folder).addValue("name", name)
                .addValue("key", nameKey));
    }

    /**
     * Copies the kept documents back into the folders they were in, with their history, parts, part states, rows in
     * the reference index and the name index of objects, comments, and each person's preferences of them.
     *
     * @param deletion the deletion
     * @return the ids of the restored documents
     */
    @NotNull
    @Unmodifiable
    public List<UUID> restoreDocuments(@NotNull final UUID deletion) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("deletion", deletion);
        final List<UUID> ids = this.jdbc.queryForList("select id from trashed_document where deletion_id = :deletion "
                + "order by id", parameters, UUID.class);
        this.jdbc.update("insert into document (" + DOCUMENT_COLUMNS + ") select " + DOCUMENT_COLUMNS + " from "
                + "trashed_document where deletion_id = :deletion", parameters);
        this.jdbc.update("insert into content_change (" + HISTORY_COLUMNS + ") select " + HISTORY_COLUMNS + " from "
                + "trashed_content_change where deletion_id = :deletion", parameters);
        this.jdbc.update("insert into document_part (" + PART_COLUMNS + ") select " + PART_COLUMNS + " from "
                + "trashed_document_part where deletion_id = :deletion", parameters);
        this.jdbc.update("insert into document_part_revision (" + PART_STATE_COLUMNS + ", user_id) select "
                + PART_STATE_COLUMNS + ", (select u.id from app_user u where u.id = t.user_id) from "
                + "trashed_document_part_revision t where t.deletion_id = :deletion", parameters);
        this.jdbc.update("insert into reference (" + REFERENCE_COLUMNS + ") select " + REFERENCE_COLUMNS + " from "
                + "trashed_reference where deletion_id = :deletion", parameters);
        this.jdbc.update("insert into reference_indexed (document_id, mark) select document_id, mark from "
                + "trashed_reference_indexed where deletion_id = :deletion", parameters);
        this.jdbc.update("insert into document_stroke (" + STROKE_COLUMNS + ", user_id) select " + STROKE_COLUMNS
                + ", (select u.id from app_user u where u.id = t.user_id) from trashed_document_stroke t where "
                + "t.deletion_id = :deletion", parameters);
        this.jdbc.update("insert into object_name (" + OBJECT_NAME_COLUMNS + ") select " + OBJECT_NAME_COLUMNS
                + " from trashed_object_name where deletion_id = :deletion", parameters);
        this.jdbc.update("insert into object_name_indexed (document_id, mark) select document_id, mark from "
                + "trashed_object_name_indexed where deletion_id = :deletion", parameters);
        this.jdbc.update("insert into document_comment (" + COMMENT_COLUMNS + ", author_id, resolved_by) select "
                + COMMENT_COLUMNS + ", (select u.id from app_user u where u.id = t.author_id), (select u.id from "
                + "app_user u where u.id = t.resolved_by) from trashed_document_comment t where t.deletion_id = "
                + ":deletion", parameters);
        this.jdbc.update("insert into preference_set (" + PREFERENCE_COLUMNS + ") select " + PREFERENCE_COLUMNS
                + " from trashed_preference_set t where t.deletion_id = :deletion and exists (select 1 from app_user u "
                + "where u.id = t.user_id)", parameters);
        return List.copyOf(ids);
    }

    /**
     * Lists what a deletion moved to the parent folder.
     *
     * @param deletion the deletion
     * @return the moves
     */
    @NotNull
    @Unmodifiable
    public List<Move> moves(@NotNull final UUID deletion) {
        return List.copyOf(this.jdbc.query("select subject, subject_id, former_name, given_name from trashed_move "
                + "where deletion_id = :deletion order by subject_id", new MapSqlParameterSource("deletion", deletion),
                (row, number) -> new Move(row.getString(1), row.getObject(2, UUID.class), row.getString(3),
                        row.getString(4))));
    }

    /**
     * Returns the kept name of the deleted folder and its former parent.
     *
     * @param deletion the deletion
     * @param root     the deleted folder
     * @return the name ({@code name}) and the parent ({@code parent_id}, possibly {@code null})
     */
    @NotNull
    public Map<String, Object> rootOf(@NotNull final UUID deletion, @NotNull final UUID root) {
        return this.jdbc.queryForMap("select name, parent_id from trashed_folder where deletion_id = :deletion and "
                + "id = :root", new MapSqlParameterSource().addValue("deletion", deletion).addValue("root", root));
    }

    /**
     * Lists the copies of folders a deletion keeps directly inside one of its folders under a name, so a rename
     * planned in that folder before it comes back is checked against what comes back with it.
     *
     * @param deletion the deletion
     * @param folderId the folder the deletion keeps
     * @param nameKey  the name's key
     * @return the copies, each with who saw it
     */
    @NotNull
    @Unmodifiable
    public List<Trashed> foldersNamed(@NotNull final UUID deletion,
                                      @NotNull final UUID folderId,
                                      @NotNull final String nameKey) {
        return List.copyOf(this.jdbc.query("select id, view_restricted from trashed_folder where deletion_id = "
                        + ":deletion and parent_id = :folder and name_key = :key", new MapSqlParameterSource(
                        "deletion", deletion).addValue("folder", folderId).addValue("key", nameKey),
                (row, number) -> new Trashed(folderId, row.getBoolean(2), this.viewers(deletion,
                        row.getObject(1, UUID.class)))));
    }

    /**
     * Tells whether a document or file a deletion keeps directly inside one of its folders has a name.
     *
     * @param deletion the deletion
     * @param folderId the folder the deletion keeps
     * @param nameKey  the name's key
     * @param except   the document the name is meant for, which does not count
     * @return {@code true} if a document or file other than {@code except} comes back there with that name
     */
    public boolean holdsName(@NotNull final UUID deletion,
                             @NotNull final UUID folderId,
                             @NotNull final String nameKey,
                             @NotNull final UUID except) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("deletion", deletion)
                .addValue("folder", folderId).addValue("key", nameKey).addValue("except", except);
        final Long found = this.jdbc.queryForObject("select (select count(*) from trashed_document where deletion_id "
                + "= :deletion and folder_id = :folder and name_key = :key and id <> :except) + (select count(*) from "
                + "trashed_asset where deletion_id = :deletion and folder_id = :folder and name_key = :key)",
                parameters, Long.class);
        return found != null && found > 0;
    }

    /**
     * Returns the latest copy a deletion keeps of a folder that no longer exists: where it was and who saw it.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @return the copy, or empty if no deletion that can still be undone keeps the folder
     */
    @NotNull
    public Optional<Trashed> trashed(@NotNull final UUID projectId, @NotNull final UUID folderId) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("project", projectId)
                .addValue("folder", folderId);
        return this.jdbc.query("select f.parent_id, f.view_restricted, f.deletion_id from trashed_folder f join "
                        + "folder_deletion d on d.id = f.deletion_id where f.project_id = :project and f.id = :folder "
                        + "order by d.deleted_at desc, d.id desc", parameters,
                (row, number) -> new Trashed(row.getObject(1, UUID.class), row.getBoolean(2),
                        this.viewers(row.getObject(3, UUID.class), folderId))).stream().findFirst();
    }

    /**
     * Lists who the kept copy of a folder names as its viewers.
     *
     * @param deletion the deletion that keeps the copy
     * @param folderId the folder
     * @return the ids of the people and teams
     */
    @NotNull
    @Unmodifiable
    private Set<UUID> viewers(@NotNull final UUID deletion, @NotNull final UUID folderId) {
        return Set.copyOf(this.jdbc.queryForList("select distinct principal_id from trashed_folder_rule where "
                + "deletion_id = :deletion and folder_id = :folder and scope = 'VIEW'", new MapSqlParameterSource(
                "deletion", deletion).addValue("folder", folderId), UUID.class));
    }

    /**
     * Returns which documents of a project are in the trash and not in the project.
     *
     * @param projectId   the project
     * @param documentIds the documents to look for
     * @return those a deletion keeps
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> keeps(@NotNull final UUID projectId, @NotNull final Collection<UUID> documentIds) {
        if (documentIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(this.jdbc.queryForList("select distinct t.id from trashed_document t where t.project_id = "
                + ":project and t.id in (:documents) and not exists (select 1 from document d where d.id = t.id)",
                new MapSqlParameterSource("project", projectId).addValue("documents", documentIds), UUID.class));
    }

    /**
     * Returns the newest deletion that keeps a folder, a document or a file of a project in the trash, the one whose
     * undo brings it back.
     *
     * @param projectId the project
     * @param entryId   the folder, document or file
     * @param kind      {@code folder}, {@code document} or {@code file}
     * @return the deletion's id, or empty if no deletion of the project keeps the entry
     * @throws IllegalArgumentException if {@code kind} is none of the three
     */
    @NotNull
    public Optional<UUID> newestHolding(@NotNull final UUID projectId,
                                        @NotNull final UUID entryId,
                                        @NotNull final String kind) {
        final String table = switch (kind) {
            case "folder" -> "trashed_folder";
            case "document" -> "trashed_document";
            case "file" -> "trashed_asset";
            default -> throw new IllegalArgumentException("No entry kind " + kind);
        };
        return this.jdbc.queryForList("select d.id from " + table + " t join folder_deletion d on d.id = "
                        + "t.deletion_id where d.project_id = :project and t.id = :entry order by d.deleted_at desc, "
                        + "d.id desc", new MapSqlParameterSource("project", projectId).addValue("entry", entryId),
                UUID.class).stream().findFirst();
    }

    /**
     * Lists every document a deletion keeps, those inside its folders as well, without their content.
     *
     * @param deletion the deletion
     * @return the documents, each with where it was
     */
    @NotNull
    @Unmodifiable
    public List<Kept> documentsKeptBy(@NotNull final UUID deletion) {
        return List.copyOf(this.jdbc.query("select id, module_id, type_name, folder_id, data_version from "
                        + "trashed_document where deletion_id = :deletion order by id",
                new MapSqlParameterSource("deletion", deletion), (row, number) -> new Kept(row.getObject(1,
                        UUID.class), row.getString(2), row.getString(3), row.getObject(4, UUID.class), row.getInt(5),
                        null, true)));
    }

    /**
     * Returns where a document in the trash was.
     *
     * @param projectId  the project
     * @param documentId the document
     * @return the latest copy without its content, or empty if no deletion keeps the document
     */
    @NotNull
    public Optional<Kept> document(@NotNull final UUID projectId, @NotNull final UUID documentId) {
        return this.jdbc.query("select t.id, t.module_id, t.type_name, t.folder_id, t.data_version from "
                        + "trashed_document t join folder_deletion d on d.id = t.deletion_id where t.project_id = "
                        + ":project and t.id = :document order by d.deleted_at desc, d.id desc",
                new MapSqlParameterSource("project", projectId).addValue("document", documentId),
                (row, number) -> new Kept(row.getObject(1, UUID.class), row.getString(2), row.getString(3),
                        row.getObject(4, UUID.class), row.getInt(5), null, true)).stream().findFirst();
    }

    /**
     * Returns every document of one type, those of the project and those deletions still keep, as one moment shows
     * them: a document that goes to the trash or comes back meanwhile is in the answer all the same.
     *
     * @param projectId the project
     * @param moduleId  the type's module
     * @param typeName  the type's name
     * @param since     only deletions after this time count
     * @return the documents with their stored content
     */
    @NotNull
    @Unmodifiable
    public List<Kept> documentsOf(@NotNull final UUID projectId,
                                  @NotNull final String moduleId,
                                  @NotNull final String typeName,
                                  @NotNull final Instant since) {
        return List.copyOf(this.jdbc.query("select id, module_id, type_name, folder_id, data_version, content, 0 from "
                        + "document where project_id = :project and module_id = :module and type_name = :type "
                        + "union all select t.id, t.module_id, t.type_name, t.folder_id, t.data_version, t.content, 1 "
                        + "from trashed_document t join folder_deletion d on d.id = t.deletion_id where "
                        + "t.project_id = :project and t.module_id = :module and t.type_name = :type and "
                        + "d.deleted_at > :since",
                new MapSqlParameterSource("project", projectId).addValue("module", moduleId)
                        .addValue("type", typeName).addValue("since", time(since)),
                (row, number) -> new Kept(row.getObject(1, UUID.class), row.getString(2), row.getString(3),
                        row.getObject(4, UUID.class), row.getInt(5), row.getString(6), row.getInt(7) == 1)));
    }

    /**
     * Removes a deletion and its copies.
     *
     * @param deletion the deletion
     */
    public void drop(@NotNull final UUID deletion) {
        this.jdbc.update("delete from folder_deletion where id = :id", new MapSqlParameterSource("id", deletion));
    }

    /**
     * Lists the documents that removing the deletions made before a time takes for good: those the deletions keep that
     * no longer exist and that no later deletion keeps.
     *
     * @param cutoff the time
     * @return the documents by project
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, List<UUID>> documentsPrunedBefore(@NotNull final Instant cutoff) {
        final Map<UUID, List<UUID>> pruned = new LinkedHashMap<>();
        this.jdbc.query("select distinct d.project_id, t.id from trashed_document t join folder_deletion d on "
                        + "d.id = t.deletion_id where d.deleted_at < :cutoff and not exists (select 1 from document x "
                        + "where x.id = t.id) and not exists (select 1 from trashed_document k join folder_deletion l "
                        + "on l.id = k.deletion_id where k.id = t.id and l.deleted_at >= :cutoff) order by "
                        + "d.project_id, t.id",
                new MapSqlParameterSource("cutoff", time(cutoff)), row -> {
                    pruned.computeIfAbsent(row.getObject(1, UUID.class), project -> new ArrayList<>())
                            .add(row.getObject(2, UUID.class));
                });
        final Map<UUID, List<UUID>> copy = new LinkedHashMap<>();
        pruned.forEach((project, documents) -> copy.put(project, List.copyOf(documents)));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Removes the deletions made before a time, which can no longer be undone.
     *
     * @param cutoff the time
     * @return how many deletions were removed
     */
    public int pruneBefore(@NotNull final Instant cutoff) {
        return this.jdbc.update("delete from folder_deletion where deleted_at < :cutoff",
                new MapSqlParameterSource("cutoff", time(cutoff)));
    }

    /**
     * Turns an instant into the value a {@code timestamp with time zone} column takes.
     *
     * @param instant the instant
     * @return the same instant in UTC
     */
    @NotNull
    private static OffsetDateTime time(@NotNull final Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /**
     * A folder deletion that can still be undone.
     *
     * @param id        the deletion id
     * @param projectId the project
     * @param folderId  the deleted folder, or {@code null} for a deletion of a selection
     * @param userId    who deleted it, or {@code null} if the account was removed
     * @param mode      {@code KEEP}, {@code EVERYTHING}, or {@code ENTRIES} for a selection
     * @param deletedAt when
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Deletion(@NotNull UUID id,
                           @NotNull UUID projectId,
                           @Nullable UUID folderId,
                           @Nullable UUID userId,
                           @NotNull String mode,
                           @NotNull Instant deletedAt) {
    }

    /**
     * The kept copy of a deleted folder, as far as it tells who saw what was in it.
     *
     * @param parentId       the folder it was in, or {@code null} for the top
     * @param viewRestricted whether only some people saw it
     * @param viewers        the ids of the people and teams its rules let see it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Trashed(@Nullable UUID parentId,
                          boolean viewRestricted,
                          @NotNull @Unmodifiable Set<UUID> viewers) {

        /**
         * Copies the viewers.
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Trashed {
            viewers = Set.copyOf(viewers);
        }
    }

    /**
     * A document with where it is, or was before it went to the trash.
     *
     * @param id          the document
     * @param moduleId    the module it belongs to
     * @param typeName    its type's name
     * @param folderId    its folder, or {@code null} for the top
     * @param dataVersion the data version its content is stored in
     * @param content     the stored content, or {@code null} if it was not asked for
     * @param trashed     whether this is a copy in the trash
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Kept(@NotNull UUID id,
                       @NotNull String moduleId,
                       @NotNull String typeName,
                       @Nullable UUID folderId,
                       int dataVersion,
                       @Nullable String content,
                       boolean trashed) {
    }

    /**
     * Something a deletion of a selection took: a folder with what was below it, or a document on its own.
     *
     * @param id    the folder or document
     * @param place the folder it was in, or {@code null} for the top
     * @param name  its name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Loose(@NotNull UUID id, @Nullable UUID place, @NotNull String name) {
    }

    /**
     * Something a deletion moved to the parent folder.
     *
     * @param subject    {@code FOLDER}, {@code DOCUMENT} or {@code FILE}
     * @param subjectId  what moved
     * @param formerName the name it had before it was renamed to avoid a clash, or {@code null} if it kept its name
     * @param givenName  the name it had where the deletion put it; {@code null} only in a row written without one,
     *                   which the column admits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Move(@NotNull String subject,
                       @NotNull UUID subjectId,
                       @Nullable String formerName,
                       @Nullable String givenName) {

        /**
         * Tells whether something still carries the name this deletion gave it, so that its undo may give back the
         * name from before.
         *
         * <p>A move without a given name has no name to compare. If it also has no former name, the deletion renamed
         * nothing and there is nothing to keep, so it counts as unchanged; if it has a former name, it counts as
         * renamed and its undo keeps the name the moved entry has now.
         *
         * @param current the name it carries now
         * @return {@code true} if it carries the given name
         * @throws NullPointerException if {@code current} is {@code null}
         */
        public boolean unchanged(@NotNull final String current) {
            Objects.requireNonNull(current, "current");
            // Without a given name nothing was renamed if there is no former name either; equals would say renamed.
            if (this.givenName == null) {
                return this.formerName == null;
            }
            return current.equals(this.givenName);
        }
    }

    /**
     * What a deletion holds.
     *
     * @param folders   the folders it keeps
     * @param documents the documents it keeps
     * @param files     the files it keeps
     * @param moves     the entries it moved out of a deleted folder
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Size(int folders, int documents, int files, int moves) {

        /**
         * Counts everything a deletion takes or its undo gives back.
         *
         * @return the sum of all counts
         */
        public int total() {
            return this.folders + this.documents + this.files + this.moves;
        }
    }
}
