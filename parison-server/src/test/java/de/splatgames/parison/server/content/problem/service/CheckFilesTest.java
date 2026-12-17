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

package de.splatgames.parison.server.content.problem.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Tests that checks read only the files every member of a project may see, by their path from the top.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class CheckFilesTest {

    /**
     * Numbers the projects of this class.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The reader under test.
     */
    @Autowired
    private CheckFiles files;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * The project's path.
     */
    private String project;

    /**
     * The project's id.
     */
    private UUID projectId;

    /**
     * Creates the test.
     */
    CheckFilesTest() {
    }

    /**
     * Creates a project with an open folder {@code UI/Fonts}, a folder {@code Secret} whose view is restricted with a
     * folder below it, and files in each and at the top.
     */
    @BeforeEach
    void setUp() {
        final String suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Check files " + suffix))).location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        final String ui = this.folder(null, "UI");
        final String fonts = this.folder(ui, "Fonts");
        final String secret = this.folder(null, "Secret");
        final String inner = this.folder(secret, "Inner");
        this.upload("readme.txt", "top", null);
        this.upload("ui.json", "{}", ui);
        this.upload("font_en.fnt", "glyphs", fonts);
        this.upload("plan.txt", "hidden plan", secret);
        this.upload("deep.txt", "hidden deep", inner);
        this.restrict(secret);
    }

    @Test
    @DisplayName("lists the files every member sees by their path, and none in or below a restricted folder")
    void listsVisible() {
        final Map<String, AssetStore.Asset> listed = this.files.open(this.projectId);

        assertThat(listed).containsOnlyKeys("readme.txt", "ui/ui.json", "ui/fonts/font_en.fnt");
    }

    @Test
    @DisplayName("reads a visible file by its path in any case and never a hidden one")
    void readsVisible() {
        final Map<String, AssetStore.Asset> listed = this.files.open(this.projectId);

        assertThat(this.read(listed, "UI/Fonts/font_en.fnt")).contains("glyphs");
        assertThat(this.read(listed, "readme.txt")).contains("top");
        assertThat(this.read(listed, "Secret/plan.txt")).isEmpty();
        assertThat(this.read(listed, "Secret/Inner/deep.txt")).isEmpty();
        assertThat(this.read(listed, "UI/../Secret/plan.txt")).isEmpty();
    }

    /**
     * Reads a file by its path as the check context does.
     *
     * @param listed the listed files
     * @param path   the path
     * @return the text of the file, or empty
     */
    @NotNull
    private Optional<String> read(@NotNull final Map<String, AssetStore.Asset> listed, @NotNull final String path) {
        return ProjectPaths.resolve("", path)
                .map(ProjectPaths::key).map(listed::get)
                .flatMap(this.files::read).map(bytes -> new String(bytes, StandardCharsets.UTF_8));
    }

    /**
     * Creates a folder.
     *
     * @param parent the folder to create it in, or {@code null} for the top
     * @param name   its name
     * @return its id
     */
    @NotNull
    private String folder(@Nullable final String parent, @NotNull final String name) {
        final Map<String, Object> body = new HashMap<>();
        body.put("parent", parent);
        body.put("name", name);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Restricts who sees a folder.
     *
     * @param folder the folder's id
     */
    private void restrict(@NotNull final String folder) {
        final long version = this.owner.send("GET", this.project + "/folders", null).tree().get("folders")
                .valueStream().filter(entry -> entry.get("id").stringValue().equals(folder)).findFirst()
                .orElseThrow().get("version").longValue();
        final Map<String, Object> view = Map.of("restricted", true, "teams", List.of(), "people",
                List.of());
        final HttpTestClient.Answer set = this.owner.send("PUT", this.project + "/folders/" + folder + "/access",
                HttpTestClient.json(Map.of("view", view, "version", version)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Uploads a file.
     *
     * @param name   its name
     * @param text   its content
     * @param folder its folder's id, or {@code null} for the top
     */
    private void upload(@NotNull final String name, @NotNull final String text, @Nullable final String folder) {
        final String boundary = "cf" + RUN.get();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (folder != null) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"folder\"\r\n\r\n" + folder
                    + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(text.getBytes(StandardCharsets.UTF_8));
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer added = this.owner.upload(this.project + "/assets",
                "multipart/form-data; boundary=" + boundary, body.toByteArray());
        assertThat(added.status()).as(added.body()).isEqualTo(201);
    }
}
