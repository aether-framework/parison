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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exports projects with folders over real HTTP, checks that the archive mirrors the tree, and imports it back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ArchiveTreeApiTest {

    /**
     * The content of a table in two languages, which the YAML format writes as two files.
     */
    private static final String TWO_LANGUAGES = "{\"dataVersion\":5,\"content\":{\"sourceLocale\":\"en\","
            + "\"locales\":[\"en\",\"de\"],\"entries\":[{\"id\":\"019a0000-0000-7000-8000-000000000001\","
            + "\"key\":\"greeting\",\"texts\":{\"en\":{\"text\":\"Hello\"},\"de\":{\"text\":\"Hallo\"}}}]},"
            + "\"version\":%d}";

    /**
     * Parses JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Changes rows directly, for states the API does not reach.
     */
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * A name part unique to the test.
     */
    private String run;

    /**
     * The path of the project.
     */
    private String project;

    @BeforeEach
    void createProject() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga" + this.run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Starely")))
                .location();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
    }

    @Test
    @DisplayName("mirrors the tree: nested folders, escaped names, one file as <name>.csv, empty folders kept")
    void mirrorsTheTree() {
        final String sonnenbach = this.folder(this.owner, null, "Sonnenbach");
        final String chapters = this.folder(this.owner, null, "Chapters");
        final String awakening = this.folder(this.owner, chapters, "01 Awakening");
        this.folder(this.owner, chapters, "02 The Coast");
        this.folder(this.owner, null, "Fragen?");
        this.document(this.owner, sonnenbach, "Signposts");
        this.document(this.owner, awakening, "Harbor: dialogue");
        this.document(this.owner, null, "CON");

        final Map<String, String> entries = unzip(this.export(this.owner, null));

        assertThat(entries.keySet()).contains("Sonnenbach/Signposts.csv", "Chapters/01 Awakening/Harbor_ dialogue.csv",
                "CON_.csv", "Chapters/02 The Coast/", "Fragen_/");
        assertThat(entries.keySet()).filteredOn(path -> !path.startsWith(".parison/")).hasSize(6);
        final JsonNode manifest = MAPPER.readTree(entries.get("project.json"));
        assertThat(manifest.get("formatVersion").intValue()).isEqualTo(3);
        assertThat(manifest.get("pathLimitsLifted").booleanValue()).isFalse();
        final List<String> folderIds = new ArrayList<>();
        manifest.get("folders").values().forEach(folder -> folderIds.add(folder.get("id").stringValue()));
        assertThat(folderIds).as("ordered by id").isSorted().hasSize(5);
        assertThat(manifest.get("folders").get(2).toString()).isEqualTo("{\"id\":\"" + awakening + "\",\"parent\":\""
                + chapters + "\",\"name\":\"01 Awakening\",\"path\":\"Chapters/01 Awakening\"}");
        final JsonNode harbor = manifest.get("documents").get(1);
        assertThat(harbor.get("name").stringValue()).isEqualTo("Harbor: dialogue");
        assertThat(harbor.get("folder").stringValue()).isEqualTo(awakening);
        assertThat(harbor.get("files").toString()).isEqualTo("[\"Chapters/01 Awakening/Harbor_ dialogue.csv\"]");
        assertThat(manifest.get("documents").get(2).has("folder")).as("a document at the top has no folder").isFalse();
        assertThat(entries).containsKey(".parison/documents/" + harbor.get("id").stringValue() + ".json");
    }

    @Test
    @DisplayName("a format with several files makes a directory named after the document")
    void writesSeveralFilesIntoADirectory() {
        final String sonnenbach = this.folder(this.owner, null, "Sonnenbach");
        final String dialogue = this.document(this.owner, sonnenbach, "Dialogue");
        assertThat(this.owner.send("PUT", dialogue + "/content", TWO_LANGUAGES.formatted(0)).status())
                .isEqualTo(200);

        final Map<String, String> entries = unzip(this.export(this.owner,
                "{\"formats\":{\"core.translation:table\":\"yaml-per-locale\"}}"));

        assertThat(entries).containsEntry("Sonnenbach/Dialogue/en.yaml", "greeting: \"Hello\"\n")
                .containsEntry("Sonnenbach/Dialogue/de.yaml", "greeting: \"Hallo\"\n");
    }

    @Test
    @DisplayName("a per-language format stays a directory with one language, so the path does not change with content")
    void keepsThePathOfADirectoryFormat() {
        final String dialogue = this.document(this.owner, null, "Dialogue");

        final Map<String, String> one = unzip(this.export(this.owner,
                "{\"formats\":{\"core.translation:table\":\"yaml-per-locale\"}}"));
        assertThat(this.owner.send("PUT", dialogue + "/content", TWO_LANGUAGES.formatted(0)).status())
                .isEqualTo(200);
        final Map<String, String> two = unzip(this.export(this.owner,
                "{\"formats\":{\"core.translation:table\":\"yaml-per-locale\"}}"));

        assertThat(one.keySet()).contains("Dialogue/en.yaml").doesNotContain("Dialogue.yaml");
        assertThat(two.keySet()).contains("Dialogue/en.yaml", "Dialogue/de.yaml");
        assertThat(MAPPER.readTree(one.get("project.json")).get("documents").get(0).get("files").toString())
                .isEqualTo("[\"Dialogue/en.yaml\"]");
    }

    @Test
    @DisplayName("an import restores folders, names and places; on the same server every id is new")
    void comesBack() {
        final String chapters = this.folder(this.owner, null, "Chapters");
        final String awakening = this.folder(this.owner, chapters, "01 Awakening");
        this.folder(this.owner, chapters, "02 The Coast");
        final String harbor = this.document(this.owner, awakening, "Harbor");
        assertThat(this.owner.send("PUT", harbor + "/content", TWO_LANGUAGES.formatted(0)).status()).isEqualTo(200);
        this.document(this.owner, null, "Readme");

        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Copy",
                "application/zip", this.export(this.owner, null));

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("documents").intValue()).isEqualTo(2);
        assertThat(imported.tree().get("folders").intValue()).isEqualTo(3);
        assertThat(imported.tree().get("notes").toString()).isEqualTo("[]");
        final String copy = imported.location();
        assertThat(this.places(copy)).containsExactlyInAnyOrder("Chapters/", "Chapters/01 Awakening/",
                "Chapters/02 The Coast/", "Chapters/01 Awakening/Harbor", "Readme");
        final Set<String> before = this.ids(this.project);
        assertThat(this.ids(copy)).hasSize(5).doesNotContainAnyElementsOf(before);
        final String copied = this.documentIn(copy, "Harbor");
        assertThat(this.owner.send("GET", copy + "/documents/" + copied, null).tree().get("content").toString())
                .contains("\"Hallo\"");
    }

    @Test
    @DisplayName("keeps an archive's ids where the server does not know them, and gives new ones once it does")
    void keepsUnknownIds() {
        final String sonnenbach = this.folder(this.owner, null, "Sonnenbach");
        this.document(this.owner, sonnenbach, "Signposts");
        final Map<String, String> entries = unzip(this.export(this.owner, null));
        final Map<String, String> fresh = new HashMap<>();
        for (final String id : this.ids(this.project)) {
            fresh.put(id, StableIds.next());
        }
        final Map<String, String> renamed = new LinkedHashMap<>();
        entries.forEach((path, text) -> renamed.put(replace(path, fresh), replace(text, fresh)));
        final byte[] moved = zip(renamed);

        final HttpTestClient.Answer first = this.owner.upload("/api/v1/projects/import", "application/zip", moved);
        final HttpTestClient.Answer second = this.owner.upload("/api/v1/projects/import", "application/zip", moved);

        assertThat(first.status()).as(first.body()).isEqualTo(201);
        assertThat(this.ids(first.location())).containsExactlyInAnyOrderElementsOf(fresh.values());
        assertThat(second.status()).as(second.body()).isEqualTo(201);
        assertThat(this.ids(second.location())).hasSize(2).doesNotContainAnyElementsOf(fresh.values());
    }

    @Test
    @DisplayName("gives the same bytes twice, and renaming a document changes only its own paths and line")
    void staysStableForGit() {
        final String sonnenbach = this.folder(this.owner, null, "Sonnenbach");
        final String signposts = this.document(this.owner, sonnenbach, "Signposts");
        this.document(this.owner, sonnenbach, "Loading tips");
        this.document(this.owner, null, "Readme");
        final byte[] first = this.export(this.owner, null);
        assertThat(this.export(this.owner, null)).isEqualTo(first);
        final long version = this.version(signposts);

        assertThat(this.owner.send("PATCH", signposts, HttpTestClient.json(Map.of("name", "Wegweiser", "version",
                version))).status()).isEqualTo(200);
        final Map<String, String> before = unzip(first);
        final Map<String, String> after = unzip(this.export(this.owner, null));

        final Set<String> removed = new HashSet<>(before.keySet());
        removed.removeAll(after.keySet());
        final Set<String> added = new HashSet<>(after.keySet());
        added.removeAll(before.keySet());
        assertThat(removed).containsExactly("Sonnenbach/Signposts.csv");
        assertThat(added).containsExactly("Sonnenbach/Wegweiser.csv");
        final List<String> changed = new ArrayList<>();
        before.forEach((path, text) -> {
            if (after.containsKey(path) && !after.get(path).equals(text)) {
                changed.add(path);
            }
        });
        assertThat(changed).containsExactly("project.json");
        final String[] oldLines = before.get("project.json").split("\n", -1);
        final String[] newLines = after.get("project.json").split("\n", -1);
        assertThat(newLines).hasSameSizeAs(oldLines);
        final List<String> differing = new ArrayList<>();
        for (int index = 0; index < oldLines.length; index++) {
            if (!oldLines[index].equals(newLines[index])) {
                differing.add(newLines[index].strip());
            }
        }
        assertThat(differing).containsExactly("\"name\" : \"Wegweiser\",",
                "\"files\" : [ \"Sonnenbach/Wegweiser.csv\" ]");
    }

    @Test
    @DisplayName("an owner's export keeps same-named entries apart; whoever saw only one learns nothing of the other")
    void numbersClashesWithoutRevealingHiddenEntries() throws IOException {
        final HttpTestClient emil = this.member("emil", "EDITOR");
        final String hidden = this.folder(this.owner, null, "Harbor");
        this.document(this.owner, hidden, "Secret plan");
        this.restrict(hidden, List.of(), null);
        final String open = this.folder(emil, null, "Harbor");
        this.document(emil, open, "Dock");
        this.folder(this.owner, null, "A?");
        this.folder(this.owner, null, "A_");

        final Map<String, String> owners = unzip(this.export(this.owner, null));
        final Map<String, String> emils = unzip(this.export(emil, null));

        assertThat(owners.keySet()).contains("Harbor/Secret plan.csv", "Harbor (2)/Dock.csv", "A_/", "A_ (2)/");
        assertThat(owners).containsKey(".parison/folders/" + hidden + ".json");
        assertThat(MAPPER.readTree(owners.get(".parison/folders/" + hidden + ".json")).toString())
                .isEqualTo("{\"view\":{\"teams\":[],\"people\":[]}}");
        assertThat(emils.keySet()).contains("Harbor/Dock.csv").noneMatch(path -> path.contains("(2)/Dock")
                || path.contains("Secret") || path.startsWith(".parison/folders/"));
        assertThat(String.join("\n", emils.values())).doesNotContain(hidden).doesNotContain("Secret plan");
        assertThat(MAPPER.readTree(emils.get("project.json")).get("folders").size()).isEqualTo(3);
    }

    @Test
    @DisplayName("an import keeps a folder restricted, and drops with a note whoever does not reach the new project")
    void carriesAccess() {
        this.member("lina", "EDITOR");
        final String review = this.folder(this.owner, null, "Localization review");
        this.restrict(review, List.of("lina" + this.run, "olga" + this.run), List.of("olga" + this.run));
        this.document(this.owner, review, "Checklist");

        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Kept",
                "application/zip", this.export(this.owner, null));

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("notes").size()).isEqualTo(1);
        final JsonNode note = imported.tree().get("notes").get(0);
        assertThat(note.get("kind").stringValue()).isEqualTo("access-left-out");
        assertThat(note.get("path").stringValue()).isEqualTo("Localization review");
        assertThat(note.get("teams").toString()).isEqualTo("[]");
        assertThat(note.get("people").toString()).isEqualTo("[\"lina" + this.run + "\"]");
        assertThat(note.get("text").stringValue()).isEqualTo("The folder \"Localization review\" "
                + "keeps its restriction, but \"lina" + this.run + "\" does not reach this project and was left out; "
                + "give them a role and name them in the folder's access again. Until then, only those still named "
                + "and the project's owners and administrators have the restricted access.");
        final String copy = imported.location();
        final String folder = this.owner.send("GET", copy + "/folders", null).tree().get("folders").get(0).get("id")
                .stringValue();
        final JsonNode access = this.owner.send("GET", copy + "/folders/" + folder + "/access", null).tree();
        assertThat(access.get("view").get("restricted").booleanValue()).isTrue();
        assertThat(access.get("view").get("people").toString()).contains("olga" + this.run)
                .doesNotContain("lina" + this.run);
        assertThat(access.get("change").get("restricted").booleanValue()).isTrue();
        assertThat(access.get("change").get("people").toString()).contains("olga" + this.run);
    }

    @Test
    @DisplayName("imports a version 1 archive into a folder named after the module")
    void importsVersionOne() {
        final String id = StableIds.next();
        final Map<String, String> archive = new LinkedHashMap<>();
        archive.put("project.json", "{\"formatVersion\":1,\"parisonVersion\":\"0.1.0\",\"projectName\":\"Old\","
                + "\"modules\":[{\"id\":\"core.translation\",\"version\":\"0.2.0\"}],\"documents\":[{\"id\":\"" + id
                + "\",\"module\":\"core.translation\",\"type\":\"table\",\"name\":\"Main\",\"dataVersion\":5,"
                + "\"format\":\"csv\",\"files\":[\"core.translation/table/main/translations.csv\"]}]}");
        archive.put(".parison/documents/" + id + ".json", "{\"sourceLocale\":\"en\",\"locales\":[\"en\"],"
                + "\"entries\":[]}");
        archive.put("core.translation/table/main/translations.csv", "key,en\r\n");

        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import", "application/zip",
                zip(archive));

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("folders").intValue()).isEqualTo(1);
        assertThat(this.places(imported.location())).containsExactlyInAnyOrder("Translation/", "Translation/Main");
        assertThat(this.ids(imported.location())).contains(id);
    }

    @Test
    @DisplayName("refuses an archive beyond the path limits with the list, and takes it when they were lifted")
    void honorsPathLimits() {
        final Map<String, String> archive = this.deepArchive(false);

        final HttpTestClient.Answer refused = this.owner.upload("/api/v1/projects/import", "application/zip",
                zip(archive));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.tree().get("type").stringValue()).endsWith("path-limit");
        assertThat(refused.detail()).isEqualTo("The archive has 1 place beyond the limits on exported paths, so it "
                + "would not unpack on Windows: L1/L2/L3/L4/L5/L6/L7/L8/L9/L10/L11/L12/L13 is nested 13 folders deep; "
                + "the limit is 12, so an export can be unpacked on Windows. To go on, shorten them in the exporting "
                + "project, or lift its limits there, and export again.");
        assertThat(refused.tree().get("places").size()).isEqualTo(1);
        assertThat(refused.tree().get("places").get(0).get("path").stringValue())
                .isEqualTo("L1/L2/L3/L4/L5/L6/L7/L8/L9/L10/L11/L12/L13");
        assertThat(refused.tree().get("places").get(0).get("kind").stringValue()).isEqualTo("too-deep");
        assertThat(refused.tree().get("more").intValue()).isZero();

        final HttpTestClient.Answer lifted = this.owner.upload("/api/v1/projects/import", "application/zip",
                zip(this.deepArchive(true)));
        assertThat(lifted.status()).as(lifted.body()).isEqualTo(201);
        final String copy = lifted.location();
        assertThat(this.owner.send("GET", copy + "/path-limits", null).tree().get("lifted").booleanValue()).isTrue();
        final JsonNode manifest = MAPPER.readTree(unzip(this.export(this.owner, copy, null)).get("project.json"));
        assertThat(manifest.get("pathLimitsLifted").booleanValue()).isTrue();

        this.jdbc.update("update project set path_limits_lifted_at = null, path_limits_lifted_by = null where id = :id",
                new MapSqlParameterSource("id", UUID.fromString(copy.substring(copy.lastIndexOf('/') + 1))));
        final HttpTestClient.Download blocked = this.owner.download("POST", copy + "/export", null);
        assertThat(blocked.status()).isEqualTo(422);
        final JsonNode refusal = MAPPER.readTree(new String(blocked.body(), StandardCharsets.UTF_8));
        assertThat(refusal.get("detail").stringValue())
                .startsWith("The project has 1 place beyond the limits on exported paths").contains("L1/L2/L3");
        assertThat(refusal.get("places").size()).isEqualTo(1);
        assertThat(refusal.get("places").get(0).get("kind").stringValue()).isEqualTo("too-deep");
        assertThat(refusal.get("places").get(0).get("value").intValue()).isEqualTo(13);
        assertThat(refusal.get("more").intValue()).isZero();
    }

    @Test
    @DisplayName("refuses archives whose folders sit in unlisted folders or inside each other")
    void refusesBrokenTrees() {
        final String a = StableIds.next();
        final String b = StableIds.next();

        assertThat(this.owner.upload("/api/v1/projects/import", "application/zip", zip(Map.of("project.json",
                manifest("[{\"id\":\"" + a + "\",\"parent\":\"" + b + "\",\"name\":\"A\",\"path\":\"A\"}]", false))))
                .detail()).isEqualTo("The folder \"A\" sits in the folder " + b + ", which the archive does not list");
        assertThat(this.owner.upload("/api/v1/projects/import", "application/zip", zip(Map.of("project.json",
                manifest("[{\"id\":\"" + a + "\",\"parent\":\"" + b + "\",\"name\":\"A\",\"path\":\"A\"},"
                        + "{\"id\":\"" + b + "\",\"parent\":\"" + a + "\",\"name\":\"B\",\"path\":\"B\"}]", false))))
                .detail()).isEqualTo("The folder \"A\" lies inside itself in the archive");
        assertThat(this.owner.upload("/api/v1/projects/import", "application/zip", zip(Map.of("project.json",
                manifest("[{\"id\":\"" + a + "\",\"name\":\"A/B\",\"path\":\"A_B\"}]", false)))).detail())
                .startsWith("The folder name \"A/B\" in the archive contains /");
    }

    /**
     * Builds an archive with thirteen nested folders.
     *
     * @param lifted whether the archive's project had lifted the limits
     * @return the entries
     */
    @NotNull
    private Map<String, String> deepArchive(final boolean lifted) {
        final StringBuilder folders = new StringBuilder("[");
        String parent = null;
        for (int level = 1; level <= 13; level++) {
            final String id = StableIds.next();
            folders.append(level == 1 ? "" : ",").append("{\"id\":\"").append(id).append('"')
                    .append(parent == null ? "" : ",\"parent\":\"" + parent + "\"").append(",\"name\":\"L")
                    .append(level).append("\",\"path\":\"L").append(level).append("\"}");
            parent = id;
        }
        return Map.of("project.json", manifest(folders.append(']').toString(), lifted));
    }

    /**
     * Builds a version 2 manifest without documents.
     *
     * @param folders the folders as JSON
     * @param lifted  whether the limits were lifted
     * @return the manifest
     */
    @NotNull
    private static String manifest(@NotNull final String folders, final boolean lifted) {
        return "{\"formatVersion\":2,\"parisonVersion\":\"0.1.0\",\"projectName\":\"Deep\",\"pathLimitsLifted\":"
                + lifted + ",\"modules\":[],\"folders\":" + folders + ",\"documents\":[]}";
    }

    /**
     * Exports the project under test.
     *
     * @param who  the browser
     * @param body the request body, or {@code null}
     * @return the archive
     */
    @NotNull
    private byte[] export(@NotNull final HttpTestClient who, @Nullable final String body) {
        return this.export(who, this.project, body);
    }

    /**
     * Exports a project.
     *
     * @param who     the browser
     * @param project the project's path
     * @param body    the request body, or {@code null}
     * @return the archive
     */
    @NotNull
    private byte[] export(@NotNull final HttpTestClient who,
                          @NotNull final String project,
                          @Nullable final String body) {
        final HttpTestClient.Download download = who.download("POST", project + "/export", body);
        assertThat(download.status()).as(new String(download.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        return download.body();
    }

    /**
     * Lists where everything of a project is: folders as {@code <path>/}, documents as {@code <path>/<name>}.
     *
     * @param project the project's path
     * @return the places
     */
    @NotNull
    private List<String> places(@NotNull final String project) {
        final Map<String, JsonNode> folders = new HashMap<>();
        this.owner.send("GET", project + "/folders", null).tree().get("folders").values()
                .forEach(folder -> folders.put(folder.get("id").stringValue(), folder));
        final List<String> places = new ArrayList<>();
        for (final JsonNode folder : folders.values()) {
            places.add(pathOf(folders, folder.get("id").stringValue()));
        }
        for (final JsonNode document : this.owner.send("GET", project + "/documents", null).tree().values()) {
            final JsonNode folder = document.get("folder");
            places.add((folder == null || folder.isNull() ? "" : pathOf(folders, folder.stringValue()))
                    + document.get("name").stringValue());
        }
        return places;
    }

    /**
     * Returns the path of a folder, ending in {@code /}.
     *
     * @param folders the folders by id
     * @param id      the folder
     * @return the path
     */
    @NotNull
    private static String pathOf(@NotNull final Map<String, JsonNode> folders, @NotNull final String id) {
        final JsonNode folder = folders.get(id);
        final JsonNode parent = folder.get("parent");
        return (parent == null || parent.isNull() ? "" : pathOf(folders, parent.stringValue()))
                + folder.get("name").stringValue() + "/";
    }

    /**
     * Lists the ids of a project's folders and documents.
     *
     * @param project the project's path
     * @return the ids
     */
    @NotNull
    private Set<String> ids(@NotNull final String project) {
        final Set<String> ids = new HashSet<>();
        this.owner.send("GET", project + "/folders", null).tree().get("folders").values()
                .forEach(folder -> ids.add(folder.get("id").stringValue()));
        this.owner.send("GET", project + "/documents", null).tree().values()
                .forEach(document -> ids.add(document.get("id").stringValue()));
        return ids;
    }

    /**
     * Finds a document of a project by name.
     *
     * @param project the project's path
     * @param name    the name
     * @return its id
     */
    @NotNull
    private String documentIn(@NotNull final String project, @NotNull final String name) {
        for (final JsonNode document : this.owner.send("GET", project + "/documents", null).tree().values()) {
            if (document.get("name").stringValue().equals(name)) {
                return document.get("id").stringValue();
            }
        }
        throw new AssertionError("No document " + name);
    }

    /**
     * Returns the version of a document of the project under test.
     *
     * @param document the document's path
     * @return its version
     */
    private long version(@NotNull final String document) {
        final String id = document.substring(document.lastIndexOf('/') + 1);
        for (final JsonNode summary : this.owner.send("GET", this.project + "/documents", null).tree().values()) {
            if (summary.get("id").stringValue().equals(id)) {
                return summary.get("version").longValue();
            }
        }
        throw new AssertionError("No document " + id);
    }

    /**
     * Creates a user and adds them to the project.
     *
     * @param name the name, made unique to the test
     * @param role the role
     * @return their browser
     */
    @NotNull
    private HttpTestClient member(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, name + this.run);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name + this.run,
                HttpTestClient.json(Map.of("role", role))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Creates a folder.
     *
     * @param who    the browser
     * @param parent the parent's id, or {@code null}
     * @param name   the name
     * @return the folder's id
     */
    @NotNull
    private String folder(@NotNull final HttpTestClient who,
                          @Nullable final String parent,
                          @NotNull final String name) {
        final HttpTestClient.Answer created = who.send("POST", this.project + "/folders",
                HttpTestClient.json(body("parent", parent, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Creates a translation table.
     *
     * @param who    the browser
     * @param folder the folder's id, or {@code null}
     * @param name   the name
     * @return the document's path
     */
    @NotNull
    private String document(@NotNull final HttpTestClient who,
                            @Nullable final String folder,
                            @NotNull final String name) {
        final HttpTestClient.Answer created = who.send("POST", this.project + "/documents", HttpTestClient.json(body(
                "module", "core.translation", "type", "table", "name", name, "folder", folder)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Restricts a folder by usernames.
     *
     * @param folder the folder's id
     * @param view   who sees it, or {@code null} for everyone
     * @param change who changes it, or {@code null} for the role
     */
    private void restrict(@NotNull final String folder,
                          @Nullable final List<String> view,
                          @Nullable final List<String> change) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body(
                "view", view == null ? null : Map.of("restricted", true, "people", view),
                "change", change == null ? null : Map.of("restricted", true, "people", change),
                "version", version)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Builds a request body that may hold {@code null} values.
     *
     * @param pairs names and values, alternating
     * @return the body
     */
    @NotNull
    private static Map<String, Object> body(@NotNull final Object... pairs) {
        final Map<String, Object> body = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            body.put((String) pairs[index], pairs[index + 1]);
        }
        return body;
    }

    /**
     * Replaces ids in a text.
     *
     * @param text the text
     * @param ids  the new id per old id
     * @return the text with the new ids
     */
    @NotNull
    private static String replace(@NotNull final String text, @NotNull final Map<String, String> ids) {
        String result = text;
        for (final Map.Entry<String, String> id : ids.entrySet()) {
            result = result.replace(id.getKey(), id.getValue());
        }
        return result;
    }

    /**
     * Reads every entry of an archive as UTF-8 text; a directory entry reads as empty.
     *
     * @param archive the archive
     * @return the entries by name, in archive order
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
     * Writes text entries into an archive; a name ending in {@code /} becomes a directory entry.
     *
     * @param entries the entries by name, in order
     * @return the archive
     */
    @NotNull
    private static byte[] zip(@NotNull final Map<String, String> entries) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (final Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }
}
