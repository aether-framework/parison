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

package de.splatgames.parison.server.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import de.splatgames.parison.module.api.testing.Patience;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.OS;

/**
 * Checks the PostgreSQL harness of the server tests: deletes and sweeps that race each other, the identity checks
 * before a leftover server is stopped, the confinement to {@code target}, the pinned digest of the binaries, and, in
 * the PostgreSQL run, that a server answers only as itself and that a failed migration leaves nothing behind.
 *
 * <p>Every test works in a directory of its own below {@code target/test-postgres}, which it deletes afterwards, and
 * stops every process it starts by its handle. The class does not run on Windows, where {@link PostgresRequirements}
 * never lets the harness start.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "The PostgreSQL harness does not run on Windows")
final class TestPostgresTest {

    /**
     * The SHA-256 of the three bytes {@code abc}, from FIPS 180-2.
     */
    private static final String ABC_SHA256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    /**
     * The directory of the running test.
     */
    private Path base;

    /**
     * The processes the running test started.
     */
    private final List<Process> started = new ArrayList<>();

    @BeforeEach
    void createBase() throws IOException {
        this.base = Files.createDirectories(Path.of("target", "test-postgres", UUID.randomUUID().toString()))
                .toAbsolutePath();
    }

    @AfterEach
    void removeBase() throws Exception {
        for (final Process process : this.started) {
            process.destroyForcibly();
            process.onExit().get(Patience.seconds(30), TimeUnit.SECONDS);
        }
        TestPostgres.delete(this.base);
    }

    @Test
    @DisplayName("four deletes of the same tree at once all succeed and remove it")
    void concurrentDeletesSucceed() throws Exception {
        for (int round = 0; round < 10; round++) {
            final Path tree = this.base.resolve("tree-" + round);
            fill(tree, 40, 50);
            final List<Throwable> failures = race(4, () -> TestPostgres.delete(tree));
            assertThat(failures).as("round " + round).isEmpty();
            assertThat(tree).doesNotExist();
        }
    }

    @Test
    @DisplayName("four sweeps at once remove every leftover exactly once and leave a held cluster alone")
    void concurrentSweepsClaimEachLeftoverOnce() throws Exception {
        final Path root = Files.createDirectories(this.base.resolve("target").resolve("postgres"));
        final List<String> leftovers = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            final String name = "cluster-" + UUID.randomUUID();
            Files.createFile(root.resolve(name + ".lock"));
            fill(root.resolve(name).resolve("data"), 10, 50);
            leftovers.add(name);
        }
        final String unlocked = "unpack-" + UUID.randomUUID();
        fill(root.resolve(unlocked), 5, 20);
        final String live = "cluster-" + UUID.randomUUID();
        fill(root.resolve(live).resolve("data"), 2, 5);
        try (FileChannel channel = FileChannel.open(root.resolve(live + ".lock"), StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE); FileLock held = channel.lock()) {

            final List<Throwable> failures = race(4, () -> TestPostgres.sweep(root));

            assertThat(failures).isEmpty();
            assertThat(held.isValid()).isTrue();
            assertThat(names(root)).containsExactlyInAnyOrder(live, live + ".lock");
        }
        assertThat(leftovers).allSatisfy(name -> assertThat(root.resolve(name)).doesNotExist());
    }

    @Test
    @DisplayName("a leftover's pid counts as its server only with the binary, the start time and the data directory")
    void identifiesALeftoverServerExactly() throws Exception {
        assumeTrue(Files.isExecutable(Path.of("/bin/bash")), "needs /bin/bash");
        // Bash runs under any name, while a Linux distribution may build sleep into one program that picks its task by
        // the name it is called with. "read" is part of Bash, so no other program replaces it, and it waits for input.
        final Path root = Files.createDirectories(this.base.resolve("target").resolve("postgres"));
        final Path bin = Files.createDirectories(root.resolve("dist-test").resolve("bin"));
        final Path fake = Files.copy(Path.of("/bin/bash"), bin.resolve("postgres"),
                StandardCopyOption.COPY_ATTRIBUTES);
        final Process server = this.start(fake.toString(), "-c", "read");
        final Process outsider = this.start("/bin/bash", "-c", "read");
        final Path data = root.resolve("cluster-" + UUID.randomUUID()).resolve("data");
        final Path pidFile = this.base.resolve("postmaster.pid");
        final long serverStart = server.info().startInstant().map(Instant::getEpochSecond).orElseThrow();
        final long outsiderStart = outsider.info().startInstant().map(Instant::getEpochSecond).orElseThrow();

        writePidFile(pidFile, server.pid(), data, serverStart);
        assertThat(TestPostgres.leftoverServer(root, pidFile, data).map(ProcessHandle::pid))
                .contains(server.pid());

        writePidFile(pidFile, server.pid(), data, serverStart - 100);
        assertThat(TestPostgres.leftoverServer(root, pidFile, data)).as("another start time").isEmpty();
        writePidFile(pidFile, server.pid(), root.resolve("other").resolve("data"), serverStart);
        assertThat(TestPostgres.leftoverServer(root, pidFile, data)).as("another data directory").isEmpty();
        writePidFile(pidFile, outsider.pid(), data, outsiderStart);
        assertThat(TestPostgres.leftoverServer(root, pidFile, data)).as("a binary from elsewhere").isEmpty();

        final Path claimed = Files.createDirectories(root.resolve("trash-" + UUID.randomUUID()).resolve("data"))
                .getParent();
        writePidFile(claimed.resolve("data").resolve("postmaster.pid"), server.pid(), data, serverStart - 100);
        TestPostgres.stopLeftoverServer(root, claimed, data);
        assertThat(server.isAlive()).as("a reused pid is never stopped").isTrue();
        writePidFile(claimed.resolve("data").resolve("postmaster.pid"), server.pid(), data, serverStart);
        TestPostgres.stopLeftoverServer(root, claimed, data);
        assertThat(server.onExit().get(Patience.seconds(30), TimeUnit.SECONDS).isAlive()).isFalse();
        assertThat(outsider.isAlive()).isTrue();
    }

    @Test
    @DisplayName("the root must lie directly inside the real target directory, links followed")
    void confinesTheRootToTarget() throws IOException {
        final Path target = Files.createDirectories(this.base.resolve("plain").resolve("target"));
        assertThat(TestPostgres.root(target.resolve("postgres"))).isEqualTo(target.toRealPath().resolve("postgres"));

        assertThatThrownBy(() -> TestPostgres.root(this.base.resolve("elsewhere").resolve("postgres")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("inside target/");

        final Path linked = Files.createDirectories(this.base.resolve("linked").resolve("target"));
        final Path outside = Files.createDirectories(this.base.resolve("outside"));
        try {
            Files.createSymbolicLink(linked.resolve("postgres"), outside);
        } catch (final UnsupportedOperationException | IOException exception) {
            assumeTrue(false, "this file system has no symbolic links");
        }
        assertThatThrownBy(() -> TestPostgres.root(linked.resolve("postgres")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("leads out of");
    }

    @Test
    @DisplayName("an archive runs only with its pinned SHA-256")
    void checksTheArchiveDigest() throws IOException {
        final Path archive = Files.writeString(this.base.resolve("abc.txz"), "abc", StandardCharsets.US_ASCII);

        TestPostgres.verify(archive, ABC_SHA256);
        TestPostgres.verify(archive, ABC_SHA256.toUpperCase(Locale.ROOT));
        assertThatThrownBy(() -> TestPostgres.verify(archive, ABC_SHA256.replace('b', 'c')))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not the pinned");
        assertThatThrownBy(() -> TestPostgres.verify(archive, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no SHA-256 is pinned");
        assertThatThrownBy(() -> TestPostgres.verify(archive, " "))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no SHA-256 is pinned");
    }

    @Test
    @DisplayName("a tampered archive is refused before anything of it is unpacked")
    void refusesATamperedArchive() throws IOException {
        final Path root = Files.createDirectories(this.base.resolve("target").resolve("postgres"));
        final Path archives = Files.createDirectories(this.base.resolve("archives"));
        Files.writeString(archives.resolve("postgres.txz"), "tampered", StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> TestPostgres.unpack(root, new TestPostgres.Settings(root, archives, "test",
                ABC_SHA256))).isInstanceOf(IllegalStateException.class).hasMessageContaining("not the pinned");
        assertThat(names(root)).isEmpty();
    }

    @Test
    @EnabledIf("de.splatgames.parison.server.testing.TestPostgres#enabled")
    @DisplayName("a server answers only as itself: to its password and with its own data directory")
    void answersOnlyAsItself() throws Exception {
        final Path root = this.base.resolve("target").resolve("postgres");
        final TestPostgres server = TestPostgres.start(this.settings(root), List.of("classpath:db/migration",
                "classpath:db/vendor/postgresql"));
        try {
            assertThat(TestPostgres.serves(server.port(), server.password(), server.dataDirectory())).isTrue();
            assertThat(TestPostgres.serves(server.port(), server.password(), root)).isFalse();
            assertThatThrownBy(() -> TestPostgres.serves(server.port(), "wrong", server.dataDirectory()))
                    .isInstanceOf(SQLException.class);
        } finally {
            server.stop();
        }
        assertThat(names(root)).containsExactly("dist-" + this.settings(root).version());
    }

    @Test
    @EnabledIf("de.splatgames.parison.server.testing.TestPostgres#enabled")
    @DisplayName("a failed template migration stops its server and leaves only the binaries behind")
    void failedMigrationLeavesNothing() throws Exception {
        final Path root = this.base.resolve("target").resolve("postgres");
        final Path migrations = Files.createDirectories(this.base.resolve("migrations"));
        Files.writeString(migrations.resolve("V1__broken.sql"), "this is not sql;\n", StandardCharsets.UTF_8);
        final Set<Long> children = childPids();

        assertThatThrownBy(() -> TestPostgres.start(this.settings(root), List.of("filesystem:" + migrations)))
                .isInstanceOf(RuntimeException.class);

        assertThat(names(root)).containsExactly("dist-" + this.settings(root).version());
        assertThat(childPids()).isSubsetOf(children);
    }

    /**
     * Returns the settings of the PostgreSQL run with another root.
     *
     * @param root the root
     * @return the settings
     */
    @NotNull
    private TestPostgres.Settings settings(@NotNull final Path root) {
        final TestPostgres.Settings system = TestPostgres.Settings.fromSystem();
        return new TestPostgres.Settings(root, system.archives(), system.version(), system.sha256());
    }

    /**
     * Starts a process and remembers it, so it is stopped after the test.
     *
     * @param command the command and its arguments
     * @return the process
     * @throws IOException if it cannot be started
     */
    @NotNull
    private Process start(@NotNull final String... command) throws IOException {
        final Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        this.started.add(process);
        return process;
    }

    /**
     * Writes a {@code postmaster.pid} with the lines the sweep reads.
     *
     * @param file  the file
     * @param pid   the process id
     * @param data  the data directory
     * @param start the start time in epoch seconds
     * @throws IOException if it cannot be written
     */
    private static void writePidFile(@NotNull final Path file,
                                     final long pid,
                                     @NotNull final Path data,
                                     final long start) throws IOException {
        Files.writeString(file, pid + "\n" + data + "\n" + start + "\n5432\n", StandardCharsets.UTF_8);
    }

    /**
     * Fills a directory with subdirectories of empty files.
     *
     * @param directory   the directory
     * @param directories the number of subdirectories
     * @param files       the number of files in each
     * @throws IOException if a file cannot be written
     */
    private static void fill(@NotNull final Path directory,
                             final int directories,
                             final int files) throws IOException {
        for (int outer = 0; outer < directories; outer++) {
            final Path sub = Files.createDirectories(directory.resolve("d" + outer));
            for (int inner = 0; inner < files; inner++) {
                Files.writeString(sub.resolve("f" + inner), "x", StandardCharsets.US_ASCII);
            }
        }
    }

    /**
     * Runs an action on several threads that start together, and collects what they throw.
     *
     * @param threads the number of threads
     * @param action  the action
     * @return the failures, empty if every run succeeded
     * @throws Exception if waiting fails
     */
    @NotNull
    private static List<Throwable> race(final int threads, @NotNull final Action action) throws Exception {
        final CountDownLatch go = new CountDownLatch(1);
        final List<Throwable> failures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            final List<Future<?>> runs = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                runs.add(pool.submit(() -> {
                    if (!go.await(Patience.seconds(30), TimeUnit.SECONDS)) {
                        throw new IllegalStateException("the race did not start");
                    }
                    action.run();
                    return null;
                }));
            }
            go.countDown();
            for (final Future<?> run : runs) {
                try {
                    run.get(Patience.seconds(60), TimeUnit.SECONDS);
                } catch (final ExecutionException exception) {
                    failures.add(exception.getCause());
                }
            }
        }
        return failures;
    }

    /**
     * Lists the names in a directory.
     *
     * @param directory the directory
     * @return the names
     * @throws IOException if it cannot be listed
     */
    @NotNull
    private static Set<String> names(@NotNull final Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(entry -> entry.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    /**
     * Returns the ids of the living child processes of this JVM.
     *
     * @return the ids
     */
    @NotNull
    private static Set<Long> childPids() {
        return ProcessHandle.current().children().filter(ProcessHandle::isAlive).map(ProcessHandle::pid)
                .collect(Collectors.toSet());
    }

    /**
     * An action that may throw.
     */
    @FunctionalInterface
    private interface Action {

        /**
         * Runs the action.
         *
         * @throws Exception if it fails
         */
        void run() throws Exception;
    }
}
