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

package de.splatgames.parison.server.workspace.onboarding.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.onboarding.scribe.ScribeJar;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP what onboarding needs from the server: module illustrations and source-language activities
 * in the module list, the checked illustration endpoint, the person's welcome, the language of source-language
 * activities, the modules onboarding asked about, answers taken over from the last project, and suggestions made when
 * adding a person under Server and by a team.
 *
 * <p>The module is {@code acme.scribe}, packaged from the test classes into a jar with its illustration files before
 * the server starts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:onboarding;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class OnboardingApiTest {

    /**
     * The directory with the scribe module jar.
     */
    private static final Path MODULES = ScribeJar.build();

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The shell's header for preference writes.
     */
    private static final Map<String, String> AS_SHELL = Map.of("Parison-Module", "shell");

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The administrator's browser.
     */
    private HttpTestClient admin;

    /**
     * The number of the running test.
     */
    private int run;

    /**
     * Points the server at the directory with the scribe module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void signIn() {
        this.run = RUN.incrementAndGet();
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
    }

    @Test
    @DisplayName("the module list names the illustrations, the cover and what the activities declare")
    void listsIllustrations() {
        final JsonNode scribe = this.scribe(this.admin);

        assertThat(scribe.get("coverIllustration").stringValue()).isEqualTo("scribe");
        assertThat(scribe.get("illustrations").toString()).isEqualTo("[{\"name\":\"write-lines\",\"url\":"
                + "\"/api/v1/modules/acme.scribe/illustrations/write-lines\",\"scene\":true},{\"name\":\"scribe\","
                + "\"url\":\"/api/v1/modules/acme.scribe/illustrations/scribe\",\"scene\":false}]");
        final JsonNode activities = scribe.get("activities");
        assertThat(activities.get(0).get("inSourceLanguage").booleanValue()).isTrue();
        assertThat(activities.get(0).get("illustration").stringValue()).isEqualTo("write-lines");
        assertThat(activities.get(1).get("perLanguage").booleanValue()).isTrue();
        assertThat(activities.get(1).has("inSourceLanguage")).as("left out when false").isFalse();
        assertThat(activities.get(1).has("illustration")).isFalse();
    }

    @Test
    @DisplayName("every signed-in person reads a checked illustration as a tree with its scene, and revalidates it")
    void servesIllustrations() {
        final HttpTestClient member = this.admin.createUser(this.port, "mira" + this.run);

        final HttpTestClient.Answer scene = member.send("GET", "/api/v1/modules/acme.scribe/illustrations/write-lines",
                null);
        assertThat(scene.status()).as(scene.body()).isEqualTo(200);
        final JsonNode tree = scene.tree();
        assertThat(tree.get("module").stringValue()).isEqualTo("acme.scribe");
        assertThat(tree.get("picture").get("name").stringValue()).isEqualTo("svg");
        assertThat(tree.get("picture").get("attributes").toString()).isEqualTo("{\"viewBox\":\"0 0 160 100\"}");
        assertThat(tree.get("picture").get("children").get(2).get("attributes").toString())
                .isEqualTo("{\"data-layer\":\"accent\",\"data-scene\":\"line\"}");
        assertThat(tree.get("scene").toString()).isEqualTo("{\"steps\":[{\"kind\":\"pointTo\",\"layer\":\"pen\","
                + "\"millis\":600},{\"kind\":\"click\",\"millis\":300},{\"kind\":\"layerIn\",\"layer\":\"line\","
                + "\"millis\":400},{\"kind\":\"still\",\"millis\":0},{\"kind\":\"hold\",\"millis\":800}],"
                + "\"millis\":2100,\"stillAfter\":3,\"hiddenAtStart\":[\"line\"]}");

        final HttpTestClient.Answer cover = member.send("GET", "/api/v1/modules/acme.scribe/illustrations/scribe",
                null);
        assertThat(cover.tree().has("scene")).isFalse();
        assertThat(cover.tree().get("picture").get("children")).as("the title is dropped").hasSize(1);

        final HttpResponse<String> first = member.exchange("GET",
                "/api/v1/modules/acme.scribe/illustrations/write-lines", Map.of());
        final String tag = first.headers().firstValue("ETag").orElseThrow();
        assertThat(first.headers().firstValue("Cache-Control").orElseThrow()).isEqualTo("no-cache");
        assertThat(member.exchange("GET", "/api/v1/modules/acme.scribe/illustrations/write-lines",
                Map.of("If-None-Match", tag)).statusCode()).isEqualTo(304);

        assertThat(member.send("GET", "/api/v1/modules/acme.scribe/illustrations/missing", null).status())
                .isEqualTo(404);
        assertThat(member.send("GET", "/api/v1/modules/acme.nothing/illustrations/scribe", null).status())
                .isEqualTo(404);
        assertThat(member.send("GET", "/api/v1/modules/Not%20An%20Id/illustrations/scribe", null).status())
                .isEqualTo(404);
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/modules/acme.scribe/illustrations/scribe",
                null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a person is welcomed once: the first mark sets the time, later marks keep it")
    void welcomesOnce() {
        final HttpTestClient person = this.admin.createUser(this.port, "wanda" + this.run);

        assertThat(person.send("GET", "/api/v1/me/welcome", null).body()).isEqualTo("{\"firstWelcomedAt\":null}");
        final HttpTestClient.Answer first = person.send("PUT", "/api/v1/me/welcome", null);
        assertThat(first.status()).as(first.body()).isEqualTo(200);
        final String at = first.tree().get("firstWelcomedAt").stringValue();
        assertThat(at).isNotNull();
        assertThat(person.send("PUT", "/api/v1/me/welcome", null).tree().get("firstWelcomedAt").stringValue())
                .isEqualTo(at);
        assertThat(person.send("GET", "/api/v1/me/welcome", null).tree().get("firstWelcomedAt").stringValue())
                .isEqualTo(at);
        assertThat(this.admin.send("GET", "/api/v1/me/welcome", null).status()).isEqualTo(200);
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/me/welcome", null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("choosing only source-language work takes the project's source as the language, never over a choice")
    void answersTheSourceLanguage() {
        final String project = this.project("Ballads", List.of("en", "de"));
        final HttpTestClient writer = this.member(project, "wren");

        final HttpTestClient.Answer chosen = writer.send("PUT", project + "/me/profile",
                "{\"activities\":[\"acme.scribe:write-lines\",\"acme.scribe:sketch\"]}");
        assertThat(chosen.status()).as(chosen.body()).isEqualTo(200);
        assertThat(chosen.tree().get("preferences").get("shell").toString()).isEqualTo("{\"language\":\"en\"}");

        final HttpTestClient checker = this.member(project, "chet");
        final JsonNode both = checker.send("PUT", project + "/me/profile",
                "{\"activities\":[\"acme.scribe:write-lines\",\"acme.scribe:check-lines\"]}").tree();
        assertThat(both.get("preferences").has("shell")).as("a per-language activity is asked").isFalse();

        final HttpTestClient chooser = this.member(project, "cleo");
        chooser.send("PATCH", project + "/me/preferences/shell", "{\"language\":\"de\"}", AS_SHELL);
        assertThat(chooser.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.scribe:write-lines\"]}")
                .tree().get("preferences").get("shell").toString()).isEqualTo("{\"language\":\"de\"}");

        final String bare = this.project("Sketches", List.of());
        final HttpTestClient sketcher = this.member(bare, "sky");
        assertThat(sketcher.send("PUT", bare + "/me/profile", "{\"activities\":[\"acme.scribe:write-lines\"]}")
                .tree().get("preferences").has("shell")).as("no source language").isFalse();
    }

    @Test
    @DisplayName("onboarding remembers the modules it asked about, and keeps them when the field is absent")
    void remembersAskedModules() {
        final String project = this.project("Asked", List.of());
        final HttpTestClient person = this.member(project, "ash");

        assertThat(person.send("GET", project + "/me/profile", null).tree().get("onboarding").toString())
                .isEqualTo("{\"completedAt\":null,\"asked\":[],\"askedModules\":[]}");
        final JsonNode asked = person.send("PUT", project + "/me/profile",
                "{\"onboarding\":{\"askedModules\":[\"acme.scribe\",\"acme.scribe\",\"acme.maps\"]}}").tree();
        assertThat(asked.get("onboarding").get("askedModules").toString())
                .isEqualTo("[\"acme.scribe\",\"acme.maps\"]");
        assertThat(person.send("PUT", project + "/me/profile", "{\"onboarding\":{\"completed\":true}}").tree()
                .get("onboarding").get("askedModules").toString()).isEqualTo("[\"acme.scribe\",\"acme.maps\"]");
        assertThat(person.send("PUT", project + "/me/profile", "{\"onboarding\":{\"askedModules\":[\"Bad\"]}}")
                .status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a new project proposes the answers of the last project worked in, narrowed to what fits")
    void prefillsFromTheLastProject() {
        final String starfall = this.project("Starfall", List.of("en", "ja"));
        final String moonrise = this.project("Moonrise", List.of("en", "ja"));
        final String plain = this.project("Plain", List.of("en"));
        final String name = "lina" + this.run;
        final HttpTestClient lina = this.admin.createUser(this.port, name);
        for (final String project : List.of(starfall, moonrise, plain)) {
            assertThat(this.admin.send("PUT", project + "/members/" + name, HttpTestClient.json(Map.of("role",
                    "EDITOR"))).status()).isEqualTo(200);
        }
        this.admin.send("DELETE", plain + "/modules/acme.scribe", null);

        assertThat(lina.send("GET", moonrise + "/me/onboarding/prefill", null).body())
                .isEqualTo("{\"from\":null,\"activities\":[],\"language\":null}");

        lina.send("PUT", starfall + "/me/profile", "{\"activities\":[\"acme.scribe:check-lines\","
                + "\"acme.scribe:gone\",\"acme.other:paint\"]}");
        lina.send("PATCH", starfall + "/me/preferences/shell", "{\"language\":\"ja\"}", AS_SHELL);
        assertThat(lina.send("POST", starfall + "/visit", null).status()).isEqualTo(200);

        final HttpTestClient.Answer proposed = lina.send("GET", moonrise + "/me/onboarding/prefill", null);
        assertThat(proposed.status()).as(proposed.body()).isEqualTo(200);
        assertThat(proposed.tree().get("from").get("name").stringValue()).isEqualTo("Starfall " + this.run);
        assertThat(proposed.tree().get("activities").toString()).isEqualTo("[\"acme.scribe:check-lines\"]");
        assertThat(proposed.tree().get("language").stringValue()).isEqualTo("ja");
        assertThat(lina.send("GET", moonrise + "/me/profile", null).tree().get("activities").isNull())
                .as("nothing is written").isTrue();

        final JsonNode narrowed = lina.send("GET", plain + "/me/onboarding/prefill", null).tree();
        assertThat(narrowed.get("from").isNull()).as("nothing of Starfall fits Plain").isTrue();

        assertThat(this.admin.createUser(this.port, "nobody" + this.run).send("GET",
                moonrise + "/me/onboarding/prefill", null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("adding a person under Server with a project carries a suggestion, and a bad one adds nobody")
    void suggestsWhenAddingAPerson() {
        final String project = this.project("Invites", List.of("en", "ja"));
        final String projectId = project.substring(project.lastIndexOf('/') + 1);

        final HttpTestClient.Answer added = this.admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of(
                "displayName", "Aiko " + this.run, "project", Map.of("projectId", projectId, "role", "EDITOR",
                        "suggestion", Map.of("activities", List.of("acme.scribe:check-lines"), "language", "ja")))));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        final String username = added.tree().get("person").get("username").stringValue();
        final JsonNode member = this.memberOf(project, username);
        assertThat(member.get("suggestion").toString())
                .isEqualTo("{\"activities\":[\"acme.scribe:check-lines\"],\"language\":\"ja\"}");

        assertThat(this.admin.send("POST", "/api/v1/people", HttpTestClient.json(Map.of("displayName",
                "Broken " + this.run, "project", Map.of("projectId", projectId, "role", "EDITOR", "suggestion",
                        Map.of("activities", List.of("check")))))).status()).isEqualTo(422);
        assertThat(this.admin.send("GET", project + "/members", null).body()).doesNotContain("Broken " + this.run);
    }

    @Test
    @DisplayName("a team's suggestion reaches the people it gives access to, after any suggestion made in person")
    void teamsSuggest() {
        final String slug = "guild-" + this.run;
        final String ownerName = "otto" + this.run;
        final HttpTestClient owner = this.admin.createUser(this.port, ownerName);
        assertThat(this.admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name",
                "Guild " + this.run, "slug", slug, "owner", ownerName))).status()).isEqualTo(201);
        final String organization = "/api/v1/organizations/" + slug;
        final String team = owner.send("POST", organization + "/teams", HttpTestClient.json(Map.of("name",
                "Translators JA"))).tree().get("id").stringValue();

        assertThat(owner.send("PUT", organization + "/teams/" + team + "/suggestion", HttpTestClient.json(Map.of(
                "activities", List.of("acme.scribe:check-lines")))).status()).as("the version is needed")
                .isEqualTo(422);
        final HttpTestClient.Answer suggested = owner.send("PUT", organization + "/teams/" + team + "/suggestion",
                HttpTestClient.json(Map.of("activities", List.of("acme.scribe:check-lines"), "language", "ja",
                        "version", 0)));
        assertThat(suggested.status()).as(suggested.body()).isEqualTo(200);
        assertThat(suggested.tree().get("suggestion").toString())
                .isEqualTo("{\"activities\":[\"acme.scribe:check-lines\"],\"language\":\"ja\"}");
        final HttpTestClient.Answer stale = owner.send("PUT", organization + "/teams/" + team + "/suggestion",
                HttpTestClient.json(Map.of("activities", List.of("acme.scribe:sketch"), "version", 0)));
        assertThat(stale.status() + " " + stale.tree().get("type").stringValue())
                .isEqualTo("409 urn:parison:problem:version-conflict");
        assertThat(owner.send("PUT", organization + "/teams/" + team + "/suggestion",
                "{\"language\":\"not a tag\",\"version\":1}").status()).isEqualTo(422);
        assertThat(this.suggestionEvents(slug)).containsExactly("suggestionChanged");

        final String project = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Guild game " + this.run, "organization", slug))).location();
        owner.send("PUT", project + "/modules/acme.scribe", null);
        final String memberName = "tomo" + this.run;
        final HttpTestClient member = this.admin.createUser(this.port, memberName);
        owner.send("PUT", organization + "/members/" + memberName, HttpTestClient.json(Map.of("role", "MEMBER")));
        owner.send("PUT", organization + "/teams/" + team + "/members/" + memberName, null);
        assertThat(owner.send("PUT", project + "/teams/" + team, HttpTestClient.json(Map.of("role", "EDITOR")))
                .status()).isEqualTo(200);

        assertThat(member.send("GET", project + "/me/profile", null).tree().get("suggestion").toString())
                .isEqualTo("{\"activities\":[\"acme.scribe:check-lines\"],\"language\":\"ja\",\"team\":"
                        + "\"Translators JA\"}");

        owner.send("PUT", project + "/members/" + memberName, HttpTestClient.json(Map.of("role", "VIEWER",
                "suggestion", Map.of("activities", List.of("acme.scribe:sketch")))));
        assertThat(member.send("GET", project + "/me/profile", null).tree().get("suggestion").toString())
                .as("in person wins").isEqualTo("{\"activities\":[\"acme.scribe:sketch\"],\"language\":null}");

        final long version = owner.send("GET", organization + "/teams", null).tree().get(0).get("version").longValue();
        assertThat(owner.send("PUT", organization + "/teams/" + team + "/suggestion",
                "{\"activities\":[],\"version\":" + version + "}").status()).isEqualTo(200);
        assertThat(owner.send("GET", organization + "/teams", null).tree().get(0).has("suggestion")).isFalse();
        assertThat(this.suggestionEvents(slug)).containsExactly("suggestionRemoved", "suggestionChanged");
    }

    /**
     * Returns the changes of team suggestions in an organization the security log holds, newest first.
     *
     * @param slug the organization's short name
     * @return the {@code change} fact of each entry
     */
    @NotNull
    private List<String> suggestionEvents(@NotNull final String slug) {
        final JsonNode page = this.admin.send("GET", "/api/v1/security-events?kind=ORGANIZATION_CHANGED&limit=200",
                null).tree();
        final List<String> changes = new ArrayList<>();
        for (final JsonNode event : page.get("events")) {
            final JsonNode details = event.get("details");
            final String change = details.path("change").asString("");
            if (slug.equals(details.path("organization").asString("")) && change.startsWith("suggestion")) {
                changes.add(change);
            }
        }
        return changes;
    }

    /**
     * Creates a project with the scribe module turned on and languages.
     *
     * @param name      the project name before the run number
     * @param languages the languages, the first as the source; empty for none
     * @return the project's path
     */
    @NotNull
    private String project(@NotNull final String name, @NotNull final List<String> languages) {
        final String project = this.admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                name + " " + this.run))).location();
        assertThat(this.admin.send("PUT", project + "/modules/acme.scribe", null).status()).isEqualTo(200);
        if (!languages.isEmpty()) {
            final HttpTestClient.Answer set = this.admin.send("PUT", project + "/languages", "{\"source\":\""
                    + languages.getFirst() + "\",\"languages\":" + HttpTestClient.json(languages)
                    + ",\"version\":0}");
            assertThat(set.status()).as(set.body()).isEqualTo(200);
        }
        return project;
    }

    /**
     * Creates an account and adds it to a project as an editor.
     *
     * @param project the project's path
     * @param name    the login name before the run number
     * @return a browser logged in as the account
     */
    @NotNull
    private HttpTestClient member(@NotNull final String project, @NotNull final String name) {
        final HttpTestClient browser = this.admin.createUser(this.port, name + this.run);
        assertThat(this.admin.send("PUT", project + "/members/" + name + this.run, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Returns one member of a project as the administrator sees them.
     *
     * @param project  the project's path
     * @param username the member's login name
     * @return the member
     */
    @NotNull
    private JsonNode memberOf(@NotNull final String project, @NotNull final String username) {
        for (final JsonNode member : this.admin.send("GET", project + "/members", null).tree()) {
            if (member.get("username").stringValue().equals(username)) {
                return member;
            }
        }
        throw new AssertionError(username + " is no member of " + project);
    }

    /**
     * Returns the scribe module from the module list.
     *
     * @param browser the browser to ask with
     * @return the module
     */
    @NotNull
    private JsonNode scribe(@NotNull final HttpTestClient browser) {
        for (final JsonNode module : browser.send("GET", "/api/v1/modules", null).tree()) {
            if ("acme.scribe".equals(module.path("id").stringValue())) {
                return module;
            }
        }
        throw new AssertionError("acme.scribe is not installed");
    }
}
