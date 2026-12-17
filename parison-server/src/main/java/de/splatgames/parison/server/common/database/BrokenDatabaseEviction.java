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

import com.zaxxer.hikari.SQLExceptionOverride;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells the connection pool to close every connection once the embedded H2 database reports that its store broke,
 * so the next connection opens the database file afresh instead of joining the broken one.
 *
 * <p>A failure counts as a broken store when the exception or one it was caused by carries H2's code for a closed
 * database ({@value #DATABASE_IS_CLOSED}), a failed file read or write ({@value #IO_EXCEPTION}) or a corrupt file
 * ({@value #FILE_CORRUPTED}), or H2's general error code ({@value #GENERAL_ERROR}) with a store failure in its message.
 * The connection the failure came from is evicted at once and every other one as soon as it is returned. The first
 * broken store in a while is logged as an error with what happened and what to do; the log repeats at most once a
 * minute. Every other failure is left to the pool's own rules.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BrokenDatabaseEviction implements SQLExceptionOverride {

    /**
     * H2's code for a database that was closed, here because its store broke.
     */
    static final int DATABASE_IS_CLOSED = 90098;

    /**
     * H2's code for a failed read or write of a file.
     */
    static final int IO_EXCEPTION = 90028;

    /**
     * H2's code for a corrupt database file.
     */
    static final int FILE_CORRUPTED = 90030;

    /**
     * H2's code for a general error, which wraps a store failure it has no other code for.
     */
    static final int GENERAL_ERROR = 50000;

    /**
     * How many causes and chained exceptions are looked at, so a cycle cannot loop.
     */
    private static final int DEPTH = 12;

    /**
     * How long the error is not logged again.
     */
    private static final long QUIET_NANOS = TimeUnit.MINUTES.toNanos(1);

    /**
     * Logs a broken store.
     */
    private static final Logger LOG = LoggerFactory.getLogger(BrokenDatabaseEviction.class);

    /**
     * Has the pool close every connection.
     */
    @NotNull
    private final Runnable evictAll;

    /**
     * The clock, in nanoseconds.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * When the error was last logged, or {@link Long#MIN_VALUE} before the first time.
     */
    @NotNull
    private final AtomicLong logged = new AtomicLong(Long.MIN_VALUE);

    /**
     * Creates the override.
     *
     * @param evictAll has the pool close every connection: those idle at once, those in use once they are returned
     * @throws NullPointerException if {@code evictAll} is {@code null}
     */
    public BrokenDatabaseEviction(@NotNull final Runnable evictAll) {
        this(evictAll, System::nanoTime);
    }

    /**
     * Creates the override with a clock.
     *
     * @param evictAll has the pool close every connection
     * @param clock    the clock, in nanoseconds
     * @throws NullPointerException if an argument is {@code null}
     */
    BrokenDatabaseEviction(@NotNull final Runnable evictAll, @NotNull final LongSupplier clock) {
        this.evictAll = Objects.requireNonNull(evictAll, "evictAll");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Decides what becomes of a connection that failed: after a broken store it and every other connection are
     * closed; otherwise the pool's own rules decide.
     *
     * @param failure the failure
     * @return {@link SQLExceptionOverride.Override#MUST_EVICT} after a broken store, otherwise
     *         {@link SQLExceptionOverride.Override#CONTINUE_EVICT}
     */
    @NotNull
    @java.lang.Override
    public SQLExceptionOverride.Override adjudicate(@NotNull final SQLException failure) {
        if (!broken(failure)) {
            return SQLExceptionOverride.Override.CONTINUE_EVICT;
        }
        final long now = this.clock.getAsLong();
        final long last = this.logged.get();
        if ((last == Long.MIN_VALUE || now - last >= QUIET_NANOS) && this.logged.compareAndSet(last, now)) {
            LOG.error("The database stopped working: H2 reports that its file store failed ({}). All database "
                    + "connections are being closed, so the next request opens the database file again with what "
                    + "was saved to it. If this message repeats, stop the server, back up the data directory and "
                    + "start the server again.", failure.getMessage(), failure);
        }
        try {
            this.evictAll.run();
        } catch (final RuntimeException failed) {
            LOG.warn("Closing the database connections after the store failed did not work", failed);
        }
        return SQLExceptionOverride.Override.MUST_EVICT;
    }

    /**
     * Tells whether a failure, or one it was caused by or chained to, is a broken H2 store.
     *
     * @param failure the failure
     * @return {@code true} for a broken store
     */
    static boolean broken(@NotNull final SQLException failure) {
        Throwable current = failure;
        for (int step = 0; current != null && step < DEPTH; step++) {
            if (current instanceof final SQLException sql && brokenCode(sql.getErrorCode(), sql.getMessage())) {
                return true;
            }
            current = next(current);
        }
        return false;
    }

    /**
     * Tells whether an H2 error code and message name a broken store.
     *
     * @param code    the error code
     * @param message the message
     * @return {@code true} for a broken store
     */
    private static boolean brokenCode(final int code, @Nullable final String message) {
        if (code == DATABASE_IS_CLOSED || code == IO_EXCEPTION || code == FILE_CORRUPTED) {
            return true;
        }
        if (code != GENERAL_ERROR || message == null) {
            return false;
        }
        final String text = message.toLowerCase(Locale.ROOT);
        return text.contains("mvstoreexception") || text.contains("old transaction with the same id");
    }

    /**
     * Returns the exception a failure was caused by, or else the one chained to it.
     *
     * @param failure the failure
     * @return the next exception, or {@code null} at the end
     */
    @Nullable
    private static Throwable next(@NotNull final Throwable failure) {
        if (failure.getCause() != null) {
            return failure.getCause();
        }
        return failure instanceof final SQLException sql ? sql.getNextException() : null;
    }
}
