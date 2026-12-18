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

package de.splatgames.parison.server.content.reference.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.reference.signs.SignModule;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests what happens to references only a module's finder knows while that finder fails: none that was known is
 * forgotten, the document is indexed again until the finder works, and an import takes along what it can and names
 * the rest.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class FailingFinderTest {

    /**
     * The directory with the module's jar.
     */
    private static final Path DIRECTORY = modulesDirectory();

    /**
     * Numbers the projects, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the index.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Indexes the documents the index does not describe.
     */
    @Autowired
    private ReferenceRebuild rebuild;

    /**
     * The owner of the projects.
     */
    private HttpTestClient http;

    /**
     * The project's path.
     */
    private String project;

    /**
     * Points the server at the directory with the module's jar.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", DIRECTORY::toString);
    }

    /**
     * Creates a project, with a finder that works.
     *
     * @throws InterruptedException if waiting for the start-up job is interrupted
     */
    @BeforeEach
    void createProject() throws InterruptedException {
        System.clearProperty(SignModule.BROKEN);
        assertThat(this.rebuild.awaitIdle(Patience.of(Duration.ofSeconds(60)))).isTrue();
        this.rebuild.rebuild();
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Signs " + RUN.incrementAndGet()))).location();
        ok(this.http.send("PUT", this.project + "/modules/" + SignModule.ID.value(), null));
    }

    /**
     * Repairs the finder.
     */
    @AfterEach
    void repair() {
        System.clearProperty(SignModule.BROKEN);
    }

    @Test
    @DisplayName("a document saved while its finder failed keeps what was known, and is indexed once the finder works")
    void savedWhileBroken() {
        final String north = this.create("post", "North");
        final String south = this.create("post", "South");
        final String square = this.create("post", "Square");
        this.put(square, Map.of("title", "", "arms", List.of(north)));
        assertThat(this.targets(square)).containsExactly(north);

        System.setProperty(SignModule.BROKEN, "true");
        this.put(square, Map.of("title", "Square", "arms", List.of(north, south)));

        assertThat(this.targets(square)).as("what was known stays known").containsExactly(north);
        assertThat(this.rebuild.rebuild()).as("a start tries again while the finder fails").isEqualTo(1);
        assertThat(this.targets(square)).containsExactly(north);

        System.clearProperty(SignModule.BROKEN);
        assertThat(this.rebuild.rebuild()).isEqualTo(1);
        assertThat(this.targets(square)).containsExactlyInAnyOrder(north, south);
        assertThat(this.rebuild.rebuild()).as("and then it is done").isZero();
    }

    @Test
    @DisplayName("a reference that was taken out while the finder failed does not stay in the index")
    void removedWhileBroken() {
        final String north = this.create("post", "North");
        final String square = this.create("post", "Square");
        this.put(square, Map.of("title", "", "arms", List.of(north)));

        System.setProperty(SignModule.BROKEN, "true");
        this.put(square, Map.of("title", "", "arms", List.of("nowhere")));

        assertThat(this.targets(square)).isEmpty();
    }

    @Test
    @DisplayName("a part saved while the finder failed has its document indexed again, with the parts nobody touched")
    void partSavedWhileBroken() {
        final String north = this.create("post", "North");
        final String south = this.create("post", "South");
        final String wall = this.create("wall", "Wall");
        this.patch(wall, "a", List.of(north));
        this.patch(wall, "b", List.of(north));
        this.rebuild.rebuild();
        assertThat(this.rebuild.rebuild()).isZero();

        System.setProperty(SignModule.BROKEN, "true");
        this.patch(wall, "b", List.of(north, south));

        assertThat(this.targets(wall)).containsExactly(north, north);
        assertThat(this.rebuild.rebuild()).isEqualTo(1);
        assertThat(this.targets(wall)).containsExactly(north, north);

        System.clearProperty(SignModule.BROKEN);
        assertThat(this.rebuild.rebuild()).isEqualTo(1);
        assertThat(this.targets(wall)).containsExactlyInAnyOrder(north, north, south);
        assertThat(this.rebuild.rebuild()).isZero();
    }

    @Test
    @DisplayName("an import while the finder fails takes plain ids along, and names what a longer text still names")
    void importedWhileBroken() {
        final String north = this.create("post", "North");
        final String south = this.create("post", "South");
        final String square = this.create("post", "Square");
        this.put(square, Map.of("title", "", "arms", List.of(north, "?see " + south + " and " + north)));
        final String wall = this.create("wall", "Wall");
        this.patch(wall, "a", List.of(south));

        System.setProperty(SignModule.BROKEN, "true");
        final HttpTestClient.Answer imported = this.copy();

        final String copy = imported.location();
        final Map<String, String> ids = this.named(copy);
        final JsonNode arms = this.http.send("GET", copy + "/documents/" + ids.get("Square"), null).tree()
                .get("content").get("arms");
        assertThat(arms.get(0).stringValue()).isEqualTo(ids.get("North")).isNotEqualTo(north);
        assertThat(arms.get(1).stringValue()).as("text is not rewritten").isEqualTo("?see " + south + " and "
                + north);
        final JsonNode notes = imported.tree().get("notes");
        assertThat(notes.size()).as(notes.toString()).isEqualTo(1);
        assertThat(notes.get(0).get("kind").stringValue()).isEqualTo("references-left");
        assertThat(notes.get(0).get("name").stringValue()).isEqualTo("Square");
        assertThat(notes.get(0).get("paths").valueStream().map(JsonNode::stringValue))
                .containsExactly("North", "South");
        assertThat(notes.get(0).get("count").intValue()).isEqualTo(2);

        System.clearProperty(SignModule.BROKEN);
        this.rebuild.rebuild();
        assertThat(this.targets(ids.get("Wall"))).containsExactly(ids.get("South"));
        assertThat(this.targets(ids.get("Square"))).containsExactly(ids.get("North"));
    }

    @Test
    @DisplayName("an import whose finder works has nothing to say")
    void importedWhole() {
        final String north = this.create("post", "North");
        final String square = this.create("post", "Square");
        this.put(square, Map.of("title", "", "arms", List.of(north)));

        final HttpTestClient.Answer imported = this.copy();

        assertThat(imported.tree().get("notes").size()).isZero();
        final Map<String, String> ids = this.named(imported.location());
        assertThat(this.targets(ids.get("Square"))).containsExactly(ids.get("North"));
    }

    /**
     * Reads what the index says a document refers to with the module's kind.
     *
     * @param document the document's id
     * @return the targets
     */
    @NotNull
    private List<String> targets(@NotNull final String document) {
        return this.jdbc.queryForList("select target_id from reference where document_id = ? and target_kind = ?",
                String.class, UUID.fromString(document), SignModule.POST.id());
    }

    /**
     * Exports the project and imports it as a new one.
     *
     * @return the server's answer to the import
     */
    @NotNull
    private HttpTestClient.Answer copy() {
        final HttpTestClient.Download exported = this.http.download("POST", this.project + "/export", null);
        assertThat(exported.status()).isEqualTo(200);
        final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=SignsCopy"
                + RUN.incrementAndGet(), "application/zip", exported.body());
        ok(imported);
        return imported;
    }

    /**
     * Reads a project's documents.
     *
     * @param project the project's path
     * @return the document ids by name
     */
    @NotNull
    private Map<String, String> named(@NotNull final String project) {
        final Map<String, String> ids = new HashMap<>();
        this.http.send("GET", project + "/documents", null).tree().forEach(document -> ids.put(
                document.get("name").stringValue(), document.get("id").stringValue()));
        return ids;
    }

    /**
     * Creates a document.
     *
     * @param type the type
     * @param name the name
     * @return its id
     */
    @NotNull
    private String create(@NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", SignModule.ID.value(), "type", type, "name", name)));
        ok(created);
        return created.location().substring(created.location().lastIndexOf('/') + 1);
    }

    /**
     * Saves a document's whole content.
     *
     * @param document the document
     * @param content  the content
     */
    private void put(@NotNull final String document, @NotNull final Map<String, Object> content) {
        final String path = this.project + "/documents/" + document;
        final long version = this.http.send("GET", path, null).tree().get("summary").get("version").longValue();
        ok(this.http.send("PUT", path + "/content", HttpTestClient.json(Map.of("content", content, "dataVersion", 1,
                "version", version))));
    }

    /**
     * Saves one new or changed row of a wall.
     *
     * @param wall the wall
     * @param row  the row's name
     * @param arms its arms
     */
    private void patch(@NotNull final String wall, @NotNull final String row, @NotNull final List<String> arms) {
        final long before = this.jdbc.queryForList("select revision from document_part where document_id = ? and "
                + "part_key = ?", Long.class, UUID.fromString(wall), "rows/" + row).stream().findFirst().orElse(0L);
        ok(this.http.send("PATCH", this.project + "/documents/" + wall + "/parts", HttpTestClient.json(Map.of(
                "dataVersion", 1, "parts", List.of(Map.of("key", "rows/" + row, "baseRevision", before, "content",
                        Map.of("arms", arms)))))));
    }

    /**
     * Asserts that a request was answered with success.
     *
     * @param answer the answer
     */
    private static void ok(@NotNull final HttpTestClient.Answer answer) {
        assertThat(answer.status()).as(answer.body()).isBetween(200, 299);
    }

    /**
     * Packages the module from the test classes into a directory of this test's own.
     *
     * @return the directory
     */
    @NotNull
    private static Path modulesDirectory() {
        try {
            final Path directory = Files.createDirectories(Path.of("target", "sign-modules-"
                    + System.getProperty("parison.test.fork", "0")));
            final Path classes = Path.of(Objects.requireNonNull(SignModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = SignModule.class.getPackageName().replace('.', '/');
            try (OutputStream file = Files.newOutputStream(directory.resolve("signs.jar"));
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
                jar.write(ModuleManifest.of(ModuleDefinition.of(new SignModule()), SignModule.class).toJson()
                        .getBytes(StandardCharsets.UTF_8));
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
