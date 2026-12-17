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

package de.splatgames.parison.server.content.history.service;

import de.splatgames.parison.server.content.document.persistence.PartStore;
import de.splatgames.parison.server.content.history.persistence.ContentChangeStore;
import de.splatgames.parison.server.content.history.persistence.StrokeStore;
import de.splatgames.parison.server.content.live.persistence.LandedOperations;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes content history rows beyond the bounds of {@link HistoryProperties}: rows whose latest change is older
 * than the retention, and per document and path every row beyond the newest {@code max-per-path}; and the stored
 * states of parts older than the retention, except the newest older state of each part, and those older than
 * {@link #EXACT_STATES} that a newer state of the same part in the same ten minutes replaces.
 *
 * <p>The pruner runs at {@value #CRON_PROPERTY}, by default {@value #DEFAULT_CRON} (03:30 every night in the server's
 * time zone); {@code -} turns it off. Pruning is idempotent: a second run right after the first removes nothing. It
 * runs in one transaction and reads the whole table, which is why it runs at night rather than with every save.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HistoryProperties
 */
@Component
public class HistoryPruner {

    /**
     * The property that holds the cron expression of the nightly run.
     */
    public static final String CRON_PROPERTY = "parison.history.prune-cron";

    /**
     * The cron expression when none is configured: 03:30 every night.
     */
    public static final String DEFAULT_CRON = "0 30 3 * * *";

    /**
     * How long every stored state of a part is kept; older states are thinned to the newest one per part and ten
     * minutes, so restores within a day are exact and older ones land on the end of a ten-minute window.
     */
    public static final Duration EXACT_STATES = PartStore.EXACT_STATES;

    /**
     * Logs what a run removed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(HistoryPruner.class);

    /**
     * Stores the history.
     */
    @NotNull
    private final ContentChangeStore store;

    /**
     * The bounds.
     */
    @NotNull
    private final HistoryProperties properties;

    /**
     * The source of the current time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Stores the states of the parts of documents stored in parts.
     */
    @NotNull
    private final PartStore parts;

    /**
     * Keeps the stroke journal.
     */
    @NotNull
    private final StrokeStore strokes;

    /**
     * Remembers which live operations landed.
     */
    @NotNull
    private final LandedOperations landed;

    /**
     * Creates the pruner.
     *
     * @param store      stores the history
     * @param properties the bounds
     * @param clock      the source of the current time
     * @param parts      stores the states of the parts of documents stored in parts
     * @param strokes    keeps the stroke journal
     * @param landed     remembers which live operations landed
     * @throws NullPointerException if an argument is {@code null}
     */
    public HistoryPruner(@NotNull final ContentChangeStore store,
                         @NotNull final HistoryProperties properties,
                         @NotNull final Clock clock,
                         @NotNull final PartStore parts,
                         @NotNull final StrokeStore strokes,
                         @NotNull final LandedOperations landed) {
        this.landed = Objects.requireNonNull(landed, "landed");
        this.strokes = Objects.requireNonNull(strokes, "strokes");
        this.parts = Objects.requireNonNull(parts, "parts");
        this.store = Objects.requireNonNull(store, "store");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Removes the rows beyond the bounds, and forgets the live operations nobody sends again any more.
     *
     * @return how many rows were removed for their age and for the per-path maximum
     */
    @NotNull
    @Scheduled(cron = "${" + CRON_PROPERTY + ":" + DEFAULT_CRON + "}")
    @Transactional
    public Pruned prune() {
        this.landed.prune(this.clock.instant());
        final int old = this.store.deleteOlderThan(this.clock.instant().minus(this.properties.retention()));
        final int beyond = this.store.deleteBeyond(this.properties.maxPerPath());
        final int states = this.parts.pruneStates(this.clock.instant().minus(this.properties.retention()),
                this.clock.instant().minus(EXACT_STATES));
        final int strokes = this.strokes.deleteOlderThan(this.clock.instant().minus(this.properties.retention()));
        if (old + beyond + states + strokes > 0) {
            LOG.info("Pruned the content history: {} rows older than {}, {} rows beyond {} per path, {} states of "
                    + "parts, {} strokes", old, this.properties.retention(), beyond, this.properties.maxPerPath(),
                    states, strokes);
        }
        return new Pruned(old, beyond, states, strokes);
    }

    /**
     * What one run of {@link #prune()} removed.
     *
     * @param older  the rows older than the retention
     * @param beyond the rows beyond the per-path maximum
     * @param states the stored states of parts removed: those older than the retention that a newer state older than
     *               the retention replaces (the newest older state of each part stays, since it is what the part held
     *               at the start of the retention), and those older than {@link #EXACT_STATES} that a newer state of
     *               the same part in the same ten minutes replaces
     * @param strokes the entries of the stroke journal whose latest slice is older than the retention
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pruned(int older, int beyond, int states, int strokes) {
    }
}
