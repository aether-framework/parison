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

import de.splatgames.parison.module.api.testing.Patience;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A PostgreSQL server owned by one test JVM, with a database per test context that is created from a migrated
 * template.
 *
 * <p>The build runs the server tests on H2 and then a selection of them on PostgreSQL. In that second run the system
 * property {@value #DATABASE_PROPERTY} is {@code postgresql}, and {@link PostgresTestDatabases} points every test
 * context that would use an in-memory H2 database at a database of this server instead. The binaries come from a Maven
 * artifact whose {@code .txz} archive the build copies into the build directory; its SHA-256 is pinned in the build and
 * checked before anything of it runs. Nothing is installed on the machine. {@link PostgresRequirements} skips the run,
 * with the reason, on a machine that cannot start the server.
 *
 * <p>Everything this class writes lives below the directory {@value #ROOT_PROPERTY}, which must resolve, symbolic links
 * followed, to a directory directly inside the real {@code target} directory: the unpacked binaries in
 * {@code dist-<version>} and, for every started server, a cluster directory {@code cluster-<id>}. The server listens on
 * a random free port of the loopback interface only, has no Unix socket, and accepts only its own role with a random
 * password, so no other build's server can be mistaken for it and it cannot be mistaken for another's.
 *
 * <p>Ownership is a lock: next to every directory {@code <kind>-<id>} lies {@code <kind>-<id>.lock}, created and locked
 * before the directory, and held by the owning JVM for as long as the directory is in use. The operating system
 * releases the lock when that JVM ends, however it ends. The server is removed however the JVM ends:
 *
 * <ul>
 *   <li>The server runs below a small shell that waits on a pipe from this JVM and ignores interrupts and terminations
 *       sent to the process group. When the JVM ends, normally or killed, the pipe closes; the shell then stops the
 *       server by its exact process id, killing it if it has not stopped within thirty seconds, and deletes the
 *       cluster directory and its lock file by their exact paths.</li>
 *   <li>Should the shell itself have been killed, the next test JVM that starts removes the leftover: a directory
 *       whose lock it can take belongs to no running JVM. It is claimed by an atomic rename first, so of several JVMs
 *       sweeping at once exactly one handles it; its server is stopped by the process id in its {@code postmaster.pid},
 *       but only if that process runs a binary from this directory, was started at the time the file records and
 *       serves the leftover's data directory; then the directory is deleted. A failing sweep never fails a test.</li>
 * </ul>
 *
 * <p>A server killed outright (by the watchdog after its thirty seconds, or by the system) leaves its small System V
 * shared-memory segment behind, since the data directory that would let a later server reclaim it is deleted;
 * {@code ipcs -m} lists it, and a restart of the machine removes it. A normal stop leaves nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestPostgres {

    /**
     * The system property that selects the database of the server tests: {@code postgresql} or absent for H2.
     */
    static final String DATABASE_PROPERTY = "parison.test.database";

    /**
     * The system property with the directory below the build directory that holds binaries and clusters.
     */
    static final String ROOT_PROPERTY = "parison.test.postgres.root";

    /**
     * The system property with the directory that holds the {@code .txz} archive of the PostgreSQL binaries.
     */
    static final String ARCHIVE_PROPERTY = "parison.test.postgres.archive";

    /**
     * The system property with the version of the PostgreSQL binaries, which names their directory.
     */
    static final String VERSION_PROPERTY = "parison.test.postgres.version";

    /**
     * The system property with the pinned SHA-256 of the archive, in hexadecimal.
     */
    static final String SHA256_PROPERTY = "parison.test.postgres.sha256";

    /**
     * The database role every test connects as; its password is random per cluster.
     */
    static final String USER = "parison";

    /**
     * The database that holds the migrated schema every test database is copied from.
     */
    private static final String TEMPLATE = "parison_template";

    /**
     * How long a start, a stop or a tool may take before it counts as hung.
     */
    private static final Duration TIMEOUT = Patience.of(Duration.ofSeconds(60));

    /**
     * How far the start time of a process may lie from the one {@code postmaster.pid} records, in seconds; the file
     * records whole seconds.
     */
    private static final long START_TOLERANCE_SECONDS = 2;

    /**
     * How many random ports a start tries before it gives up; another process can take a port between the probe
     * and the server's bind.
     */
    private static final int PORT_ATTEMPTS = 5;

    /**
     * The name of a directory or lock file this class owns: its kind and a random id.
     */
    private static final Pattern OWNED = Pattern.compile("(cluster|unpack|trash)-([0-9a-f-]{36})(\\.lock)?");

    /**
     * The shell that runs the server and removes it when this JVM's end closes its standard input. Arguments: the
     * {@code postgres} binary, the data directory, the port, the cluster directory and its lock file.
     */
    private static final String WATCHDOG = """
            trap '' INT TERM HUP
            "$1" -D "$2" -p "$3" >"$4/postgres.log" 2>&1 </dev/null &
            server=$!
            echo "$server"
            read -r _ || true
            kill -INT "$server" 2>/dev/null
            waited=0
            while kill -0 "$server" 2>/dev/null && [ "$waited" -lt 300 ]; do
              sleep 0.1
              waited=$((waited + 1))
            done
            kill -KILL "$server" 2>/dev/null
            wait "$server" 2>/dev/null
            rm -rf -- "$4"
            rm -f -- "$5"
            """;

    /**
     * The settings appended to the cluster's {@code postgresql.conf}: loopback only, no Unix socket, no durability
     * the tests do not need, enough connections for the context cache, and a fixed time zone and language.
     */
    private static final String SETTINGS = """

            listen_addresses = '127.0.0.1'
            unix_socket_directories = ''
            fsync = off
            synchronous_commit = off
            full_page_writes = off
            max_connections = 600
            shared_buffers = 32MB
            dynamic_shared_memory_type = mmap
            timezone = 'UTC'
            lc_messages = 'C'
            logging_collector = off
            """;

    /**
     * The server of this JVM, started on first use.
     */
    @Nullable
    private static TestPostgres instance;

    /**
     * Why the server of this JVM could not be started, so later contexts fail the same way instead of starting
     * another server.
     */
    @Nullable
    private static String failure;

    /**
     * The cluster directory, deleted when the server stops.
     */
    @NotNull
    private final Path cluster;

    /**
     * The lock file of the cluster directory.
     */
    @NotNull
    private final Path lockFile;

    /**
     * The lock this JVM holds on {@link #lockFile} while the cluster is in use.
     */
    @NotNull
    private final FileLock lock;

    /**
     * The port the server listens on.
     */
    private final int port;

    /**
     * The password of {@link #USER} on this server.
     */
    @NotNull
    private final String password;

    /**
     * The shell that owns the server; closing its standard input stops the server and deletes the cluster.
     */
    @NotNull
    private final Process watchdog;

    /**
     * The hook that stops the server when the JVM ends; removed when the server is stopped before.
     */
    @NotNull
    private final Thread hook;

    /**
     * The number of open test contexts per database name, for the databases that are dropped when their last context
     * closes.
     */
    @NotNull
    private final Map<String, Integer> users = new HashMap<>();

    /**
     * The databases some context keeps until the JVM ends; they are never dropped.
     */
    @NotNull
    private final Set<String> kept = new HashSet<>();

    /**
     * Whether the server was stopped.
     */
    private boolean stopped;

    /**
     * Wraps a started server and registers the hook that stops it when the JVM ends.
     *
     * @param cluster  the cluster directory
     * @param lockFile the cluster's lock file
     * @param lock     the lock held on it
     * @param port     the port the server listens on
     * @param password the password of {@link #USER}
     * @param watchdog the shell that owns the server
     */
    private TestPostgres(@NotNull final Path cluster,
                         @NotNull final Path lockFile,
                         @NotNull final FileLock lock,
                         final int port,
                         @NotNull final String password,
                         @NotNull final Process watchdog) {
        this.cluster = cluster;
        this.lockFile = lockFile;
        this.lock = lock;
        this.port = port;
        this.password = password;
        this.watchdog = watchdog;
        this.hook = new Thread(this::stop, "parison-test-postgres-stop");
        Runtime.getRuntime().addShutdownHook(this.hook);
    }

    /**
     * Tells whether the server tests run on PostgreSQL.
     *
     * @return {@code true} if {@value #DATABASE_PROPERTY} is {@code postgresql}
     */
    static boolean enabled() {
        return "postgresql".equals(System.getProperty(DATABASE_PROPERTY));
    }

    /**
     * Tells whether a PostgreSQL database is at hand: the tests run on PostgreSQL, or the environment names a database
     * in {@code PARISON_TEST_POSTGRES_URL}. Tests that need PostgreSQL run under this condition.
     *
     * @return {@code true} if a test can reach PostgreSQL
     */
    static boolean available() {
        return enabled() || System.getenv("PARISON_TEST_POSTGRES_URL") != null;
    }

    /**
     * Returns the server of this JVM and starts it, with its template database, on first use. A start that failed
     * fails every later call the same way, without starting another server.
     *
     * @param migrations the Flyway locations of the server, with {@code {vendor}} already replaced
     * @return the server
     */
    @NotNull
    static synchronized TestPostgres get(@NotNull final List<String> migrations) {
        if (failure != null) {
            throw new IllegalStateException("PostgreSQL could not be started in this test JVM: " + failure);
        }
        if (instance == null) {
            try {
                instance = start(Settings.fromSystem(), migrations);
            } catch (final RuntimeException exception) {
                failure = exception.toString();
                throw exception;
            }
        }
        return instance;
    }

    /**
     * Returns the JDBC URL of a database of this server.
     *
     * @param database the database name
     * @return the URL
     */
    @NotNull
    String url(@NotNull final String database) {
        return "jdbc:postgresql://127.0.0.1:" + this.port + "/" + database;
    }

    /**
     * Returns the password of {@link #USER} on this server.
     *
     * @return the password
     */
    @NotNull
    String password() {
        return this.password;
    }

    /**
     * Returns the port this server listens on.
     *
     * @return the port
     */
    int port() {
        return this.port;
    }

    /**
     * Returns the data directory of this server.
     *
     * @return the data directory
     */
    @NotNull
    Path dataDirectory() {
        return this.cluster.resolve("data");
    }

    /**
     * Returns the database for an H2 in-memory database name, and creates it from the template if it does not exist.
     * The same name gives the same database for as long as it is not dropped, as an H2 in-memory database is shared by
     * name. Once any context keeps a name until the JVM ends, it is never dropped.
     *
     * @param h2Name      the name of the H2 in-memory database
     * @param dropOnClose {@code true} if the database is dropped when the last context that uses it closes
     * @return the database name
     */
    @NotNull
    synchronized String acquire(@NotNull final String h2Name, final boolean dropOnClose) {
        final String database = databaseName(h2Name);
        if (!this.exists(database)) {
            this.execute("create database \"" + database + "\" template " + TEMPLATE);
        }
        if (dropOnClose) {
            this.users.merge(database, 1, Integer::sum);
        } else {
            this.kept.add(database);
        }
        return database;
    }

    /**
     * Gives up a context's use of a transient database, and drops the database when no context uses it any more and
     * none keeps it.
     *
     * @param database the database name {@link #acquire} returned
     */
    synchronized void release(@NotNull final String database) {
        final Integer left = this.users.computeIfPresent(database, (name, count) -> count > 1 ? count - 1 : null);
        if (left == null && !this.kept.contains(database)) {
            this.execute("drop database if exists \"" + database + "\" with (force)");
        }
    }

    /**
     * Turns an H2 database name into a PostgreSQL one: lower case, letters, digits and underscores, below the
     * identifier length limit.
     *
     * @param h2Name the H2 name
     * @return the PostgreSQL name
     */
    @NotNull
    static String databaseName(@NotNull final String h2Name) {
        final String plain = h2Name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        final String name = "h2_" + plain;
        return name.length() <= 60 ? name : "h2_" + Integer.toHexString(h2Name.hashCode()) + "_"
                + plain.substring(plain.length() - 40);
    }

    /**
     * Tells whether a database exists.
     *
     * @param database the database name
     * @return {@code true} if it exists
     */
    private boolean exists(@NotNull final String database) {
        try (Connection connection = this.connect("postgres");
                PreparedStatement query = connection.prepareStatement("select 1 from pg_database where datname = ?")) {
            query.setString(1, database);
            try (ResultSet result = query.executeQuery()) {
                return result.next();
            }
        } catch (final SQLException exception) {
            throw new IllegalStateException("cannot look up database " + database, exception);
        }
    }

    /**
     * Runs one statement in the maintenance database.
     *
     * @param sql the statement
     */
    private void execute(@NotNull final String sql) {
        try (Connection connection = this.connect("postgres"); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (final SQLException exception) {
            throw new IllegalStateException("statement failed: " + sql, exception);
        }
    }

    /**
     * Opens a connection to a database of this server.
     *
     * @param database the database name
     * @return the connection
     * @throws SQLException if the server refuses it
     */
    @NotNull
    private Connection connect(@NotNull final String database) throws SQLException {
        return DriverManager.getConnection(this.url(database), USER, this.password);
    }

    /**
     * Removes leftovers, unpacks the binaries if needed, starts a server on a fresh cluster and migrates its template.
     * If the migration fails, the server is stopped and its cluster deleted before the failure is thrown.
     *
     * @param settings   where the binaries and clusters are
     * @param migrations the Flyway locations
     * @return the started server
     */
    @NotNull
    static TestPostgres start(@NotNull final Settings settings, @NotNull final List<String> migrations) {
        final Path root = root(settings.root());
        sweepQuietly(root);
        try {
            final Path dist = unpack(root, settings);
            final TestPostgres server = launchOnFreePort(dist, root);
            try {
                server.migrateTemplate(migrations);
            } catch (final RuntimeException exception) {
                server.stop();
                throw exception;
            }
            return server;
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot prepare PostgreSQL below " + root, exception);
        }
    }

    /**
     * Creates the root directory and checks that, symbolic links followed, it is a directory directly inside the real
     * {@code target} directory, so neither a wrong property nor a link can let the cleanup work anywhere else.
     *
     * @param configured the configured root
     * @return the real root
     */
    @NotNull
    static Path root(@NotNull final Path configured) {
        final Path root = configured.toAbsolutePath().normalize();
        final Path target = root.getParent();
        if (target == null || target.getFileName() == null || !"target".equals(target.getFileName().toString())) {
            throw new IllegalStateException(ROOT_PROPERTY + " must be a directory inside target/: " + root);
        }
        try {
            Files.createDirectories(root);
            final Path real = root.toRealPath();
            final Path realTarget = target.toRealPath();
            if (!realTarget.equals(real.getParent())) {
                throw new IllegalStateException(ROOT_PROPERTY + " leads out of " + realTarget + " to " + real);
            }
            return real;
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot create " + root, exception);
        }
    }

    /**
     * Runs {@link #sweep} and reports a failure instead of throwing it: a leftover that cannot be removed now is
     * removed by a later start, and must never fail a test.
     *
     * @param root the root directory
     */
    private static void sweepQuietly(@NotNull final Path root) {
        try {
            sweep(root);
        } catch (final IOException | RuntimeException exception) {
            System.err.println("Could not remove every leftover below " + root + ": " + exception);
        }
    }

    /**
     * Removes what JVMs that no longer run left below the root. A directory is left over if the lock file next to it
     * can be locked, or if it has none, which only a directory of the old layout or a deleted lock can cause. Each
     * leftover is claimed by renaming it to a {@code trash} directory first, so of several sweeps at once exactly one
     * handles it; the claimant stops its server and deletes it. Directories of JVMs that still run, such as the other
     * test JVMs of the same build, are left alone.
     *
     * @param root the root directory
     * @throws IOException if the root cannot be listed
     */
    static void sweep(@NotNull final Path root) throws IOException {
        final Set<String> names = new HashSet<>();
        try (Stream<Path> entries = Files.list(root)) {
            entries.forEach(entry -> {
                final Matcher name = OWNED.matcher(entry.getFileName().toString());
                if (name.matches()) {
                    names.add(name.group(1) + "-" + name.group(2));
                }
            });
        }
        for (final String name : names) {
            sweepOne(root, name);
        }
    }

    /**
     * Removes one leftover if no running JVM owns it.
     *
     * @param root the root directory
     * @param name the leftover's name, {@code <kind>-<id>}
     * @throws IOException if a file cannot be handled
     */
    private static void sweepOne(@NotNull final Path root, @NotNull final String name) throws IOException {
        final Path directory = root.resolve(name);
        final Path lockPath = root.resolve(name + ".lock");
        try (FileChannel channel = openLock(lockPath)) {
            final FileLock owner = channel == null ? null : tryLock(channel);
            if (channel != null && owner == null) {
                return;
            }
            claimAndRemove(root, directory);
            Files.deleteIfExists(lockPath);
        }
    }

    /**
     * Opens an existing lock file for locking.
     *
     * @param lockPath the lock file
     * @return the channel, or {@code null} if the file does not exist
     * @throws IOException if it exists but cannot be opened
     */
    @Nullable
    private static FileChannel openLock(@NotNull final Path lockPath) throws IOException {
        try {
            return FileChannel.open(lockPath, StandardOpenOption.WRITE);
        } catch (final NoSuchFileException exception) {
            return null;
        }
    }

    /**
     * Tries to lock a lock file without waiting.
     *
     * @param channel the lock file's channel
     * @return the lock, or {@code null} if a running JVM, this one included, holds it
     * @throws IOException if locking fails otherwise
     */
    @Nullable
    private static FileLock tryLock(@NotNull final FileChannel channel) throws IOException {
        try {
            return channel.tryLock();
        } catch (final OverlappingFileLockException exception) {
            return null;
        }
    }

    /**
     * Claims a leftover directory by an atomic rename to a fresh {@code trash} directory, then stops its server and
     * deletes it. If another sweep claimed it first, the rename finds nothing and there is nothing to do.
     *
     * @param root      the root directory
     * @param directory the leftover directory
     * @throws IOException if the claimed directory cannot be deleted
     */
    private static void claimAndRemove(@NotNull final Path root, @NotNull final Path directory) throws IOException {
        final String trashName = "trash-" + UUID.randomUUID();
        final Path trashLock = root.resolve(trashName + ".lock");
        try (FileChannel channel = FileChannel.open(trashLock, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE); FileLock held = channel.lock()) {
            final Path trash = root.resolve(trashName);
            try {
                Files.move(directory, trash, StandardCopyOption.ATOMIC_MOVE);
            } catch (final NoSuchFileException exception) {
                return;
            } finally {
                if (!Files.exists(root.resolve(trashName), LinkOption.NOFOLLOW_LINKS)) {
                    Files.deleteIfExists(trashLock);
                }
            }
            stopLeftoverServer(root, trash, directory.resolve("data"));
            delete(trash);
            Files.deleteIfExists(trashLock);
            held.isValid();
        }
    }

    /**
     * Stops the server of a claimed leftover cluster, if it still runs. The process id comes from the cluster's
     * {@code postmaster.pid}; the process is stopped only if it runs a binary below the root, was started at the time
     * the file records, and serves the data directory the file names, so a process that took over a reused id is
     * never touched.
     *
     * @param root     the root directory
     * @param claimed  the claimed directory
     * @param original the data directory under its name before the claim, as the server knows it
     */
    static void stopLeftoverServer(@NotNull final Path root,
                                   @NotNull final Path claimed,
                                   @NotNull final Path original) {
        final Optional<ProcessHandle> server = leftoverServer(root, claimed.resolve("data").resolve("postmaster.pid"),
                original);
        server.ifPresent(process -> {
            // A smart shutdown: the clients of the dead JVM are gone, so it ends at once.
            process.destroy();
            try {
                process.onExit().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (final ExecutionException | TimeoutException exception) {
                process.destroyForcibly();
            }
        });
    }

    /**
     * Returns the server process a {@code postmaster.pid} describes, if it still runs and is that server.
     *
     * @param root     the root directory
     * @param pidFile  the {@code postmaster.pid}
     * @param original the data directory the server was started with
     * @return the process, or empty if none or another one has the id
     */
    @NotNull
    static Optional<ProcessHandle> leftoverServer(@NotNull final Path root,
                                                  @NotNull final Path pidFile,
                                                  @NotNull final Path original) {
        final long pid;
        final String dataDirectory;
        final long started;
        try {
            final List<String> lines = Files.readAllLines(pidFile, StandardCharsets.UTF_8);
            if (lines.size() < 3) {
                return Optional.empty();
            }
            pid = Long.parseLong(lines.get(0).strip());
            dataDirectory = lines.get(1).strip();
            started = Long.parseLong(lines.get(2).strip());
        } catch (final IOException | NumberFormatException | UncheckedIOException exception) {
            // No server was started, or it already removed its pid file.
            return Optional.empty();
        }
        if (!Path.of(dataDirectory).toAbsolutePath().normalize().equals(original.toAbsolutePath().normalize())) {
            return Optional.empty();
        }
        return ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
                .filter(process -> process.info().command().map(command -> Path.of(command).toAbsolutePath()
                        .normalize().startsWith(root)).orElse(false))
                .filter(process -> process.info().startInstant().map(Instant::getEpochSecond)
                        .map(actual -> Math.abs(actual - started) <= START_TOLERANCE_SECONDS).orElse(false));
    }

    /**
     * Unpacks the binaries into {@code dist-<version>} below the root, unless an earlier run did. The archive's
     * SHA-256 must equal the pinned one before anything of it is unpacked. Several test JVMs start at once, so each
     * unpacks into a directory of its own and moves it into place atomically; the loser of the race deletes its copy.
     *
     * @param root     the root directory
     * @param settings where the archive is and what its digest must be
     * @return the directory with {@code bin}, {@code lib} and {@code share}
     * @throws IOException if unpacking fails
     */
    @NotNull
    static Path unpack(@NotNull final Path root, @NotNull final Settings settings) throws IOException {
        final Path dist = root.resolve("dist-" + settings.version());
        if (Files.isExecutable(dist.resolve("bin").resolve("postgres"))) {
            return dist;
        }
        final Path archive = archive(settings.archives());
        verify(archive, settings.sha256());
        final String name = "unpack-" + UUID.randomUUID();
        final Path lockPath = root.resolve(name + ".lock");
        try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                FileLock held = channel.lock()) {
            final Path scratch = root.resolve(name);
            Files.createDirectories(scratch);
            run(scratch.resolve("tar.log"), "tar", "-xJf", archive.toString(), "-C", scratch.toString());
            Files.delete(scratch.resolve("tar.log"));
            try {
                Files.move(scratch, dist, StandardCopyOption.ATOMIC_MOVE);
            } catch (final IOException exception) {
                if (!Files.isExecutable(dist.resolve("bin").resolve("postgres"))) {
                    throw exception;
                }
                delete(scratch);
            }
            Files.deleteIfExists(lockPath);
            held.isValid();
        }
        return dist;
    }

    /**
     * Checks an archive against its pinned SHA-256 and refuses it on a mismatch.
     *
     * @param archive  the archive
     * @param expected the pinned digest in hexadecimal
     * @throws IOException if the archive cannot be read
     */
    static void verify(@NotNull final Path archive, @Nullable final String expected) throws IOException {
        if (expected == null || expected.isBlank()) {
            throw new IllegalStateException("no SHA-256 is pinned for " + archive.getFileName() + " (" + SHA256_PROPERTY
                    + "); the PostgreSQL binaries are not run unchecked");
        }
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("this JVM has no SHA-256", exception);
        }
        try (InputStream input = Files.newInputStream(archive)) {
            final byte[] buffer = new byte[1 << 16];
            for (int read = input.read(buffer); read >= 0; read = input.read(buffer)) {
                digest.update(buffer, 0, read);
            }
        }
        final String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(expected.strip())) {
            throw new IllegalStateException("the PostgreSQL archive " + archive + " has the SHA-256 " + actual
                    + ", not the pinned " + expected.strip() + "; it is not run");
        }
    }

    /**
     * Starts a server on a random free port, and tries another port if the first one was taken in the meantime.
     *
     * @param dist the binaries
     * @param root the root directory
     * @return the running server
     * @throws IOException if a file cannot be written
     */
    @NotNull
    private static TestPostgres launchOnFreePort(@NotNull final Path dist, @NotNull final Path root)
            throws IOException {
        IllegalStateException last = null;
        for (int attempt = 0; attempt < PORT_ATTEMPTS; attempt++) {
            try {
                return launch(dist, root);
            } catch (final IllegalStateException exception) {
                last = exception;
            }
        }
        throw new IllegalStateException("PostgreSQL did not start in " + PORT_ATTEMPTS + " attempts", last);
    }

    /**
     * Returns the one {@code .txz} archive in a directory.
     *
     * @param directory the directory
     * @return the absolute path of the archive
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private static Path archive(@Nullable final Path directory) throws IOException {
        if (directory == null || !Files.isDirectory(directory)) {
            throw new IllegalStateException(ARCHIVE_PROPERTY + " does not name a directory: " + directory);
        }
        try (Stream<Path> files = Files.list(directory)) {
            final List<Path> archives = files.filter(file -> file.getFileName().toString().endsWith(".txz")).toList();
            if (archives.size() != 1) {
                throw new IllegalStateException("expected one PostgreSQL archive in " + directory + ": " + archives);
            }
            return archives.get(0).toAbsolutePath();
        }
    }

    /**
     * Creates a fresh cluster with a random password on a random free port and starts its server below the watchdog
     * shell. The cluster's lock is taken before its directory exists, so no sweep can take the directory for a
     * leftover.
     *
     * @param dist the binaries
     * @param root the root directory
     * @return the running server
     * @throws IOException if a file cannot be written
     */
    @NotNull
    private static TestPostgres launch(@NotNull final Path dist, @NotNull final Path root) throws IOException {
        final String name = "cluster-" + UUID.randomUUID();
        final Path lockPath = root.resolve(name + ".lock");
        final FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        final FileLock lock;
        try {
            lock = channel.lock();
        } catch (final IOException | RuntimeException exception) {
            channel.close();
            Files.deleteIfExists(lockPath);
            throw exception;
        }
        final Path cluster = root.resolve(name);
        final Process watchdog;
        final int port;
        final String password = HexFormat.of().formatHex(randomBytes());
        try {
            Files.createDirectories(cluster);
            final Path data = cluster.resolve("data");
            final Path passwordFile = cluster.resolve("password");
            Files.writeString(passwordFile, password + "\n", StandardCharsets.UTF_8);
            run(cluster.resolve("initdb.log"), dist.resolve("bin").resolve("initdb").toString(), "-D",
                    data.toString(), "-U", USER, "--pwfile=" + passwordFile, "-A", "scram-sha-256", "-E", "UTF8",
                    "--locale-provider=builtin", "--builtin-locale=C.UTF-8", "--no-sync", "--no-instructions");
            Files.delete(passwordFile);
            Files.writeString(data.resolve("postgresql.conf"), SETTINGS, StandardCharsets.UTF_8,
                    StandardOpenOption.APPEND);
            port = freePort();
            watchdog = new ProcessBuilder("/bin/sh", "-c", WATCHDOG, "parison-test-postgres",
                    dist.resolve("bin").resolve("postgres").toString(), data.toString(), Integer.toString(port),
                    cluster.toString(), lockPath.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (final IOException | RuntimeException exception) {
            delete(cluster);
            lock.release();
            channel.close();
            Files.deleteIfExists(lockPath);
            throw exception;
        }
        final TestPostgres server = new TestPostgres(cluster, lockPath, lock, port, password, watchdog);
        try {
            server.awaitReady();
        } catch (final RuntimeException exception) {
            server.stop();
            throw exception;
        }
        return server;
    }

    /**
     * Returns sixteen random bytes for a password.
     *
     * @return the bytes
     */
    @NotNull
    private static byte[] randomBytes() {
        final byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    /**
     * Waits until this server accepts connections, and makes sure the server that answers is this one: it must know
     * the cluster's password and serve the cluster's data directory. Another server that took the port in the
     * meantime fails the start, and the caller tries another port.
     */
    private void awaitReady() {
        final long serverPid;
        try {
            final String line = new BufferedReader(new InputStreamReader(this.watchdog.getInputStream(),
                    StandardCharsets.UTF_8)).readLine();
            serverPid = Long.parseLong(line == null ? "-1" : line.strip());
        } catch (final IOException | NumberFormatException exception) {
            throw new IllegalStateException("the PostgreSQL watchdog did not report the server", exception);
        }
        final long deadline = System.nanoTime() + TIMEOUT.toNanos();
        SQLException last = null;
        while (System.nanoTime() < deadline && ProcessHandle.of(serverPid).map(ProcessHandle::isAlive).orElse(false)) {
            try {
                if (serves(this.port, this.password, this.dataDirectory())) {
                    return;
                }
                throw new IllegalStateException("another PostgreSQL server answers on port " + this.port);
            } catch (final SQLException exception) {
                last = exception;
            }
            try {
                Thread.sleep(50);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException("PostgreSQL did not start on port " + this.port + ":\n" + this.log(), last);
    }

    /**
     * Tells whether the server on a port is the one of a data directory: it accepts the password and reports that
     * data directory.
     *
     * @param port          the port
     * @param password      the password of {@link #USER}
     * @param dataDirectory the data directory
     * @return {@code true} if it is that server; {@code false} if a server with the password serves another directory
     * @throws SQLException if no server answers, or it refuses the password
     */
    static boolean serves(final int port,
                          @NotNull final String password,
                          @NotNull final Path dataDirectory) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:" + port + "/postgres",
                USER, password); Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select current_setting('data_directory')")) {
            result.next();
            return Path.of(result.getString(1)).toRealPath().equals(dataDirectory.toRealPath());
        } catch (final IOException exception) {
            return false;
        }
    }

    /**
     * Returns the server's log, for a failure message.
     *
     * @return the log, or a note that there is none
     */
    @NotNull
    private String log() {
        try {
            return Files.readString(this.cluster.resolve("postgres.log"), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            return "(no log)";
        }
    }

    /**
     * Creates the template database and runs the server's migrations in it, so every test database starts from the
     * schema that Flyway would create.
     *
     * @param migrations the Flyway locations
     */
    private void migrateTemplate(@NotNull final List<String> migrations) {
        this.execute("create database " + TEMPLATE);
        Flyway.configure().dataSource(this.url(TEMPLATE), USER, this.password)
                .locations(migrations.toArray(String[]::new)).load().migrate();
        this.execute("alter database " + TEMPLATE + " is_template true allow_connections false");
    }

    /**
     * Stops the server and deletes the cluster: closes the watchdog's standard input, waits for it to finish, deletes
     * what is left, releases the lock and removes the shutdown hook. Calling it again does nothing.
     */
    synchronized void stop() {
        if (this.stopped) {
            return;
        }
        this.stopped = true;
        try (OutputStream input = this.watchdog.getOutputStream()) {
            input.flush();
        } catch (final IOException exception) {
            // The watchdog already ended; the directory is deleted below.
        }
        try {
            if (!this.watchdog.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                this.watchdog.destroyForcibly();
            }
            delete(this.cluster);
            this.lock.release();
            this.lock.channel().close();
            Files.deleteIfExists(this.lockFile);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (final IOException exception) {
            System.err.println("Could not remove " + this.cluster + ": " + exception);
        }
        if (!Thread.currentThread().equals(this.hook)) {
            try {
                Runtime.getRuntime().removeShutdownHook(this.hook);
            } catch (final IllegalStateException exception) {
                // The JVM is shutting down; the hook runs and finds the server stopped.
            }
        }
    }

    /**
     * Returns a port that is free on the loopback interface right now.
     *
     * @return the port
     * @throws IOException if no socket can be opened
     */
    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    /**
     * Runs a tool to its end and fails with its output if it fails or hangs.
     *
     * @param log     the file the tool's output goes to
     * @param command the command and its arguments
     * @throws IOException if the tool cannot be started
     */
    private static void run(@NotNull final Path log, @NotNull final String... command) throws IOException {
        final Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(log.toFile()).start();
        try {
            if (!process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException(command[0] + " did not finish within " + TIMEOUT);
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException(command[0] + " was interrupted", exception);
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(command[0] + " failed: " + Files.readString(log, StandardCharsets.UTF_8));
        }
    }

    /**
     * Deletes a directory tree by its exact path, without following links. Files that another process removes at the
     * same time count as deleted, so several deletes of one tree, or a delete racing the watchdog's, all succeed.
     *
     * @param directory the directory
     * @throws IOException if a file that exists cannot be deleted
     */
    static void delete(@NotNull final Path directory) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        final List<IOException> failures = new ArrayList<>();
        Files.walkFileTree(directory, new Deleter(failures));
        if (!failures.isEmpty() && Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw failures.get(0);
        }
    }

    /**
     * Deletes one file or empty directory, and counts it as deleted if it is already gone. A directory that another
     * delete has not emptied yet is left to that delete.
     *
     * @param path     the file or directory
     * @param failures collects the failures
     */
    private static void deleteGone(@NotNull final Path path, @NotNull final List<IOException> failures) {
        try {
            Files.deleteIfExists(path);
        } catch (final DirectoryNotEmptyException exception) {
            // Another delete of the same tree is still emptying it and removes it when done.
        } catch (final IOException exception) {
            failures.add(exception);
        }
    }

    /**
     * Deletes the entries of a tree bottom-up, and counts entries another process removed first as deleted.
     */
    private static final class Deleter extends SimpleFileVisitor<Path> {

        /**
         * Collects the failures that are not about an entry that is already gone.
         */
        @NotNull
        private final List<IOException> failures;

        /**
         * Creates the visitor.
         *
         * @param failures collects the failures
         */
        Deleter(@NotNull final List<IOException> failures) {
            this.failures = failures;
        }

        /**
         * Deletes a file.
         *
         * @param file       the file
         * @param attributes its attributes
         * @return {@link FileVisitResult#CONTINUE}
         */
        @NotNull
        @Override
        public FileVisitResult visitFile(@NotNull final Path file, @NotNull final BasicFileAttributes attributes) {
            deleteGone(file, this.failures);
            return FileVisitResult.CONTINUE;
        }

        /**
         * Records a failure to read an entry, unless the entry is already gone.
         *
         * @param file      the entry
         * @param exception the failure
         * @return {@link FileVisitResult#CONTINUE}
         */
        @NotNull
        @Override
        public FileVisitResult visitFileFailed(@NotNull final Path file, @NotNull final IOException exception) {
            if (!(exception instanceof NoSuchFileException)) {
                this.failures.add(exception);
            }
            return FileVisitResult.CONTINUE;
        }

        /**
         * Deletes a directory once its entries are deleted.
         *
         * @param dir       the directory
         * @param exception a failure while listing it, or {@code null}
         * @return {@link FileVisitResult#CONTINUE}
         */
        @NotNull
        @Override
        public FileVisitResult postVisitDirectory(@NotNull final Path dir, @Nullable final IOException exception) {
            if (exception != null && !(exception instanceof NoSuchFileException)) {
                this.failures.add(exception);
            }
            deleteGone(dir, this.failures);
            return FileVisitResult.CONTINUE;
        }
    }

    /**
     * Where the binaries and clusters of a server are.
     *
     * @param root     the directory inside {@code target} for binaries and clusters
     * @param archives the directory with the {@code .txz} archive
     * @param version  the version of the binaries, which names their directory
     * @param sha256   the pinned SHA-256 of the archive, or {@code null} if none is pinned
     */
    record Settings(@NotNull Path root, @Nullable Path archives, @NotNull String version, @Nullable String sha256) {

        /**
         * Reads the settings the build passes as system properties.
         *
         * @return the settings
         */
        @NotNull
        static Settings fromSystem() {
            final String root = System.getProperty(ROOT_PROPERTY);
            if (root == null || root.isBlank()) {
                throw new IllegalStateException(ROOT_PROPERTY + " is not set; the build's PostgreSQL test run sets it");
            }
            final String archives = System.getProperty(ARCHIVE_PROPERTY);
            return new Settings(Path.of(root), archives == null ? null : Path.of(archives),
                    System.getProperty(VERSION_PROPERTY, "unknown"), System.getProperty(SHA256_PROPERTY));
        }
    }
}
