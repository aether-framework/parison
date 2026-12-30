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

package de.splatgames.parison.server.platform.releases.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseSpec;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.config.ForwardClock;
import de.splatgames.parison.server.common.config.SteppingClock;
import de.splatgames.parison.server.platform.releases.herald.NewsJars;
import de.splatgames.parison.server.platform.releases.service.InstalledVersions;
import de.splatgames.parison.server.platform.releases.service.ShellReleases;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP what the server tells about releases: the silent baseline for new people, the news filtered
 * by activities, document types, roles and the modules turned on in a project, merged across skipped versions and
 * capped at five highlights, patches that never open the page, the record of what was heard, the switch, onboarding as
 * an introduction, the changelog, screenshot files, Parison's own releases and illustrations, and the administrators'
 * view with its changes, entries needing action and notes on converted data.
 *
 * <p>The modules are {@code acme.herald} and {@code acme.crier}, packaged from the test classes before the server
 * starts. Parison's own releases come from a test declaration with one highlight for everyone and one entry for
 * administrators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:releases;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(ReleasesApiTest.ShellNews.class)
final class ReleasesApiTest {

    /**
     * The directory with the module jars.
     */
    private static final Path MODULES = NewsJars.build();

    /**
     * The version Parison runs in the tests, without its snapshot marker.
     */
    private static final String SHELL = ModuleApi.compatibilityVersion().toString();

    /**
     * The minor release the test declaration of Parison's news belongs to: the running version with its patch number
     * at zero, because a patch release has no highlights and the tests read the shell's highlight.
     */
    private static final String SHELL_RELEASE = ModuleApi.compatibilityVersion().major() + "."
            + ModuleApi.compatibilityVersion().minor() + ".0";

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Writes what a person heard, to stand for an earlier version.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Records the versions, to stand for a restart.
     */
    @Autowired
    private InstalledVersions versions;

    /**
     * The clock under the server's, stepped back by a test.
     */
    @Autowired
    private SteppingClock stepping;

    /**
     * The administrator's browser.
     */
    private HttpTestClient admin;

    /**
     * The number of the running test.
     */
    private int run;

    /**
     * Points the server at the directory with the modules.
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
    @DisplayName("a new person hears nothing of the past: the first read records the running versions silently")
    void startsWithASilentBaseline() {
        final String project = this.project("Baseline", "acme.herald", "acme.crier");
        final HttpTestClient newcomer = this.member(project, "nina", "EDITOR");

        final JsonNode news = newcomer.send("GET", project + "/news", null).tree();

        assertThat(news.toString()).isEqualTo("{\"page\":false,\"showPage\":true,\"highlights\":[],\"more\":0,"
                + "\"entries\":[],\"owners\":[]}");
        assertThat(this.seen("nina")).containsOnly(Map.entry("shell", SHELL), Map.entry("acme.herald", "1.2.0"),
                Map.entry("acme.crier", "2.0.1"));
        assertThat(newcomer.send("GET", project + "/news", null).tree().get("owners")).isEmpty();
    }

    @Test
    @DisplayName("a clock stepped back after the start still lets a new person start silently")
    void startsSilentlyAfterTheClockSteppedBack() {
        try {
            // Time synchronization steps a wall clock back, by 1.38 s in the development container; here further
            // back than the server's start, so the new account would read as older than the versions it runs.
            this.stepping.set(Duration.ofMinutes(-10));
            final String project = this.project("Stepped", "acme.herald", "acme.crier");
            final HttpTestClient newcomer = this.member(project, "stella", "EDITOR");

            final JsonNode news = newcomer.send("GET", project + "/news", null).tree();

            assertThat(news.get("highlights")).as(news.toString()).isEmpty();
            assertThat(news.get("entries")).as(news.toString()).isEmpty();
            assertThat(this.seen("stella")).containsOnly(Map.entry("shell", SHELL),
                    Map.entry("acme.herald", "1.2.0"), Map.entry("acme.crier", "2.0.1"));
        } finally {
            this.stepping.set(Duration.ZERO);
        }
    }

    @Test
    @DisplayName("skipped versions merge into one page of at most five highlights, Parison's first, filtered by work")
    void mergesSkippedVersions() {
        final String project = this.project("Merged", "acme.herald");
        final HttpTestClient writer = this.member(project, "wes", "EDITOR");
        assertThat(writer.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.herald:write\"]}").status())
                .isEqualTo(200);
        this.hear("wes", "shell", "0.0.1");
        this.hear("wes", "acme.herald", "0.9.0");

        final JsonNode news = writer.send("GET", project + "/news", null).tree();

        assertThat(news.get("page").booleanValue()).isTrue();
        assertThat(ids(news.get("highlights"))).containsExactly("shell:shell-news", "acme.herald:pages",
                "acme.herald:h1", "acme.herald:h2", "acme.herald:h3");
        assertThat(news.get("more").intValue()).isEqualTo(2);
        assertThat(ids(news.get("entries"))).containsExactly("acme.herald:everyone-fix", "acme.herald:patch-fix");
        assertThat(news.get("owners").toString()).isEqualTo("[{\"owner\":\"shell\",\"name\":{\"text\":\"Parison\","
                + "\"translations\":{}},\"seen\":\"0.0.1\",\"upTo\":\"" + SHELL + "\"},{\"owner\":\"acme.herald\","
                + "\"name\":{\"text\":\"Herald\",\"translations\":{\"de\":\"Herold\"}},\"seen\":\"0.9.0\","
                + "\"upTo\":\"1.2.0\"}]");
        final JsonNode pages = news.get("highlights").get(1);
        assertThat(pages.get("version").stringValue()).isEqualTo("1.2.0");
        assertThat(pages.get("entry").get("title").get("translations").get("de").stringValue())
                .isEqualTo("Mehrere Seiten auf einmal");
        assertThat(pages.get("entry").get("opens").toString()).isEqualTo("{\"kind\":\"documentType\","
                + "\"name\":\"page\"}");
        assertThat(pages.get("entry").get("documentation").toString()).isEqualTo("[{\"url\":"
                + "\"https://docs.example.com/herald/pages\",\"host\":\"docs.example.com\"}]");
        assertThat(pages.get("entry").get("illustration").toString()).isEqualTo("{\"name\":\"herald\",\"url\":"
                + "\"/api/v1/modules/acme.herald/illustrations/herald\",\"scene\":false}");
        assertThat(pages.get("entry").get("screenshot").get("variants")).hasSize(2);
        assertThat(pages.get("entry").has("concernsYou")).isFalse();
    }

    @Test
    @DisplayName("a drawer hears the sketch news, a document type counts when the project holds one")
    void filtersByActivityAndDocumentType() {
        final String project = this.project("Drawn", "acme.herald");
        final HttpTestClient drawer = this.member(project, "dora", "EDITOR");
        drawer.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.herald:draw\"]}");
        this.hear("dora", "shell", SHELL);
        this.hear("dora", "acme.herald", "1.1.1");

        assertThat(ids(drawer.send("GET", project + "/news", null).tree().get("highlights")))
                .containsExactly("acme.herald:sketches");
        assertThat(ids(drawer.send("GET", project + "/news", null).tree().get("entries")))
                .containsExactly("acme.herald:everyone-fix", "acme.herald:sketch-type");

        final HttpTestClient writer = this.member(project, "will", "EDITOR");
        writer.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.herald:write\"]}");
        this.hear("will", "shell", SHELL);
        this.hear("will", "acme.herald", "1.1.1");
        assertThat(ids(writer.send("GET", project + "/news", null).tree().get("entries")))
                .containsExactly("acme.herald:everyone-fix");
        assertThat(this.admin.send("POST", project + "/documents", HttpTestClient.json(Map.of("module",
                "acme.herald", "type", "sketch", "name", "Cover"))).status()).isEqualTo(201);
        assertThat(ids(writer.send("GET", project + "/news", null).tree().get("entries")))
                .containsExactly("acme.herald:everyone-fix", "acme.herald:sketch-type");
    }

    @Test
    @DisplayName("a document type counts only through documents the person sees, so a hidden folder tells nothing")
    void documentTypesFollowFolderAccess() {
        final String project = this.project("Hidden", "acme.herald");
        final HttpTestClient writer = this.member(project, "wes", "EDITOR");
        writer.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.herald:write\"]}");
        this.member(project, "ida", "EDITOR");
        this.hear("wes", "shell", SHELL);
        this.hear("wes", "acme.herald", "1.1.1");
        final HttpTestClient.Answer folder = this.admin.send("POST", project + "/folders",
                "{\"parent\":null,\"name\":\"Hidden\"}");
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        final String folderId = folder.tree().get("id").stringValue();
        final HttpTestClient.Answer restricted = this.admin.send("PUT", project + "/folders/" + folderId + "/access",
                "{\"view\":{\"restricted\":true,\"people\":[\"ida" + this.run + "\"]},\"change\":null,\"version\":"
                        + folder.tree().get("version").longValue() + "}");
        assertThat(restricted.status()).as(restricted.body()).isEqualTo(200);
        final HttpTestClient.Answer document = this.admin.send("POST", project + "/documents",
                HttpTestClient.json(Map.of("module", "acme.herald", "type", "sketch", "name", "Cover", "folder",
                        folderId)));
        assertThat(document.status()).as(document.body()).isEqualTo(201);

        assertThat(ids(writer.send("GET", project + "/news", null).tree().get("entries")))
                .as("the only sketch lies in a folder the writer cannot see")
                .containsExactly("acme.herald:everyone-fix");
        assertThat(this.concernsYou(project, "acme.herald:sketch-type", writer)).isFalse();

        final HttpTestClient.Answer moved = this.admin.send("PATCH", document.location(),
                "{\"folder\":null,\"version\":0}");
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(ids(writer.send("GET", project + "/news", null).tree().get("entries")))
                .containsExactly("acme.herald:everyone-fix", "acme.herald:sketch-type");
        assertThat(this.concernsYou(project, "acme.herald:sketch-type", writer)).isTrue();
    }

    @Test
    @DisplayName("a viewer or commenter hears only what is for everyone, and one who never chose counts as doing all")
    void filtersByRole() {
        final String project = this.project("Viewed", "acme.herald");
        final HttpTestClient viewer = this.member(project, "vic", "VIEWER");
        this.hear("vic", "shell", "0.0.1");
        this.hear("vic", "acme.herald", "1.1.1");

        final JsonNode news = viewer.send("GET", project + "/news", null).tree();
        assertThat(ids(news.get("highlights"))).containsExactly("shell:shell-news");
        assertThat(ids(news.get("entries"))).containsExactly("acme.herald:everyone-fix");
        final HttpTestClient commenter = this.member(project, "cor", "COMMENTER");
        this.hear("cor", "shell", "0.0.1");
        this.hear("cor", "acme.herald", "1.1.1");
        final JsonNode commented = commenter.send("GET", project + "/news", null).tree();
        assertThat(ids(commented.get("highlights"))).containsExactly("shell:shell-news");
        assertThat(ids(commented.get("entries"))).containsExactly("acme.herald:everyone-fix");

        final HttpTestClient undecided = this.member(project, "uma", "EDITOR");
        this.hear("uma", "shell", SHELL);
        this.hear("uma", "acme.herald", "1.1.1");
        assertThat(ids(undecided.send("GET", project + "/news", null).tree().get("highlights")))
                .containsExactly("acme.herald:pages", "acme.herald:sketches");
    }

    @Test
    @DisplayName("news of another project is refused, and a module off in the project tells nothing there")
    void keepsToTheProject() {
        final String mine = this.project("Mine", "acme.herald");
        final String theirs = this.project("Theirs", "acme.herald", "acme.crier");
        final HttpTestClient person = this.member(mine, "pia", "EDITOR");
        this.hear("pia", "shell", SHELL);
        this.hear("pia", "acme.herald", "1.2.0");
        this.hear("pia", "acme.crier", "1.0.0");

        assertThat(person.send("GET", theirs + "/news", null).status()).isEqualTo(404);
        assertThat(person.send("GET", "/api/v1/projects/00000000-0000-0000-0000-000000000000/news", null)
                .status()).isEqualTo(404);
        assertThat(person.send("GET", "/api/v1/releases?project=" + theirs.substring(theirs.lastIndexOf('/') + 1),
                null).status()).isEqualTo(404);
        assertThat(person.send("GET", mine + "/news", null).tree().get("owners")).isEmpty();
        final JsonNode crier = person.send("GET", "/api/v1/releases/acme.crier?project="
                + mine.substring(mine.lastIndexOf('/') + 1), null).tree();
        assertThat(crier.get("releases").get(1).get("highlights").get(0).get("concernsYou").booleanValue())
                .as("the crier is off in the project").isFalse();
        assertThat(this.seen("pia")).containsEntry("acme.crier", "1.0.0");
        assertThat(new HttpTestClient(this.port).send("GET", mine + "/news", null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a patch release never opens the page; its entries still reach the person")
    void patchesNeverOpenThePage() {
        final String project = this.project("Patched", "acme.crier");
        final HttpTestClient person = this.member(project, "pat", "EDITOR");
        this.hear("pat", "shell", SHELL);
        this.hear("pat", "acme.crier", "2.0.0");

        final JsonNode news = person.send("GET", project + "/news", null).tree();

        assertThat(news.get("page").booleanValue()).isFalse();
        assertThat(news.get("highlights")).isEmpty();
        assertThat(ids(news.get("entries"))).containsExactly("acme.crier:quiet");
        assertThat(news.get("owners").get(0).get("upTo").stringValue()).isEqualTo("2.0.1");
    }

    @Test
    @DisplayName("marking news seen ends it on every device and never lowers what was heard; bad bodies are refused")
    void marksSeen() {
        final String project = this.project("Seen", "acme.herald");
        final HttpTestClient person = this.member(project, "sam", "EDITOR");
        this.hear("sam", "shell", "0.0.1");
        this.hear("sam", "acme.herald", "1.0.0");
        assertThat(person.send("GET", project + "/news", null).tree().get("owners")).hasSize(2);

        final String in = "\"project\":\"" + id(project) + "\",";
        final HttpTestClient.Answer marked = person.send("PUT", "/api/v1/me/releases/seen", "{" + in + "\"owners\":["
                + "{\"owner\":\"shell\",\"version\":\"" + SHELL + "\"},{\"owner\":\"acme.herald\","
                + "\"version\":\"1.2.0\"},{\"owner\":\"acme.herald\",\"version\":\"1.1.0\"}]}");
        assertThat(marked.status()).as(marked.body()).isEqualTo(204);
        assertThat(person.send("GET", project + "/news", null).tree().get("owners")).isEmpty();
        assertThat(person.send("PUT", "/api/v1/me/releases/seen", "{" + in + "\"owners\":[{\"owner\":"
                + "\"acme.herald\",\"version\":\"1.0.0\"}]}").status()).isEqualTo(204);
        assertThat(this.seen("sam")).as("nothing is left unheard in any of sam's projects")
                .containsEntry("acme.herald", "1.2.0").containsEntry("shell", SHELL);

        for (final String body : List.of("{" + in + "\"owners\":[]}", "{" + in.substring(0, in.length() - 1) + "}",
                "{" + in + "\"owners\":[{\"owner\":\"acme.nothing\",\"version\":\"1.0.0\"}]}",
                "{" + in + "\"owners\":[{\"owner\":\"acme.herald\",\"version\":\"1.3.0\"}]}",
                "{" + in + "\"owners\":[{\"owner\":\"acme.herald\",\"version\":\"one\"}]}",
                "{" + in + "\"owners\":[{\"owner\":\"acme.herald\"}]}",
                "{\"owners\":[{\"owner\":\"acme.herald\",\"version\":\"1.2.0\"}]}",
                "{\"owners\":[{\"owner\":\"acme.herald\",\"version\":\"1.2.0\"}]}")) {
            assertThat(person.send("PUT", "/api/v1/me/releases/seen", body).status()).as(body).isEqualTo(422);
        }
        // A version no release has is no error: it names everything up to it, which stores nothing new.
        assertThat(person.send("PUT", "/api/v1/me/releases/seen", "{" + in + "\"owners\":[{\"owner\":"
                + "\"acme.herald\",\"version\":\"1.2.0-" + "a".repeat(80) + "\"}]}").status()).isEqualTo(204);
        final String theirs = this.project("SeenElsewhere", "acme.herald");
        assertThat(person.send("PUT", "/api/v1/me/releases/seen", "{\"project\":\"" + id(theirs) + "\","
                + "\"owners\":[{\"owner\":\"acme.herald\",\"version\":\"1.2.0\"}]}").status())
                .as("a project the person cannot reach").isEqualTo(404);
    }

    @Test
    @DisplayName("news heard in one project does not end what concerns the person only in another")
    void keepsNewsOfOtherProjects() {
        final String drawn = this.project("Drawn here", "acme.herald");
        final String written = this.project("Written there", "acme.herald");
        final HttpTestClient person = this.member(drawn, "rex", "EDITOR");
        assertThat(this.admin.send("PUT", written + "/members/rex" + this.run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        person.send("PUT", drawn + "/me/profile", "{\"activities\":[\"acme.herald:draw\"]}");
        person.send("PUT", written + "/me/profile", "{\"activities\":[\"acme.herald:write\"]}");
        this.hear("rex", "shell", SHELL);
        this.hear("rex", "acme.herald", "1.1.1");

        final JsonNode inDrawn = person.send("GET", drawn + "/news", null).tree();
        assertThat(ids(inDrawn.get("highlights"))).containsExactly("acme.herald:sketches");
        assertThat(person.send("PUT", "/api/v1/me/releases/seen", this.heard(drawn, inDrawn, true)).status())
                .isEqualTo(204);

        assertThat(ids(person.send("GET", written + "/news", null).tree().get("highlights")))
                .as("the writer's highlight was never shown anywhere").containsExactly("acme.herald:pages");
        assertThat(ids(person.send("GET", drawn + "/news", null).tree().get("highlights"))).isEmpty();
        assertThat(this.seen("rex")).as("pages is still unheard where it concerns rex")
                .containsEntry("acme.herald", "1.1.1");
        final JsonNode inWritten = person.send("GET", written + "/news", null).tree();
        assertThat(person.send("PUT", "/api/v1/me/releases/seen", this.heard(written, inWritten, false)).status())
                .isEqualTo(204);
        assertThat(person.send("PUT", "/api/v1/me/releases/seen", this.heard(drawn,
                person.send("GET", drawn + "/news", null).tree(), false)).status()).isEqualTo(204);
        assertThat(this.seen("rex")).containsEntry("acme.herald", "1.2.0");
    }

    @Test
    @DisplayName("the page of news records only the highlights on its cards; quiet entries and the rest keep waiting")
    void thePageRecordsOnlyItsCards() {
        final String project = this.project("Carded", "acme.herald", "acme.crier");
        final HttpTestClient writer = this.member(project, "cara", "EDITOR");
        writer.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.herald:write\"]}");
        this.hear("cara", "shell", SHELL);
        this.hear("cara", "acme.herald", "0.9.0");
        this.hear("cara", "acme.crier", "2.0.0");
        final JsonNode news = writer.send("GET", project + "/news", null).tree();
        assertThat(ids(news.get("highlights"))).containsExactly("acme.herald:pages", "acme.herald:h1",
                "acme.herald:h2", "acme.herald:h3", "acme.herald:old1");

        assertThat(writer.send("PUT", "/api/v1/me/releases/seen", this.heard(project, news, true)).status())
                .isEqualTo(204);

        final JsonNode after = writer.send("GET", project + "/news", null).tree();
        assertThat(ids(after.get("highlights"))).containsExactly("acme.herald:old2");
        assertThat(ids(after.get("entries"))).containsExactly("acme.crier:quiet", "acme.herald:everyone-fix",
                "acme.herald:patch-fix");
    }

    @Test
    @DisplayName("a person whose account is older than the running version hears what it brought")
    void toldWhatAnUpdateBrought() {
        final String project = this.project("Longtime", "acme.herald");
        final HttpTestClient person = this.member(project, "lars", "EDITOR");
        person.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.herald:write\"]}");
        this.jdbc.update("update app_user set created_at = timestamp with time zone '2020-01-01 00:00:00+00' where "
                + "username = ?", "lars" + this.run);

        final JsonNode news = person.send("GET", project + "/news", null).tree();

        // Parison's release before the running one is the news release itself when Parison runs a patch release.
        if (SHELL.equals(SHELL_RELEASE)) {
            assertThat(ids(news.get("highlights"))).as("the release before the running one was the last one heard")
                    .containsExactly("shell:shell-news", "acme.herald:pages");
        } else {
            assertThat(ids(news.get("highlights"))).as("the release before the running one was the last one heard")
                    .containsExactly("acme.herald:pages");
        }
        assertThat(this.seen("lars")).doesNotContainEntry("acme.herald", "1.2.0");
    }

    @Test
    @DisplayName("the switch turns the page off and keeps the news; it is on by default")
    void switchesThePageOff() {
        final String project = this.project("Switched", "acme.herald");
        final HttpTestClient person = this.member(project, "sol", "EDITOR");
        assertThat(person.send("GET", "/api/v1/me/whats-new", null).body()).isEqualTo("{\"showPage\":true}");

        assertThat(person.send("PUT", "/api/v1/me/whats-new", "{\"showPage\":false}").body())
                .isEqualTo("{\"showPage\":false}");
        this.hear("sol", "shell", "0.0.1");
        final JsonNode news = person.send("GET", project + "/news", null).tree();

        assertThat(news.get("page").booleanValue()).isFalse();
        assertThat(news.get("showPage").booleanValue()).isFalse();
        assertThat(ids(news.get("highlights"))).containsExactly("shell:shell-news");
        assertThat(person.send("PUT", "/api/v1/me/whats-new", "{}").status()).isEqualTo(422);
        assertThat(person.send("PUT", "/api/v1/me/whats-new", "{\"showPage\":true}").status()).isEqualTo(200);
        assertThat(person.send("GET", "/api/v1/me/whats-new", null).body()).isEqualTo("{\"showPage\":true}");
    }

    @Test
    @DisplayName("finishing a project's onboarding introduces the person to its modules, so their news is heard")
    void onboardingIntroduces() {
        final String project = this.project("Onboarded", "acme.herald");
        final HttpTestClient person = this.member(project, "olga", "EDITOR");
        this.hear("olga", "acme.herald", "0.9.0");

        final HttpTestClient.Answer done = person.send("PUT", project + "/me/profile",
                "{\"onboarding\":{\"completed\":true}}");

        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(this.seen("olga")).as("what olga has not heard may concern her in another project")
                .containsEntry("acme.herald", "0.9.0");
        final HttpTestClient newcomer = this.member(project, "oona", "EDITOR");
        assertThat(newcomer.send("PUT", project + "/me/profile", "{\"onboarding\":{\"completed\":true}}")
                .status()).isEqualTo(200);
        assertThat(this.seen("oona")).containsEntry("acme.herald", "1.2.0");
    }

    @Test
    @DisplayName("a module's entries open Parison's own places with the same target as Parison's entries")
    void opensParisonPlaces() {
        final String project = this.project("Places", "acme.herald");
        final HttpTestClient writer = this.member(project, "pim", "EDITOR");
        writer.send("PUT", project + "/me/profile", "{\"activities\":[\"acme.herald:write\"]}");
        this.hear("pim", "shell", "0.0.1");
        this.hear("pim", "acme.herald", "1.1.1");

        final JsonNode news = writer.send("GET", project + "/news", null).tree();

        assertThat(opens(news.get("entries"), "acme.herald:everyone-fix")).isEqualTo("{\"kind\":\"parisonPlace\","
                + "\"name\":\"project-export\"}");
        assertThat(opens(news.get("highlights"), "shell:shell-news")).isEqualTo("{\"kind\":\"parisonPlace\","
                + "\"name\":\"account\"}");
        final JsonNode herald = this.admin.send("GET", "/api/v1/releases/acme.herald", null).tree();
        final JsonNode exportFormat = herald.get("releases").get(0).get("entries").get(1);
        assertThat(exportFormat.get("id").stringValue()).isEqualTo("export-format");
        assertThat(exportFormat.get("opens").toString()).isEqualTo("{\"kind\":\"parisonPlace\","
                + "\"name\":\"server-modules\"}");
        final JsonNode shell = this.admin.send("GET", "/api/v1/releases/shell", null).tree();
        assertThat(shell.get("releases").get(0).get("entries").get(0).get("opens").toString())
                .isEqualTo("{\"kind\":\"parisonPlace\",\"name\":\"server-settings\"}");
    }

    @Test
    @DisplayName("the changelog lists Parison and every module, newest release first, with every entry")
    void listsTheChangelog() {
        final JsonNode changelog = this.admin.send("GET", "/api/v1/releases", null).tree();

        final List<String> owners = new ArrayList<>();
        changelog.forEach(owner -> owners.add(owner.get("owner").stringValue()));
        assertThat(owners).containsExactly("shell", "acme.crier", "acme.herald");
        final JsonNode herald = changelog.get(2);
        assertThat(herald.get("version").stringValue()).isEqualTo("1.2.0");
        final List<String> releases = new ArrayList<>();
        herald.get("releases").forEach(release -> releases.add(release.get("version").stringValue()));
        assertThat(releases).containsExactly("1.2.0", "1.1.1", "1.1.0", "1.0.0", "0.9.0");
        final JsonNode latest = herald.get("releases").get(0);
        assertThat(latest.get("date").stringValue()).isEqualTo("2026-11-28");
        assertThat(latest.get("patch").booleanValue()).isFalse();
        assertThat(herald.get("releases").get(1).get("patch").booleanValue()).isTrue();
        assertThat(latest.get("entries").get(1).get("kind").stringValue()).isEqualTo("ACTION_NEEDED");
        assertThat(latest.get("headline").get("text").stringValue()).isEqualTo("Pages, written together");
        assertThat(latest.get("headline").get("translations").get("de").stringValue())
                .isEqualTo("Seiten, gemeinsam geschrieben");
        assertThat(latest.get("lead").get("text").stringValue()).isEqualTo("Several pages take one text at once.");
        assertThat(herald.get("releases").get(1).has("headline")).isFalse();
        assertThat(herald.get("areas").toString()).isEqualTo("[{\"id\":\"pages\",\"name\":{\"text\":\"Pages\","
                + "\"translations\":{\"de\":\"Seiten\"}}}]");
        final JsonNode pages = latest.get("highlights").get(0);
        assertThat(pages.get("tier").stringValue()).isEqualTo("HIGHLIGHT");
        assertThat(pages.get("area").stringValue()).isEqualTo("pages");
        assertThat(pages.get("wide").booleanValue()).isFalse();
        assertThat(latest.get("highlights").get(1).get("wide").booleanValue()).isTrue();
        assertThat(latest.get("entries").get(0).get("tier").stringValue()).isEqualTo("ENTRY");
        final JsonNode frames = herald.get("releases").get(2).get("highlights").get(0).get("frames");
        assertThat(frames.get("name").stringValue()).isEqualTo("bulk-steps");
        assertThat(frames.get("frames").get(0).get("caption").get("text").stringValue()).isEqualTo("Select the pages");
        assertThat(frames.get("frames").get(1).get("screenshot").get("variants").get(0).get("url").stringValue())
                .startsWith("/api/v1/releases/acme.herald/screenshots/bulk-two.png?v=");
        assertThat(latest.get("entries").get(1).get("audience").toString()).isEqualTo("{\"activities\":[],"
                + "\"documentTypes\":[],\"administrators\":true,\"everyone\":false}");
        assertThat(this.admin.send("GET", "/api/v1/releases/acme.nothing", null).status()).isEqualTo(404);
        JsonNode shellNews = null;
        for (final JsonNode release : this.admin.send("GET", "/api/v1/releases/shell", null).tree().get("releases")) {
            if (SHELL_RELEASE.equals(release.get("version").stringValue())) {
                shellNews = release;
            }
        }
        assertThat(shellNews).as("Parison's news release").isNotNull();
        assertThat(shellNews.get("highlights").get(0).get("illustration").get("url").stringValue())
                .isEqualTo("/api/v1/releases/shell/illustrations/news-shell");
    }

    @Test
    @DisplayName("screenshot files are served by content type, without sniffing, cached by their content hash")
    void servesScreenshots() {
        final JsonNode shot = this.admin.send("GET", "/api/v1/releases/acme.herald", null).tree().get("releases")
                .get(0).get("highlights").get(0).get("screenshot");
        assertThat(shot.get("width").intValue()).isEqualTo(1280);
        assertThat(shot.get("alt").get("text").stringValue()).isEqualTo("Three pages selected");
        final JsonNode dark = shot.get("variants").get(1);
        assertThat(dark.get("theme").stringValue()).isEqualTo("dark");
        assertThat(dark.get("mediaType").stringValue()).isEqualTo("image/png");
        final String url = dark.get("url").stringValue();
        assertThat(url).startsWith("/api/v1/releases/acme.herald/screenshots/bulk.dark.png?v=");
        final HttpTestClient member = this.admin.createUser(this.port, "max" + this.run);

        final HttpResponse<String> file = member.exchange("GET", url, Map.of("Accept", "image/webp,*/*"));

        assertThat(file.statusCode()).isEqualTo(200);
        assertThat(file.headers().firstValue("Content-Type").orElseThrow()).isEqualTo("image/png");
        assertThat(file.headers().firstValue("X-Content-Type-Options").orElseThrow()).isEqualTo("nosniff");
        assertThat(file.headers().firstValue("Cache-Control").orElseThrow())
                .isEqualTo("max-age=31536000, private, immutable");
        final String tag = file.headers().firstValue("ETag").orElseThrow();
        assertThat(member.exchange("GET", url, Map.of("If-None-Match", tag)).statusCode()).isEqualTo(304);
        assertThat(member.exchange("GET", "/api/v1/releases/acme.herald/screenshots/bulk.dark.png", Map.of())
                .headers().firstValue("Cache-Control").orElseThrow()).isEqualTo("no-cache, private");
        assertThat(member.send("GET", "/api/v1/releases/acme.herald/screenshots/bulk.webp", null).status())
                .isEqualTo(404);
        assertThat(member.send("GET", "/api/v1/releases/acme.nothing/screenshots/bulk.png", null).status())
                .isEqualTo(404);
        assertThat(new HttpTestClient(this.port).send("GET", url, null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("clips and their posters are served by content type, in byte ranges, cached by their content hash")
    void servesClips() {
        final JsonNode clip = this.admin.send("GET", "/api/v1/releases/acme.herald", null).tree().get("releases")
                .get(0).get("highlights").get(1).get("clip");
        assertThat(clip.get("name").stringValue()).isEqualTo("draw");
        assertThat(clip.get("width").intValue()).isEqualTo(1280);
        assertThat(clip.get("durationMillis").longValue()).isEqualTo(6000);
        assertThat(clip.get("transcript").get("text").stringValue())
                .isEqualTo("The pen draws three strokes, and each follows it.");
        final JsonNode variant = clip.get("variants").get(0);
        assertThat(variant.get("theme").stringValue()).isEqualTo("light");
        assertThat(variant.get("mediaType").stringValue()).isEqualTo("video/webm");
        assertThat(variant.get("posterType").stringValue()).isEqualTo("image/png");
        assertThat(variant.get("size").intValue()).isGreaterThan(2048);
        assertThat(variant.get("durationMillis").longValue()).isEqualTo(6000);
        final String url = variant.get("url").stringValue();
        assertThat(url).startsWith("/api/v1/releases/acme.herald/clips/draw.webm?v=");
        assertThat(variant.get("poster").stringValue()).startsWith("/api/v1/releases/acme.herald/clips/"
                + "draw.poster.png?v=");
        final HttpTestClient member = this.admin.createUser(this.port, "clara" + this.run);

        final HttpResponse<String> file = member.exchange("GET", url, Map.of("Accept", "video/webm,*/*"));
        final HttpResponse<String> range = member.exchange("GET", url, Map.of("Range", "bytes=0-3"));

        assertThat(file.statusCode()).isEqualTo(200);
        assertThat(file.headers().firstValue("Content-Type").orElseThrow()).isEqualTo("video/webm");
        assertThat(file.headers().firstValue("X-Content-Type-Options").orElseThrow()).isEqualTo("nosniff");
        assertThat(file.headers().firstValue("Accept-Ranges").orElseThrow()).isEqualTo("bytes");
        assertThat(file.headers().firstValue("Cache-Control").orElseThrow())
                .isEqualTo("max-age=31536000, private, immutable");
        assertThat(range.statusCode()).isEqualTo(206);
        assertThat(range.headers().firstValue("Content-Range").orElseThrow()).startsWith("bytes 0-3/");
        assertThat(range.headers().firstValueAsLong("Content-Length").orElseThrow()).isEqualTo(4);
        final String tag = file.headers().firstValue("ETag").orElseThrow();
        assertThat(member.exchange("GET", url, Map.of("If-None-Match", tag)).statusCode()).isEqualTo(304);
        assertThat(member.exchange("GET", variant.get("poster").stringValue(), Map.of()).headers()
                .firstValue("Content-Type").orElseThrow()).isEqualTo("image/png");
        assertThat(member.send("GET", "/api/v1/releases/acme.herald/clips/draw.mp4", null).status())
                .isEqualTo(404);
        assertThat(new HttpTestClient(this.port).send("GET", url, null).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("Parison's own illustrations are served under the owner shell, and modules' there as well")
    void servesIllustrations() {
        final JsonNode shell = this.admin.send("GET", "/api/v1/releases/shell/illustrations/news-shell", null)
                .tree();
        assertThat(shell.get("module").stringValue()).isEqualTo("shell");
        assertThat(shell.get("picture").get("children").get(0).get("attributes").toString())
                .isEqualTo("{\"data-layer\":\"ink\"}");
        assertThat(this.admin.send("GET", "/api/v1/releases/acme.herald/illustrations/herald", null).status())
                .isEqualTo(200);
        assertThat(this.admin.send("GET", "/api/v1/releases/shell/illustrations/missing", null).status())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("administrators see the changes of a restart, open actions until done, and data left to convert")
    void showsAdministratorsWhatChanged() {
        final JsonNode first = this.admin.send("GET", "/api/v1/server/modules", null).tree();
        assertThat(first.get("changes").toString()).contains("{\"owner\":\"acme.herald\",\"name\":{\"text\":"
                + "\"Herald\",\"translations\":{\"de\":\"Herold\"}},\"from\":null,\"to\":\"1.2.0\","
                + "\"kind\":\"INSTALLED\"}");
        final List<String> states = new ArrayList<>();
        first.get("owners").forEach(owner -> states.add(owner.get("owner").stringValue() + " "
                + owner.get("state").stringValue()));
        assertThat(states).startsWith("shell ACTIVE").contains("acme.crier ACTIVE", "acme.herald ACTIVE");
        assertThat(first.get("actions").toString()).contains("\"entry\":{\"id\":\"export-format\"");
        assertThat(first.get("security")).hasSize(1);
        // A text without a translation is named by the text itself and the languages it lacks, not by ids.
        assertThat(this.owner(first, "acme.herald").get("untranslated").get(0).toString()).isEqualTo("{\"text\":"
                + "{\"text\":\"Sketches draw faster\",\"translations\":{}},\"languages\":[\"de\"]}");
        assertThat(first.get("security").get(0).get("entry").get("id").stringValue()).isEqualTo("private-pages");
        assertThat(first.get("security").get(0).get("version").stringValue()).isEqualTo("1.2.0");

        this.jdbc.update("update release_owner set version = '1.1.0', data_versions = '{\"page\":1,\"sketch\":2}' "
                + "where owner = 'acme.herald'");
        this.jdbc.update("update release_owner set version = '3.0.0' where owner = 'acme.crier'");
        this.jdbc.update("insert into release_owner (owner, version, since, previous_version, data_versions, "
                + "previous_data_versions, seen_at) select 'acme.gone', '0.5.0', since, null, '{}', null, seen_at "
                + "from release_owner where owner = 'shell'");
        this.versions.record();
        final String project = this.project("Converted", "acme.herald");
        final String document = this.admin.send("POST", project + "/documents", HttpTestClient.json(Map.of(
                "module", "acme.herald", "type", "sketch", "name", "Old"))).location();
        this.jdbc.update("update document set data_version = 1 where id = ?",
                UUID.fromString(document.substring(document.lastIndexOf('/') + 1)));

        final JsonNode after = this.admin.send("GET", "/api/v1/server/modules", null).tree();

        final List<String> changes = new ArrayList<>();
        after.get("changes").forEach(change -> changes.add(change.get("owner").stringValue() + " "
                + change.get("kind").stringValue() + " " + text(change.get("from")) + " "
                + text(change.get("to"))));
        assertThat(changes).containsExactly("acme.crier DOWNGRADED 3.0.0 2.0.1", "acme.herald UPDATED 1.1.0 1.2.0",
                "acme.gone REMOVED 0.5.0 ");
        assertThat(after.get("dataNotes").toString()).isEqualTo("[{\"owner\":\"acme.herald\",\"ownerName\":"
                + "{\"text\":\"Herald\",\"translations\":{\"de\":\"Herold\"}},\"documentType\":\"page\","
                + "\"documentTypeName\":{\"text\":\"Page\",\"translations\":{}},\"previousDataVersion\":1,"
                + "\"dataVersion\":2,\"documentsToUpgrade\":0},{\"owner\":\"acme.herald\",\"ownerName\":{\"text\":"
                + "\"Herald\",\"translations\":{\"de\":\"Herold\"}},\"documentType\":\"sketch\",\"documentTypeName\":"
                + "null,\"previousDataVersion\":null,\"dataVersion\":2,\"documentsToUpgrade\":1}]");
        final JsonNode herald = this.owner(after, "acme.herald");
        assertThat(herald.get("previous").stringValue()).isEqualTo("1.1.0");
        assertThat(this.owner(after, "acme.gone").get("state").stringValue()).isEqualTo("REMOVED");

        final String action = "/api/v1/server/modules/actions/acme.herald/1.2.0/export-format";
        final HttpTestClient member = this.admin.createUser(this.port, "mo" + this.run);
        assertThat(member.send("GET", "/api/v1/server/modules", null).status()).isEqualTo(403);
        assertThat(member.send("PUT", action, null).status()).isEqualTo(403);
        assertThat(this.admin.send("PUT", "/api/v1/server/modules/actions/acme.herald/1.2.0/everyone-fix", null)
                .status()).as("not an entry needing action").isEqualTo(404);
        assertThat(this.admin.send("PUT", "/api/v1/server/modules/actions/acme.herald/9.9.9/export-format", null)
                .status()).isEqualTo(404);
        assertThat(this.admin.send("PUT", action, null).status()).isEqualTo(204);
        assertThat(this.admin.send("PUT", action, null).status()).isEqualTo(204);
        final JsonNode done = this.admin.send("GET", "/api/v1/server/modules", null).tree().get("actions");
        final JsonNode marked = done.get(done.size() - 1);
        assertThat(marked.get("entry").get("id").stringValue()).isEqualTo("export-format");
        assertThat(marked.get("done").get("by").get("username").stringValue()).isEqualTo("admin");
        assertThat(done.get(0).get("entry").get("id").stringValue()).isEqualTo("shell-admin");
        assertThat(done.get(0).get("done").isNull()).isTrue();

        // An owner missing at the start before and back in the same version counts as installed again.
        this.jdbc.update("update release_owner set seen_at = seen_at - interval '1' day where owner = 'acme.crier'");
        this.versions.record();
        final List<String> again = new ArrayList<>();
        this.admin.send("GET", "/api/v1/server/modules", null).tree().get("changes").forEach(change -> again.add(
                change.get("owner").stringValue() + " " + change.get("kind").stringValue()));
        assertThat(again).contains("acme.crier INSTALLED");
    }

    @Test
    @DisplayName("an action of a release older than the first version this server ran is never listed as open")
    void listsOnlyActionsThisServerTakes() {
        try {
            this.jdbc.update("update release_owner set first_version = '9.0.0' where owner = 'acme.herald'");
            assertThat(this.admin.send("GET", "/api/v1/server/modules", null).tree().get("actions").toString())
                    .doesNotContain("export-format");
        } finally {
            this.jdbc.update("update release_owner set first_version = version where owner = 'acme.herald'");
        }
        assertThat(this.admin.send("GET", "/api/v1/server/modules", null).tree().get("actions").toString())
                .contains("export-format");
    }

    /**
     * Returns one owner of the administrators' view.
     *
     * @param view the view
     * @param id   the owner id
     * @return the owner
     */
    @NotNull
    private JsonNode owner(@NotNull final JsonNode view, @NotNull final String id) {
        for (final JsonNode owner : view.get("owners")) {
            if (owner.get("owner").stringValue().equals(id)) {
                return owner;
            }
        }
        throw new AssertionError("No owner " + id + " in " + view);
    }

    /**
     * Reads a text that may be null.
     *
     * @param node the node
     * @return its text, or an empty text for null
     */
    @NotNull
    private static String text(@NotNull final JsonNode node) {
        return node.isNull() ? "" : node.stringValue();
    }

    /**
     * Lists news entries as {@code <owner>:<entry id>}.
     *
     * @param entries the news entries
     * @return the ids in order
     */
    @NotNull
    private static List<String> ids(@NotNull final JsonNode entries) {
        final List<String> ids = new ArrayList<>();
        entries.forEach(entry -> ids.add(entry.get("owner").stringValue() + ":" + entry.get("entry").get("id")
                .stringValue()));
        return ids;
    }

    /**
     * Returns where "Show me" of one item of the news leads.
     *
     * @param items the highlights or entries of the news
     * @param id    the owner and the entry id, as {@link #ids(JsonNode)} names them
     * @return the target as JSON
     */
    @NotNull
    private static String opens(@NotNull final JsonNode items, @NotNull final String id) {
        for (final JsonNode item : items) {
            if ((item.get("owner").stringValue() + ":" + item.get("entry").get("id").stringValue()).equals(id)) {
                return item.get("entry").get("opens").toString();
            }
        }
        throw new AssertionError("The news has no " + id + ": " + items);
    }

    /**
     * Creates a project with modules turned on.
     *
     * @param name    the project name before the run number
     * @param modules the module ids to turn on
     * @return the project's path
     */
    @NotNull
    private String project(@NotNull final String name, @NotNull final String... modules) {
        final String project = this.admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                name + " " + this.run))).location();
        for (final String module : modules) {
            assertThat(this.admin.send("PUT", project + "/modules/" + module, null).status()).isEqualTo(200);
        }
        return project;
    }

    /**
     * Creates an account and adds it to a project.
     *
     * @param project the project's path
     * @param name    the login name before the run number
     * @param role    the role in the project
     * @return a browser logged in as the account
     */
    @NotNull
    private HttpTestClient member(@NotNull final String project, @NotNull final String name,
                                  @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, name + this.run);
        assertThat(this.admin.send("PUT", project + "/members/" + name + this.run, HttpTestClient.json(Map.of(
                "role", role))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Records that a person heard an owner up to a version, standing for what they heard before an update.
     *
     * @param name    the login name before the run number
     * @param owner   the owner
     * @param version the version
     */
    private void hear(@NotNull final String name, @NotNull final String owner, @NotNull final String version) {
        final String username = name + this.run;
        this.jdbc.update("delete from release_seen where owner = ? and user_id = (select id from app_user where "
                + "username = ?)", owner, username);
        this.jdbc.update("insert into release_seen (user_id, owner, version, seen_at) select id, ?, ?, "
                + "current_timestamp from app_user where username = ?", owner, version, username);
    }

    /**
     * Returns the body that marks the news of a project heard: its owners up to the running versions.
     *
     * @param project    the project's address
     * @param news       the news as the person read it
     * @param highlights whether only the page's highlights were heard
     * @return the body
     */
    @NotNull
    private String heard(@NotNull final String project, @NotNull final JsonNode news, final boolean highlights) {
        final StringBuilder owners = new StringBuilder();
        news.get("owners").forEach(owner -> owners.append(owners.isEmpty() ? "" : ",").append("{\"owner\":\"")
                .append(owner.get("owner").stringValue()).append("\",\"version\":\"")
                .append(owner.get("upTo").stringValue()).append("\"}"));
        return "{\"project\":\"" + id(project) + "\",\"owners\":[" + owners + "],\"highlights\":" + highlights
                + "}";
    }

    /**
     * Returns the id at the end of a project's address.
     *
     * @param project the address
     * @return the id
     */
    @NotNull
    private static String id(@NotNull final String project) {
        return project.substring(project.lastIndexOf('/') + 1);
    }

    /**
     * Reads from an owner's changelog in a project whether one entry concerns the person.
     *
     * @param project the project's path
     * @param entry   the entry as {@code owner:id}
     * @param person  the person's browser
     * @return the entry's {@code concernsYou}
     */
    private boolean concernsYou(@NotNull final String project,
                                @NotNull final String entry,
                                @NotNull final HttpTestClient person) {
        final String owner = entry.substring(0, entry.indexOf(':'));
        final String name = entry.substring(entry.indexOf(':') + 1);
        final JsonNode changelog = person.send("GET", "/api/v1/releases/" + owner + "?project=" + id(project), null)
                .tree();
        for (final JsonNode release : changelog.get("releases")) {
            for (final String part : List.of("highlights", "entries")) {
                for (final JsonNode item : release.get(part)) {
                    if (item.get("id").stringValue().equals(name)) {
                        return item.get("concernsYou").booleanValue();
                    }
                }
            }
        }
        throw new AssertionError("The changelog of " + owner + " has no entry " + name);
    }

    /**
     * Returns what a person heard, by owner.
     *
     * @param name the login name before the run number
     * @return the versions by owner
     */
    @NotNull
    private Map<String, String> seen(@NotNull final String name) {
        final Map<String, String> seen = new LinkedHashMap<>();
        this.jdbc.query("select owner, version from release_seen where user_id = (select id from app_user where "
                + "username = ?)", result -> {
                    seen.put(result.getString("owner"), result.getString("version"));
                }, name + this.run);
        return seen;
    }

    /**
     * Declares Parison's releases for the tests: one highlight for everyone and one entry for administrators, with
     * an illustration from the test class path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class ShellNews {

        /**
         * Creates the configuration.
         */
        ShellNews() {
        }

        /**
         * Returns the test declaration in place of Parison's own.
         *
         * @return the declaration
         */
        @Bean
        @Primary
        @NotNull
        ShellReleases shellNews() {
            return spec -> {
                spec.illustration("news-shell");
                final ReleaseSpec news = spec.release(SHELL_RELEASE)
                        .highlight("shell-news").title("Sign in with your company account")
                        .title("de", "Mit dem Firmenkonto anmelden").title("ja", "会社のアカウントでサインイン")
                        .text("Administrators connect a sign-in provider under Server.")
                        .text("de", "Administratoren verbinden einen Anbieter unter Server.")
                        .text("ja", "サーバー管理者がサーバーでプロバイダーを接続します。")
                        .illustration("news-shell").forEveryone().opens(ParisonPlace.ACCOUNT).and();
                // The entry to act on belongs to the running version, the only one this server ever ran.
                final ReleaseSpec running = SHELL.equals(SHELL_RELEASE) ? news : spec.release(SHELL);
                running.entry(ChangeKind.ACTION_NEEDED, "shell-admin").text("Set the public address.")
                        .forAdministrators().opens(ParisonPlace.SERVER_SETTINGS);
            };
        }

        /**
         * Returns the clock under the server's, which a test steps back as time synchronization does.
         *
         * @return the clock
         */
        @Bean
        @NotNull
        SteppingClock steppingClock() {
            return new SteppingClock();
        }

        /**
         * Returns the server's clock over the stepping clock, made as the server makes its own.
         *
         * @param stepping the clock under it
         * @return the clock
         */
        @Bean
        @Primary
        @NotNull
        Clock serverClock(@NotNull final SteppingClock stepping) {
            return new ForwardClock(stepping);
        }
    }
}
