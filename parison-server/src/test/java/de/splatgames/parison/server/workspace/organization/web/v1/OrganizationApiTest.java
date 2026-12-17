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

package de.splatgames.parison.server.workspace.organization.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.service.TeamGroups;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Walks through organizations, teams and the roles they give in projects over real HTTP.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:organizations;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class OrganizationApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Keeps teams in step with provider groups.
     */
    @Autowired
    private TeamGroups groups;

    /**
     * Reads accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The counter that keeps the short names of the tests apart.
     */
    private static int next;

    /**
     * The short name of the organization under test.
     */
    private String slug;

    /**
     * The owner of the organization under test.
     */
    private HttpTestClient owner;

    @BeforeEach
    void createOrganization() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        next++;
        this.slug = "studio-" + next;
        this.owner = this.admin.createUser(this.port, "olivia" + next);
        final HttpTestClient.Answer created = this.admin.send("POST", "/api/v1/organizations",
                HttpTestClient.json(Map.of("name", "Studio " + next, "slug", this.slug, "owner", "olivia" + next)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.location()).isEqualTo("/api/v1/organizations/" + this.slug);
    }

    @Test
    @DisplayName("only administrators create organizations; short names are derived, unique and checked")
    void createsOrganizations() {
        final HttpTestClient.Answer refused = this.owner.send("POST", "/api/v1/organizations",
                HttpTestClient.json(Map.of("name", "Mine")));
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.detail()).isEqualTo("Only server administrators create organizations");

        final HttpTestClient.Answer derived = this.admin.send("POST", "/api/v1/organizations",
                HttpTestClient.json(Map.of("name", "Café Über Studio " + next)));
        assertThat(derived.status()).isEqualTo(201);
        assertThat(derived.tree().get("slug").stringValue()).isEqualTo("cafe-uber-studio-" + next);
        assertThat(derived.tree().get("role").stringValue()).as("the administrator owns it").isEqualTo("OWNER");
        assertThat(derived.tree().get("members").longValue()).isEqualTo(1);

        assertThat(this.admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name", "Again",
                "slug", this.slug))).detail()).isEqualTo("The short name " + this.slug + " is taken; choose another "
                + "one");
        assertThat(this.admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name",
                "星の工房"))).status()).as("a name without Latin letters needs a short name").isEqualTo(422);
        assertThat(this.admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name", "X",
                "slug", "-bad"))).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("an organization is invisible to people outside it")
    void hidesOrganizationsFromOutsiders() {
        final HttpTestClient stranger = this.admin.createUser(this.port, "sam" + next);

        assertThat(stranger.send("GET", this.organization(), null).status()).isEqualTo(404);
        assertThat(stranger.send("GET", "/api/v1/organizations", null).tree().size()).isZero();
        assertThat(this.owner.send("GET", "/api/v1/organizations", null).tree().get(0).get("slug").stringValue())
                .isEqualTo(this.slug);
        assertThat(this.owner.send("GET", this.organization(), null).tree().get("role").stringValue())
                .isEqualTo("OWNER");
    }

    @Test
    @DisplayName("a project of an organization belongs to it, and its owners own the project")
    void ownersOwnTheOrganizationsProjects() {
        final HttpTestClient member = this.orgMember("mia");
        final String project = this.orgProject("Harbor");

        final JsonNode seen = this.owner.send("GET", project, null).tree();
        assertThat(seen.get("role").stringValue()).isEqualTo("OWNER");
        assertThat(seen.get("organization").get("slug").stringValue()).isEqualTo(this.slug);
        assertThat(this.owner.send("GET", project + "/members", null).tree().get(0).get("access").get(0)
                .get("source").stringValue()).isEqualTo("ORGANIZATION");

        assertThat(member.send("GET", project, null).status()).as("membership alone reaches no project")
                .isEqualTo(404);
        assertThat(member.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Mine",
                "organization", this.slug))).detail()).isEqualTo("Only owners of Studio " + next
                + " add or move projects into it");
        assertThat(this.owner.send("GET", this.organization() + "/projects", null).tree().get(0).get("name")
                .stringValue()).isEqualTo("Harbor");
        assertThat(member.send("GET", this.organization() + "/projects", null).tree().size()).isZero();
    }

    @Test
    @DisplayName("a team's role reaches its members, and the effective role is the highest of every way")
    void teamsGiveRoles() {
        final HttpTestClient artist = this.orgMember("ada");
        final String project = this.orgProject("Tiles");
        final String team = this.team("Artists");

        assertThat(this.owner.send("PUT", this.organization() + "/teams/" + team + "/members/ada" + next, null)
                .status()).isEqualTo(200);
        final HttpTestClient.Answer granted = this.owner.send("PUT", project + "/teams/" + team,
                HttpTestClient.json(Map.of("role", "EDITOR")));
        assertThat(granted.status()).as(granted.body()).isEqualTo(200);
        assertThat(granted.tree().get("members").get(0).get("username").stringValue()).isEqualTo("ada" + next);

        assertThat(artist.send("GET", project, null).tree().get("role").stringValue()).isEqualTo("EDITOR");
        assertThat(artist.send("GET", "/api/v1/projects", null).body()).contains(this.idOf(project));
        assertThat(this.owner.send("PUT", project + "/members/ada" + next, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
        final JsonNode ada = this.person(project, "ada" + next);
        assertThat(ada.get("role").stringValue()).as("the team's role is higher").isEqualTo("EDITOR");
        assertThat(ada.get("directRole").stringValue()).isEqualTo("VIEWER");
        assertThat(ada.get("access").get(0).get("source").stringValue()).isEqualTo("TEAM");
        assertThat(ada.get("access").get(0).get("team").get("name").stringValue()).isEqualTo("Artists");
        assertThat(ada.get("access").get(1).get("source").stringValue()).isEqualTo("DIRECT");

        assertThat(this.owner.send("PUT", project + "/members/ada" + next, HttpTestClient.json(Map.of("role",
                "ADMIN"))).tree().get("role").stringValue()).isEqualTo("ADMIN");
        assertThat(artist.send("GET", project, null).tree().get("role").stringValue()).isEqualTo("ADMIN");

        final JsonNode teams = this.owner.send("GET", project + "/teams", null).tree();
        assertThat(teams.get("organization").get("slug").stringValue()).isEqualTo(this.slug);
        assertThat(teams.get("teams").get(0).get("role").stringValue()).isEqualTo("EDITOR");
        assertThat(this.owner.send("DELETE", project + "/teams/" + team, null).status()).isEqualTo(204);
        assertThat(artist.send("GET", project, null).tree().get("role").stringValue())
                .as("the own membership stays").isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("teams are never owners and only work on projects of their organization")
    void limitsTeamRoles() {
        final String team = this.team("Writers");
        final String project = this.orgProject("Script");
        final String personal = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Own"))).location();

        assertThat(this.owner.send("PUT", project + "/teams/" + team, HttpTestClient.json(Map.of("role",
                "OWNER"))).detail()).isEqualTo("A team's role is VIEWER, COMMENTER, EDITOR or ADMIN; the owners "
                + "of the organization own its projects");
        assertThat(this.owner.send("PUT", personal + "/teams/" + team, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(409);
        assertThat(this.owner.send("GET", personal + "/teams", null).tree().get("organization").isNull()).isTrue();
    }

    @Test
    @DisplayName("someone who works on a project through a team is removed from the team, not the project")
    void explainsAccessThroughTeams() {
        this.orgMember("tom");
        final String project = this.orgProject("Voices");
        final String team = this.team("Voice");
        this.owner.send("PUT", this.organization() + "/teams/" + team + "/members/tom" + next, null);
        this.owner.send("PUT", project + "/teams/" + team, HttpTestClient.json(Map.of("role", "VIEWER")));

        final HttpTestClient.Answer refused = this.owner.send("DELETE", project + "/members/tom" + next, null);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.detail()).isEqualTo("tom" + next + " works on the project through the team Voice; "
                + "remove them from the team, or the team from the project");
    }

    @Test
    @DisplayName("an organization always keeps an owner, and leaving it ends its team memberships")
    void keepsAnOwner() {
        final HttpTestClient member = this.orgMember("lea");
        final String project = this.orgProject("Maps");
        final String team = this.team("Level");
        this.owner.send("PUT", this.organization() + "/teams/" + team + "/members/lea" + next, null);
        this.owner.send("PUT", project + "/teams/" + team, HttpTestClient.json(Map.of("role", "EDITOR")));
        assertThat(member.send("GET", project, null).status()).isEqualTo(200);

        assertThat(this.owner.send("DELETE", this.organization() + "/members/olivia" + next, null).detail())
                .isEqualTo("Studio " + next + " needs an owner; make someone else owner first");
        assertThat(this.owner.send("PUT", this.organization() + "/members/olivia" + next,
                HttpTestClient.json(Map.of("role", "MEMBER"))).status()).isEqualTo(409);

        assertThat(member.send("DELETE", this.organization() + "/members/lea" + next, null).status())
                .as("people may leave").isEqualTo(204);
        assertThat(member.send("GET", project, null).status()).isEqualTo(404);
        assertThat(this.owner.send("GET", this.organization() + "/teams", null).tree().get(0).get("members").size())
                .isZero();
    }

    @Test
    @DisplayName("moving a project back to people makes the mover its owner, and frees the organization")
    void movesProjects() {
        final String project = this.orgProject("Moved");
        final String team = this.team("Movers");
        this.owner.send("PUT", project + "/teams/" + team, HttpTestClient.json(Map.of("role", "VIEWER")));
        assertThat(this.owner.send("DELETE", this.organization(), null).detail()).isEqualTo("Studio " + next
                + " still has 1 project; move them to another owner or delete them first");

        final long version = this.owner.send("GET", project, null).tree().get("version").longValue();
        final Map<String, Object> back = new HashMap<>();
        back.put("organization", null);
        back.put("version", version);
        final HttpTestClient.Answer moved = this.owner.send("PUT", project + "/organization",
                HttpTestClient.json(back));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.tree().get("organization").isNull()).isTrue();
        assertThat(this.person(project, "olivia" + next).get("directRole").stringValue()).isEqualTo("OWNER");
        assertThat(this.owner.send("GET", project + "/teams", null).tree().get("teams").size())
                .as("teams of the organization lose their role").isZero();

        assertThat(this.owner.send("DELETE", this.organization(), null).status()).isEqualTo(204);
    }

    @Test
    @DisplayName("a direct owner of an organization's project cannot take it out of the organization")
    void directOwnersCannotTakeProjects() {
        final String project = this.orgProject("Kept");
        final HttpTestClient pia = this.admin.createUser(this.port, "pia" + next);
        assertThat(this.owner.send("PUT", project + "/members/pia" + next, HttpTestClient.json(Map.of("role",
                "OWNER"))).status()).isIn(200, 201, 204);
        final long version = pia.send("GET", project, null).tree().get("version").longValue();
        final Map<String, Object> back = new HashMap<>();
        back.put("organization", null);
        back.put("version", version);
        final HttpTestClient.Answer refused = pia.send("PUT", project + "/organization", HttpTestClient.json(back));
        assertThat(refused.status()).as(refused.body()).isEqualTo(403);
        assertThat(this.owner.send("GET", project, null).tree().get("organization").isNull()).isFalse();
    }

    @Test
    @DisplayName("an organization's project may lose all its direct owners, a personal one may not")
    void ownersOfOrganizationProjectsMayLeave() {
        final String project = this.orgProject("Shared");
        this.owner.send("PUT", project + "/members/olivia" + next, HttpTestClient.json(Map.of("role", "OWNER")));

        assertThat(this.owner.send("DELETE", project + "/members/olivia" + next, null).status()).isEqualTo(204);
        assertThat(this.owner.send("GET", project, null).tree().get("role").stringValue())
                .as("still an owner through the organization").isEqualTo("OWNER");
    }

    @Test
    @DisplayName("provider groups fill teams; hand-made memberships stay when the group is lost")
    void mapsProviderGroups() {
        final String team = this.team("Translators");
        final HttpTestClient.Answer mapped = this.owner.send("POST", this.organization() + "/teams/" + team
                + "/groups", HttpTestClient.json(Map.of("provider", "keycloak", "group", "translators")));
        assertThat(mapped.status()).as(mapped.body()).isEqualTo(200);
        assertThat(mapped.tree().get("groups").get(0).get("group").stringValue()).isEqualTo("translators");
        assertThat(this.owner.send("POST", this.organization() + "/teams/" + team + "/groups",
                HttpTestClient.json(Map.of("provider", "Key Cloak", "group", "x"))).status()).isEqualTo(422);
        assertThat(this.owner.send("DELETE", this.organization() + "/teams/" + team
                + "/groups?provider=keycloak&group=translators", null).status()).isEqualTo(204);
        assertThat(this.owner.send("DELETE", this.organization() + "/teams/" + team
                + "/groups?provider=keycloak&group=translators", null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("a sign-in keeps provider teams in step and never removes a membership added by hand")
    void syncsProviderTeams() {
        final String artists = this.team("Pixel");
        final String writers = this.team("Lore");
        this.owner.send("POST", this.organization() + "/teams/" + artists + "/groups",
                HttpTestClient.json(Map.of("provider", "keycloak", "group", "artists")));
        this.owner.send("POST", this.organization() + "/teams/" + writers + "/groups",
                HttpTestClient.json(Map.of("provider", "keycloak", "group", "writers")));
        this.admin.createUser(this.port, "kim" + next);
        final UserEntity kim = this.users.findByUsername("kim" + next).orElseThrow();

        final TeamGroups.Sync first = this.groups.sync(kim, "keycloak", List.of("artists", "writers", "other"),
                true);
        assertThat(first.joined()).extracting(TeamEntity::name).containsExactly("Lore", "Pixel");
        assertThat(this.teamMembers(artists)).containsExactly("kim" + next + ":keycloak:artists");
        assertThat(this.owner.send("GET", this.organization() + "/members", null).body())
                .as("joining a team joins the organization").contains("kim" + next);

        this.owner.send("PUT", this.organization() + "/teams/" + writers + "/members/kim" + next, null);
        assertThat(this.teamMembers(writers)).containsExactly("kim" + next + ":-:-");

        assertThat(this.groups.sync(kim, "keycloak", List.of(), false).left()).isEmpty();
        final TeamGroups.Sync lost = this.groups.sync(kim, "keycloak", List.of(), true);
        assertThat(lost.left()).extracting(TeamEntity::name).containsExactly("Pixel");
        assertThat(this.teamMembers(artists)).isEmpty();
        assertThat(this.teamMembers(writers)).as("added by hand").containsExactly("kim" + next + ":-:-");
        assertThat(this.groups.sync(kim, "github", List.of("artists"), true).joined())
                .as("groups count per provider").isEmpty();
    }

    @Test
    @DisplayName("owners find active people to add by name, see who belongs already, and never see invited or emails")
    void findsPeopleForOwners() {
        final String run = "q" + next;
        this.orgMember("quinn" + run);
        this.admin.createUser(this.port, "quentin" + run);
        final HttpTestClient.Answer invited = this.admin.send("POST", "/api/v1/users", HttpTestClient.json(Map.of(
                "username", "quiet" + run, "displayName", "quiet" + run)));
        assertThat(invited.status()).as(invited.body()).isEqualTo(201);

        final HttpTestClient.Answer found = this.owner.send("GET", this.organization() + "/people?query=" + run, null);

        assertThat(found.status()).as(found.body()).isEqualTo(200);
        assertThat(found.tree().toString()).isEqualTo("["
                + "{\"username\":\"quentin" + run + "\",\"displayName\":\"quentin" + run + "\",\"member\":false,"
                + "\"invited\":false},"
                + "{\"username\":\"quinn" + run + next + "\",\"displayName\":\"quinn" + run + next
                + "\",\"member\":true,\"invited\":false}]");
        assertThat(this.admin.send("GET", this.organization() + "/people?query=" + run, null).tree()).hasSize(2);
        assertThat(this.owner.send("GET", this.organization() + "/people?query=q", null).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("members cannot search people, outsiders do not see the organization, and nobody signed out can")
    void searchesOnlyForOwners() {
        final HttpTestClient member = this.orgMember("mira");
        final HttpTestClient outsider = this.admin.createUser(this.port, "otto" + next);

        assertThat(member.send("GET", this.organization() + "/people?query=ot", null).status()).isEqualTo(403);
        assertThat(outsider.send("GET", this.organization() + "/people?query=mi", null).status()).isEqualTo(404);
        assertThat(new HttpTestClient(this.port).send("GET", this.organization() + "/people?query=mi", null).status())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("team names are unique in an organization regardless of case")
    void keepsTeamNamesApart() {
        this.team("Artists");

        final HttpTestClient.Answer twice = this.owner.send("POST", this.organization() + "/teams",
                HttpTestClient.json(Map.of("name", "artists")));
        assertThat(twice.status()).isEqualTo(409);
        assertThat(twice.detail()).isEqualTo("Studio " + next + " already has a team Artists; choose another name");
    }

    /**
     * Returns the path of the organization under test.
     *
     * @return the path
     */
    @NotNull
    private String organization() {
        return "/api/v1/organizations/" + this.slug;
    }

    /**
     * Creates an account and adds it to the organization as a member.
     *
     * @param name the login name before the test's counter
     * @return a browser logged in as the account
     */
    @NotNull
    private HttpTestClient orgMember(@NotNull final String name) {
        final HttpTestClient browser = this.admin.createUser(this.port, name + next);
        final HttpTestClient.Answer added = this.owner.send("PUT", this.organization() + "/members/" + name + next,
                HttpTestClient.json(Map.of("role", "MEMBER")));
        assertThat(added.status()).as(added.body()).isEqualTo(200);
        return browser;
    }

    /**
     * Creates a project in the organization as its owner.
     *
     * @param name the project name
     * @return the project's path
     */
    @NotNull
    private String orgProject(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of(
                "name", name, "organization", this.slug)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Creates a team in the organization.
     *
     * @param name the team name
     * @return the team id
     */
    @NotNull
    private String team(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.organization() + "/teams",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Returns the id at the end of a project path.
     *
     * @param project the project path
     * @return the id
     */
    @NotNull
    private String idOf(@NotNull final String project) {
        return project.substring(project.lastIndexOf('/') + 1);
    }

    /**
     * Returns one person of a project's member list.
     *
     * @param project  the project path
     * @param username the person's login name
     * @return the person
     * @throws AssertionError if the list does not name them
     */
    @NotNull
    private JsonNode person(@NotNull final String project, @NotNull final String username) {
        final List<JsonNode> people = this.owner.send("GET", project + "/members", null).tree().values().stream()
                .filter(person -> person.get("username").stringValue().equals(username)).toList();
        assertThat(people).as(username + " in " + project).hasSize(1);
        return people.getFirst();
    }

    /**
     * Returns the members of a team as {@code username:provider:group}, {@code -} where a part is absent.
     *
     * @param team the team id
     * @return the members ordered by display name
     */
    @NotNull
    private List<String> teamMembers(@NotNull final String team) {
        return this.owner.send("GET", this.organization() + "/teams", null).tree().values().stream()
                .filter(found -> found.get("id").stringValue().equals(team))
                .flatMap(found -> found.get("members").values().stream())
                .map(member -> member.get("username").stringValue() + ":" + text(member.get("provider")) + ":"
                        + text(member.get("group")))
                .toList();
    }

    /**
     * Returns a text node's text.
     *
     * @param node the node, possibly a null node
     * @return the text, or {@code -} for null
     */
    @NotNull
    private static String text(@Nullable final JsonNode node) {
        return node == null || node.isNull() ? "-" : node.stringValue();
    }
}
