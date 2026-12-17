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

package de.splatgames.parison.server.content.document.rules;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.rules.keyed.KeyedModule;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * A server with the {@link KeyedModule} installed, and a fresh project that uses it for every test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
abstract class KeyedServer {

    /**
     * The directory that holds the module's jar, built once for every test class of the rules.
     */
    @NotNull
    private static final Path MODULES = build("keyed-modules");

    /**
     * The module as the tests read it, for its codecs.
     */
    @NotNull
    static final ModuleDefinition KEYED = ModuleDefinition.of(new KeyedModule());

    /**
     * The server's port.
     */
    @LocalServerPort
    int port;

    /**
     * Finds the test's users.
     */
    @Autowired
    UserRepository users;

    /**
     * Reads the rows the rules keep.
     */
    @Autowired
    NamedParameterJdbcTemplate jdbc;

    /**
     * The service under test.
     */
    @Autowired
    DocumentService documents;

    /**
     * Undoes deletions.
     */
    @Autowired
    FolderService folders;

    /**
     * The test's run, which makes its names unique.
     */
    String run;

    /**
     * The project of the test.
     */
    UUID projectId;

    /**
     * The server administrator's browser, which creates further people.
     */
    HttpTestClient admin;

    /**
     * The owner's browser.
     */
    HttpTestClient owner;

    /**
     * Creates the test; Spring and {@link #start()} set the fields.
     */
    KeyedServer() {
        // The fields are set by Spring and by start().
    }

    /**
     * Points the server at the module's jar.
     *
     * @param registry the properties of the server
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates the owner and a project that uses the module.
     */
    void start() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient owner = this.admin.createUser(this.port, "kira" + this.run);
        this.owner = owner;
        final String project = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Keys "
                + this.run))).location();
        this.projectId = UUID.fromString(project.substring(project.lastIndexOf('/') + 1));
        assertThat(owner.send("PUT", project + "/modules/" + KeyedModule.ID.value(), null).status())
                .isEqualTo(200);
    }

    /**
     * Returns the project's owner.
     *
     * @return the owner
     */
    @NotNull
    UserEntity kira() {
        return this.users.findByUsername("kira" + this.run).orElseThrow();
    }

    /**
     * Encodes a card.
     *
     * @param card the card
     * @return its content
     */
    @NotNull
    static JsonNode content(@NotNull final KeyedModule.Card card) {
        return KEYED.document(KeyedModule.CARDS).orElseThrow().codec().encodeStart(JsonNodeOps.INSTANCE, card)
                .getOrThrow(message -> new IllegalStateException("The card cannot be encoded: " + message));
    }

    /**
     * Decodes a card.
     *
     * @param content the content
     * @return the card
     */
    @NotNull
    static KeyedModule.Card card(@NotNull final JsonNode content) {
        return KEYED.document(KeyedModule.CARDS).orElseThrow().codec().parse(JsonNodeOps.INSTANCE, content)
                .getOrThrow(message -> new IllegalStateException("The card cannot be decoded: " + message));
    }

    /**
     * Creates a card with content.
     *
     * @param name the card's name
     * @param card the card
     * @return the stored document
     */
    @NotNull
    DocumentEntity createCard(@NotNull final String name, @NotNull final KeyedModule.Card card) {
        return this.create(KeyedModule.CARDS, name, card);
    }

    /**
     * Creates a card or a token with content.
     *
     * @param type {@link KeyedModule#CARDS} or {@link KeyedModule#TOKENS}
     * @param name the document's name
     * @param card its content
     * @return the stored document
     */
    @NotNull
    DocumentEntity create(@NotNull final DocumentType<KeyedModule.Card> type,
                          @NotNull final String name,
                          @NotNull final KeyedModule.Card card) {
        return this.documents.createWithContent(this.projectId, KeyedModule.ID.value(), type.name(), name, 1,
                content(card), this.kira());
    }

    /**
     * Returns the stored card of a document in the project.
     *
     * @param documentId the document
     * @return the card
     */
    @NotNull
    KeyedModule.Card stored(@NotNull final UUID documentId) {
        return card(this.documents.read(this.projectId, documentId, this.kira()).content());
    }

    /**
     * Returns the rows of the key index of a document.
     *
     * @param documentId the document
     * @return the {@code name=value} of each row, sorted
     */
    @NotNull
    List<String> indexOf(@NotNull final UUID documentId) {
        return this.jdbc.queryForList("select key_name || '=' || key_value from document_key where document_id = :id "
                + "order by 1", new MapSqlParameterSource("id", documentId), String.class);
    }

    /**
     * Asserts that a call is refused as a conflict that names the document holding the key.
     *
     * @param call   the call
     * @param holder the name of the document that holds the key
     * @return the refusal
     */
    @NotNull
    static ApiException refusedFor(@NotNull final Runnable call, @NotNull final String holder) {
        try {
            call.run();
        } catch (final ApiException refused) {
            assertThat(refused.status()).as(refused.getMessage()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(refused.getMessage()).contains("\"" + holder + "\"");
            assertThat(refused.properties()).containsKey("keysTaken");
            return refused;
        }
        throw new AssertionError("the call was not refused; " + holder + " holds the key");
    }

    /**
     * Returns the ids of the project's documents of a type, live ones only.
     *
     * @param type the type's name
     * @return the ids
     */
    @NotNull
    List<UUID> live(@NotNull final String type) {
        return new ArrayList<>(this.jdbc.queryForList("select id from document where project_id = :project and "
                + "module_id = :module and type_name = :type", new MapSqlParameterSource("project", this.projectId)
                .addValue("module", KeyedModule.ID.value()).addValue("type", type), UUID.class));
    }

    /**
     * Writes the module's jar into a directory of its own below {@code target}.
     *
     * @param name the directory's name
     * @return the directory that holds the jar
     */
    @NotNull
    private static Path build(@NotNull final String name) {
        try {
            final Path directory = Files.createDirectories(Path.of("target", name));
            final Path classes = Path.of(Objects.requireNonNull(KeyedModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = KeyedModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new KeyedModule()),
                    KeyedModule.class);
            try (OutputStream file = Files.newOutputStream(directory.resolve("keyed.jar"));
                 JarOutputStream jar = new JarOutputStream(file);
                 Stream<Path> files = Files.list(classes.resolve(packagePath))) {
                for (final Path classFile : files.filter(path -> path.toString().endsWith(".class")).sorted()
                        .toList()) {
                    jar.putNextEntry(new JarEntry(packagePath + "/" + classFile.getFileName()));
                    try (InputStream input = Files.newInputStream(classFile)) {
                        input.transferTo(jar);
                    }
                    jar.closeEntry();
                }
                jar.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
                jar.write(manifest.toJson().getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
            }
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
