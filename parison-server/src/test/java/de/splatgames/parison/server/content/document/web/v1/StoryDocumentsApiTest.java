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

package de.splatgames.parison.server.content.document.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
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
 * Tests that the built Story module is enabled in a project, and that its documents are created, saved and read through
 * the server without losing a field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:storydocuments;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class StoryDocumentsApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project under test.
     */
    private HttpTestClient owner;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * Creates a project with the Story module and the modules it needs.
     */
    @BeforeEach
    void createProject() {
        this.owner = new HttpTestClient(this.port).loginAsAdministrator()
                .createUser(this.port, "olga" + UUID.randomUUID().toString().substring(0, 6));
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Tale")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc", "core.story")) {
            final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
        }
    }

    @Test
    @DisplayName("a story, a point and an arc are created, saved and read back with every field, known or not")
    void savesAndReads() {
        for (final Map.Entry<String, String> type : Map.of("story", "logline", "point", "summary", "arc", "want")
                .entrySet()) {
            final String path = this.project + "/documents/" + this.create(type.getKey());
            final JsonNode document = this.owner.send("GET", path, null).tree();
            final ObjectNode content = (ObjectNode) document.get("content").deepCopy();
            content.put(type.getValue(), "A dragon\nreturns.").putObject("later").put("by", "a newer module");
            final HttpTestClient.Answer saved = this.owner.send("PUT", path + "/content", HttpTestClient.json(Map.of(
                    "dataVersion", document.get("summary").get("dataVersion").intValue(), "content", content,
                    "version", document.get("summary").get("version").longValue())));
            assertThat(saved.status()).as(type.getKey() + ": " + saved.body()).isEqualTo(200);
            assertThat(this.owner.send("GET", path, null).tree().get("content")).isEqualTo(content);
        }
    }

    /**
     * Creates a document of the Story module.
     *
     * @param type the type
     * @return the id
     */
    @NotNull
    private String create(@NotNull final String type) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.story", "type", type, "name", "My " + type)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }
}
