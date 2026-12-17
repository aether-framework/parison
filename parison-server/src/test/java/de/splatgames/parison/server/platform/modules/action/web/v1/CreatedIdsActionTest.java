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

package de.splatgames.parison.server.platform.modules.action.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.StableIds;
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

/**
 * Tests, through the real HTTP path of the actions, that a document a module's action creates gets a stable id and is
 * then a character of the project for the schedule actions, and that a failed reading action does not show a bare id
 * nor claims to have kept anything unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:createdids;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class CreatedIdsActionTest {

    /**
     * The port the server listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The project's owner, signed in.
     */
    private HttpTestClient owner;

    /**
     * The project's path, {@code /api/v1/projects/<id>}.
     */
    private String project;

    /**
     * Creates a project with the Characters module and the modules it needs.
     */
    @BeforeEach
    void createProject() {
        final String name = "ida" + UUID.randomUUID().toString().substring(0, 6);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Sonnenbach"))).location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
        }
    }

    /**
     * A character made by "New character" can be simulated and explained.
     */
    @Test
    @DisplayName("a character made with character_create has a stable id and its day can be simulated and explained")
    void createdCharacterHasItsDay() {
        final String id = this.run("character_create", Map.of("name", "Mira")).get("output").get("id").stringValue();

        assertThat(StableIds.isValid(id)).as(id).isTrue();
        final HttpTestClient.Answer simulated = this.call("simulate", Map.of("day", 1, "flags", Map.of(),
                "variables", Map.of(), "inputs", Map.of(), "characters", List.of(id)));
        assertThat(simulated.status()).as(simulated.body()).isEqualTo(200);
        final HttpTestClient.Answer explained = this.call("explain", Map.of("character", id, "day", 1, "flags",
                Map.of(), "variables", Map.of(), "inputs", Map.of(), "language", "en"));
        assertThat(explained.status()).as(explained.body()).isEqualTo(200);
    }

    /**
     * A rig made by "Make a rig" gets a stable id.
     */
    @Test
    @DisplayName("a rig made with rig_create has a stable id")
    void createdRigHasStableId() {
        final String id = this.run("rig_create", Map.of("name", "Humanoid")).get("output").get("id").stringValue();

        assertThat(StableIds.isValid(id)).as(id).isTrue();
        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/" + id, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
    }

    /**
     * A reading action that fails names no id and does not claim that it kept something unchanged.
     */
    @Test
    @DisplayName("a failed day preview says readably that the character is gone and never says Nothing was changed")
    void failedReadingIsReadable() {
        final String unknown = StableIds.next();
        final HttpTestClient.Answer simulated = this.call("simulate", Map.of("day", 1, "flags", Map.of(),
                "variables", Map.of(), "inputs", Map.of(), "characters", List.of(unknown)));

        assertThat(simulated.status()).as(simulated.body()).isEqualTo(422);
        assertThat(simulated.body()).doesNotContain(unknown).doesNotContain("Nothing was changed")
                .contains("not in this project");
    }

    /**
     * A writing action that fails still says that nothing was changed.
     */
    @Test
    @DisplayName("a failed writing action still says Nothing was changed")
    void failedWritingKeepsItsSentence() {
        final HttpTestClient.Answer refused = this.call("character_create", Map.of("name", "  "));

        assertThat(refused.status()).as(refused.body()).isGreaterThanOrEqualTo(400);
        assertThat(refused.body()).contains("Nothing was changed");
    }

    /**
     * Runs an action and expects it to succeed.
     *
     * @param action the action name
     * @param input  the input
     * @return the answer's body
     */
    @NotNull
    private JsonNode run(@NotNull final String action,
                         @NotNull final Map<String, Object> input) {
        final HttpTestClient.Answer answer = this.call(action, input);
        assertThat(answer.status()).as(action + ": " + answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Calls an action of the Characters module.
     *
     * @param action the action name
     * @param input  the input
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer call(@NotNull final String action,
                                       @NotNull final Map<String, Object> input) {
        return this.owner.send("POST", this.project + "/modules/core.npc/actions/" + action,
                HttpTestClient.json(Map.of("version", 1, "input", input)));
    }
}
