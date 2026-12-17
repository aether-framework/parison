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
import de.splatgames.parison.server.content.archive.persistence.ProjectExportEntity;
import de.splatgames.parison.server.content.archive.persistence.ProjectExportRepository;
import de.splatgames.parison.server.content.archive.service.ArchiveService;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks over real HTTP that a format one module contributes to another module's document type is listed, saved in a
 * project's export settings, written beside the type's own format in one export, recognized when files come in, and
 * left out cleanly where the project does not use the contributing module.
 *
 * <p>The server loads Translation and the test-only module {@code test.contributor} of {@link ContributorFixture},
 * which contributes the format {@code tsv} to Translation's tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ContributedFormatsApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Reads JSON texts.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Translation's table type.
     */
    private static final String TABLE = "core.translation:table";

    /**
     * The signposts as Translation's CSV has them.
     */
    private static final String SIGNPOSTS = "key,en,de\nsign.harbor,Harbor,Hafen\n";

    /**
     * The signposts as the contributed TSV writes them.
     */
    private static final String SIGNPOSTS_TSV = "key\ten\tde\nsign.harbor\tHarbor\tHafen\n";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The person working with the project.
     */
    private HttpTestClient person;

    /**
     * The administrator, who creates further people.
     */
    private HttpTestClient admin;

    /**
     * Writes export log rows as an earlier version wrote them.
     */
    @Autowired
    private ProjectExportRepository exportRows;

    /**
     * Exports directly, to see the skipped contributions.
     */
    @Autowired
    private ArchiveService archives;

    /**
     * Finds accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * The username of the person working with the project.
     */
    private String username;

    /**
     * The path of the project under test, with one translation table named Signposts.
     */
    private String project;

    /**
     * Points the server at the directory with the two module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.username = "tove" + UUID.randomUUID().toString().substring(0, 6);
        this.person = this.admin.createUser(this.port, this.username);
        final HttpTestClient.Answer imported = this.importFiles(Map.of("Signposts.csv", text(SIGNPOSTS)));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        this.project = imported.location();
    }

    @Test
    @DisplayName("the module list names the contributed format under the host's type, with its contributor")
    void listsContributedFormats() {
        final JsonNode table = this.type("core.translation", "table");

        assertThat(table.get("formats").toString()).isEqualTo("[\"csv\",\"yaml-per-locale\"]");
        assertThat(table.get("contributedFormats").get(0).toString()).isEqualTo("{\"name\":\"tsv\",\"contributor\":"
                + "\"test.contributor\",\"displayName\":{\"text\":\"TSV (tab-separated)\",\"translations\":{"
                + "\"de\":\"TSV (tabulatorgetrennt)\",\"ja\":\"TSV（タブ区切り）\"}},\"description\":{\"text\":\"One "
                + "table with a column per language, separated by tabs\",\"translations\":{}},\"extension\":\".tsv\"}");
        assertThat(table.get("contributedFormats").findValuesAsString("name")).containsExactly("tsv", "speakers",
                "throws", "nothing", "stray", "lookup");
    }

    @Test
    @DisplayName("one export writes the type's own format and the contributed one, and each is recognized again")
    void exportsBothFormatsAndRecognizesEach() {
        final String csv = new String(LayoutImportApiTest.unzip(this.person.download("POST", this.project + "/export",
                null).body()).get("Signposts.csv"), StandardCharsets.UTF_8);
        this.enable(ContributorFixture.ID);
        final HttpTestClient.Answer saved = this.person.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"" + TABLE + "\":[\"csv\",\"tsv\"]}}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(saved.tree().get("effective").get(TABLE).toString()).isEqualTo("[\"csv\",\"tsv\"]");

        final Map<String, byte[]> exported = LayoutImportApiTest.unzip(this.person.download("POST",
                this.project + "/export", null).body());

        assertThat(exported).containsKey("Signposts.csv");
        assertThat(new String(exported.get("Signposts.tsv"), StandardCharsets.UTF_8)).isEqualTo(SIGNPOSTS_TSV);
        final JsonNode document = MAPPER.readTree(new String(exported.get("project.json"), StandardCharsets.UTF_8))
                .get("documents").get(0);
        assertThat(document.get("format").stringValue()).isEqualTo("csv");
        assertThat(document.get("files").toString()).isEqualTo("[\"Signposts.csv\",\"Signposts.tsv\"]");
        assertThat(document.get("formats").toString()).isEqualTo("[{\"name\":\"csv\",\"files\":[\"Signposts.csv\"]},"
                + "{\"name\":\"tsv\",\"files\":[\"Signposts.tsv\"]}]");

        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("From CSV.csv", exported.get("Signposts.csv"));
        files.put("From TSV.tsv", exported.get("Signposts.tsv"));
        final JsonNode preview = this.upload("/api/v1/projects/import-files/preview", files).tree();
        final Map<String, String> choices = new LinkedHashMap<>();
        preview.get("items").forEach(item -> choices.put(item.get("path").stringValue(),
                item.get("choice").stringValue()));
        assertThat(choices).containsExactly(Map.entry("From CSV.csv", TABLE + ":csv"),
                Map.entry("From TSV.tsv", TABLE + ":tsv"));

        final HttpTestClient.Answer copy = this.upload("/api/v1/projects/import-files", files);
        assertThat(copy.status()).as(copy.body()).isEqualTo(201);
        final Map<String, byte[]> again = LayoutImportApiTest.unzip(this.person.download("POST",
                copy.location() + "/export", null).body());
        assertThat(again).containsKey("From CSV.csv");
        assertThat(this.person.send("GET", copy.location(), null).tree().get("modules").toString())
                .as("the module whose format recognized a file comes along").contains(ContributorFixture.ID);
        // With the contributor on, Translation's CSV carries its column too; the table itself is the same.
        assertThat(new String(again.get("From TSV.csv"), StandardCharsets.UTF_8)).as("the TSV read back holds the "
                + "same table").isEqualTo(csv.replace("max_length", "max_length," + ContributorFixture.COLUMN)
                .replace("Hafen,,,", "Hafen,,,,"));
    }

    @Test
    @DisplayName("the export log keeps every format of a type, and the first one where it lists one per type")
    void logsEveryFormat() {
        this.enable(ContributorFixture.ID);
        this.person.download("POST", this.project + "/export", "{\"profile\":{\"" + TABLE + "\":[\"tsv\",\"csv\"]}}");
        this.person.download("POST", this.project + "/export", "{\"formats\":{\"" + TABLE + "\":\"none\"}}");

        final JsonNode exports = this.person.send("GET", "/api/v1/exports?projectId=" + this.projectId(), null)
                .tree();

        assertThat(exports.get(0).get("formats").toString()).isEqualTo("{\"" + TABLE + "\":\"none\","
                + "\"test.contributor:board\":\"none\",\"test.contributor:canvas\":\"none\","
                + "\"test.contributor:roster\":\"csv\",\"test.contributor:sheet\":\"manifest\"}");
        assertThat(exports.get(0).has("profile")).isFalse();
        assertThat(exports.get(1).get("formats").toString()).isEqualTo("{\"" + TABLE + "\":\"tsv\","
                + "\"test.contributor:board\":\"none\",\"test.contributor:canvas\":\"none\","
                + "\"test.contributor:roster\":\"csv\",\"test.contributor:sheet\":\"manifest\"}");
        assertThat(exports.get(1).get("profile").toString()).isEqualTo("{\"" + TABLE + "\":[\"tsv\",\"csv\"],"
                + "\"test.contributor:board\":[],\"test.contributor:canvas\":[],"
                + "\"test.contributor:roster\":[\"csv\"],\"test.contributor:sheet\":[\"manifest\"]}");
    }

    @Test
    @DisplayName("without the contributor in the project its format is kept in the settings but left out of exports")
    void leavesOutFormatsOfModulesTheProjectDoesNotUse() {
        final JsonNode before = this.person.send("GET", this.project + "/export-profile", null).tree();
        assertThat(before.get("formats").toString()).isEqualTo("{}");
        assertThat(before.get("effective").toString()).isEqualTo("{\"" + TABLE + "\":[\"csv\"]}");

        final HttpTestClient.Answer saved = this.person.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"" + TABLE + "\":[\"tsv\"]}}");

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(saved.tree().get("formats").toString()).isEqualTo("{\"" + TABLE + "\":[\"tsv\"]}");
        assertThat(saved.tree().get("effective").toString()).as("nothing of the saved choice is available, so the "
                + "type's first format").isEqualTo("{\"" + TABLE + "\":[\"csv\"]}");
        final Map<String, byte[]> exported = LayoutImportApiTest.unzip(this.person.download("POST",
                this.project + "/export", null).body());
        assertThat(exported).containsKey("Signposts.csv").doesNotContainKey("Signposts.tsv");
        final HttpTestClient.Download refused = this.person.download("POST", this.project + "/export",
                "{\"profile\":{\"" + TABLE + "\":[\"tsv\"]}}");
        assertThat(refused.status()).isEqualTo(422);
        assertThat(detail(refused)).isEqualTo("The format tsv of " + TABLE + " comes from the module "
                + ContributorFixture.ID + ", which the project does not use; turn the module on for the project or "
                + "choose another format");

        this.enable(ContributorFixture.ID);
        assertThat(this.person.send("GET", this.project + "/export-profile", null).tree().get("effective")
                .get(TABLE).toString()).as("the saved choice comes back with the module").isEqualTo("[\"tsv\"]");
    }

    @Test
    @DisplayName("refuses settings that name a format twice, an unknown format or type, and a type in both maps")
    void refusesInvalidChoices() {
        final HttpTestClient.Answer twice = this.person.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"" + TABLE + "\":[\"csv\",\"csv\"]}}");
        final HttpTestClient.Answer unknown = this.person.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"" + TABLE + "\":[\"xml\"]}}");
        final HttpTestClient.Answer type = this.person.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"core.translation:map\":[]}}");
        final HttpTestClient.Download both = this.person.download("POST", this.project + "/export",
                "{\"formats\":{\"" + TABLE + "\":\"csv\"},\"profile\":{\"" + TABLE + "\":[\"csv\"]}}");

        assertThat(twice.status()).isEqualTo(422);
        assertThat(twice.tree().get("detail").stringValue()).isEqualTo("The document type " + TABLE + " names the "
                + "format csv twice; name each format once");
        assertThat(unknown.status()).isEqualTo(422);
        assertThat(unknown.tree().get("detail").stringValue()).isEqualTo("The document type " + TABLE + " has no "
                + "format \"xml\"; choose one of csv, yaml-per-locale, tsv, speakers, throws, nothing, stray, lookup "
                + "or none");
        assertThat(type.status()).isEqualTo(422);
        assertThat(both.status()).isEqualTo(422);
        assertThat(detail(both)).isEqualTo("The document type " + TABLE + " is named in formats and in profile; "
                + "name it in one of them");
    }

    @Test
    @DisplayName("a contributed format that fails, returns nothing or writes elsewhere is left out, named, and not "
            + "logged")
    void containsFailingContributedFormats() throws IOException {
        this.enable(ContributorFixture.ID);

        try (ArchiveService.Export export = this.archives.export(UUID.fromString(this.projectId()), null,
                Map.of(TABLE, List.of("csv", "throws", "nothing", "stray")),
                this.users.findByUsername(this.username).orElseThrow(), null);
             InputStream archive = export.open()) {
            assertThat(LayoutImportApiTest.unzip(archive.readAllBytes())).containsKey("Signposts.csv")
                    .doesNotContainKeys("Signposts.bin", "Signposts.dat", "Signposts.log");
            assertThat(export.skippedContributions()).containsExactly(
                    new ArchiveService.Skipped(ContributorFixture.ID, "core.translation/table/throws"),
                    new ArchiveService.Skipped(ContributorFixture.ID, "core.translation/table/nothing"),
                    new ArchiveService.Skipped(ContributorFixture.ID, "core.translation/table/stray"));
            assertThat(export.skipped()).hasSize(3).allMatch(message -> message.contains("left out"));
        }
        final JsonNode logged = this.person.send("GET", "/api/v1/exports?projectId=" + this.projectId(), null).tree()
                .get(0);
        assertThat(logged.get("formats").get(TABLE).stringValue()).isEqualTo("csv");
        assertThat(logged.has("profile")).as("only csv was written").isFalse();
    }

    @Test
    @DisplayName("an import leaves out a file whose recognition fails, and blames the contributor for a failed read")
    void containsFailingRecognitionAndReading() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("Odd.stray", text("anything"));
        files.put("Lines.bad", text("anything"));
        final Map<String, JsonNode> items = new LinkedHashMap<>();
        this.upload("/api/v1/projects/import-files/preview", files).tree().get("items").forEach(item ->
                items.put(item.get("path").stringValue(), item));

        assertThat(items.get("Odd.stray").get("status").stringValue()).isEqualTo("unknown");
        assertThat(items.get("Lines.bad").get("choice").stringValue()).isEqualTo(TABLE + ":throws");
        final HttpTestClient.Answer imported = this.upload("/api/v1/projects/import-files", files);
        assertThat(imported.status()).isNotEqualTo(500);
        assertThat(imported.body()).contains("The module " + ContributorFixture.ID + " failed while it read the "
                + "file");
    }

    @Test
    @DisplayName("a contributed format sees only the documents the exporting person sees")
    void showsContributedFormatsOnlyVisibleDocuments() {
        this.enable(ContributorFixture.ID);
        final String folder = this.person.send("POST", this.project + "/folders", HttpTestClient.json(Map.of(
                "name", "Hidden"))).tree().get("id").stringValue();
        this.roster("Crew", null);
        this.roster("Secret cast", folder);
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.person.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> access = new LinkedHashMap<>();
        access.put("view", Map.of("restricted", true, "people", List.of()));
        access.put("change", null);
        access.put("version", version);
        assertThat(this.person.send("PUT", path, HttpTestClient.json(access)).status()).isEqualTo(200);
        final HttpTestClient viewer = this.member("VIEWER");
        final String body = "{\"profile\":{\"" + TABLE + "\":[\"speakers\"]}}";

        final Map<String, byte[]> owners = LayoutImportApiTest.unzip(this.person.download("POST",
                this.project + "/export", body).body());
        final Map<String, byte[]> viewers = LayoutImportApiTest.unzip(viewer.download("POST",
                this.project + "/export", body).body());

        assertThat(new String(owners.get("Signposts.txt"), StandardCharsets.UTF_8)).isEqualTo("Crew\nSecret cast\n");
        assertThat(new String(viewers.get("Signposts.txt"), StandardCharsets.UTF_8)).isEqualTo("Crew\n");
    }

    @Test
    @DisplayName("saving one type keeps the others, and saving all keeps the types of modules that are off")
    void keepsOtherTypesWhenSaving() {
        this.enable(ContributorFixture.ID);
        final HttpTestClient.Answer roster = this.person.send("PUT", this.project + "/export-profile/"
                + ContributorFixture.ID + ":roster", "{\"formats\":[]}");
        assertThat(roster.status()).as(roster.body()).isEqualTo(200);
        final HttpTestClient.Answer table = this.person.send("PUT", this.project + "/export-profile/" + TABLE,
                "{\"formats\":[\"tsv\"]}");
        assertThat(table.tree().get("formats").toString()).isEqualTo("{\"" + TABLE + "\":[\"tsv\"],\""
                + ContributorFixture.ID + ":roster\":[]}");

        assertThat(this.person.send("DELETE", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(204);
        final HttpTestClient.Answer all = this.person.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"" + TABLE + "\":[\"csv\"]}}");

        assertThat(all.status()).as(all.body()).isEqualTo(200);
        assertThat(all.tree().get("formats").toString()).isEqualTo("{\"" + TABLE + "\":[\"csv\"],\""
                + ContributorFixture.ID + ":roster\":[]}");
    }

    @Test
    @DisplayName("a viewer reads the settings but may not save them, and a stranger sees no project")
    void guardsTheSettings() {
        final HttpTestClient viewer = this.member("VIEWER");
        final HttpTestClient stranger = this.admin.createUser(this.port, "ilse" + UUID.randomUUID().toString()
                .substring(0, 6));

        assertThat(viewer.send("GET", this.project + "/export-profile", null).status()).isEqualTo(200);
        assertThat(viewer.send("PUT", this.project + "/export-profile", "{\"formats\":{}}").status())
                .isEqualTo(403);
        assertThat(viewer.send("PUT", this.project + "/export-profile/" + TABLE, "{\"formats\":[]}").status())
                .isEqualTo(403);
        assertThat(stranger.send("GET", this.project + "/export-profile", null).status()).isEqualTo(404);
        assertThat(stranger.send("PUT", this.project + "/export-profile/" + TABLE, "{\"formats\":[]}").status())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("the export log lists a row written with one format name per type as before")
    void readsOlderLogRows() {
        final UUID user = this.users.findByUsername(this.username).orElseThrow().id();
        this.exportRows.save(new ProjectExportEntity(UUID.randomUUID(), UUID.fromString(this.projectId()), user, null,
                "{\"" + TABLE + "\":\"yaml-per-locale\"}", Instant.now()));

        final JsonNode logged = this.person.send("GET", "/api/v1/exports?projectId=" + this.projectId(), null).tree()
                .get(0);

        assertThat(logged.get("formats").toString()).isEqualTo("{\"" + TABLE + "\":\"yaml-per-locale\"}");
        assertThat(logged.has("profile")).isFalse();
    }

    /**
     * Adds a new person to the project under test.
     *
     * @param role the role
     * @return their browser
     */
    @NotNull
    private HttpTestClient member(@NotNull final String role) {
        final String name = "vera" + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient browser = this.admin.createUser(this.port, name);
        assertThat(this.person.send("PUT", this.project + "/members/" + name, HttpTestClient.json(Map.of("role",
                role))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Creates a roster of the contributor fixture with one member.
     *
     * @param name   the roster's name
     * @param folder the folder's id, or {@code null} at the top
     */
    private void roster(@NotNull final String name, @org.jetbrains.annotations.Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "roster");
        body.put("name", name);
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.person.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    /**
     * Returns the id of the project under test.
     *
     * @return the id from its path
     */
    @NotNull
    private String projectId() {
        return this.project.substring(this.project.lastIndexOf('/') + 1);
    }

    /**
     * Enables a module in the project under test.
     *
     * @param module the module id
     */
    private void enable(@NotNull final String module) {
        final HttpTestClient.Answer enabled = this.person.send("PUT", this.project + "/modules/" + module, null);
        assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
    }

    /**
     * Finds a document type in the module list.
     *
     * @param module the module id
     * @param name   the type's name
     * @return the type's description
     */
    @NotNull
    private JsonNode type(@NotNull final String module, @NotNull final String name) {
        for (final JsonNode installed : this.person.send("GET", "/api/v1/modules", null).tree()) {
            if (module.equals(installed.get("id").stringValue())) {
                for (final JsonNode document : installed.get("documents")) {
                    if (name.equals(document.get("name").stringValue())) {
                        return document;
                    }
                }
            }
        }
        throw new AssertionError("No document type " + module + ":" + name);
    }

    /**
     * Brings files into a new project.
     *
     * @param files the files by path
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer importFiles(@NotNull final Map<String, byte[]> files) {
        return this.upload("/api/v1/projects/import-files", files);
    }

    /**
     * Sends files as a ZIP in multipart form data, without choices.
     *
     * @param path  the path
     * @param files the files by path
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer upload(@NotNull final String path, @NotNull final Map<String, byte[]> files) {
        final String boundary = "parison-" + UUID.randomUUID();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; "
                + "filename=\"upload.zip\"\r\nContent-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(LayoutImportApiTest.zip(files));
        body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"choices\"\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n{}\r\n--" + boundary + "--\r\n")
                .getBytes(StandardCharsets.UTF_8));
        return this.person.upload(path, "multipart/form-data; boundary=" + boundary, body.toByteArray());
    }

    /**
     * Reads the detail of a refused download.
     *
     * @param download the refused download
     * @return the problem's detail
     */
    @NotNull
    private static String detail(@NotNull final HttpTestClient.Download download) {
        return MAPPER.readTree(new String(download.body(), StandardCharsets.UTF_8)).get("detail").stringValue();
    }

    /**
     * Encodes a text as UTF-8.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] text(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
