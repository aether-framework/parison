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

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that the cast's "New character" and "New archetype" make their document through the real path: the browser's
 * call of the Characters module's creation action over HTTP, the action runner, the document service and every write
 * rule of the type, stored in H2. A creation has no stored export key to keep, so the key guard lets it pass; a later
 * save that drops the key is still refused, so the guard keeps what a stored document holds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:charactercreation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class CharacterCreationActionTest {

    /**
     * The port the server listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The project's owner, signed in, who is no administrator.
     */
    private HttpTestClient owner;

    /**
     * The project's path, {@code /api/v1/projects/<id>}.
     */
    private String project;

    /**
     * Creates a project with the Characters module and the modules it needs, owned by a new person.
     */
    @BeforeEach
    void createProject() {
        final String name = "jonas" + UUID.randomUUID().toString().substring(0, 6);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Sonnenbach"))).location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
        }
    }

    /**
     * The first character of a project is made under a key from its name, and is stored with it.
     */
    @Test
    @DisplayName("New character makes Mira, stored with the key mira, in a project with no other character")
    void newCharacter() {
        final JsonNode output = this.create(this.owner, "Mira", false, null);

        assertThat(output.get("key").stringValue()).isEqualTo("mira");
        final JsonNode stored = this.read(this.owner, output.get("id").stringValue());
        assertThat(stored.get("summary").get("type").stringValue()).isEqualTo("character");
        assertThat(stored.get("summary").get("name").stringValue()).isEqualTo("Mira");
        assertThat(stored.get("content").get("key").stringValue()).isEqualTo("mira");
    }

    /**
     * An archetype is made the same way, and a character can be built on it at once.
     */
    @Test
    @DisplayName("New archetype makes Villager, and a character built on it is made too")
    void newArchetype() {
        final JsonNode villager = this.create(this.owner, "Villager", true, null);
        assertThat(villager.get("key").stringValue()).isEqualTo("villager");
        final JsonNode stored = this.read(this.owner, villager.get("id").stringValue());
        assertThat(stored.get("summary").get("type").stringValue()).isEqualTo("archetype");

        final JsonNode mira = this.create(this.owner, "Mira", false, villager.get("id").stringValue());
        assertThat(this.read(this.owner, mira.get("id").stringValue()).get("content").get("inherits").get("archetype")
                .get("document").stringValue()).isEqualTo(villager.get("id").stringValue());
    }

    /**
     * Every creation in a row succeeds, each under its own key, the archetypes' keys included.
     */
    @Test
    @DisplayName("three characters and an archetype named Mira each get a key of their own")
    void keysStayDistinct() {
        final List<String> keys = List.of(this.create(this.owner, "Mira", false, null),
                        this.create(this.owner, "Mira", false, null), this.create(this.owner, "Mira", true, null),
                        this.create(this.owner, "Mira", false, null)).stream()
                .map(output -> output.get("key").stringValue()).toList();

        assertThat(keys).doesNotHaveDuplicates().startsWith("mira");
    }

    /**
     * A person the owner made an editor creates characters too.
     */
    @Test
    @DisplayName("an editor of the project, not its owner, makes a character")
    void editorCreates() {
        final String name = "lena" + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient lena = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        final HttpTestClient.Answer added = this.owner.send("PUT", this.project + "/members/" + name,
                HttpTestClient.json(Map.of("role", "EDITOR")));
        assertThat(added.status()).as(added.body()).isLessThan(300);

        final JsonNode output = this.create(lena, "Bruno", false, null);

        assertThat(this.read(lena, output.get("id").stringValue()).get("content").get("key").stringValue())
                .isEqualTo("bruno");
    }

    /**
     * The creation does not open the key guard: a save that drops the stored key is refused and changes nothing.
     */
    @Test
    @DisplayName("after the creation, a save that drops the stored key is still refused and the key stays")
    void storedKeyStaysGuarded() {
        final String id = this.create(this.owner, "Mira", false, null).get("id").stringValue();
        final JsonNode stored = this.read(this.owner, id);
        final ObjectNode content = ((ObjectNode) stored.get("content")).deepCopy();
        content.put("key", "mara");

        final HttpTestClient.Answer saved = this.owner.send("PUT", this.project + "/documents/" + id + "/content",
                HttpTestClient.json(Map.of("dataVersion", stored.get("summary").get("dataVersion").intValue(),
                        "content", content, "version", stored.get("summary").get("version").longValue())));

        assertThat(saved.status()).as(saved.body()).isEqualTo(409);
        assertThat(saved.body()).contains("mira").contains("Nothing was changed");
        assertThat(this.read(this.owner, id).get("content").get("key").stringValue()).isEqualTo("mira");
    }

    /**
     * Runs the cast's creation action as the browser does.
     *
     * @param person    the signed-in person
     * @param name      the typed name
     * @param archetype whether an archetype is made
     * @param inherits  the archetype to build on, or {@code null}
     * @return the action's output
     */
    @NotNull
    private JsonNode create(@NotNull final HttpTestClient person,
                            @NotNull final String name,
                            final boolean archetype,
                            @Nullable final String inherits) {
        final Map<String, Object> input = new HashMap<>();
        input.put("name", name);
        if (archetype) {
            input.put("archetype", true);
        }
        if (inherits != null) {
            input.put("inherits", inherits);
        }
        final HttpTestClient.Answer answer = person.send("POST", this.project + "/modules/core.npc/actions/"
                + "character_create", HttpTestClient.json(Map.of("version", 1, "input", input)));
        assertThat(answer.status()).as(name + ": " + answer.body()).isEqualTo(200);
        return answer.tree().get("output");
    }

    /**
     * Reads a document with its summary and content.
     *
     * @param person the signed-in person
     * @param id     the document id
     * @return the answer's body
     */
    @NotNull
    private JsonNode read(@NotNull final HttpTestClient person, @NotNull final String id) {
        final HttpTestClient.Answer read = person.send("GET", this.project + "/documents/" + id, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree();
    }
}
