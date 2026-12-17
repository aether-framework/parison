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
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.atlas.AtlasModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP that the server describes a module's activities and work queues in the module list, counts
 * the open work of documents when they are saved, returns it in document summaries, and keeps every save when a work
 * function misbehaves.
 *
 * <p>The module is {@code acme.atlas}, a map editor packaged from the test classes into a jar before the server
 * starts, so the server loads it through its module class loader like any installed module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
final class WorkApiTest {

    /**
     * The directory with the atlas module jar.
     */
    private static final Path MODULES = buildModule();

    /**
     * Numbers the projects of the tests, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Stores documents, to put a row written before work existed in place.
     */
    @Autowired
    private DocumentRepository documents;

    /**
     * Sends the requests.
     */
    private HttpTestClient http;

    /**
     * The id of the project under test.
     */
    private UUID projectId;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * Points the server at the directory with the atlas module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer created = this.http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Atlas " + RUN.incrementAndGet())));
        this.projectId = UUID.fromString(created.tree().get("id").stringValue());
        this.project = created.location();
        assertThat(this.http.send("PUT", this.project + "/modules/acme.atlas", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("the module list describes the activities and the queues, the defaults included, with translations")
    void describesActivitiesAndQueues() {
        final JsonNode atlas = this.atlasInfo();

        final JsonNode activities = atlas.get("activities");
        assertThat(activities).hasSize(2);
        assertThat(activities.get(0).toString()).isEqualTo("{\"id\":\"paint-maps\",\"displayName\":{\"text\":"
                + "\"Paint maps\",\"translations\":{\"de\":\"Karten malen\"}},\"description\":{\"text\":"
                + "\"Lay out terrain on the tile layers\",\"translations\":{}},\"areas\":[\"map\",\"tileset\"],"
                + "\"perLanguage\":false}");
        assertThat(activities.get(1).get("areas").toString()).isEqualTo("[\"map\"]");
        assertThat(activities.get(1).has("description")).isFalse();
        final JsonNode map = atlas.get("documents").get(0);
        assertThat(map.get("queues").toString()).isEqualTo("[{\"id\":\"unplaced-spawns\",\"name\":{\"text\":"
                + "\"Unplaced spawn points\",\"translations\":{\"de\":\"Nicht platzierte Spawnpunkte\"}},\"state\":"
                + "\"PROBLEM\",\"activities\":[\"place-objects\"]},{\"id\":\"holes\",\"name\":{\"text\":"
                + "\"Tiles to paint\",\"translations\":{}},\"state\":\"MISSING\",\"activities\":[\"paint-maps\"]}]");
        final JsonNode tileset = atlas.get("documents").get(1);
        assertThat(tileset.get("queues")).extracting(queue -> queue.get("id").stringValue())
                .containsExactly("missing", "in-progress", "attention", "problem");
        assertThat(tileset.get("queues").get(0).get("name").get("translations").get("ja").stringValue())
                .isEqualTo("未着手");
    }

    @Test
    @DisplayName("saving a map stores its counts and every summary returns them")
    void countsOnSave() {
        final String map = this.create("map", "North");

        final HttpTestClient.Answer saved = this.save(map, "{\"unplacedSpawns\":[\"a\",\"b\"],\"holes\":"
                + "{\"Lake\":0,\"Cave\":3},\"trouble\":\"none\"}", 0);

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        final String expected = "[{\"queue\":\"unplaced-spawns\",\"count\":2},{\"queue\":\"holes\",\"scope\":"
                + "{\"kind\":\"PLAIN\",\"id\":\"Cave\"},\"count\":3}]";
        assertThat(saved.tree().get("summary").get("work").toString()).isEqualTo(expected);
        assertThat(this.http.send("GET", map, null).tree().get("summary").get("work").toString()).isEqualTo(expected);
        assertThat(this.listed("North").get("work").toString()).isEqualTo(expected);
    }

    @Test
    @DisplayName("a new document stores its counts, an empty list when nothing is open")
    void countsOnCreate() {
        this.create("map", "Empty");

        assertThat(this.listed("Empty").get("work").toString()).isEqualTo("[]");
        assertThat(this.listed("Empty").get("progress").toString())
                .isEqualTo("[{\"kind\":\"PLAIN\",\"id\":\"spawns\",\"done\":0,\"total\":0}]");
    }

    @Test
    @DisplayName("a count of an undeclared queue is dropped and logged with the document type, the rest is kept")
    void dropsUndeclaredQueues(@NotNull final CapturedOutput output) {
        final String map = this.create("map", "Stray");

        final HttpTestClient.Answer saved = this.save(map, "{\"unplacedSpawns\":[\"a\"],\"holes\":{},"
                + "\"trouble\":\"stray\"}", 0);

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(saved.tree().get("summary").get("work").toString())
                .isEqualTo("[{\"queue\":\"unplaced-spawns\",\"count\":1}]");
        assertThat(output.getAll()).contains("The work function of acme.atlas:map counted the queue lost, which the "
                + "document type does not declare");
    }

    @Test
    @DisplayName("a failing work function stores no work, keeps the progress and never blocks the save")
    void failingWorkKeepsTheSave(@NotNull final CapturedOutput output) {
        final String map = this.create("map", "Broken");

        final HttpTestClient.Answer saved = this.save(map, "{\"unplacedSpawns\":[\"a\",\"b\"],\"holes\":{},"
                + "\"trouble\":\"throw\"}", 0);

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(saved.tree().get("summary").get("work").toString()).isEqualTo("[]");
        assertThat(saved.tree().get("summary").get("progress").get(0).get("total").intValue()).isEqualTo(2);
        assertThat(this.http.send("GET", map, null).tree().get("content").get("trouble").stringValue())
                .isEqualTo("throw");
        assertThat(output.getAll()).contains("The work function of acme.atlas:map failed");
    }

    @Test
    @DisplayName("a tileset without queues is counted in the default queues from its progress breakdown")
    void countsDefaultQueues() {
        final String tileset = this.create("tileset", "Forest tiles");

        final HttpTestClient.Answer saved = this.save(tileset, "{\"drawn\":10,\"missing\":4}", 0);

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(saved.tree().get("summary").get("work").toString()).isEqualTo("[{\"queue\":\"missing\","
                + "\"scope\":{\"kind\":\"PLAIN\",\"id\":\"tiles\"},\"count\":4}]");
    }

    @Test
    @DisplayName("a row stored before work existed gets its work computed and stored when it is listed")
    void computesMissingWork() {
        final DocumentEntity stored = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                this.projectId, "acme.atlas", "map", "Old map", 1, "{\"unplacedSpawns\":[\"x\"],\"holes\":{},"
                        + "\"trouble\":\"none\"}", "[]", null, Instant.now(), null));

        assertThat(this.listed("Old map").get("work").toString())
                .isEqualTo("[{\"queue\":\"unplaced-spawns\",\"count\":1}]");
        final DocumentEntity computed = this.documents.findById(stored.id()).orElseThrow();
        assertThat(computed.work()).isEqualTo("[{\"queue\":\"unplaced-spawns\",\"count\":1}]");
        assertThat(computed.progress()).isEqualTo("[{\"kind\":\"PLAIN\",\"id\":\"spawns\",\"done\":0,\"total\":1}]");
        assertThat(computed.version()).as("the lock version is untouched").isEqualTo(stored.version());
    }

    @Test
    @DisplayName("work stored under a queue the type no longer declares is computed again when it is listed")
    void recomputesWorkOfRenamedQueues() {
        final DocumentEntity stored = this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()),
                this.projectId, "acme.atlas", "map", "Renamed map", 1, "{\"unplacedSpawns\":[\"x\"],\"holes\":{},"
                        + "\"trouble\":\"none\"}", "[{\"kind\":\"PLAIN\",\"id\":\"spawns\",\"done\":0,\"total\":1}]",
                "[{\"queue\":\"spawns-to-place\",\"count\":1}]", Instant.now(), null));

        assertThat(this.listed("Renamed map").get("work").toString())
                .isEqualTo("[{\"queue\":\"unplaced-spawns\",\"count\":1}]");
        final DocumentEntity computed = this.documents.findById(stored.id()).orElseThrow();
        assertThat(computed.work()).isEqualTo("[{\"queue\":\"unplaced-spawns\",\"count\":1}]");
        assertThat(computed.version()).as("the lock version is untouched").isEqualTo(stored.version());
    }

    /**
     * Returns the atlas module from the module list.
     *
     * @return its description
     */
    @NotNull
    private JsonNode atlasInfo() {
        for (final JsonNode module : this.http.send("GET", "/api/v1/modules", null).tree()) {
            if ("acme.atlas".equals(module.get("id").stringValue())) {
                return module;
            }
        }
        throw new AssertionError("acme.atlas is not installed");
    }

    /**
     * Creates a document of the atlas module.
     *
     * @param type the document type
     * @param name the document name
     * @return the path of the document
     */
    @NotNull
    private String create(@NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "acme.atlas", "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Saves content in data version 1.
     *
     * @param document the path of the document
     * @param content  the content as JSON text
     * @param version  the version to send
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer save(@NotNull final String document,
                                       @NotNull final String content,
                                       final long version) {
        return this.http.send("PUT", document + "/content", "{\"content\":" + content + ",\"dataVersion\":1,"
                + "\"version\":" + version + "}");
    }

    /**
     * Returns the summary of a document from the project's document list.
     *
     * @param name the document name
     * @return the summary
     */
    @NotNull
    private JsonNode listed(@NotNull final String name) {
        for (final JsonNode summary : this.http.send("GET", this.project + "/documents", null).tree()) {
            if (name.equals(summary.get("name").stringValue())) {
                return summary;
            }
        }
        throw new AssertionError("No document named " + name);
    }

    /**
     * Packages the atlas module from the test classes into a jar with its manifest.
     *
     * @return the directory that holds the jar
     */
    @NotNull
    private static Path buildModule() {
        try {
            final Path directory = Files.createDirectories(Path.of("target", "work-modules"));
            final Path classes = Path.of(Objects.requireNonNull(AtlasModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = AtlasModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new AtlasModule()),
                    AtlasModule.class);
            try (OutputStream file = Files.newOutputStream(directory.resolve("atlas.jar"));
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
