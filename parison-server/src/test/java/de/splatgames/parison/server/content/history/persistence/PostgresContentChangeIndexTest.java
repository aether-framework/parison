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

import de.splatgames.parison.server.ParisonServerApplication;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Checks on a real PostgreSQL database that the path is stored in the {@code C} collation, that every statement of
 * {@link ContentChangeStore} can read an index of {@code content_change}, and that a page of a thousand rows is served
 * in under 100 ms.
 *
 * <p>The test needs a database it may change, given by the environment variables {@code PARISON_TEST_POSTGRES_URL}
 * (for example {@code jdbc:postgresql://localhost:5432/parison_test}), {@code PARISON_TEST_POSTGRES_USER} and
 * {@code PARISON_TEST_POSTGRES_PASSWORD}. Without the URL it is skipped, unless the tests run on PostgreSQL throughout
 * (the build's second test run); then it uses the database every test gets. The table is analyzed before the plans are
 * read, and sequential scans are turned off for them: a small table is scanned whatever indexes it has, so the check
 * is that the index each statement was designed for serves it. Sequential and bitmap scans are turned off for the
 * plans, and sorts too for the two statements that read rows in path order, so each plan must read the intended
 * index. Instead of a time, the measured plans of full pages, of the whole document and under
 * one entry's path, show that their intended index reads exactly the rows of the page, none of the busy document
 * beside it and none of other entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentChangeIndexTest
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Tag("postgres")
@EnabledIf(value = "de.splatgames.parison.server.testing.TestPostgres#available",
        disabledReason = "needs PostgreSQL: runs in the build's PostgreSQL run, or set PARISON_TEST_POSTGRES_URL, "
                + "_USER and _PASSWORD")
final class PostgresContentChangeIndexTest {

    /**
     * Turns off the plans that read no index or read it as a bitmap, so the plan names the index that serves the
     * statement: a small table is scanned, and a bitmap scan of a cheaper index can win, whatever indexes it has.
     */
    private static final String SETUP = "set enable_seqscan = off; set enable_bitmapscan = off";

    /**
     * Also turns off sorting, for the statements that read their rows in path order: their index delivers that order,
     * and without this a sort over the time index, which narrows by time or holds every row under the path, can cost
     * less.
     */
    private static final String SETUP_IN_PATH_ORDER = SETUP + "; set enable_sort = off";

    /**
     * Restores the planner settings {@link #SETUP} and {@link #SETUP_IN_PATH_ORDER} changed.
     */
    private static final String TEARDOWN = "reset enable_seqscan; reset enable_bitmapscan; reset enable_sort";

    /**
     * The statements that read their rows in path order, through the path index.
     */
    private static final Set<String> IN_PATH_ORDER = Set.of("the latest change per path",
            "the rows a save may continue");

    /**
     * The scan of {@code content_change} in a measured plan: the index it reads and the rows it returned.
     */
    private static final Pattern SCAN = Pattern.compile("Index Scan using (\\S+) on content_change\\b.*actual "
            + "rows=([0-9.]+)");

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

    /**
     * Points the server at the PostgreSQL database the environment names, if any.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void database(@NotNull final DynamicPropertyRegistry registry) {
        if (System.getenv("PARISON_TEST_POSTGRES_URL") == null) {
            // The tests run on PostgreSQL throughout, and the test database replaces the H2 one.
            return;
        }
        registry.add("spring.datasource.url", () -> System.getenv("PARISON_TEST_POSTGRES_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("PARISON_TEST_POSTGRES_USER",
                "parison"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault(
                "PARISON_TEST_POSTGRES_PASSWORD", ""));
    }

    @Test
    @DisplayName("PostgreSQL stores paths in C, serves every history statement from its index, and reads only the "
            + "rows of a full page")
    void readsIndexes() {
        assertThat(this.jdbc.queryForObject("select collation_name from information_schema.columns where "
                + "table_name = 'content_change' and column_name = 'path'", String.class)).isEqualTo("C");
        final HistoryIndexChecks checks = new HistoryIndexChecks(this.port, this.jdbc);
        this.jdbc.execute("analyze content_change");

        final List<HistoryIndexChecks.Plan> plans = checks.plans(SETUP, TEARDOWN);
        final List<HistoryIndexChecks.Plan> inPathOrder = checks.plans(SETUP_IN_PATH_ORDER, TEARDOWN);
        for (int index = 0; index < plans.size(); index++) {
            final HistoryIndexChecks.Plan plan = IN_PATH_ORDER.contains(plans.get(index).statement())
                    ? inPathOrder.get(index) : plans.get(index);
            assertThat(plan.plan()).as(plan.statement()).doesNotContain("Seq Scan")
                    .contains(" using " + plan.index() + " on content_change");
        }
        final List<HistoryIndexChecks.Plan> pages = checks.measuredFullPages(SETUP, TEARDOWN);
        final List<Integer> rows = List.of(HistoryIndexChecks.ROWS, HistoryIndexChecks.ROWS / HistoryIndexChecks.PATHS);
        for (int page = 0; page < pages.size(); page++) {
            final HistoryIndexChecks.Plan plan = pages.get(page);
            final Matcher scan = SCAN.matcher(plan.plan());
            assertThat(scan.find()).as(plan.statement() + ":\n" + plan.plan()).isTrue();
            assertThat(scan.group(1)).as(plan.statement()).isEqualTo(plan.index());
            assertThat(Double.parseDouble(scan.group(2))).as(plan.statement() + ": rows read")
                    .isEqualTo(rows.get(page).doubleValue());
        }
        checks.deleteProject();
    }
}
