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

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/**
 * An embedded H2 database in a file, behind a connection pool, as the server opens its own: a filler table large
 * enough that reading it goes to the file, and a ledger of committed writes that a test checks after the fact.
 *
 * <p>The page cache is kept small, so every {@link #heavyRead()} reads through the file channel; a thread interrupted
 * there closes the channel for the whole database when the file system does not survive interrupts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FileDatabase implements AutoCloseable {

    /**
     * How many filler rows the database holds; at about a kilobyte each, several megabytes.
     */
    private static final int FILLER_ROWS = 6_000;

    /**
     * Numbers the pools, so every pool has a name of its own.
     */
    private static final AtomicInteger POOLS = new AtomicInteger();

    /**
     * The JDBC URL.
     */
    @NotNull
    private final String url;

    /**
     * Adjusts each pool before it opens.
     */
    @NotNull
    private final Consumer<HikariConfig> configure;

    /**
     * The pool in use.
     */
    @NotNull
    private volatile HikariDataSource pool;

    /**
     * Creates the database in a directory and fills it.
     *
     * @param directory the directory of the database file
     * @param prefix    the H2 file system prefix, for example {@code "file:"} or {@code "async:"}
     * @param configure adjusts each pool before it opens
     * @throws SQLException if the database cannot be created
     */
    public FileDatabase(@NotNull final Path directory,
                        @NotNull final String prefix,
                        @NotNull final Consumer<HikariConfig> configure) throws SQLException {
        this.url = "jdbc:h2:" + Objects.requireNonNull(prefix, "prefix") + directory.resolve("parison")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE;CACHE_SIZE=128";
        this.configure = Objects.requireNonNull(configure, "configure");
        this.pool = this.newPool();
        try (Connection connection = this.pool.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("create table filler(id int primary key, v varchar(1100))");
            statement.execute("create table ledger(id bigint primary key, note varchar(200))");
            try (PreparedStatement insert = connection.prepareStatement("insert into filler values (?, ?)")) {
                final String text = "x".repeat(1000);
                for (int row = 0; row < FILLER_ROWS; row++) {
                    insert.setInt(1, row);
                    insert.setString(2, text + row);
                    insert.addBatch();
                    if (row % 500 == 499) {
                        insert.executeBatch();
                    }
                }
                insert.executeBatch();
            }
            statement.execute("checkpoint");
        }
    }

    /**
     * Creates the database in a directory with a plain pool.
     *
     * @param directory the directory of the database file
     * @param prefix    the H2 file system prefix
     * @throws SQLException if the database cannot be created
     */
    public FileDatabase(@NotNull final Path directory, @NotNull final String prefix) throws SQLException {
        this(directory, prefix, config -> {
            // A plain pool.
        });
    }

    /**
     * Opens a pool on the database.
     *
     * @return the pool
     */
    @NotNull
    private HikariDataSource newPool() {
        final HikariConfig config = new HikariConfig();
        config.setJdbcUrl(this.url);
        config.setUsername("parison");
        config.setPassword("");
        config.setMaximumPoolSize(10);
        config.setConnectionTimeout(10_000);
        config.setPoolName("file-database-" + POOLS.incrementAndGet());
        this.configure.accept(config);
        return new HikariDataSource(config);
    }

    /**
     * Returns the pool in use.
     *
     * @return the pool
     */
    @NotNull
    public HikariDataSource pool() {
        return this.pool;
    }

    /**
     * Reads the whole filler table, which goes through the database file.
     *
     * @return the total length of the filler texts
     * @throws SQLException if the database fails
     */
    public long heavyRead() throws SQLException {
        try (Connection connection = this.pool.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("select sum(length(v)) from filler")) {
            result.next();
            return result.getLong(1);
        }
    }

    /**
     * Commits one write to the ledger; when it returns, the write is committed.
     *
     * @param id the write's id
     * @throws SQLException if the database fails
     */
    public void commit(final long id) throws SQLException {
        try (Connection connection = this.pool.getConnection();
             PreparedStatement insert = connection.prepareStatement("insert into ledger values (?, ?)")) {
            insert.setLong(1, id);
            insert.setString(2, "write " + id);
            insert.executeUpdate();
        }
    }

    /**
     * Returns every write in the ledger.
     *
     * @return the ids of the writes
     * @throws SQLException if the database fails
     */
    @NotNull
    public Set<Long> ledger() throws SQLException {
        final Set<Long> ids = new TreeSet<>();
        try (Connection connection = this.pool.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("select id from ledger")) {
            while (result.next()) {
                ids.add(result.getLong(1));
            }
        }
        return ids;
    }

    /**
     * Closes the pool, which closes the database once its last connection is closed, and opens it again from the
     * file.
     */
    public void reopen() {
        this.pool.close();
        this.pool = this.newPool();
    }

    /**
     * Closes the pool and with it the database.
     */
    @Override
    public void close() {
        this.pool.close();
    }
}
