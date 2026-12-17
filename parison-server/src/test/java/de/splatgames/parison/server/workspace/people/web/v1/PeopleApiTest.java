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

package de.splatgames.parison.server.workspace.people.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.people.service.AccessEnds;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Tests the people administration over HTTP, on a server without an email server: adding a person with an
 * invitation, joining, removing from the server, deleting, and memberships with a last day.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:people;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.people.access-cron=-"})
@ActiveProfiles("test")
@Import(PeopleApiTest.Clocks.class)
final class PeopleApiTest {

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Ends memberships whose last day is over.
     */
    @Autowired
    private AccessEnds accessEnds;

    @Test
    @DisplayName("adding a person creates an invited account with a project and a link, which the person accepts")
    void addsAndJoins() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String project = this.project(admin, "Starfall");
        final LocalDate until = this.today().plusDays(30);

        final HttpTestClient.Answer added = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Aiko Tanaka", "email", "Aiko@Example.com", "sendEmail", true,
                "project", Map.of("projectId", id(project), "role", "EDITOR", "accessUntil", until.toString()))));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        final JsonNode person = added.tree().get("person");
        assertThat(person.get("username").stringValue()).isEqualTo("aiko.tanaka");
        assertThat(person.get("email").stringValue()).isEqualTo("aiko@example.com");
        assertThat(person.get("state").stringValue()).isEqualTo("INVITED");
        assertThat(person.get("signInMethods").isEmpty()).isTrue();
        assertThat(person.get("invitation").get("createdBy").get("username").stringValue()).isEqualTo("admin");
        assertThat(person.get("invitation").get("expired").booleanValue()).isFalse();
        assertThat(person.get("projects").get(0).get("projectName").stringValue()).isEqualTo("Starfall");
        assertThat(person.get("projects").get(0).get("role").stringValue()).isEqualTo("EDITOR");
        assertThat(person.get("projects").get(0).get("accessUntil").stringValue()).isEqualTo(until.toString());
        assertThat(added.tree().get("emailedTo").isNull()).isTrue();
        assertThat(added.tree().get("emailProblem").stringValue()).isEqualTo("No email server is set up; pass the "
                + "link on yourself, or set one up in the server settings");
        final String url = added.tree().get("link").get("url").stringValue();
        assertThat(url).startsWith("/join/");

        final HttpTestClient newcomer = new HttpTestClient(this.port);
        newcomer.send("GET", "/api/v1/sign-in", null);
        final JsonNode pending = newcomer.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of("token",
                url.substring("/join/".length())))).tree();
        assertThat(pending.get("methods").get(0).get("kind").stringValue()).isEqualTo("PASSWORD");
        assertThat(newcomer.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token",
                url.substring("/join/".length()), "password", "aiko's own long secret"))).status()).isEqualTo(200);

        final JsonNode joined = admin.send("GET", "/api/v1/people/aiko.tanaka", null).tree();
        assertThat(joined.get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(joined.get("invitation").isNull()).isTrue();
        assertThat(joined.get("signInMethods").get(0).get("kind").stringValue()).isEqualTo("PASSWORD");
        assertThat(this.kinds(admin, "aiko.tanaka")).containsSubsequence("LINK_REDEEMED", "LINK_CREATED",
                "PROJECT_ACCESS_END_CHANGED", "PROJECT_ROLE_CHANGED", "ACCOUNT_CREATED");
    }

    @Test
    @DisplayName("a login name is derived from the name when none is given, and a taken one gets a number")
    void derivesLoginNames() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(this.add(admin, Map.of("displayName", "Jürgen Weiß")).get("person").get("username").stringValue())
                .isEqualTo("jurgen.weiss");
        assertThat(this.add(admin, Map.of("displayName", "Jürgen Weiss")).get("person").get("username").stringValue())
                .isEqualTo("jurgen.weiss-2");
        assertThat(this.add(admin, Map.of("displayName", "山田")).get("person").get("username").stringValue())
                .isEqualTo("person");
        final HttpTestClient.Answer taken = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Other", "username", "jurgen.weiss")));
        assertThat(taken.status()).isEqualTo(409);
        final HttpTestClient.Answer sameEmail = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Mina", "email", "mina@example.com")));
        assertThat(sameEmail.status()).isEqualTo(201);
        assertThat(admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of("displayName", "Mina Two",
                "email", "MINA@example.com"))).detail()).isEqualTo("Another account has the address "
                + "mina@example.com; one address belongs to one person");
        assertThat(admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of("displayName", "Nobody",
                "email", "not an address"))).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("only administrators manage people, and an owner's membership cannot get an end")
    void refusesWhatIsNotAllowed() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient bea = admin.createUser(this.port, "bea");
        assertThat(bea.send("GET", "/api/v1/people", null).status()).isEqualTo(403);
        assertThat(bea.send("POST", "/api/v1/people", HttpTestClient.json(Map.of("displayName", "X"))).status())
                .isEqualTo(403);
        final String project = this.project(admin, "Owned");
        final HttpTestClient.Answer owner = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Olga", "project", Map.of("projectId", id(project), "role", "OWNER", "accessUntil",
                        this.today().plusDays(3).toString()))));
        assertThat(owner.status()).isEqualTo(422);
        assertThat(owner.detail()).isEqualTo("An owner's access has no end; give them another role first");
        assertThat(admin.send("GET", "/api/v1/people/olga", null).status()).as("nothing was created").isEqualTo(404);
        final HttpTestClient.Answer past = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Paul", "project", Map.of("projectId", id(project), "role", "EDITOR", "accessUntil",
                        this.today().minusDays(1).toString()))));
        assertThat(past.status()).isEqualTo(422);
        assertThat(admin.send("POST", "/api/v1/people/admin/removal", null).detail())
                .isEqualTo("You cannot remove yourself from the server; ask another administrator");
    }

    @Test
    @DisplayName("removing a person from the server ends everything at once and hands their own projects over")
    void removesFromTheStudio() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient carl = admin.createUser(this.port, "carl");
        final String own = this.project(carl, "Carl's game");
        final String shared = this.project(admin, "Shared");
        assertThat(admin.send("PUT", shared + "/members/carl", HttpTestClient.json(Map.of("role", "EDITOR")))
                .status()).isEqualTo(200);
        carl.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")));
        assertThat(admin.send("PATCH", "/api/v1/users/carl", HttpTestClient.json(Map.of("administrator", true,
                "version", 0))).status()).isEqualTo(200);

        final HttpTestClient.Answer removed = admin.send("POST", "/api/v1/people/carl/removal", null);
        assertThat(removed.status()).as(removed.body()).isEqualTo(200);
        assertThat(this.texts(removed.tree().get("projectsLeft"))).containsExactly("Carl's game", "Shared");
        assertThat(this.texts(removed.tree().get("handedOver"))).containsExactly("Carl's game");
        assertThat(removed.tree().get("endedSessions").intValue()).isEqualTo(1);
        assertThat(removed.tree().get("revokedTokens").intValue()).isEqualTo(1);
        final JsonNode person = removed.tree().get("person");
        assertThat(person.get("state").stringValue()).isEqualTo("DISABLED");
        assertThat(person.get("administrator").booleanValue()).isFalse();
        assertThat(person.get("projects").isEmpty()).isTrue();
        assertThat(carl.send("GET", "/api/v1/session", null).status()).isEqualTo(401);
        final JsonNode members = admin.send("GET", own + "/members", null).tree();
        assertThat(members.size()).isEqualTo(1);
        assertThat(members.get(0).get("username").stringValue()).isEqualTo("admin");
        assertThat(members.get(0).get("role").stringValue()).isEqualTo("OWNER");

        final JsonNode back = admin.send("PATCH", "/api/v1/users/carl", HttpTestClient.json(Map.of("disabled", false,
                "version", person.get("version").longValue()))).tree();
        assertThat(back.get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(admin.send("GET", "/api/v1/people/carl", null).tree().get("projects").isEmpty()).isTrue();
        assertThat(this.kinds(admin, "carl")).contains("ACCOUNT_REMOVED", "ADMINISTRATOR_REVOKED",
                "PROJECT_MEMBER_REMOVED", "TOKEN_REVOKED");
    }

    @Test
    @DisplayName("an account is deleted only after it left the server or never joined, and the log keeps its name")
    void deletesAccounts() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "dora");
        final HttpTestClient.Answer active = admin.send("DELETE", "/api/v1/people/dora", null);
        assertThat(active.status()).isEqualTo(409);
        assertThat(active.detail()).isEqualTo("dora still has access; remove them from the server first, then delete "
                + "the account");
        assertThat(admin.send("POST", "/api/v1/people/dora/removal", null).status()).isEqualTo(200);
        assertThat(admin.send("DELETE", "/api/v1/people/dora", null).status()).isEqualTo(204);
        assertThat(admin.send("GET", "/api/v1/people/dora", null).status()).isEqualTo(404);

        this.add(admin, Map.of("displayName", "Emil"));
        assertThat(admin.send("DELETE", "/api/v1/people/emil", null).status()).as("an invitation taken back")
                .isEqualTo(204);
        assertThat(this.kinds(admin, "emil")).startsWith("ACCOUNT_DELETED");
        assertThat(admin.send("DELETE", "/api/v1/people/admin", null).detail())
                .isEqualTo("You cannot delete your own account; ask another administrator");
    }

    @Test
    @DisplayName("a new invitation replaces the old one, can be taken back, and a reset link needs an active person")
    void renewsLinks() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String first = this.add(admin, Map.of("displayName", "Fiona")).get("link").get("url").stringValue();
        final JsonNode renewed = admin.send("POST", "/api/v1/people/fiona/links", HttpTestClient.json(Map.of(
                "purpose", "INVITE"))).tree();
        assertThat(renewed.get("link").get("url").stringValue()).isNotEqualTo(first);
        assertThat(renewed.get("emailedTo").isNull()).isTrue();
        assertThat(renewed.get("emailProblem").isNull()).as("no email was asked for").isTrue();
        assertThat(admin.send("POST", "/api/v1/people/fiona/links", HttpTestClient.json(Map.of("purpose", "RESET")))
                .status()).isEqualTo(409);
        assertThat(admin.send("DELETE", "/api/v1/people/fiona/links/INVITE", null).status()).isEqualTo(204);
        assertThat(admin.send("GET", "/api/v1/people/fiona", null).tree().get("invitation").isNull()).isTrue();
        final HttpTestClient stranger = new HttpTestClient(this.port);
        stranger.send("GET", "/api/v1/sign-in", null);
        assertThat(stranger.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of("token",
                renewed.get("link").get("url").stringValue().substring("/join/".length())))).status()).isEqualTo(410);
    }

    @Test
    @DisplayName("a person shows their open reset link until it is used or expires")
    void showsAnOpenResetLink() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        admin.createUser(this.port, "rosa");
        assertThat(admin.send("GET", "/api/v1/people/rosa", null).tree().get("resetLink").isNull()).isTrue();

        final JsonNode created = admin.send("POST", "/api/v1/people/rosa/links", HttpTestClient.json(Map.of(
                "purpose", "RESET"))).tree();
        final JsonNode open = admin.send("GET", "/api/v1/people/rosa", null).tree().get("resetLink");
        assertThat(open.get("createdBy").get("username").stringValue()).isEqualTo("admin");
        assertThat(open.get("expiresAt").stringValue()).isEqualTo(created.get("link").get("expiresAt").stringValue());

        final HttpTestClient rosa = new HttpTestClient(this.port);
        rosa.send("GET", "/api/v1/sign-in", null);
        assertThat(rosa.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token",
                token(created), "password", "rosa's own long secret"))).status()).isEqualTo(200);
        assertThat(admin.send("GET", "/api/v1/people/rosa", null).tree().get("resetLink").isNull()).isTrue();

        admin.send("POST", "/api/v1/people/rosa/links", HttpTestClient.json(Map.of("purpose", "RESET")));
        this.clock.advance(Duration.ofHours(2));
        assertThat(admin.send("GET", "/api/v1/people/rosa", null).tree().get("resetLink").isNull()).isTrue();
    }

    @Test
    @DisplayName("a link that no longer works names why in its problem type: unknown, used, canceled or expired")
    void namesWhyALinkStopped() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient stranger = new HttpTestClient(this.port);
        stranger.send("GET", "/api/v1/sign-in", null);
        assertThat(this.lookUp(stranger, "no-such-token")).isEqualTo("404 urn:parison:problem:link-unknown");

        final String used = token(this.add(admin, Map.of("displayName", "Gwen")));
        assertThat(stranger.send("POST", "/api/v1/links/password", HttpTestClient.json(Map.of("token", used,
                "password", "gwen's own long secret"))).status()).isEqualTo(200);
        assertThat(this.lookUp(stranger, used)).isEqualTo("410 urn:parison:problem:link-used");
        final HttpTestClient.Answer again = stranger.send("POST", "/api/v1/links/password", HttpTestClient.json(
                Map.of("token", used, "password", "gwen's other long secret")));
        assertThat(again.status() + " " + again.tree().get("type").stringValue())
                .isEqualTo("410 urn:parison:problem:link-used");

        final String replaced = token(this.add(admin, Map.of("displayName", "Hugo")));
        admin.send("POST", "/api/v1/people/hugo/links", HttpTestClient.json(Map.of("purpose", "INVITE")));
        assertThat(this.lookUp(stranger, replaced)).isEqualTo("410 urn:parison:problem:link-canceled");

        final String late = token(this.add(admin, Map.of("displayName", "Ines")));
        this.clock.advance(Duration.ofDays(8));
        assertThat(this.lookUp(stranger, late)).isEqualTo("410 urn:parison:problem:link-expired");
    }

    /**
     * Looks up a link and returns the status and problem type of the answer.
     *
     * @param client the browser asking
     * @param token  the link's token
     * @return the status, a space and the problem type
     */
    @NotNull
    private String lookUp(@NotNull final HttpTestClient client, @NotNull final String token) {
        final HttpTestClient.Answer answer = client.send("POST", "/api/v1/links/lookup", HttpTestClient.json(Map.of(
                "token", token)));
        return answer.status() + " " + answer.tree().get("type").stringValue();
    }

    /**
     * Returns the token of the link in the answer to adding a person.
     *
     * @param added the answer
     * @return the token
     */
    @NotNull
    private static String token(@NotNull final JsonNode added) {
        final String url = added.get("link").get("url").stringValue();
        return url.substring(url.lastIndexOf('/') + 1);
    }

    @Test
    @DisplayName("a membership ends after its last day, and the people who should know see it coming")
    void endsMembershipsAfterTheirLastDay() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient gus = admin.createUser(this.port, "gus");
        final HttpTestClient hana = admin.createUser(this.port, "hana");
        final String project = this.project(hana, "Moonlit");
        final String projectId = project.substring(project.lastIndexOf('/') + 1);
        assertThat(hana.send("PUT", project + "/members/gus", HttpTestClient.json(Map.of("role", "EDITOR")))
                .status()).isEqualTo(200);
        final LocalDate until = this.today().plusDays(5);

        assertThat(gus.send("PUT", project + "/members/gus/access", HttpTestClient.json(Map.of("until",
                until.toString()))).status()).as("an editor sets no ends").isEqualTo(403);
        assertThat(hana.send("PUT", project + "/members/hana/access", HttpTestClient.json(Map.of("until",
                until.toString()))).status()).isEqualTo(422);
        final JsonNode set = hana.send("PUT", project + "/members/gus/access", HttpTestClient.json(Map.of("until",
                until.toString()))).tree();
        assertThat(set.get("accessUntil").stringValue()).isEqualTo(until.toString());
        assertThat(StreamSupport.stream(hana.send("GET", project + "/members", null).tree().spliterator(), false)
                .filter(member -> member.get("username").stringValue().equals("gus")).findFirst().orElseThrow()
                .get("endsAt").stringValue()).as("the members list shows the end").isEqualTo(until.toString());

        final JsonNode ownerSees = hana.send("GET", "/api/v1/me/access-ending", null).tree();
        assertThat(ownerSees.size()).isEqualTo(1);
        assertThat(ownerSees.get(0).get("projectName").stringValue()).isEqualTo("Moonlit");
        assertThat(ownerSees.get(0).get("person").get("username").stringValue()).isEqualTo("gus");
        assertThat(ownerSees.get(0).get("self").booleanValue()).isFalse();
        assertThat(gus.send("GET", "/api/v1/me/access-ending", null).tree().get(0).get("self").booleanValue())
                .isTrue();

        this.clock.advance(Duration.ofDays(5));
        assertThat(this.accessEnds.run()).as("the last day is not over yet").isZero();
        this.clock.advance(Duration.ofDays(1));
        assertThat(this.accessEnds.run()).isEqualTo(1);
        assertThat(this.accessEnds.run()).isZero();
        assertThat(gus.send("GET", project, null).status()).isEqualTo(404);
        assertThat(hana.send("GET", "/api/v1/me/access-ending", null).tree().isEmpty()).isTrue();
        final List<JsonNode> ended = this.events(admin, "gus", "PROJECT_ACCESS_ENDED");
        assertThat(ended).hasSize(1);
        assertThat(ended.getFirst().get("via").stringValue()).isEqualTo("SERVER");
        assertThat(ended.getFirst().get("details").get("project").stringValue()).isEqualTo(projectId);

        final JsonNode removedEnd = hana.send("PUT", project + "/members/hana/access", HttpTestClient.json(
                new HashMap<>(Collections.singletonMap("until", null)))).tree();
        assertThat(removedEnd.get("accessUntil").isNull()).isTrue();
    }

    @Test
    @DisplayName("a person is added straight into an organization and one of its teams, or as its owner")
    void addsIntoAnOrganization() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name", "Nebula",
                "slug", "nebula"))).status()).isEqualTo(201);
        final String team = admin.send("POST", "/api/v1/organizations/nebula/teams", HttpTestClient.json(Map.of(
                "name", "Artists"))).tree().get("id").stringValue();

        this.add(admin, Map.of("displayName", "Ida", "organization", Map.of("slug", "nebula", "teamId", team)));
        this.add(admin, Map.of("displayName", "Jon", "organization", Map.of("slug", "nebula", "role", "OWNER")));

        final JsonNode members = admin.send("GET", "/api/v1/organizations/nebula/members", null).tree();
        assertThat(StreamSupport.stream(members.spliterator(), false).map(member -> member.get("username")
                .stringValue() + ":" + member.get("role").stringValue()).toList())
                .contains("ida:MEMBER", "jon:OWNER");
        final JsonNode teams = admin.send("GET", "/api/v1/organizations/nebula/teams", null).tree();
        assertThat(teams.get(0).get("members").get(0).get("username").stringValue()).isEqualTo("ida");

        final HttpTestClient.Answer unknown = admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Kim", "organization", Map.of("slug", "nowhere"))));
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(admin.send("GET", "/api/v1/people/kim", null).status()).as("nothing was created").isEqualTo(404);
        assertThat(admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of("displayName", "Kim",
                "organization", Map.of("slug", "nebula", "role", "BOSS")))).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("removing the only owner of an organization hands the organization over, never its projects")
    void handsOverAnOrganization() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient lars = admin.createUser(this.port, "lars");
        assertThat(admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name", "Lars Games",
                "slug", "lars-games", "owner", "lars"))).status()).isEqualTo(201);
        final HttpTestClient.Answer created = lars.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of(
                "name", "Comet", "organization", "lars-games")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String comet = created.location();
        assertThat(admin.send("PUT", comet + "/members/lars", HttpTestClient.json(Map.of("role", "OWNER")))
                .status()).isEqualTo(200);
        assertThat(admin.send("GET", "/api/v1/people/lars", null).tree().get("projects").get(0).get("onlyOwner")
                .booleanValue()).as("the organization's owners keep it").isFalse();

        final HttpTestClient.Answer removed = admin.send("POST", "/api/v1/people/lars/removal", null);
        assertThat(removed.status()).as(removed.body()).isEqualTo(200);
        assertThat(this.texts(removed.tree().get("handedOver"))).containsExactly("Lars Games");
        final JsonNode owners = admin.send("GET", "/api/v1/organizations/lars-games/members", null).tree();
        assertThat(owners.size()).isEqualTo(1);
        assertThat(owners.get(0).get("username").stringValue()).isEqualTo("admin");
        assertThat(owners.get(0).get("role").stringValue()).isEqualTo("OWNER");
        final JsonNode members = admin.send("GET", comet + "/members", null).tree();
        assertThat(StreamSupport.stream(members.spliterator(), false).map(member -> member.get("username")
                .stringValue() + ":" + member.get("directRole")).toList())
                .as("no direct ownership was handed over").containsExactly("admin:null");
    }

    @Test
    @DisplayName("a person lists the projects they reach through a team or as an owner of the organization")
    void namesAccessThroughGroups() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        assertThat(admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name", "Orbit",
                "slug", "orbit"))).status()).isEqualTo(201);
        admin.createUser(this.port, "olga");
        admin.createUser(this.port, "tomo");
        assertThat(admin.send("PUT", "/api/v1/organizations/orbit/members/olga", HttpTestClient.json(Map.of(
                "role", "OWNER"))).status()).isEqualTo(200);
        final String team = admin.send("POST", "/api/v1/organizations/orbit/teams", HttpTestClient.json(Map.of(
                "name", "Translators"))).tree().get("id").stringValue();
        assertThat(admin.send("PUT", "/api/v1/organizations/orbit/teams/" + team + "/members/tomo", null).status())
                .isEqualTo(200);
        final HttpTestClient.Answer created = admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of(
                "name", "Moonfall", "organization", "orbit")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String project = created.location().substring(created.location().indexOf("/api/v1/projects/"));
        final HttpTestClient.Answer granted = admin.send("PUT", project + "/teams/" + team, HttpTestClient.json(
                Map.of("role", "EDITOR")));
        assertThat(granted.status()).as(granted.body()).isEqualTo(200);

        final JsonNode tomo = admin.send("GET", "/api/v1/people/tomo", null).tree();
        final JsonNode olga = admin.send("GET", "/api/v1/people/olga", null).tree();

        assertThat(tomo.get("projects").size()).isZero();
        assertThat(tomo.get("throughGroups").toString()).isEqualTo("[{\"projectId\":\"" + id(project)
                + "\",\"projectName\":\"Moonfall\",\"role\":\"EDITOR\",\"through\":\"TEAM\","
                + "\"name\":\"Translators\"}]");
        assertThat(olga.get("throughGroups").get(0).get("through").stringValue()).isEqualTo("ORGANIZATION");
        assertThat(olga.get("throughGroups").get(0).get("name").stringValue()).isEqualTo("Orbit");
        assertThat(olga.get("throughGroups").get(0).get("role").stringValue()).isEqualTo("OWNER");
    }

    /**
     * Adds a person and checks that it worked.
     *
     * @param admin the administrator
     * @param body  the request body
     * @return the answer's body
     */
    @NotNull
    private JsonNode add(@NotNull final HttpTestClient admin, @NotNull final Map<String, ?> body) {
        final HttpTestClient.Answer added = admin.send("POST", "/api/v1/people", HttpTestClient.json(body));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree();
    }

    /**
     * Creates a project.
     *
     * @param owner who creates it
     * @param name  its name
     * @return its path, {@code /api/v1/projects/<id>}
     */
    @NotNull
    private String project(@NotNull final HttpTestClient owner, @NotNull final String name) {
        final HttpTestClient.Answer created = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of(
                "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String location = created.location();
        return location.substring(location.indexOf("/api/v1/projects/"));
    }

    /**
     * Returns the id of a project.
     *
     * @param path the project's path
     * @return its id
     */
    @NotNull
    private static String id(@NotNull final String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Returns today on the server's clock, in UTC.
     *
     * @return the day
     */
    @NotNull
    private LocalDate today() {
        return LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC);
    }

    /**
     * Returns the kinds of the security log entries about a person, newest first.
     *
     * @param admin    an administrator
     * @param username the person
     * @return the kinds
     */
    @NotNull
    private List<String> kinds(@NotNull final HttpTestClient admin, @NotNull final String username) {
        return this.events(admin, username, null).stream().map(event -> event.get("kind").stringValue()).toList();
    }

    /**
     * Returns the security log entries about a person, newest first.
     *
     * @param admin    an administrator
     * @param username the person
     * @param kind     the kind to return, or {@code null} for every kind
     * @return the entries
     */
    @NotNull
    private List<JsonNode> events(@NotNull final HttpTestClient admin,
                                  @NotNull final String username,
                                  @Nullable final String kind) {
        final JsonNode page = admin.send("GET", "/api/v1/security-events?person=" + username
                + (kind == null ? "" : "&kind=" + kind) + "&limit=200", null).tree();
        return StreamSupport.stream(page.get("events").spliterator(), false).toList();
    }

    /**
     * Returns the texts of a JSON array.
     *
     * @param array the array
     * @return the texts
     */
    @NotNull
    private List<String> texts(@NotNull final JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::stringValue).toList();
    }

    /**
     * Runs the server on a {@link SettableClock}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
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
