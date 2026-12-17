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

package de.splatgames.parison.server.content.problem.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes problems and runs, and reads the documents and the reference rows the checks look at.
 *
 * <p>Every method runs in the caller's transaction, if there is one. A run's rows are replaced as a whole: the run row
 * and all problems of its source and subject go, and the new ones come in, so a reader inside a transaction never sees
 * half of two runs.
 *
 * <p>Problems and runs refer to documents, and a deletion takes them along. Who deletes a document locks it first and
 * its problems after that, so a transaction that writes problems calls {@link #hold(UUID, String, String, Collection)}
 * before it touches a row; written the other way round, the two would wait for each other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ProblemStore {

    /**
     * The part key of the reference rows that comments hold; those are no references of the document's content.
     */
    private static final String COMMENTS = "@comments";

    /**
     * The subject key of a project check's run, which has no subject document.
     */
    public static final String PROJECT = "";

    /**
     * The most documents one statement locks.
     */
    private static final int HELD_AT_ONCE = 1000;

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
    public ProblemStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Lists the documents of a project without their content.
     *
     * @param projectId the project
     * @return the documents, ordered by id
     */
    @NotNull
    @Unmodifiable
    public List<Listed> documents(@NotNull final UUID projectId) {
        return List.copyOf(this.jdbc.query("select id, module_id, type_name, name, folder_id, version from document "
                + "where project_id = :project order by id", new MapSqlParameterSource("project", projectId),
                (row, number) -> new Listed(row.getObject(1, UUID.class), row.getString(2), row.getString(3),
                        row.getString(4), row.getObject(5, UUID.class), row.getLong(6))));
    }

    /**
     * Tells whether a document of a project is stored at a version.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param version    the version
     * @return {@code true} if the document is in the project at that version
     */
    public boolean holds(@NotNull final UUID projectId, @NotNull final UUID documentId, final long version) {
        return !this.jdbc.queryForList("select id from document where id = :id and project_id = :project and version "
                + "= :version", new MapSqlParameterSource("id", documentId).addValue("project", projectId)
                .addValue("version", version), UUID.class).isEmpty();
    }

    /**
     * Lists the modules a project uses.
     *
     * @param projectId the project
     * @return the module ids
     */
    @NotNull
    @Unmodifiable
    public Set<String> modules(@NotNull final UUID projectId) {
        return Set.copyOf(this.jdbc.queryForList("select module_id from project_module where project_id = :project",
                new MapSqlParameterSource("project", projectId), String.class));
    }

    /**
     * Lists the reference rows of the content of a project's documents whose kind is one of some kinds; rows the
     * comments on documents hold are left out.
     *
     * @param projectId the project
     * @param kinds     the kind ids
     * @return the rows, ordered by document, part and path
     */
    @NotNull
    @Unmodifiable
    public List<IndexRow> references(@NotNull final UUID projectId, @NotNull final Collection<String> kinds) {
        if (kinds.isEmpty()) {
            return List.of();
        }
        return List.copyOf(this.jdbc.query("select document_id, part_key, path, target_kind, target_id from "
                + "reference where project_id = :project and target_kind in (:kinds) and part_key <> :comments "
                + "order by document_id, part_key, path", new MapSqlParameterSource("project", projectId)
                .addValue("kinds", List.copyOf(kinds)).addValue("comments", COMMENTS), (row, number) ->
                new IndexRow(row.getObject(1, UUID.class), row.getString(2), row.getString(3), row.getString(4),
                        row.getString(5))));
    }

    /**
     * Returns the runs of a project.
     *
     * @param projectId the project
     * @return the runs by source and subject key
     */
    @NotNull
    @Unmodifiable
    public Map<RunKey, Run> runs(@NotNull final UUID projectId) {
        final Map<RunKey, Run> runs = new HashMap<>();
        this.jdbc.query("select source, subject_key, stamp, computed_at, failure, read_types from problem_run where "
                + "project_id = :project", new MapSqlParameterSource("project", projectId), row -> {
                    final RunKey key = new RunKey(row.getString(1), row.getString(2));
                    runs.put(key, new Run(key, row.getString(3), row.getTimestamp(4).toInstant(),
                            row.getString(5), reads(row.getString(6))));
                });
        return Map.copyOf(runs);
    }

    /**
     * Keeps the project and every document that the stored and the new rows of a check refer to from being deleted
     * until the caller's transaction ends, without waiting for anyone.
     *
     * <p>If one of them is locked by someone else or is gone, the caller must write nothing and try again later: a
     * deletion never finds the checks in its way for longer than one short transaction.
     *
     * @param projectId  the project
     * @param source     the check
     * @param subjectKey the subject key of the run, or {@code null} for every run of the check
     * @param more       the documents the new rows refer to
     * @return {@code true} if all are held and the rows may be written
     */
    public boolean hold(@NotNull final UUID projectId,
                        @NotNull final String source,
                        @Nullable final String subjectKey,
                        @NotNull final Collection<UUID> more) {
        // The weakest lock that keeps a row from being deleted lets others save the document meanwhile; H2 has only
        // the strong one.
        final String lock = this.postgres() ? " for key share skip locked" : " for update skip locked";
        if (this.jdbc.queryForList("select id from project where id = :project" + lock,
                new MapSqlParameterSource("project", projectId), UUID.class).isEmpty()) {
            return false;
        }
        final MapSqlParameterSource where = new MapSqlParameterSource("project", projectId)
                .addValue("source", source).addValue("subject", subjectKey);
        final String rows = " where project_id = :project and source = :source"
                + (subjectKey == null ? "" : " and subject_key = :subject");
        final Set<UUID> documents = new HashSet<>(more);
        documents.addAll(this.jdbc.queryForList("select distinct document_id from problem" + rows, where,
                UUID.class));
        documents.addAll(this.jdbc.queryForList("select subject_id from problem_run" + rows
                + " and subject_id is not null", where, UUID.class));
        final List<UUID> ids = List.copyOf(documents);
        for (int from = 0; from < ids.size(); from += HELD_AT_ONCE) {
            final List<UUID> some = ids.subList(from, Math.min(ids.size(), from + HELD_AT_ONCE));
            if (this.jdbc.queryForList("select id from document where id in (:ids)" + lock,
                    new MapSqlParameterSource("ids", some), UUID.class).size() < some.size()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether the database is PostgreSQL.
     *
     * @return {@code true} for PostgreSQL, {@code false} for H2
     */
    private boolean postgres() {
        return Boolean.TRUE.equals(this.jdbc.getJdbcOperations().execute((ConnectionCallback<Boolean>) connection ->
                "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())));
    }

    /**
     * Replaces what a run found: its run row and every problem of its source and subject.
     *
     * @param projectId the project
     * @param key       the run's source and subject key
     * @param subject   the subject document, or {@code null} for a project check
     * @param stamp     what the run checked
     * @param reads     the document types the run read, as {@code module/name}, or {@code null} for a project check
     * @param at        when it ran
     * @param problems  the problems it found, in order
     */
    public void replace(@NotNull final UUID projectId,
                        @NotNull final RunKey key,
                        @Nullable final UUID subject,
                        @NotNull final String stamp,
                        @Nullable final Set<String> reads,
                        @NotNull final Instant at,
                        @NotNull final List<Found> problems) {
        final MapSqlParameterSource where = new MapSqlParameterSource("project", projectId)
                .addValue("source", key.source()).addValue("subject", key.subject());
        this.jdbc.update("delete from problem where project_id = :project and source = :source and subject_key = "
                + ":subject", where);
        this.mark(projectId, key, subject, stamp, reads, at, null);
        if (problems.isEmpty()) {
            return;
        }
        final List<SqlParameterSource> rows = new ArrayList<>(problems.size());
        for (int ordinal = 0; ordinal < problems.size(); ordinal++) {
            final Found found = problems.get(ordinal);
            rows.add(new MapSqlParameterSource("project", projectId).addValue("source", key.source())
                    .addValue("subject", key.subject()).addValue("ordinal", ordinal)
                    .addValue("document", found.documentId()).addValue("code", found.code())
                    .addValue("severity", found.severity()).addValue("message", found.message())
                    .addValue("path", found.path()).addValue("fixes", found.fixes())
                    .addValue("mentions", found.mentions()).addValue("translations", found.translations())
                    .addValue("version", found.documentVersion()).addValue("at", Timestamp.from(at)));
        }
        this.jdbc.batchUpdate("insert into problem (project_id, source, subject_key, ordinal, document_id, code, "
                + "severity, message, path, fixes, mentions, translations, document_version, computed_at)"
                + " values (:project, :source, :subject, :ordinal, :document, :code, :severity, :message, :path,"
                + " :fixes, :mentions, :translations, :version, :at)",
                rows.toArray(SqlParameterSource[]::new));
    }

    /**
     * Writes a run row alone, leaving the problems of the run as they are; for a run that failed.
     *
     * @param projectId the project
     * @param key       the run's source and subject key
     * @param subject   the subject document, or {@code null} for a project check
     * @param stamp     what the run checked
     * @param reads     the document types the run read, as {@code module/name}, or {@code null} for a project check
     * @param at        when it ran
     * @param failure   why it failed, or {@code null} if it did not
     */
    public void mark(@NotNull final UUID projectId,
                     @NotNull final RunKey key,
                     @Nullable final UUID subject,
                     @NotNull final String stamp,
                     @Nullable final Set<String> reads,
                     @NotNull final Instant at,
                     @Nullable final String failure) {
        final MapSqlParameterSource run = new MapSqlParameterSource("project", projectId)
                .addValue("source", key.source()).addValue("subject", key.subject()).addValue("id", subject)
                .addValue("stamp", stamp).addValue("reads", reads == null ? null : reads(reads))
                .addValue("at", Timestamp.from(at))
                .addValue("failure", failure == null ? null : failure.substring(0, Math.min(failure.length(), 500)));
        this.jdbc.update("delete from problem_run where project_id = :project and source = :source and subject_key = "
                + ":subject", run);
        this.jdbc.update("insert into problem_run (project_id, source, subject_key, subject_id, stamp, read_types, "
                + "computed_at, failure) values (:project, :source, :subject, :id, :stamp, :reads, :at, :failure)",
                run);
    }

    /**
     * Writes document types as stored: sorted, each followed by one space; no types are the empty text.
     *
     * @param reads the types, as {@code module/name}
     * @return the text
     */
    @NotNull
    private static String reads(@NotNull final Set<String> reads) {
        final StringBuilder text = new StringBuilder();
        new TreeSet<>(reads).forEach(type -> text.append(type).append(' '));
        return text.toString();
    }

    /**
     * Reads document types as stored.
     *
     * @param text the text, or {@code null} if none were stored
     * @return the types, or {@code null} if none were stored
     */
    @Nullable
    @Unmodifiable
    private static Set<String> reads(@Nullable final String text) {
        if (text == null) {
            return null;
        }
        final Set<String> reads = new HashSet<>();
        int start = 0;
        for (int end = text.indexOf(' '); end >= 0; end = text.indexOf(' ', start)) {
            if (end > start) {
                reads.add(text.substring(start, end));
            }
            start = end + 1;
        }
        if (start < text.length()) {
            reads.add(text.substring(start));
        }
        return Set.copyOf(reads);
    }

    /**
     * Removes the runs and problems of sources that are no longer declared; a source with a document someone else has
     * locked is left as it is.
     *
     * @param projectId the project
     * @param sources   the sources still declared
     * @return {@code true} if none is left, {@code false} if a source was left for a later try
     */
    public boolean keepOnly(@NotNull final UUID projectId, @NotNull final Set<String> sources) {
        final List<String> stored = this.jdbc.queryForList("select distinct source from problem_run where project_id "
                + "= :project", new MapSqlParameterSource("project", projectId), String.class);
        boolean complete = true;
        for (final String source : stored) {
            if (sources.contains(source)) {
                continue;
            }
            if (this.hold(projectId, source, null, List.of())) {
                final MapSqlParameterSource where = new MapSqlParameterSource("project", projectId)
                        .addValue("source", source);
                this.jdbc.update("delete from problem where project_id = :project and source = :source", where);
                this.jdbc.update("delete from problem_run where project_id = :project and source = :source", where);
            } else {
                complete = false;
            }
        }
        return complete;
    }

    /**
     * Lists the stored problems of a project, or of one document.
     *
     * @param projectId  the project
     * @param documentId the document, or {@code null} for every document
     * @return the problems, ordered by document, source, subject and order of report
     */
    @NotNull
    @Unmodifiable
    public List<Stored> problems(@NotNull final UUID projectId, @Nullable final UUID documentId) {
        final MapSqlParameterSource where = new MapSqlParameterSource("project", projectId)
                .addValue("document", documentId);
        return List.copyOf(this.jdbc.query("select source, subject_key, document_id, code, severity, message, path, "
                + "fixes, document_version, computed_at, mentions, translations from problem"
                + " where project_id = :project"
                + (documentId == null ? "" : " and document_id = :document")
                + " order by document_id, source, subject_key, ordinal", where, (row, number) -> new Stored(
                new RunKey(row.getString(1), row.getString(2)), row.getObject(3, UUID.class), row.getString(4),
                row.getString(5), row.getString(6), row.getString(7), row.getString(8), row.getString(11),
                row.getString(12), row.getLong(9), row.getTimestamp(10).toInstant())));
    }

    /**
     * A document of a project without its content.
     *
     * @param id       the document id
     * @param moduleId its module
     * @param typeName its type
     * @param name     its name
     * @param folderId its folder, or {@code null} at the top
     * @param version  its version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Listed(@NotNull UUID id,
                         @NotNull String moduleId,
                         @NotNull String typeName,
                         @NotNull String name,
                         @Nullable UUID folderId,
                         long version) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code folderId} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Listed {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(moduleId, "moduleId");
            Objects.requireNonNull(typeName, "typeName");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * A row of the reference index.
     *
     * @param documentId the document that holds the reference
     * @param partKey    the part it sits in, {@code @whole} or {@code @head} for content outside parts
     * @param path       where in the part it sits, as a JSON pointer
     * @param kind       the kind id
     * @param target     the target id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record IndexRow(@NotNull UUID documentId,
                           @NotNull String partKey,
                           @NotNull String path,
                           @NotNull String kind,
                           @NotNull String target) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IndexRow {
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(partKey, "partKey");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * What names a run: the check that runs and the document it runs on.
     *
     * @param source  the check, such as {@code document:acme.cast/character} or {@code project:acme.cast#0}
     * @param subject the subject document's id as text, or {@link #PROJECT} for a project check
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RunKey(@NotNull String source, @NotNull String subject) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RunKey {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(subject, "subject");
        }
    }

    /**
     * The last run of a check.
     *
     * @param key        the run's source and subject
     * @param stamp      what it checked
     * @param computedAt when it ran
     * @param failure    why it failed, or {@code null} if it did not
     * @param reads      the document types a document check run read, as {@code module/name}, also when it failed;
     *                   {@code null} for a project check and for a run stored before they were kept
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Run(@NotNull RunKey key, @NotNull String stamp, @NotNull Instant computedAt,
                      @Nullable String failure, @Nullable @Unmodifiable Set<String> reads) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code failure} and {@code reads} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Run {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(stamp, "stamp");
            Objects.requireNonNull(computedAt, "computedAt");
        }
    }

    /**
     * A problem a run found, about to be stored.
     *
     * @param documentId      where it lies
     * @param code            its code
     * @param severity        its severity's name
     * @param message         its message
     * @param path            the path inside the document, as text
     * @param fixes           its fixes as JSON text, or {@code null} for none
     * @param mentions        the words of other documents its message names, as JSON text, or {@code null} for none
     * @param translations    its message in other languages, as a JSON object by language tag, or {@code null} for
     *                        none
     * @param documentVersion the version of the document the run saw
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull UUID documentId,
                        @NotNull String code,
                        @NotNull String severity,
                        @NotNull String message,
                        @NotNull String path,
                        @Nullable String fixes,
                        @Nullable String mentions,
                        @Nullable String translations,
                        long documentVersion) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code fixes}, {@code mentions} and
         *                              {@code translations} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(severity, "severity");
            Objects.requireNonNull(message, "message");
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * A stored problem.
     *
     * @param run             the run that found it
     * @param documentId      where it lies
     * @param code            its code
     * @param severity        its severity's name
     * @param message         its message
     * @param path            the path inside the document, as text
     * @param fixes           its fixes as JSON text, or {@code null} for none
     * @param mentions        the words of other documents its message names, as JSON text, or {@code null} for none
     * @param translations    its message in other languages, as a JSON object by language tag, or {@code null} for
     *                        none
     * @param documentVersion the version of the document the run saw
     * @param computedAt      when the run found it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stored(@NotNull RunKey run,
                         @NotNull UUID documentId,
                         @NotNull String code,
                         @NotNull String severity,
                         @NotNull String message,
                         @NotNull String path,
                         @Nullable String fixes,
                         @Nullable String mentions,
                         @Nullable String translations,
                         long documentVersion,
                         @NotNull Instant computedAt) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code fixes}, {@code mentions} and
         *                              {@code translations} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Stored {
            Objects.requireNonNull(run, "run");
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(severity, "severity");
            Objects.requireNonNull(message, "message");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(computedAt, "computedAt");
        }
    }
}
