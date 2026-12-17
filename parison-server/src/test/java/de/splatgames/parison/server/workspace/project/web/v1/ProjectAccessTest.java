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
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks over real HTTP what each project role may do, and that projects stay invisible to non-members.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:access;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ProjectAccessTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The owner of the project under test.
     */
    private HttpTestClient owner;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The path of a translation document in the project.
     */
    private String document;

    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga");
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Shared")));
        this.project = created.location();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
        this.document = this.owner.send("POST", this.project + "/documents", HttpTestClient.json(Map.of(
                "module", "core.translation", "type", "table", "name", "Table"))).location();
    }

    @Test
    @DisplayName("a project is invisible to non-members, who get 404 as if it did not exist")
    void hidesProjectsFromNonMembers() {
        final HttpTestClient stranger = this.admin.createUser(this.port, "sam");

        assertThat(stranger.send("GET", this.project, null).status()).isEqualTo(404);
        assertThat(stranger.send("GET", this.document, null).status()).isEqualTo(404);
        assertThat(stranger.send("GET", "/api/v1/projects", null).body()).doesNotContain(this.project.substring(
                this.project.lastIndexOf('/') + 1));
    }

    @Test
    @DisplayName("viewers read, editors also edit documents, admins also manage modules and members")
    void rolesGrantTheirRights() {
        final HttpTestClient viewer = this.member("vera", "VIEWER");
        final HttpTestClient editor = this.member("emil", "EDITOR");
        final HttpTestClient manager = this.member("anna", "ADMIN");
        final String table = "{\"dataVersion\":5,\"content\":{\"sourceLocale\":\"en\",\"locales\":[\"en\"],"
                + "\"entries\":[]},\"version\":0}";

        assertThat(viewer.send("GET", this.document, null).status()).isEqualTo(200);
        assertThat(viewer.send("GET", this.project, null).tree().get("role").stringValue()).isEqualTo("VIEWER");
        final HttpTestClient.Answer viewerEdit = viewer.send("PUT", this.document + "/content", table);
        assertThat(viewerEdit.status()).isEqualTo(403);
        assertThat(viewerEdit.detail()).isEqualTo("This needs the role EDITOR in the project; you are VIEWER");

        assertThat(editor.send("PUT", this.document + "/content", table).status()).isEqualTo(200);
        assertThat(editor.send("DELETE", this.project + "/modules/core.translation", null).detail())
                .isEqualTo("This needs the role ADMIN in the project; you are EDITOR");

        assertThat(manager.send("PUT", this.project + "/members/vera", HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        assertThat(manager.send("PUT", this.project + "/members/vera", HttpTestClient.json(Map.of("role",
                "OWNER"))).detail()).isEqualTo("This needs the role OWNER in the project; you are ADMIN");
        assertThat(manager.send("DELETE", this.project, null).status()).isEqualTo(403);
        assertThat(this.members()).containsExactly("anna:ADMIN", "emil:EDITOR", "olga:OWNER", "vera:EDITOR");
    }

    @Test
    @DisplayName("a project always keeps an owner")
    void keepsAnOwner() {
        assertThat(this.owner.send("DELETE", this.project + "/members/olga", null).detail())
                .isEqualTo("The project needs an owner; make someone else owner first");
        assertThat(this.owner.send("PUT", this.project + "/members/olga", HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(409);

        this.member("otto", "OWNER");

        assertThat(this.owner.send("DELETE", this.project + "/members/olga", null).status()).isEqualTo(204);
        assertThat(this.owner.send("GET", this.project, null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("server administrators see every project and act as owners")
    void administratorsSeeEverything() {
        final String id = this.project.substring(this.project.lastIndexOf('/') + 1);

        assertThat(this.admin.send("GET", "/api/v1/projects", null).body()).contains(id);
        assertThat(this.admin.send("GET", this.project, null).tree().get("role").stringValue()).isEqualTo("OWNER");
    }

    @Test
    @DisplayName("adding an unknown user or a member without role is refused")
    void refusesInvalidMembers() {
        assertThat(this.owner.send("PUT", this.project + "/members/ghost", HttpTestClient.json(Map.of("role",
                "VIEWER"))).detail()).isEqualTo("There is no user ghost");
        assertThat(this.owner.send("PUT", this.project + "/members/olga", "{}").detail())
                .isEqualTo("The role is missing; use VIEWER, COMMENTER, EDITOR, ADMIN or OWNER");
    }

    /**
     * Creates a user, adds them to the project with a role, and returns their browser.
     *
     * @param username the login name
     * @param role     the role
     * @return a browser logged in as the user
     */
    @NotNull
    private HttpTestClient member(@NotNull final String username, @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, username);
        final HttpTestClient.Answer added = this.owner.send("PUT", this.project + "/members/" + username,
                HttpTestClient.json(Map.of("role", role)));
        assertThat(added.status()).as(added.body()).isEqualTo(200);
        return browser;
    }

    /**
     * Lists the members of the project as {@code username:ROLE}.
     *
     * @return the members ordered by username
     */
    @NotNull
    private List<String> members() {
        return this.owner.send("GET", this.project + "/members", null).tree().values().stream()
                .map(member -> member.get("username").stringValue() + ":" + member.get("role").stringValue())
                .toList();
    }
}
