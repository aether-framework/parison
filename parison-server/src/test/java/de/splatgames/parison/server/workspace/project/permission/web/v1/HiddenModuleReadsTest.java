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
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A member whose module rule is NONE learns nothing about the module's documents through the project's "changes
 * since" list or the document preferences endpoint: both answer as if the documents did not exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class HiddenModuleReadsTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * The member whose translation access is NONE.
     */
    private HttpTestClient aiko;

    /**
     * The project's address.
     */
    private String project;

    /**
     * The translation table's address.
     */
    private String table;

    /**
     * Creates the project, the hidden document and the narrowed member, then saves the document as the owner.
     */
    @BeforeEach
    void setUp() {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Harbor")))
                .location();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
        this.table = this.owner.send("POST", this.project + "/documents", HttpTestClient.json(Map.of(
                "module", "core.translation", "type", "table", "name", "Secret table"))).location();
        this.aiko = admin.createUser(this.port, "aiko" + run);
        assertThat(this.owner.send("PUT", this.project + "/members/aiko" + run,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/rules/members/aiko" + run + "/modules/core.translation",
                HttpTestClient.json(Map.of("access", "NONE"))).status()).isEqualTo(204);
        this.save(this.owner, this.table);
    }

    /**
     * The changes-since counts list a document of a module the member may not see at all.
     */
    @Test
    @DisplayName("the changes since a visit leave out documents of a module the member may not see")
    void changesHideHiddenModule() {
        assertThat(this.aiko.send("GET", this.table + "?open=false", null).status())
                .as("the member indeed cannot read the document").isEqualTo(404);

        final HttpTestClient.Answer answer = this.aiko.send("GET", this.project
                + "/changes?since=2000-01-01T00:00:00Z", null);

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.tree().get("entries").size()).as(answer.body()).isZero();
    }

    /**
     * The document preferences answer 200 for a document of a hidden module, which tells it exists.
     */
    @Test
    @DisplayName("document preferences of a document in a hidden module answer as for a missing document")
    void preferencesHideHiddenModule() {
        final String id = this.table.substring(this.table.lastIndexOf('/') + 1);
        final int missing = this.aiko.send("GET", this.project + "/documents/" + UUID.randomUUID()
                + "/preferences", null).status();

        final int hidden = this.aiko.send("GET", this.project + "/documents/" + id + "/preferences", null).status();

        assertThat(missing).isEqualTo(404);
        assertThat(hidden).isEqualTo(missing);
        final String patch = HttpTestClient.json(Map.of("column", "fr"));
        assertThat(this.aiko.send("PATCH", this.project + "/documents/" + id + "/preferences/shell", patch,
                Map.of("Parison-Module", "shell")).status())
                .as("a hidden document's preferences cannot be written either").isEqualTo(404);
        assertThat(this.owner.send("GET", this.project + "/documents/" + id + "/preferences", null).status())
                .as("the owner, who sees the module, reads them").isEqualTo(200);
    }

    /**
     * Saves a small change to a document.
     *
     * @param client   who saves
     * @param document the document's address
     */
    private void save(@NotNull final HttpTestClient client, @NotNull final String document) {
        final HttpTestClient.Answer read = client.send("GET", document + "?open=false", null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        final JsonNode tree = read.tree();
        final ObjectNode content = (ObjectNode) tree.get("content");
        content.putObject("extra").put("title", "Fire");
        final HttpTestClient.Answer saved = client.send("PUT", document + "/content", "{\"content\":" + content
                + ",\"dataVersion\":" + tree.get("summary").get("dataVersion").intValue() + ",\"version\":"
                + tree.get("summary").get("version").longValue() + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }
}
