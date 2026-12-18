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

package de.splatgames.parison.server.content.document.following;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A running server with the module of {@link StageFixture}, a project of two people, and what the tests of owned texts
 * do with scenes: save their steps, write their texts, and compare the translation table with the stored scene.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(StageServer.Beans.class)
abstract class StageServer {

    /**
     * How long the background work may take.
     */
    @NotNull
    private static final Duration BOUND = Patience.of(Duration.ofSeconds(60));

    /**
     * Builds JSON.
     */
    @NotNull
    static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The port of the running server.
     */
    @LocalServerPort
    int port;

    /**
     * Finds accounts.
     */
    @Autowired
    UserRepository users;

    /**
     * Reads the tables.
     */
    @Autowired
    NamedParameterJdbcTemplate jdbc;

    /**
     * Opens transactions that stand in a write's way.
     */
    @Autowired
    PlatformTransactionManager transactions;

    /**
     * Writes content as restores and agents do.
     */
    @Autowired
    DocumentService documents;

    /**
     * Settles what is owed.
     */
    @Autowired
    OwedFollowing owed;

    /**
     * The server's clock.
     */
    @Autowired
    SettableClock clock;

    /**
     * The owner's browser.
     */
    HttpTestClient olga;

    /**
     * A colleague's browser, who may edit everything.
     */
    HttpTestClient mira;

    /**
     * The owner's account.
     */
    UserEntity account;

    /**
     * The project's path.
     */
    String project;

    /**
     * The project's id.
     */
    UUID projectId;

    /**
     * Creates the server's client side.
     */
    StageServer() {
        // The fields are set by Spring and before each test.
    }

    /**
     * Creates two people and a project with the module.
     */
    @BeforeEach
    void start() {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.olga = admin.createUser(this.port, "olga" + run);
        this.mira = admin.createUser(this.port, "mira" + run);
        this.account = this.users.findByUsername("olga" + run).orElseThrow();
        this.use(this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Stage " + run)))
                .location());
        for (final String module : List.of("core.translation", StageFixture.ID)) {
            // An archive lists its modules in the order in which the project began to use them.
            this.clock.advance(Duration.ofSeconds(1));
            final HttpTestClient.Answer enabled = this.olga.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(enabled.body()).isLessThan(300);
        }
        assertThat(this.olga.send("PUT", this.project + "/members/mira" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
    }

    /**
     * Takes the add-on away again.
     */
    @AfterEach
    void removeAddOn() {
        System.clearProperty(StageFixture.INSTALLED);
    }

    /**
     * Works in another project from now on.
     *
     * @param path its path
     */
    void use(@NotNull final String path) {
        this.project = path;
        this.projectId = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /**
     * Waits for the background work.
     */
    void settle() {
        try {
            assertThat(this.owed.awaitIdle(BOUND)).as("the background work ended").isTrue();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    /**
     * Counts what the project is owed.
     *
     * @return the number of debts
     */
    int debts() {
        return this.jdbc.queryForList("select id from owed_following where project_id = :project",
                Map.of("project", this.projectId), UUID.class).size();
    }

    /**
     * Runs work while another transaction holds a document.
     *
     * @param document the document
     * @param work     the work
     */
    void holding(@NotNull final String document, @NotNull final Runnable work) {
        new TransactionTemplate(this.transactions).executeWithoutResult(status -> {
            this.jdbc.queryForList("select id from document where id = :id for update", Map.of("id",
                    UUID.fromString(document)), UUID.class);
            work.run();
        });
    }

    /**
     * Creates a scene without steps.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    String scene(@NotNull final String name) {
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", StageFixture.ID, "type", "scene", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Creates a scene with steps.
     *
     * @param name  its name
     * @param steps its steps
     * @return its id
     */
    @NotNull
    String scene(@NotNull final String name, @NotNull final ObjectNode... steps) {
        final String id = this.scene(name);
        this.save(id, steps);
        return id;
    }

    /**
     * Builds a step that says one text.
     *
     * @param id   its id
     * @param note its note
     * @return the step
     */
    @NotNull
    static ObjectNode say(@NotNull final String id, @NotNull final String note) {
        return step(id, "say", note);
    }

    /**
     * Builds a step without lines.
     *
     * @param id   its id
     * @param kind its kind
     * @param note its note
     * @return the step
     */
    @NotNull
    static ObjectNode step(@NotNull final String id, @NotNull final String kind, @NotNull final String note) {
        final ObjectNode step = JSON.createObjectNode().put("id", id).put("kind", kind).put("note", note);
        step.putArray("lines");
        return step;
    }

    /**
     * Builds a block of lines, each with its id as its note.
     *
     * @param id    its id
     * @param lines the ids of its lines
     * @return the step
     */
    @NotNull
    static ObjectNode block(@NotNull final String id, @NotNull final String... lines) {
        final ObjectNode step = step(id, "block", "");
        Arrays.stream(lines).forEach(line -> ((ArrayNode) step.get("lines")).addObject().put("id", line)
                .put("note", line));
        return step;
    }

    /**
     * Returns the content of a scene with steps.
     *
     * @param steps the steps
     * @return the content
     */
    @NotNull
    static ObjectNode content(@NotNull final ObjectNode... steps) {
        final ObjectNode content = JSON.createObjectNode().put("title", "");
        content.putArray("steps").addAll(List.of(steps));
        return content;
    }

    /**
     * Saves the steps of a scene as the owner does.
     *
     * @param id    the scene
     * @param steps its steps from now on
     */
    void save(@NotNull final String id, @NotNull final ObjectNode... steps) {
        final HttpTestClient.Answer saved = this.put(this.olga, id, content(steps), this.version(id));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Changes the steps of a scene as a person does, who reads it again when somebody was faster.
     *
     * @param who    the person
     * @param id     the scene
     * @param change what becomes of the steps
     * @return whether it was stored
     */
    boolean edit(@NotNull final HttpTestClient who,
                 @NotNull final String id,
                 @NotNull final UnaryOperator<List<ObjectNode>> change) {
        for (int attempt = 0; attempt < 30; attempt++) {
            final HttpTestClient.Answer read = who.send("GET", this.project + "/documents/" + id, null);
            if (read.status() == 404) {
                return false;
            }
            final List<ObjectNode> steps = new ArrayList<>();
            read.tree().get("content").get("steps").forEach(step -> steps.add((ObjectNode) step));
            final HttpTestClient.Answer saved = this.put(who, id, content(change.apply(steps)
                    .toArray(ObjectNode[]::new)), read.tree().get("summary").get("version").longValue());
            if (saved.status() == 200) {
                return true;
            }
            assertThat(saved.status()).as(saved.body()).isIn(404, 409);
        }
        return false;
    }

    /**
     * Sends the content of a scene.
     *
     * @param who     the person
     * @param id      the scene
     * @param content the content
     * @param version the version it replaces
     * @return the answer
     */
    @NotNull
    HttpTestClient.Answer put(@NotNull final HttpTestClient who, @NotNull final String id,
                              @NotNull final JsonNode content, final long version) {
        return who.send("PUT", this.project + "/documents/" + id + "/content", HttpTestClient.json(Map.of("content",
                content, "version", version, "dataVersion", 1)));
    }

    /**
     * Types a text into a slot of a scene.
     *
     * @param who   the person
     * @param scene the scene
     * @param slot  the slot
     * @param text  the text
     * @param shown the text the person's field showed before
     * @return the answer
     */
    @NotNull
    HttpTestClient.Answer type(@NotNull final HttpTestClient who, @NotNull final String scene,
                               @NotNull final String slot, @NotNull final String text, @NotNull final String shown) {
        return this.types(who, scene, List.of(Map.of("slot", slot, "text", text, "shown", shown)));
    }

    /**
     * Types texts into slots of a scene.
     *
     * @param who   the person
     * @param scene the scene
     * @param lines the slots, texts and texts shown before
     * @return the answer
     */
    @NotNull
    HttpTestClient.Answer types(@NotNull final HttpTestClient who, @NotNull final String scene,
                                @NotNull final List<Map<String, String>> lines) {
        return who.send("POST", this.project + "/modules/" + StageFixture.ID + "/actions/write",
                HttpTestClient.json(Map.of("version", 1, "input", Map.of("scene", scene, "lines", lines))));
    }

    /**
     * Writes first texts, which must be stored.
     *
     * @param scene the scene
     * @param texts slots and texts, alternating
     */
    void write(@NotNull final String scene, @NotNull final String... texts) {
        for (int index = 0; index < texts.length; index += 2) {
            final HttpTestClient.Answer stored = this.type(this.olga, scene, texts[index], texts[index + 1], "");
            assertThat(stored.status()).as(stored.body()).isEqualTo(200);
        }
    }

    /**
     * Returns the version of a document.
     *
     * @param id the document
     * @return the version
     */
    long version(@NotNull final String id) {
        return this.jdbc.queryForList("select version from document where id = :id", Map.of("id",
                UUID.fromString(id)), Long.class).getFirst();
    }

    /**
     * Returns the project's translation table.
     *
     * @return its id
     */
    @NotNull
    String table() {
        final List<UUID> tables = this.jdbc.queryForList("select id from document where project_id = :project and "
                + "module_id = 'core.translation'", Map.of("project", this.projectId),
                UUID.class);
        assertThat(tables).as("the module's one table").hasSize(1);
        return tables.getFirst().toString();
    }

    /**
     * Returns the rows a scene owns by their slots, in table order.
     *
     * @param scene the scene
     * @return the rows
     */
    @NotNull
    Map<String, Row> rows(@NotNull final String scene) {
        final JsonNode read = this.olga.send("GET", this.project + "/documents/" + this.table(), null).tree();
        final Map<String, Row> rows = new LinkedHashMap<>();
        for (final JsonNode entry : read.get("content").get("entries")) {
            final JsonNode owner = entry.path("owner");
            if (scene.equals(owner.path("document").asString(""))) {
                final TreeSet<String> aside = new TreeSet<>();
                owner.path("aside").forEach(reason -> aside.add(reason.stringValue()));
                final String locale = read.get("content").get("sourceLocale").stringValue();
                assertThat(rows.put(owner.get("slot").stringValue(), new Row(
                        entry.path("texts").path(locale).path("text").asString(""),
                        entry.path("context").asString(""),
                        entry.path("speakerRef").path("speaker").path("document").asString(""),
                        entry.path("maxLength").asInt(0), String.join(",", aside)))).as("one row per slot").isNull();
            }
        }
        return rows;
    }

    /**
     * Returns the slots of a scene that are in the game: those of its rows that are not set aside, in table order.
     *
     * @param scene the scene
     * @return the slots with their texts
     */
    @NotNull
    Map<String, String> active(@NotNull final String scene) {
        final Map<String, String> active = new LinkedHashMap<>();
        this.rows(scene).forEach((slot, row) -> {
            if (row.aside().isEmpty()) {
                active.put(slot, row.text());
            }
        });
        return active;
    }

    /**
     * Compares the rows of a scene with the scene as it is stored: a row is active exactly if the scene has its slot,
     * and follows the scene's order, speakers, notes and limit. Rows of steps nobody can read are not judged.
     *
     * @param scene the scene
     * @return what differs, empty if nothing does
     */
    @NotNull
    List<String> differences(@NotNull final String scene) {
        final JsonNode steps = this.olga.send("GET", this.project + "/documents/" + scene, null).tree().get("content")
                .get("steps");
        final Map<String, Row> expected = new LinkedHashMap<>();
        final List<String> unread = new ArrayList<>();
        for (final JsonNode step : steps) {
            final String at = "s." + step.get("id").stringValue() + ".";
            final String speaker = step.path("speaker").path("document").asString("");
            switch (step.get("kind").stringValue()) {
                case "say" -> expected.put(at + "text", new Row("", step.get("note").stringValue(), speaker, 200, ""));
                case "block" -> step.get("lines").forEach(line -> expected.put(at + "l."
                        + line.get("id").stringValue(), new Row("", line.get("note").stringValue(), speaker, 200,
                        "")));
                default -> unread.add(at);
            }
        }
        final List<String> differences = new ArrayList<>();
        final List<String> order = new ArrayList<>();
        this.rows(scene).forEach((slot, row) -> {
            if (unread.stream().anyMatch(slot::startsWith)) {
                return;
            }
            final Row wanted = expected.get(slot);
            if (wanted == null) {
                if (!row.aside().equals("slot-gone")) {
                    differences.add(slot + " is no slot of the scene, yet its row is " + row);
                }
                return;
            }
            order.add(slot);
            if (!row.equals(new Row(row.text(), wanted.context(), wanted.speaker(), 200, ""))) {
                differences.add(slot + " should be " + wanted + ", yet its row is " + row);
            }
        });
        final List<String> wanted = expected.keySet().stream().filter(order::contains).toList();
        if (!order.equals(wanted)) {
            differences.add("The rows are in the order " + order + ", not " + wanted);
        }
        return differences;
    }

    /**
     * A row of the table, as far as it follows its scene.
     *
     * @param text      the source text
     * @param context   what the translator should know
     * @param speaker   the speaker's document, empty for none
     * @param maxLength the limit, 0 for none
     * @param aside     the reasons it is set aside, sorted and separated by commas, empty for a row in the game
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Row(@NotNull String text, @NotNull String context, @NotNull String speaker, int maxLength,
               @NotNull String aside) {

        /**
         * Checks the components.
         */
        Row {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(context, "context");
            Objects.requireNonNull(speaker, "speaker");
            Objects.requireNonNull(aside, "aside");
        }
    }

    /**
     * Returns a change that removes a step.
     *
     * @param id the step's id
     * @return the change
     */
    @NotNull
    static UnaryOperator<List<ObjectNode>> without(@NotNull final String id) {
        return steps -> steps.stream().filter(step -> !id.equals(step.get("id").stringValue())).toList();
    }

    /**
     * Returns a change that puts a step at a place unless the scene has it.
     *
     * @param step the step
     * @param at   the place, or {@code null} for the end
     * @return the change
     */
    @NotNull
    static UnaryOperator<List<ObjectNode>> with(@NotNull final ObjectNode step, @Nullable final Integer at) {
        return steps -> {
            if (steps.stream().anyMatch(held -> held.get("id").equals(step.get("id")))) {
                return steps;
            }
            final List<ObjectNode> changed = new ArrayList<>(steps);
            changed.add(at == null ? steps.size() : Math.min(at, steps.size()), step);
            return changed;
        };
    }

    /**
     * A clock the tests move and agent connections kept in memory.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Beans {

        /**
         * Creates the configuration.
         */
        Beans() {
            // Nothing to initialize.
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock stageClock() {
            return new SettableClock();
        }

        /**
         * Keeps agent connections in memory.
         *
         * @return the connections
         */
        @NotNull
        @Bean
        @Primary
        InMemoryAgentConnections stageAgentConnections() {
            return new InMemoryAgentConnections();
        }
    }
}
