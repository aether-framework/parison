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

package de.splatgames.parison.server.content.problem.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.problem.web.v1.ProblemRig;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Holds a deletion and a pass of the checks at the point where each could wait for the other: the deletion has locked
 * its document, and the checks store what they found about that same document. The deletion must go through, and what
 * the checks could not store meanwhile must be stored later.
 *
 * <p>The deletion is played with the two statements a person's deletion runs, on a connection of the test's own, so
 * that the test decides when each runs. Only PostgreSQL makes a row that refers to a document wait for a lock on that
 * document, so the test needs PostgreSQL.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Tag("postgres")
@EnabledIf(value = "de.splatgames.parison.server.testing.TestPostgres#available",
        disabledReason = "needs PostgreSQL: runs in the build's PostgreSQL run, or set PARISON_TEST_POSTGRES_URL, "
                + "_USER and _PASSWORD")
final class PostgresProblemDeletionTest {

    /**
     * How long the checks may wait for the deletion before the test goes on: longer than PostgreSQL's deadlock timeout
     * of one second, so that the deletion, which starts to wait later, is the one a deadlock would end.
     */
    private static final Duration HELD = Duration.ofMillis(1500);

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The checks under test.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * Gives the deletion its connection.
     */
    @Autowired
    private DataSource database;

    /**
     * Reads and prepares rows.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Runs the pass beside the deletion.
     */
    private ExecutorService beside;

    /**
     * The project with its documents.
     */
    private ProblemRig rig;

    /**
     * Points the server at the directory with the ledger module and at the PostgreSQL database the environment names,
     * if any.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void properties(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", () -> ProblemRig.modulesDirectory().toString());
        if (System.getenv("PARISON_TEST_POSTGRES_URL") == null) {
            return;
        }
        registry.add("spring.datasource.url", () -> System.getenv("PARISON_TEST_POSTGRES_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("PARISON_TEST_POSTGRES_USER",
                "parison"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault(
                "PARISON_TEST_POSTGRES_PASSWORD", ""));
    }

    /**
     * Creates the project and the thread of the pass.
     */
    @BeforeEach
    void prepare() {
        this.beside = Executors.newSingleThreadExecutor();
        this.rig = new ProblemRig(this.port, this.checks);
    }

    /**
     * Ends the thread of the pass.
     *
     * @throws InterruptedException if the test is interrupted
     */
    @AfterEach
    void end() throws InterruptedException {
        this.beside.shutdownNow();
        assertThat(this.beside.awaitTermination(Patience.seconds(20), TimeUnit.SECONDS)).isTrue();
    }

    @ParameterizedTest(name = "the run of the {0} check on a shelf holding {1}")
    @CsvSource({"document, bad", "project, bad", "document, boom"})
    @DisplayName("a deletion goes through while the checks store what they found about the document")
    void deletionGoesThrough(@NotNull final String check, @NotNull final String item) throws Exception {
        final UUID shelf = this.shelf("Doomed", item);
        final UUID other = this.shelf("Kept", "bad");
        this.rig.await();
        assertThat(this.rowsOf(shelf)).as("the checks stored something about the document").isPositive();
        final long kept = this.rowsOf(other);
        this.outdate(check.equals("document") ? shelf.toString() : "");

        final Future<?> pass;
        try (Connection deletion = this.database.getConnection()) {
            deletion.setAutoCommit(false);
            try {
                lock(deletion, shelf);
                pass = this.beside.submit(() -> this.checks.pass(this.rig.projectId));
                awaitDoneOrBlocked(pass, deletion);
                try (PreparedStatement delete = deletion.prepareStatement("delete from document where id = ?")) {
                    delete.setObject(1, shelf);
                    assertThat(delete.executeUpdate()).isEqualTo(1);
                }
                deletion.commit();
            } finally {
                deletion.rollback();
                deletion.setAutoCommit(true);
            }
        }
        pass.get(Patience.seconds(20), TimeUnit.SECONDS);
        this.rig.await();

        assertThat(this.rowsOf(shelf)).as("nothing of the document stays").isZero();
        assertThat(this.rowsOf(other)).as("the other document keeps its problems and its run").isEqualTo(kept);
        assertThat(this.checks.status(this.rig.projectId).stale()).as("no check is behind").isFalse();
    }

    @Test
    @DisplayName("what the checks could not store while a document was locked is stored once it is free")
    void storedOnceFree() throws Exception {
        final UUID shelf = this.shelf("Locked", "bad");
        this.rig.await();
        final long before = this.rowsOf(shelf);
        this.jdbc.sql("insert into problem_run (project_id, source, subject_key, subject_id, stamp, computed_at) "
                + "values (:project, 'project:gone#0', '', null, 'old', now())")
                .param("project", this.rig.projectId).update();
        this.jdbc.sql("insert into problem (project_id, source, subject_key, ordinal, document_id, code, severity, "
                + "message, path, document_version, computed_at) values (:project, 'project:gone#0', '', 0, :shelf, "
                + "'gone', 'ERROR', 'Gone', '', 1, now())").param("project", this.rig.projectId)
                .param("shelf", shelf).update();
        this.outdate(shelf.toString());

        try (Connection deletion = this.database.getConnection()) {
            deletion.setAutoCommit(false);
            try {
                lock(deletion, shelf);
                final Future<?> pass = this.beside.submit(() -> this.checks.pass(this.rig.projectId));
                awaitDoneOrBlocked(pass, deletion);
                assertThat(pass.isDone()).as("the checks do not wait for the document").isTrue();
                assertThat(this.rowsOf(shelf)).as("nothing is half stored").isEqualTo(before + 1);
                assertThat(this.checks.status(this.rig.projectId).stale()).isTrue();
            } finally {
                deletion.rollback();
                deletion.setAutoCommit(true);
            }
        }
        this.rig.await();

        assertThat(this.rowsOf(shelf)).as("the rows of a check that is gone went").isEqualTo(before);
        assertThat(this.checks.status(this.rig.projectId).stale()).as("the checks were repeated").isFalse();
    }

    /**
     * Creates a shelf with one item.
     *
     * @param name its name
     * @param item the item
     * @return its id
     */
    @NotNull
    private UUID shelf(@NotNull final String name, @NotNull final String item) {
        final String id = this.rig.create("shelf", name, false);
        this.rig.shelf(id, List.of(item));
        return UUID.fromString(id);
    }

    /**
     * Makes the runs of one subject look as if they had checked something older, so the next pass runs them again.
     *
     * @param subject the subject key of the runs
     */
    private void outdate(@NotNull final String subject) {
        assertThat(this.jdbc.sql("update problem_run set stamp = 'old' where project_id = :project and subject_key = "
                + ":subject").param("project", this.rig.projectId).param("subject", subject).update()).isPositive();
    }

    /**
     * Counts the problems and the runs stored about a document.
     *
     * @param document the document
     * @return the number of rows
     */
    private long rowsOf(@NotNull final UUID document) {
        return this.jdbc.sql("select (select count(*) from problem where document_id = :id) + (select count(*) from "
                + "problem_run where subject_key = :key)").param("id", document).param("key", document.toString())
                .query(Long.class).single();
    }

    /**
     * Locks a document the way a deletion does before it deletes.
     *
     * @param deletion the deletion's connection
     * @param document the document
     * @throws SQLException if the database refuses
     */
    private static void lock(@NotNull final Connection deletion, @NotNull final UUID document) throws SQLException {
        try (PreparedStatement lock = deletion.prepareStatement("select id from document where id = ? order by id "
                + "for update")) {
            lock.setObject(1, document);
            try (ResultSet locked = lock.executeQuery()) {
                assertThat(locked.next()).isTrue();
            }
        }
    }

    /**
     * Waits until the pass is done or has been waiting for the deletion for {@link #HELD}.
     *
     * @param pass     the pass
     * @param deletion the deletion's connection
     * @throws SQLException         if the database refuses
     * @throws InterruptedException if the test is interrupted
     */
    private static void awaitDoneOrBlocked(@NotNull final Future<?> pass, @NotNull final Connection deletion)
            throws SQLException, InterruptedException {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(20));
        try (PreparedStatement waiting = deletion.prepareStatement("select count(*) from pg_locks where not granted "
                + "and pg_backend_pid() = any(pg_blocking_pids(pid)) and clock_timestamp() - waitstart > "
                + "? * interval '1 millisecond'")) {
            waiting.setLong(1, HELD.toMillis());
            while (System.nanoTime() < end) {
                if (pass.isDone()) {
                    return;
                }
                try (ResultSet count = waiting.executeQuery()) {
                    if (count.next() && count.getLong(1) > 0) {
                        return;
                    }
                }
                TimeUnit.MILLISECONDS.sleep(20);
            }
        }
        throw new AssertionError("The pass neither ended nor waited for the deletion");
    }
}
