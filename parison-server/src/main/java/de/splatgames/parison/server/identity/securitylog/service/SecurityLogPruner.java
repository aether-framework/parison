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

package de.splatgames.parison.server.identity.securitylog.service;

import de.splatgames.parison.server.identity.securitylog.persistence.SecurityEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes the security log entries that are older than {@link SecurityLogProperties#retention()}, once a day.
 *
 * <p>This is the only code that removes entries; everything else only appends to the log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SecurityLogPruner {

    /**
     * The property that holds the cron expression of the daily run; {@code -} turns the run off.
     */
    public static final String CRON_PROPERTY = "parison.security-log.prune-cron";

    /**
     * The cron expression when none is configured: 03:45 every night, after the content history's run.
     */
    public static final String DEFAULT_CRON = "0 45 3 * * *";

    /**
     * Logs what a run removed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(SecurityLogPruner.class);

    /**
     * Stores the log.
     */
    @NotNull
    private final SecurityEventRepository repository;

    /**
     * The retention.
     */
    @NotNull
    private final SecurityLogProperties properties;

    /**
     * The source of the current time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the pruner.
     *
     * @param repository stores the log
     * @param properties the retention
     * @param clock      the source of the current time
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecurityLogPruner(@NotNull final SecurityEventRepository repository,
                             @NotNull final SecurityLogProperties properties,
                             @NotNull final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Deletes the entries that happened before the retention reaches back. An entry exactly at that limit is kept.
     *
     * @return how many entries were deleted
     */
    @Scheduled(cron = "${" + CRON_PROPERTY + ":" + DEFAULT_CRON + "}")
    @Transactional
    public int prune() {
        final Instant limit = this.clock.instant().minus(this.properties.retention());
        final int deleted = this.repository.deleteOlderThan(limit);
        if (deleted > 0) {
            LOG.info("Deleted {} security log entries from before {}", deleted, limit);
        }
        return deleted;
    }
}
