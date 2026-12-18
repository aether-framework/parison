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

package de.splatgames.parison.server.content.history.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks on H2 that every statement of {@link ContentChangeStore} reads an index of {@code content_change} and that
 * a page of a thousand rows is served in under 100 ms.
 *
 * <p>H2 gives the foreign key on {@code document_id} an index of its own and may read that one for a page of the
 * whole document instead of the time index; both serve the statement without a scan of the table. Statements under a
 * path must read the path index.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PostgresContentChangeIndexTest
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DisabledIfSystemProperty(named = "parison.test.database", matches = "postgresql",
        disabledReason = "reads H2's plans; PostgresContentChangeIndexTest checks PostgreSQL")
final class ContentChangeIndexTest {

    /**
     * The time a page of a thousand rows must be served in, judged on the fastest of many reads.
     */
    private static final Duration LIMIT = Patience.of(Duration.ofMillis(100));

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Places rows and asks for plans.
     */
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("H2 reads an index for every history statement and serves 1,000 rows in under 100 ms")
    void readsIndexes() {
        final HistoryIndexChecks checks = new HistoryIndexChecks(this.port, this.jdbc);

        assertThat(this.jdbc.queryForObject("select count(*) from flyway_schema_history where version = '1.1' "
                + "and success", Integer.class)).as("the H2 migration with the path index").isEqualTo(1);
        // H2 names the foreign key's index itself, and renames it whenever a migration rebuilds the table, so the
        // index is found by what it holds: the one generated index on document_id alone.
        final String foreignKeyIndex = this.jdbc.queryForObject("select index_name from "
                + "information_schema.index_columns where table_name = 'content_change' and column_name = "
                + "'document_id' and index_name like 'CONSTRAINT%' and index_name in (select index_name from "
                + "information_schema.index_columns where table_name = 'content_change' group by index_name having "
                + "count(*) = 1)", String.class);
        for (final HistoryIndexChecks.Plan plan : checks.plans(null, null)) {
            assertThat(plan.plan()).as(plan.statement()).doesNotContain("tableScan");
            if (plan.index().equals("ix_content_change_document_time")) {
                assertThat(plan.plan()).as(plan.statement()).containsAnyOf("public." + plan.index(),
                        "public." + foreignKeyIndex);
            } else {
                assertThat(plan.plan()).as(plan.statement()).contains("public." + plan.index());
            }
        }
        // The limit stays 100 ms. The fastest of up to 30 timed reads is judged, after a warm-up, because one read
        // slowed by a loaded machine says nothing about what the code costs.
        assertThat(checks.fastestFullPage(LIMIT)).isLessThan(LIMIT);
        checks.deleteProject();
    }
}
