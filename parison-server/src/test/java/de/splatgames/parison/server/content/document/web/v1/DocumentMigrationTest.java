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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.notes.NotesModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Checks over real HTTP that a document stored in an older data version is migrated by its module and stored again,
 * and that a document of a newer data version is refused.
 *
 * <p>The module {@code acme.notes} is packaged from the test classes into a jar before the server starts, so the
 * server loads it through its module class loader like any installed module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DocumentMigrationTest {

    /**
     * The directory with the notes module jar.
     */
    private static final Path MODULES = buildModules("migration-modules");

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Stores documents, to put a version 1 document in place.
     */
    @Autowired
    private DocumentRepository documents;

    /**
     * Sends the requests.
     */
    private HttpTestClient http;

    /**
     * Points the server at the directory with the notes module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void connect() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
    }

    @Test
    @DisplayName("reading a version 1 document answers it migrated to version 2, stores nothing, and a save stores it")
    void migratesOnRead() {
        final UUID projectId = this.projectWithNotes();
        final DocumentEntity stored = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                projectId, "acme.notes", "notes", "Old notes", 1, "{\"text\":\"a\\nb\"}", Instant.now()));

        final HttpTestClient.Answer read = this.http.send("GET", "/api/v1/projects/" + projectId + "/documents/"
                + stored.id(), null);

        assertThat(read.status()).as(read.body()).isEqualTo(200);
        assertThat(read.tree().get("content").toString()).isEqualTo("{\"lines\":[\"a\",\"b\"]}");
        assertThat(read.tree().get("summary").get("dataVersion").intValue()).isEqualTo(2);
        assertThat(read.tree().get("summary").get("version").longValue()).isEqualTo(stored.version());
        final DocumentEntity untouched = this.documents.findById(stored.id()).orElseThrow();
        assertThat(untouched.dataVersion()).as("a read never writes").isEqualTo(1);
        assertThat(untouched.version()).isEqualTo(stored.version());

        final HttpTestClient.Answer saved = this.http.send("PUT", "/api/v1/projects/" + projectId + "/documents/"
                + stored.id() + "/content", "{\"dataVersion\":2,\"content\":" + read.tree().get("content")
                + ",\"version\":" + stored.version() + "}");

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        final DocumentEntity migrated = this.documents.findById(stored.id()).orElseThrow();
        assertThat(migrated.dataVersion()).isEqualTo(2);
        assertThat(migrated.content()).isEqualTo("{\"lines\":[\"a\",\"b\"]}");
    }

    @Test
    @DisplayName("concurrent reads of an older document all succeed, and none of them writes")
    void migratesOnceUnderConcurrentReads() throws InterruptedException, ExecutionException {
        final UUID projectId = this.projectWithNotes();
        final DocumentEntity stored = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                projectId, "acme.notes", "notes", "Raced notes", 1, "{\"text\":\"a\\nb\"}", Instant.now()));
        final String path = "/api/v1/projects/" + projectId + "/documents/" + stored.id() + "?open=false";
        final List<Callable<HttpTestClient.Answer>> reads = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            reads.add(() -> this.http.send("GET", path, null));
        }

        final List<HttpTestClient.Answer> answers = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(12)) {
            for (final Future<HttpTestClient.Answer> answer : executor.invokeAll(reads,
                    Patience.seconds(30), TimeUnit.SECONDS)) {
                answers.add(answer.get());
            }
        }

        for (final HttpTestClient.Answer answer : answers) {
            assertThat(answer.status()).as(answer.body()).isEqualTo(200);
            assertThat(answer.tree().get("content").toString()).isEqualTo("{\"lines\":[\"a\",\"b\"]}");
            assertThat(answer.tree().get("summary").get("dataVersion").intValue()).isEqualTo(2);
            assertThat(answer.tree().get("summary").get("version").longValue()).isEqualTo(stored.version());
        }
        final DocumentEntity untouched = this.documents.findById(stored.id()).orElseThrow();
        assertThat(untouched.dataVersion()).isEqualTo(1);
        assertThat(untouched.version()).as("no read stored anything").isEqualTo(stored.version());
    }

    @Test
    @DisplayName("a read that migrates the document is never 304, since its answer has a tag of its own")
    void migratingReadsAreNeverNotModified() {
        final UUID projectId = this.projectWithNotes();
        final DocumentEntity stored = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                projectId, "acme.notes", "notes", "Tagged notes", 1, "{\"text\":\"a\"}", Instant.now()));

        final HttpResponse<String> read = this.http.exchange("GET", "/api/v1/projects/" + projectId + "/documents/"
                + stored.id() + "?open=false", Map.of("If-None-Match", "\"v" + stored.version() + "\""));

        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(read.headers().firstValue("ETag")).hasValue("W/\"v" + stored.version() + "-migrated\"");
        assertThat(read.body()).contains("\"dataVersion\":2");
    }

    @Test
    @DisplayName("refuses a document of a newer data version than the installed module knows")
    void refusesNewerDocuments() {
        final UUID projectId = this.projectWithNotes();
        final DocumentEntity stored = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                projectId, "acme.notes", "notes", "Future notes", 3, "{\"lines\":[]}", Instant.now()));

        final HttpTestClient.Answer read = this.http.send("GET", "/api/v1/projects/" + projectId + "/documents/"
                + stored.id(), null);

        assertThat(read.status()).isEqualTo(409);
        assertThat(read.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:data-version");
        assertThat(read.detail()).isEqualTo("The document has data version 3, but the installed module acme.notes "
                + "knows versions up to 2; install a newer version of the module");
    }

    @Test
    @DisplayName("creates new documents directly in the current data version")
    void createsInCurrentVersion() {
        final UUID projectId = this.projectWithNotes();

        final HttpTestClient.Answer created = this.http.send("POST", "/api/v1/projects/" + projectId + "/documents",
                HttpTestClient.json(Map.of("module", "acme.notes", "type", "notes", "name", "New")));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.tree().get("summary").get("dataVersion").intValue()).isEqualTo(2);
        assertThat(created.tree().get("content").toString()).isEqualTo("{\"lines\":[]}");
    }

    @Test
    @DisplayName("migrating on read answers the progress of the migrated content without storing it")
    void storesProgressOfMigratedContent() {
        final UUID projectId = this.projectWithNotes();
        final DocumentEntity stored = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                projectId, "acme.notes", "notes", "Old progress", 1, "{\"text\":\"a\\n\"}", Instant.now()));

        final HttpTestClient.Answer read = this.http.send("GET", "/api/v1/projects/" + projectId + "/documents/"
                + stored.id(), null);

        assertThat(read.status()).as(read.body()).isEqualTo(200);
        assertThat(read.tree().get("summary").get("progress").toString())
                .isEqualTo("[{\"kind\":\"PLAIN\",\"id\":\"lines\",\"done\":1,\"total\":2}]");
        assertThat(this.documents.findById(stored.id()).orElseThrow().dataVersion()).isEqualTo(1);
        assertThat(read.tree().get("summary").get("updatedBy").isNull()).as("a migration is no user's change")
                .isTrue();
    }

    @Test
    @DisplayName("a row without stored progress gets it when listed, without raising its version")
    void computesMissingProgressWhenListed() {
        final UUID projectId = this.projectWithNotes();
        final DocumentEntity current = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                projectId, "acme.notes", "notes", "Current", 2, "{\"lines\":[\"a\",\"\",\"c\"]}", Instant.now()));
        final DocumentEntity old = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                projectId, "acme.notes", "notes", "Old", 1, "{\"text\":\"x\"}", Instant.now()));

        final HttpTestClient.Answer listed = this.http.send("GET", "/api/v1/projects/" + projectId + "/documents",
                null);

        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        assertThat(listed.tree().get(0).get("name").stringValue()).isEqualTo("Current");
        assertThat(listed.tree().get(0).get("progress").toString())
                .isEqualTo("[{\"kind\":\"PLAIN\",\"id\":\"lines\",\"done\":2,\"total\":3}]");
        assertThat(listed.tree().get(1).get("progress").toString()).as("computed from the migrated content")
                .isEqualTo("[{\"kind\":\"PLAIN\",\"id\":\"lines\",\"done\":1,\"total\":1}]");
        final DocumentEntity reloaded = this.documents.findById(current.id()).orElseThrow();
        assertThat(reloaded.progress()).isEqualTo("[{\"kind\":\"PLAIN\",\"id\":\"lines\",\"done\":2,\"total\":3}]");
        assertThat(reloaded.version()).isEqualTo(current.version());
        final DocumentEntity oldReloaded = this.documents.findById(old.id()).orElseThrow();
        assertThat(oldReloaded.dataVersion()).as("listing does not migrate").isEqualTo(1);
        assertThat(oldReloaded.progress()).isNotNull();
        assertThat(this.http.send("PUT", "/api/v1/projects/" + projectId + "/documents/" + current.id()
                + "/content", "{\"dataVersion\":2,\"content\":{\"lines\":[]},\"version\":" + current.version()
                + "}").status())
                .as("the version a client read still works").isEqualTo(200);
    }

    @Test
    @DisplayName("a failing progress function keeps the change and reports no progress")
    void survivesFailingProgress() {
        final UUID projectId = this.projectWithNotes();
        final String path = this.http.send("POST", "/api/v1/projects/" + projectId + "/documents",
                HttpTestClient.json(Map.of("module", "acme.notes", "type", "notes", "name", "Fragile"))).location();

        final HttpTestClient.Answer replaced = this.http.send("PUT", path + "/content",
                "{\"dataVersion\":2,\"content\":{\"lines\":[\"fail\"]},\"version\":0}");

        assertThat(replaced.status()).as(replaced.body()).isEqualTo(200);
        assertThat(replaced.tree().get("summary").get("progress").toString()).isEqualTo("[]");
        assertThat(replaced.tree().get("content").toString()).isEqualTo("{\"lines\":[\"fail\"]}");
    }

    /**
     * Creates a project that uses the notes module.
     *
     * @return the project id
     */
    @NotNull
    private UUID projectWithNotes() {
        final HttpTestClient.Answer project = this.http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Notes project")));
        final UUID id = UUID.fromString(project.tree().get("id").stringValue());
        assertThat(this.http.send("PUT", "/api/v1/projects/" + id + "/modules/acme.notes", null).status())
                .isEqualTo(200);
        return id;
    }

    /**
     * Packages the notes module from the test classes into a jar with its manifest.
     *
     * @param name the name of the directory below {@code target}, one per test class, because a running server keeps
     *             its jar open
     * @return the directory that holds the jar
     */
    @NotNull
    static Path buildModules(@NotNull final String name) {
        try {
            final Path directory = Files.createDirectories(Path.of("target", name));
            final Path classes = Path.of(Objects.requireNonNull(NotesModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = NotesModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new NotesModule()),
                    NotesModule.class);
            try (OutputStream file = Files.newOutputStream(directory.resolve("notes.jar"));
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
