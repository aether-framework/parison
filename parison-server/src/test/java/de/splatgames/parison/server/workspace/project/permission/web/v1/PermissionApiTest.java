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

package de.splatgames.parison.server.workspace.project.permission.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.live.service.access.LiveAccessService;
import de.splatgames.parison.server.content.live.service.access.LiveDocumentAccess;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Walks through module and scope rules and the agent policy over real HTTP: who sets them, what a person's effective
 * access becomes, that a rule on one way never narrows another, that rules go with their way, and that the live
 * channel obeys them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:permissions;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class PermissionApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Answers the live channel's access questions.
     */
    @Autowired
    private LiveAccessService live;

    /**
     * Reads accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads the security log.
     */
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The organization's and the project's owner.
     */
    private HttpTestClient owner;

    /**
     * A name part unique to the test.
     */
    private String run;

    /**
     * The organization's short name.
     */
    private String slug;

    /**
     * The project's path.
     */
    private String project;

    /**
     * A translation table in the project.
     */
    private String table;

    @BeforeEach
    void createProject() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.slug = "studio-" + this.run;
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga" + this.run);
        assertThat(this.admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name", "Studio "
                + this.run, "slug", this.slug, "owner", "olga" + this.run))).status()).isEqualTo(201);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Harbor",
                "organization", this.slug))).location();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
        this.table = this.owner.send("POST", this.project + "/documents", HttpTestClient.json(Map.of(
                "module", "core.translation", "type", "table", "name", "Table"))).location();
    }

    @Test
    @DisplayName("without rules a person's access is the role alone, exactly as before")
    void noRulesNoChange() {
        final HttpTestClient aiko = this.member("aiko", "EDITOR");
        final JsonNode access = aiko.send("GET", this.project + "/access", null).tree();

        assertThat(access.get("role").stringValue()).isEqualTo("EDITOR");
        assertThat(access.get("modules").size()).isZero();
        assertThat(this.liveAccess("aiko")).isEqualTo(LiveDocumentAccess.CHANGE);
        assertThat(this.owner.send("GET", this.project + "/rules", null).tree().get("modules").size()).isZero();
    }

    @Test
    @DisplayName("a module rule narrows the member; the live channel and the access read follow it")
    void moduleRuleNarrows() {
        final HttpTestClient aiko = this.member("aiko", "EDITOR");
        assertThat(this.setMember("aiko", "core.translation", "READ").status()).isEqualTo(204);

        final JsonNode access = aiko.send("GET", this.project + "/access", null).tree();
        assertThat(access.get("modules").get("core.translation").get("access").stringValue()).isEqualTo("READ");
        assertThat(this.liveAccess("aiko")).isEqualTo(LiveDocumentAccess.READ);

        assertThat(this.setMember("aiko", "core.translation", "NONE").status()).isEqualTo(204);
        assertThat(this.liveAccess("aiko")).isEqualTo(LiveDocumentAccess.NONE);

        assertThat(this.setMember("aiko", "core.translation", "CHANGE").status()).as("CHANGE removes the rule")
                .isEqualTo(204);
        assertThat(this.owner.send("GET", this.project + "/rules", null).tree().get("modules").size()).isZero();
        assertThat(this.liveAccess("aiko")).isEqualTo(LiveDocumentAccess.CHANGE);
        assertThat(this.events("PROJECT_PERMISSIONS_CHANGED")).isEqualTo(3);
    }

    @Test
    @DisplayName("a scope rule shows in the access read; reading is not narrowed")
    void scopeRule() {
        final HttpTestClient aiko = this.member("aiko", "EDITOR");
        final String path = this.project + "/rules/members/aiko" + this.run
                + "/modules/core.translation/scopes/language";
        assertThat(this.owner.send("PUT", path, HttpTestClient.json(Map.of("values", List.of("ja")))).status())
                .isEqualTo(204);

        final JsonNode module = aiko.send("GET", this.project + "/access", null).tree().get("modules")
                .get("core.translation");
        assertThat(module.get("access").stringValue()).isEqualTo("CHANGE");
        assertThat(module.get("scopes").get("language").get(0).stringValue()).isEqualTo("ja");
        final JsonNode rules = this.owner.send("GET", this.project + "/rules", null).tree();
        assertThat(rules.get("scopes").get(0).get("way").get("member").stringValue()).isEqualTo("aiko" + this.run);

        assertThat(this.owner.send("PUT", path, HttpTestClient.json(Map.of("values", List.of()))).status())
                .isEqualTo(204);
        assertThat(aiko.send("GET", this.project + "/access", null).tree().get("modules").get("core.translation")
                .get("access").stringValue()).as("an empty scope rule allows no change").isEqualTo("READ");
        assertThat(this.owner.send("DELETE", path, null).status()).isEqualTo(204);
        assertThat(aiko.send("GET", this.project + "/access", null).tree().get("modules").size()).isZero();
        assertThat(this.owner.send("PUT", path, HttpTestClient.json(Map.of("values", List.of(" ")))).status())
                .isEqualTo(422);
    }

    @Test
    @DisplayName("a rule on a team never narrows a member's own membership, and the reverse")
    void highestOfWays() {
        final HttpTestClient aiko = this.member("aiko", "EDITOR");
        assertThat(this.owner.send("PUT", "/api/v1/organizations/" + this.slug + "/members/aiko" + this.run,
                HttpTestClient.json(Map.of("role", "MEMBER"))).status()).isEqualTo(200);
        final String team = this.owner.send("POST", "/api/v1/organizations/" + this.slug + "/teams",
                HttpTestClient.json(Map.of("name", "Localization"))).tree().get("id").stringValue();
        assertThat(this.owner.send("PUT", "/api/v1/organizations/" + this.slug + "/teams/" + team + "/members/aiko"
                + this.run, null).status()).isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/teams/" + team, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);

        assertThat(this.owner.send("PUT", this.project + "/rules/teams/" + team + "/modules/core.translation",
                HttpTestClient.json(Map.of("access", "NONE"))).status()).isEqualTo(204);
        assertThat(this.liveAccess("aiko")).as("the membership still changes").isEqualTo(LiveDocumentAccess.CHANGE);

        assertThat(this.setMember("aiko", "core.translation", "READ").status()).isEqualTo(204);
        assertThat(aiko.send("GET", this.project + "/access", null).tree().get("modules").get("core.translation")
                .get("access").stringValue()).isEqualTo("READ");
        assertThat(this.liveAccess("aiko")).isEqualTo(LiveDocumentAccess.READ);

        final JsonNode rules = this.owner.send("GET", this.project + "/rules", null).tree();
        assertThat(rules.get("modules").size()).isEqualTo(2);
    }

    @Test
    @DisplayName("only administrators set rules, only owners narrow owners, and nobody below ADMIN sees others' access")
    void whoSetsRules() {
        final HttpTestClient aiko = this.member("aiko", "EDITOR");
        final HttpTestClient adam = this.member("adam", "ADMIN");
        this.member("otto", "OWNER");

        assertThat(aiko.send("PUT", this.project + "/rules/members/adam" + this.run + "/modules/core.translation",
                HttpTestClient.json(Map.of("access", "READ"))).status()).isEqualTo(403);
        assertThat(aiko.send("GET", this.project + "/rules", null).status()).isEqualTo(403);
        assertThat(aiko.send("GET", this.project + "/access/people/adam" + this.run, null).status()).isEqualTo(403);
        assertThat(aiko.send("GET", this.project + "/access/people/aiko" + this.run, null).status()).isEqualTo(200);
        assertThat(adam.send("PUT", this.project + "/rules/members/otto" + this.run + "/modules/core.translation",
                HttpTestClient.json(Map.of("access", "READ"))).status()).isEqualTo(403);
        assertThat(adam.send("PUT", this.project + "/rules/members/aiko" + this.run + "/modules/core.translation",
                HttpTestClient.json(Map.of("access", "READ"))).status()).isEqualTo(204);
        assertThat(adam.send("GET", this.project + "/access/people/aiko" + this.run, null).tree().get("modules")
                .get("core.translation").get("access").stringValue()).isEqualTo("READ");
        assertThat(adam.send("PUT", this.project + "/rules/members/nobody/modules/core.translation",
                HttpTestClient.json(Map.of("access", "READ"))).status()).isEqualTo(404);
        assertThat(adam.send("PUT", this.project + "/rules/members/aiko" + this.run + "/modules/Bad%20Id",
                HttpTestClient.json(Map.of("access", "READ"))).status()).isEqualTo(422);
        assertThat(adam.send("PUT", this.project + "/rules/members/aiko" + this.run + "/modules/core.translation",
                "{}").status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a rule goes with its membership: removed and added again, the member starts without it")
    void rulesGoWithTheirWay() {
        this.member("aiko", "EDITOR");
        assertThat(this.setMember("aiko", "core.translation", "NONE").status()).isEqualTo(204);
        assertThat(this.owner.send("DELETE", this.project + "/members/aiko" + this.run, null).status())
                .isEqualTo(204);
        assertThat(this.owner.send("GET", this.project + "/rules", null).tree().get("modules").size()).isZero();
        assertThat(this.jdbc.queryForObject("select count(*) from module_rule where project_id = :project",
                new MapSqlParameterSource("project", id(this.project)), Integer.class))
                .as("the orphan is deleted, not only hidden").isZero();

        assertThat(this.owner.send("PUT", this.project + "/members/aiko" + this.run, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
        assertThat(this.liveAccess("aiko")).isEqualTo(LiveDocumentAccess.CHANGE);
    }

    @Test
    @DisplayName("every member reads the agent policy; only owners change it, and reading always stays")
    void agentPolicy() {
        final HttpTestClient aiko = this.member("aiko", "EDITOR");
        final JsonNode defaults = aiko.send("GET", this.project + "/agent-policy", null).tree();
        assertThat(defaults.get("loosestMode").stringValue()).isEqualTo("ACCEPT_ALL");
        assertThat(defaults.get("actions").toString()).doesNotContain("DELETE");
        assertThat(defaults.get("agentsAllowed").booleanValue()).isTrue();
        assertThat(defaults.get("newWriteTools").booleanValue()).as("new writing tools wait by default").isFalse();

        assertThat(aiko.send("PUT", this.project + "/agent-policy", HttpTestClient.json(Map.of("loosestMode",
                "ACCEPT_ALL", "actions", List.of("CHANGE"), "acceptByOther", false))).status()).isEqualTo(403);
        final HttpTestClient.Answer changed = this.owner.send("PUT", this.project + "/agent-policy",
                HttpTestClient.json(Map.of("loosestMode", "SUGGEST_FIRST", "actions", List.of("CHANGE"),
                        "acceptByOther", true)));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        final JsonNode policy = aiko.send("GET", this.project + "/agent-policy", null).tree();
        assertThat(policy.get("loosestMode").stringValue()).isEqualTo("SUGGEST_FIRST");
        assertThat(policy.get("actions").toString()).isEqualTo("[\"READ\",\"CHANGE\"]");
        assertThat(policy.get("acceptByOther").booleanValue()).isTrue();
        assertThat(policy.get("newWriteTools").booleanValue()).isFalse();
        assertThat(this.events("AGENT_POLICY_CHANGED")).isEqualTo(1);

        assertThat(this.owner.send("PUT", this.project + "/agent-policy", HttpTestClient.json(Map.of("loosestMode",
                "SUGGEST_FIRST", "actions", List.of("CHANGE"), "acceptByOther", true, "newWriteTools", true)))
                .status()).isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/agent-policy", HttpTestClient.json(Map.of("loosestMode",
                "SUGGEST_FIRST", "actions", List.of("CHANGE"), "acceptByOther", false))).status()).isEqualTo(200);
        final JsonNode kept = aiko.send("GET", this.project + "/agent-policy", null).tree();
        assertThat(kept.get("newWriteTools").booleanValue()).as("a body without it keeps it").isTrue();
        assertThat(kept.get("acceptByOther").booleanValue()).isFalse();
    }

    /**
     * Creates an account and adds it to the project.
     *
     * @param name the login name before the test's part
     * @param role the role
     * @return a browser logged in as the account
     */
    @NotNull
    private HttpTestClient member(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, name + this.run);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name + this.run,
                HttpTestClient.json(Map.of("role", role))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Sets a member's module rule as the owner.
     *
     * @param name   the login name before the test's part
     * @param module the module
     * @param access the access
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer setMember(@NotNull final String name,
                                            @NotNull final String module,
                                            @NotNull final String access) {
        return this.owner.send("PUT", this.project + "/rules/members/" + name + this.run + "/modules/" + module,
                HttpTestClient.json(Map.of("access", access)));
    }

    /**
     * Asks the live channel what a member may do with the table.
     *
     * @param name the login name before the test's part
     * @return the access
     */
    @NotNull
    private LiveDocumentAccess liveAccess(@NotNull final String name) {
        return this.live.document(id(this.project), id(this.table),
                this.users.findByUsername(name + this.run).orElseThrow().id());
    }

    /**
     * Counts security events of a kind in this test's project.
     *
     * @param kind the kind
     * @return the count
     */
    private int events(@NotNull final String kind) {
        final Integer count = this.jdbc.queryForObject("select count(*) from security_event where kind = :kind and "
                + "details like :project", new MapSqlParameterSource("kind", kind).addValue("project", "%"
                + id(this.project) + "%"), Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * Returns the id at the end of a path.
     *
     * @param path the path
     * @return the id
     */
    @NotNull
    private static UUID id(@NotNull final String path) {
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }
}
