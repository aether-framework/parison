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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Medley;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Score;
import de.splatgames.parison.server.content.document.following.chorus.ChorusModule.Song;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * A running server with the {@link ChorusModule} and a project of its own per test, and the steps the tests of
 * following content share.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
abstract class ChorusServer {

    /**
     * The module's definition, for reading and writing content.
     */
    @NotNull
    static final ModuleDefinition CHORUS = ModuleDefinition.of(new ChorusModule());

    /**
     * How long the background work may take.
     */
    @NotNull
    static final Duration BOUND = Patience.of(Duration.ofSeconds(60));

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
     * Replaces content as a restore does.
     */
    @Autowired
    DocumentService documents;

    /**
     * Settles what is owed.
     */
    @Autowired
    OwedFollowing owed;

    /**
     * The owner's browser.
     */
    HttpTestClient olga;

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
    ChorusServer() {
        // The fields are set by Spring and before each test.
    }

    /**
     * Creates a person and a project with the module.
     */
    @BeforeEach
    void start() {
        final String name = "olga" + UUID.randomUUID().toString().substring(0, 6);
        this.olga = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        this.account = this.users.findByUsername(name).orElseThrow();
        this.use(this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Choir " + name)))
                .location());
        assertThat(this.olga.send("PUT", this.project + "/modules/" + ChorusModule.ID.value(), null).status())
                .isEqualTo(200);
    }

    /**
     * Mends the follower and lets one that hangs go.
     */
    @AfterEach
    void mend() {
        System.clearProperty(ChorusModule.BROKEN);
        System.clearProperty(ChorusModule.HANGING);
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
     * Counts what the project is owed.
     *
     * @return the number of debts
     */
    int debts() {
        return this.jdbc.queryForList("select id from owed_following where project_id = :project",
                Map.of("project", this.projectId), UUID.class).size();
    }

    /**
     * Runs an action of the module.
     *
     * @param action its name
     * @param input  its input
     */
    void act(@NotNull final String action, @NotNull final Map<String, String> input) {
        final HttpTestClient.Answer answer = this.olga.send("POST", this.project + "/modules/"
                + ChorusModule.ID.value() + "/actions/" + action, HttpTestClient.json(Map.of("version", 1, "input",
                input)));
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    }

    /**
     * Deletes something, empties a score, and takes the deletion back.
     *
     * @param path  the path of what is deleted
     * @param undo  the path of deletions
     * @param score the score
     */
    void back(@NotNull final String path, @NotNull final String undo, @NotNull final String score) {
        final HttpTestClient.Answer deleted = this.olga.send("DELETE", this.project + path, null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        this.forge(score, new Score("", List.of()));
        final HttpTestClient.Answer undone = this.olga.send("POST", this.project + undo
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
    }

    /**
     * Creates a document at the top of the project.
     *
     * @param type its type
     * @param name its name
     * @return its id
     */
    @NotNull
    String create(@NotNull final String type, @NotNull final String name) {
        return this.create(type, name, null);
    }

    /**
     * Creates a document.
     *
     * @param type   its type
     * @param name   its name
     * @param folder its folder, or {@code null} for the top of the project
     * @return its id
     */
    @NotNull
    String create(@NotNull final String type, @NotNull final String name, @Nullable final String folder) {
        final Map<String, String> body = new LinkedHashMap<>(Map.of("module", ChorusModule.ID.value(), "type", type,
                "name", name));
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Saves a song or a medley, which must succeed whatever its followers do.
     *
     * @param id      the document
     * @param content its content
     */
    void save(@NotNull final String id, @NotNull final Object content) {
        final JsonNode encoded = content instanceof final Song song ? content(ChorusModule.SONGS, song)
                : content(ChorusModule.MEDLEYS, (Medley) content);
        final HttpTestClient.Answer saved = this.put(id, encoded, this.version(id));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Gives a score a title as a person does, who reads it again when somebody was faster.
     *
     * @param id    the score
     * @param title the title
     * @return whether it was stored
     */
    boolean title(@NotNull final String id, @NotNull final String title) {
        for (int attempt = 0; attempt < 20; attempt++) {
            final JsonNode document = this.olga.send("GET", this.project + "/documents/" + id, null).tree();
            final Score score = CHORUS.document(ChorusModule.SCORES).orElseThrow().codec().parse(JsonNodeOps.INSTANCE,
                    document.get("content")).getOrThrow(IllegalStateException::new);
            final HttpTestClient.Answer saved = this.put(id, content(ChorusModule.SCORES, new Score(title,
                    score.rows())), document.get("summary").get("version").longValue());
            if (saved.status() == 200) {
                return true;
            }
            assertThat(saved.status()).as(saved.body()).isEqualTo(409);
        }
        return false;
    }

    /**
     * Sends content.
     *
     * @param id      the document
     * @param content the content
     * @param version the version it replaces
     * @return the answer
     */
    @NotNull
    HttpTestClient.Answer put(@NotNull final String id, @NotNull final JsonNode content, final long version) {
        final Map<String, Object> body = new LinkedHashMap<>(Map.of("content", content, "version", version,
                "dataVersion", 1));
        return this.olga.send("PUT", this.project + "/documents/" + id + "/content", HttpTestClient.json(body));
    }

    /**
     * Puts a score into a state no save made.
     *
     * @param id    the score
     * @param score the state
     */
    void forge(@NotNull final String id, @NotNull final Score score) {
        this.jdbc.update("update document set content = :content where id = :id", Map.of("id", UUID.fromString(id),
                "content", JsonText.write(content(ChorusModule.SCORES, score))));
    }

    /**
     * Lists the project's documents of a type.
     *
     * @param type the type
     * @return the ids
     */
    @NotNull
    List<String> ids(@NotNull final String type) {
        return this.jdbc.queryForList("select id from document where project_id = :project and type_name = :type",
                Map.of("project", this.projectId, "type", type), UUID.class).stream().map(UUID::toString).toList();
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
     * Reads a score as it is stored.
     *
     * @param id the score
     * @return the score
     */
    @NotNull
    Score score(@NotNull final String id) {
        return this.read(id, ChorusModule.SCORES);
    }

    /**
     * Reads a document as it is stored.
     *
     * @param <T>  its content type
     * @param id   the document
     * @param type its type
     * @return the content
     */
    @NotNull
    <T> T read(@NotNull final String id, @NotNull final DocumentType<T> type) {
        final String stored = this.jdbc.queryForList("select content from document where id = :id", Map.of("id",
                UUID.fromString(id)), String.class).getFirst();
        return CHORUS.document(type).orElseThrow().codec().parse(JsonNodeOps.INSTANCE, JsonText.read(stored))
                .getOrThrow(IllegalStateException::new);
    }

    /**
     * Encodes content.
     *
     * @param <T>     its type
     * @param type    the document type
     * @param content the content
     * @return the JSON
     */
    @NotNull
    static <T> JsonNode content(@NotNull final DocumentType<T> type, @NotNull final T content) {
        return CHORUS.document(type).orElseThrow().codec().encodeStart(JsonNodeOps.INSTANCE, content)
                .getOrThrow(IllegalStateException::new);
    }
}
