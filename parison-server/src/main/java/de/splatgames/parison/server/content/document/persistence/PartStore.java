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

package de.splatgames.parison.server.content.document.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the parts of documents stored in parts, table {@code document_part}, and the states they had,
 * table {@code document_part_revision}.
 *
 * <h2>Why plain SQL</h2>
 * A document can have thousands of parts, and an import writes all of them; rows are written in JDBC batches and read
 * by key lists, never one entity at a time. Lists of keys are read in slices of {@value #KEYS_PER_QUERY}, so no
 * statement grows without bound.
 *
 * <h2>Order</h2>
 * Keys are compared as Java strings, and every list this store returns is sorted that way in Java, so the order does
 * not depend on a database's collation.
 *
 * <p>Every method runs in the caller's transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PartRow
 * @see PartState
 */
@Repository
public class PartStore {

    /**
     * The most keys one statement names.
     */
    static final int KEYS_PER_QUERY = 500;

    /**
     * Bounds a list of keys by its first and last one. The list alone is not enough for H2, which then compares the
     * key of every part the document has; the bounds let it read the piece of the primary key they lie in.
     */
    private static final String RANGE_OF_KEYS = "and part_key >= :first and part_key <= :last";

    /**
     * The columns of a part, without its content.
     */
    private static final String INFO_COLUMNS = "part_key, data_version, revision, content_hash, content_bytes, "
            + "save_id";

    /**
     * A page of the parts of a document after a key, without content, in key order; the column's collation orders
     * keys character by character on every database.
     */
    private static final String PAGE = "select " + INFO_COLUMNS + " from document_part where document_id = :document "
            + "and part_key > :after order by part_key limit :limit";

    /**
     * Some parts of a document, without content.
     */
    private static final String SOME_INFO = "select " + INFO_COLUMNS + " from document_part "
            + "where document_id = :document and part_key in (:keys) "
            + RANGE_OF_KEYS;

    /**
     * The total size of a document's parts.
     */
    private static final String TOTAL = "select coalesce(sum(content_bytes), 0) from document_part "
            + "where document_id = :document";

    /**
     * Replaces a part read in an older data version with its migration, only if it is still what was read.
     */
    private static final String STORE_MIGRATED = "update document_part set data_version = :dataVersion, "
            + "content = :content, content_hash = :hash, content_bytes = :bytes where document_id = :document "
            + "and part_key = :key and revision = :revision and data_version = :fromVersion";

    /**
     * Some parts of a document, with content.
     */
    private static final String SOME = "select " + INFO_COLUMNS + ", content from document_part "
            + "where document_id = :document and part_key in (:keys) "
            + RANGE_OF_KEYS;

    /**
     * Every part of a document, with content.
     */
    private static final String ALL = "select " + INFO_COLUMNS + ", content from document_part "
            + "where document_id = :document";

    /**
     * A page of the parts of a document between two keys, with content, in key order.
     */
    private static final String RANGE = "select " + INFO_COLUMNS + ", content from document_part "
            + "where document_id = :document and part_key > :after and part_key < :before order by part_key "
            + "limit :limit";

    /**
     * Adds a part.
     */
    private static final String INSERT = "insert into document_part (document_id, part_key, data_version, content, "
            + "revision, content_hash, content_bytes) values (:document, :key, :dataVersion, :content, :revision, "
            + ":hash, :bytes)";

    /**
     * Replaces a part.
     */
    private static final String UPDATE = "update document_part set data_version = :dataVersion, content = :content, "
            + "revision = :revision, content_hash = :hash, content_bytes = :bytes, save_id = null "
            + "where document_id = :document and part_key = :key";

    /**
     * Names the save that wrote the parts of one revision.
     */
    private static final String MARK_SAVE = "update document_part set save_id = :saveId "
            + "where document_id = :document and revision = :revision";

    /**
     * Removes a part.
     */
    private static final String DELETE = "delete from document_part where document_id = :document and part_key = :key";

    /**
     * The columns of a stored state.
     */
    private static final String STATE_COLUMNS = "id, part_key, revision, data_version, content, user_id, changed_at, "
            + "kind, " + Attribution.COLUMNS;

    /**
     * The length of a time window of stored states, in seconds; old states are thinned to one per window.
     */
    public static final long WINDOW_SECONDS = 600;

    /**
     * How long every stored state of a part is kept, before old states are thinned.
     */
    public static final Duration EXACT_STATES = Duration.ofDays(1);

    /**
     * Adds a stored state.
     */
    private static final String INSERT_STATE = "insert into document_part_revision (" + STATE_COLUMNS
            + ", document_id, time_window) values (:id, :key, :revision, :dataVersion, :content, :user, :changedAt, "
            + ":kind, " + Attribution.VALUES + ", :document, :window)";

    /**
     * The newest state of each of some keys, at or before a time.
     */
    private static final String STATE_AT = "select " + STATE_COLUMNS + " from (select " + STATE_COLUMNS
            + ", row_number() over (partition by part_key order by changed_at desc, id desc) as place "
            + "from document_part_revision where document_id = :document and changed_at <= :at%s) ranked "
            + "where place = 1";

    /**
     * Marks the states one live operation wrote under a part kind and layer as the slice of a stroke: the operation
     * is one document version, and its keys sort between {@code :from} (the target and a slash) and {@code :to}.
     */
    private static final String MARK_STROKE = "update document_part_revision set stroke_id = :stroke "
            + "where document_id = :document and revision = :revision and part_key >= :from and part_key < :to";

    /**
     * The parts a stroke wrote, each with the lowest and the highest document version of its states.
     */
    private static final String STROKE_PARTS = "select part_key, min(revision) as first_revision, "
            + "max(revision) as last_revision from document_part_revision where stroke_id = :stroke "
            + "and document_id = :document group by part_key";

    /**
     * The states of one part from the newest one below a first version, or from that version when there is none,
     * up to a last version, in version order; at most {@code :limit} rows.
     */
    private static final String STEPS = "select revision, content, stroke_id from document_part_revision "
            + "where document_id = :document and part_key = :key and revision <= :last and revision >= coalesce(("
            + "select max(revision) from document_part_revision where document_id = :document and part_key = :key "
            + "and revision < :first), :first) order by revision, changed_at, id limit :limit";

    /**
     * What makes a state count as somebody else's for a person: another account or none wrote it, an agent did, or it
     * is so old that states of several people may have been thinned into it.
     */
    private static final String OTHERS = "(user_id is null or user_id <> :person or agent_connection_id is not null "
            + "or changed_at < :exact)";

    /**
     * The parts among some keys that have a state of somebody else after a version.
     */
    private static final String CONTESTED = "select distinct part_key from document_part_revision "
            + "where document_id = :document and part_key in (:keys) " + RANGE_OF_KEYS + " and revision > :seen and "
            + OTHERS;

    /**
     * The states of one part after a version, with the newest one at or before it, in version order.
     */
    private static final String LATER = "select revision, data_version, content, case when " + OTHERS
            + " then 1 else 0 end as others from document_part_revision where document_id = :document "
            + "and part_key = :key and revision >= coalesce((select max(revision) from document_part_revision "
            + "where document_id = :document and part_key = :key and revision <= :seen), 0) "
            + "order by revision, changed_at, id limit :limit";

    /**
     * Removes the states older than a time, except the newest older one of each part, which still describes the
     * part at every time from the cutoff on.
     */
    private static final String PRUNE = "delete from document_part_revision where changed_at < :cutoff and exists ("
            + "select 1 from document_part_revision newer where newer.document_id = document_part_revision.document_id "
            + "and newer.part_key = document_part_revision.part_key and newer.changed_at < :cutoff "
            + "and (newer.changed_at > document_part_revision.changed_at "
            + "or (newer.changed_at = document_part_revision.changed_at and newer.id > document_part_revision.id)))";

    /**
     * Removes the states older than a time that the next state of the same part replaces: in the same time window and
     * by the same agent and tool call, or both without an agent. A state an agent wrote between two of its person's
     * states, or the reverse, stays, so what an agent did can always be told apart from what the person did.
     */
    private static final String THIN = "delete from document_part_revision where id in (select id from (select id, "
            + "changed_at, time_window, agent_connection_id, agent_call_id, "
            + "lead(id) over (partition by document_id, part_key order by changed_at, id) as next_id, "
            + "lead(time_window) over (partition by document_id, part_key order by changed_at, id) as next_window, "
            + "lead(agent_connection_id) over (partition by document_id, part_key order by changed_at, id) "
            + "as next_connection, "
            + "lead(agent_call_id) over (partition by document_id, part_key order by changed_at, id) as next_call "
            + "from document_part_revision) ordered where changed_at < :cutoff and next_id is not null "
            + "and next_window = time_window and next_connection is not distinct from agent_connection_id "
            + "and next_call is not distinct from agent_call_id)";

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
    public PartStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Lists a page of the parts of a document without their content.
     *
     * @param documentId the document
     * @param after      only keys after this one, or the empty text for the first page
     * @param limit      the most parts to return
     * @return the parts sorted by key, each with an empty content
     * @throws NullPointerException if {@code documentId} or {@code after} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> page(@NotNull final UUID documentId, @NotNull final String after, final int limit) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(after, "after");
        return sorted(this.jdbc.query(PAGE, new MapSqlParameterSource("document", documentId).addValue("after", after)
                .addValue("limit", limit), (result, row) -> part(result, false)));
    }

    /**
     * Lists some parts of a document without their content.
     *
     * @param documentId the document
     * @param keys       the keys; keys without a part are left out of the result
     * @return the parts that exist, sorted by key, each with an empty content
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> sizes(@NotNull final UUID documentId, @NotNull final Collection<String> keys) {
        Objects.requireNonNull(documentId, "documentId");
        final List<String> all = List.copyOf(keys);
        final List<PartRow> rows = new ArrayList<>(all.size());
        for (int start = 0; start < all.size(); start += KEYS_PER_QUERY) {
            rows.addAll(this.jdbc.query(SOME_INFO, keys(documentId,
                    all.subList(start, Math.min(all.size(), start + KEYS_PER_QUERY))),
                    (result, row) -> part(result, false)));
        }
        return sorted(rows);
    }

    /**
     * Returns the total size of a document's parts.
     *
     * @param documentId the document
     * @return the sum of the parts' sizes in UTF-8 bytes; 0 without parts
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    public long totalBytes(@NotNull final UUID documentId) {
        Objects.requireNonNull(documentId, "documentId");
        final Long total = this.jdbc.queryForObject(TOTAL, new MapSqlParameterSource("document", documentId),
                Long.class);
        return total == null ? 0 : total;
    }

    /**
     * Reads some parts of a document with their content.
     *
     * @param documentId the document
     * @param keys       the keys; keys without a part are left out of the result
     * @return the parts that exist, sorted by key
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> read(@NotNull final UUID documentId, @NotNull final Collection<String> keys) {
        Objects.requireNonNull(documentId, "documentId");
        final List<String> all = List.copyOf(keys);
        final List<PartRow> rows = new ArrayList<>(all.size());
        for (int start = 0; start < all.size(); start += KEYS_PER_QUERY) {
            rows.addAll(this.jdbc.query(SOME, keys(documentId,
                    all.subList(start, Math.min(all.size(), start + KEYS_PER_QUERY))),
                    (result, row) -> part(result, true)));
        }
        return sorted(rows);
    }

    /**
     * Reads a page of the parts of a document whose keys lie strictly between two keys, with their content, in key
     * order.
     *
     * @param documentId the document
     * @param after      only keys after this one
     * @param before     only keys before this one
     * @param limit      the most parts to return
     * @return the parts sorted by key
     * @throws NullPointerException if {@code documentId}, {@code after} or {@code before} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> range(@NotNull final UUID documentId,
                               @NotNull final String after,
                               @NotNull final String before,
                               final int limit) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("document", Objects.requireNonNull(
                documentId, "documentId")).addValue("after", Objects.requireNonNull(after, "after"))
                .addValue("before", Objects.requireNonNull(before, "before")).addValue("limit", limit);
        return sorted(this.jdbc.query(RANGE, parameters, (result, row) -> part(result, true)));
    }

    /**
     * Reads every part of a document with its content.
     *
     * @param documentId the document
     * @return the parts sorted by key
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> readAll(@NotNull final UUID documentId) {
        Objects.requireNonNull(documentId, "documentId");
        return sorted(this.jdbc.query(ALL, new MapSqlParameterSource("document", documentId),
                (result, row) -> part(result, true)));
    }

    /**
     * Writes parts of a document: adds the new ones, replaces the existing ones and removes those without content,
     * each kind of statement in one batch.
     *
     * @param documentId the document
     * @param writes     the parts to write, each with its content, or with {@code null} content to remove it
     * @param existing   the keys of the parts that exist before the write
     * @throws NullPointerException if an argument is {@code null}
     */
    public void write(@NotNull final UUID documentId,
                      @NotNull final Collection<PartRow> writes,
                      @NotNull final Collection<String> existing) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(existing, "existing");
        final List<SqlParameterSource> inserts = new ArrayList<>();
        final List<SqlParameterSource> updates = new ArrayList<>();
        final List<SqlParameterSource> deletes = new ArrayList<>();
        for (final PartRow row : writes) {
            final MapSqlParameterSource values = new MapSqlParameterSource("document", documentId)
                    .addValue("key", row.key());
            if (row.content() == null) {
                if (existing.contains(row.key())) {
                    deletes.add(values);
                }
                continue;
            }
            values.addValue("dataVersion", row.dataVersion()).addValue("content", row.content())
                    .addValue("revision", row.revision()).addValue("hash", row.hash())
                    .addValue("bytes", row.bytes());
            (existing.contains(row.key()) ? updates : inserts).add(values);
        }
        batch(DELETE, deletes);
        batch(UPDATE, updates);
        batch(INSERT, inserts);
    }

    /**
     * Records the id its client gave a save at every part the save wrote.
     *
     * <p>{@link #write} stores a part without an id, so a part written by anything else, such as a live edit, names
     * no save. A save's parts are exactly those whose revision is the version the save produced.
     *
     * @param documentId the document
     * @param revision   the version the save produced
     * @param saveId     the id the client gave the save
     * @return the number of parts the save wrote
     * @throws NullPointerException if {@code documentId} or {@code saveId} is {@code null}
     */
    public int markSaved(@NotNull final UUID documentId, final long revision, @NotNull final String saveId) {
        return this.jdbc.update(MARK_SAVE, new MapSqlParameterSource("document", Objects.requireNonNull(documentId,
                "documentId")).addValue("revision", revision).addValue("saveId", Objects.requireNonNull(saveId,
                "saveId")));
    }

    /**
     * Stores parts that were migrated to a newer data version, keeping their revisions: a migration is no change by
     * anyone.
     *
     * <p>Each migration is stored only while the row still has the revision and the data version it was read with, so
     * a save that wrote the part in between is never overwritten; such a migration is dropped, and the part is
     * migrated again when it is read next.
     *
     * @param documentId the document
     * @param migrated   the parts with their migrated content, the revision they were read with, and the data
     *                   version they were read in
     * @return the number of migrations stored
     * @throws NullPointerException if an argument is {@code null}
     */
    public int storeMigrated(@NotNull final UUID documentId, @NotNull final Collection<Migrated> migrated) {
        Objects.requireNonNull(documentId, "documentId");
        final List<SqlParameterSource> updates = new ArrayList<>();
        for (final Migrated part : migrated) {
            final PartRow row = part.row();
            updates.add(new MapSqlParameterSource("document", documentId).addValue("key", row.key())
                    .addValue("dataVersion", row.dataVersion()).addValue("content", row.content())
                    .addValue("revision", row.revision()).addValue("hash", row.hash())
                    .addValue("bytes", row.bytes()).addValue("fromVersion", part.fromVersion()));
        }
        if (updates.isEmpty()) {
            return 0;
        }
        int stored = 0;
        for (final int count : this.jdbc.batchUpdate(STORE_MIGRATED, updates.toArray(SqlParameterSource[]::new))) {
            stored += Math.max(count, 0);
        }
        return stored;
    }

    /**
     * Adds stored states in one batch.
     *
     * <p>A state keeps the agent it names; a state that names none gets the agent acting for its person now, if any,
     * so every save an agent makes is stored as the agent's.
     *
     * @param documentId the document
     * @param states     the states
     * @throws NullPointerException if an argument is {@code null}
     */
    public void insertStates(@NotNull final UUID documentId, @NotNull final Collection<PartState> states) {
        Objects.requireNonNull(documentId, "documentId");
        final List<SqlParameterSource> inserts = new ArrayList<>();
        for (final PartState state : states) {
            final Attribution attribution = state.attribution().isNone() ? Attribution.forPerson(state.userId())
                    : state.attribution();
            inserts.add(attribution.bind(new MapSqlParameterSource("document", documentId)).addValue("id", state.id())
                    .addValue("key", state.key()).addValue("revision", state.revision())
                    .addValue("dataVersion", state.dataVersion()).addValue("content", state.content())
                    .addValue("user", state.userId()).addValue("changedAt", time(state.changedAt()))
                    .addValue("kind", state.kind())
                    .addValue("window", state.changedAt().getEpochSecond() / WINDOW_SECONDS));
        }
        this.batch(INSERT_STATE, inserts);
    }

    /**
     * Returns the newest stored state of each key at or before a time.
     *
     * @param documentId the document
     * @param keys       the keys to look at, or {@code null} for every key the document ever had
     * @param at         the time
     * @return the newest state per key; keys without a state at or before the time are missing
     * @throws NullPointerException if {@code documentId} or {@code at} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<String, PartState> statesAt(@NotNull final UUID documentId,
                                           @Nullable final Collection<String> keys,
                                           @NotNull final Instant at) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(at, "at");
        final Map<String, PartState> states = new HashMap<>();
        if (keys == null) {
            for (final PartState state : this.jdbc.query(STATE_AT.formatted(""), new MapSqlParameterSource(
                    "document", documentId).addValue("at", time(at)), (result, row) -> state(result))) {
                states.put(state.key(), state);
            }
            return Map.copyOf(states);
        }
        final List<String> all = List.copyOf(keys);
        for (int start = 0; start < all.size(); start += KEYS_PER_QUERY) {
            for (final PartState state : this.jdbc.query(STATE_AT.formatted(" and part_key in (:keys)"),
                    new MapSqlParameterSource("document", documentId).addValue("at", time(at)).addValue("keys",
                            all.subList(start, Math.min(all.size(), start + KEYS_PER_QUERY))),
                    (result, row) -> state(result))) {
                states.put(state.key(), state);
            }
        }
        return Map.copyOf(states);
    }

    /**
     * Marks the states one live operation wrote under a part kind and layer as a slice of a stroke, in the
     * operation's transaction, so the stroke's cells can later be read from exactly its own states.
     *
     * @param documentId the document
     * @param revision   the document version the operation raised to
     * @param target     the part kind and layer, as {@code tiles/ground}
     * @param stroke     the stroke journal entry's id
     * @return the number of states marked
     * @throws NullPointerException if an argument is {@code null}
     */
    public int markStroke(@NotNull final UUID documentId,
                          final long revision,
                          @NotNull final String target,
                          @NotNull final UUID stroke) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(stroke, "stroke");
        return this.jdbc.update(MARK_STROKE, new MapSqlParameterSource("document", documentId)
                .addValue("revision", revision).addValue("from", target + "/").addValue("to", target + "0")
                .addValue("stroke", stroke));
    }

    /**
     * Returns the parts a stroke wrote, with the lowest and the highest document version of the states it wrote.
     *
     * @param documentId the document
     * @param stroke     the stroke journal entry's id
     * @return the versions per key, as {@code [first, last]}; empty when no state of the stroke is kept
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<String, long[]> strokeParts(@NotNull final UUID documentId, @NotNull final UUID stroke) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(stroke, "stroke");
        final Map<String, long[]> parts = new TreeMap<>();
        this.jdbc.query(STROKE_PARTS, new MapSqlParameterSource("document", documentId).addValue("stroke", stroke),
                result -> {
                    parts.put(Objects.requireNonNull(result.getString("part_key")),
                            new long[] {result.getLong("first_revision"), result.getLong("last_revision")});
                });
        return Collections.unmodifiableMap(parts);
    }

    /**
     * Returns the states of one part around a stroke: the newest state below the stroke's first version of the part,
     * if there is one, and every state from there up to its last version, in version order.
     *
     * @param documentId the document
     * @param key        the part key
     * @param first      the stroke's first version of the part
     * @param last       the stroke's last version of the part
     * @param limit      the most states to read
     * @return the states, at most {@code limit}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Step> steps(@NotNull final UUID documentId,
                            @NotNull final String key,
                            final long first,
                            final long last,
                            final int limit) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(key, "key");
        return List.copyOf(this.jdbc.query(STEPS, new MapSqlParameterSource("document", documentId)
                .addValue("key", key).addValue("first", first).addValue("last", last).addValue("limit", limit),
                (result, row) -> new Step(result.getLong("revision"), result.getString("content"),
                        result.getObject("stroke_id", UUID.class))));
    }

    /**
     * One stored state of a part, as a stroke's cells are read from it.
     *
     * @param revision the document version that wrote it
     * @param content  the part's text, or {@code null} where the part was removed
     * @param stroke   the stroke journal entry whose slice wrote it, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Step(long revision, @Nullable String content, @Nullable UUID stroke) {
    }

    /**
     * Finds the parts somebody else wrote after a document version, without loading them.
     *
     * @param documentId the document
     * @param keys       the part keys
     * @param seen       the version
     * @param person     the account whose own states are not somebody else's
     * @param exact      the time from which on every state is kept; an older one counts as somebody else's
     * @return the keys of those parts, sorted
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Set<String> contested(@NotNull final UUID documentId,
                                 @NotNull final Collection<String> keys,
                                 final long seen,
                                 @NotNull final UUID person,
                                 @NotNull final Instant exact) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(exact, "exact");
        final List<String> all = List.copyOf(keys);
        final Set<String> contested = new TreeSet<>();
        for (int start = 0; start < all.size(); start += KEYS_PER_QUERY) {
            contested.addAll(this.jdbc.queryForList(CONTESTED, keys(documentId,
                    all.subList(start, Math.min(all.size(), start + KEYS_PER_QUERY))).addValue("seen", seen)
                    .addValue("person", person).addValue("exact", time(exact)), String.class));
        }
        return Collections.unmodifiableSet(contested);
    }

    /**
     * Returns the states of one part after a document version.
     *
     * @param documentId the document
     * @param key        the part key
     * @param seen       the version
     * @param person     the account whose own states are not somebody else's
     * @param exact      the time from which on every state is kept; an older one counts as somebody else's
     * @param limit      the most states to read
     * @return the newest state at or before the version, if there is one, and those after it, in version order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Later> later(@NotNull final UUID documentId,
                             @NotNull final String key,
                             final long seen,
                             @NotNull final UUID person,
                             @NotNull final Instant exact,
                             final int limit) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(exact, "exact");
        return List.copyOf(this.jdbc.query(LATER, new MapSqlParameterSource("document", documentId)
                .addValue("key", key).addValue("seen", seen).addValue("person", person)
                .addValue("exact", time(exact)).addValue("limit", limit),
                (result, row) -> new Later(result.getLong("revision"), result.getInt("data_version"),
                        result.getString("content"), result.getInt("others") != 0)));
    }

    /**
     * One stored state of a part, as it tells what somebody else changed since a version.
     *
     * @param revision    the document version that wrote it
     * @param dataVersion the data version of the content
     * @param content     the part's text, or {@code null} where the part was removed
     * @param others      whether it counts as somebody else's
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Later(long revision, int dataVersion, @Nullable String content, boolean others) {
    }

    /**
     * Removes the stored states older than the retention, keeping the newest older state of every part, and thins
     * the states older than a second time to the newest one per part and time window.
     *
     * @param cutoff the start of the retention
     * @param exact  the time from which on every state is kept
     * @return the number of removed states
     * @throws NullPointerException if an argument is {@code null}
     */
    public int pruneStates(@NotNull final Instant cutoff, @NotNull final Instant exact) {
        Objects.requireNonNull(cutoff, "cutoff");
        Objects.requireNonNull(exact, "exact");
        return this.jdbc.update(PRUNE, new MapSqlParameterSource("cutoff", time(cutoff)))
                + this.jdbc.update(THIN, new MapSqlParameterSource("cutoff", time(exact)));
    }

    /**
     * A part migrated to a newer data version, with what it was read as.
     *
     * @param row         the part with its migrated content and the revision it was read with
     * @param fromVersion the data version it was read in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Migrated(@NotNull PartRow row, int fromVersion) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code row} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Migrated {
            Objects.requireNonNull(row, "row");
        }
    }

    /**
     * Runs one statement for every parameter set in one batch.
     *
     * @param statement  the statement
     * @param parameters the parameter sets; nothing runs for none
     */
    private void batch(@NotNull final String statement, @NotNull final List<SqlParameterSource> parameters) {
        if (!parameters.isEmpty()) {
            this.jdbc.batchUpdate(statement, parameters.toArray(SqlParameterSource[]::new));
        }
    }

    /**
     * Returns the parameters of a statement that reads some parts by their keys.
     *
     * @param documentId the document
     * @param keys       the part keys, at least one
     * @return the document, the keys, and the first and last of them in key order
     */
    @NotNull
    private static MapSqlParameterSource keys(@NotNull final UUID documentId, @NotNull final List<String> keys) {
        return new MapSqlParameterSource("document", documentId).addValue("keys", keys)
                .addValue("first", Collections.min(keys)).addValue("last", Collections.max(keys));
    }

    /**
     * Sorts parts by key.
     *
     * @param rows the parts
     * @return the parts sorted by key
     */
    @NotNull
    @Unmodifiable
    private static List<PartRow> sorted(@NotNull final List<PartRow> rows) {
        final List<PartRow> copy = new ArrayList<>(rows);
        copy.sort(Comparator.comparing(PartRow::key));
        return List.copyOf(copy);
    }

    /**
     * Reads a part.
     *
     * @param result      the result set at the row
     * @param withContent whether the row has the content column
     * @return the part; with an empty content when the content was not read
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static PartRow part(@NotNull final ResultSet result, final boolean withContent) throws SQLException {
        return new PartRow(Objects.requireNonNull(result.getString("part_key")), result.getInt("data_version"),
                withContent ? result.getString("content") : "", result.getLong("revision"),
                Objects.requireNonNull(result.getString("content_hash")), result.getInt("content_bytes"),
                result.getString("save_id"));
    }

    /**
     * Reads a stored state.
     *
     * @param result the result set at the row
     * @return the state
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static PartState state(@NotNull final ResultSet result) throws SQLException {
        return new PartState(result.getObject("id", UUID.class), Objects.requireNonNull(result.getString("part_key")),
                result.getLong("revision"), result.getInt("data_version"), result.getString("content"),
                result.getObject("user_id", UUID.class), Objects.requireNonNull(result.getObject("changed_at",
                        OffsetDateTime.class)).toInstant(), Objects.requireNonNull(result.getString("kind")),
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
}
