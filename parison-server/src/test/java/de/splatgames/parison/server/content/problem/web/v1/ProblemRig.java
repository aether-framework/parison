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

package de.splatgames.parison.server.content.problem.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.content.problem.fixture.LedgerModule;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * A project with the ledger module for the tests of problems: an owner, an editor, a folder that can be hidden from
 * the editor, and the calls the tests make.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProblemRig {

    /**
     * Numbers the projects and people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The directory with the module jar, once written.
     */
    @Nullable
    private static Path modules;

    /**
     * The project's path.
     */
    @NotNull
    final String project;

    /**
     * The project's id.
     */
    @NotNull
    public final UUID projectId;

    /**
     * The project's owner, the administrator.
     */
    @NotNull
    final HttpTestClient owner;

    /**
     * An editor of the project.
     */
    @NotNull
    final HttpTestClient editor;

    /**
     * The editor's username.
     */
    @NotNull
    final String editorName;

    /**
     * The id of the folder that can be hidden from the editor.
     */
    @NotNull
    final String secret;

    /**
     * Runs the checks, for waiting until they settled.
     */
    @NotNull
    private final ProblemChecks checks;

    /**
     * Creates the project, its people and its secret folder.
     *
     * @param port   the server's port
     * @param checks runs the checks
     */
    public ProblemRig(final int port, @NotNull final ProblemChecks checks) {
        this.checks = checks;
        final String suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = new HttpTestClient(port).loginAsAdministrator();
        this.editorName = "pred" + suffix;
        this.editor = this.owner.createUser(port, this.editorName);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Problems " + suffix))).location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        assertThat(this.owner.send("PUT", this.project + "/modules/" + LedgerModule.ID.value(), null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/" + this.editorName, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
        final HttpTestClient.Answer folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret")));
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        this.secret = folder.tree().get("id").stringValue();
    }

    /**
     * Writes the ledger module's jar into a directory of this test fork.
     *
     * @return the directory
     */
    @NotNull
    public static synchronized Path modulesDirectory() {
        if (modules != null) {
            return modules;
        }
        try {
            final Path directory = Files.createDirectories(Path.of("target", "ledger-modules-"
                    + System.getProperty("parison.test.fork", "1")));
            final Path classes = Path.of(Objects.requireNonNull(LedgerModule.class.getProtectionDomain()
                    .getCodeSource()).getLocation().toURI());
            final String packagePath = LedgerModule.class.getPackageName().replace('.', '/');
            final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new LedgerModule()),
                    LedgerModule.class);
            final Path written = directory.resolve("ledger.jar.tmp");
            try (OutputStream file = Files.newOutputStream(written);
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
            Files.move(written, directory.resolve("ledger.jar"), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            modules = directory;
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Creates a document of the ledger.
     *
     * @param type   {@code shelf} or {@code note}
     * @param name   its name
     * @param secret whether it goes into the secret folder
     * @return its id
     */
    @NotNull
    public String create(@NotNull final String type, @NotNull final String name, final boolean secret) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", LedgerModule.ID.value());
        body.put("type", type);
        body.put("name", name);
        body.put("folder", secret ? this.secret : null);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location().substring(created.location().lastIndexOf('/') + 1);
    }

    /**
     * Returns a document's version.
     *
     * @param id the document id
     * @return its version
     */
    long version(@NotNull final String id) {
        return this.owner.send("GET", this.project + "/documents/" + id, null).tree().get("summary").get("version")
                .longValue();
    }

    /**
     * Stores a shelf's items.
     *
     * @param id    the shelf
     * @param items its items
     */
    public void shelf(@NotNull final String id, @NotNull final List<String> items) {
        this.save(id, Map.of("items", items));
    }

    /**
     * Stores what a note refers to.
     *
     * @param id        the note
     * @param documents the ids of the documents it refers to
     * @param items     the items it refers to, each as shelf id and item id
     */
    void note(@NotNull final String id, @NotNull final List<String> documents,
              @NotNull final List<List<String>> items) {
        this.save(id, Map.of("documents", documents.stream().map(document -> Map.of("document", document)).toList(),
                "items", items.stream().map(item -> Map.of("shelf", item.get(0), "item", item.get(1))).toList()));
    }

    /**
     * Stores a document's content.
     *
     * @param id      the document
     * @param content the content
     */
    private void save(@NotNull final String id, @NotNull final Map<String, Object> content) {
        final HttpTestClient.Answer saved = this.owner.send("PUT", this.project + "/documents/" + id + "/content",
                HttpTestClient.json(Map.of("content", content, "dataVersion", 1, "version", this.version(id))));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Renames a document.
     *
     * @param id   the document
     * @param name the new name
     */
    void rename(@NotNull final String id, @NotNull final String name) {
        final HttpTestClient.Answer renamed = this.owner.send("PATCH", this.project + "/documents/" + id,
                HttpTestClient.json(Map.of("name", name, "version", this.version(id))));
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
    }

    /**
     * Moves a document to the trash.
     *
     * @param id the document
     * @return the deletion's id, for its undo
     */
    @NotNull
    String trash(@NotNull final String id) {
        final HttpTestClient.Answer trashed = this.owner.send("POST", this.project + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id", id, "version",
                        this.version(id))))));
        assertThat(trashed.status()).as(trashed.body()).isEqualTo(200);
        return trashed.tree().get("deletion").stringValue();
    }

    /**
     * Brings back what a deletion took.
     *
     * @param deletion the deletion's id
     */
    void undo(@NotNull final String deletion) {
        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/entries/deletions/" + deletion
                + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
    }

    /**
     * Hides the secret folder from the editor, or shows it again.
     *
     * @param hidden whether it is hidden
     */
    void hide(final boolean hidden) {
        final String path = this.project + "/folders/" + this.secret + "/access";
        final long version = this.owner.send("GET", this.project + "/folders", null).tree().get("folders")
                .valueStream().filter(folder -> folder.get("id").stringValue().equals(this.secret)).findFirst()
                .orElseThrow().get("version").longValue();
        final Map<String, Object> view = Map.of("restricted", hidden, "teams", List.of(), "people", List.of());
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(Map.of("view", view,
                "version", version)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Reads the problems of the project once the checks settled.
     *
     * @param client the person asking
     * @return the settled list
     */
    @NotNull
    JsonNode problems(@NotNull final HttpTestClient client) {
        return this.settled(client, this.project + "/problems");
    }

    /**
     * Reads a list of problems once the checks settled: waits for the checks, asks, and asks again while the answer
     * says it is still checking, a bounded number of times.
     *
     * @param client the person asking
     * @param path   the endpoint
     * @return the settled list
     */
    @NotNull
    JsonNode settled(@NotNull final HttpTestClient client, @NotNull final String path) {
        for (int attempt = 0; attempt < 10; attempt++) {
            this.await();
            final HttpTestClient.Answer answer = client.send("GET", path, null);
            assertThat(answer.status()).as(answer.body()).isEqualTo(200);
            if (!answer.tree().get("checking").booleanValue()) {
                return answer.tree();
            }
        }
        throw new AssertionError("The problems of " + path + " never settled");
    }

    /**
     * Waits until the checks ran.
     */
    public void await() {
        try {
            assertThat(this.checks.awaitIdle(Patience.of(Duration.ofSeconds(20))))
                    .as("the checks settle in time").isTrue();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for the checks", interrupted);
        }
    }
}
