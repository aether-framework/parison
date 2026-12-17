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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks that the daily run deletes exactly the security log entries older than the retention, on a
 * {@link SettableClock}, and how {@link SecurityLogProperties} binds and validates the retention.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:securitylogretention;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.security-log.prune-cron=-",
                "parison.history.prune-cron=-", "parison.security-log.retention=30d"})
@ActiveProfiles("test")
@Import(SecurityLogRetentionTest.Clocks.class)
final class SecurityLogRetentionTest {

    /**
     * Writes entries.
     */
    @Autowired
    private SecurityEvents events;

    /**
     * Runs the retention.
     */
    @Autowired
    private SecurityLogPruner pruner;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Reads the table directly.
     */
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("deletes the entries older than the retention and keeps the one exactly at the limit")
    void deletesOnlyOldEntries() {
        this.jdbc.update("delete from security_event");
        this.record("first");
        this.clock.advance(Duration.ofDays(10));
        this.record("second");
        this.clock.advance(Duration.ofDays(20));

        assertThat(this.pruner.prune()).as("the first entry is exactly 30 days old").isZero();
        assertThat(this.settings()).containsExactly("first", "second");

        this.clock.advance(Duration.ofSeconds(1));
        assertThat(this.pruner.prune()).isEqualTo(1);
        assertThat(this.settings()).containsExactly("second");

        this.clock.advance(Duration.ofDays(10));
        this.record("third");
        assertThat(this.pruner.prune()).isEqualTo(1);
        assertThat(this.settings()).containsExactly("third");
        assertThat(this.pruner.prune()).as("a second run finds nothing more").isZero();
    }

    @Test
    @DisplayName("keeps two years when nothing is configured and refuses a retention that is not positive")
    void bindsTheRetention() {
        assertThat(bind(Map.of("parison.other", "x")).retention()).isEqualTo(Duration.ofDays(730));
        assertThat(bind(Map.of("parison.security-log.retention", "P1095D")).retention())
                .isEqualTo(Duration.ofDays(1095));
        assertThatThrownBy(() -> bind(Map.of("parison.security-log.retention", "0d")))
                .isInstanceOf(BindException.class).rootCause()
                .hasMessage("parison.security-log.retention must be positive; it is PT0S");
        assertThatThrownBy(() -> bind(Map.of("parison.security-log.retention", "-1d")))
                .isInstanceOf(BindException.class);
        assertThatThrownBy(() -> new SecurityLogProperties(null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Writes one entry whose {@code setting} detail names it.
     *
     * @param name the name of the entry
     */
    private void record(@NotNull final String name) {
        this.events.event(SecurityEventKind.SETTINGS_CHANGED).detail("setting", name).record();
    }

    /**
     * Reads the names of the entries left, oldest first.
     *
     * @return the names
     */
    @NotNull
    private List<String> settings() {
        return this.jdbc.queryForList("select details from security_event order by id", String.class).stream()
                .map(details -> details.replaceAll(".*\"setting\":\"([^\"]*)\".*", "$1")).toList();
    }

    /**
     * Binds the properties from a map.
     *
     * @param values the property values
     * @return the bound properties
     */
    @NotNull
    private static SecurityLogProperties bind(@NotNull final Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("parison.security-log",
                SecurityLogProperties.class);
    }

    /**
     * Gives the server a clock the test sets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
