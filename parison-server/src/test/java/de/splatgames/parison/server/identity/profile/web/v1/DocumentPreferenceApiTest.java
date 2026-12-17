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

package de.splatgames.parison.server.identity.profile.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

/**
 * Checks over real HTTP a person's preferences of one document: kept per person and document, apart from the
 * project's, owned by their namespace, limited to 16 KiB, and only for those who see the document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DocumentPreferenceApiTest {

    /**
     * The directory with the jars of the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Numbers the projects and people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The fixture module's header for preference writes.
     */
    private static final Map<String, String> AS_FIXTURE = Map.of("Parison-Module", ContributorFixture.ID);

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the test project.
     */
    private HttpTestClient owner;

    /**
     * A viewer of the test project.
     */
    private HttpTestClient viewer;

    /**
     * Someone who is no member.
     */
    private HttpTestClient stranger;

    /**
     * A name part unique to the test.
     */
    private String suffix;

    /**
     * The path of the test project.
     */
    private String project;

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = admin.createUser(this.port, "own" + this.suffix);
        this.viewer = admin.createUser(this.port, "vie" + this.suffix);
        this.stranger = admin.createUser(this.port, "str" + this.suffix);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Views " + this.suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/vie" + this.suffix, HttpTestClient.json(
                Map.of("role", "VIEWER"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a viewer keeps preferences per document, apart from other documents, people and the project")
    void keepsPerPersonAndDocument() {
        final String harbor = this.sheet("Harbor", null);
        final String market = this.sheet("Market", null);

        final HttpTestClient.Answer changed = this.viewer.send("PATCH", harbor + "/preferences/"
                + ContributorFixture.ID, "{\"view\":{\"hidden\":[\"npcs\"]}}", AS_FIXTURE);

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.tree().toString()).isEqualTo("{\"view\":{\"hidden\":[\"npcs\"]}}");
        assertThat(this.viewer.send("GET", harbor + "/preferences", null).tree().get("namespaces").toString())
                .isEqualTo("{\"" + ContributorFixture.ID + "\":{\"view\":{\"hidden\":[\"npcs\"]}}}");
        assertThat(this.viewer.send("GET", market + "/preferences", null).tree().get("namespaces").toString())
                .isEqualTo("{}");
        assertThat(this.owner.send("GET", harbor + "/preferences", null).tree().get("namespaces").toString())
                .isEqualTo("{}");
        assertThat(this.viewer.send("GET", this.project + "/me/profile", null).tree().get("preferences")
                .toString()).isEqualTo("{}");

        this.viewer.send("PATCH", harbor + "/preferences/" + ContributorFixture.ID, "{\"view\":null}", AS_FIXTURE);
        assertThat(this.viewer.send("GET", harbor + "/preferences", null).tree().get("namespaces").toString())
                .isEqualTo("{}");
    }

    @Test
    @DisplayName("a module writes only its own namespace, and a namespace of a document holds at most 16 KiB")
    void ownsNamespacesAndLimits() {
        final String harbor = this.sheet("Harbor", null);

        assertThat(this.viewer.send("PATCH", harbor + "/preferences/" + ContributorFixture.ID, "{\"a\":1}")
                .status()).isEqualTo(403);
        assertThat(this.viewer.send("PATCH", harbor + "/preferences/acme.other", "{\"a\":1}", AS_FIXTURE)
                .status()).isEqualTo(403);
        assertThat(this.viewer.send("PATCH", harbor + "/preferences/" + ContributorFixture.ID, "[1]", AS_FIXTURE)
                .status()).isEqualTo(422);
        final HttpTestClient.Answer large = this.viewer.send("PATCH", harbor + "/preferences/"
                + ContributorFixture.ID, "{\"a\":\"" + "x".repeat(16 * 1024) + "\"}", AS_FIXTURE);
        assertThat(large.status()).isEqualTo(413);
        assertThat(this.viewer.send("GET", harbor + "/preferences", null).tree().get("namespaces").toString())
                .isEqualTo("{}");
    }

    @Test
    @DisplayName("strangers, documents in a hidden folder and documents of another project read as missing")
    void needsSightOfTheDocument() {
        final String harbor = this.sheet("Harbor", null);
        final String secret = this.folder("Secret");
        final String hidden = this.sheet("Plans", secret);
        this.restrictView(secret);

        assertThat(this.stranger.send("GET", harbor + "/preferences", null).status()).isEqualTo(404);
        assertThat(this.stranger.send("PATCH", harbor + "/preferences/" + ContributorFixture.ID, "{\"a\":1}",
                AS_FIXTURE).status()).isEqualTo(404);
        assertThat(this.viewer.send("GET", hidden + "/preferences", null).status()).isEqualTo(404);
        assertThat(this.viewer.send("PATCH", hidden + "/preferences/" + ContributorFixture.ID, "{\"a\":1}",
                AS_FIXTURE).status()).isEqualTo(404);
        assertThat(this.viewer.send("GET", this.project + "/documents/" + UUID.randomUUID() + "/preferences", null)
                .status()).isEqualTo(404);
        assertThat(this.owner.send("PATCH", hidden + "/preferences/" + ContributorFixture.ID, "{\"a\":1}",
                AS_FIXTURE).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("changes of a document's preferences merge deep, so two devices changing different settings keep both")
    void mergesDeep() {
        final String harbor = this.sheet("Harbor", null);
        final String path = harbor + "/preferences/" + ContributorFixture.ID;

        this.viewer.send("PATCH", path, "{\"view\":{\"visible\":{\"lights\":false},\"comments\":true}}", AS_FIXTURE);
        final HttpTestClient.Answer second = this.viewer.send("PATCH", path,
                "{\"view\":{\"visible\":{\"forage\":false}}}", AS_FIXTURE);

        assertThat(second.status()).as(second.body()).isEqualTo(200);
        assertThat(second.tree().toString())
                .isEqualTo("{\"view\":{\"visible\":{\"lights\":false,\"forage\":false},\"comments\":true}}");
        assertThat(this.viewer.send("PATCH", path, "{\"view\":{\"visible\":{\"lights\":null}}}", AS_FIXTURE).tree()
                .toString()).isEqualTo("{\"view\":{\"visible\":{\"forage\":false},\"comments\":true}}");
    }

    @Test
    @DisplayName("a change sent late never undoes a newer change of the same setting, and still sets the others")
    void lateChangesLoseToNewerOnes() {
        final String harbor = this.sheet("Harbor", null);
        final String path = harbor + "/preferences/" + ContributorFixture.ID;
        this.viewer.send("PATCH", path, "{\"view\":{\"visible\":{\"npcs\":true}}}", AS_FIXTURE);

        final Map<String, String> late = Map.of("Parison-Module", ContributorFixture.ID, "Parison-Change-Age",
                "60000");
        final HttpTestClient.Answer replayed = this.viewer.send("PATCH", path,
                "{\"view\":{\"visible\":{\"npcs\":false,\"lights\":false}}}", late);

        assertThat(replayed.status()).as(replayed.body()).isEqualTo(200);
        assertThat(replayed.tree().toString()).isEqualTo("{\"view\":{\"visible\":{\"npcs\":true,\"lights\":false}}}");
        assertThat(this.viewer.send("PATCH", path, "{\"view\":{\"visible\":{\"npcs\":false}}}", AS_FIXTURE).tree()
                .toString()).isEqualTo("{\"view\":{\"visible\":{\"npcs\":false,\"lights\":false}}}");
        assertThat(this.viewer.send("PATCH", path, "{\"a\":1}", Map.of("Parison-Module", ContributorFixture.ID,
                "Parison-Change-Age", "-5")).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a document's preferences go to the trash with it and come back with the undo")
    void trashAndUndo() {
        final String art = this.folder("Art");
        final String harbor = this.sheet("Harbor", art);
        assertThat(this.viewer.send("PATCH", harbor + "/preferences/" + ContributorFixture.ID,
                "{\"view\":{\"hidden\":[\"npcs\"]}}", AS_FIXTURE).status()).isEqualTo(200);

        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + art
                + "?mode=EVERYTHING&version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.viewer.send("GET", harbor + "/preferences", null).status()).isEqualTo(404);
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/" + deleted.tree().get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);

        assertThat(this.viewer.send("GET", harbor + "/preferences", null).tree().get("namespaces").toString())
                .isEqualTo("{\"" + ContributorFixture.ID + "\":{\"view\":{\"hidden\":[\"npcs\"]}}}");
    }

    @Test
    @DisplayName("a document keeps preferences only of the shell and of modules turned on in the project")
    void onlyModulesOfTheProject() {
        final String harbor = this.sheet("Harbor", null);

        final HttpTestClient.Answer foreign = this.viewer.send("PATCH", harbor + "/preferences/zz.not.installed",
                "{\"a\":1}", Map.of("Parison-Module", "zz.not.installed"));
        assertThat(foreign.status()).as(foreign.body()).isEqualTo(409);
        assertThat(this.viewer.send("PATCH", harbor + "/preferences/shell", "{\"a\":1}",
                Map.of("Parison-Module", "shell")).status()).isEqualTo(200);
        assertThat(this.viewer.send("GET", harbor + "/preferences", null).tree().get("namespaces").toString())
                .isEqualTo("{\"shell\":{\"a\":1}}");
    }

    /**
     * Creates a sheet of the fixture module.
     *
     * @param name   its name
     * @param folder the folder's id, or {@code null} for the top
     * @return its path
     */
    @NotNull
    private String sheet(@NotNull final String name, @Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "sheet");
        body.put("name", name);
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Creates a folder.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private String folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Restricts who sees a folder to the project's owners and administrators.
     *
     * @param folder the folder's id
     */
    private void restrictView(@NotNull final String folder) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("view", Map.of("restricted", true, "people", List.of()));
        body.put("change", null);
        body.put("version", version);
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }
}
