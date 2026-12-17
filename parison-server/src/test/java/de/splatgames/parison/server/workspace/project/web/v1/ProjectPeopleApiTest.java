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

package de.splatgames.parison.server.workspace.project.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.identity.account.service.NameSearch;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP the search for people to add to a project: who may search, what the answer holds and what
 * it leaves out, the bounds of a query, and the limit on searches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:people-search;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ProjectPeopleApiTest {

    /**
     * Numbers the runs, so the names of each test differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The server administrator's browser.
     */
    private HttpTestClient admin;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The suffix of this test's login names.
     */
    private String run;

    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.run = String.valueOf(RUN.incrementAndGet());
        this.project = this.admin.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Search " + this.run))).location();
    }

    /**
     * The owner finds active and invited accounts and sees who is a member already; disabled accounts and email
     * addresses never show.
     */
    @Test
    @DisplayName("finds active and invited accounts for the owner, marks members, and never shows emails or disabled")
    void findsAccountsForTheOwner() {
        this.person("aiko", "Aiko Tanaka", true, "aiko" + this.run + "@example.com");
        this.person("taro", "Taro Aikawa", true, null);
        this.person("ainvite", "Aiko Invited", false, null);
        this.person("mara", "Mara Lind", true, null);
        this.person("aimember", "Aiko Member", true, null);
        this.join("aimember", "EDITOR");
        this.disable("taro");

        final HttpTestClient.Answer found = this.find(this.admin, "AIK");

        assertThat(found.status()).as(found.body()).isEqualTo(200);
        assertThat(found.tree().toString()).isEqualTo("["
                + "{\"username\":\"ainvite" + this.run + "\",\"displayName\":\"Aiko Invited\",\"member\":false,"
                + "\"invited\":true},"
                + "{\"username\":\"aimember" + this.run + "\",\"displayName\":\"Aiko Member\",\"member\":true,"
                + "\"invited\":false},"
                + "{\"username\":\"aiko" + this.run + "\",\"displayName\":\"Aiko Tanaka\",\"member\":false,"
                + "\"invited\":false}]");
        assertThat(this.find(this.admin, "mara" + this.run).tree().get(0).get("displayName").stringValue())
                .isEqualTo("Mara Lind");
        assertThat(this.find(this.admin, "example.com").tree()).isEmpty();
    }

    /**
     * An administrator below the owner finds active accounts only.
     */
    @Test
    @DisplayName("leaves invited accounts out for a project administrator who is not the owner")
    void leavesInvitedOutBelowTheOwner() {
        final HttpTestClient lead = this.person("helper", "Project Helper", true, null);
        this.join("helper", "ADMIN");
        this.person("zoinvite", "Zoe Invited", false, null);
        this.person("zoactive", "Zoe Active", true, null);

        final JsonNode found = this.find(lead, "zoe").tree();

        assertThat(found).hasSize(1);
        assertThat(found.get(0).get("username").stringValue()).isEqualTo("zoactive" + this.run);
        assertThat(found.get(0).get("invited").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("treats the characters of a pattern as text")
    void escapesThePattern() {
        this.person("percent", "Hundred % Sure", true, null);
        this.person("plain", "Hundred Sure", true, null);

        assertThat(this.find(this.admin, "d %").tree()).hasSize(1);
        assertThat(this.find(this.admin, "_s").tree()).isEmpty();
    }

    @Test
    @DisplayName("answers with at most the limit, by display name")
    void staysWithinTheLimit() {
        for (int index = 0; index < NameSearch.LIMIT + 3; index++) {
            this.person("crowd" + index + "x", "Crowd " + (char) ('a' + index), true, null);
        }

        final JsonNode found = this.find(this.admin, "crowd").tree();

        assertThat(found).hasSize(NameSearch.LIMIT);
        assertThat(found.get(0).get("displayName").stringValue()).isEqualTo("Crowd a");
    }

    @Test
    @DisplayName("needs a query of two to a hundred characters")
    void boundsTheQuery() {
        assertThat(this.find(this.admin, "a").status()).isEqualTo(422);
        assertThat(this.find(this.admin, "  a  ").status()).isEqualTo(422);
        assertThat(this.admin.send("GET", this.project + "/people", null).status()).isEqualTo(422);
        assertThat(this.find(this.admin, "a".repeat(NameSearch.MAX_QUERY + 1)).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("lets project administrators and owners search, refuses editors and hides the project from others")
    void needsTheRoleToAddMembers() {
        final HttpTestClient lead = this.person("lead", "Project Lead", true, null);
        final HttpTestClient editor = this.person("editor", "Project Editor", true, null);
        final HttpTestClient stranger = this.person("stranger", "Somebody Else", true, null);
        this.join("lead", "ADMIN");
        this.join("editor", "EDITOR");

        assertThat(this.find(lead, "somebody").tree()).hasSize(1);
        assertThat(this.find(editor, "somebody").status()).isEqualTo(403);
        assertThat(this.find(stranger, "project").status()).isEqualTo(404);
        assertThat(new HttpTestClient(this.port).send("GET", this.project + "/people?query=so", null).status())
                .isEqualTo(401);
    }

    /**
     * Letters beyond ASCII are found ignoring case and ordered by their code points, on H2 and on PostgreSQL alike.
     */
    @Test
    @DisplayName("finds names with letters beyond ASCII ignoring case, in the order of their code points")
    void findsNamesBeyondAscii() {
        this.person("uzoe", "Ünal Zoë", true, null);
        this.person("uaerzte", "Ünal Ärzte", true, null);
        this.person("uemile", "Ünal Émile", true, null);

        final HttpTestClient.Answer found = this.find(this.admin, "ÜNAL");

        assertThat(found.status()).as(found.body()).isEqualTo(200);
        assertThat(found.tree().values().stream().map(person -> person.get("displayName").stringValue()).toList())
                .containsExactly("Ünal Zoë", "Ünal Ärzte", "Ünal Émile");
        assertThat(this.find(this.admin, "ärzte").tree().get(0).get("username").stringValue())
                .isEqualTo("uaerzte" + this.run);
    }

    @Test
    @DisplayName("refuses an account that searched too often, and says how long to wait")
    void limitsTheSearches() {
        final HttpTestClient lead = this.person("busy", "Busy Lead", true, null);
        this.join("busy", "ADMIN");
        final List<Integer> statuses = new ArrayList<>();
        for (int index = 0; index < NameSearch.SEARCHES_PER_MINUTE; index++) {
            statuses.add(this.find(lead, "nobody").status());
        }

        final HttpTestClient.Answer refused = this.find(lead, "nobody");

        assertThat(statuses).containsOnly(200);
        assertThat(refused.status()).isEqualTo(429);
        final HttpTestClient.Answer other = this.find(this.admin, "nobody");
        assertThat(other.status()).isEqualTo(200);
    }

    /**
     * Creates an account for this test.
     *
     * @param name        the start of the login name; the run number follows
     * @param displayName the display name
     * @param active      whether it has a password and is active, or is invited
     * @param email       its email address, or {@code null}
     * @return a browser logged in as it, or a browser without a session for an invited account
     */
    @NotNull
    private HttpTestClient person(@NotNull final String name, @NotNull final String displayName, final boolean active,
                                  @Nullable final String email) {
        final Map<String, Object> body = new HashMap<>();
        body.put("username", name + this.run);
        body.put("displayName", displayName);
        if (active) {
            body.put("password", HttpTestClient.PASSWORD);
        }
        final HttpTestClient.Answer created = this.admin.send("POST", "/api/v1/users", HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        if (email != null) {
            this.change(name, Map.of("email", email));
        }
        return active ? new HttpTestClient(this.port).login(name + this.run) : new HttpTestClient(this.port);
    }

    /**
     * Makes an account of this test a member of the project.
     *
     * @param name the start of the login name
     * @param role the role
     */
    private void join(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient.Answer joined = this.admin.send("PUT", this.project + "/members/" + name + this.run,
                HttpTestClient.json(Map.of("role", role)));
        assertThat(joined.status()).as(joined.body()).isEqualTo(200);
    }

    /**
     * Disables an account of this test.
     *
     * @param name the start of the login name
     */
    private void disable(@NotNull final String name) {
        this.change(name, Map.of("disabled", true));
    }

    /**
     * Changes an account of this test as the administrator.
     *
     * @param name   the start of the login name
     * @param fields what to change
     */
    private void change(@NotNull final String name, @NotNull final Map<String, Object> fields) {
        final JsonNode user = this.admin.send("GET", "/api/v1/people/" + name + this.run, null).tree();
        final Map<String, Object> body = new HashMap<>(fields);
        body.put("version", user.get("version").longValue());
        final HttpTestClient.Answer changed = this.admin.send("PATCH", "/api/v1/users/" + name + this.run,
                HttpTestClient.json(body));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
    }

    /**
     * Searches the project's people.
     *
     * @param browser who searches
     * @param query   the query
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer find(@NotNull final HttpTestClient browser, @NotNull final String query) {
        return browser.send("GET", this.project + "/people?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8),
                null);
    }
}
