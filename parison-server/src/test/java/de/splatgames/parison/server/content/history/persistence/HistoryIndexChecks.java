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

package de.splatgames.parison.server.content.history.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentPaths;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * The checks the H2 and the PostgreSQL index tests share: a document with a thousand history rows next to a busy
 * one, the plan of every statement of {@link ContentChangeStore}, and the time of a thousand-row page over HTTP.
 *
 * <p>Plans are asked for with the parameters written into the statement as literals, so the check does not depend
 * on how a driver sends parameters to {@code EXPLAIN}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HistoryIndexChecks {

    /**
     * The rows of the document under test.
     */
    static final int ROWS = 1_000;

    /**
     * The rounds of reads that only warm up the server and are not timed.
     */
    private static final int WARM_UP_ROUNDS = 3;

    /**
     * The most timed rounds of reads before the fastest one is judged.
     */
    private static final int TIMED_ROUNDS = 30;

    /**
     * The paths the rows of the document under test are spread over.
     */
    static final int PATHS = 50;

    /**
     * A named parameter in a statement.
     */
    private static final Pattern PARAMETER = Pattern.compile(":(\\w+)");

    /**
     * Writes times as SQL literals.
     */
    private static final DateTimeFormatter LITERAL_TIME = DateTimeFormatter.ofPattern(
            "yyyy-MM-dd HH:mm:ss.SSSSSSxxx");

    /**
     * Places changes directly.
     */
    @NotNull
    private final JdbcTemplate jdbc;

    /**
     * The administrator's browser.
     */
    @NotNull
    private final HttpTestClient http;

    /**
     * The path of the project under test.
     */
    @NotNull
    private final String project;

    /**
     * The path of the document under test.
     */
    @NotNull
    private final String document;

    /**
     * The id of the document under test.
     */
    @NotNull
    private final UUID documentId;

    /**
     * The id of the project.
     */
    @NotNull
    private final UUID projectId;

    /**
     * The time of the newest row of the document under test.
     */
    @NotNull
    private final Instant newest;

    /**
     * Creates a project with the document under test, which gets {@value #ROWS} rows, and a busy document with ten
     * times as many.
     *
     * @param port the server's port
     * @param jdbc places changes directly
     */
    HistoryIndexChecks(final int port, @NotNull final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.http = new HttpTestClient(port).loginAsAdministrator();
        final HttpTestClient.Answer created = this.http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Index " + UUID.randomUUID())));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.project = created.location();
        final UUID projectId = UUID.fromString(created.tree().get("id").stringValue());
        this.projectId = projectId;
        this.http.send("PUT", this.project + "/modules/core.translation", null);
        this.document = this.createDocument("Measured");
        this.documentId = idOf(this.document);
        final UUID busy = idOf(this.createDocument("Busy"));
        this.newest = Instant.parse("2026-11-26T12:00:00Z");
        this.insert(projectId, this.documentId, ROWS, PATHS);
        this.insert(projectId, busy, ROWS * 10, PATHS * 10);
    }

    /**
     * Returns the id of the document under test.
     *
     * @return the id
     */
    @NotNull
    UUID documentId() {
        return this.documentId;
    }

    /**
     * Asks for the plan of every statement of the store and returns each with the index its plan should read.
     *
     * @param setup    a statement to run first on the same connection, such as one that keeps PostgreSQL from
     *                 scanning the table, or {@code null}
     * @param teardown a statement that undoes {@code setup} on the connection, or {@code null}
     * @return the plan text by the index it should name
     */
    @NotNull
    List<Plan> plans(@Nullable final String setup, @Nullable final String teardown) {
        final String prefix = "/entries/{e7}";
        final MapSqlParameterSource whole = new MapSqlParameterSource().addValue("document", this.documentId)
                .addValue("limit", 50);
        final String wholeSql = ContentChangeStore.pageSql(null, null, whole);
        final MapSqlParameterSource under = new MapSqlParameterSource().addValue("document", this.documentId)
                .addValue("limit", 50);
        final String underSql = ContentChangeStore.pageSql(prefix, null, under);
        final ContentChangeRow cursor = new ContentChangeRow(UUID.randomUUID(), UUID.randomUUID(), this.documentId,
                1, 1, "/x", null, null, "1", null, null, this.newest.minus(Duration.ofHours(1)),
                ContentChangeKind.EDIT);
        final MapSqlParameterSource after = new MapSqlParameterSource().addValue("document", this.documentId)
                .addValue("limit", 50);
        final String afterSql = ContentChangeStore.pageSql(null, cursor, after);
        final MapSqlParameterSource latest = new MapSqlParameterSource().addValue("document", this.documentId)
                .addValue("prefix", "/entries").addValue("upper", ContentPaths.upperBound("/entries"))
                .addValue("floor", ContentPaths.childFloor("/entries"));
        final MapSqlParameterSource recent = new MapSqlParameterSource().addValue("document", this.documentId)
                .addValue("paths", List.of("/entries/{e1}/texts/ja/text", "/entries/{e2}/texts/ja/text"))
                .addValue("since", this.newest.minus(Duration.ofMinutes(10)));
        final MapSqlParameterSource since = new MapSqlParameterSource().addValue("project", this.projectId)
                .addValue("since", this.newest.minus(Duration.ofMinutes(10))).addValue("except", UUID.randomUUID());
        return List.of(
                new Plan("a page of the whole document", "ix_content_change_document_time",
                        this.explain(setup, teardown, wholeSql, whole)),
                new Plan("a page under a path", "ix_content_change_document_path",
                        this.explain(setup, teardown, underSql, under)),
                new Plan("a later page of the whole document", "ix_content_change_document_time",
                        this.explain(setup, teardown, afterSql, after)),
                new Plan("the latest change per path", "ix_content_change_document_path",
                        this.explain(setup, teardown, ContentChangeStore.LATEST, latest)),
                new Plan("the rows a save may continue", "ix_content_change_document_path",
                        this.explain(setup, teardown, ContentChangeStore.RECENT, recent)),
                new Plan("the changes of a project since a time", "ix_content_change_project_time",
                        this.explain(setup, teardown, ContentChangeStore.CHANGED_SINCE, since)));
    }

    /**
     * Runs the statements of a full page, of the whole document and under the path of one entry, and returns their
     * measured plans: PostgreSQL's {@code explain (analyze)}, which counts the rows each step read,
     * without timings.
     *
     * @param setup    a statement to run first on the same connection, or {@code null}
     * @param teardown a statement to run last on the same connection, or {@code null}
     * @return the plans of the whole document's page, which reads all {@value #ROWS} rows, and of the page under
     *         the entry's path, which reads the rows of that entry, {@value #ROWS} / {@value #PATHS}, in that order
     */
    @NotNull
    List<Plan> measuredFullPages(@Nullable final String setup, @Nullable final String teardown) {
        final MapSqlParameterSource whole = new MapSqlParameterSource().addValue("document", this.documentId)
                .addValue("limit", ROWS);
        final String wholeSql = ContentChangeStore.pageSql(null, null, whole);
        final MapSqlParameterSource under = new MapSqlParameterSource().addValue("document", this.documentId)
                .addValue("limit", ROWS);
        final String underSql = ContentChangeStore.pageSql("/entries/{e7}", null, under);
        final String analyze = "explain (analyze, costs off, timing off, summary off, buffers off) ";
        return List.of(
                new Plan("a full page of the whole document", "ix_content_change_document_time",
                        this.explain(analyze, setup, teardown, wholeSql, whole)),
                new Plan("a full page under an entry's path", "ix_content_change_document_path",
                        this.explain(analyze, setup, teardown, underSql, under)));
    }

    /**
     * Reads pages of {@value #ROWS} rows over HTTP, the whole document and under a path, and returns the fastest
     * read. Three rounds warm up first. The timed rounds then go on until one read is faster than {@code goal} or
     * {@value #TIMED_ROUNDS} rounds are spent. A read slower than the goal only shows a loaded machine when another
     * is faster, so the fastest read measures what the code costs and one unlucky scheduler slice does not fail the
     * check; if no read in all those rounds meets the goal, the code is too slow and the returned time says so.
     *
     * @param goal the time that ends the search early once a read beats it
     * @return the fastest time of a page with every row of the document
     */
    @NotNull
    Duration fastestFullPage(@NotNull final Duration goal) {
        Duration fastest = Duration.ofDays(1);
        for (int run = 0; run < WARM_UP_ROUNDS + TIMED_ROUNDS && fastest.compareTo(goal) >= 0; run++) {
            for (final String query : List.of("?limit=1000", "?limit=1000&path=/entries")) {
                final long start = System.nanoTime();
                final HttpTestClient.Answer page = this.http.send("GET", this.document + "/history" + query, null);
                final Duration took = Duration.ofNanos(System.nanoTime() - start);
                assertThat(page.status()).as(page.body()).isEqualTo(200);
                assertThat(page.tree().size()).isEqualTo(ROWS);
                if (run >= WARM_UP_ROUNDS && took.compareTo(fastest) < 0) {
                    fastest = took;
                }
            }
        }
        return fastest;
    }

    /**
     * Deletes the project under test with its documents and their history.
     */
    void deleteProject() {
        assertThat(this.http.send("DELETE", this.project, null).status()).isEqualTo(204);
        assertThat(this.jdbc.queryForObject("select count(*) from content_change where document_id = ?",
                Integer.class, this.documentId)).isZero();
    }

    /**
     * Creates a translation document.
     *
     * @param name the name
     * @return the path of the document
     */
    @NotNull
    private String createDocument(@NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Places rows for a document, spread evenly over paths and one minute apart, the newest at {@link #newest}.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param rows       how many rows
     * @param paths      over how many paths
     */
    private void insert(@NotNull final UUID projectId,
                        @NotNull final UUID documentId,
                        final int rows,
                        final int paths) {
        final List<Object[]> batch = new ArrayList<>(rows);
        for (int index = 0; index < rows; index++) {
            batch.add(new Object[] {UUID.randomUUID(), projectId, documentId, "/entries/{e" + (index % paths)
                    + "}/texts/ja/text", "\"old " + index + "\"", "\"new " + index + "\"",
                    OffsetDateTime.ofInstant(this.newest.minus(Duration.ofMinutes(rows - 1 - index)),
                            ZoneOffset.UTC)});
        }
        this.jdbc.batchUpdate("insert into content_change (id, project_id, document_id, revision, data_version, "
                + "path, old_value, new_value, changed_at, kind) values (?, ?, ?, 1, 1, ?, ?, ?, ?, 'edit')", batch);
    }

    /**
     * Asks the database for the plan of a statement.
     *
     * @param setup      a statement to run first on the same connection, or {@code null}
     * @param teardown   a statement to run last on the same connection, or {@code null}
     * @param sql        the statement with named parameters
     * @param parameters the parameters, written into the statement as literals
     * @return the plan as text
     */
    @NotNull
    private String explain(@Nullable final String setup,
                           @Nullable final String teardown,
                           @NotNull final String sql,
                           @NotNull final MapSqlParameterSource parameters) {
        return this.explain("explain ", setup, teardown, sql, parameters);
    }

    /**
     * Asks the database for the plan of a statement with an explain command of the caller's choice.
     *
     * @param command    the explain command with its options, followed by a space
     * @param setup      a statement to run first on the same connection, or {@code null}
     * @param teardown   a statement to run last on the same connection, or {@code null}
     * @param sql        the statement with named parameters
     * @param parameters the parameters, written into the statement as literals
     * @return the plan as text
     */
    @NotNull
    private String explain(@NotNull final String command,
                           @Nullable final String setup,
                           @Nullable final String teardown,
                           @NotNull final String sql,
                           @NotNull final MapSqlParameterSource parameters) {
        final Matcher matcher = PARAMETER.matcher(sql);
        final StringBuilder literal = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(literal, Matcher.quoteReplacement(literal(parameters.getValue(
                    matcher.group(1)))));
        }
        matcher.appendTail(literal);
        return Objects.requireNonNull(this.jdbc.execute((ConnectionCallback<String>) connection -> {
            try (Statement statement = connection.createStatement()) {
                if (setup != null) {
                    statement.execute(setup);
                }
                final List<String> lines = new ArrayList<>();
                try (ResultSet result = statement.executeQuery(command + literal)) {
                    while (result.next()) {
                        lines.add(result.getString(1));
                    }
                } finally {
                    if (teardown != null) {
                        statement.execute(teardown);
                    }
                }
                return String.join("\n", lines);
            }
        }));
    }

    /**
     * Writes a parameter value as an SQL literal.
     *
     * @param value the value
     * @return the literal
     */
    @NotNull
    private static String literal(@Nullable final Object value) {
        if (value instanceof Collection<?> values) {
            return values.stream().map(HistoryIndexChecks::literal).collect(Collectors.joining(", "));
        }
        if (value instanceof Number number) {
            return number.toString();
        }
        if (value instanceof Instant instant) {
            return "timestamp with time zone '" + LITERAL_TIME.format(OffsetDateTime.ofInstant(instant,
                    ZoneOffset.UTC)) + "'";
        }
        if (value instanceof OffsetDateTime time) {
            return "timestamp with time zone '" + LITERAL_TIME.format(time) + "'";
        }
        return "'" + String.valueOf(value).replace("'", "''") + "'";
    }

    /**
     * Returns the id at the end of a document path.
     *
     * @param path the path
     * @return the id
     */
    @NotNull
    private static UUID idOf(@NotNull final String path) {
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /**
     * The plan of one statement.
     *
     * @param statement what the statement reads
     * @param index     the index its plan should read
     * @param plan      the plan as the database describes it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Plan(@NotNull String statement, @NotNull String index, @NotNull String plan) {
    }
}
