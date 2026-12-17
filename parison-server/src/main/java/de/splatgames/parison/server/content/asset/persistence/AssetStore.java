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

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.content.blob.service.BlobHash;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Stores the files of projects in the {@code asset} table, their revisions in {@code asset_revision}, and the files a
 * deletion took along in {@code trashed_asset}.
 *
 * <p>A file's row says where it is and which revision it shows; the revision says which stored content it holds. Rows
 * read for a listing carry the current revision's content description (hash, size, media type, image size), joined
 * from {@code blob}, so a listing is one query. The store works with SQL rather than entities so that the trash can
 * copy rows with one statement, as the folder trash does; every statement runs in the caller's transaction, and
 * callers that mix it with entity changes flush the persistence context first. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class AssetStore {

    /**
     * How many ids one statement of {@link #findAll} binds at most.
     */
    private static final int FIND_PIECE = 1000;

    /**
     * The columns of a file's row, as both {@code asset} and {@code trashed_asset} hold them.
     */
    private static final String COLUMNS = "id, project_id, folder_id, name, name_key, current_revision, revisions, "
            + "created_at, updated_at, updated_by, version, " + Attribution.COLUMNS;

    /**
     * The columns a listing reads: a file's row with its current revision's content.
     */
    private static final String LISTED = "a.id, a.project_id, a.folder_id, a.name, a.name_key, a.current_revision, "
            + "a.revisions, a.created_at, a.updated_at, a.updated_by, a.version, r.id, b.hash, b.byte_size, "
            + "b.media_type, b.width, b.height, b.frames, b.duration_ms";

    /**
     * Joins a file's current revision and its content; the table alias of the files is {@code a}.
     */
    private static final String CURRENT = " join asset_revision r on r.asset_id = a.id and r.number = "
            + "a.current_revision join blob b on b.hash = r.blob_hash";

    /**
     * The columns of a revision with its content.
     */
    private static final String REVISION = "r.id, r.asset_id, r.number, b.hash, b.byte_size, b.media_type, b.width, "
            + "b.height, b.frames, b.duration_ms, r.original_name, r.created_at, r.created_by";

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
    public AssetStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Lists every file of a project.
     *
     * @param projectId the project
     * @return the files in id order, which is creation order
     */
    @NotNull
    @Unmodifiable
    public List<Asset> inProject(@NotNull final UUID projectId) {
        return List.copyOf(this.jdbc.query("select " + LISTED + " from asset a" + CURRENT + " where a.project_id = "
                + ":project order by a.id", new MapSqlParameterSource("project", projectId), AssetStore::asset));
    }

    /**
     * Lists the files directly in some folders.
     *
     * @param folderIds the folders
     * @return the files in id order
     */
    @NotNull
    @Unmodifiable
    public List<Asset> inFolders(@NotNull final Collection<UUID> folderIds) {
        if (folderIds.isEmpty()) {
            return List.of();
        }
        return List.copyOf(this.jdbc.query("select " + LISTED + " from asset a" + CURRENT + " where a.folder_id in "
                + "(:folders) order by a.id", new MapSqlParameterSource("folders", folderIds), AssetStore::asset));
    }

    /**
     * Lists the files in one place of a project.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @return the files in id order
     */
    @NotNull
    @Unmodifiable
    public List<Asset> in(@NotNull final UUID projectId, @Nullable final UUID folderId) {
        if (folderId != null) {
            return this.inFolders(List.of(folderId));
        }
        return List.copyOf(this.jdbc.query("select " + LISTED + " from asset a" + CURRENT + " where a.project_id = "
                + ":project and a.folder_id is null order by a.id", new MapSqlParameterSource("project", projectId),
                AssetStore::asset));
    }

    /**
     * Finds a file of a project.
     *
     * @param projectId the project
     * @param id        the file
     * @return the file, or empty if the project has no such file
     */
    @NotNull
    public Optional<Asset> find(@NotNull final UUID projectId, @NotNull final UUID id) {
        return this.jdbc.query("select " + LISTED + " from asset a" + CURRENT + " where a.project_id = :project and "
                + "a.id = :id", new MapSqlParameterSource().addValue("project", projectId).addValue("id", id),
                AssetStore::asset).stream().findFirst();
    }

    /**
     * Finds files of a project by id.
     *
     * @param projectId the project
     * @param ids       the files
     * @return the files the project has, in id order
     */
    @NotNull
    @Unmodifiable
    public List<Asset> findAll(@NotNull final UUID projectId, @NotNull final Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        // PostgreSQL takes at most 65,535 parameters in one statement, so a long list is asked for in pieces.
        final List<UUID> sorted = new ArrayList<>(new TreeSet<>(ids));
        final List<Asset> found = new ArrayList<>();
        for (int start = 0; start < sorted.size(); start += FIND_PIECE) {
            found.addAll(this.jdbc.query("select " + LISTED + " from asset a" + CURRENT + " where a.project_id = "
                    + ":project and a.id in (:ids) order by a.id", new MapSqlParameterSource().addValue("project",
                    projectId).addValue("ids", sorted.subList(start, Math.min(sorted.size(), start + FIND_PIECE))),
                    AssetStore::asset));
        }
        return List.copyOf(found);
    }

    /**
     * Tells whether a place holds a file with a name key.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @param nameKey   the key
     * @param except    a file to leave out, or {@code null}
     * @return {@code true} if another file there has the key
     */
    public boolean exists(@NotNull final UUID projectId,
                          @Nullable final UUID folderId,
                          @NotNull final String nameKey,
                          @Nullable final UUID except) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("project", projectId)
                .addValue("folder", folderId).addValue("key", nameKey)
                .addValue("except", except == null ? new UUID(0L, 0L) : except);
        final Integer count = this.jdbc.queryForObject("select count(*) from asset where project_id = :project and "
                + (folderId == null ? "folder_id is null" : "folder_id = :folder") + " and name_key = :key and id <> "
                + ":except", parameters, Integer.class);
        return count != null && count > 0;
    }

    /**
     * Lists the revisions of a file.
     *
     * @param assetId the file
     * @return the revisions, newest first
     */
    @NotNull
    @Unmodifiable
    public List<Revision> revisions(@NotNull final UUID assetId) {
        return List.copyOf(this.jdbc.query("select " + REVISION + " from asset_revision r join blob b on b.hash = "
                + "r.blob_hash where r.asset_id = :asset order by r.number desc",
                new MapSqlParameterSource("asset", assetId), AssetStore::revision));
    }

    /**
     * Finds a revision of a file.
     *
     * @param assetId the file
     * @param number  the revision's number
     * @return the revision, or empty if the file has no such revision
     */
    @NotNull
    public Optional<Revision> revision(@NotNull final UUID assetId, final int number) {
        return this.jdbc.query("select " + REVISION + " from asset_revision r join blob b on b.hash = r.blob_hash "
                + "where r.asset_id = :asset and r.number = :number", new MapSqlParameterSource()
                .addValue("asset", assetId).addValue("number", number), AssetStore::revision).stream().findFirst();
    }

    /**
     * Stores a new file with its first revision.
     *
     * @param file     the file; its current revision and revision count are 1
     * @param revision the first revision, numbered 1
     */
    public void insert(@NotNull final Row file, @NotNull final NewRevision revision) {
        this.jdbc.update("insert into asset (" + COLUMNS + ") values (:id, :project, :folder, :name, :key, :current, "
                + ":revisions, :created, :updated, :by, :version, " + Attribution.VALUES + ")",
                Attribution.forPerson(file.updatedBy()).bind(new MapSqlParameterSource())
                .addValue("id", file.id()).addValue("project", file.projectId()).addValue("folder", file.folderId())
                .addValue("name", file.name()).addValue("key", file.nameKey())
                .addValue("current", file.currentRevision()).addValue("revisions", file.revisions())
                .addValue("created", time(file.createdAt())).addValue("updated", time(file.updatedAt()))
                .addValue("by", file.updatedBy()).addValue("version", file.version()));
        this.insertRevision(file.projectId(), revision);
    }

    /**
     * Adds a revision to a file and makes it the current one, if the file still has the expected version.
     *
     * @param projectId the project
     * @param revision  the revision, numbered one more than the file's revisions
     * @param now       the time of the change
     * @param userId    who changes it
     * @param expected  the version the change is based on
     * @return {@code true} if the file had that version and has the revision now, its version one more
     */
    public boolean addRevision(@NotNull final UUID projectId,
                               @NotNull final NewRevision revision,
                               @NotNull final Instant now,
                               @Nullable final UUID userId,
                               final long expected) {
        final int changed = this.jdbc.update("update asset set current_revision = :number, revisions = :number, "
                + "updated_at = :now, updated_by = :by, version = version + 1, " + Attribution.ASSIGN
                + " where id = :id and version = :version and revisions = :before", Attribution.forPerson(userId)
                .bind(new MapSqlParameterSource()).addValue("id", revision.assetId())
                .addValue("number", revision.number()).addValue("before", revision.number() - 1)
                .addValue("now", time(now)).addValue("by", userId).addValue("version", expected));
        if (changed != 1) {
            return false;
        }
        this.insertRevision(projectId, revision);
        return true;
    }

    /**
     * Writes a revision's row.
     *
     * @param projectId the project
     * @param revision  the revision
     */
    private void insertRevision(@NotNull final UUID projectId, @NotNull final NewRevision revision) {
        this.jdbc.update("insert into asset_revision (id, project_id, asset_id, number, blob_hash, original_name, "
                + "created_at, created_by, " + Attribution.COLUMNS + ") values (:id, :project, :asset, :number, :hash, "
                + ":original, :created, :by, " + Attribution.VALUES + ")", Attribution.forPerson(revision.createdBy())
                .bind(new MapSqlParameterSource()).addValue("id", revision.id()).addValue("project", projectId)
                        .addValue("asset", revision.assetId()).addValue("number", revision.number())
                        .addValue("hash", revision.hash().hex()).addValue("original", revision.originalName())
                        .addValue("created", time(revision.createdAt())).addValue("by", revision.createdBy()));
    }

    /**
     * Renames or moves a file if it still has the expected version.
     *
     * @param id       the file
     * @param name     the new name
     * @param nameKey  its key
     * @param folderId the new folder, or {@code null} for the top
     * @param now      the time of the change
     * @param userId   who changes it
     * @param expected the version the change is based on
     * @return {@code true} if the file had that version and changed, its version now one more
     */
    public boolean change(@NotNull final UUID id,
                          @NotNull final String name,
                          @NotNull final String nameKey,
                          @Nullable final UUID folderId,
                          @NotNull final Instant now,
                          @Nullable final UUID userId,
                          final long expected) {
        return this.jdbc.update("update asset set name = :name, name_key = :key, folder_id = :folder, updated_at = "
                + ":now, updated_by = :by, version = version + 1, " + Attribution.ASSIGN
                + " where id = :id and version = :version", Attribution.forPerson(userId)
                        .bind(new MapSqlParameterSource()).addValue("id", id).addValue("name", name)
                        .addValue("key", nameKey)
                        .addValue("folder", folderId).addValue("now", time(now)).addValue("by", userId)
                        .addValue("version", expected)) == 1;
    }

    /**
     * Deletes a file for good if it still has the expected version; its revisions become orphans for
     * {@link #orphanRevisions()}.
     *
     * @param id       the file
     * @param expected the version the deletion is based on
     * @return {@code true} if the file had that version and is gone
     */
    public boolean delete(@NotNull final UUID id, final long expected) {
        return this.jdbc.update("delete from asset where id = :id and version = :version",
                new MapSqlParameterSource().addValue("id", id).addValue("version", expected)) == 1;
    }

    /**
     * Copies the files of folders into the trash of a folder deletion; the folders' deletion removes the rows.
     *
     * @param deletion  the deletion
     * @param folderIds the deleted folders
     * @return how many files were copied
     */
    public int keepInTrash(@NotNull final UUID deletion, @NotNull final Collection<UUID> folderIds) {
        if (folderIds.isEmpty()) {
            return 0;
        }
        return this.jdbc.update("insert into trashed_asset (deletion_id, " + COLUMNS + ") select :deletion, "
                + COLUMNS + " from asset where folder_id in (:folders)", new MapSqlParameterSource()
                .addValue("deletion", deletion).addValue("folders", folderIds));
    }

    /**
     * Copies chosen files into the trash of a deletion of a selection, and deletes them.
     *
     * @param deletion the deletion
     * @param files    the files, each with the version the deletion is based on
     * @return {@code true} if every file still had its version and is in the trash now; on {@code false} the caller
     *         rolls the transaction back
     */
    public boolean moveToTrash(@NotNull final UUID deletion, @NotNull final Collection<Asset> files) {
        for (final Asset file : files) {
            final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("deletion", deletion)
                    .addValue("id", file.id()).addValue("version", file.version());
            this.jdbc.update("insert into trashed_asset (deletion_id, " + COLUMNS + ") select :deletion, " + COLUMNS
                    + " from asset where id = :id and version = :version", parameters);
            if (this.jdbc.update("delete from asset where id = :id and version = :version", parameters) != 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * Lists the files a deletion of a selection took on their own, not inside one of its folders.
     *
     * @param deletion the deletion
     * @return the files, each with the folder it was in, in id order
     */
    @NotNull
    @Unmodifiable
    public List<Asset> looseInTrash(@NotNull final UUID deletion) {
        return List.copyOf(this.jdbc.query("select " + LISTED + " from trashed_asset a" + CURRENT + " where "
                + "a.deletion_id = :deletion and (a.folder_id is null or a.folder_id not in (select id from "
                + "trashed_folder where deletion_id = :deletion)) order by a.id",
                new MapSqlParameterSource("deletion", deletion), AssetStore::asset));
    }

    /**
     * Chooses where a file of a deletion comes back, and under which name, before it is restored.
     *
     * @param deletion the deletion
     * @param fileId   the file
     * @param folderId the folder to restore it into, or {@code null} for the top
     * @param name     the name to restore it with
     * @param nameKey  the key of {@code name}
     */
    public void placeInTrash(@NotNull final UUID deletion,
                             @NotNull final UUID fileId,
                             @Nullable final UUID folderId,
                             @NotNull final String name,
                             @NotNull final String nameKey) {
        this.jdbc.update("update trashed_asset set folder_id = :folder, name = :name, name_key = :key where "
                + "deletion_id = :deletion and id = :id", new MapSqlParameterSource().addValue("deletion", deletion)
                .addValue("id", fileId).addValue("folder", folderId).addValue("name", name).addValue("key", nameKey));
    }

    /**
     * Copies the files of a deletion back, into the folders they were in, with their revisions untouched.
     *
     * @param deletion the deletion
     * @return how many files came back
     */
    public int restoreFromTrash(@NotNull final UUID deletion) {
        return this.jdbc.update("insert into asset (" + COLUMNS + ") select " + COLUMNS + " from trashed_asset where "
                + "deletion_id = :deletion", new MapSqlParameterSource("deletion", deletion));
    }

    /**
     * Lists the revisions whose file is gone for good: neither a file of a project nor in a trash that can still be
     * undone.
     *
     * @return the revisions' ids
     */
    @NotNull
    @Unmodifiable
    public List<UUID> orphanRevisions() {
        return List.copyOf(this.jdbc.queryForList("select r.id from asset_revision r where not exists (select 1 from "
                + "asset a where a.id = r.asset_id) and not exists (select 1 from trashed_asset t where t.id = "
                + "r.asset_id)", new MapSqlParameterSource(), UUID.class));
    }

    /**
     * Deletes revisions.
     *
     * @param ids the revisions
     * @return how many were deleted
     */
    public int deleteRevisions(@NotNull final Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        return this.jdbc.update("delete from asset_revision where id in (:ids)", new MapSqlParameterSource("ids", ids));
    }

    /**
     * Converts an instant for a {@code timestamp with time zone} column.
     *
     * @param instant the instant
     * @return the time in UTC
     */
    @NotNull
    private static OffsetDateTime time(@NotNull final Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    /**
     * Reads a file's row with its current content.
     *
     * @param row    the row
     * @param number its number
     * @return the file
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Asset asset(@NotNull final ResultSet row, final int number) throws SQLException {
        return new Asset(row.getObject(1, UUID.class), row.getObject(2, UUID.class), row.getObject(3, UUID.class),
                row.getString(4), row.getString(5), row.getInt(6), row.getInt(7),
                row.getObject(8, OffsetDateTime.class).toInstant(), row.getObject(9, OffsetDateTime.class).toInstant(),
                row.getObject(10, UUID.class), row.getLong(11), row.getObject(12, UUID.class),
                new BlobHash(row.getString(13)), row.getLong(14), media(row, 15));
    }

    /**
     * Reads a revision's row.
     *
     * @param row    the row
     * @param number its number
     * @return the revision
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Revision revision(@NotNull final ResultSet row, final int number) throws SQLException {
        return new Revision(row.getObject(1, UUID.class), row.getObject(2, UUID.class), row.getInt(3),
                new BlobHash(row.getString(4)), row.getLong(5), media(row, 6), row.getString(11),
                row.getObject(12, OffsetDateTime.class).toInstant(), row.getObject(13, UUID.class));
    }

    /**
     * Reads a content's media type, image size and sound length from five columns.
     *
     * @param row   the row
     * @param first the column of the media type; width, height, frames and length follow
     * @return the description
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static MediaInfo media(@NotNull final ResultSet row, final int first) throws SQLException {
        return new MediaInfo(row.getString(first), row.getObject(first + 1, Integer.class),
                row.getObject(first + 2, Integer.class), row.getObject(first + 3, Integer.class),
                row.getObject(first + 4, Integer.class));
    }

    /**
     * A file, with its current revision's content.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id              the id
     * @param projectId       the project
     * @param folderId        the folder, or {@code null} at the top
     * @param name            the name with its extension
     * @param nameKey         the name's key, by
     *                        {@link EntryNames#key(String)}
     * @param currentRevision the number of the revision the file shows
     * @param revisions       how many revisions it has
     * @param createdAt       when it was added
     * @param updatedAt       when it was last replaced, renamed or moved
     * @param updatedBy       who did that, or {@code null} if the account is gone
     * @param version         the version, one more with every change
     * @param revisionId      the id of the current revision
     * @param hash            the current content
     * @param size            its size in bytes
     * @param media           what it is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Asset(@NotNull UUID id,
                        @NotNull UUID projectId,
                        @Nullable UUID folderId,
                        @NotNull String name,
                        @NotNull String nameKey,
                        int currentRevision,
                        int revisions,
                        @NotNull Instant createdAt,
                        @NotNull Instant updatedAt,
                        @Nullable UUID updatedBy,
                        long version,
                        @NotNull UUID revisionId,
                        @NotNull BlobHash hash,
                        long size,
                        @NotNull MediaInfo media) {
    }

    /**
     * The row of a new file.
     *
     * @param id              the id
     * @param projectId       the project
     * @param folderId        the folder, or {@code null} at the top
     * @param name            the name with its extension
     * @param nameKey         the name's key
     * @param currentRevision the number of the revision the file shows
     * @param revisions       how many revisions it has
     * @param createdAt       when it was added
     * @param updatedAt       when it was last changed
     * @param updatedBy       who did that
     * @param version         the version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull UUID id,
                      @NotNull UUID projectId,
                      @Nullable UUID folderId,
                      @NotNull String name,
                      @NotNull String nameKey,
                      int currentRevision,
                      int revisions,
                      @NotNull Instant createdAt,
                      @NotNull Instant updatedAt,
                      @Nullable UUID updatedBy,
                      long version) {
    }

    /**
     * A revision to write.
     *
     * @param id           the revision's id, also the owner id of its use of the content
     * @param assetId      the file
     * @param number       its number
     * @param hash         the content
     * @param originalName the name of the file it was made from
     * @param createdAt    when it was added
     * @param createdBy    who added it, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NewRevision(@NotNull UUID id,
                              @NotNull UUID assetId,
                              int number,
                              @NotNull BlobHash hash,
                              @NotNull String originalName,
                              @NotNull Instant createdAt,
                              @Nullable UUID createdBy) {
    }

    /**
     * A revision of a file, with its content.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param id           the revision's id
     * @param assetId      the file
     * @param number       its number, from 1
     * @param hash         the content
     * @param size         its size in bytes
     * @param media        what it is
     * @param originalName the name of the file it was made from
     * @param createdAt    when it was added
     * @param createdBy    who added it, or {@code null} if the account is gone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Revision(@NotNull UUID id,
                           @NotNull UUID assetId,
                           int number,
                           @NotNull BlobHash hash,
                           long size,
                           @NotNull MediaInfo media,
                           @NotNull String originalName,
                           @NotNull Instant createdAt,
                           @Nullable UUID createdBy) {
    }
}
