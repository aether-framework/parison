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

package de.splatgames.parison.server.content.blob.service;

import de.splatgames.parison.server.content.blob.persistence.BlobRows;
import de.splatgames.parison.server.content.blob.service.media.PreviewStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Removes stored content that nobody uses, once it was not stored again for the grace period of
 * {@link BlobProperties#grace()}.
 *
 * <h2>What a run removes</h2>
 * <ol>
 *   <li><b>Unused rows.</b> Content with a row that no owner uses and that was last stored before the grace period
 *       began. Each is removed in a transaction of its own: the row first, by a statement that checks again that it
 *       is unused and old, then its bytes. Content put to use or stored again since it was listed stays.</li>
 *   <li><b>Bytes without a row.</b> Bytes in the {@link BlobStore} that the database has no row for and that were
 *       written before the grace period began, as a crash between writing the bytes and committing the row leaves
 *       them. The store takes them out of reach before it asks the database once more
 *       ({@link BlobStore#deleteUnreferenced}).</li>
 * </ol>
 * The run starts at {@value #CRON_PROPERTY}, by default {@value #DEFAULT_CRON} (04:15 every night in the server's time
 * zone); {@code -} turns it off. A run is idempotent: a second run right after the first removes nothing. Owners
 * record their use through {@link BlobService#use}; the collector itself knows no kind of owner.
 *
 * <p>The component is thread-safe; two runs at once remove each content at most once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlobService
 */
@Component
public class BlobCollector {

    /**
     * The property that holds the cron expression of the nightly run.
     */
    public static final String CRON_PROPERTY = "parison.blobs.collect-cron";

    /**
     * The cron expression when none is configured: 04:15 every night.
     */
    public static final String DEFAULT_CRON = "0 15 4 * * *";

    /**
     * How many unused rows are listed at once.
     */
    static final int BATCH = 500;

    /**
     * Logs what a run removed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(BlobCollector.class);

    /**
     * Keeps the bytes.
     */
    @NotNull
    private final BlobStore store;

    /**
     * Keeps the rows.
     */
    @NotNull
    private final BlobRows rows;

    /**
     * Keeps the previews, which go with their content.
     */
    @NotNull
    private final PreviewStore previews;

    /**
     * The grace period.
     */
    @NotNull
    private final BlobProperties properties;

    /**
     * The source of the current time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs each removal in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Creates the collector.
     *
     * @param store        keeps the bytes
     * @param rows         keeps the rows
     * @param previews     keeps the previews, which go with their content
     * @param properties   the grace period
     * @param clock        the source of the current time
     * @param transactions the transaction manager each removal runs with
     * @throws NullPointerException if an argument is {@code null}
     */
    public BlobCollector(@NotNull final BlobStore store,
                         @NotNull final BlobRows rows,
                         @NotNull final PreviewStore previews,
                         @NotNull final BlobProperties properties,
                         @NotNull final Clock clock,
                         @NotNull final PlatformTransactionManager transactions) {
        this.store = Objects.requireNonNull(store, "store");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.previews = Objects.requireNonNull(previews, "previews");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Removes the content nobody uses, with its previews, and the previews of content that is gone.
     *
     * @return how many rows with their bytes, and how many bytes without a row, were removed
     * @throws UncheckedIOException if the store cannot be listed or content cannot be removed; what was removed
     *                              before stays removed
     */
    @NotNull
    @Scheduled(cron = "${" + CRON_PROPERTY + ":" + DEFAULT_CRON + "}")
    public Collected collect() {
        final Instant before = this.clock.instant().minus(this.properties.grace());
        final int unused = this.collectUnusedRows(before);
        final int orphans = this.collectOrphans(before);
        final int previewsGone = this.previews.sweep(before, hash -> this.exists(hash));
        if (previewsGone > 0) {
            LOG.info("Removed {} previews of content that is gone", previewsGone);
        }
        if (unused + orphans > 0) {
            LOG.info("Removed unused stored content: {} with their rows, {} without a row", unused, orphans);
        }
        return new Collected(unused, orphans);
    }

    /**
     * Removes the rows nobody uses and their bytes.
     *
     * @param before only content last stored before this time is removed
     * @return how many were removed
     */
    private int collectUnusedRows(@NotNull final Instant before) {
        int removed = 0;
        List<BlobHash> batch = this.unused(before);
        while (!batch.isEmpty()) {
            int removedNow = 0;
            for (final BlobHash hash : batch) {
                if (this.removeUnused(hash, before)) {
                    removedNow++;
                }
            }
            removed += removedNow;
            if (batch.size() < BATCH || removedNow == 0) {
                break;
            }
            batch = this.unused(before);
        }
        return removed;
    }

    /**
     * Lists a batch of unused rows.
     *
     * @param before the time content must have been last stored before
     * @return the hashes
     */
    @NotNull
    private List<BlobHash> unused(@NotNull final Instant before) {
        return Objects.requireNonNull(this.transactions.execute(status -> this.rows.unusedBefore(before, BATCH)));
    }

    /**
     * Removes one unused row and its bytes in a transaction; the row goes first, so a failure to remove the bytes
     * rolls the row back. A failure for one content is logged and leaves it for the next run, so the run goes on
     * with the others.
     *
     * @param hash   the content
     * @param before the time it must have been last stored before
     * @return {@code true} if it was removed
     */
    private boolean removeUnused(@NotNull final BlobHash hash, @NotNull final Instant before) {
        try {
            return this.removeUnusedNow(hash, before);
        } catch (final DataAccessException | UncheckedIOException exception) {
            LOG.warn("Unused content {} stays until the next run: {}", hash, exception.getMessage());
            return false;
        }
    }

    /**
     * Removes one unused row and its bytes in a transaction, failing as the database or the store fails.
     *
     * @param hash   the content
     * @param before the time it must have been last stored before
     * @return {@code true} if it was removed
     * @throws DataAccessException  if the database fails, for example when an owner started to use the content
     * @throws UncheckedIOException if the bytes cannot be removed; the row is kept then
     */
    private boolean removeUnusedNow(@NotNull final BlobHash hash, @NotNull final Instant before) {
        return Boolean.TRUE.equals(this.transactions.execute(status -> {
            if (!this.rows.deleteUnused(hash, before)) {
                return Boolean.FALSE;
            }
            try {
                this.store.delete(hash);
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
            this.previews.deleteAll(hash);
            return Boolean.TRUE;
        }));
    }

    /**
     * Removes bytes the database has no row for.
     *
     * @param before only bytes written before this time are removed
     * @return how many were removed
     */
    private int collectOrphans(@NotNull final Instant before) {
        final List<BlobHash> candidates = new ArrayList<>();
        try {
            this.store.forEach(stored -> {
                if (stored.modified().isBefore(before) && !this.exists(stored.hash())) {
                    candidates.add(stored.hash());
                }
            });
            int removed = 0;
            for (final BlobHash hash : candidates) {
                try {
                    if (this.store.deleteUnreferenced(hash, before, () -> !this.exists(hash))) {
                        removed++;
                    }
                } catch (final DataAccessException | IOException exception) {
                    LOG.warn("Content {} without a row stays until the next run: {}", hash, exception.getMessage());
                }
            }
            return removed;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Tells whether the database has a row for content.
     *
     * @param hash the content
     * @return {@code true} if it has
     */
    private boolean exists(@NotNull final BlobHash hash) {
        return Boolean.TRUE.equals(this.transactions.execute(status -> this.rows.exists(hash)));
    }

    /**
     * What one run of {@link #collect()} removed.
     *
     * @param unused  the content removed with its row
     * @param orphans the bytes removed that had no row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Collected(int unused, int orphans) {
    }
}
