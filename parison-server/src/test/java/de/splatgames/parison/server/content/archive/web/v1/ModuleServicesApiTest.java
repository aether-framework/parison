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
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks over real HTTP that one module reads another module's data through the other module's service, as the
 * person on whose behalf it runs may see it, and that the data a module keeps inside another module's documents is
 * migrated by its own fixes and kept through everything the host does.
 *
 * <p>The server loads Translation and the test-only module {@code test.contributor} of {@link ContributorFixture},
 * whose formats ask Translation's service {@code core.translation/strings@1} and which keeps the payload
 * {@value ContributorFixture#NOTE} on entries of Translation's tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ModuleServicesApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Reads and writes JSON texts.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Translation's table type.
     */
    private static final String TABLE = "core.translation:table";

    /**
     * The signposts as Translation's CSV has them.
     */
    private static final String SIGNPOSTS = "key,en,de\nsign.harbor,Harbor,Hafen\ncast.bram,Bram's line,\n";

    /**
     * The payload of the contributor fixture as its data version 1 wrote it.
     */
    private static final String NOTE_V1 = "{\"$payload\":\"" + ContributorFixture.NOTE + "\",\"version\":1,"
            + "\"data\":{\"text\":\"Bram says it\"}}";

    /**
     * The same payload in the fixture's current data version 2.
     */
    private static final String NOTE_V2 = "{\"$payload\":\"" + ContributorFixture.NOTE + "\",\"version\":2,"
            + "\"data\":{\"note\":\"Bram says it\"}}";

    /**
     * A payload of a module that is not installed.
     */
    private static final String GONE = "{\"$payload\":\"gone.module:thing\",\"version\":3,\"data\":{\"x\":[1,2]}}";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The person working with the project, its owner.
     */
    private HttpTestClient person;

    /**
     * The administrator, who creates further people.
     */
    private HttpTestClient admin;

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
        this.person = this.admin.createUser(this.port, "ines" + UUID.randomUUID().toString().substring(0, 6));
        final HttpTestClient.Answer imported = this.upload(Map.of("Signposts.csv",
                SIGNPOSTS.getBytes(StandardCharsets.UTF_8)));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        this.project = imported.location();
        final HttpTestClient.Answer enabled = this.person.send("PUT", this.project + "/modules/"
                + ContributorFixture.ID, null);
        assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
    }

    @Test
    @DisplayName("a contributed format finds strings through Translation's service, and a hidden table does not exist")
    void readsThroughTheServiceAsThePersonSees() {
        final String folder = this.person.send("POST", this.project + "/folders", HttpTestClient.json(Map.of(
                "name", "Hidden"))).tree().get("id").stringValue();
        final String secret = this.table("Secret", folder);
        this.replace(secret, "{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":[{\"id\":"
                + "\"019a0000-0000-7000-8000-000000000009\",\"key\":\"sign.harbor\",\"texts\":{\"en\":{\"text\":"
                + "\"Secret harbor\"}}}]}");
        this.restrict(folder);
        final HttpTestClient viewer = this.member("VIEWER");
        final String body = "{\"profile\":{\"" + TABLE + "\":[\"" + ContributorFixture.LOOKUP + "\"]}}";

        final Map<String, byte[]> owners = LayoutImportApiTest.unzip(this.person.download("POST",
                this.project + "/export", body).body());
        final Map<String, byte[]> viewers = LayoutImportApiTest.unzip(viewer.download("POST",
                this.project + "/export", body).body());

        final String ownersLines = text(owners.get("Signposts.lines"));
        final String viewersLines = text(viewers.get("Signposts.lines"));
        assertThat(ownersLines.lines().filter(line -> line.contains("\tsign.harbor\t")).toList()).satisfiesExactly(
                line -> assertThat(line).isEqualTo("Secret\tsign.harbor\tSecret harbor\tde=MISSING"),
                line -> assertThat(line).startsWith("Signposts\tsign.harbor\tHarbor\tde="));
        assertThat(viewersLines.lines().filter(line -> line.contains("\tsign.harbor\t")).toList())
                .singleElement().satisfies(line -> assertThat(line).startsWith("Signposts\tsign.harbor\tHarbor\tde="));
        assertThat(viewersLines).doesNotContain("Secret");
        assertThat(viewersLines.lines().filter(line -> line.contains("\tcast.bram\t")).toList()).singleElement()
                .satisfies(line -> assertThat(line).startsWith("Signposts\tcast.bram\tBram's line\tde=MISSING"));
    }

    @Test
    @DisplayName("a module's own format finds the service while Translation is on, and works on without it")
    void findsNothingWithoutTheHost() {
        final String roster = this.roster();
        this.replace(roster, "{\"members\":[{\"name\":\"Bram\",\"speaker\":\"Bram\"}]}", 1);
        final String body = "{\"profile\":{\"" + ContributorFixture.ID + ":roster\":[\"lines\"]}}";

        final Map<String, byte[]> withTranslation = LayoutImportApiTest.unzip(this.person.download("POST",
                this.project + "/export", body).body());
        assertThat(this.person.send("DELETE", this.project + "/modules/core.translation", null).status())
                .isEqualTo(204);
        final Map<String, byte[]> without = LayoutImportApiTest.unzip(this.person.download("POST",
                this.project + "/export", body).body());

        assertThat(text(withTranslation.get("Cast.lines"))).isEqualTo("Bram\tBram's line\n");
        assertThat(text(without.get("Cast.lines"))).isEqualTo("no strings\n");
    }

    @Test
    @DisplayName("an outdated payload stays untouched while its contributor is off, through reads and saves")
    void keepsPayloadsWhileTheContributorIsOff() {
        final String signposts = this.signposts();
        assertThat(this.person.send("DELETE", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(204);
        this.withContributions(signposts, List.of(NOTE_V1, GONE));

        assertThat(this.contributions(signposts)).isEqualTo("[" + NOTE_V1 + "," + GONE + "]");
        final JsonNode off = this.person.send("GET", this.project + "/documents/" + signposts, null).tree();
        this.replace(signposts, off.get("content").toString());
        assertThat(this.contributions(signposts)).as("a save while it is off keeps it as it is")
                .isEqualTo("[" + NOTE_V1 + "," + GONE + "]");
    }

    @Test
    @DisplayName("a read answers a payload migrated without writing, an export sees it, and a save stores it")
    void migratesPayloadsForReadsAndStoresThemOnSave() {
        final String signposts = this.signposts();
        assertThat(this.person.send("DELETE", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(204);
        this.withContributions(signposts, List.of(NOTE_V1, GONE));
        assertThat(this.person.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        final long stored = this.version(signposts);

        assertThat(this.contributions(signposts)).isEqualTo("[" + NOTE_V2 + "," + GONE + "]");
        assertThat(this.version(signposts)).as("a read never writes").isEqualTo(stored);
        final String body = "{\"profile\":{\"" + TABLE + "\":[\"" + ContributorFixture.LOOKUP + "\"]}}";
        final String lines = text(LayoutImportApiTest.unzip(this.person.download("POST", this.project + "/export",
                body).body()).get("Signposts.lines"));
        assertThat(lines.lines().filter(line -> line.contains("\tcast.bram\t")).toList()).singleElement()
                .satisfies(line -> assertThat(line).endsWith("\tnote@2={\"note\":\"Bram says it\"}"));
        assertThat(this.version(signposts)).as("an export never writes").isEqualTo(stored);

        this.withContributions(signposts, List.of(NOTE_V1, GONE));

        assertThat(this.version(signposts)).isEqualTo(stored + 1);
        assertThat(this.person.send("DELETE", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(204);
        assertThat(this.contributions(signposts)).as("the save stored the migration")
                .isEqualTo("[" + NOTE_V2 + "," + GONE + "]");
    }

    @Test
    @DisplayName("a value of the payload's form where the host's codec declares no payload is never migrated")
    void leavesPayloadShapedDataElsewhere() {
        final String signposts = this.signposts();
        final ObjectNode content = (ObjectNode) this.person.send("GET", this.project + "/documents/" + signposts,
                null).tree().get("content");
        ((ObjectNode) content.get("entries").get(1)).set("memo", MAPPER.readTree(NOTE_V1));
        this.replace(signposts, content.toString());

        final JsonNode read = this.person.send("GET", this.project + "/documents/" + signposts, null).tree();

        assertThat(read.get("content").get("entries").get(1).get("memo").toString()).isEqualTo(NOTE_V1);
    }

    /**
     * Returns the stored version of a document of the project under test.
     *
     * @param document the document's id
     * @return the version its summary reports
     */
    private long version(@NotNull final String document) {
        return this.person.send("GET", this.project + "/documents/" + document, null).tree().get("summary")
                .get("version").longValue();
    }

    @Test
    @DisplayName("payloads go out with the archive and come back in, an older one migrated on import")
    void keepsPayloadsThroughExportAndImport() {
        final String signposts = this.signposts();
        this.withContributions(signposts, List.of(NOTE_V1, GONE));
        final Map<String, byte[]> archive = LayoutImportApiTest.unzip(this.person.download("POST",
                this.project + "/export", null).body());
        final String data = ".parison/documents/" + signposts + ".json";
        assertThat(MAPPER.readTree(text(archive.get(data))).get("entries").get(1).get("contributions").toString())
                .isEqualTo("[" + NOTE_V2 + "," + GONE + "]");

        final String copy = this.importArchive(archive);

        assertThat(this.contributions(copy, this.onlyTable(copy))).isEqualTo("[" + NOTE_V2 + "," + GONE + "]");

        final ObjectNode older = (ObjectNode) MAPPER.readTree(text(archive.get(data)));
        final ArrayNode contributions = (ArrayNode) older.get("entries").get(1).get("contributions");
        contributions.set(0, MAPPER.readTree(NOTE_V1));
        final Map<String, byte[]> changed = new LinkedHashMap<>(archive);
        changed.put(data, MAPPER.writeValueAsString(older).getBytes(StandardCharsets.UTF_8));

        final String fromOlder = this.importArchive(changed);

        assertThat(this.contributions(fromOlder, this.onlyTable(fromOlder)))
                .isEqualTo("[" + NOTE_V2 + "," + GONE + "]");
    }

    /**
     * Returns the id of the Signposts table.
     *
     * @return the id
     */
    @NotNull
    private String signposts() {
        return this.onlyTable(this.project);
    }

    /**
     * Returns the id of the one table of a project.
     *
     * @param project the project's path
     * @return the id
     */
    @NotNull
    private String onlyTable(@NotNull final String project) {
        for (final JsonNode document : this.person.send("GET", project + "/documents", null).tree()) {
            final JsonNode summary = document.has("summary") ? document.get("summary") : document;
            if ("core.translation".equals(summary.get("module").stringValue())) {
                return summary.get("id").stringValue();
            }
        }
        throw new AssertionError("The project " + project + " has no table");
    }

    /**
     * Puts payloads on the second entry of the Signposts table, {@code cast.bram}.
     *
     * @param table         the table's id
     * @param contributions the payloads as stored JSON
     */
    private void withContributions(@NotNull final String table, @NotNull final List<String> contributions) {
        final ObjectNode content = (ObjectNode) this.person.send("GET", this.project + "/documents/" + table, null)
                .tree().get("content");
        final ArrayNode list = ((ObjectNode) content.get("entries").get(1)).putArray("contributions");
        for (final String contribution : contributions) {
            list.add(MAPPER.readTree(contribution));
        }
        this.replace(table, content.toString());
    }

    /**
     * Reads the payloads of the second entry of a table of the project under test.
     *
     * @param table the table's id
     * @return the payloads as compact JSON
     */
    @NotNull
    private String contributions(@NotNull final String table) {
        return this.contributions(this.project, table);
    }

    /**
     * Reads the payloads of the second entry of a table.
     *
     * @param project the project's path
     * @param table   the table's id
     * @return the payloads as compact JSON
     */
    @NotNull
    private String contributions(@NotNull final String project, @NotNull final String table) {
        final HttpTestClient.Answer read = this.person.send("GET", project + "/documents/" + table, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().get("content").get("entries").get(1).get("contributions").toString();
    }

    /**
     * Replaces the content of a table.
     *
     * @param table   the table's id
     * @param content the new content
     */
    private void replace(@NotNull final String table, @NotNull final String content) {
        this.replace(table, content, 5);
    }

    /**
     * Replaces the content of a document.
     *
     * @param document    the document's id
     * @param content     the new content
     * @param dataVersion the data version of the content
     */
    private void replace(@NotNull final String document, @NotNull final String content, final int dataVersion) {
        final String path = this.project + "/documents/" + document;
        final long version = this.person.send("GET", path, null).tree().get("summary").get("version").longValue();
        final HttpTestClient.Answer saved = this.person.send("PUT", path + "/content", "{\"dataVersion\":"
                + dataVersion + ",\"content\":" + content + ",\"version\":" + version + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Creates a translation table.
     *
     * @param name   the name
     * @param folder the folder's id, or {@code null} for the top
     * @return the new table's id
     */
    @NotNull
    private String table(@NotNull final String name, @Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", "core.translation");
        body.put("type", "table");
        body.put("name", name);
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.person.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Creates the roster Cast of the contributor fixture.
     *
     * @return the roster's id
     */
    @NotNull
    private String roster() {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "roster");
        body.put("name", "Cast");
        final HttpTestClient.Answer created = this.person.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Restricts who sees a folder to its owner.
     *
     * @param folder the folder's id
     */
    private void restrict(@NotNull final String folder) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.person.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> access = new LinkedHashMap<>();
        access.put("view", Map.of("restricted", true, "people", List.of()));
        access.put("change", null);
        access.put("version", version);
        assertThat(this.person.send("PUT", path, HttpTestClient.json(access)).status()).isEqualTo(200);
    }

    /**
     * Adds a new person to the project under test.
     *
     * @param role the role
     * @return their browser
     */
    @NotNull
    private HttpTestClient member(@NotNull final String role) {
        final String name = "olaf" + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient browser = this.admin.createUser(this.port, name);
        assertThat(this.person.send("PUT", this.project + "/members/" + name, HttpTestClient.json(Map.of("role",
                role))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Imports an archive as a new project.
     *
     * @param archive the archive's entries
     * @return the new project's path
     */
    @NotNull
    private String importArchive(@NotNull final Map<String, byte[]> archive) {
        final HttpTestClient.Answer imported = this.person.upload("/api/v1/projects/import", "application/zip",
                LayoutImportApiTest.zip(archive));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        return imported.location();
    }

    /**
     * Brings files into a new project.
     *
     * @param files the files by path
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer upload(@NotNull final Map<String, byte[]> files) {
        final String boundary = "parison-" + UUID.randomUUID();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; "
                + "filename=\"upload.zip\"\r\nContent-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(LayoutImportApiTest.zip(files));
        body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"choices\"\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n{}\r\n--" + boundary + "--\r\n")
                .getBytes(StandardCharsets.UTF_8));
        return this.person.upload("/api/v1/projects/import-files", "multipart/form-data; boundary=" + boundary,
                body.toByteArray());
    }

    /**
     * Decodes UTF-8 bytes.
     *
     * @param bytes the bytes, which must be there
     * @return the text
     */
    @NotNull
    private static String text(@Nullable final byte[] bytes) {
        assertThat(bytes).isNotNull();
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
