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

package de.splatgames.parison.server.content.archive.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.archive.service.ArchiveService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ExtensionFixtures;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP that an export gives a host's format the contributions of exactly the modules enabled in the
 * project, lets a contribution read its own module's documents, and reports a failing contribution instead of failing
 * the export.
 *
 * <p>The modules are fixtures compiled apart from the tests: the map editor {@code acme.maps}, whose export format
 * asks contributed spawn kinds to describe each spawn point, the NPC module {@code acme.npc}, which names the cast
 * document a spawn point's character is in, and {@code acme.faulty}, whose spawn kind always throws.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ArchiveExtensionsApiTest {

    /**
     * The directory with the fixture module jars.
     */
    private static final Path MODULES = modulesDirectory();

    /**
     * Numbers the projects of the tests, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The archive path of the map's export file: the format writes one file, so it is named after the document.
     */
    private static final String SPAWNS = "Village.txt";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Exports projects directly, to see the skipped contributions.
     */
    @Autowired
    private ArchiveService archives;

    /**
     * Finds the administrator's account.
     */
    @Autowired
    private UserRepository users;

    /**
     * Sends the requests.
     */
    private HttpTestClient http;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * Points the server at the directory with the fixture modules.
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
        this.project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Village " + RUN.incrementAndGet()))).location();
        this.enable("acme.maps");
        this.document("acme.maps", "map", "Village", "{\"spawns\":[\"Bram\",\"chest\"]}");
    }

    @Test
    @DisplayName("a host's export has no contributions of modules that are not enabled in the project")
    void leavesOutModulesNotEnabled() {
        assertThat(this.exported().get(SPAWNS)).isEqualTo("Bram\nchest\n");
    }

    @Test
    @DisplayName("a contribution of an enabled module joins the export and reads its own module's documents")
    void addsContributionsOfEnabledModules() {
        this.enable("acme.npc");
        this.document("acme.npc", "cast", "Villagers", "{\"names\":[\"Bram\",\"Ilse\"]}");

        assertThat(this.exported().get(SPAWNS)).isEqualTo("Bram npc=Villagers\nchest\n");
    }

    @Test
    @DisplayName("a failing contribution is left out and reported, and the export goes on")
    void reportsFailingContributions() throws IOException {
        this.enable("acme.npc");
        this.enable("acme.faulty");
        this.document("acme.npc", "cast", "Villagers", "{\"names\":[\"Bram\"]}");
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final UUID projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));

        try (ArchiveService.Export export = this.archives.export(projectId, null, admin, null);
             InputStream archive = export.open()) {

            assertThat(unzip(archive.readAllBytes()).get(SPAWNS)).isEqualTo("Bram npc=Villagers\nchest\n");
            assertThat(export.skipped()).containsExactly("The contribution of acme.faulty to "
                    + "acme.maps/spawn-kinds@1 failed: java.lang.IllegalStateException: broken kind");
            assertThat(export.skippedContributions())
                    .containsExactly(new ArchiveService.Skipped("acme.faulty", "acme.maps/spawn-kinds@1"));
        }
    }

    @Test
    @DisplayName("the download names each failed contribution in a header, and a clean one names none")
    void namesFailingContributionsInTheDownload() {
        this.enable("acme.npc");
        this.document("acme.npc", "cast", "Villagers", "{\"names\":[\"Bram\"]}");
        final HttpResponse<String> clean = this.http.exchange("POST", this.project + "/export", Map.of());
        assertThat(clean.statusCode()).isEqualTo(200);
        assertThat(clean.headers().allValues("Parison-Skipped-Contribution")).isEmpty();

        this.enable("acme.faulty");
        final HttpResponse<String> faulty = this.http.exchange("POST", this.project + "/export", Map.of());

        assertThat(faulty.statusCode()).isEqualTo(200);
        assertThat(faulty.headers().allValues("Parison-Skipped-Contribution"))
                .containsExactly("acme.faulty acme.maps/spawn-kinds@1");
    }

    @Test
    @DisplayName("the module list names the extension points a module offers and the modules it adds to")
    void listsExtensionPointsAndIntegrations() {
        final JsonNode modules = this.http.send("GET", "/api/v1/modules", null).tree();
        JsonNode maps = null;
        JsonNode npc = null;
        for (final JsonNode module : modules) {
            if ("acme.maps".equals(module.get("id").stringValue())) {
                maps = module;
            } else if ("acme.npc".equals(module.get("id").stringValue())) {
                npc = module;
            }
        }
        assertThat(maps).isNotNull();
        assertThat(npc).isNotNull();
        assertThat(maps.get("extensionPoints").toString()).contains("\"acme.maps/spawn-kinds@1\"");
        assertThat(maps.has("integrations")).isFalse();
        assertThat(npc.get("integrations").toString())
                .isEqualTo("[{\"module\":\"acme.maps\",\"active\":true,\"points\":[\"acme.maps/spawn-kinds@1\"]}]");
    }

    @Test
    @DisplayName("a module with an optional dependency is enabled in a project without that dependency")
    void enablesWithoutOptionalDependency() {
        final String other = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Cast only " + RUN.incrementAndGet()))).location();

        assertThat(this.http.send("PUT", other + "/modules/acme.npc", null).status()).isEqualTo(200);
        assertThat(this.http.send("DELETE", other + "/modules/acme.npc", null).status()).isEqualTo(204);
    }

    /**
     * Enables a module in the project under test.
     *
     * @param module the module id
     */
    private void enable(@NotNull final String module) {
        final HttpTestClient.Answer enabled = this.http.send("PUT", this.project + "/modules/" + module, null);
        assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
    }

    /**
     * Creates a document in the project under test and stores its content.
     *
     * @param module  the module id
     * @param type    the document type name
     * @param name    the document name
     * @param content the content as JSON
     */
    private void document(@NotNull final String module,
                          @NotNull final String type,
                          @NotNull final String name,
                          @NotNull final String content) {
        final String document = this.http.send("POST", this.project + "/documents", HttpTestClient.json(Map.of(
                "module", module, "type", type, "name", name))).location();
        final HttpTestClient.Answer stored = this.http.send("PUT", document + "/content",
                "{\"dataVersion\":1,\"content\":" + content + ",\"version\":0}");
        assertThat(stored.status()).as(stored.body()).isEqualTo(200);
    }

    /**
     * Exports the project under test over HTTP.
     *
     * @return the archive's entries by path
     */
    @NotNull
    private Map<String, String> exported() {
        final HttpTestClient.Download download = this.http.download("POST", this.project + "/export", null);
        assertThat(download.status()).isEqualTo(200);
        return unzip(download.body());
    }

    /**
     * Reads the entries of an archive as text.
     *
     * @param archive the archive bytes
     * @return the entries by path, in archive order
     */
    @NotNull
    private static Map<String, String> unzip(@NotNull final byte[] archive) {
        final Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }

    /**
     * Builds the fixture module jars into a directory of their own.
     *
     * @return the directory
     */
    @NotNull
    private static Path modulesDirectory() {
        final Path directory = Path.of("target", "extension-archive-modules");
        ExtensionFixtures.jar(directory, "maps.jar", ExtensionFixtures.MAPS, "acme.maps", "acme.maps.api");
        ExtensionFixtures.jar(directory, "npc.jar", ExtensionFixtures.NPC, "acme.npc");
        ExtensionFixtures.jar(directory, "faulty.jar", ExtensionFixtures.FAULTY, "acme.faulty");
        return directory;
    }
}
