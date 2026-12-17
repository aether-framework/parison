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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.content.document.persistence.PartState;
import de.splatgames.parison.server.content.history.persistence.ContentChangeRow;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentPaths;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads what an undo needs from the content history and the stored states of parts.
 *
 * <p>An agent's rows are those whose {@code agent_connection_id} is its connection and whose person is the person
 * behind it. Every method runs in the caller's transaction and reads in slices of {@value #PER_QUERY} names. The
 * component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
class RevertSources {

    /**
     * The most names one statement carries.
     */
    static final int PER_QUERY = 500;

    /**
     * The most times read to find the start of the last run.
     */
    static final int MAX_TIMES = 100_000;

    /**
     * The times of an agent's rows, newest first: its content, its parts and its activity, so a run that only
     * created, deleted, renamed or moved documents is a run too.
     */
    private static final String TIMES = "select changed_at from (select changed_at from content_change where "
            + "agent_connection_id = :connection and user_id = :person union all select changed_at from "
            + "document_part_revision where agent_connection_id = :connection and user_id = :person union all select "
            + "changed_at from document_change where agent_connection_id = :connection and user_id = :person) t "
            + "order by changed_at desc fetch first " + MAX_TIMES + " rows only";

    /**
     * The documents an agent wrote since a time.
     */
    private static final String DOCUMENTS = "select document_id from content_change where agent_connection_id = "
            + ":connection and user_id = :person and changed_at >= :since union select document_id from "
            + "document_part_revision where agent_connection_id = :connection and user_id = :person and changed_at >= "
            + ":since";

    /**
     * The paths an agent wrote in a document since a time.
     */
    private static final String PATHS = "select distinct path from content_change where document_id = :document and "
            + "agent_connection_id = :connection and user_id = :person and changed_at >= :since";

    /**
     * Every row of some paths of a document, in the order they were stored.
     */
    private static final String ROWS = "select id, path, old_value, old_size, new_value, new_size, user_id, "
            + "changed_at, kind, " + Attribution.COLUMNS + " from content_change where document_id = :document and "
            + "path in (:paths) "
            + "order by revision, changed_at, id";

    /**
     * Every row of a document at or below a path, in the order they were stored.
     */
    private static final String ROWS_UNDER = "select id, path, old_value, old_size, new_value, new_size, user_id, "
            + "changed_at, kind, " + Attribution.COLUMNS + " from content_change where document_id = :document and "
            + "(path = :path or (path >= :floor and path < :upper)) order by revision, changed_at, id";

    /**
     * The newest row of a document at or below a path.
     */
    private static final String NEWEST_UNDER = "select old_value, old_size, new_value, user_id, changed_at, "
            + Attribution.COLUMNS + " from content_change where document_id = :document and (path = :path or (path >= "
            + ":floor and path < :upper)) order by revision desc, changed_at desc, id desc fetch first 1 rows only";

    /**
     * The part keys an agent wrote in a document since a time, the head excluded.
     */
    private static final String KEYS = "select distinct part_key from document_part_revision where document_id = "
            + ":document and agent_connection_id = :connection and user_id = :person and changed_at >= :since and "
            + "part_key <> '" + PartState.HEAD + "'";

    /**
     * Every key a document ever stored under a prefix.
     */
    private static final String KEYS_UNDER = "select distinct part_key from document_part_revision where document_id "
            + "= :document and part_key >= :from and part_key < :to";

    /**
     * The states of some keys stored since a time, in the order they were stored.
     */
    private static final String STATES = "select id, part_key, revision, data_version, content, user_id, changed_at, "
            + "kind, " + Attribution.COLUMNS + " from document_part_revision where document_id = :document and "
            + "part_key in (:keys) and changed_at >= :since order by revision, part_key, id";

    /**
     * The newest state of some keys stored before a time.
     */
    private static final String BEFORE = "select r.id, r.part_key, r.revision, r.data_version, r.content, r.user_id, "
            + "r.changed_at, r.kind, r." + String.join(", r.", Attribution.COLUMNS.split(", ")) + " from "
            + "document_part_revision r where r.document_id = :document and r.part_key in (:keys) and r.changed_at < "
            + ":since and not exists (select 1 from document_part_revision n where n.document_id = r.document_id and "
            + "n.part_key = r.part_key and n.changed_at < :since and (n.revision > r.revision or (n.revision = "
            + "r.revision and n.id > r.id)))";

    /**
     * The current parts of some keys.
     */
    private static final String PARTS = "select part_key, content from document_part where document_id = :document and "
            + "part_key in (:keys)";

    /**
     * Reads stored JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the sources.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    RevertSources(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Finds the start of an agent's last run: its newest write and every earlier one up to the first quiet time
     * longer than a gap.
     *
     * @param connectionId the connection
     * @param personId     the person behind it
     * @param gap          the quiet time that separates runs
     * @return the time of the run's first write, or {@code null} if the agent wrote nothing
     */
    @Nullable
    Instant lastRunStart(@NotNull final UUID connectionId, @NotNull final UUID personId, @NotNull final Duration gap) {
        final List<Instant> times = this.jdbc.query(TIMES, agent(connectionId, personId),
                (result, number) -> instant(result, "changed_at"));
        Instant start = null;
        for (final Instant time : times) {
            if (start != null && Duration.between(time, start).compareTo(gap) > 0) {
                break;
            }
            start = time;
        }
        return start;
    }

    /**
     * Returns the documents an agent wrote since a time.
     *
     * @param connectionId the connection
     * @param personId     the person behind it
     * @param since        the start of the window
     * @return the documents
     */
    @NotNull
    @Unmodifiable
    Set<UUID> documents(@NotNull final UUID connectionId, @NotNull final UUID personId, @NotNull final Instant since) {
        return Set.copyOf(this.jdbc.query(DOCUMENTS, agent(connectionId, personId).addValue("since", time(since)),
                (result, number) -> Objects.requireNonNull(result.getObject("document_id", UUID.class))));
    }

    /**
     * Returns every recorded write of each leaf an agent wrote in a document since a time, without those their
     * author took back at once.
     *
     * @param documentId   the document
     * @param connectionId the connection
     * @param personId     the person behind it
     * @param since        the start of the window
     * @return the writes per path, oldest first, in the order the paths were found
     */
    @NotNull
    Map<String, List<UnitWrite>> leafWrites(@NotNull final UUID documentId,
                                            @NotNull final UUID connectionId,
                                            @NotNull final UUID personId,
                                            @NotNull final Instant since) {
        final List<String> paths = this.jdbc.query(PATHS, agent(connectionId, personId).addValue("document",
                documentId).addValue("since", time(since)), (result, number) ->
                Objects.requireNonNull(result.getString("path")));
        final Map<String, List<RecordedWrite>> writes = new LinkedHashMap<>();
        for (int start = 0; start < paths.size(); start += PER_QUERY) {
            this.jdbc.query(ROWS, new MapSqlParameterSource("document", documentId).addValue("paths",
                    paths.subList(start, Math.min(paths.size(), start + PER_QUERY))), result -> {
                        writes.computeIfAbsent(Objects.requireNonNull(result.getString("path")),
                                key -> new ArrayList<>()).add(recorded(result));
                    });
        }
        final Map<String, List<UnitWrite>> lasting = new LinkedHashMap<>();
        writes.forEach((path, all) -> lasting.put(path, RecordedWrite.lasting(all)));
        lasting.values().removeIf(List::isEmpty);
        return lasting;
    }

    /**
     * Returns every recorded write of a document at or below a path.
     *
     * @param documentId the document
     * @param path       the path, not the root
     * @return the writes per path, oldest first
     */
    @NotNull
    Map<String, List<RecordedWrite>> recordedUnder(@NotNull final UUID documentId, @NotNull final String path) {
        final Map<String, List<RecordedWrite>> writes = new LinkedHashMap<>();
        this.jdbc.query(ROWS_UNDER, new MapSqlParameterSource("document", documentId).addValue("path", path)
                .addValue("floor", ContentPaths.childFloor(path)).addValue("upper", ContentPaths.upperBound(path)),
                result -> {
                    writes.computeIfAbsent(Objects.requireNonNull(result.getString("path")), key -> new ArrayList<>())
                            .add(recorded(result));
                });
        return writes;
    }

    /**
     * Reads a row of the content history.
     *
     * @param result the result set at the row
     * @return the write with the time it started
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static RecordedWrite recorded(@NotNull final ResultSet result) throws SQLException {
        final Instant at = instant(result, "changed_at");
        return new RecordedWrite(new UnitWrite(result.getObject("user_id", UUID.class), Attribution.read(result), at,
                json(result.getString("old_value")), json(result.getString("new_value")),
                result.getObject("old_size") != null), ContentChangeRow.startedAt(
                Objects.requireNonNull(result.getObject("id", UUID.class)), at),
                ContentChangeKind.EDIT.label().equals(result.getString("kind")) && result.getObject("old_size") == null
                        && result.getObject("new_size") == null);
    }

    /**
     * Returns the newest recorded write of a document at or below a path.
     *
     * @param documentId the document
     * @param path       the path, not the root
     * @return the write, or {@code null} if the history has none
     */
    @Nullable
    UnitWrite newestUnder(@NotNull final UUID documentId, @NotNull final String path) {
        final List<UnitWrite> found = this.jdbc.query(NEWEST_UNDER, new MapSqlParameterSource("document", documentId)
                .addValue("path", path).addValue("floor", ContentPaths.childFloor(path))
                .addValue("upper", ContentPaths.upperBound(path)), (result, number) -> new UnitWrite(
                result.getObject("user_id", UUID.class), Attribution.read(result), instant(result, "changed_at"),
                json(result.getString("old_value")), json(result.getString("new_value")),
                result.getObject("old_size") != null));
        return found.isEmpty() ? null : found.getFirst();
    }

    /**
     * Returns the part keys an agent wrote in a document since a time.
     *
     * @param documentId   the document
     * @param connectionId the connection
     * @param personId     the person behind it
     * @param since        the start of the window
     * @return the keys, the head excluded
     */
    @NotNull
    @Unmodifiable
    Set<String> partKeys(@NotNull final UUID documentId,
                         @NotNull final UUID connectionId,
                         @NotNull final UUID personId,
                         @NotNull final Instant since) {
        return Set.copyOf(this.jdbc.query(KEYS, agent(connectionId, personId).addValue("document", documentId)
                .addValue("since", time(since)), (result, number) ->
                Objects.requireNonNull(result.getString("part_key"))));
    }

    /**
     * Returns every key a document ever stored under a prefix such as {@code objects/things/}.
     *
     * @param documentId the document
     * @param prefix     the prefix, ending with {@code /}
     * @return the keys
     */
    @NotNull
    @Unmodifiable
    Set<String> keysUnder(@NotNull final UUID documentId, @NotNull final String prefix) {
        final String to = prefix.substring(0, prefix.length() - 1) + (char) (prefix.charAt(prefix.length() - 1) + 1);
        return new LinkedHashSet<>(this.jdbc.query(KEYS_UNDER, new MapSqlParameterSource("document", documentId)
                .addValue("from", prefix).addValue("to", to), (result, number) ->
                Objects.requireNonNull(result.getString("part_key"))));
    }

    /**
     * Returns the states of some keys: the newest one before a time per key, and every one since.
     *
     * @param documentId the document
     * @param keys       the keys
     * @param since      the time
     * @return the states before the time, newest per key, and the states since, in the order they were stored
     */
    @NotNull
    States states(@NotNull final UUID documentId,
                  @NotNull final Collection<String> keys,
                  @NotNull final Instant since) {
        final List<String> all = List.copyOf(keys);
        final Map<String, PartState> before = new LinkedHashMap<>();
        final List<PartState> after = new ArrayList<>();
        for (int start = 0; start < all.size(); start += PER_QUERY) {
            final MapSqlParameterSource parameters = new MapSqlParameterSource("document", documentId).addValue("keys",
                    all.subList(start, Math.min(all.size(), start + PER_QUERY))).addValue("since", time(since));
            for (final PartState state : this.jdbc.query(BEFORE, parameters, (result, number) -> state(result))) {
                before.put(state.key(), state);
            }
            after.addAll(this.jdbc.query(STATES, parameters, (result, number) -> state(result)));
        }
        after.sort((left, right) -> {
            final int revision = Long.compare(left.revision(), right.revision());
            return revision != 0 ? revision : left.key().compareTo(right.key());
        });
        return new States(before, after);
    }

    /**
     * Returns the current content of some parts.
     *
     * @param documentId the document
     * @param keys       the keys
     * @return the content per key; parts that do not exist are missing
     */
    @NotNull
    Map<String, JsonNode> parts(@NotNull final UUID documentId, @NotNull final Collection<String> keys) {
        final List<String> all = List.copyOf(keys);
        final Map<String, JsonNode> parts = new LinkedHashMap<>();
        for (int start = 0; start < all.size(); start += PER_QUERY) {
            this.jdbc.query(PARTS, new MapSqlParameterSource("document", documentId).addValue("keys",
                    all.subList(start, Math.min(all.size(), start + PER_QUERY))), result -> {
                        parts.put(Objects.requireNonNull(result.getString("part_key")),
                                Objects.requireNonNull(json(result.getString("content"))));
                    });
        }
        return parts;
    }

    /**
     * Parses stored JSON text.
     *
     * @param text the text, or {@code null}
     * @return the tree, or {@code null} for {@code null}
     */
    @Nullable
    static JsonNode json(@Nullable final String text) {
        return text == null ? null : MAPPER.readTree(text);
    }

    /**
     * Returns the parameters that name an agent.
     *
     * @param connectionId the connection
     * @param personId     the person behind it
     * @return the parameters
     */
    @NotNull
    private static MapSqlParameterSource agent(@NotNull final UUID connectionId, @NotNull final UUID personId) {
        return new MapSqlParameterSource("connection", connectionId).addValue("person", personId);
    }

    /**
     * Reads a state.
     *
     * @param result the result set at the row
     * @return the state
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static PartState state(@NotNull final ResultSet result) throws SQLException {
        return new PartState(Objects.requireNonNull(result.getObject("id", UUID.class)),
                Objects.requireNonNull(result.getString("part_key")), result.getLong("revision"),
                result.getInt("data_version"), result.getString("content"), result.getObject("user_id", UUID.class),
                instant(result, "changed_at"), Objects.requireNonNull(result.getString("kind")),
                Attribution.read(result));
    }

    /**
     * Converts an instant for a {@code timestamp with time zone} column.
     *
     * @param instant the instant
     * @return the same instant in UTC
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
     * The stored states of some parts around a time.
     *
     * @param before the newest state before the time, per key
     * @param after  the states since the time, in the order they were stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record States(@NotNull Map<String, PartState> before, @NotNull List<PartState> after) {
    }
}
