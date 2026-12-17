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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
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

/**
 * Brings directory layouts with Translation and roster files into new projects over real HTTP: the preview, the
 * choices, the import, kept files, and the refusals that keep a hostile upload out.
 *
 * <p>The server loads two real module jars: Translation, and the test-only module {@code test.contributor} of
 * {@link ContributorFixture}, whose CSV rosters claim some of the files Translation claims too, and whose integration
 * adds a column to Translation's CSV export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class LayoutImportApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * The choice key of the contributor fixture's CSV roster format.
     */
    private static final String ROSTER_CSV = ContributorFixture.ID + ":roster:csv";

    /**
     * The path of the preview.
     */
    private static final String PREVIEW = "/api/v1/projects/import-files/preview";

    /**
     * The path of the import.
     */
    private static final String IMPORT = "/api/v1/projects/import-files";

    /**
     * The bytes of a small picture no module reads.
     */
    private static final byte[] LOGO = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 1, 2, 3};

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The person bringing files in.
     */
    private HttpTestClient person;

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
    void signIn() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.person = admin.createUser(this.port, "sven" + UUID.randomUUID().toString().substring(0, 6));
    }

    @Test
    @DisplayName("previews nested Translation and roster files, unknown files, empty folders and the zipped folder")
    void previewsAMixedLayout() {
        final JsonNode preview = this.preview(starely(), Map.of());

        assertThat(preview.get("kind").stringValue()).isEqualTo("layout");
        assertThat(preview.get("suggestedName").stringValue()).isEqualTo("starely");
        assertThat(texts(preview.get("folders"))).containsExactly("Chapters", "Chapters/02 The Coast", "Sonnenbach");
        assertThat(preview.get("systemFiles").intValue()).isEqualTo(2);
        assertThat(preview.get("problem").isNull()).isTrue();
        final Map<String, JsonNode> items = items(preview);
        assertThat(items.keySet()).containsExactly("Art/logo.png", "Sonnenbach/Dialogue",
                "Sonnenbach/Characters.csv", "Sonnenbach/Signposts.csv", "notes.txt");
        assertThat(items.get("Sonnenbach/Dialogue").get("directory").booleanValue()).isTrue();
        assertThat(items.get("Sonnenbach/Dialogue").get("choice").stringValue())
                .isEqualTo("core.translation:table:yaml-per-locale");
        assertThat(items.get("Sonnenbach/Signposts.csv").get("name").stringValue()).isEqualTo("Signposts");
        assertThat(items.get("Sonnenbach/Signposts.csv").get("choice").stringValue())
                .isEqualTo("core.translation:table:csv");
        assertThat(items.get("Sonnenbach/Characters.csv").get("choice").stringValue()).isEqualTo(ROSTER_CSV);
        assertThat(items.get("Art/logo.png").get("status").stringValue()).isEqualTo("unknown");
        assertThat(items.get("Art/logo.png").get("choice").stringValue()).isEqualTo("skip");
        assertThat(preview.get("counts").toString()).isEqualTo("{\"documents\":3,\"kept\":0,\"skipped\":2,"
                + "\"conflicts\":0}");
    }

    @Test
    @DisplayName("imports the layout: folders, documents of both modules, a kept file, languages, and the export "
            + "returns the kept file unchanged")
    void importsAMixedLayout() {
        final HttpTestClient.Answer imported = this.importFiles(starely(), Map.of("Art/logo.png", "keep"), null);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("name").stringValue()).isEqualTo("starely");
        assertThat(imported.tree().get("documents").intValue()).isEqualTo(3);
        assertThat(imported.tree().get("keptFiles").intValue()).isEqualTo(1);
        final String project = imported.location();
        final Map<String, String> folders = new HashMap<>();
        this.person.send("GET", project + "/folders", null).tree().get("folders").forEach(folder ->
                folders.put(folder.get("id").stringValue(), folder.get("name").stringValue()));
        assertThat(folders.values()).containsExactlyInAnyOrder("Art", "Chapters", "02 The Coast", "Sonnenbach");
        final List<String> documents = new ArrayList<>();
        this.person.send("GET", project + "/documents", null).tree().forEach(document -> documents.add(
                folders.get(document.get("folder").stringValue()) + "/" + document.get("name").stringValue() + " "
                        + document.get("module").stringValue()));
        assertThat(documents).containsExactlyInAnyOrder("Sonnenbach/Dialogue core.translation",
                "Sonnenbach/Signposts core.translation", "Sonnenbach/Characters " + ContributorFixture.ID);
        final JsonNode kept = this.person.send("GET", project + "/assets", null).tree();
        assertThat(kept).hasSize(1);
        assertThat(kept.get(0).get("name").stringValue()).isEqualTo("logo.png");
        final HttpTestClient.Download logo = this.person.download("GET", project + "/assets/"
                + kept.get(0).get("id").stringValue() + "/revisions/1/content", null, "*/*");
        assertThat(logo.body()).isEqualTo(LOGO);
        assertThat(logo.contentType()).isEqualTo("application/octet-stream");
        assertThat(logo.contentDisposition()).contains("attachment").contains("logo.png");
        assertThat(this.person.send("GET", project + "/languages", null).tree().get("languages").toString())
                .contains("\"en\"").contains("\"de\"");
        final Map<String, byte[]> exported = unzip(this.person.download("POST", project + "/export", null).body());
        assertThat(exported.get("Art/logo.png")).isEqualTo(LOGO);
        assertThat(exported).containsKeys("Sonnenbach/Signposts.csv", "Sonnenbach/Characters.csv");
        assertThat(exported).doesNotContainKey("notes.txt");
    }

    @Test
    @DisplayName("a kept file comes back with its folder when the exported archive is imported again")
    void keepsFilesThroughArchives() {
        final String project = this.importFiles(starely(), Map.of("Art/logo.png", "keep", "notes.txt", "keep"),
                "Round trip").location();
        final byte[] archive = this.person.download("POST", project + "/export", null).body();

        final HttpTestClient.Answer copy = this.person.upload("/api/v1/projects/import", "application/zip", archive);

        assertThat(copy.status()).as(copy.body()).isEqualTo(201);
        final JsonNode kept = this.person.send("GET", copy.location() + "/assets", null).tree();
        assertThat(texts(kept, "name")).containsExactlyInAnyOrder("logo.png", "notes.txt");
    }

    @Test
    @DisplayName("a multipart upload of 20 MB passes the request body limit, and its file arrives and leaves by "
            + "export byte for byte")
    void acceptsMultipartUploadsBeyondTheBodyLimit() {
        final byte[] art = new byte[20_000_000];
        new Random(14).nextBytes(art);
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("Art/sheet.bin", art);
        files.put("notes.txt", text("Big art"));

        final JsonNode item = items(this.preview(files, Map.of())).get("Art/sheet.bin");
        final HttpTestClient.Answer imported = this.importFiles(files, Map.of("Art/sheet.bin", "keep"), "Big art");

        assertThat(item.get("size").longValue()).isEqualTo(20_000_000L);
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode kept = this.person.send("GET", imported.location() + "/assets", null).tree();
        final HttpTestClient.Download sheet = this.person.download("GET", imported.location() + "/assets/"
                + kept.get(0).get("id").stringValue() + "/revisions/1/content", null, "*/*");
        assertThat(sheet.body()).isEqualTo(art);
        final Map<String, byte[]> exported = unzip(this.person.download("POST", imported.location() + "/export", null)
                .body());
        assertThat(exported.get("Art/sheet.bin")).isEqualTo(art);
    }

    @Test
    @DisplayName("a file two modules claim waits for the person's choice, and the chosen module takes it")
    void asksWhereModulesDisagree() {
        final Map<String, byte[]> files = Map.of("lines.csv", text("key,name,speaker\nline.1,Mara,MARA\n"));

        final JsonNode item = items(this.preview(files, Map.of())).get("lines.csv");
        assertThat(item.get("status").stringValue()).isEqualTo("conflict");
        assertThat(item.get("choice").isNull()).isTrue();
        assertThat(texts(item.get("claims"), "key")).containsExactly("core.translation:table:csv",
                ROSTER_CSV);
        final HttpTestClient.Answer refused = this.importFiles(files, Map.of(), "Lines");
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:choice-needed");

        final HttpTestClient.Answer imported = this.importFiles(files, Map.of("lines.csv", ROSTER_CSV),
                "Lines");
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode documents = this.person.send("GET", imported.location() + "/documents", null).tree();
        assertThat(documents.get(0).get("module").stringValue()).isEqualTo(ContributorFixture.ID);
    }

    @Test
    @DisplayName("the other module's column joins Translation's export of the imported table and reads its roster")
    void exportsTheContributedColumn() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("Dialogue.csv", text("key,en,speaker\nline.hello,Hello,mara\nline.bye,Bye,\n"));
        files.put("Cast.csv", text("name,speaker\nMara,MARA\n"));

        final HttpTestClient.Answer imported = this.importFiles(files, Map.of(), "Contributed");

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final Map<String, byte[]> exported = unzip(this.person.download("POST", imported.location() + "/export",
                null).body());
        final List<String> lines = new String(exported.get("Dialogue.csv"), StandardCharsets.UTF_8).lines().toList();
        assertThat(lines).hasSize(3);
        assertThat(lines.get(0)).startsWith("key,en,").endsWith("," + ContributorFixture.COLUMN);
        assertThat(lines.get(1)).startsWith("line.hello,Hello,").endsWith(",Mara");
        assertThat(lines.get(2)).startsWith("line.bye,Bye,").endsWith(",");
        assertThat(new String(exported.get("Cast.csv"), StandardCharsets.UTF_8)).contains("Mara,MARA");
    }

    @Test
    @DisplayName("a recognized directory can be made a folder, and a file its module cannot read shows why")
    void followsChoicesAndShowsReadProblems() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("Dialogue/en.yaml", text("greeting: Hello\n"));
        files.put("Dialogue/de.yaml", text("greeting: [Hallo]\n"));
        files.put("readme.md", text("The dialogue"));

        final JsonNode recognized = items(this.preview(files, Map.of())).get("Dialogue");
        assertThat(recognized.get("problem").stringValue()).isEqualTo("de.yaml: the value of greeting is a list; use "
                + "a text");
        assertThat(this.importFiles(files, Map.of(), "Broken").status()).isEqualTo(422);
        final Map<String, JsonNode> asFolder = items(this.preview(files, Map.of("Dialogue", "folder")));
        assertThat(asFolder.keySet()).containsExactly("Dialogue/de.yaml", "Dialogue/en.yaml", "readme.md");
        assertThat(asFolder.get("Dialogue/en.yaml").get("status").stringValue()).isEqualTo("unknown");
        final HttpTestClient.Answer kept = this.importFiles(files, Map.of("Dialogue", "folder", "Dialogue/de.yaml",
                "keep", "Dialogue/en.yaml", "keep"), "Kept");
        assertThat(kept.status()).as(kept.body()).isEqualTo(201);
        assertThat(kept.tree().get("keptFiles").intValue()).isEqualTo(2);
    }

    @Test
    @DisplayName("a Parison export is recognized and steered to the archive import")
    void steersParisonArchives() {
        final String project = this.person.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Exported"))).location();
        final byte[] archive = this.person.download("POST", project + "/export", null).body();
        final Map<String, byte[]> entries = unzip(archive);

        assertThat(this.preview(entries, Map.of()).get("kind").stringValue()).isEqualTo("parison-archive");
        final HttpTestClient.Answer refused = this.importFiles(entries, Map.of(), null);
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:parison-archive");
    }

    @Test
    @DisplayName("names that clash in a folder are numbered with a note")
    void numbersClashes() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("ui.csv", text("key,en\na,b\n"));
        files.put("UI/en.yaml", text("a: b\n"));

        final HttpTestClient.Answer imported = this.importFiles(files, Map.of(), "Clash");

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final List<String> names = texts(this.person.send("GET", imported.location() + "/documents", null).tree(),
                "name");
        assertThat(names).containsExactlyInAnyOrder("UI", "ui (2)");
        assertThat(imported.tree().get("notes").size()).isEqualTo(1);
        final JsonNode note = imported.tree().get("notes").get(0);
        assertThat(note.get("kind").stringValue()).isEqualTo("numbered");
        assertThat(note.get("path").stringValue()).isEmpty();
        assertThat(note.get("entry").stringValue()).isEqualTo("document");
        assertThat(note.get("name").stringValue()).isEqualToIgnoringCase("ui");
        assertThat(note.get("renamed").stringValue()).isEqualTo("ui (2)");
        assertThat(note.get("text").stringValue()).startsWith("The archive has two entries named")
                .endsWith("in the top of the project; the document imported later is named \"ui (2)\".");
    }

    @Test
    @DisplayName("refuses unsafe entry names: a way out of the upload, an absolute path, a backslash, a colon")
    void refusesUnsafeNames() {
        for (final String name : List.of("../evil.csv", "/etc/passwd", "a\\b.csv", "C:/x.csv", "a/./b.csv")) {
            final HttpTestClient.Answer refused = this.upload(PREVIEW, zip(Map.of(name, text("key,en\n"))), Map.of(),
                    null);
            assertThat(refused.status()).as(name).isEqualTo(422);
            assertThat(refused.detail()).as(name).startsWith("The upload has an unsafe entry name");
        }
    }

    @Test
    @DisplayName("refuses a zip bomb while it is read, too many entries, and what is not a ZIP")
    void refusesHostileUploads() {
        final HttpTestClient.Answer bomb = this.upload(PREVIEW, zip(Map.of("zeros.csv",
                new byte[64 * 1024 * 1024 + 1])), Map.of(), null);
        assertThat(bomb.status()).isEqualTo(422);
        assertThat(bomb.detail()).isEqualTo("The file zeros.csv is larger than 67108864 bytes");
        final Map<String, byte[]> many = new LinkedHashMap<>();
        for (int index = 0; index <= 10_000; index++) {
            many.put("f" + index + ".txt", new byte[0]);
        }
        final HttpTestClient.Answer tooMany = this.upload(PREVIEW, zip(many), Map.of(), null);
        assertThat(tooMany.status()).isEqualTo(422);
        assertThat(tooMany.detail()).startsWith("The upload has more than 10000 entries");
        assertThat(this.upload(PREVIEW, text("not a zip"), Map.of(), null).status()).isEqualTo(422);
        assertThat(this.upload(PREVIEW, zip(Map.of("a.csv", text("key,en\n"))), Map.of(), "[1]").status())
                .isEqualTo(422);
    }

    @Test
    @DisplayName("lists a symbolic link as skipped and never reads it")
    void skipsSymbolicLinks() {
        final byte[] upload = asLink(zip(Map.of("ui.csv", text("key,en\na,b\n"), "secret.csv",
                text("/etc/passwd"))), "secret.csv");

        final JsonNode preview = this.preview(upload, Map.of());

        assertThat(items(preview).keySet()).containsExactly("ui.csv");
        assertThat(preview.get("skipped").toString()).isEqualTo("[{\"path\":\"secret.csv\",\"reason\":\"link\"}]");
    }

    @Test
    @DisplayName("a layout nested deeper than the path limits shows the problem and is refused")
    void keepsThePathLimits() {
        final Map<String, byte[]> files = Map.of("a/".repeat(13) + "ui.csv", text("key,en\na,b\n"), "top.csv",
                text("key,en\na,b\n"));

        final JsonNode preview = this.preview(files, Map.of());

        assertThat(preview.get("problemType").stringValue()).isEqualTo("urn:parison:problem:path-limit");
        assertThat(preview.get("problem").stringValue()).contains("beyond the limits on exported paths");
        assertThat(preview.get("problemPlaces").size()).isPositive();
        assertThat(preview.get("problemPlaces").get(0).get("kind").stringValue()).isEqualTo("too-deep");
        assertThat(preview.get("problemPlaces").get(0).get("path").stringValue()).isEqualTo("a/".repeat(12) + "a");
        final HttpTestClient.Answer refused = this.importFiles(files, Map.of(), "Deep");
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:path-limit");
    }

    /**
     * Returns the layout of a game repository: Translation and roster files in nested folders, a picture and notes no
     * module reads, an empty folder, and files an operating system added, all in the zipped folder {@code starely}.
     *
     * @return the files by path
     */
    @NotNull
    private static Map<String, byte[]> starely() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("starely/Sonnenbach/Signposts.csv", text("key,en,de\nsign.harbor,Harbor,Hafen\n"));
        files.put("starely/Sonnenbach/Dialogue/en.yaml", text("greeting: Hello\nfarewell: Bye\n"));
        files.put("starely/Sonnenbach/Dialogue/de.yaml", text("greeting: Hallo\n"));
        files.put("starely/Sonnenbach/Characters.csv", text("name,speaker,role\nMara,MARA,Harbor master\n"));
        files.put("starely/Art/logo.png", LOGO);
        files.put("starely/notes.txt", text("Remember the harbor"));
        files.put("starely/Chapters/02 The Coast/", null);
        files.put("starely/.DS_Store", new byte[] {0});
        files.put("__MACOSX/starely/._notes.txt", new byte[] {0});
        return files;
    }

    /**
     * Asks for a preview.
     *
     * @param files   the files by path; a {@code null} value is a directory entry
     * @param choices the choices
     * @return the preview
     */
    @NotNull
    private JsonNode preview(@NotNull final Map<String, byte[]> files, @NotNull final Map<String, String> choices) {
        return this.preview(zip(files), choices);
    }

    /**
     * Asks for a preview of an upload.
     *
     * @param upload  the ZIP bytes
     * @param choices the choices
     * @return the preview
     */
    @NotNull
    private JsonNode preview(@NotNull final byte[] upload, @NotNull final Map<String, String> choices) {
        final HttpTestClient.Answer answer = this.upload(PREVIEW, upload, choices, null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Imports files.
     *
     * @param files   the files by path
     * @param choices the choices
     * @param name    the project name, or {@code null}
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer importFiles(@NotNull final Map<String, byte[]> files,
                                              @NotNull final Map<String, String> choices,
                                              @Nullable final String name) {
        final Map<String, String> parts = new LinkedHashMap<>();
        if (name != null) {
            parts.put("name", name);
        }
        return this.upload(IMPORT, zip(files), choices, null, parts);
    }

    /**
     * Sends an upload as multipart form data.
     *
     * @param path    the path
     * @param upload  the ZIP bytes
     * @param choices the choices
     * @param raw     the choices part as written, overriding {@code choices}, or {@code null}
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer upload(@NotNull final String path,
                                         @NotNull final byte[] upload,
                                         @NotNull final Map<String, String> choices,
                                         @Nullable final String raw) {
        return this.upload(path, upload, choices, raw, Map.of());
    }

    /**
     * Sends an upload as multipart form data with further text parts.
     *
     * @param path    the path
     * @param upload  the ZIP bytes
     * @param choices the choices
     * @param raw     the choices part as written, overriding {@code choices}, or {@code null}
     * @param parts   further text parts by name
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer upload(@NotNull final String path,
                                         @NotNull final byte[] upload,
                                         @NotNull final Map<String, String> choices,
                                         @Nullable final String raw,
                                         @NotNull final Map<String, String> parts) {
        final String boundary = "parison-" + UUID.randomUUID();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        final String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; "
                + "filename=\"upload.zip\"\r\nContent-Type: application/zip\r\n\r\n";
        body.writeBytes(head.getBytes(StandardCharsets.UTF_8));
        body.writeBytes(upload);
        final Map<String, String> texts = new LinkedHashMap<>(parts);
        texts.put("choices", raw != null ? raw : HttpTestClient.json(choices));
        for (final Map.Entry<String, String> part : texts.entrySet()) {
            body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + part.getKey()
                    + "\"\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n" + part.getValue())
                    .getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return this.person.upload(path, "multipart/form-data; boundary=" + boundary, body.toByteArray());
    }

    /**
     * Indexes the items of a preview by path, in their order.
     *
     * @param preview the preview
     * @return the items
     */
    @NotNull
    private static Map<String, JsonNode> items(@NotNull final JsonNode preview) {
        final Map<String, JsonNode> items = new LinkedHashMap<>();
        preview.get("items").forEach(item -> items.put(item.get("path").stringValue(), item));
        return items;
    }

    /**
     * Lists the texts of a JSON array.
     *
     * @param array the array
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode array) {
        final List<String> texts = new ArrayList<>();
        array.forEach(value -> texts.add(value.stringValue()));
        return texts;
    }

    /**
     * Lists one field of the objects of a JSON array.
     *
     * @param array the array
     * @param field the field
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode array, @NotNull final String field) {
        final List<String> texts = new ArrayList<>();
        array.forEach(value -> texts.add(value.get(field).stringValue()));
        return texts;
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

    /**
     * Writes a ZIP.
     *
     * @param files the files by path in order; a {@code null} value is a directory entry
     * @return the ZIP bytes
     */
    @NotNull
    static byte[] zip(@NotNull final Map<String, byte[]> files) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (final Map.Entry<String, byte[]> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                if (file.getValue() != null) {
                    zip.write(file.getValue());
                }
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    /**
     * Marks an entry of a ZIP as a symbolic link made on Unix, in its central directory.
     *
     * @param zip  the ZIP bytes
     * @param name the entry
     * @return the changed bytes
     */
    @NotNull
    static byte[] asLink(@NotNull final byte[] zip, @NotNull final String name) {
        final byte[] changed = zip.clone();
        final byte[] wanted = name.getBytes(StandardCharsets.UTF_8);
        for (int at = 0; at + 46 + wanted.length <= changed.length; at++) {
            if (changed[at] == 0x50 && changed[at + 1] == 0x4b && changed[at + 2] == 1 && changed[at + 3] == 2
                    && (changed[at + 28] & 0xFF) == wanted.length
                    && new String(changed, at + 46, wanted.length, StandardCharsets.UTF_8).equals(name)) {
                changed[at + 5] = 3;
                final int mode = 0xA1FF;
                changed[at + 40] = (byte) (mode & 0xFF);
                changed[at + 41] = (byte) (mode >>> 8);
                return changed;
            }
        }
        throw new IllegalArgumentException("The ZIP has no entry " + name);
    }

    /**
     * Reads a ZIP.
     *
     * @param archive the ZIP bytes
     * @return the files by path
     */
    @NotNull
    static Map<String, byte[]> unzip(@NotNull final byte[] archive) {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                entries.put(entry.getName(), entry.isDirectory() ? null : zip.readAllBytes());
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }
}
