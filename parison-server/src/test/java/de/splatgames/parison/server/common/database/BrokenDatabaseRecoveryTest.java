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

package de.splatgames.parison.server.common.database;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.SQLExceptionOverride;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.testing.FileDatabase;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.h2.mvstore.DataUtils;
import org.h2.store.fs.FilePath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The embedded H2 database in a file under threads that are interrupted while they read it: the server's own URL
 * survives the interrupts, and a store that does break is reopened from its file by the pool instead of failing every
 * request until a restart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BrokenDatabaseRecoveryTest {

    /**
     * The directory of the database.
     */
    @TempDir
    private Path directory;

    @Test
    @DisplayName("the server's H2 URL keeps the database and every committed write through interrupted reads")
    void survivesInterruptedReadsWithTheServersUrl() throws Exception {
        final String prefix = serverPrefix();
        assertThat(prefix).as("the server opens its file through a file system that survives interrupts")
                .isNotEqualTo("file:");
        try (FileDatabase database = new FileDatabase(this.directory, prefix)) {
            final Writes writes = new Writes();
            interruptReaders(database, writes);
            assertThat(writes.unknown).as("commits that failed on the thread that was never interrupted").isEmpty();

            assertThat(database.heavyRead()).as("the first request after the interrupts").isPositive();
            database.commit(1L);
            writes.committed.add(1L);
            writes.assertKeptBy(database.ledger(), "before reopening");
            database.reopen();
            writes.assertKeptBy(database.ledger(), "after reopening");
        }
    }

    @Test
    @DisplayName("the file behind the server's H2 URL stays open, locked and correct while its threads are interrupted")
    void keepsTheFileThroughInterrupts() throws Exception {
        final int block = 4_096;
        final int threads = 8;
        final int rounds = 400;
        final FilePath path = FilePath.get(serverPrefix() + this.directory.resolve("channel"));
        final Queue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final AtomicInteger swallowed = new AtomicInteger();
        try (FileChannel file = path.open("rw")) {
            final FileLock lock = file.tryLock(0, Long.MAX_VALUE, false);
            assertThat(lock).as("the file's lock").isNotNull();
            final List<Thread> workers = new ArrayList<>();
            for (int worker = 0; worker < threads; worker++) {
                final long position = (long) worker * block;
                final byte seed = (byte) worker;
                workers.add(Thread.ofPlatform().name("interrupted-file-user-" + worker).start(() -> {
                    try {
                        for (int round = 0; round < rounds; round++) {
                            final byte[] content = new byte[block];
                            Arrays.fill(content, (byte) (seed + round));
                            Thread.currentThread().interrupt();
                            DataUtils.writeFully(file, position, ByteBuffer.wrap(content));
                            swallowed.addAndGet(Thread.interrupted() ? 0 : 1);

                            final ByteBuffer read = ByteBuffer.allocate(block);
                            Thread.currentThread().interrupt();
                            DataUtils.readFully(file, position, read);
                            swallowed.addAndGet(Thread.interrupted() ? 0 : 1);
                            assertThat(read.array()).as("round %d", round).isEqualTo(content);
                        }
                    } catch (final RuntimeException | AssertionError failed) {
                        failures.add(failed);
                    }
                }));
            }
            for (final Thread worker : workers) {
                worker.join(TimeUnit.SECONDS.toMillis(Patience.seconds(30)));
                assertThat(worker.isAlive()).as("%s ended", worker.getName()).isFalse();
            }
            assertThat(failures).as("reads and writes of interrupted threads that failed").isEmpty();
            assertThat(swallowed).as("interrupts that a read or write took from its thread").hasValue(0);
            assertThat(file.isOpen()).as("the file is open").isTrue();
            assertThat(lock.isValid()).as("the file is still locked").isTrue();
        }
    }

    @Test
    @DisplayName("a broken store is logged, its connections are closed, and the next requests reopen the file intact")
    void reopensABrokenStore() throws Exception {
        final AtomicReference<HikariDataSource> pool = new AtomicReference<>();
        final AtomicInteger evictions = new AtomicInteger();
        try (FileDatabase database = new FileDatabase(this.directory, "file:",
                config -> config.setExceptionOverride(new BrokenDatabaseEviction(() -> {
                    evictions.incrementAndGet();
                    pool.get().getHikariPoolMXBean().softEvictConnections();
                })))) {
            pool.set(database.pool());
            final Set<Long> saved = new TreeSet<>();
            for (long id = 1; id <= 50; id++) {
                database.commit(id);
                saved.add(id);
            }
            try (Connection connection = database.pool().getConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute("checkpoint");
            }

            final int failures = interruptReaders(database, new Writes());
            assertThat(failures).as("the plain file system broke under the interrupts, or the test proves nothing")
                    .isPositive();

            final List<String> refused = new ArrayList<>();
            boolean working = false;
            for (int attempt = 0; attempt < 10 && !working; attempt++) {
                try {
                    database.heavyRead();
                    database.commit(1_000 + attempt);
                    saved.add(1_000L + attempt);
                    working = true;
                } catch (final SQLException failed) {
                    refused.add(failed.getMessage());
                }
            }
            assertThat(working).as("requests work again without a restart; refused: %s", refused).isTrue();
            assertThat(refused).as("at most the requests on connections opened before the failure are refused")
                    .hasSizeLessThanOrEqualTo(3);
            assertThat(evictions).as("the broken store closed the pool's connections").hasPositiveValue();
            assertThat(database.ledger()).as("every write saved to the file before the failure")
                    .containsAll(saved);
        }
    }

    @Test
    @DisplayName("a closed database, a failed file access, a corrupt file and a store failure count as broken")
    void recognizesABrokenStore() {
        assertThat(BrokenDatabaseEviction.broken(new SQLException("closed", "90098", 90098))).isTrue();
        assertThat(BrokenDatabaseEviction.broken(new SQLException("io", "90028", 90028))).isTrue();
        assertThat(BrokenDatabaseEviction.broken(new SQLException("corrupt", "90030", 90030))).isTrue();
        assertThat(BrokenDatabaseEviction.broken(new SQLException("General error: \"org.h2.mvstore.MVStoreException: "
                + "Reading from file failed\"", "HY000", 50000))).isTrue();
        assertThat(BrokenDatabaseEviction.broken(new SQLException("General error: \"An old transaction with the same "
                + "id is still open: 7\"", "HY000", 50000))).isTrue();
        final SQLException wrapped = new SQLException("wrapper", "HY000", 0, new SQLException("io", "90028", 90028));
        assertThat(BrokenDatabaseEviction.broken(wrapped)).as("a cause").isTrue();
        final SQLException chained = new SQLException("batch", "22000", 1);
        chained.setNextException(new SQLException("closed", "90098", 90098));
        assertThat(BrokenDatabaseEviction.broken(chained)).as("a chained exception").isTrue();

        assertThat(BrokenDatabaseEviction.broken(new SQLException("unique", "23505", 23505))).isFalse();
        assertThat(BrokenDatabaseEviction.broken(new SQLException("General error: \"division by zero\"", "HY000",
                50000))).isFalse();
        final SQLException cycle = new SQLException("a", "1", 1);
        final SQLException other = new SQLException("b", "2", 2, cycle);
        cycle.initCause(other);
        assertThat(BrokenDatabaseEviction.broken(cycle)).as("a cycle ends").isFalse();
    }

    @Test
    @DisplayName("a broken store evicts every connection each time and logs at most once a minute")
    void evictsEveryTimeAndLogsRarely() {
        final AtomicInteger evictions = new AtomicInteger();
        final AtomicLong now = new AtomicLong(0);
        final BrokenDatabaseEviction eviction = new BrokenDatabaseEviction(evictions::incrementAndGet, now::get);
        final SQLException broken = new SQLException("closed", "90098", 90098);

        assertThat(eviction.adjudicate(broken)).isEqualTo(SQLExceptionOverride.Override.MUST_EVICT);
        now.addAndGet(TimeUnit.SECONDS.toNanos(5));
        assertThat(eviction.adjudicate(broken)).isEqualTo(SQLExceptionOverride.Override.MUST_EVICT);
        assertThat(eviction.adjudicate(new SQLException("unique", "23505", 23505)))
                .isEqualTo(SQLExceptionOverride.Override.CONTINUE_EVICT);
        assertThat(evictions).hasValue(2);

        final BrokenDatabaseEviction failing = new BrokenDatabaseEviction(() -> {
            throw new IllegalStateException("the pool is closed");
        });
        assertThat(failing.adjudicate(broken)).as("a failing eviction still evicts the connection")
                .isEqualTo(SQLExceptionOverride.Override.MUST_EVICT);
    }

    @Test
    @DisplayName("only the pool of an H2 database outside memory without an override of its own is guarded")
    void guardsOnlyH2FileDatabases() {
        final BrokenDatabaseGuard guard = new BrokenDatabaseGuard();
        try (HikariDataSource file = pool("jdbc:h2:async:./data/parison;MODE=PostgreSQL");
             HikariDataSource memory = pool("jdbc:h2:mem:test");
             HikariDataSource postgres = pool("jdbc:postgresql://localhost/parison");
             HikariDataSource own = pool("jdbc:h2:file:./data/other")) {
            final SQLExceptionOverride mine = new SQLExceptionOverride() {
            };
            own.setExceptionOverride(mine);

            assertThat(guard.postProcessAfterInitialization(file, "dataSource")).isSameAs(file);
            guard.postProcessAfterInitialization(memory, "memory");
            guard.postProcessAfterInitialization(postgres, "postgres");
            guard.postProcessAfterInitialization(own, "own");

            assertThat(file.getExceptionOverride()).isInstanceOf(BrokenDatabaseEviction.class);
            assertThat(memory.getExceptionOverride()).isNull();
            assertThat(postgres.getExceptionOverride()).isNull();
            assertThat(own.getExceptionOverride()).isSameAs(mine);
            assertThat(guard.postProcessAfterInitialization("not a pool", "other")).isEqualTo("not a pool");
        }
    }

    @Test
    @DisplayName("an H2 file opened through a file system that an interrupted thread can break is recognized")
    void recognizesAFileSystemThatInterruptsBreak() {
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:h2:retry:./data/parison;MODE=PostgreSQL")).isTrue();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:h2:file:./data/parison")).isTrue();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:h2:./data/parison")).isTrue();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:h2:async:./data/parison")).isFalse();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:h2:tcp://localhost/parison")).isFalse();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:h2:ssl://localhost/parison")).isFalse();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:h2:mem:test")).isFalse();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt("jdbc:postgresql://localhost/parison")).isFalse();
        assertThat(BrokenDatabaseGuard.breaksOnInterrupt(null)).isFalse();
    }

    /**
     * Creates a pool that is not opened.
     *
     * @param url the JDBC URL
     * @return the pool
     */
    @NotNull
    private static HikariDataSource pool(@NotNull final String url) {
        final HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(url);
        return pool;
    }

    /**
     * Returns the H2 file system prefix of the server's own database URL.
     *
     * @return the prefix, for example {@code "async:"}
     * @throws IOException if the server's properties cannot be read
     */
    @NotNull
    private static String serverPrefix() throws IOException {
        final Properties properties = new Properties();
        try (InputStream in = BrokenDatabaseRecoveryTest.class.getResourceAsStream("/application.properties")) {
            assertThat(in).as("the server's application.properties").isNotNull();
            properties.load(in);
        }
        final String url = properties.getProperty("spring.datasource.url");
        assertThat(url).startsWith("jdbc:h2:").contains("./data/parison");
        return url.substring("jdbc:h2:".length(), url.indexOf("./data/parison"));
    }

    /**
     * Reads the database on eight threads that are interrupted again and again for half a second, beside a writer
     * that is never interrupted.
     *
     * @param database the database
     * @param writes   receives the writer's ids and what became of them
     * @return how many reads failed
     * @throws InterruptedException if the test is interrupted
     */
    private static int interruptReaders(@NotNull final FileDatabase database,
                                        @NotNull final Writes writes) throws InterruptedException {
        final AtomicBoolean running = new AtomicBoolean(true);
        final AtomicInteger failures = new AtomicInteger();
        final List<Thread> readers = new ArrayList<>();
        for (int reader = 0; reader < 8; reader++) {
            readers.add(Thread.ofPlatform().name("interrupted-reader-" + reader).start(() -> {
                while (running.get()) {
                    try {
                        database.heavyRead();
                    } catch (final SQLException | RuntimeException failed) {
                        failures.incrementAndGet();
                    }
                }
            }));
        }
        final Thread writer = Thread.ofPlatform().name("writer").start(() -> {
            long id = 10_000;
            while (running.get()) {
                try {
                    database.commit(id);
                    writes.committed.add(id);
                } catch (final SQLException failed) {
                    writes.unknown.add(id);
                    failures.incrementAndGet();
                }
                id++;
            }
        });
        final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
        while (System.nanoTime() < end) {
            for (final Thread reader : readers) {
                reader.interrupt();
            }
            Thread.sleep(2);
        }
        running.set(false);
        for (final Thread reader : readers) {
            reader.join(TimeUnit.SECONDS.toMillis(Patience.seconds(20)));
            assertThat(reader.isAlive()).as("%s ended", reader.getName()).isFalse();
        }
        writer.join(TimeUnit.SECONDS.toMillis(Patience.seconds(20)));
        assertThat(writer.isAlive()).as("the writer ended").isFalse();
        return failures.get();
    }

    /**
     * What became of the writes to the ledger.
     *
     * <p>A commit that returned must be kept. A commit that threw has an unknown outcome: H2 can store the write and
     * then fail in the same call, for example while it refreshes the table's statistics, so the row may be there or
     * not. A row that was never attempted must not be there.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Writes {

        /**
         * The ids whose commit returned.
         */
        @NotNull
        private final Set<Long> committed = ConcurrentHashMap.newKeySet();

        /**
         * The ids whose commit threw.
         */
        @NotNull
        private final Set<Long> unknown = ConcurrentHashMap.newKeySet();

        /**
         * Asserts that a ledger holds every committed write, and nothing but committed writes and those with an
         * unknown outcome.
         *
         * @param ledger the ids in the ledger
         * @param when   when the ledger was read
         */
        private void assertKeptBy(@NotNull final Set<Long> ledger, @NotNull final String when) {
            assertThat(ledger).as("every committed write is kept, %s", when).containsAll(this.committed);
            final Set<Long> others = new TreeSet<>(ledger);
            others.removeAll(this.committed);
            assertThat(this.unknown).as("a row that was not committed is one whose commit threw, %s", when)
                    .containsAll(others);
        }
    }
}
