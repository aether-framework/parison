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
import de.splatgames.parison.server.content.document.voice.VoiceJar;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP the languages of a project: reading and changing them, carrying an added language into every
 * document that works in languages, new documents starting with them, differences shown instead of hidden, a
 * failing module contained to its document, and access.
 *
 * <p>The module is {@code acme.voice}, a voice recording sketch packaged from the test classes into a jar before the
 * server starts: its scripts work in languages, its cue sheets do not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:languages;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ProjectLanguageApiTest {

    /**
     * The directory with the voice module jar.
     */
    private static final Path MODULES = VoiceJar.build();

    /**
     * Numbers the projects of the tests, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The administrator's browser.
     */
    private HttpTestClient http;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * Points the server at the directory with the voice module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer created = this.http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Voices " + RUN.incrementAndGet())));
        this.project = created.location();
        assertThat(this.http.send("PUT", this.project + "/modules/acme.voice", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a project without languages names none, at version 0, and lists its script documents")
    void startsEmpty() {
        this.create("script", "Harbor");
        this.create("cues", "Cue sheet");

        final JsonNode overview = this.languages();

        assertThat(overview.get("languages").toString()).isEqualTo("{\"source\":null,\"languages\":[],\"version\":0}");
        assertThat(overview.get("documents")).hasSize(1);
        assertThat(overview.get("documents").get(0).get("name").stringValue()).isEqualTo("Harbor");
        assertThat(overview.get("documents").get(0).get("languages").toString()).isEqualTo("[]");
        assertThat(overview.get("changed").intValue()).isZero();
    }

    @Test
    @DisplayName("adding languages adds them to every script, keeps the cue sheets, and records the change")
    void addsToEveryDocument() {
        final String harbor = this.create("script", "Harbor");
        this.create("script", "Forest");
        final String cues = this.create("cues", "Cue sheet");

        final HttpTestClient.Answer set = this.set("en", List.of("en", "de"), 0);

        assertThat(set.status()).as(set.body()).isEqualTo(200);
        assertThat(set.tree().get("changed").intValue()).isEqualTo(2);
        assertThat(set.tree().get("languages").get("version").longValue()).isEqualTo(1);
        for (final JsonNode document : set.tree().get("documents")) {
            assertThat(document.get("languages").toString()).isEqualTo("[\"en\",\"de\"]");
            assertThat(document.get("missing").toString()).isEqualTo("[]");
            assertThat(document.get("problem").isNull()).isTrue();
        }
        final JsonNode content = this.http.send("GET", harbor, null).tree();
        assertThat(content.get("content").get("recorded").toString()).isEqualTo("[\"en\",\"de\"]");
        assertThat(content.get("summary").get("version").longValue()).isEqualTo(1);
        assertThat(this.http.send("GET", cues, null).tree().get("content").get("recorded").toString())
                .isEqualTo("[]");
        final JsonNode history = this.http.send("GET", harbor + "/history?path=recorded", null).tree();
        assertThat(history.toString()).contains("recorded");

        final HttpTestClient.Answer again = this.set("en", List.of("en", "de", "ja"), 1);
        assertThat(again.tree().get("changed").intValue()).isEqualTo(2);
        assertThat(this.http.send("GET", harbor, null).tree().get("content").get("recorded").toString())
                .isEqualTo("[\"en\",\"de\",\"ja\"]");
    }

    @Test
    @DisplayName("a new script starts with the project's languages")
    void newDocumentsStartWithThem() {
        assertThat(this.set("en", List.of("en", "ja"), 0).status()).isEqualTo(200);

        final String script = this.create("script", "Cave");

        assertThat(this.http.send("GET", script, null).tree().get("content").get("recorded").toString())
                .isEqualTo("[\"en\",\"ja\"]");
    }

    @Test
    @DisplayName("removing a language keeps it in the documents, which show the difference")
    void removingShowsTheDifference() {
        this.create("script", "Harbor");
        this.set("en", List.of("en", "de", "ja"), 0);

        final HttpTestClient.Answer removed = this.set("en", List.of("en", "ja"), 1);

        assertThat(removed.tree().get("changed").intValue()).isZero();
        final JsonNode document = removed.tree().get("documents").get(0);
        assertThat(document.get("languages").toString()).isEqualTo("[\"en\",\"de\",\"ja\"]");
        assertThat(document.get("extra").toString()).isEqualTo("[\"de\"]");
        assertThat(document.get("missing").toString()).isEqualTo("[]");
    }

    @Test
    @DisplayName("a document the module fails on keeps its languages and is named; the others take them on")
    void containsAFailingModule() {
        final String broken = this.create("script", "Broken");
        assertThat(this.http.send("PUT", broken + "/content", "{\"content\":{\"lines\":[],\"recorded\":[\"fr\"],"
                + "\"trouble\":\"throw\"},\"dataVersion\":1,\"version\":0}").status()).isEqualTo(200);
        this.create("script", "Fine");

        final HttpTestClient.Answer set = this.set("en", List.of("en"), 0);

        assertThat(set.status()).as(set.body()).isEqualTo(200);
        assertThat(set.tree().get("changed").intValue()).isEqualTo(1);
        final JsonNode first = set.tree().get("documents").get(0);
        assertThat(first.get("name").stringValue()).isEqualTo("Broken");
        assertThat(first.get("missing").toString()).isEqualTo("[\"en\"]");
        assertThat(first.get("extra").toString()).isEqualTo("[\"fr\"]");
        assertThat(first.get("problem").stringValue()).contains("could not add").doesNotContain("on purpose");
        assertThat(set.tree().get("documents").get(1).get("missing").toString()).isEqualTo("[]");
        assertThat(this.languages().get("languages").get("languages").toString()).isEqualTo("[\"en\"]");
    }

    @Test
    @DisplayName("a script whose new languages give it a key another script holds keeps its languages and is named")
    void refusesATakenKey() {
        final String first = this.create("script", "Alpha");
        assertThat(this.http.send("PUT", first + "/content", "{\"content\":{\"lines\":[],\"recorded\":[\"en\"],"
                + "\"trouble\":\"key:harbor\"},\"dataVersion\":1,\"version\":0}").status()).isEqualTo(200);
        final String second = this.create("script", "Beta");
        assertThat(this.http.send("PUT", second + "/content", "{\"content\":{\"lines\":[],\"recorded\":[],"
                + "\"trouble\":\"key:harbor\"},\"dataVersion\":1,\"version\":0}").status()).isEqualTo(200);

        final HttpTestClient.Answer set = this.set("en", List.of("en"), 0);

        assertThat(set.status()).as(set.body()).isEqualTo(200);
        assertThat(set.tree().get("changed").intValue()).isZero();
        final JsonNode beta = set.tree().get("documents").get(1);
        assertThat(beta.get("name").stringValue()).isEqualTo("Beta");
        assertThat(beta.get("missing").toString()).isEqualTo("[\"en\"]");
        assertThat(beta.get("problem").stringValue()).contains("harbor/en").contains("Alpha");
        assertThat(this.http.send("GET", second, null).tree().get("content").get("recorded").toString())
                .isEqualTo("[]");
        assertThat(this.http.send("PUT", second + "/content", "{\"content\":{\"lines\":[],\"recorded\":[],"
                + "\"trouble\":\"key:dock\"},\"dataVersion\":1,\"version\":1}").status())
                .as("the refused script still holds its own key and may give it up").isEqualTo(200);
    }

    @Test
    @DisplayName("a document of a module the project turned off keeps its languages and says why, until it is on")
    void leavesDocumentsOfAModuleTurnedOff() {
        final String script = this.create("script", "Harbor");
        assertThat(this.http.send("DELETE", this.project + "/modules/acme.voice", null).status()).isEqualTo(204);

        final HttpTestClient.Answer set = this.set("en", List.of("en", "de"), 0);

        assertThat(set.status()).as(set.body()).isEqualTo(200);
        assertThat(set.tree().get("changed").intValue()).isZero();
        final JsonNode document = set.tree().get("documents").get(0);
        assertThat(document.get("missing").toString()).isEqualTo("[\"en\",\"de\"]");
        assertThat(document.get("problem").stringValue()).contains("turned off");
        final String before = this.http.send("GET", script, null).tree().get("content").toString();

        assertThat(this.http.send("PUT", this.project + "/modules/acme.voice", null).status()).isEqualTo(200);
        assertThat(this.http.send("GET", script, null).tree().get("content").toString())
                .as("turning the module on again changes nothing by itself").isEqualTo(before);
        final HttpTestClient.Answer again = this.set("en", List.of("en", "de"), 1);
        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(again.tree().get("changed").intValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("a change based on an old version is refused, and malformed lists with 422")
    void refusesBadChanges() {
        assertThat(this.set("en", List.of("en"), 0).status()).isEqualTo(200);

        assertThat(this.set("en", List.of("en", "de"), 0).status()).isEqualTo(409);
        assertThat(this.set("en", List.of("en", "not a tag"), 1).status()).isEqualTo(422);
        assertThat(this.set("en", List.of("en", "EN"), 1).status()).isEqualTo(422);
        assertThat(this.set("fr", List.of("en"), 1).status()).isEqualTo(422);
        assertThat(this.set(null, List.of("en"), 1).status()).isEqualTo(422);
        assertThat(this.http.send("PUT", this.project + "/languages", "{\"source\":\"en\",\"version\":1}").status())
                .isEqualTo(422);
        assertThat(this.set(null, List.of(), 1).status()).as("no languages at all").isEqualTo(200);
    }

    @Test
    @DisplayName("members read the languages, only admins change them, and strangers get 404")
    void access() {
        final HttpTestClient viewer = this.http.createUser(this.port, "lingo-viewer");
        final HttpTestClient stranger = this.http.createUser(this.port, "lingo-stranger");
        assertThat(this.http.send("PUT", this.project + "/members/lingo-viewer",
                HttpTestClient.json(Map.of("role", "VIEWER"))).status()).isEqualTo(200);

        assertThat(viewer.send("GET", this.project + "/languages", null).status()).isEqualTo(200);
        assertThat(viewer.send("PUT", this.project + "/languages", HttpTestClient.json(Map.of("source", "en",
                "languages", List.of("en"), "version", 0))).status()).isEqualTo(403);
        assertThat(stranger.send("GET", this.project + "/languages", null).status()).isEqualTo(404);
    }

    /**
     * Creates a document of the voice module.
     *
     * @param type the document type
     * @param name the name
     * @return the document's path
     */
    @NotNull
    private String create(@NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "acme.voice", "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Reads the project's languages.
     *
     * @return the overview
     */
    @NotNull
    private JsonNode languages() {
        final HttpTestClient.Answer answer = this.http.send("GET", this.project + "/languages", null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Changes the project's languages.
     *
     * @param source    the source language, or {@code null}
     * @param languages every language
     * @param version   the version the change is based on
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer set(@Nullable final String source,
                                      @NotNull final List<String> languages,
                                      final long version) {
        final String sourceJson = source == null ? "null" : "\"" + source + "\"";
        return this.http.send("PUT", this.project + "/languages", "{\"source\":" + sourceJson + ",\"languages\":"
                + HttpTestClient.json(languages) + ",\"version\":" + version + "}");
    }
}
