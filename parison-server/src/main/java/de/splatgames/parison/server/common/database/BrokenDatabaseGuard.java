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

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * Hands the connection pool of an embedded H2 file database a {@link BrokenDatabaseEviction} before the pool opens,
 * so a store that broke under the server is reopened from its file instead of failing every request until a restart.
 *
 * <p>Only a {@link HikariDataSource} whose URL names an H2 database that is not in memory gets the override, and only
 * when no override was configured; PostgreSQL and other databases are left as they are. An in-memory database is left
 * alone because closing all its connections would discard it.
 *
 * <p>An H2 file opened through a file system that an interrupted thread can break, {@code retry:} and {@code file:}
 * included, is named in a warning with the URL to use instead.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class BrokenDatabaseGuard implements BeanPostProcessor {

    /**
     * Logs a pool that could not be guarded.
     */
    private static final Logger LOG = LoggerFactory.getLogger(BrokenDatabaseGuard.class);

    /**
     * How the URL of an H2 file starts that no interrupted thread can break: H2 reads and writes it on threads of the
     * file system's own.
     */
    private static final String SAFE_FILE = "jdbc:h2:async:";

    /**
     * Creates the guard.
     */
    public BrokenDatabaseGuard() {
        // Stateless.
    }

    /**
     * Guards an H2 file database's pool; every other bean passes unchanged.
     *
     * @param bean     the bean
     * @param beanName the bean's name
     * @return the bean
     */
    @NotNull
    @Override
    public Object postProcessAfterInitialization(@NotNull final Object bean, @NotNull final String beanName) {
        if (bean instanceof final HikariDataSource opened && breaksOnInterrupt(opened.getJdbcUrl())) {
            LOG.warn("The URL of the database pool {} opens an H2 file in a way that an interrupted thread can break, "
                    + "which loses the changes of the last moment. Let the URL start with \"{}\" followed by the same "
                    + "path; it opens the same file", beanName, SAFE_FILE);
        }
        if (bean instanceof final HikariDataSource pool && guards(pool.getJdbcUrl())
                && pool.getExceptionOverride() == null && pool.getExceptionOverrideClassName() == null) {
            try {
                pool.setExceptionOverride(evictionFor(pool));
            } catch (final IllegalStateException sealed) {
                LOG.warn("The database pool {} was already open, so a broken database file cannot be reopened "
                        + "without a restart", beanName);
            }
        }
        return bean;
    }

    /**
     * Creates the override for a pool, closing all of the pool's connections after a broken store.
     *
     * @param pool the pool
     * @return the override
     */
    @NotNull
    static BrokenDatabaseEviction evictionFor(@NotNull final HikariDataSource pool) {
        return new BrokenDatabaseEviction(() -> {
            final HikariPoolMXBean running = pool.getHikariPoolMXBean();
            if (running != null) {
                running.softEvictConnections();
            }
        });
    }

    /**
     * Tells whether a URL names an embedded H2 database that is not in memory.
     *
     * @param url the JDBC URL, or {@code null}
     * @return {@code true} for an H2 file database
     */
    static boolean guards(@Nullable final String url) {
        return url != null && url.startsWith("jdbc:h2:") && !url.startsWith("jdbc:h2:mem:");
    }

    /**
     * Tells whether a URL names an H2 file that stops working when a thread is interrupted while it reads or writes
     * it.
     *
     * <p>H2's {@code file:} closes the file's channel for everyone on an interrupt. Its {@code retry:} opens the
     * channel again, but fails when a second thread is interrupted or sees the closed channel meanwhile: the file's
     * lock is then held or released at the wrong moment, the write under way fails, and H2 gives up the store.
     *
     * @param url the JDBC URL, or {@code null}
     * @return {@code true} for an H2 file opened in any other way than through {@code async:}
     */
    static boolean breaksOnInterrupt(@Nullable final String url) {
        return guards(url) && !url.startsWith(SAFE_FILE) && !url.startsWith("jdbc:h2:tcp:")
                && !url.startsWith("jdbc:h2:ssl:");
    }
}
