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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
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
 * Tests, end to end over HTTP with the built Translation, Map, World, Characters and Glazz2D module jars, that the
 * Glazz2D character format reaches the places that offer export formats: the module list the export page reads, and
 * the project's export settings.
 *
 * <p>The Glazz2D module writes characters through the export view of the Characters module rather than as a format
 * of the character type itself; a format of a view must still be offered wherever the type's formats are, and only
 * in projects that use the Glazz2D module.
 *
 * <p>The sprite tests export a character drawn from a real rig with uploaded part files through the export endpoint
 * and look at the pixels of the written {@code npc.png}: the export view is mapped once for all formats of a document,
 * and a sheet that reads its part files through a context without files comes out fully transparent. A part file
 * that cannot be read must stop the Glazz2D file with a reason instead, and a rig of another frame size must be named
 * before anyone exports.
 *
 * @author Erik Pförtner
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class Glazz2dCharacterExportApiTest {

    /**
     * The character type, as export settings key it.
     */
    private static final String CHARACTER = "core.npc:character";

    /**
     * The name of the Glazz2D character format.
     */
    private static final String GLAZZ2D = "glazz2d";

    /**
     * The frame size Glazz2D draws characters in.
     */
    private static final int FRAME = 48;

    /**
     * The columns of the test rig's sheet.
     */
    private static final int COLUMNS = 4;

    /**
     * The frames of the test rig: idle facing four ways (frames 0 to 3), then walking two frames facing four ways
     * (frames 4 to 11).
     */
    private static final int FRAMES = 12;

    /**
     * The id of the test rig's only part.
     */
    private static final String PART = "01900000-0000-7000-8000-0000000000b1";

    /**
     * The directory with the module jars this test installs.
     */
    private static final Path MODULES = modulesDirectory();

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
     * Sends the requests.
     */
    private HttpTestClient http;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * Runs the project's checks, for waiting until they settled.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates a project that uses the Characters module.
     */
    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Sonnenbach " + RUN.incrementAndGet()))).location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            this.enable(module);
        }
    }

    @Test
    @DisplayName("the module list offers the Glazz2D character format on the character type, from core.glazz2d")
    void moduleListOffersTheViewFormat() {
        final HttpTestClient.Answer modules = this.http.send("GET", "/api/v1/modules", null);
        assertThat(modules.status()).as(modules.body()).isEqualTo(200);

        final JsonNode character = character(modules.tree());
        final List<String> contributed = new ArrayList<>();
        character.path("contributedFormats").forEach(format -> contributed.add(format.path("name").asString()
                + " from " + format.path("contributor").asString()));
        assertThat(contributed).contains(GLAZZ2D + " from core.glazz2d");
        assertThat(character.path("contributedFormats").findValues("displayName"))
                .anySatisfy(name -> assertThat(name.path("text").asString()).isEqualTo("Glazz2D character"));
    }

    @Test
    @DisplayName("a project that uses Glazz2D saves the Glazz2D character format and exports in it")
    void projectWithGlazz2dChoosesTheFormat() {
        this.enable("core.glazz2d");

        final HttpTestClient.Answer saved = this.http.send("PUT", this.project + "/export-profile/" + CHARACTER,
                HttpTestClient.json(Map.of("formats", List.of("json", GLAZZ2D))));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);

        assertThat(this.effective()).containsExactly("json", GLAZZ2D);
    }

    @Test
    @DisplayName("a project without Glazz2D keeps a saved Glazz2D choice and exports in it once it uses Glazz2D")
    void projectWithoutGlazz2dDoesNotExportInTheFormat() {
        final HttpTestClient.Answer saved = this.http.send("PUT", this.project + "/export-profile/" + CHARACTER,
                HttpTestClient.json(Map.of("formats", List.of(GLAZZ2D))));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(this.effective()).containsExactly("json");

        this.enable("core.glazz2d");

        assertThat(this.effective()).containsExactly(GLAZZ2D);
    }

    @Test
    @DisplayName("the exported npc.png holds the drawn parts at every frame of the rig, as the character sheet does")
    void exportedSpriteSheetHoldsThePixels() {
        this.enable("core.glazz2d");
        this.chooseFormats();
        final String body = this.uploadAsset("body.png", frames(FRAME, FRAME));
        final String rig = this.rig("Villagers", FRAME, body);
        this.character("Mira", rig);

        final HttpResponse<byte[]> export = this.http.fetch("POST", this.project + "/export", null, Map.of());
        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.headers().allValues("Parison-Refused-Format")).isEmpty();
        final Map<String, byte[]> archive = unzip(export.body());

        final BufferedImage sheet = image(only(archive, "/npc.png"));
        assertThat(sheet.getWidth()).isEqualTo(COLUMNS * FRAME);
        assertThat(sheet.getHeight()).isEqualTo(FRAMES / COLUMNS * FRAME);
        for (int frame = 0; frame < FRAMES; frame++) {
            final int x = frame % COLUMNS * FRAME;
            final int y = frame / COLUMNS * FRAME;
            for (final int[] at : List.of(new int[]{x + 1, y + 1}, new int[]{x + FRAME / 2, y + FRAME / 2},
                    new int[]{x + FRAME - 2, y + FRAME - 2})) {
                assertThat(Integer.toHexString(sheet.getRGB(at[0], at[1])))
                        .as("the pixel at %d,%d of frame %d", at[0], at[1], frame)
                        .isEqualTo(Integer.toHexString(color(frame)));
            }
        }
        final String html = new String(only(archive, "Mira.html"), StandardCharsets.UTF_8);
        assertThat(html).contains("data:image/png;base64,");
        assertThat(json(only(archive, "/npc.json")).path("appearance").path("sheet").asString())
                .isEqualTo("npc.png");
    }

    @Test
    @DisplayName("a part file that cannot be read stops the Glazz2D file with a reason naming it, not a blank sheet")
    void unreadablePartIsRefusedWithAReason() {
        this.enable("core.glazz2d");
        this.chooseFormats();
        final String body = this.uploadAsset("body-notes.txt",
                "The body is drawn next week.".getBytes(StandardCharsets.UTF_8));
        final String rig = this.rig("Villagers", FRAME, body);
        this.character("Mira", rig);

        final HttpResponse<byte[]> export = this.http.fetch("POST", this.project + "/export", null, Map.of());
        assertThat(export.statusCode()).isEqualTo(200);
        final Map<String, byte[]> archive = unzip(export.body());
        assertThat(archive.keySet()).noneMatch(path -> path.endsWith("/npc.png") || path.endsWith("/npc.json"));
        final List<String> refused = export.headers().allValues("Parison-Refused-Format").stream()
                .map(value -> URLDecoder.decode(value, StandardCharsets.UTF_8)).toList();
        assertThat(refused).singleElement().satisfies(value -> assertThat(value)
                .contains("format=" + GLAZZ2D).contains("body-notes.txt").contains("instead=sheet"));
        assertThat(new String(only(archive, "Mira.html"), StandardCharsets.UTF_8))
                .contains("role=\"alert\"").contains("body-notes.txt");
    }

    @Test
    @DisplayName("a rig of another frame size is named on the character and on the export page before anyone exports")
    void rigOfAnotherSizeIsNamedBeforeExport() {
        this.enable("core.glazz2d");
        this.chooseFormats();
        final String body = this.uploadAsset("small-body.png", frames(32, 32));
        final String rig = this.rig("Small folk", 32, body);
        final String character = this.character("Mira", rig);

        final JsonNode problems = this.settled(character + "/problems");
        assertThat(problems.path("problems").valueStream().map(problem -> problem.path("code").asString()).toList())
                .contains("glazz2d-rig-size");
        final HttpTestClient.Answer refusals = this.http.send("GET", this.project + "/export-refusals", null);
        assertThat(refusals.status()).as(refusals.body()).isEqualTo(200);
        assertThat(refusals.tree().valueStream().filter(refusal -> GLAZZ2D.equals(refusal.path("format").asString()))
                .toList()).singleElement().satisfies(refusal -> assertThat(refusal.toString()).contains("48x48")
                .contains("32x32"));
    }

    /**
     * Chooses the character sheet and the Glazz2D character as the formats characters are exported in.
     */
    private void chooseFormats() {
        final HttpTestClient.Answer saved = this.http.send("PUT", this.project + "/export-profile/" + CHARACTER,
                HttpTestClient.json(Map.of("formats", List.of("sheet", GLAZZ2D))));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Uploads a file into the project under test.
     *
     * @param name  the file's name
     * @param bytes the file's bytes
     * @return the file's id
     */
    @NotNull
    private String uploadAsset(@NotNull final String name, @NotNull final byte[] bytes) {
        final String boundary = "glazz2d" + UUID.randomUUID().toString().replace("-", "");
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer added = this.http.upload(this.project + "/assets",
                "multipart/form-data; boundary=" + boundary, body.toByteArray());
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree().path("id").asString();
    }

    /**
     * Creates a rig with one required body slot and one body part drawn from a file: square frames, four columns,
     * idle and walking facing four ways.
     *
     * @param name  the rig's name
     * @param frame the frame size in pixels
     * @param sheet the id of the body part's file
     * @return the rig's document id
     */
    @NotNull
    private String rig(@NotNull final String name, final int frame, @NotNull final String sheet) {
        final List<String> facing = List.of("down", "left", "right", "up");
        final List<Map<String, Object>> directions = new ArrayList<>();
        for (final String direction : facing) {
            directions.add(Map.of("key", direction, "name", direction));
        }
        final Map<String, Object> content = new LinkedHashMap<>();
        content.put("frameWidth", frame);
        content.put("frameHeight", frame);
        content.put("columns", COLUMNS);
        content.put("foot", Map.of("x", frame / 2, "y", frame - 2, "width", 8, "height", 2));
        content.put("directions", directions);
        content.put("animations", List.of(
                Map.of("key", "idle", "name", "Idle", "first", 0, "frames", 1, "durations", List.of(500),
                        "directions", facing, "loop", true),
                Map.of("key", "walk", "name", "Walk", "first", 4, "frames", 2, "durations", List.of(100, 100),
                        "directions", facing, "loop", true)));
        content.put("bodyTypes", List.of(Map.of("key", "adult", "name", "Adult", "drawOrder", List.of())));
        content.put("slots", List.of(Map.of("key", "body", "name", "Body", "required", true)));
        content.put("parts", List.of(Map.of("id", PART, "slot", "body", "name", "Body", "sheet",
                Map.of("asset", sheet), "bodyTypes", List.of(), "palettes", List.of())));
        content.put("rules", List.of());
        content.put("palettes", List.of());
        final String path = this.create("rig", name);
        this.save(path, content);
        return id(path);
    }

    /**
     * Creates a character whose look is the body part of a rig.
     *
     * @param name the character's name
     * @param rig  the rig's document id
     * @return the character's path
     */
    @NotNull
    private String character(@NotNull final String name, @NotNull final String rig) {
        final String path = this.create("character", name);
        final JsonNode stored = this.http.send("GET", path, null).tree().path("content");
        final Map<String, Object> rigRef = Map.of("rig", Map.of("document", rig));
        final Map<String, Object> look = Map.of("layered", Map.of("rig", rigRef, "bodyType", "adult",
                "parts", Map.of("body", Map.of("part", Map.of("rig", Map.of("document", rig), "part", PART))),
                "locked", false, "recolors", Map.of()));
        final Map<String, Object> content = new LinkedHashMap<>();
        content.put("key", stored.path("key").asString());
        content.put("formerKeys", List.of());
        content.put("values", Map.of("appearance", Map.of("look", look, "variants", List.of())));
        content.put("aspects", List.of());
        content.put("fields", Map.of());
        this.save(path, content);
        return path;
    }

    /**
     * Creates a document of the Characters module in the project under test.
     *
     * @param type the document type's name
     * @param name the document's name
     * @return the document's path
     */
    @NotNull
    private String create(@NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.npc", "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Saves a document's whole content at its current data version.
     *
     * @param path    the document's path
     * @param content the content
     */
    private void save(@NotNull final String path, @NotNull final Map<String, Object> content) {
        final JsonNode summary = this.http.send("GET", path, null).tree().path("summary");
        final HttpTestClient.Answer saved = this.http.send("PUT", path + "/content", HttpTestClient.json(Map.of(
                "content", content, "dataVersion", summary.path("dataVersion").intValue(),
                "version", summary.path("version").longValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Reads a listing of problems once the checks have settled.
     *
     * @param path the listing's path
     * @return the listing
     */
    @NotNull
    private JsonNode settled(@NotNull final String path) {
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                assertThat(this.checks.awaitIdle(Patience.of(Duration.ofSeconds(20))))
                        .as("the checks settle in time").isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the checks", interrupted);
            }
            final HttpTestClient.Answer answer = this.http.send("GET", path, null);
            assertThat(answer.status()).as(answer.body()).isEqualTo(200);
            if (!answer.tree().path("checking").booleanValue()) {
                return answer.tree();
            }
        }
        throw new AssertionError("The problems of " + path + " never settled");
    }

    /**
     * Returns the last segment of a path.
     *
     * @param path the path
     * @return the id
     */
    @NotNull
    private static String id(@NotNull final String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Returns the opaque color the test part draws in a frame.
     *
     * @param frame the frame number
     * @return the ARGB color
     */
    private static int color(final int frame) {
        return 0xFF000000 | (40 + frame * 17) << 16 | (200 - frame * 13) << 8 | (frame * 19 + 7);
    }

    /**
     * Draws a part file: every frame of a four-column, three-row sheet filled with its own opaque color.
     *
     * @param width  the frame width
     * @param height the frame height
     * @return the PNG bytes
     */
    @NotNull
    private static byte[] frames(final int width, final int height) {
        final BufferedImage image = new BufferedImage(COLUMNS * width, FRAMES / COLUMNS * height,
                BufferedImage.TYPE_INT_ARGB);
        for (int frame = 0; frame < FRAMES; frame++) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    image.setRGB(frame % COLUMNS * width + x, frame / COLUMNS * height + y, color(frame));
                }
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            assertThat(ImageIO.write(image, "png", out)).isTrue();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }

    /**
     * Decodes a PNG.
     *
     * @param bytes the bytes
     * @return the image
     */
    @NotNull
    private static BufferedImage image(@NotNull final byte[] bytes) {
        try {
            return Objects.requireNonNull(ImageIO.read(new ByteArrayInputStream(bytes)), "a PNG");
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Parses a JSON file.
     *
     * @param bytes the bytes
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final byte[] bytes) {
        return new HttpTestClient.Answer(200, "application/json", "", new String(bytes, StandardCharsets.UTF_8))
                .tree();
    }

    /**
     * Returns the only archive entry whose path ends with a suffix.
     *
     * @param archive the entries by path
     * @param suffix  the suffix
     * @return the entry's bytes
     */
    @NotNull
    private static byte[] only(@NotNull final Map<String, byte[]> archive, @NotNull final String suffix) {
        final List<String> found = archive.keySet().stream().filter(path -> path.endsWith(suffix)).toList();
        assertThat(found).as("the entries ending with %s among %s", suffix, archive.keySet()).hasSize(1);
        return archive.get(found.getFirst());
    }

    /**
     * Reads the files of a zip archive.
     *
     * @param zip the archive
     * @return the files by path
     */
    @NotNull
    private static Map<String, byte[]> unzip(@NotNull final byte[] zip) {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), input.readAllBytes());
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }

    /**
     * Reads the formats an export of the project under test writes for characters now.
     *
     * @return the format names in order
     */
    @NotNull
    private List<String> effective() {
        final HttpTestClient.Answer profile = this.http.send("GET", this.project + "/export-profile", null);
        assertThat(profile.status()).as(profile.body()).isEqualTo(200);
        final List<String> effective = new ArrayList<>();
        profile.tree().path("effective").path(CHARACTER).forEach(name -> effective.add(name.asString()));
        return effective;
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
     * Finds the character type in the module list.
     *
     * @param modules the module list
     * @return the description of the character type of the Characters module
     */
    @NotNull
    private static JsonNode character(@NotNull final JsonNode modules) {
        for (final JsonNode module : modules) {
            if ("core.npc".equals(module.path("id").asString())) {
                for (final JsonNode document : module.path("documents")) {
                    if ("character".equals(document.path("name").asString())) {
                        return document;
                    }
                }
            }
        }
        throw new AssertionError("The module list has no character type of core.npc: " + modules);
    }

    /**
     * Copies the built module jars into a directory of this test's own, the Glazz2D module beside the others.
     *
     * @return the directory
     */
    @NotNull
    private static Path modulesDirectory() {
        final Path built = Path.of(Objects.requireNonNull(System.getProperty("parison.test.modules"),
                "the build sets parison.test.modules"));
        final Path engine = Path.of(Objects.requireNonNull(System.getProperty("parison.test.engine.modules"),
                "the build sets parison.test.engine.modules"));
        final Path directory = Path.of("target", "glazz2d-export-modules-"
                + System.getProperty("parison.test.fork", "0"));
        try {
            Files.createDirectories(directory);
            for (final String jar : List.of("parison-module-translation.jar", "parison-module-map.jar",
                    "parison-module-world.jar", "parison-module-npc.jar")) {
                Files.copy(built.resolve(jar), directory.resolve(jar), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.copy(engine.resolve("parison-module-glazz2d.jar"), directory.resolve("parison-module-glazz2d.jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return directory;
    }
}
