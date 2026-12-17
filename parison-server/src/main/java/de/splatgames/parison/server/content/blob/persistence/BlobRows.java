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

package de.splatgames.parison.server.content.blob.persistence;

import de.splatgames.parison.server.content.blob.service.BlobHash;
import de.splatgames.parison.server.content.blob.service.BlobStore;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Stores what the server knows about stored content, in the {@code blob} table, and who uses it, in
 * {@code blob_use}.
 *
 * <p>The bytes themselves live in the {@link BlobStore}. Every statement
 * runs in the caller's transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class BlobRows {

    /**
     * The columns of a row.
     */
    private static final String COLUMNS = "hash, byte_size, media_type, width, height, frames, duration_ms, "
            + "created_at, touched_at";

    /**
     * The condition that no owner uses the content of the row in {@code blob}.
     */
    private static final String UNUSED = "not exists (select 1 from blob_use u where u.blob_hash = blob.hash)";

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
    public BlobRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Finds the row of content.
     *
     * @param hash the content's hash
     * @return the row, or empty if the server knows no such content
     */
    @NotNull
    public Optional<BlobRow> find(@NotNull final BlobHash hash) {
        return this.jdbc.query("select " + COLUMNS + " from blob where hash = :hash",
                new MapSqlParameterSource("hash", hash.hex()), BlobRows::row).stream().findFirst();
    }

    /**
     * Tells whether the server has a row for content.
     *
     * @param hash the content's hash
     * @return {@code true} if a row exists
     */
    public boolean exists(@NotNull final BlobHash hash) {
        final Integer count = this.jdbc.queryForObject("select count(*) from blob where hash = :hash",
                new MapSqlParameterSource("hash", hash.hex()), Integer.class);
        return count != null && count > 0;
    }

    /**
     * Renews the time of content stored again.
     *
     * @param hash the content's hash
     * @param now  the time
     * @return {@code true} if the row exists and was renewed
     */
    public boolean touch(@NotNull final BlobHash hash, @NotNull final Instant now) {
        return this.jdbc.update("update blob set touched_at = :now where hash = :hash", new MapSqlParameterSource()
                .addValue("hash", hash.hex()).addValue("now", time(now))) == 1;
    }

    /**
     * Describes content stored as a plain file as the sound it is, so a file stored before the server could tell
     * plays once the same bytes are stored again.
     *
     * @param hash  the content's hash, which has a row
     * @param sound what the content is
     * @throws IllegalArgumentException if {@code sound} is no sound
     */
    public void recognize(@NotNull final BlobHash hash, @NotNull final MediaInfo sound) {
        if (!sound.isSound()) {
            throw new IllegalArgumentException("Only a plain file turns out to be a sound, not " + sound);
        }
        this.jdbc.update("update blob set media_type = :type, duration_ms = :duration where hash = :hash and "
                + "media_type = :plain", new MapSqlParameterSource().addValue("hash", hash.hex())
                .addValue("type", sound.mediaType()).addValue("duration", sound.durationMs())
                .addValue("plain", MediaInfo.OCTET_STREAM));
    }

    /**
     * Stores the row of new content, unless a row for it exists, in which case that row's time is renewed instead.
     *
     * <p>Two uploads of the same new content at once both end with the row in place: the statement inserts only if
     * no row exists, without failing the transaction when another one inserted it first.
     *
     * @param row the row
     * @return {@code true} if the row was inserted, {@code false} if one existed
     */
    public boolean insertIfAbsent(@NotNull final BlobRow row) {
        final MediaInfo media = row.media();
        final boolean inserted = this.jdbc.update("insert into blob (" + COLUMNS + ") values (:hash, :size, :type, "
                + ":width, :height, :frames, :duration, :created, :touched) on conflict do nothing",
                new MapSqlParameterSource()
                .addValue("hash", row.hash().hex())
                .addValue("size", row.byteSize()).addValue("type", media.mediaType()).addValue("width", media.width())
                .addValue("height", media.height()).addValue("frames", media.frames())
                .addValue("duration", media.durationMs())
                .addValue("created", time(row.createdAt())).addValue("touched", time(row.touchedAt()))) == 1;
        if (!inserted) {
            this.touch(row.hash(), row.touchedAt());
        }
        return inserted;
    }

    /**
     * Lists content nobody uses that was last touched before a time, oldest first.
     *
     * @param before the time
     * @param limit  the most rows to return
     * @return the hashes
     */
    @NotNull
    public List<BlobHash> unusedBefore(@NotNull final Instant before, final int limit) {
        return List.copyOf(this.jdbc.query("select hash from blob where touched_at < :before and " + UNUSED
                        + " order by touched_at, hash limit :limit",
                new MapSqlParameterSource().addValue("before", time(before)).addValue("limit", limit),
                (result, number) -> new BlobHash(Objects.requireNonNull(result.getString(1)))));
    }

    /**
     * Removes the row of content if nobody uses it and it was last touched before a time.
     *
     * <p>The condition is checked by the statement that removes the row, so content stored again or put to use since
     * it was listed stays.
     *
     * @param hash   the content's hash
     * @param before the time
     * @return {@code true} if the row was removed
     */
    public boolean deleteUnused(@NotNull final BlobHash hash, @NotNull final Instant before) {
        return this.jdbc.update("delete from blob where hash = :hash and touched_at < :before and " + UNUSED,
                new MapSqlParameterSource().addValue("hash", hash.hex()).addValue("before", time(before))) == 1;
    }

    /**
     * Records that an owner uses content, or moves its use to other content.
     *
     * @param projectId the project the owner belongs to
     * @param ownerKind what kind of owner it is, such as {@code file-revision}
     * @param ownerId   the owner
     * @param hash      the content, which has a row
     * @param now       the time
     */
    public void use(@NotNull final UUID projectId,
                    @NotNull final String ownerKind,
                    @NotNull final UUID ownerId,
                    @NotNull final BlobHash hash,
                    @NotNull final Instant now) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("project", projectId)
                .addValue("kind", ownerKind).addValue("owner", ownerId).addValue("hash", hash.hex())
                .addValue("now", time(now));
        if (this.jdbc.update("update blob_use set blob_hash = :hash, project_id = :project where owner_kind = :kind "
                + "and owner_id = :owner", parameters) == 0) {
            this.jdbc.update("insert into blob_use (owner_kind, owner_id, project_id, blob_hash, created_at) values "
                    + "(:kind, :owner, :project, :hash, :now)", parameters);
        }
    }

    /**
     * Records that an owner no longer uses its content.
     *
     * @param ownerKind what kind of owner it is
     * @param ownerId   the owner
     * @return {@code true} if the owner used content
     */
    public boolean release(@NotNull final String ownerKind, @NotNull final UUID ownerId) {
        return this.jdbc.update("delete from blob_use where owner_kind = :kind and owner_id = :owner",
                new MapSqlParameterSource().addValue("kind", ownerKind).addValue("owner", ownerId)) == 1;
    }

    /**
     * Returns the content an owner uses.
     *
     * @param ownerKind what kind of owner it is
     * @param ownerId   the owner
     * @return the content's hash, or empty if the owner uses none
     */
    @NotNull
    public Optional<BlobHash> usedBy(@NotNull final String ownerKind, @NotNull final UUID ownerId) {
        return this.jdbc.query("select blob_hash from blob_use where owner_kind = :kind and owner_id = :owner",
                new MapSqlParameterSource().addValue("kind", ownerKind).addValue("owner", ownerId),
                (result, number) -> new BlobHash(Objects.requireNonNull(result.getString(1)))).stream().findFirst();
    }

    /**
     * Measures the content a project uses, counting content that several of its owners use once.
     *
     * @param projectId the project
     * @return the bytes and the number of distinct contents
     */
    @NotNull
    public Usage usage(@NotNull final UUID projectId) {
        return Objects.requireNonNull(this.jdbc.queryForObject("select count(*), coalesce(sum(byte_size), 0) from "
                + "blob where exists (select 1 from blob_use u where u.blob_hash = blob.hash and u.project_id = "
                + ":project)", new MapSqlParameterSource("project", projectId),
                (result, number) -> new Usage(result.getLong(2), result.getLong(1))));
    }

    /**
     * Turns an instant into the value of a time column.
     *
     * @param instant the instant
     * @return the time in UTC
     */
    @NotNull
    private static OffsetDateTime time(@NotNull final Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    /**
     * Reads a row.
     *
     * @param result the result, at the row
     * @param number the row's number
     * @return the row
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static BlobRow row(@NotNull final ResultSet result, final int number) throws SQLException {
        final String type = Objects.requireNonNull(result.getString(3));
        final MediaInfo media = new MediaInfo(type, result.getObject(4, Integer.class),
                result.getObject(5, Integer.class), result.getObject(6, Integer.class),
                result.getObject(7, Integer.class));
        return new BlobRow(new BlobHash(Objects.requireNonNull(result.getString(1))), result.getLong(2), media,
                result.getObject(8, OffsetDateTime.class).toInstant(),
                result.getObject(9, OffsetDateTime.class).toInstant());
    }

    /**
     * The row of stored content.
     *
     * @param hash      the content's hash
     * @param byteSize  its size in bytes
     * @param media     what it is
     * @param createdAt when it was first stored
     * @param touchedAt when it was last stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BlobRow(@NotNull BlobHash hash,
                          long byteSize,
                          @NotNull MediaInfo media,
                          @NotNull Instant createdAt,
                          @NotNull Instant touchedAt) {
    }

    /**
     * The content a project uses.
     *
     * @param bytes the bytes of the distinct contents together
     * @param blobs the number of distinct contents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Usage(long bytes, long blobs) {
    }

    /**
     * Describes the store.
     *
     * @return the table names
     */
    @NotNull
    @Override
    public String toString() {
        return "BlobRows[blob, blob_use]";
    }
}
