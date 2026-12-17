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

package de.splatgames.parison.server.workspace.activity.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP the document changes per day: local day boundaries in several time zones, the four
 * groupings, access and the parameter checks.
 *
 * <p>The tests write change rows with chosen times straight into the database, because the server records changes
 * only at the current time. A test whose local day ends while it runs is skipped rather than failed, since its
 * expected days no longer hold.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:daily;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class DailyActivityApiTest {

    /**
     * Makes the user names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The statement that writes one change row.
     */
    private static final String INSERT = "insert into document_change (id, project_id, document_id, document_name, "
            + "module_id, type_name, user_id, kind, changed_at) values (?, ?, ?, 'Doc', ?, 'table', ?, ?, ?)";

    /**
     * A zone with daylight saving time.
     */
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    /**
     * A zone whose offset is not a whole number of hours.
     */
    private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");

    /**
     * The smallest step the database stores.
     */
    private static final Duration MICRO = Duration.ofNanos(1_000);

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Writes change rows with chosen times.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The prefix of this test's user names.
     */
    private String prefix;

    /**
     * The owner of the projects under test.
     */
    private HttpTestClient owner;

    /**
     * The account id of the owner.
     */
    private UUID ownerId;

    /**
     * The id of the first project under test.
     */
    private String first;

    /**
     * The id of the second project under test.
     */
    private String second;

    @BeforeEach
    void createProjects() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.prefix = "d" + RUN.incrementAndGet();
        this.owner = this.admin.createUser(this.port, this.prefix + "owner");
        this.ownerId = this.userId(this.prefix + "owner");
        this.first = this.project("Alpha " + this.prefix);
        this.second = this.project("Beta " + this.prefix);
    }

    @Test
    @DisplayName("counts a change on its local date in Berlin, from the first instant of a day to the last")
    void countsBerlinDays() {
        final LocalDate today = LocalDate.now(BERLIN);
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(today.minusDays(3), BERLIN)
                .minus(MICRO));
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(today.minusDays(2), BERLIN));
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(today, BERLIN).minus(MICRO));
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(today, BERLIN));
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(today, BERLIN)
                .plus(Duration.ofMinutes(30)));
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(today.plusDays(1), BERLIN));

        final JsonNode daily = this.daily(this.owner, "?days=3&zone=Europe/Berlin&projectId=" + this.first, BERLIN,
                today);

        assertThat(texts(daily.get("days"))).containsExactly(today.minusDays(2).toString(),
                today.minusDays(1).toString(), today.toString());
        assertThat(daily.get("series").toString()).isEqualTo("[{\"key\":\"core.translation\",\"label\":"
                + "\"Translation\",\"counts\":[1,1,2]}]");
    }

    @Test
    @DisplayName("counts days at half-hour offsets and in UTC by their own midnights")
    void countsOtherZones() {
        final LocalDate kolkataToday = LocalDate.now(KOLKATA);
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(kolkataToday, KOLKATA)
                .minus(MICRO));
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", start(kolkataToday, KOLKATA));
        final JsonNode kolkata = this.daily(this.owner, "?days=2&zone=Asia/Kolkata&projectId=" + this.first, KOLKATA,
                kolkataToday);
        assertThat(series(kolkata, "core.translation")).containsExactly(1L, 1L);

        final LocalDate utcToday = LocalDate.now(ZoneOffset.UTC);
        this.change(this.second, "core.translation", this.ownerId, "UPDATED", start(utcToday, ZoneOffset.UTC)
                .minus(MICRO));
        this.change(this.second, "core.translation", this.ownerId, "UPDATED", start(utcToday, ZoneOffset.UTC));
        final JsonNode utc = this.daily(this.owner, "?days=2&projectId=" + this.second, ZoneOffset.UTC, utcToday);
        assertThat(texts(utc.get("days"))).containsExactly(utcToday.minusDays(1).toString(), utcToday.toString());
        assertThat(series(utc, "core.translation")).containsExactly(1L, 1L);
    }

    @Test
    @DisplayName("keeps every local midnight and every last instant of a day on its date across a year of Berlin "
            + "daylight saving changes")
    void countsAcrossDaylightSavingChanges() {
        final LocalDate today = LocalDate.now(BERLIN);
        final List<Object[]> rows = new ArrayList<>();
        for (int back = 0; back < 366; back++) {
            final LocalDate day = today.minusDays(back);
            rows.add(row(this.first, "core.translation", this.ownerId, "UPDATED", start(day, BERLIN)));
            rows.add(row(this.first, "core.translation", this.ownerId, "UPDATED", start(day.plusDays(1), BERLIN)
                    .minus(MICRO)));
        }
        this.jdbc.batchUpdate(INSERT, rows);

        final JsonNode daily = this.daily(this.owner, "?days=366&zone=Europe/Berlin&projectId=" + this.first, BERLIN,
                today);

        assertThat(daily.get("days").size()).isEqualTo(366);
        assertThat(daily.get("days").get(0).stringValue()).isEqualTo(today.minusDays(365).toString());
        assertThat(series(daily, "core.translation")).hasSize(366).containsOnly(2L);
    }

    @Test
    @DisplayName("groups by module, project, user and kind, ordered by key, with labels")
    void groupsChanges() {
        final HttpTestClient editor = this.admin.createUser(this.port, this.prefix + "editor");
        final UUID editorId = this.userId(this.prefix + "editor");
        final Instant now = Instant.now();
        final LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", now);
        this.change(this.first, "core.translation", editorId, "RENAMED", now);
        this.change(this.first, "acme.gone", null, "DELETED", now);
        this.change(this.second, "core.translation", this.ownerId, "CREATED", now);
        this.change(this.second, "core.translation", this.ownerId, "UPDATED", now);
        assertThat(editor.send("GET", "/api/v1/activity/daily", null).tree().get("series").isEmpty())
                .as("the editor is no member").isTrue();

        assertThat(this.daily(this.owner, "?days=1", ZoneOffset.UTC, today).get("series").toString())
                .isEqualTo("[{\"key\":\"acme.gone\",\"label\":\"acme.gone\",\"counts\":[1]},"
                        + "{\"key\":\"core.translation\",\"label\":\"Translation\",\"counts\":[4]}]");
        assertThat(this.daily(this.owner, "?days=1&group=KIND", ZoneOffset.UTC, today).get("series").toString())
                .isEqualTo("[{\"key\":\"CREATED\",\"label\":\"CREATED\",\"counts\":[1]},"
                        + "{\"key\":\"DELETED\",\"label\":\"DELETED\",\"counts\":[1]},"
                        + "{\"key\":\"RENAMED\",\"label\":\"RENAMED\",\"counts\":[1]},"
                        + "{\"key\":\"UPDATED\",\"label\":\"UPDATED\",\"counts\":[2]}]");
        assertThat(this.daily(this.owner, "?days=1&group=USER", ZoneOffset.UTC, today).get("series").toString())
                .isEqualTo("[{\"key\":\"\",\"label\":\"\",\"counts\":[1]},"
                        + "{\"key\":\"" + this.prefix + "editor\",\"label\":\"" + this.prefix + "editor\","
                        + "\"counts\":[1]},"
                        + "{\"key\":\"" + this.prefix + "owner\",\"label\":\"" + this.prefix + "owner\","
                        + "\"counts\":[3]}]");
        final List<String> projects = new ArrayList<>(List.of(this.first, this.second));
        Collections.sort(projects);
        final JsonNode byProject = this.daily(this.owner, "?days=1&group=PROJECT", ZoneOffset.UTC, today)
                .get("series");
        assertThat(texts(byProject, "key")).containsExactlyElementsOf(projects);
        assertThat(byProject.get(projects.indexOf(this.first)).toString()).isEqualTo("{\"key\":\"" + this.first
                + "\",\"label\":\"Alpha " + this.prefix + "\",\"counts\":[3]}");
        assertThat(byProject.get(projects.indexOf(this.second)).get("label").stringValue())
                .isEqualTo("Beta " + this.prefix);
        assertThat(this.daily(this.owner, "?days=1&group=PROJECT&projectId=" + this.second, ZoneOffset.UTC, today)
                .get("series").toString()).isEqualTo("[{\"key\":\"" + this.second + "\",\"label\":\"Beta "
                + this.prefix + "\",\"counts\":[2]}]");
    }

    @Test
    @DisplayName("counts the changes the server records")
    void countsRecordedChanges() {
        final String project = "/api/v1/projects/" + this.first;
        final HttpTestClient.Answer created = this.owner.send("POST", project + "/documents", HttpTestClient.json(
                Map.of("module", "core.translation", "type", "table", "name", "Main")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(this.owner.send("DELETE", created.location() + "?version=0", null).status()).isEqualTo(200);
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);

        assertThat(this.daily(this.owner, "?days=1&group=KIND&projectId=" + this.first, ZoneOffset.UTC, today)
                .get("series").toString()).isEqualTo("[{\"key\":\"CREATED\",\"label\":\"CREATED\",\"counts\":[1]},"
                + "{\"key\":\"DELETED\",\"label\":\"DELETED\",\"counts\":[1]}]");
    }

    @Test
    @DisplayName("hides projects the user is no member of and checks its parameters")
    void checksAccessAndParameters() {
        this.change(this.first, "core.translation", this.ownerId, "UPDATED", Instant.now());
        final HttpTestClient stranger = this.admin.createUser(this.port, this.prefix + "stranger");

        assertThat(stranger.send("GET", "/api/v1/activity/daily", null).tree().get("series").isEmpty()).isTrue();
        assertThat(stranger.send("GET", "/api/v1/activity/daily?projectId=" + this.first, null).status())
                .isEqualTo(404);
        assertThat(this.admin.send("GET", "/api/v1/activity/daily?group=PROJECT", null).body())
                .as("administrators see every project").contains(this.first);
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final JsonNode defaults = this.daily(this.owner, "", ZoneOffset.UTC, today);
        assertThat(defaults.get("days").size()).isEqualTo(30);
        assertThat(defaults.get("days").get(29).stringValue()).isEqualTo(today.toString());
        assertThat(series(defaults, "core.translation")).hasSize(30);
        assertThat(this.owner.send("GET", "/api/v1/activity/daily?days=366", null).tree().get("days").size())
                .isEqualTo(366);
        assertThat(this.owner.send("GET", "/api/v1/activity/daily?days=1", null).tree().get("days").size())
                .isEqualTo(1);

        assertThat(this.owner.send("GET", "/api/v1/activity/daily?days=0", null).detail())
                .isEqualTo("The number of days must be between 1 and 366; it is 0");
        assertThat(this.owner.send("GET", "/api/v1/activity/daily?days=367", null).status()).isEqualTo(422);
        assertThat(this.owner.send("GET", "/api/v1/activity/daily?group=module", null).detail())
                .isEqualTo("There is no group \"module\"; use MODULE, PROJECT, USER or KIND");
        final HttpTestClient.Answer zone = this.owner.send("GET", "/api/v1/activity/daily?zone=Mars/Olympus", null);
        assertThat(zone.status()).isEqualTo(422);
        assertThat(zone.detail()).isEqualTo("\"Mars/Olympus\" is not a time zone; use an IANA time zone id such as "
                + "Europe/Berlin or UTC");
        assertThat(this.owner.send("GET", "/api/v1/activity/daily?projectId=019a0000-0000-7000-8000-000000000009",
                null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("the OpenAPI document describes the daily activity")
    void openApiDescribesDailyActivity() {
        assertThat(this.admin.send("GET", "/v3/api-docs", null).body())
                .contains("\"/api/v1/activity/daily\"")
                .contains("\"summary\":\"Counts document changes per day\"")
                .contains("\"DailyActivity\"")
                .contains("\"ActivitySeries\"");
    }

    /**
     * Requests the daily activity and skips the test if the local day ended meanwhile.
     *
     * @param client the client asking
     * @param query  the query string, empty or starting with {@code ?}
     * @param zone   the zone the expected days are based on
     * @param today  the date the expected days end with
     * @return the answer
     */
    @NotNull
    private JsonNode daily(@NotNull final HttpTestClient client,
                           @NotNull final String query,
                           @NotNull final ZoneId zone,
                           @NotNull final LocalDate today) {
        final HttpTestClient.Answer answer = client.send("GET", "/api/v1/activity/daily" + query, null);
        assumeTrue(LocalDate.now(zone).equals(today), "the day in " + zone + " ended during the test");
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Creates a project of the owner with Translation enabled.
     *
     * @param name the project name
     * @return the project id
     */
    @NotNull
    private String project(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(
                Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.owner.send("PUT", created.location() + "/modules/core.translation", null);
        return created.tree().get("id").stringValue();
    }

    /**
     * Returns the account id of a user.
     *
     * @param username the login name
     * @return the id
     */
    @NotNull
    private UUID userId(@NotNull final String username) {
        return this.jdbc.queryForObject("select id from app_user where username = ?", UUID.class, username);
    }

    /**
     * Writes a change row.
     *
     * @param projectId the project id
     * @param module    the module id
     * @param userId    the user, or {@code null} for a removed account
     * @param kind      the kind of change
     * @param at        when it happened
     */
    private void change(@NotNull final String projectId,
                        @NotNull final String module,
                        @Nullable final UUID userId,
                        @NotNull final String kind,
                        @NotNull final Instant at) {
        this.jdbc.update(INSERT, row(projectId, module, userId, kind, at));
    }

    /**
     * Returns the values of a change row.
     *
     * @param projectId the project id
     * @param module    the module id
     * @param userId    the user, or {@code null} for a removed account
     * @param kind      the kind of change
     * @param at        when it happened
     * @return the values in the order of {@link #INSERT}
     */
    @NotNull
    private static Object[] row(@NotNull final String projectId,
                                @NotNull final String module,
                                @Nullable final UUID userId,
                                @NotNull final String kind,
                                @NotNull final Instant at) {
        return new Object[] {UUID.randomUUID(), UUID.fromString(projectId), UUID.randomUUID(), module, userId, kind,
                OffsetDateTime.ofInstant(at, ZoneOffset.UTC)};
    }

    /**
     * Returns the first instant of a date in a zone.
     *
     * @param date the date
     * @param zone the zone
     * @return the start of the day
     */
    @NotNull
    private static Instant start(@NotNull final LocalDate date, @NotNull final ZoneId zone) {
        return date.atStartOfDay(zone).toInstant();
    }

    /**
     * Returns the counts of one series.
     *
     * @param daily the answer
     * @param key   the series key
     * @return the counts
     */
    @NotNull
    private static List<Long> series(@NotNull final JsonNode daily, @NotNull final String key) {
        for (final JsonNode series : daily.get("series").values()) {
            if (series.get("key").stringValue().equals(key)) {
                return series.get("counts").values().stream().map(JsonNode::longValue).toList();
            }
        }
        throw new AssertionError("No series " + key + " in " + daily);
    }

    /**
     * Returns the texts of an array.
     *
     * @param array the array of strings
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode array) {
        return array.values().stream().map(JsonNode::stringValue).toList();
    }

    /**
     * Returns one text field of every object of an array.
     *
     * @param array the array of objects
     * @param field the field name
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode array, @NotNull final String field) {
        return array.values().stream().map(node -> node.get(field).stringValue()).toList();
    }
}
