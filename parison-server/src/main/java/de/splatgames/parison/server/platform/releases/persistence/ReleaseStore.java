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

package de.splatgames.parison.server.platform.releases.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 * Stores what the server knows about releases: the installed version of each owner, the version up to which each
 * person has heard the news, the entries needing action that an administrator marked done, and each person's choice
 * whether the page of news opens.
 *
 * <p>Rows that may be written by two requests at once are inserted with {@code ON CONFLICT DO NOTHING}, so the first
 * write wins and the second is a no-op instead of a failed transaction; PostgreSQL and H2 in PostgreSQL mode both
 * understand it. The store is thread-safe; the callers' transactions decide what a sequence of calls sees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ReleaseStore {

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
    public ReleaseStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Lists every owner the server has run.
     *
     * @return the rows sorted by owner
     */
    @NotNull
    @Unmodifiable
    public List<OwnerRow> owners() {
        return List.copyOf(this.jdbc.query("select owner, version, since, previous_version, data_versions, "
                + "previous_data_versions, seen_at from release_owner order by owner", Map.of(),
                (result, number) -> owner(result)));
    }

    /**
     * Returns the version each owner was first recorded in on this server.
     *
     * @return the version text by owner, for the owners that have one
     */
    @NotNull
    @Unmodifiable
    public Map<String, String> firstVersions() {
        final Map<String, String> first = new LinkedHashMap<>();
        this.jdbc.query("select owner, first_version from release_owner where first_version is not null order by "
                + "owner", Map.of(), result -> {
                    first.put(result.getString("owner"), result.getString("first_version"));
                });
        return Collections.unmodifiableMap(first);
    }

    /**
     * Inserts the row of an owner the server runs for the first time; its version is also the first it ran in.
     *
     * @param row the row
     */
    public void insertOwner(@NotNull final OwnerRow row) {
        this.jdbc.update("insert into release_owner (owner, version, since, previous_version, data_versions, "
                + "previous_data_versions, seen_at, first_version) values (:owner, :version, :since, :previous, "
                + ":data, :previousData, :seen, :version) on conflict do nothing", parameters(row));
    }

    /**
     * Replaces the row of an owner.
     *
     * @param row the row
     */
    public void updateOwner(@NotNull final OwnerRow row) {
        this.jdbc.update("update release_owner set version = :version, since = :since, previous_version = :previous, "
                + "data_versions = :data, previous_data_versions = :previousData, seen_at = :seen "
                + "where owner = :owner", parameters(row));
    }

    /**
     * Returns the versions up to which a person has heard the news.
     *
     * @param user the person
     * @return the version text by owner
     */
    @NotNull
    @Unmodifiable
    public Map<String, String> seen(@NotNull final UUID user) {
        final Map<String, String> seen = new LinkedHashMap<>();
        this.jdbc.query("select owner, version from release_seen where user_id = :user order by owner",
                Map.of("user", user), result -> {
                    seen.put(result.getString("owner"), result.getString("version"));
                });
        return Map.copyOf(seen);
    }

    /**
     * Records the version up to which a person has heard the news of an owner, unless a row exists already.
     *
     * @param user    the person
     * @param owner   the owner
     * @param version the version text
     * @param at      when
     * @return {@code true} if the row was inserted
     */
    public boolean insertSeen(@NotNull final UUID user,
                              @NotNull final String owner,
                              @NotNull final String version,
                              @NotNull final Instant at) {
        return this.jdbc.update("insert into release_seen (user_id, owner, version, seen_at) values (:user, :owner, "
                + ":version, :at) on conflict do nothing", seenParameters(user, owner, version, at)) > 0;
    }

    /**
     * Returns the entries a person has heard one by one, above the version recorded for each owner.
     *
     * @param user the person
     * @return the entries
     */
    @NotNull
    @Unmodifiable
    public Set<Heard> heard(@NotNull final UUID user) {
        final Set<Heard> heard = new LinkedHashSet<>();
        this.jdbc.query("select owner, version, entry_id from release_heard where user_id = :user order by owner, "
                + "version, entry_id", Map.of("user", user), result -> {
                    heard.add(new Heard(Objects.requireNonNull(result.getString("owner")),
                            Objects.requireNonNull(result.getString("version")),
                            Objects.requireNonNull(result.getString("entry_id"))));
                });
        return Collections.unmodifiableSet(heard);
    }

    /**
     * Records that a person has heard one entry; recording it again changes nothing.
     *
     * @param user  the person
     * @param entry the entry
     * @param at    when
     */
    public void insertHeard(@NotNull final UUID user, @NotNull final Heard entry, @NotNull final Instant at) {
        this.jdbc.update("insert into release_heard (user_id, owner, version, entry_id, heard_at) values (:user, "
                + ":owner, :version, :entry, :at) on conflict do nothing", new MapSqlParameterSource()
                .addValue("user", user).addValue("owner", entry.owner()).addValue("version", entry.version())
                .addValue("entry", entry.entry()).addValue("at", time(at)));
    }

    /**
     * Replaces the version up to which a person has heard the news of an owner.
     *
     * @param user    the person
     * @param owner   the owner
     * @param version the version text
     * @param at      when
     */
    public void updateSeen(@NotNull final UUID user,
                           @NotNull final String owner,
                           @NotNull final String version,
                           @NotNull final Instant at) {
        this.jdbc.update("update release_seen set version = :version, seen_at = :at where user_id = :user "
                + "and owner = :owner", seenParameters(user, owner, version, at));
    }

    /**
     * Lists the entries needing action that an administrator marked done.
     *
     * @return the rows sorted by owner, version and entry
     */
    @NotNull
    @Unmodifiable
    public List<DoneRow> done() {
        return List.copyOf(this.jdbc.query("select owner, version, entry_id, done_by, done_at from "
                + "release_action_done order by owner, version, entry_id", Map.of(), (result, number) ->
                new DoneRow(Objects.requireNonNull(result.getString("owner")),
                        Objects.requireNonNull(result.getString("version")),
                        Objects.requireNonNull(result.getString("entry_id")),
                        result.getObject("done_by", UUID.class), instant(result, "done_at"))));
    }

    /**
     * Marks an entry needing action done, unless it is already.
     *
     * @param owner   the owner
     * @param version the version text of the release
     * @param entry   the entry id
     * @param user    the administrator
     * @param at      when
     * @return {@code true} if the entry was open until now
     */
    public boolean markDone(@NotNull final String owner,
                            @NotNull final String version,
                            @NotNull final String entry,
                            @NotNull final UUID user,
                            @NotNull final Instant at) {
        return this.jdbc.update("insert into release_action_done (owner, version, entry_id, done_by, done_at) "
                + "values (:owner, :version, :entry, :user, :at) on conflict do nothing", new MapSqlParameterSource()
                .addValue("owner", owner).addValue("version", version).addValue("entry", entry)
                .addValue("user", user).addValue("at", time(at))) > 0;
    }

    /**
     * Returns a person's choice whether the page of news opens.
     *
     * @param user the person
     * @return the choice, or empty if the person never made one
     */
    @NotNull
    public Optional<Boolean> showPage(@NotNull final UUID user) {
        final List<Boolean> rows = this.jdbc.query("select show_page from whats_new_setting where user_id = :user",
                Map.of("user", user), (result, number) -> result.getBoolean("show_page"));
        return rows.stream().findFirst();
    }

    /**
     * Stores a person's choice whether the page of news opens.
     *
     * @param user the person
     * @param show whether it opens
     * @param at   when
     */
    public void showPage(@NotNull final UUID user, final boolean show, @NotNull final Instant at) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("user", user)
                .addValue("show", show).addValue("at", time(at));
        if (this.jdbc.update("update whats_new_setting set show_page = :show, changed_at = :at where user_id = :user",
                parameters) == 0) {
            this.jdbc.update("insert into whats_new_setting (user_id, show_page, changed_at) values (:user, :show, "
                    + ":at) on conflict do nothing", parameters);
        }
    }

    /**
     * Binds the columns of an owner row.
     *
     * @param row the row
     * @return the parameters
     */
    @NotNull
    private static MapSqlParameterSource parameters(@NotNull final OwnerRow row) {
        return new MapSqlParameterSource().addValue("owner", row.owner()).addValue("version", row.version())
                .addValue("since", time(row.since())).addValue("previous", row.previousVersion())
                .addValue("data", row.dataVersions()).addValue("previousData", row.previousDataVersions())
                .addValue("seen", time(row.seenAt()));
    }

    /**
     * Binds the columns of a seen row.
     *
     * @param user    the person
     * @param owner   the owner
     * @param version the version text
     * @param at      when
     * @return the parameters
     */
    @NotNull
    private static MapSqlParameterSource seenParameters(@NotNull final UUID user,
                                                        @NotNull final String owner,
                                                        @NotNull final String version,
                                                        @NotNull final Instant at) {
        return new MapSqlParameterSource().addValue("user", user).addValue("owner", owner)
                .addValue("version", version).addValue("at", time(at));
    }

    /**
     * Reads an owner row.
     *
     * @param result the result set at the row
     * @return the row
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static OwnerRow owner(@NotNull final ResultSet result) throws SQLException {
        return new OwnerRow(Objects.requireNonNull(result.getString("owner")),
                Objects.requireNonNull(result.getString("version")), instant(result, "since"),
                result.getString("previous_version"), Objects.requireNonNull(result.getString("data_versions")),
                result.getString("previous_data_versions"), instant(result, "seen_at"));
    }

    /**
     * Converts a time to the type both databases bind to {@code timestamp with time zone}.
     *
     * @param instant the time
     * @return the time at offset zero
     */
    @NotNull
    private static OffsetDateTime time(@NotNull final Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /**
     * Reads a {@code timestamp with time zone} column.
     *
     * @param result the result set
     * @param column the column
     * @return the time
     * @throws SQLException if the column cannot be read
     */
    @NotNull
    private static Instant instant(@NotNull final ResultSet result, @NotNull final String column)
            throws SQLException {
        return Objects.requireNonNull(result.getObject(column, OffsetDateTime.class), column).toInstant();
    }

    /**
     * The stored state of one owner of releases.
     *
     * @param owner                {@code shell} or a module id
     * @param version              the version it declared at the last start
     * @param since                when this server first ran that version
     * @param previousVersion      the version before the last change, or {@code null} if it never changed
     * @param dataVersions         the data version of each document type at the last start, as a compact JSON
     *                             object
     * @param previousDataVersions the data versions before the last change, or {@code null}
     * @param seenAt               the last start it was installed at
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OwnerRow(@NotNull String owner,
                           @NotNull String version,
                           @NotNull Instant since,
                           @Nullable String previousVersion,
                           @NotNull String dataVersions,
                           @Nullable String previousDataVersions,
                           @NotNull Instant seenAt) {
    }

    /**
     * One entry of a release, as a person has heard it.
     *
     * @param owner   the owner
     * @param version the version text of the release
     * @param entry   the entry id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Heard(@NotNull String owner, @NotNull String version, @NotNull String entry) {
    }

    /**
     * An entry needing action that an administrator marked done.
     *
     * @param owner   the owner
     * @param version the version text of the release
     * @param entry   the entry id
     * @param doneBy  the administrator, or {@code null} if their account was deleted
     * @param doneAt  when
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record DoneRow(@NotNull String owner,
                          @NotNull String version,
                          @NotNull String entry,
                          @Nullable UUID doneBy,
                          @NotNull Instant doneAt) {
    }
}
